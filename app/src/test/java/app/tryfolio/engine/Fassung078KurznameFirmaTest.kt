package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.engine.GleicheFirma.Notierung
import app.tryfolio.engine.HeatmapBeschriftung.Text
import app.tryfolio.engine.HeatmapBeschriftung.Titel
import app.tryfolio.engine.HeatmapZoomLage.Ausschnitt
import app.tryfolio.engine.LaenderFirmen.Kandidat
import app.tryfolio.engine.LaenderFirmen.Kurs
import app.tryfolio.market.Kursarchiv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung078KurznameFirmaTest {

    // ---------------------------------------------------------------- Item 1: the same company once

    // Market values in EUR billion as on 12.11.2026 (depositary receipt in New York about 16 % above Taipei)
    private val tsmAdr = Notierung("TSM", "Taiwan Semiconductor", "TW", 1933.0)
    private val tsmHeim = Notierung("2330.TW", "TSMC", "TW", 1660.0)

    @Test
    fun shortAndFullNameAreOneCompany() {
        assertTrue(GleicheFirma.isTheSameCompany(tsmAdr, tsmHeim))
        val f = GleicheFirma.mergeEntries(listOf(tsmAdr, tsmHeim, Notierung("2454.TW", "MediaTek", "TW", 60.0)))
        assertEquals(2, f.size)
        // The primary listing is the home exchange, its value counts as the company's market value
        assertEquals(1, f[0].haupt)
        assertEquals(listOf(0, 1), f[0].mitglieder)
        assertEquals(1660.0, f[0].boersenwert!!, 0.0)
        // United Microelectronics (UMC) in New York and Taipei
        assertTrue(GleicheFirma.isTheSameCompany(Notierung("UMC", "United Microelectronics", "TW", 36.4), Notierung("2303.TW", "UMC", "TW", 34.6)))
    }

    @Test
    fun shortNameNeedsCountryAndNearlyEqualValue() {
        // Different country, unknown country, values far apart, missing value: two companies each
        assertFalse(GleicheFirma.isTheSameCompany(tsmAdr.copy(land = "US"), tsmHeim))
        assertFalse(GleicheFirma.isTheSameCompany(tsmAdr.copy(land = null), tsmHeim.copy(land = null)))
        assertFalse(GleicheFirma.isTheSameCompany(tsmAdr, tsmHeim.copy(boersenwert = 900.0)))
        assertFalse(GleicheFirma.isTheSameCompany(tsmAdr, tsmHeim.copy(boersenwert = null)))
        // A short name that does not match the initials
        assertFalse(GleicheFirma.isTheSameCompany(Notierung("X.TW", "Taiwan Cement", "TW", 100.0), Notierung("Y.TW", "ASUS", "TW", 100.0)))
    }

    @Test
    fun similarNamesStaySeparate() {
        val gazprom = Notierung("#Gazprom", "Gazprom", "RU", 33.7, kennung = "GAZP")
        val neft = Notierung("#Gazprom Neft", "Gazprom Neft", "RU", 21.7, kennung = "SIBN")
        assertFalse(GleicheFirma.isTheSameCompany(gazprom, neft))
        // Even with coincidentally almost equal market value: a longer name is a different company
        assertFalse(GleicheFirma.isTheSameCompany(gazprom, neft.copy(boersenwert = 33.0)))
        assertEquals(2, GleicheFirma.mergeEntries(listOf(gazprom, neft)).size)
        assertFalse(GleicheFirma.isTheSameCompany(Notierung("A.KS", "Samsung Electronics", "KR", 300.0), Notierung("B.KS", "Samsung SDI", "KR", 290.0)))
    }

    @Test
    fun commonAndPreferredClassesAndIsin() {
        // Moscow exchange: identifier with an appended P
        assertTrue(GleicheFirma.isPreferredShareId("SBER", "SBERP"))
        assertFalse(GleicheFirma.isPreferredShareId("GAZP", "SIBN"))
        assertFalse(GleicheFirma.isPreferredShareId("TRNF", "TRNFPP"))
        assertTrue(GleicheFirma.isTheSameCompany(Notierung("#Sberbank", "Sberbank", "RU", 30.0, kennung = "SBER"), Notierung("#Sber Vorzug", "Sberbank of Russia pref", "RU", 28.0, kennung = "SBERP")))
        // Same name stem in the same country as before
        assertTrue(GleicheFirma.isTheSameCompany(Notierung("GOOGL", "Alphabet (A)", "US", 3000.0), Notierung("GOOG", "Alphabet (C)", "US", 3000.0)))
        // Issuer per ISIN: six characters for the USA, otherwise nine characters and same first word
        assertEquals("US02079K", GleicheFirma.isinStem("US02079K3059"))
        assertEquals("DE0007664", GleicheFirma.isinStem("de0007664039"))
        assertNull(GleicheFirma.isinStem("US02079"))
        assertTrue(GleicheFirma.isTheSameCompany(Notierung("BRK-A", "Berkshire Hathaway", "US", isin = "US0846701086"), Notierung("BRK-B", "Berkshire B Shares", "US", isin = "US0846707026")))
        assertTrue(GleicheFirma.isTheSameCompany(Notierung("VOW.DE", "Volkswagen Stammaktie", "DE", isin = "DE0007664005"), Notierung("VOW3.DE", "Volkswagen Vorzugsaktie", "DE", isin = "DE0007664039")))
        assertFalse(GleicheFirma.isTheSameCompany(Notierung("A.DE", "Alpha Werke", "DE", isin = "DE0007664005"), Notierung("B.DE", "Beta Werke", "DE", isin = "DE0007664039")))
    }

    @Test
    fun rankingShowsEachCompanyOnceWithPrimaryListing() {
        val k = listOf(
            Kandidat("TSM", "Taiwan Semiconductor", "HALBLEITER", false), Kandidat("2330.TW", "TSMC", "HALBLEITER", false),
            Kandidat("2454.TW", "MediaTek", "HALBLEITER", false), Kandidat("2317.TW", "Hon Hai", "HALBLEITER", false),
            Kandidat("2412.TW", "Chunghwa Telecom", "TELEKOM", false), Kandidat("2881.TW", "Fubon Financial", "BANKEN", false),
        )
        val kurse = mapOf(
            "TSM" to Kurs(1933.0, 4.3, kgv = 31.0), "2330.TW" to Kurs(1660.0, -2.3, kgv = 27.4), "2454.TW" to Kurs(60.0, -3.5),
            "2317.TW" to Kurs(80.0, 1.0), "2412.TW" to Kurs(34.0, 0.1), "2881.TW" to Kurs(30.0, 0.2),
        )
        val r = LaenderFirmen.rankingOf("TW", k, kurse)
        assertEquals(listOf("2330.TW", "2317.TW", "2454.TW", "2412.TW", "2881.TW"), r.map { it.kandidat.symbol })
        // Daily change and P/E of the primary listing
        assertEquals(-2.3, r[0].aenderung!!, 0.0)
        assertEquals(27.4, r[0].kgv!!, 0.0)
        assertEquals(1660.0, r[0].boersenwert!!, 0.0)
        // Industry shares count the company once: 1660 of 1864
        val b = LaenderFirmen.sectorsOf("TW", k, kurse)!!
        assertEquals("HALBLEITER", b[0].branche)
        assertEquals(1800.0 / 1864.0, b[0].anteil, 1e-9)
        // Russia: Gazprom and Gazprom Neft remain two rows
        val ru = listOf(Kandidat("", "Gazprom", "OEL_GAS", true, kennung = "GAZP"), Kandidat("", "Gazprom Neft", "OEL_GAS", false, kennung = "SIBN"))
        val zeilen = LaenderFirmen.rankingOf("RU", ru, mapOf("#Gazprom" to Kurs(33.7, null, 2017), "#Gazprom Neft" to Kurs(21.7, null, 2019)))
        assertEquals(listOf("Gazprom", "Gazprom Neft"), zeilen.map { it.kandidat.name })
    }

    // ---------------------------------------------------------------- Item 2: zoom

    @Test
    fun zoomKeepsPointUnderFingersAndStaysInFrame() {
        val a = HeatmapZoomLage.zoomViewport(Ausschnitt(), 100f, 50f, 2f, 0f, 0f, 400f, 200f, 8f)
        assertEquals(2f, a.zoom, 1e-6f)
        // Point (100, 50) of the area still lies at (100, 50) on the screen
        assertEquals(100f, 100f * a.zoom + a.vx, 1e-4f)
        assertEquals(50f, 50f * a.zoom + a.vy, 1e-4f)
        assertTrue(a.vergroessert)
        // Panning beyond the edge is limited
        val b = HeatmapZoomLage.zoomViewport(a, 100f, 50f, 1f, 5000f, 5000f, 400f, 200f, 8f)
        assertEquals(0f, b.vx, 0f); assertEquals(0f, b.vy, 0f)
        val c = HeatmapZoomLage.zoomViewport(a, 100f, 50f, 1f, -5000f, -5000f, 400f, 200f, 8f)
        assertEquals(-400f, c.vx, 1e-4f); assertEquals(-200f, c.vy, 1e-4f)
        // Zoom limits, back at 1 the area lies entirely within the frame again
        assertEquals(8f, HeatmapZoomLage.zoomViewport(a, 0f, 0f, 100f, 0f, 0f, 400f, 200f, 8f).zoom, 0f)
        assertEquals(Ausschnitt(), HeatmapZoomLage.zoomViewport(c, 300f, 100f, 0.01f, 0f, 0f, 400f, 200f, 8f))
        // An undefined centre on release changes nothing
        assertEquals(a, HeatmapZoomLage.zoomViewport(a, Float.NaN, Float.NaN, 1.5f, 0f, 0f, 400f, 200f, 8f))
    }

    @Test
    fun mouseWheelStepsAndWhoOwnsTheGesture() {
        val rein = HeatmapZoomLage.wheelZoom(Ausschnitt(), 200f, 100f, -1f, 400f, 200f, 8f)
        assertEquals(HeatmapZoomLage.RAD_SCHRITT, rein.zoom, 1e-6f)
        assertEquals(1f, HeatmapZoomLage.wheelZoom(rein, 200f, 100f, 1f, 400f, 200f, 8f).zoom, 1e-5f)
        assertEquals(Ausschnitt(), HeatmapZoomLage.wheelZoom(Ausschnitt(), 200f, 100f, 0f, 400f, 200f, 8f))
        val stufen = listOf(1f, 1.5f, 2f, 3f)
        assertEquals(1f, HeatmapZoomLage.levelOf(1.49f, stufen), 0f)
        assertEquals(2f, HeatmapZoomLage.levelOf(2.7f, stufen), 0f)
        assertEquals(3f, HeatmapZoomLage.levelOf(9f, stufen), 0f)
        // One finger at zoom 1 scrolls the page; two fingers or already zoomed belong to the map
        assertFalse(HeatmapZoomLage.belongsToMap(1, Ausschnitt()))
        assertTrue(HeatmapZoomLage.belongsToMap(2, Ausschnitt()))
        assertTrue(HeatmapZoomLage.belongsToMap(1, Ausschnitt(2f)))
    }

    // ---------------------------------------------------------------- Items 2 and 5: rows of a tile

    private val name = Text(120f, 30f)
    private val kuerzel = Text(40f, 15f)
    private val prozent = Text(50f, 14f)
    private val kgv = Text(60f, 14f)

    @Test
    fun tileShowsNameElseTickerElseNothing() {
        fun z(b: Float, h: Float, n: Text? = name, k: Text? = kuerzel) = HeatmapBeschriftung.companyTileLines(b, h, 8f, n, k, prozent, kgv)
        assertEquals(Titel.NAME, z(130f, 40f).titel)
        // Name no longer fits in width: symbol; without a symbol the tile stays empty
        assertEquals(Titel.KUERZEL, z(100f, 40f).titel)
        assertEquals(Titel.NICHTS, z(100f, 40f, k = null).titel)
        // Name too tall: symbol
        assertEquals(Titel.KUERZEL, z(130f, 30f).titel)
        assertEquals(Titel.NICHTS, z(40f, 40f).titel)
        assertEquals(Titel.NICHTS, z(8f, 8f).titel)
        // The wrapped name is missing (did not fit entirely): never part of it
        assertEquals(Titel.KUERZEL, z(300f, 300f, n = null).titel)
    }

    @Test
    fun orderNameChangePe() {
        fun z(b: Float, h: Float, p: Text? = prozent, g: Text? = kgv) = HeatmapBeschriftung.companyTileLines(b, h, 8f, name, kuerzel, p, g)
        // Height 8 + 30: only the name; + 14: with change; + 14: with P/E
        assertEquals(HeatmapBeschriftung.Zeilen(Titel.NAME), z(200f, 51f))
        assertEquals(HeatmapBeschriftung.Zeilen(Titel.NAME, prozent = true), z(200f, 52f))
        assertEquals(HeatmapBeschriftung.Zeilen(Titel.NAME, prozent = true), z(200f, 65f))
        assertEquals(HeatmapBeschriftung.Zeilen(Titel.NAME, prozent = true, kgv = true), z(200f, 66f))
        // Without P/E (loss, unknown) no third row
        assertEquals(HeatmapBeschriftung.Zeilen(Titel.NAME, prozent = true), z(200f, 200f, g = null))
        // If the change does not fit, there is no P/E either; without today's price the P/E is directly under the title
        val breitesProzent = Text(500f, 14f)
        assertEquals(HeatmapBeschriftung.Zeilen(Titel.NAME), z(200f, 200f, p = breitesProzent))
        assertEquals(HeatmapBeschriftung.Zeilen(Titel.NAME, kgv = true), z(200f, 200f, p = null))
        // Reference widths: a narrow tile does not get the change, although its own number would fit
        assertFalse(HeatmapBeschriftung.companyTileLines(140f, 100f, 8f, name, kuerzel, prozent, kgv, bezugProzent = 140f).prozent)
        // Extra row of the market heatmap: only in full
        assertTrue(HeatmapBeschriftung.extraLineFits(68f, 51f, 8f, 29f, kgv))
        assertFalse(HeatmapBeschriftung.extraLineFits(67f, 51f, 8f, 29f, kgv))
        assertFalse(HeatmapBeschriftung.extraLineFits(68f, 50f, 8f, 29f, kgv))
        assertFalse(HeatmapBeschriftung.extraLineFits(68f, 51f, 8f, 0f, kgv))
    }

    @Test
    fun peAndTickerOfTheTile() {
        assertEquals(27.4, HeatmapBeschriftung.validPe(27.4)!!, 0.0)
        assertNull(HeatmapBeschriftung.validPe(null))
        assertNull(HeatmapBeschriftung.validPe(0.0))
        assertNull(HeatmapBeschriftung.validPe(-12.0))
        assertNull(HeatmapBeschriftung.validPe(Double.NaN))
        assertEquals("TSM", HeatmapBeschriftung.companyTicker("TSM"))
        assertEquals("SAP", HeatmapBeschriftung.companyTicker("SAP.DE"))
        // Numeric symbols say nothing: then only the name
        assertNull(HeatmapBeschriftung.companyTicker("2330.TW"))
        assertEquals("GAZP", HeatmapBeschriftung.companyTicker("", "GAZP"))
        assertEquals("SIBN", HeatmapBeschriftung.companyTicker("MOEX:SIBN"))
        assertNull(HeatmapBeschriftung.companyTicker("", ""))
    }

    // ---------------------------------------------------------------- Item 3: scroll position

    @Test
    fun holderKeepsStateUntilContentIsReady() {
        // Content at rebuild only 900 high at first, remembered position 2400, viewport 1600
        assertEquals(4000, Rollstand.heightOf(900, 2400, 1600, 3000, halten = true))
        // Viewport still unknown: substitute height
        assertEquals(5400, Rollstand.heightOf(900, 2400, 0, 3000, halten = true))
        // No longer holding or no position: real height
        assertEquals(900, Rollstand.heightOf(900, 2400, 1600, 3000, halten = false))
        assertEquals(900, Rollstand.heightOf(900, 0, 1600, 3000, halten = true))
        // Real content longer than the prop
        assertEquals(6000, Rollstand.heightOf(6000, 2400, 1600, 3000, halten = true))
        assertFalse(Rollstand.isContentTallEnough(3999, 2400, 1600))
        assertTrue(Rollstand.isContentTallEnough(4000, 2400, 1600))
        assertFalse(Rollstand.isContentTallEnough(9000, 2400, 0))
        assertTrue(Rollstand.shouldPadEnd(900, 2400, 1600, rolltSelbst = true))
        assertFalse(Rollstand.shouldPadEnd(900, 2400, 1600, rolltSelbst = false))
    }

    @Test
    fun positionRestoredOnlyIfNotScrolledByUser() {
        assertTrue(Rollstand.shouldRestoreScroll(4000, 2400, 1600, 800, gerollt = false))
        assertFalse(Rollstand.shouldRestoreScroll(4000, 2400, 1600, 800, gerollt = true))
        assertFalse(Rollstand.shouldRestoreScroll(4000, 2400, 1600, 2400, gerollt = false))
        assertFalse(Rollstand.shouldRestoreScroll(3000, 2400, 1600, 800, gerollt = false))
        assertTrue(Rollstand.shouldRestoreList(12, 40, 3, 0, 30, gerollt = false))
        assertFalse(Rollstand.shouldRestoreList(12, 40, 3, 0, 13, gerollt = false))
        assertFalse(Rollstand.shouldRestoreList(12, 40, 12, 40, 30, gerollt = false))
        assertFalse(Rollstand.shouldRestoreList(12, 40, 3, 0, 30, gerollt = true))
        assertFalse(Rollstand.shouldRestoreList(0, 0, 3, 0, 30, gerollt = false))
    }

    // ---------------------------------------------------------------- Item 4: last state

    @Test
    fun lastStateWithDateAndWindow() {
        val tag = 86_400_000L
        // Last price of GAZP.ME per the price query: 08.07.2022 (regularMarketTime 1657295395)
        val letzter = 1_657_295_395_000L
        val jetzt = 1_794_480_000_000L
        assertTrue(Kursarchiv.isOutdated(letzter, jetzt))
        assertFalse(Kursarchiv.isOutdated(jetzt - 3 * tag, jetzt))
        assertFalse(Kursarchiv.isOutdated(jetzt - 10 * tag, jetzt))
        assertTrue(Kursarchiv.isOutdated(jetzt - 10 * tag - 1, jetzt))
        assertFalse(Kursarchiv.isOutdated(0L, jetzt))
        assertEquals("GAZP.ME", Kursarchiv.fallbackSymbol("MOEX:GAZP"))
        assertNull(Kursarchiv.fallbackSymbol("GAZP"))
        assertNull(Kursarchiv.fallbackSymbol("SAP.DE"))
        // One year up to the last state: 08.07.2022 is day 19181
        val (von, bis) = Kursarchiv.windowDays("1y", letzter)
        assertEquals(19_181L, bis)
        assertEquals(19_181L - 366L, von)
        assertEquals((19_181L - 366L) * 86_400L to 19_182L * 86_400L, Kursarchiv.windowSeconds("1y", letzter))
        assertEquals(19_181L - 7L, Kursarchiv.windowDays("1d", letzter).first)
        assertEquals("1d", Kursarchiv.intervalOf("2m"))
        assertEquals("1wk", Kursarchiv.intervalOf("1wk"))
        assertEquals("1mo", Kursarchiv.intervalOf("1mo"))
    }

    @Test
    fun fallbackPriceBecomesStateOfTheStock() {
        val q = Quote(symbol = "GAZP.ME", name = "Public Joint Stock Company Gazprom", price = 198.0, prevClose = 197.92, nativeCurrency = "RUB", nativePrice = 198.0, marketState = "REGULAR", marketTime = 1_657_295_395_000L)
        val s = Kursarchiv.asCachedQuote("MOEX:GAZP", q)!!
        assertEquals("MOEX:GAZP", s.symbol)
        assertEquals("CLOSED", s.marketState)
        assertEquals(198.0, s.price, 0.0)
        assertEquals(1_657_295_395_000L, s.marketTime)
        assertNull(Kursarchiv.asCachedQuote("MOEX:GAZP", null))
        assertNull(Kursarchiv.asCachedQuote("MOEX:GAZP", q.copy(marketTime = 0L)))
        assertNull(Kursarchiv.asCachedQuote("MOEX:GAZP", q.copy(price = 0.0)))
    }

    // 0.86: the 2022 state is shown with its exchange time (page: "Letzter Stand 08.07.2022"), without the daily change of back then
    @Test
    fun outdatedStateWithoutDailyChange() {
        val q = Quote(symbol = "SBER.ME", price = 120.0, prevClose = 118.5, schlussDavor = 118.5, nativeCurrency = "RUB", nativePrice = 120.0, marketState = "CLOSED", marketTime = 1_657_295_395_000L)
        val jetzt = 1_764_590_400_000L
        val alt = Kursarchiv.asCachedQuote("MOEX:SBER", q, jetzt)!!
        assertTrue(Kursarchiv.isOutdated(alt.marketTime, jetzt))
        assertEquals(1_657_295_395_000L, alt.marketTime)
        assertEquals(0.0, alt.changePct, 0.0)
        assertEquals(0.0, alt.change, 0.0)
        // A fresh state keeps its change
        val frisch = Kursarchiv.asCachedQuote("MOEX:SBER", q.copy(marketTime = jetzt - 86_400_000L), jetzt)!!
        assertEquals(118.5, frisch.prevClose, 0.0)
    }
}
