# -*- coding: utf-8 -*-
# Tests for damodaran_firmen.py with made-up rows (no network fetches).
# Invocation in the repo folder: python -I tools/daten/test_damodaran_firmen.py
import io
import os
import sys
import tempfile
import unittest
import urllib.error
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import damodaran_firmen as df  # noqa: E402

KOPF = ["Company Name", "Exchange:Ticker", "Industry Group", "Primary Sector", "SIC Code", "Country", "Broad Group", "Sub Group"]


def z(name, code, branche, land="United States"):
    return [name + " (" + code + ")", code, branche, "Sektor", "1000", land, "Gruppe", "Untergruppe"]


ZEILEN = [
    KOPF,
    z("Beispiel Handel AG", "NYSE:BSPH", "Retail (General)"),
    z("Alpha Markt, Inc.", "NasdaqGS:ALPH", "Retail (General)"),
    z("beta Laden Corp.", "OTCPK:BETA", "Retail (General)"),
    z("Fremde Kette plc", "LSE:FREM", "Retail (General)", "United Kingdom"),
    z("Klasse Holding Inc.", "NYSE:KLS.B", "Software (System & Application)"),
    ["Ohne Suffix Inc.", "NYSE:OHNE", "Software (System & Application)", "Sektor", "1", "United States", "g", "u"],
    ["Namenlos Fonds", "", "Software (System & Application)", "Sektor", "1", "United States", "g", "u"],
]


class FirmenTest(unittest.TestCase):
    def test_nur_us_firmen_nach_branche_sortiert(self):
        je = df.firmen_aus_zeilen(ZEILEN)
        self.assertEqual(list(je), ["Retail (General)", "Software (System & Application)"])
        self.assertEqual([f[0] for f in je["Retail (General)"]], ["Alpha Markt, Inc.", "Beispiel Handel AG", "beta Laden Corp."])
        self.assertNotIn("Fremde Kette plc", [f[0] for v in je.values() for f in v])

    def test_suffix_der_boerse_faellt_weg_der_name_bleibt_ganz(self):
        je = df.firmen_aus_zeilen(ZEILEN)
        self.assertEqual(je["Retail (General)"][0], ["Alpha Markt, Inc.", "NasdaqGS:ALPH"])
        namen = [f[0] for f in je["Software (System & Application)"]]
        self.assertIn("Ohne Suffix Inc.", namen)
        self.assertIn("Klasse Holding Inc.", namen)

    def test_firma_ohne_kuerzel_bleibt_in_der_liste(self):
        je = df.firmen_aus_zeilen(ZEILEN)
        self.assertIn(["Namenlos Fonds", ""], je["Software (System & Application)"])

    def test_verschobener_kopf_bricht_ab(self):
        falsch = [["Name", "Code"]] + ZEILEN[1:]
        with self.assertRaises(SystemExit):
            df.firmen_aus_zeilen(falsch)

    def test_abgleich_nennt_abweichende_branchen(self):
        je = df.firmen_aus_zeilen(ZEILEN)
        self.assertEqual(df.abgleich(je, {"Retail (General)": 3, "Software (System & Application)": 3}), [])
        self.assertEqual(df.abgleich(je, {"Retail (General)": 4}), [("Retail (General)", 4, 3)])
        self.assertEqual(df.abgleich(je, {"Leer": 2}), [("Leer", 2, 0)])

    def test_jahr_der_ausgabe(self):
        self.assertEqual(df.jahr_der_ausgabe("2026-01-08"), 2025)
        self.assertEqual(df.jahr_der_ausgabe("2026-07-09"), 2026)

    def test_pruefen_lehnt_zu_kleine_dateien_ab(self):
        with self.assertRaises(SystemExit):
            df.pruefen(df.firmen_aus_zeilen(ZEILEN))


class AbrufTest(unittest.TestCase):
    def test_sperre_bricht_mit_code_3_ab_ohne_zweiten_versuch(self):
        fehler = urllib.error.HTTPError("https://beispiel.test/x.xlsx", 429, "Too Many", {}, io.BytesIO(b""))
        with tempfile.TemporaryDirectory() as ordner, mock.patch.object(df.urllib.request, "urlopen", side_effect=fehler) as m:
            with self.assertRaises(SystemExit) as e:
                df.holen(ordner)
            self.assertEqual(e.exception.code, 3)
            self.assertEqual(m.call_count, 1)

    def test_holen_schreibt_datei_und_ausgabe(self):
        class Antwort:
            headers = {"Last-Modified": "Thu, 08 Jan 2026 19:29:17 GMT"}

            def read(self):
                return b"PK-test"

            def __enter__(self):
                return self

            def __exit__(self, *a):
                return False

        with tempfile.TemporaryDirectory() as ordner, mock.patch.object(df.urllib.request, "urlopen", return_value=Antwort()):
            df.holen(ordner)
            self.assertEqual(open(os.path.join(ordner, df.DATEI), "rb").read(), b"PK-test")
            self.assertIn("2026-01-08", open(os.path.join(ordner, df.KOPF_DATEI), encoding="utf-8").read())


if __name__ == "__main__":
    unittest.main()
