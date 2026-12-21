#!/usr/bin/env python3
# Builds daten/welt/oel.json (and the copy in app/src/main/assets/welt): oil production, crude oil production of OPEC+,
# consumption and stocks worldwide per month, with countries per region.
#
# Source (public domain, U.S. government work): U.S. Energy Information Administration, Short-Term Energy Outlook,
# monthly file https://www.eia.gov/outlooks/steo/xls/STEO_m.xlsx (about 1 MB, appears monthly), tables 3a to 3e.
# The file carries monthly values from January of the fourth previous year and the EIA forecast up to the end of the following year; the sheet
# "Dates" names the last month with actual data. The latest months of the country values are EIA estimates.
#
# Invocation:
#   python tools/daten/oel_welt.py bauen --steo=<STEO_m.xlsx>
#   python tools/daten/oel_welt.py zeigen --steo=<STEO_m.xlsx>     print an overview, write nothing
#
# Rules: production (crude oil, condensate, natural gas liquids, biofuels, refinery gains) in million barrels per day per country
# from 3b (countries outside OPEC) and 3c (OPEC and OPEC+). The regions are those of the EIA; the OPEC countries are added to
# their region so that every region carries all its countries. Sum of the region = sum of the EIA without OPEC plus its
# OPEC countries; the sum of all regions is world production (check below). Crude oil of OPEC+ per country from 3d,
# consumption from 3e, OECD stocks from 3a. The EIA does not provide OPEC+ quotas; QUOTEN stays empty until the numbers of an
# agreement are entered by hand (thousand barrels per day per country, with month of validity).
# Then: python tools/daten/manifest.py bauen --signieren

import json
import os
import re
import sys
import zipfile
import xml.etree.ElementTree as ET

M = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
R = "{http://schemas.openxmlformats.org/officeDocument/2006/relationships}"

QUELLE = "U.S. Energy Information Administration, Short-Term Energy Outlook"

# EIA identifier (suffix of the series) -> ISO code, German short name, English name
LAENDER = {
    "us": ("US", "USA", "United States"), "ca": ("CA", "Kanada", "Canada"), "mx": ("MX", "Mexiko", "Mexico"),
    "ar": ("AR", "Argentinien", "Argentina"), "br": ("BR", "Brasilien", "Brazil"), "co": ("CO", "Kolumbien", "Colombia"),
    "gy": ("GY", "Guyana", "Guyana"), "ve": ("VE", "Venezuela", "Venezuela"),
    "no": ("NO", "Norwegen", "Norway"), "uk": ("GB", "Großbritannien", "United Kingdom"),
    "aj": ("AZ", "Aserbaidschan", "Azerbaijan"), "kz": ("KZ", "Kasachstan", "Kazakhstan"), "rs": ("RU", "Russland", "Russia"),
    "mu": ("OM", "Oman", "Oman"), "qa": ("QA", "Katar", "Qatar"), "tc": ("AE", "VAE", "UAE"),
    "ir": ("IR", "Iran", "Iran"), "iz": ("IQ", "Irak", "Iraq"), "ku": ("KW", "Kuwait", "Kuwait"),
    "sa": ("SA", "Saudi-Arabien", "Saudi Arabia"), "ba": ("BH", "Bahrain", "Bahrain"),
    "ao": ("AO", "Angola", "Angola"), "eg": ("EG", "Ägypten", "Egypt"), "ag": ("DZ", "Algerien", "Algeria"),
    "cf": ("CG", "Rep. Kongo", "Rep. Congo"), "ek": ("GQ", "Äquatorialguinea", "Equatorial Guinea"),
    "gb": ("GA", "Gabun", "Gabon"), "ly": ("LY", "Libyen", "Libya"), "ni": ("NG", "Nigeria", "Nigeria"),
    "od": ("SS", "Südsudan", "South Sudan"), "su": ("SD", "Sudan", "Sudan"),
    "ch": ("CN", "China", "China"), "in": ("IN", "Indien", "India"), "id": ("ID", "Indonesien", "Indonesia"),
    "my": ("MY", "Malaysia", "Malaysia"), "bx": ("BN", "Brunei", "Brunei"), "ja": ("JP", "Japan", "Japan"),
}

