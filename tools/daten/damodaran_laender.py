#!/usr/bin/env python3
# Baut app/src/main/assets/globus/laenderpraemie.json: Laenderrisikopraemie und Aktienrisikopraemie je Land von Damodaran.
#
# Quelle und Bedingungen (am 26.11.2026 auf https://pages.stern.nyu.edu/~adamodar/New_Home_Page/datahistory.html gelesen,
# Abschnitt "Usage Rules"): Aswath Damodaran (NYU Stern) stellt die Daten ohne Auflagen bereit ("there are no strings
# attached"), eine Nennung ist erwuenscht und wird mit Dank erwartet. Dieselbe Stellung wie die schon genutzten Branchen-
# und Risikopraemiendaten (tools/daten/damodaran.py). Die Datei traegt nur Damodarans eigene Rechenwerte (Laenderrisiko-
# praemie, gesamte Aktienrisikopraemie, Ausfallaufschlag), nicht die Moody's-Noten der Spalte "Moody's rating"; die
# Noten der Ratingagenturen zeigt die App im Laenderblatt ohnehin aus anderer Quelle.
#   Quelle: https://pages.stern.nyu.edu/~adamodar/pc/datasets/ctryprem.xlsx, Blatt "ERPs by country" (Stand Januar 2026,
#   Ratings am 16.02.2026 aktualisiert).
#   Block 1 (Laender mit Staatsrating): Country, Region, Moody's rating, Rating-based Default Spread, Total Equity Risk
#     Premium, Country Risk Premium (Spalten 0 bis 5).
#   Block 2 ("Frontier Markets (no sovereign ratings)"): Country, PRS Composite Risk Score, ERP, CRP, Default Spread. Das sind
#     Schaetzungen aus einem Risikowert eines Datenanbieters; die Datei traegt nur ERP, CRP und Aufschlag und markiert sie.
#
# Aufruf:
#   python -I tools/daten/damodaran_laender.py holen <Ordner>                      laedt die Tabelle (Browserkennung, kein Konto)
#   python -I tools/daten/damodaran_laender.py bauen <Ordner> --stand=JJJJ-MM-TT   liest sie aus dem Ordner und schreibt die Datei
# Danach: python tools/daten/manifest.py bauen   (nicht signieren)
#
# Pflege: Damodaran aktualisiert im Januar und im Juli. Aendern sich Blatt- oder Spaltennamen, bricht "bauen" ab.
#
# Schnittstelle der Datei:
#   bezug = "JJJJ-MM" (Monat der Aktualisierung), reife = Aktienrisikopraemie reifer Maerkte in Prozent, us = die der USA
#   l = {alpha-3: [Laenderrisikopraemie %, gesamte Aktienrisikopraemie %, Ausfallaufschlag %, Art]}, Art 0 = aus dem
#   Staatsrating gerechnet, 1 = geschaetzt ohne Rating

import json
import os
import sys
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import laender_namen  # noqa: E402
import xlsx_lesen  # noqa: E402

KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
URL = "https://pages.stern.nyu.edu/~adamodar/pc/datasets/ctryprem.xlsx"
DATEI = "ctryprem.xlsx"
BLATT = "ERPs by country"
BEZUG = "2026-01"
QUELLE = ("Aswath Damodaran, NYU Stern, Country Default Spreads and Risk Premiums "
          "(https://pages.stern.nyu.edu/~adamodar/New_Home_Page/datahistory.html), freie Nutzung mit Nennung")


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def holen(ordner):
    os.makedirs(ordner, exist_ok=True)
    r = urllib.request.Request(URL, headers={"User-Agent": KENNUNG, "Accept": "*/*"})
    with urllib.request.urlopen(r, timeout=300) as a:
        b = a.read()
    with open(os.path.join(ordner, DATEI), "wb") as f:
        f.write(b)
    print("%s: %d Bytes" % (DATEI, len(b)))
    print("Abrufe pages.stern.nyu.edu: 1")


def zahl(s):
    try:
        v = float(s)
    except (TypeError, ValueError):
        return None
    return v if v == v else None


def prozent(s):
    v = zahl(s)
    return None if v is None else round(v * 100, 2)


