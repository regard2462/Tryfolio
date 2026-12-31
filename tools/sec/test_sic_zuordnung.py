# -*- coding: utf-8 -*-
"""Tests for tools/sec/sic_zuordnung.py without network (python -I -m unittest tools/sec/test_sic_zuordnung.py)."""
import json
import os
import sys
import unittest

HIER = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HIER)
import sic_zuordnung as sz  # noqa: E402


class SicZuordnungTest(unittest.TestCase):
    def test_frames_kennungen(self):
        text = json.dumps({"data": [{"cik": 320193, "val": 1}, {"cik": "70858", "val": 2}, {"val": 3}, {"cik": "x"}]})
        self.assertEqual(sz.kennungen_aus_frames(text), {320193, 70858})
        self.assertEqual(sz.kennungen_aus_frames("kein json"), set())

    def test_firma_aus_meldungen(self):
        text = json.dumps({"cik": "0000320193", "sic": "3571", "tickers": ["AAPL"], "exchanges": ["Nasdaq", None]})
        self.assertEqual(sz.firma_aus_meldungen(text), {"cik": 320193, "sic": "3571", "t": ["AAPL"], "e": ["Nasdaq"]})
        ohne = sz.firma_aus_meldungen(json.dumps({"cik": 5, "sic": "", "tickers": []}))
        self.assertEqual(ohne["sic"], "")
        self.assertIsNone(sz.firma_aus_meldungen("{"))

    def test_zuordnung_text(self):
        firmen = [
            {"cik": 2, "sic": "6022", "t": ["B"], "e": []},
            {"cik": 1, "sic": "3571", "t": ["A"], "e": []},
            {"cik": 3, "sic": "3571", "t": [], "e": []},       # without ticker
            {"cik": 4, "sic": "", "t": ["D"], "e": []},          # without SIC
            {"cik": 1, "sic": "3571", "t": ["A"], "e": []},     # duplicate
        ]
        text = sz.zuordnung_text(firmen, "2026-12-08")
        zeilen = [z for z in text.splitlines() if not z.startswith("#")]
        self.assertEqual(zeilen, ["1,3571", "2,6022"])
        self.assertIn("# vollstaendig: ja", text)
        self.assertIn("# vollstaendig: nein", sz.zuordnung_text(firmen, "2026-12-08", vollstaendig=False))


if __name__ == "__main__":
    unittest.main()
