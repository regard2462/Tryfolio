# Updates the time zones in boersen.json from the Factbook without rebuilding the other fields (no network needed).
#   python tools/politik/zeitzonen_nachziehen.py --roh ORDNER_FACTBOOK
# Affects only entries with source "cia" for the time zone. Both copies (assets and daten) are written byte-identically.
import argparse
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bauen  # noqa: E402
import boersenliste  # noqa: E402
import institutionen  # noqa: E402


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--roh", required=True)
    a = ap.parse_args()
    holer = bauen.Holer(a.roh)
    factbook, _ = bauen.factbook_laden(holer, bauen.karten_namen())
    pfad = os.path.join(institutionen.repo(), "app", "src", "main", "assets", "globus", "boersen.json")
    with open(pfad, encoding="utf-8") as f:
        datei = json.load(f)
    neu = 0
    for a3, e in datei["l"].items():
        b = e.get("b")
        if not b or (b.get("q") or {}).get("tz") != "cia":
            continue
        tz = boersenliste.zeitzone_land(a3, factbook.get(a3))
        if tz and tz != b.get("tz"):
            print("  %s %s -> %s" % (a3, b.get("tz"), tz))
            b["tz"] = tz
            neu += 1
    institutionen.ausgeben("boersen.json", datei)
    print("geaendert: %d (Abrufe: %d)" % (neu, holer.zahl))


if __name__ == "__main__":
    main()
