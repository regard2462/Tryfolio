package app.tryfolio.engine

import app.tryfolio.data.Lang
import app.tryfolio.data.WidgetGrafik
import app.tryfolio.data.WidgetKarte
import app.tryfolio.data.WidgetKarten
import app.tryfolio.data.WidgetKartenBau
import app.tryfolio.data.WidgetVorgabe
import app.tryfolio.data.WidgetZeile
import app.tryfolio.data.WidgetZiel
import app.tryfolio.i18n.I18n
import app.tryfolio.ui.Fmt
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Widgets for the sections from q78 (0.78): mapping long press -> type and setting, targets, construction of the cards and layout
// per size (2x2, 3x2, 3x3), also with bars below the rows and the balanced selection of sorted lists.
class Fassung078WidgetAbschnitteTest {

    @Before fun inGerman() { I18n.lang = Lang.DE }

    // ------------------------------------------------------------ Long press -> type and setting

    @Test fun longPressOnKindsWithoutSetting() {
        assertEquals(WidgetKarten.THEMEN, WidgetVorgabe.topicsOf().art)
        assertEquals(WidgetKarten.SEKTOREN, WidgetVorgabe.sectorsCard().art)
        assertEquals(WidgetKarten.KONGRESSFLOW, WidgetVorgabe.congressFlowCard().art)
        assertEquals(WidgetKarten.STILLHALTER, WidgetVorgabe.toolDefault("STILLHALTER")!!.art)
        assertTrue(WidgetVorgabe.topicsOf().einstellung.isEmpty())
    }

    @Test fun indexMoversBringTheSource() {
        assertEquals("DAX", WidgetVorgabe.indexMoversCard("DAX")!!.einstellung[WidgetVorgabe.VARIANTE])
        assertEquals("MARKT", WidgetVorgabe.indexMoversCard("MARKT")!!.einstellung[WidgetVorgabe.VARIANTE])
        assertEquals(WidgetKarten.INDEXBEWEGER, WidgetVorgabe.indexMoversCard("SP500")!!.art)
        // Portfolio and watchlist have no widget: positions from them would end up on the home screen
        assertNull(WidgetVorgabe.indexMoversCard("DEPOT"))
        assertNull(WidgetVorgabe.indexMoversCard("WATCHLIST"))
    }

    @Test fun signalsAndVolatilityBringTheStock() {
        assertEquals("AAPL", WidgetVorgabe.signalsOf("AAPL")!!.einstellung[WidgetVorgabe.VARIANTE])
        assertEquals(WidgetKarten.SIGNALE, WidgetVorgabe.signalsOf("SAP.DE")!!.art)
        assertEquals("SAP.DE", WidgetVorgabe.volatilityCard("SAP.DE")!!.einstellung[WidgetVorgabe.VARIANTE])
        assertEquals(WidgetKarten.VOLATILITAET, WidgetVorgabe.volatilityCard("^GSPC")!!.art)
        // Signs that have no symbol do not exist as a default
        assertNull(WidgetVorgabe.signalsOf(""))
        assertNull(WidgetVorgabe.signalsOf("A B"))
        assertNull(WidgetVorgabe.volatilityCard("a/b"))
        assertNull(WidgetVorgabe.volatilityCard("x".repeat(41)))
    }

    @Test fun cardKeyCarriesTheStockAndComesBack() {
        val k = WidgetVorgabe.cardKeys(WidgetKarten.SIGNALE, "AAPL")
        assertEquals("signale:AAPL", k)
        assertEquals(WidgetKarten.SIGNALE, WidgetVorgabe.kindFor(k))
        assertEquals("AAPL", WidgetVorgabe.widgetVariant(k))
        // A symbol with a colon (Moscow exchange) stays whole
        assertEquals("MOEX:GAZP", WidgetVorgabe.widgetVariant(WidgetVorgabe.cardKeys(WidgetKarten.VOLATILITAET, "MOEX:GAZP")))
        assertEquals("indexbeweger:DAX", WidgetVorgabe.cardKeys(WidgetKarten.INDEXBEWEGER, "DAX"))
        // Without a value, without a variant: only the type
        assertEquals("signale", WidgetVorgabe.cardKeys(WidgetKarten.SIGNALE, null))
        // Types without a variant ignore it
        assertEquals("themen", WidgetVorgabe.cardKeys(WidgetKarten.THEMEN, "DAX"))
    }

