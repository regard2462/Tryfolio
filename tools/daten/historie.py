#!/usr/bin/env python3
# Baut eine verdichtete Datei fuer das Laenderblatt des Globus:
#
#   app/src/main/assets/globus/hauspreise.json   Hauspreise und verfuegbare Einkommen real seit 1975 (vierteljaehrlich)
#
# Quelle und Bedingungen (am 12.11.2026 auf der Seite der Quelle gelesen):
#   - Federal Reserve Bank of Dallas, International House Price Database, https://www.dallasfed.org/research/international/houseprice
#     Bedingungen https://www.dallasfed.org/fed/disclaimer: Vervielfaeltigung ohne Mengengrenze, solange sie nicht zu
#     privatem Gewinn verbreitet wird und die Bank genannt ist. Die Seite der Datenbank erbittet ein Zitat des Arbeitspapiers
#     (Mack und Martinez-Garcia 2011) und das Datum des Abrufs.
#
# Aufruf:
#   python tools/daten/historie.py holen <Ordner>                      laedt die Tabelle (Browserkennung, kein Konto)
#   python tools/daten/historie.py bauen <Ordner> --stand=JJJJ-MM-TT   liest hpJJQQ.xlsx aus dem Ordner
# Danach: python tools/daten/manifest.py bauen   (nicht signieren; das macht der Auftraggeber)
#
import json
import os
import re
import sys
import urllib.request
import zipfile
import xml.etree.ElementTree as ET

DALLAS_SEITE = "https://www.dallasfed.org/research/international/houseprice"
DALLAS_URL = "https://www.dallasfed.org/-/media/documents/research/international/houseprice/hp{quartal}.xlsx"
KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"


def u(s):
    # Sonderzeichen der Zitate: @O = O mit Gravis, @a = a mit Gravis, @i = i mit Akut, @( und @) = Anfuehrungszeichen, @- = Gedankenstrich
    for k, v in (("@O", 0xD2), ("@a", 0xE0), ("@i", 0xED), ("@(", 0x201C), ("@)", 0x201D), ("@-", 0x2013)):
        s = s.replace(k, chr(v))
    return s


DALLAS_ZITAT = [
    u("Mack, A., and E. Mart@inez-Garc@ia. 2011. @(A Cross-Country Quarterly Database of Real House Prices: A Methodological Note.@) "
      "Globalization and Monetary Policy Institute Working Paper No. 99, Federal Reserve Bank of Dallas."),
]
DALLAS_HINWEIS = u("The authors acknowledge use of the dataset described in Mack and Mart@inez-Garc@ia (2011). "
                   "Quelle: Federal Reserve Bank of Dallas, International House Price Database "
                   "(https://www.dallasfed.org/research/international/houseprice). Verbreitung nicht zu privatem Gewinn.")

DALLAS_LAENDER = {
    "Australia": "AUS", "Belgium": "BEL", "Canada": "CAN", "Switzerland": "CHE", "Germany": "DEU", "Denmark": "DNK", "Spain": "ESP",
    "Finland": "FIN", "France": "FRA", "UK": "GBR", "Ireland": "IRL", "Italy": "ITA", "Japan": "JPN", "S. Korea": "KOR",
    "Luxembourg": "LUX", "Netherlands": "NLD", "Norway": "NOR", "New Zealand": "NZL", "Sweden": "SWE", "US": "USA",
    "S. Africa": "ZAF", "Croatia": "HRV", "Israel": "ISR", "Slovenia": "SVN", "Colombia": "COL", "Portugal": "PRT",
}

NS = {"m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main", "r": "http://schemas.openxmlformats.org/officeDocument/2006/relationships"}


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def holen_datei(url, ziel):
    r = urllib.request.Request(url, headers={"User-Agent": KENNUNG})
    with urllib.request.urlopen(r, timeout=120) as a:
        b = a.read()
    with open(ziel, "wb") as f:
        f.write(b)
    print("%s: %d Bytes" % (os.path.basename(ziel), len(b)))