def lesen(pfad):
    """(reife, us, {alpha-3: [crp, erp, aufschlag, art]}) in Prozent."""
    blatt = xlsx_lesen.blaetter(pfad).get(BLATT)
    if not blatt:
        raise SystemExit("Blatt %s fehlt" % BLATT)
    reife = us = None
    kopf1 = kopf2 = rahmen = None
    for i, z in enumerate(blatt):
        if z and z[0].startswith("Enter the current risk premium for a mature equity market"):
            reife = prozent(z[4])
        if z and z[0].startswith("Enter the current risk premium for the US"):
            us = prozent(z[4])
        if z and z[0] == "Country" and len(z) > 5 and z[2] == "Moody's rating":
            kopf1 = i
        if z and z[0] == "Country" and len(z) > 4 and z[1] == "PRS Composite Risk Score":
            kopf2 = i
        if z and z[0].startswith("Frontier Markets"):
            rahmen = i
    if None in (reife, us, kopf1, kopf2, rahmen) or not (kopf1 < rahmen < kopf2):
        raise SystemExit("Blattaufbau unerwartet: reife=%s us=%s kopf1=%s kopf2=%s" % (reife, us, kopf1, kopf2))
    if [x.strip() for x in blatt[kopf1][3:6]] != ["Rating-based Default Spread", "Total Equity Risk Premium", "Country Risk Premium"]:
        raise SystemExit("Spalten von Block 1 verschoben: %s" % blatt[kopf1][:6])
    if [x.strip() for x in blatt[kopf2][2:5]] != ["ERP", "CRP", "Default Spread"]:
        raise SystemExit("Spalten von Block 2 verschoben: %s" % blatt[kopf2][:5])
    namen = laender_namen.Namen()
    aus = {}
    for z in blatt[kopf1 + 1:rahmen]:
        if not z or not z[0].strip():
            continue
        a3 = namen.a3(z[0])
        if a3 is None:
            continue
        namen.pruefen(a3, z[0])
        crp, erp, auf = prozent(z[5]), prozent(z[4]), prozent(z[3])
        if crp is None or erp is None or auf is None:
            continue
        aus[a3] = [crp, erp, auf, 0]
    for z in blatt[kopf2 + 1:]:
        if len(z) < 5 or not z[0].strip() or zahl(z[2]) is None:
            continue
        a3 = namen.a3(z[0])
        if a3 is None:
            continue
        namen.pruefen(a3, z[0])
        if a3 in aus:
            raise SystemExit("%s steht in beiden Bloecken" % z[0])
        aus[a3] = [prozent(z[3]), prozent(z[2]), prozent(z[4]), 1]
    if len(aus) < 150 or aus.get("DEU", [None])[0] != 0.0:
        raise SystemExit("unplausibles Ergebnis: %d Laender, DEU=%s" % (len(aus), aus.get("DEU")))
    return reife, us, aus


def bauen(ordner, stand):
    reife, us, aus = lesen(os.path.join(ordner, DATEI))
    out = {
        "stand": stand, "schema": 1, "quelle": QUELLE, "bezug": BEZUG, "reife": reife, "us": us,
        "einheit": "l: je Land [Laenderrisikopraemie, Aktienrisikopraemie gesamt, Ausfallaufschlag] in Prozent, Art 0 Staatsrating, 1 geschaetzt",
        "l": {a3: v for a3, v in sorted(aus.items())},
    }
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "globus", "laenderpraemie.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    n1 = sum(1 for v in aus.values() if v[3] == 0)
    print("%s: %d Bytes, %d Laender (%d mit Rating, %d geschaetzt), reife %.2f %%, USA %.2f %%" % (
        ziel, os.path.getsize(ziel), len(aus), n1, len(aus) - n1, reife, us))


def main():
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit("Aufruf: damodaran_laender.py holen <Ordner> | damodaran_laender.py bauen <Ordner> --stand=JJJJ-MM-TT")
    if sys.argv[1] == "holen":
        holen(sys.argv[2])
        return
    stand = next((a.split("=", 1)[1] for a in sys.argv[3:] if a.startswith("--stand=")), None)
    if not stand:
        raise SystemExit("--stand=JJJJ-MM-TT fehlt (Datum der Datei laut Quelle)")
    bauen(sys.argv[2], stand)


if __name__ == "__main__":
    main()
