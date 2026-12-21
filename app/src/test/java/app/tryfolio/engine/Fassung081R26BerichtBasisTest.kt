package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// round 26: period and basis next to the figures, plain text instead of abbreviations, names and roles consistent, glossary complete.
class Fassung081R26BerichtBasisTest {

    private fun jahr(ende: String, f: Double) = Qualitaet.Jahr(
        ende = ende, umsatz = 1000.0 * f, nettogewinn = 100.0 * f, bilanzsumme = 2000.0, verbindlichkeiten = 800.0, cashflow = 150.0 * f,
        umlaufvermoegen = 900.0, kurzfristSchulden = 400.0, langfristSchulden = 300.0, aktien = 100.0,
    )

    private fun alle(d: ExportDaten, de: Boolean = true) = ExportBericht.bericht(d, de).flatMap { it.befehle.filterIsInstance<SeitenText>() }.map { it.text }

    private fun voll(): ExportDaten = ExportDaten(
        symbol = "TST", name = "Testfirma", waehrung = "USD", kurs = 100.0, stand = "22.11.2026 12:00", jahreWaehrung = "USD",
        jahre = listOf(jahr("2024-01-31", 1.0), jahr("2025-01-31", 1.5), jahr("2026-01-31", 2.0)),
        multiplikatoren = ExportDaten.Multiplikatoren(kgv = 20.0, kuv = 8.4, gewinnJeAktie = 5.0),
        modelle = listOf(ExportDaten.ModellZeile("Graham-Zahl", "36,94 USD", "", ExportBericht.margeText(-239.8, true), 36.94), ExportDaten.ModellZeile("DCF", "150 USD", "", "", 150.0)),
        urteil = ExportDaten.Urteil("Halten", 100.0, 0.1, "", "Methode", grund = "Warum Halten", anzahl = 2),
        analysten = ExportDaten.Analysten(20, 2.0, 80.0, 120.0, 150.0),
        waage = ExportDaten.WaageDaten(
            20,
            listOf(
                ExportDaten.WaagePunkt(true, 1.0, "Hohe Eigenkapitalrendite von 117 %"), ExportDaten.WaagePunkt(false, 1.0, "Bilanzzahlen auffällig (Beneish -1,29)"),
                ExportDaten.WaagePunkt(false, 0.5, "Insider verkaufen, 90 Tage (Insider-Trend -100)"), ExportDaten.WaagePunkt(false, 0.5, "Kongress verkauft, 90 Tage: 3 Verkäufe"),
            ),
        ),
        konzern = ExportDaten.KonzernDaten("Testfirma Inc.", (1..14).map { "Person $it" to "Mitglied des Board" }, 0, 0, null),
    )

    @Test fun zeitraeumeStehenBeiTabelleUndKennzahlen() {
        for (de in listOf(true, false)) {
            val t = alle(voll(), de)
            assertTrue(t.any { it.startsWith(ExportTexte.text(de, "bilanz.zeitraum", listOf(ExportFormat.iso("2026-01-31", de))).take(30)) })
            assertTrue(t.any { it.contains(ExportFormat.iso("2026-01-31", de)) && it.length > 40 })
        }
        // basis next to the number
        assertTrue(ExportTexte.text(true, "urteil.marge").contains("Median"))
        assertTrue(ExportTexte.text(true, "an.abstand").contains("Kurs"))
        assertTrue(ExportTexte.text(false, "urteil.marge").contains("median"))
        assertTrue(ExportTexte.text(false, "an.abstand").contains("price"))
    }

    @Test fun aenderungZumVortagStehtAufDerKurzuebersicht() {
        val d = ExportDaten(symbol = "T", name = "T", waehrung = "USD", kurs = 100.0, aenderung = -14.01, stand = "22.11.2026 12:00")
        for (de in listOf(true, false)) {
            val t = ExportBericht.kurzuebersicht(d, de).first().befehle.filterIsInstance<SeitenText>().map { it.text }
            assertTrue(t.contains(ExportTexte.text(de, "kurz.aenderungVortag")))
        }
    }

    @Test fun modellmargeUnterMinusHundertStehtAlsKlartext() {
        assertEquals("> 100 % über Modellwert", ExportBericht.margeText(-239.8, true))
        assertEquals("> 100% above model value", ExportBericht.margeText(-101.0, false))
        assertEquals("-31,6 %", ExportBericht.margeText(-31.6, true))
        assertEquals("+25 %", ExportBericht.margeText(25.0, true))
        assertEquals("-100 %", ExportBericht.margeText(-100.0, true))
    }

    @Test fun regionenAusgeschrieben() {
        assertEquals("Taiwan", ExportBericht.regionName("TW", true))
        assertEquals("Taiwan", ExportBericht.regionName("TW", false))
        assertEquals("Übrige Länder", ExportBericht.regionName("Other Countries", true))
        assertEquals("Other countries", ExportBericht.regionName("Other Countries", false))
        assertEquals("China", ExportBericht.regionName("CN", true))
        assertEquals("Singapur", ExportBericht.regionName("Singapur", true))
    }

    @Test fun namenUndRollenEinheitlich() {
        assertEquals("Jen Hsun Huang", ExportHilfen.nameEinheitlich("JEN Hsun Huang"))
        assertEquals("Donald F. Robertson Jr.", ExportHilfen.nameEinheitlich("Donald F Robertson Jr"))
        assertEquals("Donald F. Robertson Jr.", ExportHilfen.nameEinheitlich("Donald F. Robertson Jr."))
        assertEquals("Mark Stevens III", ExportHilfen.nameEinheitlich("Mark Stevens III"))
        assertEquals("Chefjurist und Corporate Secretary", ExportHilfen.titel("General Counsel and Sec", true))
        assertEquals("General Counsel and Secretary", ExportHilfen.titel("General Counsel and Sec", false))
    }

    @Test fun kgvVerlaufTraegtAchsenwerte() {
        val d = ExportDaten(
            symbol = "T", name = "T", waehrung = "USD", kurs = 100.0, stand = "22.11.2026 12:00",
            multiplikatoren = ExportDaten.Multiplikatoren(kgv = 13.5),
            historie = listOf(ExportDaten.Historie("KGV", List(8) { 20.5 + it * 10.0 }, 39.9, 13.5, "2023", "2026")),
        )
        val t = alle(d)
        assertTrue(t.contains("20,50×"))
        assertTrue(t.contains("90,50×"))
    }

    @Test fun konzernLeitungNichtAbgeschnitten() {
        for (de in listOf(true, false)) {
            val t = alle(voll(), de)
            for (i in 1..14) assertTrue("Person $i", t.contains("Person $i"))
        }
    }

    @Test fun glossarNenntBegriffeDerWaage() {
        for (de in listOf(true, false)) {
            val t = alle(voll(), de)
            for (k in listOf("gl.Beneish", "gl.Eigenkapitalrendite", "gl.InsiderTrend", "gl.Kongress", "gl.Waage")) {
                assertTrue(k, t.any { it.startsWith(ExportTexte.text(de, k).take(22)) })
            }
        }
        assertTrue(ExportTexte.text(true, "gl.Waage").contains("Schwellen"))
        assertFalse(ExportTexte.text(true, "pk.altmanPro").contains("Zahlungsfähigkeit"))
        assertTrue(ExportTexte.text(true, "pk.altmanKontra").contains("Insolvenzrisiko"))
    }
}
