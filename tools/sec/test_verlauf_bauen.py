# -*- coding: utf-8 -*-
"""Tests for verlauf_bauen.py (python -m unittest tools/sec/test_verlauf_bauen.py): quarter ends, moves, series."""
import os
import sys
import unittest

HIER = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HIER)
import verlauf_bauen as vb  # noqa: E402


class FesteKurse:
    """Prices per ticker as a function of the day (without network)."""

    def __init__(self, f):
        self.f = f

    def am(self, sym, d):
        return self.f(sym, d)

    def reihe(self, sym):
        return (list(range(vb.tag("2021-09-01"), vb.tag("2022-04-30"))), {})


def pos(k, wert, stueck, cusip=None, name=None):
    return {"name": name or k, "kuerzel": k, "cusip": cusip or k, "wert": float(wert), "stueck": float(stueck), "art": "aktie"}


class Hilfen(unittest.TestCase):
    def test_vierteljahre(self):
        self.assertEqual(vb.vierteljahre("2021-06-30", "2022-03-31"), ["2021-06-30", "2021-09-30", "2021-12-31", "2022-03-31"])
        self.assertEqual(vb.vierteljahre("2021-09-30", "2022-01-15"), ["2021-09-30", "2021-12-31"])

    def test_bewegungen_neu_raus_mehr_weniger(self):
        alt = {"pos": [pos("A", 100, 10), pos("B", 50, 5), pos("C", 40, 4)]}
        neu = {"pos": [pos("A", 300, 20), pos("C", 20, 2), pos("D", 70, 7)]}
        b = {x[0]: x for x in vb.bewegungen(neu, alt, None)}
        self.assertEqual(b["A"][2:], ["mehr", 100.0, 150.0])      # Share count doubled, 10 shares times 15 dollars
        self.assertEqual(b["B"][2:], ["raus", -100, -50.0])
        self.assertEqual(b["C"][2:], ["weniger", -50.0, -20.0])
        self.assertEqual(b["D"][2:], ["neu", None, 70.0])

    def test_reihe_haelt_bestand_bis_zum_naechsten_stichtag(self):
        # Price of X rises by 1 percent per day, Y stays: first quarter X, second quarter Y
        t0 = vb.tag("2021-12-31")

        def kurs(sym, d):
            return 100.0 * (1.01 ** (d - t0)) if sym == "X" else (50.0 if sym == "Y" else 1.1)
        k = FesteKurse(kurs)
        q = [{"stichtag": "2021-12-31"}, {"stichtag": "2022-01-14"}]
        wahl = [([("X", pos("X", 100, 1))], 1.0), ([("Y", pos("Y", 50, 1))], 1.0)]
        r = vb.reihe_bauen(q, wahl, k, k, vb.tag("2022-01-28"))
        self.assertEqual(r["t"][0], "2021-12-31")
        self.assertEqual(r["usd"][0], 100.0)
        # up to 14.01. two weeks with X (14 days at 1 percent), flat afterwards
        self.assertAlmostEqual(r["usd"][r["t"].index("2022-01-14")], 100 * 1.01 ** 14, places=1)
        self.assertAlmostEqual(r["usd"][-1], 100 * 1.01 ** 14, places=1)
        self.assertEqual(len(r["t"]), len(r["eur"]))


if __name__ == "__main__":
    unittest.main()
