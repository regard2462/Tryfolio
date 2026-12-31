package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import org.junit.Assert.*
import org.junit.Test

// Search 0.90: an exact ticker match is always on top (GLD only found the Xetra-Gold ETC GLDA.DE, SPDR Gold Shares only came after up to 60 catalog matches)
class Fassung090GenauerTickerTest {

    // Extract of the real Yahoo response to q=GLD (16.12.2026)
    private val yahooGld = """{"quotes":[{"exchange":"PCX","shortname":"SPDR Gold Shares","quoteType":"ETF","symbol":"GLD","longname":"SPDR Gold Shares","exchDisp":"NYSEArca"},{"exchange":"PCX","shortname":"SPDR Gold MiniShares Trust","quoteType":"ETF","symbol":"GLDM","longname":"SPDR Gold MiniShares","exchDisp":"NYSEArca"},{"exchange":"ASE","shortname":"GoldMining Inc.","quoteType":"EQUITY","symbol":"GLDG","longname":"GoldMining Inc.","exchDisp":"NYSE MKT"},{"exchange":"SES","shortname":"GLD SG$","quoteType":"ETF","symbol":"GSD.SI","longname":"SPDR Gold Shares","exchDisp":"Singapore"}]}"""

    private fun suggestionFor(s: String, n: String) = Wertsuche.Vorschlag(s, n, Wertsuche.Herkunft.KATALOG, 0)

    @Test
    fun yahooResponseKeepsExactHit() {
        val t = MarketApi.parseSearchResults(yahooGld)
        assertEquals("GLD", t.first().symbol)
        assertTrue(t.any { it.symbol == "GLD" && it.type == "ETF" })
    }

    @Test
    fun exactOnlineHitPrecedesCatalog() {
        // Catalog supplies name and prefix matches (GLDA.DE), the network the exact match far down
        val lokal = listOf(suggestionFor("GLDA.DE", "Physical Gold USD (Acc)"), suggestionFor("GOLD", "Barrick"))
        val remote = MarketApi.parseSearchResults(yahooGld).reversed()
        val a = Wertsuche.resultView("GLD", lokal, remote)
        assertEquals(listOf("GLD"), a.genau.map { it.symbol })
        assertEquals(listOf("GLDA.DE", "GOLD"), a.lokal.map { it.symbol })
        assertFalse(a.fern.any { it.symbol == "GLD" })
        assertEquals(setOf("GLDM", "GLDG", "GSD.SI"), a.fern.map { it.symbol }.toSet())
    }

    @Test
    fun exactCatalogHitPrecedesOwnHits() {
        val lokal = listOf(suggestionFor("ONDS", "Ondas"), suggestionFor("ON", "ON Semiconductor"), suggestionFor("T", "AT&T"))
        assertEquals("ON", Wertsuche.resultView("on", lokal, emptyList()).lokal.first().symbol)
        assertEquals("T", Wertsuche.resultView("T", lokal, emptyList()).lokal.first().symbol)
    }

    @Test
    fun exactHitOnlyOnce() {
        val lokal = listOf(suggestionFor("SPY", "SPDR S&P 500 ETF Trust"))
        val remote = listOf(MarketApi.SearchHit("SPY", "SPDR S&P 500 ETF Trust", "ETF", "NYSEArca"), MarketApi.SearchHit("SPYM", "x", "ETF", "NYSEArca"))
        val a = Wertsuche.resultView("SPY", lokal, remote)
        assertTrue(a.genau.isEmpty())
        assertEquals(listOf("SPY"), a.lokal.map { it.symbol })
        assertEquals(listOf("SPYM"), a.fern.map { it.symbol })
    }

    @Test
    fun exchangeSuffixWithSpaceIsExact() {
        val remote = listOf(MarketApi.SearchHit("SAPGF", "x", "EQUITY", "OTC"), MarketApi.SearchHit("SAP.DE", "SAP SE", "EQUITY", "XETRA"))
        assertEquals(listOf("SAP.DE"), Wertsuche.resultView("SAP DE", emptyList(), remote).genau.map { it.symbol })
    }

    @Test
    fun oneLetterGoesOnline() {
        assertTrue(Wertsuche.shouldSearchOnline("T"))
        assertTrue(Wertsuche.shouldSearchOnline("V"))
        assertTrue(Wertsuche.shouldSearchOnline("ON"))
        assertFalse(Wertsuche.shouldSearchOnline("7"))
        assertFalse(Wertsuche.shouldSearchOnline(""))
    }

    @Test
    fun catalogSearchPutsExactTickerFirst() {
        val alle = Symbols.allOf()
        val kurz = alle.map { it.symbol }.filter { '.' !in it && '-' !in it && '=' !in it && !it.startsWith("^") && it.length <= 4 }.distinct()
        assertTrue("Katalog enthaelt kurze Kuerzel", kurz.isNotEmpty())
        val fehler = kurz.filter { s -> !Symbols.search(s).first().symbol.equals(s, ignoreCase = true) }
        assertTrue("Genaues Kuerzel nicht zuerst: " + fehler.take(20), fehler.isEmpty())
    }

    @Test
    fun moreUsEtfsAndShortStockTickers() {
        for (s in listOf("GLD", "SLV", "TLT", "SPY", "QQQ", "VTI", "ON", "T", "V")) {
            Symbols.search(s).firstOrNull()?.let { assertTrue(s + " -> " + it.symbol, it.symbol.equals(s, true) || Symbols.find(s) == null) }
        }
    }
}
