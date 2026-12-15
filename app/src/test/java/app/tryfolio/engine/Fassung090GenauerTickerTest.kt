package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Symbols
import org.junit.Assert.*
import org.junit.Test

// Suche 0.90: Ein genauer Tickertreffer steht immer oben (GLD fand nur den Xetra-Gold-ETC GLDA.DE, SPDR Gold Shares stand erst nach bis zu 60 Katalogtreffern)
class Fassung090GenauerTickerTest {

    // Auszug der echten Yahoo-Antwort auf q=GLD (16.12.2026)
    private val yahooGld = """{"quotes":[{"exchange":"PCX","shortname":"SPDR Gold Shares","quoteType":"ETF","symbol":"GLD","longname":"SPDR Gold Shares","exchDisp":"NYSEArca"},{"exchange":"PCX","shortname":"SPDR Gold MiniShares Trust","quoteType":"ETF","symbol":"GLDM","longname":"SPDR Gold MiniShares","exchDisp":"NYSEArca"},{"exchange":"ASE","shortname":"GoldMining Inc.","quoteType":"EQUITY","symbol":"GLDG","longname":"GoldMining Inc.","exchDisp":"NYSE MKT"},{"exchange":"SES","shortname":"GLD SG$","quoteType":"ETF","symbol":"GSD.SI","longname":"SPDR Gold Shares","exchDisp":"Singapore"}]}"""

    private fun vorschlag(s: String, n: String) = Wertsuche.Vorschlag(s, n, Wertsuche.Herkunft.KATALOG, 0)

    @Test
    fun yahooAntwortBehaeltDenGenauenTreffer() {
        val t = MarketApi.suchtreffer(yahooGld)
        assertEquals("GLD", t.first().symbol)
        assertTrue(t.any { it.symbol == "GLD" && it.type == "ETF" })
    }

    @Test
    fun genauerNetzTrefferStehtVorDemKatalog() {
        // Katalog liefert Namens- und Praefixtreffer (GLDA.DE), das Netz den genauen Treffer weit hinten
        val lokal = listOf(vorschlag("GLDA.DE", "Physical Gold USD (Acc)"), vorschlag("GOLD", "Barrick"))
        val remote = MarketApi.suchtreffer(yahooGld).reversed()
        val a = Wertsuche.trefferAnsicht("GLD", lokal, remote)
        assertEquals(listOf("GLD"), a.genau.map { it.symbol })
        assertEquals(listOf("GLDA.DE", "GOLD"), a.lokal.map { it.symbol })
        assertFalse(a.fern.any { it.symbol == "GLD" })
        assertEquals(setOf("GLDM", "GLDG", "GSD.SI"), a.fern.map { it.symbol }.toSet())
    }

    @Test
    fun genauerKatalogTrefferStehtVorEigenenTreffern() {
        val lokal = listOf(vorschlag("ONDS", "Ondas"), vorschlag("ON", "ON Semiconductor"), vorschlag("T", "AT&T"))
        assertEquals("ON", Wertsuche.trefferAnsicht("on", lokal, emptyList()).lokal.first().symbol)
        assertEquals("T", Wertsuche.trefferAnsicht("T", lokal, emptyList()).lokal.first().symbol)
    }

    @Test
    fun genauerTrefferNurEinmal() {
        val lokal = listOf(vorschlag("SPY", "SPDR S&P 500 ETF Trust"))
        val remote = listOf(MarketApi.SearchHit("SPY", "SPDR S&P 500 ETF Trust", "ETF", "NYSEArca"), MarketApi.SearchHit("SPYM", "x", "ETF", "NYSEArca"))
        val a = Wertsuche.trefferAnsicht("SPY", lokal, remote)
        assertTrue(a.genau.isEmpty())
        assertEquals(listOf("SPY"), a.lokal.map { it.symbol })
        assertEquals(listOf("SPYM"), a.fern.map { it.symbol })
    }

    @Test
    fun boersenzusatzMitLeerzeichenIstGenau() {
        val remote = listOf(MarketApi.SearchHit("SAPGF", "x", "EQUITY", "OTC"), MarketApi.SearchHit("SAP.DE", "SAP SE", "EQUITY", "XETRA"))
        assertEquals(listOf("SAP.DE"), Wertsuche.trefferAnsicht("SAP DE", emptyList(), remote).genau.map { it.symbol })
    }

    @Test
    fun einBuchstabeGehtInsNetz() {
        assertTrue(Wertsuche.netzAb("T"))
        assertTrue(Wertsuche.netzAb("V"))
        assertTrue(Wertsuche.netzAb("ON"))
        assertFalse(Wertsuche.netzAb("7"))
        assertFalse(Wertsuche.netzAb(""))
    }

    @Test
    fun katalogsucheStelltGenauesKuerzelAnDieSpitze() {
        val alle = Symbols.alle()
        val kurz = alle.map { it.symbol }.filter { '.' !in it && '-' !in it && '=' !in it && !it.startsWith("^") && it.length <= 4 }.distinct()
        assertTrue("Katalog enthaelt kurze Kuerzel", kurz.isNotEmpty())
        val fehler = kurz.filter { s -> !Symbols.search(s).first().symbol.equals(s, ignoreCase = true) }
        assertTrue("Genaues Kuerzel nicht zuerst: " + fehler.take(20), fehler.isEmpty())
    }

    @Test
    fun weitereUsEtfsUndKurzeAktienkuerzel() {
        for (s in listOf("GLD", "SLV", "TLT", "SPY", "QQQ", "VTI", "ON", "T", "V")) {
            Symbols.search(s).firstOrNull()?.let { assertTrue(s + " -> " + it.symbol, it.symbol.equals(s, true) || Symbols.find(s) == null) }
        }
    }
}
