#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Prueft, ob die Datei assets/indikatoren/finder_top20.json neu gebaut werden muss (Release-Kette, datenaktuell.sh).

  python -I tools/finder_top20_faellig.py            Ausgang 0: faellig (Monat seit dem Stand vergangen oder Datei fehlt), 1: aktuell
  python -I tools/finder_top20_faellig.py --alter    Stand und Alter zeigen, Ausgang 1 bei Alter ueber 35 Tagen

Der Bau selbst ist das Gradle-Werkzeug :desktop:finderTop20 (alte Stichtage bleiben eingefroren, neue kommen dazu).
Ruft nichts ab und schreibt nichts.
"""
import datetime
import json
import os
import sys

WURZEL = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
DATEI = os.path.join(WURZEL, "app", "src", "main", "assets", "indikatoren", "finder_top20.json")
FRIST_TAGE = 35


def stand():
    """Erzeugungstag (JJJJ-MM-TT) aus dem Kopf der Datei oder ''."""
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
