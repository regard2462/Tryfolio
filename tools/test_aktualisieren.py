import datetime
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import aktualisieren as a  # noqa: E402


def liste(n):
    return list(range(1, n + 1))


def datei(stand, n, **extra):
    o = {}
    if stand is not None:
        o["stand"] = stand
    o["a"] = liste(n)
    o.update(extra)
    return json.dumps(o, separators=(",", ":")).encode("utf-8")


# Dieselben Vektoren wie app/src/test/java/app/tryfolio/engine/Fassung083DatenstandTest.kt
class Regeln(unittest.TestCase):
    def test_zeilen(self):
        self.assertEqual(5, a.zeilen({"a": [1, 2, 3], "b": {"x": 1, "y": 2}, "c": "text"}))
        self.assertEqual(1, a.zeilen({"stand": "2026-11-01"}))
        self.assertEqual(0, a.zeilen(None))

    def test_stand(self):
        self.assertEqual("2026-11-17", a.stand_von({"stand": "2026-11-17"}))
        self.assertEqual("2026-10-01", a.stand_von({"stand": "2026-10"}))
        self.assertEqual("2026-06-30", a.stand_von({"stichtag": "2026-06-30"}))
        self.assertEqual("", a.stand_von({"stand": "gestern"}))
        self.assertEqual("", a.stand_von({"a": [1]}))

    def test_alter(self):
        h = datetime.date(2026, 11, 23)
        self.assertEqual(6, a.alter_tage("2026-11-17", h))
        self.assertEqual(53, a.alter_tage("2026-10-01", h))
        self.assertEqual(0, a.alter_tage("2026-11-23", h))
        self.assertIsNone(a.alter_tage("", h))
        self.assertIsNone(a.alter_tage("unlesbar", h))

    def test_plausibel_ok(self):
        self.assertTrue(a.plausibel(datei("2026-11-01", 100), datei("2026-11-20", 120), 50, ["a"])[0])

    def test_form(self):
        self.assertEqual("kein JSON-Objekt", a.plausibel(None, b"[1,2]")[1])
        self.assertEqual("kein JSON-Objekt", a.plausibel(None, b"<html>")[1])
        self.assertFalse(a.plausibel(None, datei("2026-11-20", 10), 1, ["b"])[0])
        self.assertFalse(a.plausibel(None, datei("2026-11-20", 10), 400)[0])
        self.assertTrue(a.plausibel(None, datei("2026-11-20", 400), 400)[0])

    def test_zeilen_fall(self):
        self.assertTrue(a.plausibel(datei("2026-11-01", 100), datei("2026-11-20", 70))[0])
        self.assertFalse(a.plausibel(datei("2026-11-01", 100), datei("2026-11-20", 69))[0])

    def test_groesse(self):
        alt = datei("2026-11-01", 10, text="x" * 1000)
        self.assertEqual("Groesse", a.plausibel(alt, datei("2026-11-20", 10))[1][:7])
        self.assertTrue(a.plausibel(alt, datei("2026-11-20", 10, text="x" * 600))[0])

    def test_stand(self):
        self.assertFalse(a.plausibel(datei("2026-11-17", 10), datei("2026-11-16", 10))[0])
        self.assertTrue(a.plausibel(datei("2026-11-17", 10), datei("2026-11-17", 10))[0])
        self.assertFalse(a.plausibel(datei("2026-11-17", 10), datei(None, 10))[0])
        self.assertTrue(a.plausibel(datei(None, 10), datei(None, 10))[0])
        self.assertTrue(a.plausibel(datei("2026-10", 10), datei("2026-11", 10))[0])
        self.assertFalse(a.plausibel(datei("2026-11", 10), datei("2026-10", 10))[0])

    def test_ergebnis(self):
        self.assertEqual("unveraendert", a.ergebnis_art(b"x", b"x"))
        self.assertEqual("OK", a.ergebnis_art(b"x", b"y"))
        self.assertEqual("OK", a.ergebnis_art(None, b"y"))