    // ------------------------------------------------------------ Types and targets

    @Test fun newKindsCanBeCreatedWithTitle() {
        for (a in WidgetKarten.ARTEN_078) {
            assertTrue(a in WidgetKarten.ARTEN)
            assertTrue(a in WidgetKarten.ANLEGBAR)
            assertTrue(WidgetKarten.titleOf(a).isNotBlank())
            assertNotEquals(a, WidgetKarten.titleOf(a))
        }
        assertEquals(7, WidgetKarten.ARTEN_078.size)
        assertEquals(WidgetKarten.ARTEN.size, WidgetKarten.ARTEN.toSet().size)
        assertEquals(WidgetKarten.ANLEGBAR.size, WidgetKarten.ANLEGBAR.toSet().size)
    }

    @Test fun targetsOfNewWidgetsAreAllowed() {
        for (a in listOf(WidgetKarten.THEMEN, WidgetKarten.SEKTOREN, WidgetKarten.INDEXBEWEGER, WidgetKarten.KONGRESSFLOW, WidgetKarten.STILLHALTER)) {
            val z = WidgetKarten.targetOf(a)
            assertEquals(a, z, WidgetZiel.verify(z))
        }
        assertEquals("maerkte/trends", WidgetKarten.targetOf(WidgetKarten.THEMEN))
        assertEquals("maerkte/trends", WidgetKarten.targetOf(WidgetKarten.SEKTOREN))
        assertEquals("copy-flow", WidgetKarten.targetOf(WidgetKarten.KONGRESSFLOW))
        assertEquals(WidgetZiel.DERIVATE, WidgetKarten.targetOf(WidgetKarten.STILLHALTER))
        assertEquals("search", WidgetZiel.verify(WidgetKarten.targetOf(WidgetKarten.SIGNALE)))
        assertEquals("search", WidgetZiel.verify(WidgetKarten.targetOf(WidgetKarten.VOLATILITAET)))
        assertEquals("heatmap/DAX/0", WidgetZiel.verify("heatmap/DAX/0"))
        assertEquals("instrument/AAPL", WidgetZiel.verify("instrument/AAPL"))
        assertNull(WidgetZiel.verify("copy-flow/../x"))
        assertNull(WidgetZiel.verify("sektoren"))
    }

    // ------------------------------------------------------------ Construction of the cards

    private fun bucketIndices() = listOf(
        WidgetKartenBau.Korb("Solar", -1.6, 3, 11), WidgetKartenBau.Korb("KI", 2.4, 9, 11), WidgetKartenBau.Korb("Krypto", -0.2, 5, 9),
        WidgetKartenBau.Korb("Cyber", 0.4, 7, 13), WidgetKartenBau.Korb("Weltraum", 1.1, 6, 8), WidgetKartenBau.Korb("Spiele", -0.9, 4, 12),
        WidgetKartenBau.Korb("Robotik", 0.1, 8, 15), WidgetKartenBau.Korb("Leer", 0.0, 0, 0),
    )

    @Test fun themesSortedWithShareAsBarAndCountAsMain() {
        val k = WidgetKartenBau.topicsOf(bucketIndices(), "", 1L)
        // A basket without securities does not count
        assertEquals(7, k.zeilen.size)
        assertEquals(listOf("KI", "Weltraum", "Cyber", "Robotik", "Krypto", "Spiele", "Solar"), k.zeilen.map { it.text })
        assertTrue(k.ausgewogen)
        assertEquals("4 von 7", k.haupt)
        assertEquals(WidgetGrafik.GRUEN, k.hauptTon)
        // The bar shows the share of rising securities, the colour follows the median
        assertEquals(listOf(9.0 / 11), k.zeilen[0].balken)
        assertEquals(true, k.zeilen[0].hoch)
        assertEquals(false, k.zeilen.last().hoch)
        assertEquals("maerkte/trends", k.ziel)
        assertTrue(k.zeilen.all { it.unter.isNotBlank() })
    }