def blaetter(pfad):
    # Alle Tabellenblaetter einer xlsx als {Name: {Zeile: {Spalte: Wert}}}
    z = zipfile.ZipFile(pfad)
    ss = []
    if "xl/sharedStrings.xml" in z.namelist():
        for si in ET.fromstring(z.read("xl/sharedStrings.xml")).findall("m:si", NS):
            ss.append("".join(t.text or "" for t in si.iter("{%s}t" % NS["m"])))
    wb = ET.fromstring(z.read("xl/workbook.xml"))
    rels = {r.get("Id"): r.get("Target") for r in ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))}
    aus = {}
    for s in wb.find("m:sheets", NS):
        t = rels[s.get("{%s}id" % NS["r"])].lstrip("/")
        t = t if t.startswith("xl/") else "xl/" + t
        zeilen = {}
        for c in ET.fromstring(z.read(t)).iter("{%s}c" % NS["m"]):
            m = re.match("([A-Z]+)([0-9]+)", c.get("r"))
            col = 0
            for ch in m.group(1):
                col = col * 26 + ord(ch) - 64
            v = c.find("m:v", NS)
            if v is None:
                continue
            val = v.text
            if c.get("t") == "s":
                val = ss[int(val)]
            elif c.get("t") in ("str", "e", "b"):
                pass
            else:
                try:
                    val = float(val)
                except ValueError:
                    pass
            zeilen.setdefault(int(m.group(2)), {})[col] = val
        aus[s.get("name")] = zeilen
    return aus


def dallas_bauen(pfad, stand):
    b = blaetter(pfad)

    def tafel(name):
        zeilen = b[name]
        namen = {c: v for c, v in zeilen[1].items() if c != 1}
        quartale, werte = [], {}
        for n in sorted(zeilen):
            q = zeilen[n].get(1)
            if n < 3 or not isinstance(q, str) or ":Q" not in q:
                continue
            quartale.append(q.replace(":Q", "Q"))
            for c, land in namen.items():
                v = zeilen[n].get(c)
                werte.setdefault(land, []).append(v if isinstance(v, float) else None)
        return quartale, werte

    qh, h = tafel("RHPI")
    qe, e = tafel("RPDI")
    if qh != qe:
        raise SystemExit("Quartale von RHPI und RPDI weichen ab")
    laender = {}
    for name, a3 in DALLAS_LAENDER.items():
        ph, pe = h[name], e[name]
        if any(x is None for x in ph) or any(x is None for x in pe):
            raise SystemExit("Luecke in " + name)
        laender[a3] = {"p": [int(round(x * 100)) for x in ph], "e": [int(round(x * 100)) for x in pe]}
    return {
        "stand": stand, "schema": 1, "ab": qh[0], "bis": qh[-1],
        "quelle": "Federal Reserve Bank of Dallas, International House Price Database (" + DALLAS_SEITE + "), abgerufen am " + stand,
        "hinweis": DALLAS_HINWEIS, "zitat": DALLAS_ZITAT, "einheit": "Index (2005 = 100) in Hundertsteln", "l": laender,
    }


def schreiben(datei, name):
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "globus", name)
    text = json.dumps(datei, ensure_ascii=False, separators=(",", ":")) + chr(10)
    with open(ziel, "w", encoding="utf-8", newline=chr(10)) as f:
        f.write(text)
    print("%s: %d Bytes" % (name, len(text.encode("utf-8"))))


def hauptteil():
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit(__doc__)
    ordner = sys.argv[2]
    stand = next((a[len("--stand="):] for a in sys.argv[3:] if a.startswith("--stand=")), None)
    if sys.argv[1] == "holen":
        os.makedirs(ordner, exist_ok=True)
        # Neueste Ausgabe: Dateiname je Quartal (hpJJQQ), von hinten probiert
        for jahr in (2027, 2026, 2025):
            for q in (4, 3, 2, 1):
                n = "%02d%02d" % (jahr % 100, q)
                try:
                    holen_datei(DALLAS_URL.format(quartal=n), os.path.join(ordner, "hp%s.xlsx" % n))
                    return
                except Exception:
                    pass
        raise SystemExit("Keine Dallas-Datei gefunden")
    if not stand:
        raise SystemExit("--stand=JJJJ-MM-TT angeben (Tag des Abrufs)")
    hp = sorted(f for f in os.listdir(ordner) if f.startswith("hp") and f.endswith(".xlsx"))[-1]
    schreiben(dallas_bauen(os.path.join(ordner, hp), stand), "hauspreise.json")


if __name__ == "__main__":
    hauptteil()
