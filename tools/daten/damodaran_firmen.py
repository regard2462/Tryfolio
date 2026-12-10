#!/usr/bin/env python3
# Baut app/src/main/assets/welt/damodaran-firmen.json: die US-Firmen je Branche von Damodaran (Name und Boersenkuerzel).
#
# Quelle und Bedingungen (am 01.12.2026 auf https://pages.stern.nyu.edu/~adamodar/New_Home_Page/datahistory.html gelesen,
# Abschnitt "Usage Rules"): Aswath Damodaran (NYU Stern) schreibt, er habe "very few" Regeln fuer die Nutzung seiner Daten,
# eine Nennung ist freiwillig ("If not, I will not lose any sleep"). Die Datei "Companies in each industry" veroeffentlicht und
# verlinkt er selbst (Seite databreakdown.html, Industry Breakdown: "a spreadsheet that includes the listing of industries and
# the companies in each one"). Dieselbe Seite nennt zwei Vorbehalte: Er will keine Einzelfirmendaten der Datenanbieter
# wiedergeben ("Data access") und hat die Firmendatei mit Kennzahlen seit 2018 wegen Einspruchs der Anbieter eingestellt
# ("Company-specific data"). Die Branchendatei traegt keine Kennzahlen und keine Einteilung eines Anbieters, sondern seine
# eigene Gruppierung. Dieses Werkzeug uebernimmt davon nur Firmenname, Boerse:Kuerzel und Branche der Firmen mit Land United States.
# Die Branchenwerte (tools/daten/damodaran.py) kommen aus derselben Veroeffentlichung vom selben Tag.
#
# Aufruf (mit -I, nur Standardbibliothek):
#   python -I tools/daten/damodaran_firmen.py holen <Ordner>                      laedt indname.xlsx (etwa 8 MB, ein Abruf)
#   python -I tools/daten/damodaran_firmen.py bauen <Ordner> [--stand=JJJJ-MM-TT] liest sie und schreibt die Datei
# Danach: python tools/daten/manifest.py bauen   (nicht signieren)
#
# Pflege: Anfang Januar erscheint die neue Datei, zusammen mit pedata.xls. Beide im selben Lauf erneuern
# (damodaran.py und dieses Werkzeug), damit Zahl und Liste in der App zusammenpassen. "bauen" vergleicht je Branche die
# Zahl der Firmen mit welt/damodaran.json und meldet Abweichungen.
#
# Schnittstelle der Datei:
#   stand = Datum des Abrufs, ausgabe = Datum der Datei laut Server (Last-Modified), jahr = Jahr des Datenstands am Jahresende
#   b = {Branchenname: [[Firmenname, "Boerse:Kuerzel"], ...]} nach Name sortiert, nur Land United States

import datetime
import email.utils
import json
import os
import re
import sys
import urllib.error
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import xlsx_lesen  # noqa: E402

KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
URL = "https://pages.stern.nyu.edu/~adamodar/pc/datasets/indname.xlsx"
DATEI = "indname.xlsx"
KOPF_DATEI = "indname.kopf.json"
BLATT = "By industry"
LAND = "United States"
SPALTEN = ["Company Name", "Exchange:Ticker", "Industry Group", "Primary Sector", "SIC Code", "Country"]
# Grenzen der Plausibilitaet: Damodaran fuehrt rund 6.000 US-Firmen in rund 95 Branchen
MIN_FIRMEN = 4000
MIN_BRANCHEN = 80


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def holen(ordner):
    os.makedirs(ordner, exist_ok=True)
    r = urllib.request.Request(URL, headers={"User-Agent": KENNUNG, "Accept": "*/*"})
    try:
        with urllib.request.urlopen(r, timeout=300) as a:
            b = a.read()
            geaendert = a.headers.get("Last-Modified", "")
    except urllib.error.HTTPError as e:
        if e.code in (403, 429):
            print("HTTP %d: Abruf gesperrt, kein zweiter Versuch" % e.code)
            sys.exit(3)
        raise
    ziel = os.path.join(ordner, DATEI)
    with open(ziel, "wb") as f:
        f.write(b)
    ausgabe = ""
    if geaendert:
        ausgabe = email.utils.parsedate_to_datetime(geaendert).date().isoformat()
    with open(os.path.join(ordner, KOPF_DATEI), "w", encoding="utf-8") as f:
        json.dump({"ausgabe": ausgabe}, f)
    print("%s: %d Bytes, Ausgabe %s" % (DATEI, len(b), ausgabe or "unbekannt"))
    print("Abrufe Damodaran: 1")


