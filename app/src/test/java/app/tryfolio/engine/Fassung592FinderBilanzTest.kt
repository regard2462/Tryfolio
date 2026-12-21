package app.tryfolio.engine

import app.tryfolio.engine.Aktienfinder.Bereich
import app.tryfolio.engine.Aktienfinder.Daten
import app.tryfolio.engine.Aktienfinder.Kennzahl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 5.92: balance sheet quality in the stock finder. Points from F-score and Altman zone, weighting in quality,
// exception for banks and insurers, filter „nur solide Bilanz“ (solid balance sheet only), keeping the order and the cache.
class Fassung592FinderBilanzTest {

    private val tag = 86_400_000L

    // Earnings 1 per book value 10: return on equity 10 %, so 65 points.
    private fun companyFor(symbol: String, branche: String = "BAU", f: Double? = null, zone: Qualitaet.Zone? = null, ampel: Bewertungsblick.Ampel? = null) =
        Daten(symbol, symbol, branche = branche, gewinn = 1.0, buchwert = 10.0, fScore = f, zone = zone, bilanz = ampel)

    @Test fun pointsFromFScoreAndZone() {
        assertEquals(100.0, Aktienfinder.fScorePoints(9.0), 1e-9)
        assertEquals(0.0, Aktienfinder.fScorePoints(0.0), 1e-9)
        assertEquals(50.0, Aktienfinder.fScorePoints(4.5), 1e-9)
        assertEquals(85.0, Aktienfinder.zonePoints(Qualitaet.Zone.SICHER), 1e-9)
        assertEquals(50.0, Aktienfinder.zonePoints(Qualitaet.Zone.GRAU), 1e-9)
        assertEquals(10.0, Aktienfinder.zonePoints(Qualitaet.Zone.GEFAEHRDET), 1e-9)
        // Weights in quality: F-score double, zone single, the rest single each
        assertEquals(2.0, Kennzahl.PIOTROSKI.gewicht, 1e-9)
        assertEquals(1.0, Kennzahl.ALTMAN.gewicht, 1e-9)
        assertEquals(1.0, Kennzahl.RENDITE.gewicht, 1e-9)
        assertEquals(Bereich.QUALITAET, Kennzahl.PIOTROSKI.bereich)
    }

    @Test fun balanceSheetInQuality() {
        val e = Aktienfinder.assess(
            listOf(companyFor("STARK", f = 9.0, zone = Qualitaet.Zone.SICHER), companyFor("SCHWACH", f = 2.0, zone = Qualitaet.Zone.GEFAEHRDET), companyFor("OFFEN")),
        ).associateBy { it.symbol }
        // (65 + 2 * 100 + 85) / 4
        assertEquals(87.5, e.getValue("STARK").bereiche.getValue(Bereich.QUALITAET)!!, 1e-9)
        assertEquals(100.0, e.getValue("STARK").kennzahlen.getValue(Kennzahl.PIOTROSKI), 1e-9)
        assertEquals(85.0, e.getValue("STARK").kennzahlen.getValue(Kennzahl.ALTMAN), 1e-9)
        // (65 + 2 * 22,2 + 10) / 4
        assertEquals((65.0 + 2 * 200.0 / 9.0 + 10.0) / 4.0, e.getValue("SCHWACH").bereiche.getValue(Bereich.QUALITAET)!!, 1e-9)
        // Without balance sheet F-score and zone count neutrally: (65 + 2 * 50 + 50) / 4
        assertEquals(53.75, e.getValue("OFFEN").bereiche.getValue(Bereich.QUALITAET)!!, 1e-9)
        assertFalse(Kennzahl.PIOTROSKI in e.getValue("OFFEN").kennzahlen)
        // Order by total score
        assertTrue(e.getValue("STARK").gesamt > e.getValue("OFFEN").gesamt)
        assertTrue(e.getValue("OFFEN").gesamt > e.getValue("SCHWACH").gesamt)
        // Reason with contribution: 50 points deviation, only quality has data (coverage 15 %, factor 0.5 + 0.5 * 0.15 = 0.575,
        // average over the areas with data), F-score 2 of 4 parts: 50 * 2 / 4 * 0.575 = 14.375. The contributions add up to the deviation of the total score.
        val g = e.getValue("STARK").gruende.first { it.kennzahl == Kennzahl.PIOTROSKI }
        assertTrue(g.gut)
        assertEquals(14.375, g.beitrag, 1e-9)
        assertEquals(9.0, g.wert, 1e-9)
    }

