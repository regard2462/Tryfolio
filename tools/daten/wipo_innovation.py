#!/usr/bin/env python3
# Builds app/src/main/assets/globus/ranglisten-wipo.json: overall score of the Global Innovation Index (GII) per country.
#
# Source and terms (read on 26.11.2026 on https://www.wipo.int/publications/en/details.jsp?id=4807): WIPO,
# Global Innovation Index 2025, license "Attribution 4.0 International (CC BY 4.0)". Required: attribution, link to the
# license, notice of changes. The file carries the overall score (SCORE of the row "Global Innovation Index",
# 0 to 100) rounded to three decimals (the app shows one); the app counts the rank itself (place 1 has the highest value).
# robots.txt of www.wipo.int blocks /o/, /c/, /events/, /shared/, /images/ and others, not /edocs/pubdocs/.
#
# Invocation:
#   python -I tools/daten/wipo_innovation.py holen <Ordner>                      downloads the table (browser user agent, no account)
#   python -I tools/daten/wipo_innovation.py bauen <Ordner> --stand=JJJJ-MM-TT   reads it from the folder and writes the file
# Then: python tools/daten/manifest.py bauen   (do not sign)
#
# Maintenance: the GII appears annually in September, the file name carries the year (adjust URL and AUSGABE below).
# If sheet or column names change, "bauen" aborts.
#
# Interface of the file (like ranglisten.json): i = {"innov": {alpha-3: [year of the issue, overall score]}}

import json
import os
import sys
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import laender_namen  # noqa: E402
import xlsx_lesen  # noqa: E402

KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
URL = "https://www.wipo.int/edocs/pubdocs/en/wipo-pub-2000-2025-tech1.xlsx"
DATEI = "wipo-gii.xlsx"
AUSGABE = 2025
STELLEN = 3
QUELLE = ("WIPO, Global Innovation Index 2025 (https://www.wipo.int/publications/en/details.jsp?id=4807), "
          "CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); Gesamtwert auf drei Stellen gerundet")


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
    print("Abrufe wipo.int: 1")


def lesen(pfad):
    """{alpha-3: (overall score, published rank)} from the sheet Data."""
    blaetter = xlsx_lesen.blaetter(pfad)
    daten = blaetter.get("Data")
    if not daten:
        raise SystemExit("Blatt Data fehlt")
    kopf = daten[0]
    erwartet = ["ISO3", "ECONOMY_NAME", "NUM", "NAME", "DATAYR", "VALUE_SCREEN", "SCORE", "RANK"]
    if kopf[:8] != erwartet:
        raise SystemExit("Spalten verschoben: %s" % kopf[:8])
    namen = laender_namen.Namen()
    aus = {}
    for z in daten[1:]:
        if len(z) < 8 or z[2] != "" or z[3] != "Global Innovation Index":
            continue
        a3 = namen.pruefen(z[0], z[1])
        aus[a3] = (float(z[6]), int(float(z[7])))
    if len(aus) < 130:
        raise SystemExit("zu wenige Wirtschaften: %d" % len(aus))
    return aus


def bauen(ordner, stand):
    werte = lesen(os.path.join(ordner, DATEI))
    # Cross-check: ranks from the written (rounded) values equal the published ranks. With one decimal
    # 20 ranks did not match, with three decimals all did; the app shows only one decimal.
    rund = {a3: round(w, STELLEN) for a3, (w, _) in werte.items()}
    for a3, (_, rang) in werte.items():
        if rang != 1 + sum(1 for x in rund.values() if x > rund[a3] + 1e-12):
            raise SystemExit("Rang von %s passt nicht zur Reihenfolge der geschriebenen Werte" % a3)
    out = {
        "stand": stand, "schema": 1, "quelle": QUELLE,
        "einheit": "i: je Index und Land [Jahr der Ausgabe, Gesamtwert 0 bis 100]",
        "i": {"innov": {a3: [AUSGABE, rund[a3]] for a3 in sorted(rund)}},
    }
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "globus", "ranglisten-wipo.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print("%s: %d Bytes, %d Wirtschaften" % (ziel, os.path.getsize(ziel), len(werte)))


def main():
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit("Aufruf: wipo_innovation.py holen <Ordner> | wipo_innovation.py bauen <Ordner> --stand=JJJJ-MM-TT")
    if sys.argv[1] == "holen":
        holen(sys.argv[2])
        return
    stand = next((a.split("=", 1)[1] for a in sys.argv[3:] if a.startswith("--stand=")), None)
    if not stand:
        raise SystemExit("--stand=JJJJ-MM-TT fehlt (Datum der Datei laut Quelle)")
    bauen(sys.argv[2], stand)


if __name__ == "__main__":
    main()
