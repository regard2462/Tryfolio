# -*- coding: utf-8 -*-
# Tests for wipo_innovation.py and damodaran_laender.py with small, self-built XLSX files (no network fetches).
# Invocation in the repo folder: python -I tools/daten/test_laender_indizes.py
import os
import sys
import tempfile
import unittest
import zipfile
from xml.sax.saxutils import escape

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import damodaran_laender  # noqa: E402
import fatf_listen  # noqa: E402
import laender_namen  # noqa: E402
import wipo_innovation  # noqa: E402
import xlsx_lesen  # noqa: E402


def spalte(i):
    s = ""
    i += 1
    while i:
        i, r = divmod(i - 1, 26)
        s = chr(65 + r) + s
    return s


def xlsx_schreiben(pfad, blaetter):
    """Writes {sheet name: [[cell, ...], ...]} as XLSX with texts (numbers as text, as xlsx_lesen delivers them)."""
    with zipfile.ZipFile(pfad, "w") as z:
        z.writestr("[Content_Types].xml", "<Types xmlns='http://schemas.openxmlformats.org/package/2006/content-types'/>")
        sheets = "".join("<sheet name='%s' sheetId='%d' r:id='rId%d'/>" % (escape(n), i + 1, i + 1) for i, n in enumerate(blaetter))
        z.writestr("xl/workbook.xml", "<workbook xmlns='http://schemas.openxmlformats.org/spreadsheetml/2006/main' "
                   "xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><sheets>%s</sheets></workbook>" % sheets)
        rels = "".join("<Relationship Id='rId%d' Target='worksheets/s%d.xml'/>" % (i + 1, i + 1) for i in range(len(blaetter)))
        z.writestr("xl/_rels/workbook.xml.rels", "<Relationships xmlns='http://schemas.openxmlformats.org/package/2006/relationships'>%s</Relationships>" % rels)
        for i, zeilen in enumerate(blaetter.values()):
            xml = ""
            for r, zeile in enumerate(zeilen):
                zellen = "".join("<c r='%s%d' t='inlineStr'><is><t>%s</t></is></c>" % (spalte(c), r + 1, escape(str(w))) for c, w in enumerate(zeile) if w != "")
                xml += "<row r='%d'>%s</row>" % (r + 1, zellen)
            z.writestr("xl/worksheets/s%d.xml" % (i + 1), "<worksheet xmlns='http://schemas.openxmlformats.org/spreadsheetml/2006/main'><sheetData>%s</sheetData></worksheet>" % xml)


class Xlsx(unittest.TestCase):
    def test_leere_zellen_behalten_ihre_spalte(self):
        with tempfile.TemporaryDirectory() as t:
            p = os.path.join(t, "a.xlsx")
            xlsx_schreiben(p, {"Blatt": [["a", "", "c"], ["", "x"]]})
            self.assertEqual(xlsx_lesen.blaetter(p)["Blatt"], [["a", "", "c"], ["", "x"]])


class Namen(unittest.TestCase):
    def test_zuordnung(self):
        n = laender_namen.Namen()
        self.assertEqual(n.a3("Germany"), "DEU")
        self.assertEqual(n.a3("Korea"), "KOR")
        self.assertEqual(n.a3("Congo (Democratic Republic of)"), "COD")
        self.assertEqual(n.a3("Côte d'Ivoire"), "CIV")
        self.assertIsNone(n.a3("Abu Dhabi"))

    def test_unbekannter_name_bricht_ab(self):
        with self.assertRaises(SystemExit):
            laender_namen.Namen().a3("Atlantis")


class Wipo(unittest.TestCase):
    def daten(self, zeilen):
        kopf = ["ISO3", "ECONOMY_NAME", "NUM", "NAME", "DATAYR", "VALUE_SCREEN", "SCORE", "RANK"]
        return {"Data": [kopf] + zeilen}

    def test_liest_nur_den_gesamtwert(self):
        with tempfile.TemporaryDirectory() as t:
            p = os.path.join(t, "g.xlsx")
            zeilen = []
            namen = laender_namen.Namen()
            codes = sorted(namen.codes)[:140]
            for i, a in enumerate(codes):
                zeilen.append([a, a, "", "Global Innovation Index", "", "", str(70 - i * 0.3), str(i + 1)])
                zeilen.append([a, a, "IN", "Innovation inputs", "", "", "50", "9"])
            xlsx_schreiben(p, self.daten(zeilen))
            aus = wipo_innovation.lesen(p)
            self.assertEqual(len(aus), 140)
            self.assertAlmostEqual(aus[codes[0]][0], 70.0)
            self.assertEqual(aus[codes[1]][1], 2)

    def test_verschobene_spalten_brechen_ab(self):
        with tempfile.TemporaryDirectory() as t:
            p = os.path.join(t, "g.xlsx")
            xlsx_schreiben(p, {"Data": [["ISO3", "NAME", "NUM", "ECONOMY_NAME", "DATAYR", "VALUE_SCREEN", "SCORE", "RANK"]]})
            with self.assertRaises(SystemExit):
                wipo_innovation.lesen(p)