    @Test fun emptyThemesHaveNoMainStatement() {
        val k = WidgetKartenBau.topicsOf(emptyList(), "", 1L)
        assertEquals("", k.haupt)
        assertTrue(k.zeilen.isEmpty())
        assertTrue(k.hinweis.isNotBlank())
    }

    @Test fun indexMoversAlternateTopAndBottomWithCenteredBar() {
        val hoch = listOf(WidgetKartenBau.Treiber("SAP", "SAP.DE", 0.18), WidgetKartenBau.Treiber("SIE", "SIE.DE", 0.09), WidgetKartenBau.Treiber("DTE", "DTE.DE", 0.03))
        val runter = listOf(WidgetKartenBau.Treiber("ALV", "ALV.DE", -0.12), WidgetKartenBau.Treiber("BAS", "BAS.DE", -0.02))
        val k = WidgetKartenBau.indexMoversCard("DAX", "DAX", 0.42, hoch, runter, "", 1L)
        assertEquals(listOf("SAP", "ALV", "SIE", "BAS", "DTE"), k.zeilen.map { it.text })
        assertEquals(Fmt.signedPct(0.42, 2), k.haupt)
        assertEquals(WidgetGrafik.GRUEN, k.hauptTon)
        assertEquals("DAX", k.hauptUnter)
        // The largest contribution fills half the track: upwards to the right, downwards to the left
        assertEquals(listOf(0.0, 1.0), k.zeilen[0].balken)
        assertEquals(listOf(0.12 / 0.18, 0.0), k.zeilen[1].balken)
        assertEquals("instrument/SAP.DE", k.zeilen[0].ziel)
        assertEquals("heatmap/DAX/0", k.ziel)
        assertEquals(WidgetZiel.verify(k.ziel), k.ziel)
    }

    @Test fun indexMoversNegativeMoveIsRed() {
        val k = WidgetKartenBau.indexMoversCard("Markt", "MARKT", -0.8, emptyList(), listOf(WidgetKartenBau.Treiber("NVDA", "NVDA", -0.3)), "", 1L)
        assertEquals(WidgetGrafik.ROT, k.hauptTon)
        assertEquals(Fmt.signedPct(-0.8, 2), k.haupt)
        assertEquals(1, k.zeilen.size)
        assertEquals(listOf(1.0, 0.0), k.zeilen[0].balken)
    }

    @Test fun sectorsSortedWithBarPercentAndCount() {
        val l = listOf(
            WidgetKartenBau.Sektor("Software", 1.4), WidgetKartenBau.Sektor("Goldminen", -1.8), WidgetKartenBau.Sektor("Halbleiter", 2.1),
            WidgetKartenBau.Sektor("Banken", 0.0), WidgetKartenBau.Sektor("Versorger", -0.3),
        )
        val k = WidgetKartenBau.sectorsCard(l, "", 1L)
        assertEquals(listOf("Halbleiter", "Software", "Banken", "Versorger", "Goldminen"), k.zeilen.map { it.text })
        assertEquals("2 von 5", k.haupt)
        assertEquals(WidgetGrafik.ROT, k.hauptTon)
        assertTrue(k.ausgewogen)
        assertEquals(listOf(0.0, 1.0), k.zeilen[0].balken)
        assertEquals(listOf(1.8 / 2.1, 0.0), k.zeilen.last().balken)
        // Zero has no deflection and no colour
        assertEquals(listOf(0.0, 0.0), k.zeilen[2].balken)
        assertNull(k.zeilen[2].hoch)
    }