class CopytradingB6(unittest.TestCase):
    def test_senat_quelle_auf_mit_spiegel(self):
        spec = a.EIGEN["senat"]
        self.assertEqual("frei", spec["lizenz"][0])
        self.assertIn("kadoa-org/congress-trading-monitor", spec["quelle"])
        self.assertNotIn("gesperrt", spec)
        self.assertEqual(["raw.githubusercontent.com"], spec["hosts"])

    def test_senat_spiegel_vereinen(self):
        basis = {
            "stand": "2026-10-15",
            "quelle": "U.S. Senate, Electronic Financial Disclosures (efdsearch.senate.gov)",
            "meldungen": [
                {
                    "id": "11111111-1111-1111-1111-111111111111",
                    "vorname": "Sheldon",
                    "nachname": "Whitehouse",
                    "amt": "Whitehouse, Sheldon (Senator)",
                    "eingang": "2026-10-01",
                    "titel": "Periodic Transaction Report",
                    "papier": False,
                    "geschaefte": [],
                }
            ],
        }
        spiegel = [
            # Bereits bekannte UUID: muss dedupliziert werden
            {
                "id": "senate_11111111-1111-1111-1111-111111111111_t0",
                "chamber": "senate",
                "filing_date": "2026-10-01",
                "transaction_date": "2026-09-20",
                "transaction_type": "Purchase",
                "amount_range_low": 1001,
                "amount_range_high": 15000,
                "ticker": "MSFT",
                "asset_name": "Microsoft",
                "filer_id": "senate_sheldon_whitehouse",
                "filer_name": "Sheldon Whitehouse",
            },
            # House-Eintrag: darf nicht uebernommen werden
            {
                "id": "house_22222222-2222-2222-2222-222222222222_t0",
                "chamber": "house",
                "filing_date": "2026-11-10",
                "transaction_date": "2026-11-01",
                "transaction_type": "Purchase",
                "amount_range_low": 1001,
                "amount_range_high": 15000,
                "ticker": "AAPL",
                "asset_name": "Apple",
                "filer_name": "Someone",
            },
            # Neue Senatsmeldung fuer bekannten Senator
            {
                "id": "senate_33333333-3333-3333-3333-333333333333_t0",
                "chamber": "senate",
                "doc_url": "https://efdsearch.senate.gov/search/view/ptr/33333333-3333-3333-3333-333333333333/",
                "filing_date": "2026-11-18",
                "transaction_date": "2026-11-12",
                "owner": "Spouse",
                "transaction_type": "Sale (Partial)",
                "amount_range_low": 15001,
                "amount_range_high": 50000,
                "ticker": "nvda",
                "asset_name": "NVIDIA Corp",
                "asset_type": "Stock",
                "filer_id": "senate_sheldon_whitehouse",
                "filer_name": "SHELDON WHITEHOUSE",
            },
        ]
        out = a.senat_spiegel_vereinen(basis, spiegel, datetime.date(2026, 11, 24))
        self.assertEqual("2026-11-18", out["stand"])
        self.assertEqual(2, len(out["meldungen"]))
        neu = out["meldungen"][0]
        self.assertEqual("33333333-3333-3333-3333-333333333333", neu["id"])
        self.assertEqual("Sheldon", neu["vorname"])
        self.assertEqual("Whitehouse", neu["nachname"])
        self.assertEqual("T", neu["geschaefte"][0]["a"])
        self.assertEqual("SP", neu["geschaefte"][0]["i"])
        self.assertEqual("NVDA", neu["geschaefte"][0]["k"])

    def test_amf_statische_ressource_ohne_gesperrten_pfad(self):
        amf_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), "amf")
        sys.path.insert(0, amf_dir)
        try:
            import holen as amf_holen
        finally:
            sys.path.remove(amf_dir)
        self.assertNotIn("/api/1/datasets/r/", a.EIGEN["leer_fr"]["quelle"])
        self.assertNotIn("gesperrt", a.EIGEN["leer_fr"])
        meta = {
            "resources": [
                {
                    "id": amf_holen.RESSOURCE_ID,
                    "format": "csv",
                    "url": "https://static.data.gouv.fr/resources/amf/export.csv",
                }
            ]
        }
        self.assertEqual("https://static.data.gouv.fr/resources/amf/export.csv", amf_holen.ressource_url_aus_dataset(meta))
        gesperrt_meta = {
            "resources": [
                {
                    "id": amf_holen.RESSOURCE_ID,
                    "format": "csv",
                    "url": "https://www.data.gouv.fr/api/1/datasets/r/" + amf_holen.RESSOURCE_ID,
                }
            ]
        }
        with self.assertRaises(ValueError):
            amf_holen.ressource_url_aus_dataset(gesperrt_meta)


if __name__ == "__main__":
    unittest.main()