# EIA regions (tables 3b and 3e): identifier of the total, app key
REGIONEN = [
    ("r01", "NORDAMERIKA"), ("r02", "SUEDAMERIKA"), ("r03", "EUROPA"), ("r04", "EURASIEN"),
    ("r05", "NAHOST"), ("r06", "AFRIKA"), ("r07", "ASIEN"),
]

# Region of the countries from table 3c that 3b does not list per region (OPEC members and further participants of OPEC+)
REGION_ZUSATZ = {
    "ve": "SUEDAMERIKA", "ir": "NAHOST", "iz": "NAHOST", "ku": "NAHOST", "sa": "NAHOST", "ba": "NAHOST",
    "ag": "AFRIKA", "cf": "AFRIKA", "ek": "AFRIKA", "gb": "AFRIKA", "ly": "AFRIKA", "ni": "AFRIKA", "od": "AFRIKA", "su": "AFRIKA",
    "bx": "ASIEN",
}

# OPEC+ targets in thousand barrels per day: {"monat": "JJJJ-MM", "laender": {"SA": 10478, ...}}. Empty: the EIA does not
# provide them, the numbers are in OPEC's announcements and are only taken over by hand from the announcement itself.
QUOTEN = {}


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


# --------------------------------------------------------------------------------------------------------------- xlsx
def spalte(ref):
    n = 0
    for c in re.match(r"[A-Z]+", ref).group(0):
        n = n * 26 + ord(c) - 64
    return n


def blaetter(pfad):
    # {sheet name: {row: {column (1 = A): text}}}
    z = zipfile.ZipFile(pfad)
    texte = []
    if "xl/sharedStrings.xml" in z.namelist():
        for si in ET.fromstring(z.read("xl/sharedStrings.xml")).findall(M + "si"):
            texte.append("".join(t.text or "" for t in si.iter(M + "t")))
    ziel = {r.get("Id"): r.get("Target") for r in ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))}
    out = {}
    for s in ET.fromstring(z.read("xl/workbook.xml")).find(M + "sheets"):
        t = ziel[s.get(R + "id")].lstrip("/")
        if not t.startswith("xl/"):
            t = "xl/" + t
        zeilen = {}
        for row in ET.fromstring(z.read(t)).iter(M + "row"):
            d = {}
            for c in row.findall(M + "c"):
                v = c.find(M + "v")
                if v is None or v.text is None:
                    continue
                d[spalte(c.get("r"))] = texte[int(v.text)] if c.get("t") == "s" else v.text
            zeilen[int(row.get("r"))] = d
        out[s.get("name")] = zeilen
    return out