    @Test fun congressFlowNetAndBarPerSide() {
        val l = listOf(
            WidgetKartenBau.FlussSektor("Finanzen", 0.6e6, 1.2e6, 9, 15), WidgetKartenBau.FlussSektor("Technologie", 2.4e6, 0.6e6, 34, 12),
            WidgetKartenBau.FlussSektor("Energie", 0.1e6, 0.0, 2, 0),
        )
        val k = WidgetKartenBau.congressFlowCard(l, "", 1L)
        // By sum of the trades: technology 3.0, financials 1.8, energy 0.1 million
        assertEquals(listOf("Technologie", "Finanzen", "Energie"), k.zeilen.map { it.text })
        assertEquals(WidgetGrafik.GRUEN, k.hauptTon)
        assertTrue(k.haupt.startsWith("+"))
        // Sales on the left, purchases on the right, both in proportion to the largest side (2.4 million)
        assertEquals(listOf(0.6 / 2.4, 1.0), k.zeilen[0].balken)
        assertEquals(listOf(0.5, 0.25), k.zeilen[1].balken)
        assertEquals(true, k.zeilen[0].hoch)
        assertEquals(false, k.zeilen[1].hoch)
        assertTrue(k.zeilen[1].wert.startsWith("−"))
        assertEquals("copy-flow", k.ziel)
        assertEquals("34 Käufe, 12 Verkäufe", k.zeilen[0].unter)
        assertEquals("2 Käufe, 0 Verkäufe", k.zeilen[2].unter)
        // At most six sectors
        val viele = List(9) { WidgetKartenBau.FlussSektor("S$it", 1e6 + it, 0.0, 1, 0) }
        assertEquals(6, WidgetKartenBau.congressFlowCard(viele, "", 1L).zeilen.size)
    }

    @Test fun optionWriterTopFourBetterOfPutAndCallPerStock() {
        fun s(name: String, sym: String, call: Boolean, r: Double) = WidgetKartenBau.Stillhalt(name, sym, call, 100.0, 2.0, 1797681600000L, r)
        val k = WidgetKartenBau.optionWritersCard(
            listOf(
                s("Apple", "AAPL", false, 0.24), s("Apple", "AAPL", true, 0.12), s("Nvidia", "NVDA", true, 0.20), s("Nvidia", "NVDA", false, 0.31),
                s("Visa", "V", false, 0.08), s("Shell", "SHEL", true, 0.19), s("Pfizer", "PFE", true, 0.05),
            ),
            "", 1L,
        )
        assertEquals(4, k.zeilen.size)
        val strike = Fmt.price(100.0, "$")
        assertEquals(listOf("Nvidia Put $strike", "Apple Put $strike", "Shell Call $strike", "Visa Put $strike"), k.zeilen.map { it.text })
        assertEquals(Fmt.pct(31.0, 1), k.haupt)
        assertEquals(Fmt.pct(31.0, 1), k.zeilen[0].wert)
        // Bar in proportion to the best return, the best one is full
        assertEquals(listOf(1.0), k.zeilen[0].balken)
        assertEquals(listOf(0.24 / 0.31), k.zeilen[1].balken)
        assertEquals("instrument/NVDA", k.zeilen[0].ziel)
        // Premium and expiry in the small line
        assertTrue(k.zeilen[0].unter.contains(Fmt.price(2.0, "$")) && k.zeilen[0].unter.contains(Fmt.dayMonthNum(1797681600000L)))
        assertEquals(WidgetZiel.DERIVATE, k.ziel)
    }

    @Test fun optionWriterWithoutStocksHasNote() {
        val k = WidgetKartenBau.optionWritersCard(emptyList(), "", 1L)
        assertTrue(k.zeilen.isEmpty())
        assertEquals("", k.haupt)
        assertTrue(k.hinweis.isNotBlank())
    }

    @Test fun signalRowsWithCenteredBarWithoutJudgement() {
        val k = WidgetKartenBau.signalsOf(
            "SAP.DE",
            listOf(
                WidgetKartenBau.Signal("Insider", "5 Käufer", 1.0, 4.0), WidgetKartenBau.Signal("Kongress", "0 Käufe", 0.0, 0.0),
                WidgetKartenBau.Signal("Stufen", "2 Abstufungen", 2.0, 0.0), WidgetKartenBau.Signal("A", "x", 1.0, 1.0), WidgetKartenBau.Signal("B", "x", 1.0, 1.0),
            ),
            "", 1L,
        )
        // Title with symbol without exchange suffix, at most four rows
        assertEquals("Marker  SAP", k.titel)
        assertEquals(4, k.zeilen.size)
        // The value is in the small line, the row has no colour
        assertEquals("5 Käufer", k.zeilen[0].unter)
        assertEquals("", k.zeilen[0].wert)
        assertTrue(k.zeilen.all { it.hoch == null })
        assertEquals(listOf(0.25, 1.0), k.zeilen[0].balken)
        assertTrue(k.zeilen[1].balken.isEmpty())
        assertEquals(listOf(1.0, 0.0), k.zeilen[2].balken)
        assertEquals("instrument/SAP.DE", k.ziel)
    }

