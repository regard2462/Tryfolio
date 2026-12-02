# -*- coding: utf-8 -*-
"""Tests fuer die Auswertung einer 13F-Meldung (python -m unittest tools/sec/test_investoren_holen.py).

Dieselben Faelle und dieselben erwarteten Zahlen prueft in der App Fassung081DatenstandTest gegen Edgar13f.tabelle und
Edgar13f.quartalGekappt (app/src/test/resources/sec13f): eine Rechenregel, zwei Wege, gleiche Ergebnisse. Die erwartete Datei
wird mit `python -I tools/sec/test_investoren_holen.py --erzeugen` neu geschrieben und dann von Hand gegengeprueft.
"""
import json
import os
import sys
import unittest

HIER = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HIER)
import investoren_holen as ih  # noqa: E402

RES = os.path.normpath(os.path.join(HIER, "..", "..", "app", "src", "test", "resources", "sec13f"))


def lesen(name):
    with open(os.path.join(RES, name), encoding="utf-8") as f:
        return f.read()


def rechnen():
    faelle = json.loads(lesen("probe_faelle.json"))
    karte = faelle["kuerzel"]
    aus = []
    for fall in faelle["faelle"]:
        voll, _ = ih.auswerten(lesen(fall["xml"]), fall["stichtag"], lambda c: karte.get(c), fall["referenz"])
        aus.append({"name": fall["name"], "quartal": ih.quartal(voll, fall["stichtag"], fall["eingang"], fall["grenze"])})
    return aus


class Auswertung(unittest.TestCase):
    def test_gleiche_zahlen_wie_die_app(self):
        erwartet = json.loads(lesen("probe_erwartet.json"))
        self.assertEqual(json.loads(json.dumps(rechnen())), erwartet)

    def test_kappung_rechnet_summe_vor_dem_kappen(self):
        q = {f["name"]: f["quartal"] for f in rechnen()}["dollar_mit_bezug"]
        self.assertEqual(len(q["positionen"]), 3)
        self.assertEqual(q["summe"], 9_400_000.0)  # Aktien und Anleihen der ganzen Tabelle, Optionen nicht

    def test_tausend_dollar_werden_erkannt(self):
        q = {f["name"]: f["quartal"] for f in rechnen()}
        self.assertEqual(q["tausend_mit_bezug"]["summe"], 8_650_000.0)
        self.assertEqual(q["tausend_ohne_bezug"]["summe"], 8_650_000.0)
        self.assertEqual(len(q["tausend_ohne_bezug"]["positionen"]), 2)

    def test_eigene_grenze_je_anleger(self):
        self.assertEqual(ih.KAPPUNG_JE_ID.get("dalio"), 50)
        self.assertEqual(ih.KAPPUNG, 300)


if __name__ == "__main__":
    if "--erzeugen" in sys.argv:
        with open(os.path.join(RES, "probe_erwartet.json"), "w", encoding="utf-8", newline="\n") as f:
            json.dump(rechnen(), f, ensure_ascii=False, indent=1)
            f.write("\n")
        print("geschrieben")
    else:
        unittest.main()