def monat_text(m):
    return "%04d-%02d" % (m // 12, m % 12 + 1)


def lesen(pfad):
    b = blaetter(pfad)
    dates = b["Dates"]
    erster = None
    letzter_ist = None
    stand = None
    for z in dates.values():
        a = (z.get(1) or "").lower()
        if a.startswith("table beginning month"):
            erster = int(z[4])
        if a.startswith("last historical month"):
            letzter_ist = int(z[4])
        if a.startswith("modeling and analysis completion"):
            # Excel day number
            import datetime
            stand = (datetime.date(1899, 12, 30) + datetime.timedelta(days=int(float(z[4])))).isoformat()
    if erster is None or letzter_ist is None or stand is None:
        raise SystemExit("Blatt Dates: Beginn, letzter Bestandsmonat oder Stand fehlt")
    ab = (erster // 100) * 12 + erster % 100 - 1
    ist = (letzter_ist // 100) * 12 + letzter_ist % 100 - 1
    # Series per table: identifier (lowercase) -> values from column C ("-" without value)
    tab = {}
    for name in ("3atab", "3btab", "3ctab", "3dtab", "3etab"):
        reihen = {}
        for nr in sorted(b[name]):
            z = b[name][nr]
            kennung = (z.get(1) or "").strip()
            if not kennung or " " in kennung or 3 not in z:
                continue
            werte = []
            sp = 3
            while sp in z:
                try:
                    werte.append(float(z[sp]))
                except ValueError:
                    werte.append(None)
                sp += 1
            reihen.setdefault(kennung.lower(), werte)
        tab[name] = reihen
    return ab, ist, stand, tab


def rund(l, stellen=3):
    return [None if v is None else round(v, stellen) for v in l]


def plus(a, b):
    return [None if x is None or y is None else x + y for x, y in zip(a, b)]


def land(k, werte, opecplus, opec):
    a2, de, en = LAENDER[k]
    d = {"a2": a2, "de": de, "en": en, "w": rund(werte)}
    if opec:
        d["opec"] = True
    if opecplus:
        d["opecplus"] = True
    return d


def bauen(pfad):
    ab, ist, stand, tab = lesen(pfad)
    # Only actuals and estimates up to the last month with actual data: the forecast does not name the OPEC countries individually. The world
    # forecast (production, consumption) is kept separately under "prognose".
    n = ist - ab + 1
    voll = {name: dict(tab[name]) for name in tab}
    for name in tab:
        tab[name] = {k: w[:n] for k, w in tab[name].items()}
    t3a, t3b, t3c, t3d, t3e = (tab[n2] for n2 in ("3atab", "3btab", "3ctab", "3dtab", "3etab"))

    # Members: OPEC (table 3c, first block) and OPEC+ (second block without Iran, Libya, Venezuela)
    opec = ["ag", "cf", "ek", "gb", "ir", "iz", "ku", "ly", "ni", "sa", "ve"]
    weitere = ["aj", "ba", "bx", "kz", "my", "mx", "mu", "rs", "od", "su"]
    ohne_vorgabe = {"ir", "ly", "ve"}
    for k in opec + weitere:
        if "papr_" + k not in t3c:
            raise SystemExit("Tabelle 3c: Land fehlt: " + k)
    opecplus = set(k for k in opec if k not in ohne_vorgabe) | set(weitere)

    # Production per region
    gruppen = []
    summe_welt = [0.0] * n
    for rk, rid in REGIONEN:
        summe = list(t3b["t3b_papr_" + rk])
        laender = {}
        # Countries of the region in 3b: the rows between this and the next regional total
        namen = list(t3b.keys())
        i = namen.index("t3b_papr_" + rk) + 1
        while i < len(namen) and namen[i].startswith("papr_") and namen[i][5:] in LAENDER:
            k = namen[i][5:]
            laender[k] = t3b[namen[i]]
            i += 1
        for k, r in REGION_ZUSATZ.items():
            if r != rid:
                continue
            werte = t3c["papr_" + k]
            laender[k] = werte
            if k in opec:
                summe = plus(summe, werte)
        gruppen.append({
            "id": rid, "w": rund(summe),
            "laender": sorted((land(k, w, k in opecplus, k in opec) for k, w in laender.items()), key=lambda d: -(d["w"][min(ist - ab, n - 1)] or 0)),
        })
        summe_welt = plus(summe_welt, summe)
    welt = t3a["papr_world"]
    for i in range(n):
        if abs(summe_welt[i] - welt[i]) > 0.02:
            raise SystemExit("Regionen ergeben nicht die Welt: Monat %s, %.3f gegen %.3f" % (monat_text(ab + i), summe_welt[i], welt[i]))

    # Crude oil of OPEC+ per country (3d)
    rohoel_laender = [land(k, t3d["copr_" + k], k in opecplus, k in opec) for k in opec + weitere]
    rohoel_laender.sort(key=lambda d: -(d["w"][min(ist - ab, n - 1)] or 0))

    # Consumption per region (3e)
    verbrauch = []
    namen = list(t3e.keys())
    for rk, rid in REGIONEN:
        i = namen.index("patc_" + rk) + 1
        laender = []
        while i < len(namen) and namen[i].startswith("patc_") and namen[i][5:] in LAENDER:
            laender.append(land(namen[i][5:], t3e[namen[i]], False, False))
            i += 1
        laender.sort(key=lambda d: -(d["w"][min(ist - ab, n - 1)] or 0))
        verbrauch.append({"id": rid, "w": rund(t3e["patc_" + rk]), "laender": laender})

    d = {
        "stand": stand, "quelle": QUELLE, "ab": monat_text(ab), "ist": monat_text(ist),
        "foerderung": {
            "welt": rund(welt), "opec": rund(t3c["papr_opec"]), "opecplus": rund(t3c["papr_opecplus"]), "gruppen": gruppen,
        },
        "rohoel": {
            "welt": rund(t3d["copr_world"]), "opecplus": rund(t3d["copr_opecplus"]), "laender": rohoel_laender,
            "kapazitaet": rund(t3d["copc_opec"], 2), "frei": rund(t3d["cops_opec"], 2),
            "ausfallOpec": rund(t3d["padi_opec"]), "ausfallAndere": rund(t3b["padi_nonopec"]),
        },
        "verbrauch": {"welt": rund(t3e["patc_world"]), "gruppen": verbrauch},
        "lager": {
            "oecd": rund(t3a["pasc_oecd_t3"], 1), "usa": rund(t3a["pasc_us"], 1), "oecdOhneUsa": rund(t3a["pasc_ooecd_t3"], 1),
            "abbauWelt": rund(t3a["t3_stchange_world"]),
        },
    }
    d["prognose"] = {"foerderung": rund(voll["3atab"]["papr_world"][n:]), "verbrauch": rund(voll["3atab"]["patc_world"][n:])}
    if QUOTEN:
        d["quoten"] = QUOTEN
    return d


def schreiben(d):
    text = json.dumps(d, ensure_ascii=False, separators=(",", ":")) + "\n"
    for ziel in ("daten/welt/oel.json", "app/src/main/assets/welt/oel.json"):
        p = os.path.join(repo(), ziel.replace("/", os.sep))
        with open(p, "w", encoding="utf-8", newline="") as f:
            f.write(text)
        print(ziel, len(text.encode("utf-8")), "Bytes")


def zeigen(d):
    n = len(d["foerderung"]["welt"])
    ab = int(d["ab"][:4]) * 12 + int(d["ab"][5:]) - 1
    ist = int(d["ist"][:4]) * 12 + int(d["ist"][5:]) - 1 - ab
    print("Stand", d["stand"], "ab", d["ab"], "Bestand bis", d["ist"], "Monate", n)
    print("Welt %.2f, OPEC+ %.2f" % (d["foerderung"]["welt"][ist], d["foerderung"]["opecplus"][ist]))
    for g in d["foerderung"]["gruppen"]:
        print(" ", g["id"], "%.2f" % g["w"][ist], ", ".join("%s %.2f" % (l["de"], l["w"][ist]) for l in g["laender"]))
    print("Verbrauch Welt %.2f" % d["verbrauch"]["welt"][ist])
    for g in d["verbrauch"]["gruppen"]:
        print(" ", g["id"], "%.2f" % g["w"][ist], ", ".join("%s %.2f" % (l["de"], l["w"][ist]) for l in g["laender"]))
    print("Lager OECD %.0f Mio. Barrel, USA %.0f" % (d["lager"]["oecd"][ist], d["lager"]["usa"][ist]))


def main():
    if len(sys.argv) < 2 or sys.argv[1] not in ("bauen", "zeigen"):
        raise SystemExit("Aufruf: oel_welt.py bauen|zeigen --steo=<STEO_m.xlsx>")
    steo = next((a.split("=", 1)[1] for a in sys.argv[2:] if a.startswith("--steo=")), None)
    if not steo:
        raise SystemExit("--steo=<STEO_m.xlsx> fehlt")
    d = bauen(steo)
    zeigen(d)
    if sys.argv[1] == "bauen":
        schreiben(d)


if __name__ == "__main__":
    main()