class Damodaran(unittest.TestCase):
    def blatt(self, ratings, frontier):
        z = [["Country and Equity Risk Premiums"], ["Date of update:", "44561"],
             ["Enter the current risk premium for a mature equity market", "", "", "", "0.0423"],
             ["Enter the current risk premium for the US =", "", "", "", "0.0446"],
             [""], [""],
             ["Country", "Africa", "Moody's rating", "Rating-based Default Spread", "Total Equity Risk Premium", "Country Risk Premium"]]
        z += ratings
        z += [["Frontier Markets (no sovereign ratings)"], ["Country", "PRS Composite Risk Score", "ERP", "CRP", "Default Spread"]]
        z += frontier
        return {"ERPs by country": z}

    def test_beide_bloecke_und_prozent(self):
        with tempfile.TemporaryDirectory() as t:
            p = os.path.join(t, "c.xlsx")
            r = [["Germany", "Western Europe", "Aaa", "0", "0.0423", "0"],
                 ["Bulgaria", "Eastern Europe", "Baa1", "0.0135839", "0.0629935", "0.0206935"],
                 ["Abu Dhabi", "Middle East", "Aa2", "0.0041", "0.0486", "0.0063"]]
            f = [["Russia", "70.25", "0.0812525", "0.0389525", "0.0255698"]]
            # enough rows for the minimum count: further countries with the same value
            namen = laender_namen.Namen()
            for a in sorted(namen.codes - {"DEU", "BGR", "RUS"})[:160]:
                nm = next(k for k, v in namen.nach_name.items() if v == a)
                r.append([nm.title(), "x", "Ba1", "0.02", "0.06", "0.02"])
            xlsx_schreiben(p, self.blatt(r, f))
            reife, us, aus = damodaran_laender.lesen(p)
            self.assertEqual((reife, us), (4.23, 4.46))
            self.assertEqual(aus["DEU"], [0.0, 4.23, 0.0, 0])
            self.assertEqual(aus["BGR"], [2.07, 6.3, 1.36, 0])
            self.assertEqual(aus["RUS"], [3.9, 8.13, 2.56, 1])
            self.assertNotIn("Abu Dhabi", aus)
            self.assertEqual(len(aus), 163)

    def test_verschobene_spalten_brechen_ab(self):
        with tempfile.TemporaryDirectory() as t:
            p = os.path.join(t, "c.xlsx")
            b = self.blatt([["Germany", "x", "Aaa", "0", "0.04", "0"]], [])
            b["ERPs by country"][6][5] = "Anderer Name"
            xlsx_schreiben(p, b)
            with self.assertRaises(SystemExit):
                damodaran_laender.lesen(p)

    def test_unbekanntes_land_bricht_ab(self):
        with tempfile.TemporaryDirectory() as t:
            p = os.path.join(t, "c.xlsx")
            xlsx_schreiben(p, self.blatt([["Atlantis", "x", "Aaa", "0", "0.04", "0"]], []))
            with self.assertRaises(SystemExit):
                damodaran_laender.lesen(p)


GRAU = """<html><h1>Jurisdictions under Increased Monitoring 30 October 2026</h1><h4>Publication details</h4>
<h3>angola</h3><h3>BOsnia and Herzegovina</h3><h2>Kuwait</h2><h3>lao pdr</h3><h3>virgin islands (uk)</h3><h3>kenya</h3>
<h3>vietnam</h3><h3>haiti</h3><h3>iraq</h3><h3>lebanon</h3><h3>nEPAL</h3><h3>south sudan</h3><h3>Syria</h3><h3>yemen</h3>
<h4>Jurisdictions No Longer subject to Increased Monitoring By The FATF</h4><h3>Bulgaria</h3><h3>Monaco</h3>
<h3>Related materials</h3></html>"""

SCHWARZ = """<html><h1>High-Risk Jurisdictions subject to a Call for Action - 30 October 2026</h1>
<p><a href="/en/countries/detail/DPRK.html">Democratic Republic of Korea</a><br /><a href="/en/countries/detail/iran.html">Iran</a></p>
<p><a href="/en/countries/detail/Myanmar.html">Myanmar</a></p>
<h2>Jurisdictions subject to a FATF call on its members and other jurisdictions to apply countermeasures</h2>
<h3>Democratic People's Republic of Korea (DPRK)</h3><h3>Iran</h3>
<h2>Jurisdiction subject to a FATF call to apply enhanced due diligence</h2><h3>Related materials</h3></html>"""


class Fatf(unittest.TestCase):
    def test_graue_liste_ohne_entfernte_laender(self):
        codes = fatf_listen.graue_liste(GRAU, laender_namen.Namen())
        self.assertEqual(len(codes), 14)
        for a in ("AGO", "BIH", "KWT", "LAO", "VGB", "KEN", "VNM"):
            self.assertIn(a, codes)
        self.assertNotIn("BGR", codes)
        self.assertNotIn("MCO", codes)

    def test_schwarze_liste_in_zwei_stufen(self):
        gegen, sorgfalt = fatf_listen.schwarze_liste(SCHWARZ, laender_namen.Namen())
        self.assertEqual(sorted(gegen), ["IRN", "PRK"])
        self.assertEqual(sorgfalt, ["MMR"])

    def test_tag_aus_der_ueberschrift(self):
        self.assertEqual(fatf_listen.tag(GRAU), "2026-10-30")
        self.assertEqual(fatf_listen.tag(SCHWARZ), "2026-10-30")
        with self.assertRaises(SystemExit):
            fatf_listen.tag("<h1>Ohne Datum</h1>")

    def test_unbekanntes_land_bricht_ab(self):
        with self.assertRaises(SystemExit):
            fatf_listen.graue_liste(GRAU.replace("<h3>kenya</h3>", "<h3>atlantis</h3>"), laender_namen.Namen())

    def test_fehlender_abschnitt_bricht_ab(self):
        with self.assertRaises(SystemExit):
            fatf_listen.graue_liste(GRAU.replace("Jurisdictions No Longer", "Etwas anderes"), laender_namen.Namen())


if __name__ == "__main__":
    unittest.main()