def kuerzel_ohne_suffix(name, code):
    # "Amazon.com, Inc. (NasdaqGS:AMZN)" mit Code "NasdaqGS:AMZN" wird zu "Amazon.com, Inc."
    name = re.sub(r"\s+", " ", name).strip()
    suffix = " (" + code + ")"
    if code and name.endswith(suffix):
        return name[: -len(suffix)].rstrip()
    return name


def firmen_aus_zeilen(zeilen):
    """Zeilen des Blatts (erste Zeile mit den Spaltennamen) zu {Branche: [[Name, Code], ...]}; nur Land United States."""
    if not zeilen or [z.strip() for z in zeilen[0][: len(SPALTEN)]] != SPALTEN:
        raise SystemExit("Spaltenkopf verschoben: %s" % (zeilen[0] if zeilen else "leer"))
    je = {}
    for z in zeilen[1:]:
        if len(z) < len(SPALTEN) or z[5].strip() != LAND:
            continue
        branche = re.sub(r"\s+", " ", z[2]).strip()
        code = z[1].strip()
        name = kuerzel_ohne_suffix(z[0], code)
        if not branche or not name:
            continue
        je.setdefault(branche, []).append([name, code])
    for liste in je.values():
        liste.sort(key=lambda f: (f[0].casefold(), f[1]))
    return dict(sorted(je.items()))


def jahr_der_ausgabe(ausgabe):
    # Die Datei erscheint im Januar mit dem Stand vom Jahresende davor
    d = datetime.date.fromisoformat(ausgabe)
    return d.year - 1 if d.month <= 6 else d.year


def abgleich(je, branchen_n):
    """Branchen, deren Firmenzahl von welt/damodaran.json abweicht: [(Branche, Zahl der Karte, Zahl der Liste)]."""
    return [(n, branchen_n[n], len(je.get(n, []))) for n in sorted(branchen_n) if branchen_n[n] != len(je.get(n, []))]


def pruefen(je):
    anzahl = sum(len(v) for v in je.values())
    if anzahl < MIN_FIRMEN or len(je) < MIN_BRANCHEN:
        raise SystemExit("unplausibel: %d Firmen in %d Branchen" % (anzahl, len(je)))
    return anzahl


def bauen(ordner, stand):
    pfad = os.path.join(ordner, DATEI)
    blaetter = xlsx_lesen.blaetter(pfad)
    if BLATT not in blaetter:
        raise SystemExit("Blatt %s fehlt: %s" % (BLATT, list(blaetter)))
    je = firmen_aus_zeilen(blaetter[BLATT])
    anzahl = pruefen(je)
    kopf = os.path.join(ordner, KOPF_DATEI)
    ausgabe = ""
    if os.path.exists(kopf):
        with open(kopf, encoding="utf-8") as f:
            ausgabe = json.load(f).get("ausgabe", "")
    if not ausgabe:
        raise SystemExit("Datum der Ausgabe fehlt (%s), zuerst 'holen'" % KOPF_DATEI)
    out = {
        "stand": stand, "schema": 1, "ausgabe": ausgabe, "jahr": jahr_der_ausgabe(ausgabe),
        "quelle": {
            "name": "Aswath Damodaran, NYU Stern",
            "url": "https://pages.stern.nyu.edu/~adamodar/New_Home_Page/databreakdown.html",
            "bedingungen": "https://pages.stern.nyu.edu/~adamodar/New_Home_Page/datahistory.html#rules",
        },
        "einheit": "b: je Branche [Firmenname, Boerse:Kuerzel] der Firmen mit Land United States, nach Name sortiert",
        "b": je,
    }
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "welt", "damodaran-firmen.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print("%s: %d Bytes, %d Firmen in %d Branchen, Ausgabe %s" % (ziel, os.path.getsize(ziel), anzahl, len(je), ausgabe))
    karte = os.path.join(repo(), "app", "src", "main", "assets", "welt", "damodaran.json")
    if os.path.exists(karte):
        with open(karte, encoding="utf-8") as f:
            n = {k: v["n"] for k, v in json.load(f)["b"].items() if v.get("n", 0) > 0 and k in je}
        for name, zahl_karte, zahl_liste in abgleich(je, n):
            print("Abweichung %s: Karte %d, Liste %d" % (name, zahl_karte, zahl_liste))


def main():
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit("Aufruf: damodaran_firmen.py holen <Ordner> | damodaran_firmen.py bauen <Ordner> [--stand=JJJJ-MM-TT]")
    if sys.argv[1] == "holen":
        holen(sys.argv[2])
        return
    stand = next((a.split("=", 1)[1] for a in sys.argv[3:] if a.startswith("--stand=")), datetime.date.today().isoformat())
    bauen(sys.argv[2], stand)


if __name__ == "__main__":
    main()