    @Test fun dataCoverageIncludesBalanceSheet() {
        val e = Aktienfinder.assess(
            listOf(companyFor("MIT", f = 7.0, zone = Qualitaet.Zone.GRAU), companyFor("OHNE"), companyFor("HALB", f = 7.0)),
        ).associateBy { it.symbol }
        // Only quality (15 of 100) has data; without balance sheet 4 of 7 parts count
        assertEquals(0.15, e.getValue("MIT").abdeckung, 1e-9)
        assertEquals(0.15 * 4.0 / 7.0, e.getValue("OHNE").abdeckung, 1e-9)
        assertEquals(0.15 * 6.0 / 7.0, e.getValue("HALB").abdeckung, 1e-9)
        // The traffic light alone (without F-score and zone) covers the whole balance sheet
        val ampel = Aktienfinder.assess(listOf(companyFor("AMPEL", ampel = Bewertungsblick.Ampel.GRUEN))).single()
        assertEquals(0.15, ampel.abdeckung, 1e-9)
        assertEquals(90.0, ampel.kennzahlen.getValue(Kennzahl.BILANZ), 1e-9)
    }

    @Test fun exceptionForFinancials() {
        val l = listOf(
            companyFor("BANK", branche = "BANKEN", f = 1.0, zone = Qualitaet.Zone.GEFAEHRDET),
            companyFor("VERS", branche = "VERSICHERUNG", f = 9.0, zone = Qualitaet.Zone.SICHER),
            companyFor("BAU", f = 5.0),
        )
        val e = Aktienfinder.assess(l).associateBy { it.symbol }
        for (s in listOf("BANK", "VERS")) {
            assertFalse(Kennzahl.PIOTROSKI in e.getValue(s).kennzahlen)
            assertFalse(Kennzahl.ALTMAN in e.getValue(s).kennzahlen)
            // Only return on equity, without neutral balance sheet, and full data
            assertEquals(65.0, e.getValue(s).bereiche.getValue(Bereich.QUALITAET)!!, 1e-9)
            assertEquals(0.15, e.getValue(s).abdeckung, 1e-9)
        }
        assertFalse(Aktienfinder.withFinancials("BANKEN"))
        assertFalse(Aktienfinder.withFinancials("VERSICHERUNG"))
        assertTrue(Aktienfinder.withFinancials("SOFTWARE"))
        // Fetch only for securities outside the financial sector, without those already loaded
        assertEquals(listOf("BAU"), Aktienfinder.needingFinancials(Aktienfinder.assess(l)) { false })
        assertTrue(Aktienfinder.needingFinancials(Aktienfinder.assess(l)) { it == "BAU" }.isEmpty())
    }

    @Test fun fetchOrderBestFirst() {
        val l = Aktienfinder.assess(listOf(companyFor("A", f = 2.0), companyFor("B", f = 9.0), companyFor("C", f = 5.0)))
        assertEquals(listOf("B", "C", "A"), Aktienfinder.needingFinancials(l) { false })
    }

    @Test fun filterSolidBalanceSheet() {
        val l = Aktienfinder.assess(
            listOf(
                companyFor("G", ampel = Bewertungsblick.Ampel.GRUEN), companyFor("Y", ampel = Bewertungsblick.Ampel.GELB),
                companyFor("R", ampel = Bewertungsblick.Ampel.ROT), companyFor("N"),
            ),
        )
        val solide = Aktienfinder.selectionOf(l, Aktienfinder.Filter(solideBilanz = true), Aktienfinder.Sortierung.Gesamt)
        assertEquals(listOf("G"), solide.map { it.symbol })
        assertEquals(4, Aktienfinder.selectionOf(l, Aktienfinder.Filter(), Aktienfinder.Sortierung.Gesamt).size)
    }

    @Test fun keepSequence() {
        val l = Aktienfinder.assess(listOf(companyFor("A"), companyFor("B"), companyFor("C"), companyFor("D"))).associateBy { it.symbol }
        fun resultsOf(vararg s: String) = s.map { l.getValue(it) }
        assertEquals(listOf("A", "B", "C", "D"), Aktienfinder.keepOrder(resultsOf("C", "A", "B", "D"), listOf("A", "B", "C")).map { it.symbol })
        // What no longer fits drops out, new ones go to the end
        assertEquals(listOf("A", "C", "D"), Aktienfinder.keepOrder(resultsOf("D", "C", "A"), listOf("A", "B", "C")).map { it.symbol })
        assertEquals(listOf("B", "A"), Aktienfinder.keepOrder(resultsOf("B", "A"), emptyList()).map { it.symbol })
    }

