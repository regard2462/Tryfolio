#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Checks whether the file assets/indikatoren/finder_top20.json has to be rebuilt (release chain, datenaktuell.sh).

  python -I tools/finder_top20_faellig.py            exit 0: due (a month has passed since the data date or file missing), 1: up to date
  python -I tools/finder_top20_faellig.py --alter    show date and age, exit 1 if older than 35 days

The build itself is the Gradle tool :desktop:finderTop20 (old reference dates stay frozen, new ones are added).
Fetches nothing and writes nothing.
"""
import datetime
import json
import os
import sys

WURZEL = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
DATEI = os.path.join(WURZEL, "app", "src", "main", "assets", "indikatoren", "finder_top20.json")
FRIST_TAGE = 35


def stand():
    """Creation date (YYYY-MM-DD) from the header of the file or ''."""
    try:
        with open(DATEI, "rb") as f:
            anfang = f.read(200_000).decode("utf-8", "replace")
        k = anfang.find('"stand":"')
        return anfang[k + 9:k + 19] if k >= 0 else ""
    except OSError:
        return ""


def main(argv):
    heute = datetime.date.today()
    s = stand()
    try:
        alter = (heute - datetime.date.fromisoformat(s)).days
    except ValueError:
        alter = None
    if "--alter" in argv:
        print("%-44s %-10s %5s  Frist %d" % ("indikatoren/finder_top20.json", s or "-", "-" if alter is None else alter, FRIST_TAGE))
        return 1 if alter is None or alter > FRIST_TAGE else 0
    if alter is None:
        return 0
    stichtag = datetime.date.fromisoformat(s)
    return 0 if (stichtag.year, stichtag.month) < (heute.year, heute.month) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
