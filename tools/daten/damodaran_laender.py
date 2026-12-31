#!/usr/bin/env python3
# Builds app/src/main/assets/globus/laenderpraemie.json: country risk premium and equity risk premium per country from Damodaran.
#
# Source and terms (read on 26.11.2026 on https://pages.stern.nyu.edu/~adamodar/New_Home_Page/datahistory.html,
# section "Usage Rules"): Aswath Damodaran (NYU Stern) provides the data without conditions ("there are no strings
# attached"), a mention is welcome and is expected with thanks. The same standing as the already used industry
# and risk premium data (tools/daten/damodaran.py). The file carries only Damodaran's own calculated values (country risk
# premium, total equity risk premium, default spread), not the Moody's ratings of the column "Moody's rating"; the app
# shows the ratings of the rating agencies in the country sheet from another source anyway.
#   Source: https://pages.stern.nyu.edu/~adamodar/pc/datasets/ctryprem.xlsx, sheet "ERPs by country" (as of January 2026,
#   ratings updated on 16.02.2026).
#   Block 1 (countries with sovereign rating): Country, Region, Moody's rating, Rating-based Default Spread, Total Equity Risk
#     Premium, Country Risk Premium (columns 0 to 5).
#   Block 2 ("Frontier Markets (no sovereign ratings)"): Country, PRS Composite Risk Score, ERP, CRP, Default Spread. These are
#     estimates from a risk score of a data provider; the file carries only ERP, CRP and spread and marks them.
#
# Invocation:
#   python -I tools/daten/damodaran_laender.py holen <Ordner>                      downloads the table (browser user agent, no account)
#   python -I tools/daten/damodaran_laender.py bauen <Ordner> --stand=JJJJ-MM-TT   reads it from the folder and writes the file
# Then: python tools/daten/manifest.py bauen   (do not sign)
#
# Maintenance: Damodaran updates in January and in July. If sheet or column names change, "bauen" aborts.
#
# Interface of the file:
#   bezug = "JJJJ-MM" (month of the update), reife = equity risk premium of mature markets in percent, us = that of the USA
#   l = {alpha-3: [country risk premium %, total equity risk premium %, default spread %, type]}, type 0 = computed from the
#   sovereign rating, 1 = estimated without rating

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
    """(reife, us, {alpha-3: [crp, erp, spread, type]}) in percent."""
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
