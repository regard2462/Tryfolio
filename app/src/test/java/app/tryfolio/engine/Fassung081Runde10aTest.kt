package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.i18n.Runde10aTexte
import app.tryfolio.market.Wichtig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

// round 10, part a: date before 1970, search terms, everyday names, label positions, trading venues, margin of safety in the sentence,
// accumulating ETFs, provider name in source lines, fund names, heatmap without price, review against the market.
class Fassung081Runde10aTest {

    @Test fun textsHaveBothLanguagesAndNoDashes() {
        assertEquals(Runde10aTexte.keyOf(true), Runde10aTexte.keyOf(false))
        for (k in Runde10aTexte.keyOf(true)) for (de in listOf(true, false)) {
            val t = Runde10aTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
            assertFalse("$k: Semikolon", t.contains(";"))
        }
        assertEquals("Zuletzt 2024: 7,7 Mio. $", Runde10aTexte.text(true, "sg.zuletzt", "2024", "7,7 Mio. $"))
    }

    @Test fun dateBefore1970StaysACalendarDay() {
        val ms = Runde10a.isoDayNoon("1968-07-18")
        assertNotNull(ms)
        assertTrue(ms!! < 0)
        val tag = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
        assertEquals("1968-07-18", tag)
        // same day in every time zone (noon UTC)
        assertEquals("1968-07-18", Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("America/Los_Angeles")).toLocalDate().toString())
        assertNull(Runde10a.isoDayNoon("Juli 1968"))
    }

    @Test fun cryptoTermsFindOnlyNewsAboutTheAsset() {
        val b = Runde10a.cryptoSearchTerms("Bitcoin USD", "BTC-USD")
        assertEquals(listOf("Bitcoin", "\$BTC"), b)
        assertFalse(b.any { Wichtig.isWordMatch("Devisen: Eurokurs gefallen - EZB-Referenzkurs: 1,0968 US-Dollar", it) })
        assertTrue(b.any { Wichtig.isWordMatch("Bitcoin fällt unter 60.000 Dollar", it) })
        assertEquals(listOf("Ethereum", "\$ETH"), Runde10a.cryptoSearchTerms("Ethereum", "ETH-USD"))
    }

    @Test fun companyWithEverydayNameNeedsCompanyContext() {
        val begriffe = Wichtig.portfolioSearchTerms(listOf("Whirlpool Corporation"), listOf("WHR"))
        assertTrue(begriffe.any { Wichtig.isEverydayName(it) })
        assertFalse(WertNachrichten.isRelatedTo("Kevin springt in den Whirlpool", "", begriffe))
        assertFalse(WertNachrichten.isRelatedTo("Tiny House am See mit Whirlpool", "", begriffe))
        assertTrue(WertNachrichten.isRelatedTo("Whirlpool Aktie springt nach Zahlen", "", begriffe))
        assertTrue(WertNachrichten.isRelatedTo("Whirlpool Corporation hebt Prognose an", "", begriffe))
        // other names remain untouched
        assertFalse(Wichtig.isEverydayName("SAP"))
    }

    @Test fun lineEndLabelsNeverOverlap() {
        // ends close together, at the very top edge
        val (a, b) = Runde10a.labelPositions(4f, 30f, 6f, 30f, 150f, 3f)
        assertTrue(a >= 0f && b >= 0f)
        assertTrue(kotlin.math.abs(a - b) >= 30f + 3f - 1e-3f)
        // at the very bottom
        val (c, d) = Runde10a.labelPositions(149f, 30f, 148f, 30f, 150f, 3f)
        assertTrue(maxOf(c, d) + 30f <= 150f + 1e-3f)
        assertTrue(kotlin.math.abs(c - d) >= 33f - 1e-3f)
        // far apart stays centered at the end
        val (e, f) = Runde10a.labelPositions(40f, 20f, 100f, 20f, 150f, 3f)
        assertEquals(30f, e, 1e-3f)
        assertEquals(90f, f, 1e-3f)
    }

    @Test fun venueWithOldPriceIsOutdated() {
        val tag = 86_400_000L
        val jetzt = 1_800_000_000_000L
        assertTrue(Runde10a.isOutdated(jetzt - 45 * tag, jetzt))
        assertFalse(Runde10a.isOutdated(jetzt - 2 * tag, jetzt))
        assertFalse(Runde10a.isOutdated(0L, jetzt))
    }

    @Test fun safetyMarginIsRelativeToPrice() {
        // price 2.66 times as high as the value: margin -166 %, the value lies 62 % below the price
        assertEquals(-0.624, Runde10a.upsideToPrice(-1.66)!!, 0.001)
        // margin 50 %: the value is twice as high as the price
        assertEquals(1.0, Runde10a.upsideToPrice(0.5)!!, 1e-9)
        assertNull(Runde10a.upsideToPrice(1.0))
        // the sentence never states more than 100 % below the price
        for (m in listOf(-0.1, -1.0, -5.0, -50.0)) assertTrue(Runde10a.upsideToPrice(m)!! > -1.0)
    }

    @Test fun detectsAccumulatingEtfs() {
        assertTrue(Runde10a.isAccumulatingFund("iShares Core S&P 500 UCITS ETF USD (Acc)"))
        assertTrue(Runde10a.isAccumulatingFund("Xtrackers MSCI World UCITS ETF 1C Accumulating"))
        assertTrue(Runde10a.isAccumulatingFund("DWS Top Dividende thesaurierend"))
        assertFalse(Runde10a.isAccumulatingFund("iShares Core S&P 500 UCITS ETF USD (Dist)"))
        assertFalse(Runde10a.isAccumulatingFund("SPDR S&P 500 ETF Trust"))
        assertFalse(Runde10a.isAccumulatingFund("Accenture"))
    }

    @Test fun sourceNameWithoutProviderFromHeadline() {
        assertEquals("Märkte", Runde10a.withoutProviderName("tagesschau.de / Märkte", "tagesschau"))
        assertEquals("Unternehmen", Runde10a.withoutProviderName("Yahoo Finance / Unternehmen", "Yahoo Finance"))
        assertEquals("Federal Reserve", Runde10a.withoutProviderName("Federal Reserve", "Notenbanken"))
        assertEquals("CNBC / Märkte", Runde10a.withoutProviderName("CNBC / Märkte", "Presse"))
    }

    @Test fun fundNamesSpellOutAbbreviations() {
        assertEquals("Yieldmax MSTR Option Income Strategy", Runde10a.abbreviateFundTerms("Yieldmax MSTR Opt Incm Strtgy"))
        assertEquals("YieldMax MSCI Option Inc Strategy", Runde10a.abbreviateFundTerms("YieldMax MSCI Optn Inc Strg"))
        assertEquals("Apple Inc", Runde10a.abbreviateFundTerms("Apple Inc"))
    }

    @Test fun heatmapWithoutTradingTodayIsNotZeroPercent() {
        val jetzt = 1_800_000_000_000L
        // price exactly at the close, exchange time unknown: no price
        assertNull(Runde10a.heatmapChange(Quote("TSLA", price = 400.0, prevClose = 400.0), jetzt))
        // today's price with real movement
        assertEquals(1.0, Runde10a.heatmapChange(Quote("TSLA", price = 404.0, prevClose = 400.0, marketTime = jetzt - 600_000L), jetzt)!!, 1e-9)
        // traded today and really unchanged
        // real trading (volume, high and low differ), price exactly at the close: 0.0 % is a movement
        assertEquals(0.0, Runde10a.heatmapChange(Quote("X", price = 50.0, prevClose = 50.0, marketTime = jetzt - 600_000L, volume = 1000.0, dayHigh = 51.0, dayLow = 49.0), jetzt)!!, 1e-9)
        // without volume today 0.0 % is the placeholder
        assertNull(Runde10a.heatmapChange(Quote("X", price = 50.0, prevClose = 50.0, marketTime = jetzt - 600_000L), jetzt))
        assertNull(Runde10a.heatmapChange(null, jetzt))
        assertNull(Runde10a.heatmapChange(Quote("X", price = 50.0, prevClose = 0.0), jetzt))
    }

    @Test fun stockThatClearlyOutperformedTheMarket() {
        assertTrue(Runde10a.isStrongerThanMarket(-3.6, -1.2))
        assertFalse(Runde10a.isStrongerThanMarket(-1.5, -1.2))
        assertFalse(Runde10a.isStrongerThanMarket(-2.2, -1.2))
    }

    @Test fun lineNamesBelongToTheirLines() {
        assertEquals(listOf(0, 1, 2), Runde10a.bottomNames("adx")!!.map { it.first })
        assertEquals(listOf(0, 1), Runde10a.bottomNames("aroon")!!.map { it.first })
        assertEquals(4, Runde10a.priceRowNames("ichimoku")!!.size)
        assertNull(Runde10a.bottomNames("rsi"))
        for ((_, e) in Runde10a.bottomNames("adx")!!) assertTrue(Runde10aTexte.text(true, e).isNotBlank())
        // number of lines in the result covers the named numbers
        val kerzen = (0 until 80).map { i ->
            val c = 100.0 + i % 7 + i * 0.1
            app.tryfolio.data.Candle(i * 86_400_000L, c, c + 1, c - 1, c, 1000.0)
        }
        for (key in listOf("adx", "aroon", "macd", "stoch")) {
            val ind = ChartIndikatoren.Indikator.von(key)!!
            val erg = ChartIndikatoren.calculateIt(ind, kerzen) { it / 86_400_000L }
            for ((k, _) in Runde10a.bottomNames(key)!!) assertTrue("$key $k", k < erg.linien.size)
        }
        val ich = ChartIndikatoren.calculateIt(ChartIndikatoren.Indikator.ICHIMOKU, kerzen) { it / 86_400_000L }
        for ((k, _) in Runde10a.priceRowNames("ichimoku")!!) assertTrue(k < ich.linien.size)
    }
}