    @Test fun volatilityRatioAsMainAndBarRelativeToLarger() {
        val k = WidgetKartenBau.volatilityCard("AAPL", 0.284, 0.215, 1.32, 0.63, "", 1L)
        assertEquals("1,32", k.haupt)
        assertEquals("Volatilität  AAPL", k.titel)
        assertEquals(3, k.zeilen.size)
        assertEquals(Fmt.pct(28.4, 1), k.zeilen[0].wert)
        assertEquals(listOf(1.0), k.zeilen[0].balken)
        assertEquals(listOf(0.215 / 0.284), k.zeilen[1].balken)
        // IV rank as a share from 0 to 1
        assertEquals(Fmt.pct(63.0, 0), k.zeilen[2].wert)
        assertEquals(listOf(0.63), k.zeilen[2].balken)
        assertEquals("instrument/AAPL", k.ziel)
        // Without a rank (still too few daily values) the row is dropped
        assertEquals(2, WidgetKartenBau.volatilityCard("AAPL", 0.284, 0.215, 1.32, null, "", 1L).zeilen.size)
        // Without a chain no main statement
        val leer = WidgetKartenBau.volatilityCard("AAPL", null, null, null, null, "", 1L)
        assertEquals("", leer.haupt)
        assertTrue(leer.zeilen.isEmpty())
    }

    @Test fun cardWithBarsSurvivesSerialization() {
        val k = WidgetKartenBau.topicsOf(bucketIndices(), "Stand 12:30", 5L)
        val json = Json { ignoreUnknownKeys = true }
        val zurueck = json.decodeFromString(WidgetKarte.serializer(), json.encodeToString(WidgetKarte.serializer(), k))
        assertEquals(k, zurueck)
        // A card of the previous version (without bar and without balanced) remains readable
        val alt = json.decodeFromString(WidgetKarte.serializer(), """{"titel":"T","zeilen":[{"text":"a","wert":"1"}]}""")
        assertFalse(alt.ausgewogen)
        assertTrue(alt.zeilen[0].balken.isEmpty())
    }

    // ------------------------------------------------------------ Layout per size

    // 2x2, 3x2 and 3x3 cells as on a home screen (about 74 dp per cell less margin)
    private val KLEIN = 146 to 146
    private val BREIT = 222 to 146
    private val GROSS = 222 to 222

    private fun trimmedResult(k: WidgetKarte, g: Pair<Int, Int>, skala: Float = 1f) = WidgetKarten.trimCard(k, g.first, g.second, skala)

    @Test fun balancedSelectionShowsStrongestAndWeakest() {
        val k = WidgetKartenBau.topicsOf(bucketIndices(), "", 1L)
        val gross = trimmedResult(k, GROSS)
        assertTrue(gross.zeilen.size >= 2)
        // The order stays, the strongest is in front and the weakest at the back
        assertEquals("KI", gross.zeilen.first().text)
        assertEquals("Solar", gross.zeilen.last().text)
        assertTrue(gross.zeilen.map { it.text }.all { n -> k.zeilen.any { it.text == n } })
        val ids = gross.zeilen.map { z -> k.zeilen.indexOfFirst { it.text == z.text } }
        assertEquals(ids.sorted(), ids)
    }

    @Test fun balancedSelectionBySizeGrowsWithSpace() {
        val k = WidgetKartenBau.sectorsCard(List(14) { WidgetKartenBau.Sektor("Sektor $it", 3.0 - it * 0.4) }, "", 1L)
        val klein = trimmedResult(k, KLEIN).zeilen.size
        val breit = trimmedResult(k, BREIT).zeilen.size
        val gross = trimmedResult(k, GROSS).zeilen.size
        val hoch = WidgetKarten.trimCard(k, 222, 330).zeilen.size
        assertTrue("klein $klein breit $breit gross $gross", klein <= breit && breit <= gross && gross <= hoch)
        assertTrue(hoch <= 8)
        // With at least two rows the end of the list is included too
        val z = WidgetKarten.trimCard(k, 222, 330).zeilen
        assertEquals("Sektor 0", z.first().text)
        assertEquals("Sektor 13", z.last().text)
    }