    // Three years with rising return, falling debt, rising margin and the same number of shares: F-score 9.
    private fun yearsOf(): List<Qualitaet.Jahr> = listOf(
        Qualitaet.Jahr("2023-12-31", "USD", 5.0, 100.0, 8.0, 30.0, 40.0, 30.0, 10.0, 30.0, 100.0, 10.0, 20.0, 8.0, 50.0),
        Qualitaet.Jahr("2024-12-31", "USD", 8.0, 100.0, 12.0, 25.0, 45.0, 30.0, 10.0, 35.0, 110.0, 15.0, 30.0, 12.0, 50.0),
        Qualitaet.Jahr("2025-12-31", "USD", 10.0, 100.0, 15.0, 20.0, 50.0, 30.0, 10.0, 40.0, 120.0, 20.0, 40.0, 15.0, 50.0),
    )

    @Test fun valuesFromAnnualStatements() {
        val w = FinderBilanz.valuesOf(yearsOf(), 200.0)!!
        assertEquals(9.0, w.fScore!!, 1e-9)
        // Z = 0,24 + 0,56 + 0,495 + 2,4 + 1,2 = 4,895
        assertEquals(Qualitaet.Zone.SICHER, w.zone)
        assertEquals(Bewertungsblick.Ampel.GRUEN, w.bilanz!!.ampel)
        assertEquals(Bewertungsblick.Grund.PROFITABEL, w.bilanz.gruende.first())
        // Without market value only Altman is missing
        val ohne = FinderBilanz.valuesOf(yearsOf(), null)!!
        assertNull(ohne.zone)
        assertEquals(9.0, ohne.fScore!!, 1e-9)
        assertNull(FinderBilanz.valuesOf(emptyList(), 200.0))
        // A single year without market value: neither F-score nor zone
        assertNull(FinderBilanz.valuesOf(yearsOf().takeLast(1), null))
    }

    @Test fun cacheValidity() {
        val jetzt = 1_800_000_000_000L
        val mit = FinderBilanz.Eintrag(jetzt - 29 * tag, yearsOf())
        assertTrue(FinderBilanz.validated(mit, jetzt))
        assertFalse(FinderBilanz.validated(mit.copy(t = jetzt - 31 * tag), jetzt))
        // Without years only seven days, then the app asks again
        assertTrue(FinderBilanz.validated(FinderBilanz.Eintrag(jetzt - 6 * tag), jetzt))
        assertFalse(FinderBilanz.validated(FinderBilanz.Eintrag(jetzt - 8 * tag), jetzt))
        // A time in the future (adjusted clock) does not apply
        assertFalse(FinderBilanz.validated(mit.copy(t = jetzt + tag), jetzt))
        // The last four years are stored
        val fuenf = listOf(Qualitaet.Jahr("2021-12-31"), Qualitaet.Jahr("2022-12-31")) + yearsOf()
        assertEquals(listOf("2022-12-31", "2023-12-31", "2024-12-31", "2025-12-31"), FinderBilanz.entryFor(fuenf, jetzt).j.map { it.ende })
    }

    @Test fun cacheFile() {
        val jetzt = 1_800_000_000_000L
        val text = FinderBilanz.writeOut(
            mapOf(
                "AAA" to FinderBilanz.Eintrag(jetzt - tag, yearsOf()),
                "LEER" to FinderBilanz.Eintrag(jetzt - tag),
                "ALT" to FinderBilanz.Eintrag(jetzt - 40 * tag, yearsOf()),
            ),
            jetzt,
        )
        val m = FinderBilanz.readFrom(text)
        // Expired entries do not go into the file
        assertEquals(setOf("AAA", "LEER"), m.keys)
        assertEquals(yearsOf(), m.getValue("AAA").j)
        assertTrue(m.getValue("LEER").j.isEmpty())
        // Missing data are not written as null in the file
        assertFalse(text.contains("null"))
        assertTrue(FinderBilanz.readFrom("kaputt").isEmpty())
    }
}