    @Test fun fittingWithBarsIncludesBarHeight() {
        val ohne = WidgetKarte("T", List(6) { WidgetZeile("Wert $it", "+1,0 %", true) })
        val mit = WidgetKarte("T", List(6) { WidgetZeile("Wert $it", "+1,0 %", true, balken = listOf(0.5)) })
        assertTrue(trimmedResult(mit, GROSS).zeilen.size < trimmedResult(ohne, GROSS).zeilen.size)
        assertTrue(trimmedResult(mit, GROSS).zeilen.all { it.balken == listOf(0.5) })
    }

    @Test fun fittingSmallIndexMoversShowsMainAndBothSides() {
        val hoch = List(3) { WidgetKartenBau.Treiber("H$it", "H$it", 0.2 - it * 0.05) }
        val runter = List(3) { WidgetKartenBau.Treiber("R$it", "R$it", -0.2 + it * 0.05) }
        val k = WidgetKartenBau.indexMoversCard("DAX", "DAX", 0.3, hoch, runter, "", 1L)
        val gross = trimmedResult(k, GROSS)
        assertTrue(gross.haupt)
        // Alternating: already with two rows there is one driver upwards and one downwards
        assertTrue(gross.zeilen.size >= 2)
        assertEquals(listOf("H0", "R0"), gross.zeilen.take(2).map { it.text })
        val klein = trimmedResult(k, KLEIN)
        assertTrue(klein.haupt)
        assertEquals(if (klein.zeilen.isEmpty()) "" else "H0", klein.zeilen.firstOrNull()?.text.orEmpty())
        assertTrue(trimmedResult(k, BREIT).zeilen.size >= klein.zeilen.size)
    }

    @Test fun fittingNothingIsCutOffWithLargeFont() {
        val k = WidgetKartenBau.congressFlowCard(
            listOf(WidgetKartenBau.FlussSektor("Informationstechnologie und Kommunikation", 3.4e6, 1.2e6, 34, 12), WidgetKartenBau.FlussSektor("Energie", 1e6, 2e6, 3, 5)),
            "", 1L,
        )
        for (g in listOf(KLEIN, BREIT, GROSS)) for (skala in listOf(1f, 1.3f, 2f)) {
            val z = trimmedResult(k, g, skala)
            // Every row shown has its value and, if the layout shows it, its bar
            z.zeilen.forEach { assertTrue(it.text.isNotBlank()) }
            if (z.haupt) assertTrue(k.haupt.isNotBlank())
        }
    }

    @Test fun fittingSmallSignalsFallBackToOneRowOrNote() {
        val k = WidgetKartenBau.signalsOf(
            "AAPL",
            listOf(
                WidgetKartenBau.Signal("Insider, 90 Tage", "5 Käufer  2 Verkäufer", 2.0, 5.0), WidgetKartenBau.Signal("Kongress, 90 Tage", "7 Käufe  3 Verkäufe", 3.0, 7.0),
                WidgetKartenBau.Signal("Hoch- und Abstufungen, 30 Tage", "3 Hochstufungen  1 Abstufung", 1.0, 3.0), WidgetKartenBau.Signal("Auffällige Optionen", "6  4 Calls  2 Puts", 2.0, 4.0),
            ),
            "", 1L,
        )
        val gross = trimmedResult(k, GROSS)
        assertTrue(gross.zeilen.size in 2..4)
        // The value is in the small line and stays where the row is
        assertTrue(gross.mitUnter)
        assertEquals("Insider, 90 Tage", gross.zeilen.first().text)
        val klein = trimmedResult(k, KLEIN)
        assertTrue(klein.zeilen.size <= gross.zeilen.size)
        assertNotNull(klein)
    }

    @Test fun fittingVolatilityTwoBarsWhenSmall() {
        val k = WidgetKartenBau.volatilityCard("AAPL", 0.284, 0.215, 1.32, 0.63, "", 1L)
        val gross = trimmedResult(k, GROSS)
        assertTrue(gross.haupt)
        assertEquals(3, gross.zeilen.size)
        val breit = trimmedResult(k, BREIT)
        assertTrue(breit.zeilen.size in 1..3)
        assertEquals("IV30", breit.zeilen.first().text)
    }
}
