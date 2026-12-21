package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Instrument
import app.tryfolio.market.MarketApi
import app.tryfolio.engine.Wertsuche.Art
import app.tryfolio.engine.Wertsuche.Herkunft
import org.junit.Assert.*
import org.junit.Test

// Security search (0.73): recognize ISIN and WKN, check digit, ranking of the suggestions, venues, outdated responses
class Fassung073WertsucheTest {

    // Excerpts of real responses of the Yahoo search (q=IE00BK5BQT80 and q=SAP SE) and of OpenFIGI (ID_ISIN DE0007164600)
    private val yahooIsin = """{"quotes": [{"exchange": "LSE", "shortname": "VANGUARD FUNDS PLC VANGUARD FTS", "quoteType": "ETF", "symbol": "VWRA.L", "exchDisp": "London", "longname": "Vanguard FTSE All-World UCITS ETF USD Accumulation"}, {"exchange": "STU", "shortname": "Vanguard FTSE All-World UCITS E", "quoteType": "MUTUALFUND", "symbol": "IE00BK5BQT80.SG", "exchDisp": "Stuttgart"}]}"""
    private val yahooSap = """{"quotes": [{"shortname": "SAP  SE", "quoteType": "EQUITY", "symbol": "SAP", "exchDisp": "NYSE", "longname": "SAP SE"}, {"shortname": "SAP SE                        I", "quoteType": "EQUITY", "symbol": "SAP.DE", "exchDisp": "XETRA", "longname": "SAP SE"}, {"shortname": "SAP SE                        I", "quoteType": "EQUITY", "symbol": "SAP.F", "exchDisp": "Frankfurt", "longname": "SAP SE"}, {"shortname": "SAP SE", "quoteType": "EQUITY", "symbol": "SAPGF", "exchDisp": "OTC Markets", "longname": "SAP SE"}, {"shortname": "SAP SE", "quoteType": "OPTION", "symbol": "SAP261204C00195000", "exchDisp": "OPR"}, {"shortname": "SAP SE", "quoteType": "ETF", "symbol": "SAPH", "exchDisp": "NYSEArca", "longname": "SAP SE ADRhedged"}]}"""
    private val figiSap = """[{"data":[{"figi":"BBG000BDTGP4","name":"SAP SE","ticker":"SAP","exchCode":"SW","compositeFIGI":"BBG000BDTGP4","securityType":"Common Stock","marketSector":"Equity"},{"figi":"BBG000BG7DY8","name":"SAP SE","ticker":"SAP","exchCode":"GR","compositeFIGI":"BBG000BG7DY8","securityType":"Common Stock","marketSector":"Equity"},{"figi":"BBG000BG7FG3","name":"SAP SE","ticker":"SAP","exchCode":"GF","securityType":"Common Stock","marketSector":"Equity"},{"figi":"BBG000X","name":"SAP SE","ticker":"SAPGF","exchCode":"US","securityType":"Common Stock","marketSector":"Equity"},{"figi":"BBG000Y","name":"SAP SE","ticker":"SAPNOK","exchCode":"EO","securityType":"Common Stock","marketSector":"Equity"}]}]"""

    // ------------------------------------------------------------ Detection

    @Test
    fun checkDigitOfRealIsins() {
        listOf(
            "DE0007164600", "US0378331005", "US67066G1040", "GB0002634946", "CH0012005267", "JP3633400001",
            "US86800U3023", "IE00B4L5Y983", "KYG875721634", "DE000A0S9GB0", "DE000BASF111",
        ).forEach { assertTrue(it, Wertsuche.isCheckDigitValid(it)) }
        listOf("DE0007164601", "US0378331006", "DE000A0S9GB1", "DE000716460", "DE00071646000", "1E0007164600", "DE000716460A")
            .forEach { assertFalse(it, Wertsuche.isCheckDigitValid(it)) }
    }

    @Test
    fun completeIsinWithSpacesLowercaseAndLineBreak() {
        for (roh in listOf("DE0007164600", "de0007164600", " DE0007164600 ", "DE0007164600\n", "DE00 0716 4600", "DE 0007164600\r\n", "de-0007164600")) {
            val e = Wertsuche.evaluate(roh)
            assertEquals(roh, Art.ISIN, e.art)
            assertEquals("DE0007164600", e.kennung)
        }
        assertEquals("DE 0007164600", Wertsuche.evaluate("DE   0007164600\n").begriff)
    }

    @Test
    fun wrongCheckDigitPartialInputAndWkn() {
        assertEquals(Art.ISIN_PRUEFZIFFER, Wertsuche.evaluate("DE0007164601").art)
        assertEquals(Art.ISIN_PRUEFZIFFER, Wertsuche.evaluate("US86800U1044").art)
        assertEquals(Art.ISIN_TEIL, Wertsuche.evaluate("DE000716").art)
        assertEquals(Art.ISIN_TEIL, Wertsuche.evaluate("de0007164").art)
        assertEquals(Art.ISIN_TEIL, Wertsuche.evaluate("US86800U10").art)
        assertEquals(Art.WKN, Wertsuche.evaluate("716460").art)
        assertEquals(Art.WKN, Wertsuche.evaluate("a1ewww").art)
        assertEquals("A1EWWW", Wertsuche.evaluate("a1ewww").kennung)
    }

    @Test
    fun namesAndTickersAreNoIdentifier() {
        listOf("sm", "SMCI", "SAP.DE", "Apple", "Deutsche Telekom", "Münchener Rück", "BTC-EUR", "Microsoft", "iShares Core", "Ab 12", "", "  ", "VOW3.DE", "Berkshire Hathaway")
            .forEach { assertEquals(it, Art.TEXT, Wertsuche.evaluate(it).art) }
    }

    // ------------------------------------------------------------ Folding and levels

    @Test
    fun umlautsAndSharpSAgainstDigraphs() {
        assertEquals("muenchener rueck", Wertsuche.foldUmlautsExpanded("Münchener Rück"))
        assertEquals("strasse", Wertsuche.foldUmlautsExpanded("Straße"))
        assertEquals("munchener ruck", Wertsuche.foldUmlautsBare("Münchener Rück"))
        for (frage in listOf("Münchener", "Muenchener", "munchener", "MÜNCHENER RÜCK", "Muenchener Rueck")) {
            assertNotNull(frage, Wertsuche.levelOf(frage, "MUV2.DE", "Münchener Rück"))
        }
        for (frage in listOf("Münchener", "Muenchener", "MÜNCHENER RÜCK", "Muenchener Rueck")) {
            assertNotNull(frage, Wertsuche.levelOf(frage, "MUV2.DE", "MUENCHENER RUECKVERS.-GES. AG N"))
        }
        assertNotNull(Wertsuche.levelOf("Boerse", "DB1.DE", "Deutsche Börse"))
        assertNotNull(Wertsuche.levelOf("Börse", "DB1.DE", "Deutsche Boerse AG"))
        assertNotNull(Wertsuche.levelOf("Strasse", "X", "Große Straße"))
    }

    @Test
    fun webQueryFoldsUmlautsAndTickerVariant() {
        assertEquals("deutsche boerse", Wertsuche.networkTerm("Deutsche Börse"))
        assertEquals("muenchener rueck", Wertsuche.networkTerm("  Münchener Rück "))
        assertEquals("sap.de", Wertsuche.networkTerm("sap.de"))
        assertEquals("super micro", Wertsuche.networkTerm("super micro"))
        assertEquals("bitcoin", Wertsuche.networkTerm("Bitcoin"))
        assertEquals("SAP.DE", Wertsuche.tickerVariant("sap de"))
        assertEquals("SAP.DE", Wertsuche.tickerVariant("SAP DE "))
        assertEquals("SAP.F", Wertsuche.tickerVariant("sap f"))
        assertNull(Wertsuche.tickerVariant("sap.de"))
        assertNull(Wertsuche.tickerVariant("super micro"))
        assertNull(Wertsuche.tickerVariant("sap"))
    }

    @Test
    fun tiersPrefixWordStartContains() {
        assertEquals(0, Wertsuche.levelOf("sm", "SMCI", "Super Micro Computer"))
        assertEquals(0, Wertsuche.levelOf("sup", "SMCI", "Super Micro Computer"))
        assertEquals(1, Wertsuche.levelOf("micro", "SMCI", "Super Micro Computer"))
        assertEquals(2, Wertsuche.levelOf("icro", "SMCI", "Super Micro Computer"))
        assertNull(Wertsuche.levelOf("icro", "SMCI", "Super Micro Computer", mitEnthalten = false))
        assertNull(Wertsuche.levelOf("xyz", "SMCI", "Super Micro Computer"))
        assertEquals(0, Wertsuche.levelOf("sap.de", "SAP.DE", "SAP"))
        assertEquals(0, Wertsuche.levelOf("sap de", "SAP.DE", "SAP"))
        assertEquals(0, Wertsuche.levelOf("super mi", "SMCI", "Super Micro Computer"))
        // A character contains no chance hits in the middle of a word
        assertNull(Wertsuche.levelOf("m", "SAP.DE", "SAP"))
    }

    // ------------------------------------------------------------ Ranking

    private val katalogListe = listOf(
        Instrument("SMR", "NuScale Power", AssetType.STOCK, "USD"),
        Instrument("SMCI", "Super Micro Computer", AssetType.STOCK, "USD"),
        Instrument("SN.L", "Smith & Nephew", AssetType.STOCK, "GBP"),
        Instrument("S92.DE", "SMA Solar", AssetType.STOCK, "EUR"),
        Instrument("MSMX", "Alpha Smart", AssetType.STOCK, "USD"),
        Instrument("SAP.DE", "SAP", AssetType.STOCK, "EUR", "DE0007164600"),
        Instrument("EUNL.DE", "iShares Core MSCI World", AssetType.ETF, "EUR", "IE00B4L5Y983"),
    )

    @Test
    fun historyAppearsFromFirstCharacterBeforeCatalog() {
        val verlauf = listOf(
            Suchverlauf.Eintrag("SMCI", "Super Micro Computer", 3, 1000),
            Suchverlauf.Eintrag("AAPL", "Apple", 1, 2000),
        )
        val eigene = Wertsuche.eigene("s", verlauf, emptyList(), emptyList())
        assertEquals(listOf("SMCI"), eigene.map { it.symbol })
        assertEquals(Herkunft.VERLAUF, eigene[0].herkunft)
        val eigene2 = Wertsuche.eigene("sm", verlauf, emptyList(), emptyList())
        assertEquals(listOf("SMCI"), eigene2.map { it.symbol })
        assertTrue(Wertsuche.eigene("", verlauf, emptyList(), emptyList()).isEmpty())
        assertTrue(Wertsuche.eigene("  ", verlauf, emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun ownByTierThenOriginAndRecency() {
        val verlauf = listOf(
            Suchverlauf.Eintrag("SMR", "NuScale Power", 1, 100),
            Suchverlauf.Eintrag("SMCI", "Super Micro Computer", 1, 300),
            Suchverlauf.Eintrag("SM", "SM Energy", 1, 200),
            Suchverlauf.Eintrag("ASML.AS", "ASML", 1, 900),
            Suchverlauf.Eintrag("XYZ", "Der Smarte Zweite", 1, 800),
        )
        val depot = listOf("SMTC" to "Semtech")
        val watch = listOf("SMH" to "VanEck Semiconductor ETF", "ZZZ" to "Super Micro Daneben")
        val e = Wertsuche.eigene("sm", verlauf, depot, watch)
        // Prefix before word start; within prefix history (latest first), portfolio, watchlist
        assertEquals(listOf("SMCI", "SM", "SMR", "SMTC", "SMH", "XYZ"), e.map { it.symbol })
        assertEquals(listOf(0, 0, 0, 0, 0, 1), e.map { it.stufe })
    }

    @Test
    fun ownAssetsWithoutDuplicatesAndLimited() {
        val verlauf = listOf(Suchverlauf.Eintrag("SMCI", "Super Micro Computer", 1, 5))
        val e = Wertsuche.eigene("smci", verlauf, listOf("SMCI" to "Super Micro Computer"), listOf("SMCI" to "Super Micro Computer"))
        assertEquals(1, e.size)
        assertEquals(Herkunft.VERLAUF, e[0].herkunft)
        val viele = (1..30).map { Suchverlauf.Eintrag("SM$it", "Wert $it", 1, it.toLong()) }
        val begrenzt = Wertsuche.eigene("sm", viele, emptyList(), emptyList(), max = 8)
        assertEquals(8, begrenzt.size)
        assertEquals("SM30", begrenzt[0].symbol)
    }

    @Test
    fun catalogPrefixBeforeWordStartBeforeContains() {
        val e = Wertsuche.evaluate("sm")
        val k = Wertsuche.searchCatalog(e, katalogListe).map { it.symbol }
        // Prefix of ticker or name (SMR, SMCI, S92.DE via „SMA Solar“, SN.L via „Smith“), then word start (MSMX)
        assertEquals(setOf("SMR", "SMCI", "S92.DE", "SN.L"), k.take(4).toSet())
        assertEquals("MSMX", k[4])
        assertEquals(5, k.size)
        // Ticker prefix before name prefix
        assertTrue(k.indexOf("SMCI") < k.indexOf("S92.DE"))
        assertTrue(k.indexOf("SMR") < k.indexOf("SN.L"))
    }

    @Test
    fun catalogExactTickerIsPlacedFirst() {
        val liste = listOf(Instrument("SAPX", "Alpha", AssetType.STOCK), Instrument("SAP.DE", "SAP", AssetType.STOCK), Instrument("SAP", "SAP ADR", AssetType.STOCK))
        assertEquals("SAP", Wertsuche.searchCatalog(Wertsuche.evaluate("sap"), liste).first().symbol)
        assertEquals("SAP.DE", Wertsuche.searchCatalog(Wertsuche.evaluate("SAP.DE"), liste).first().symbol)
        assertEquals("SAP.DE", Wertsuche.searchCatalog(Wertsuche.evaluate("sap de"), liste).first().symbol)
    }

    @Test
    fun catalogFindsIsinFullAndPartial() {
        for (roh in listOf("DE0007164600", "de00 0716 4600", "DE000716", "DE0007164")) {
            val k = Wertsuche.searchCatalog(Wertsuche.evaluate(roh), katalogListe)
            assertEquals(roh, listOf("SAP.DE"), k.map { it.symbol })
        }
        assertEquals(listOf("EUNL.DE"), Wertsuche.searchCatalog(Wertsuche.evaluate("IE00B4L5Y983"), katalogListe).map { it.symbol })
        assertTrue(Wertsuche.searchCatalog(Wertsuche.evaluate("US0378331005"), katalogListe).isEmpty())
    }

    @Test
    fun overallOrderHistoryBeforeCatalogBeforeWeb() {
        val verlauf = listOf(Suchverlauf.Eintrag("SMCI", "Super Micro Computer", 1, 5))
        val eigene = Wertsuche.eigene("sm", verlauf, emptyList(), emptyList())
        val katalog = Wertsuche.searchCatalog(Wertsuche.evaluate("sm"), katalogListe)
            .map { Wertsuche.Vorschlag(it.symbol, it.name, Herkunft.KATALOG, 0) }
        val netz = MarketApi.parseSearchResults(yahooSap).map { Wertsuche.Vorschlag(it.symbol, it.name, Herkunft.NETZ, 0) } +
            Wertsuche.Vorschlag("SMR", "NuScale Power", Herkunft.NETZ, 0)
        val alle = Wertsuche.blendColors(eigene, katalog, netz)
        assertEquals("SMCI", alle[0].symbol)
        assertEquals(Herkunft.VERLAUF, alle[0].herkunft)
        assertEquals(1, alle.count { it.symbol == "SMCI" })
        assertEquals(1, alle.count { it.symbol == "SMR" })
        assertEquals(Herkunft.KATALOG, alle.first { it.symbol == "SMR" }.herkunft)
        val ersteNetz = alle.indexOfFirst { it.herkunft == Herkunft.NETZ }
        assertTrue(alle.drop(ersteNetz).none { it.herkunft != Herkunft.NETZ })
        assertTrue(alle.take(ersteNetz).all { it.herkunft != Herkunft.NETZ })
    }

    // ------------------------------------------------------------ Venues

    @Test
    fun yahooResponsesAreParsed() {
        val sap = MarketApi.parseSearchResults(yahooSap)
        // Option is dropped
        assertEquals(listOf("SAP", "SAP.DE", "SAP.F", "SAPGF", "SAPH"), sap.map { it.symbol })
        assertEquals("SAP SE", sap[1].name)
        assertEquals("XETRA", sap[1].exchange)
        val isin = MarketApi.parseSearchResults(yahooIsin)
        assertEquals(listOf("VWRA.L", "IE00BK5BQT80.SG"), isin.map { it.symbol })
        assertTrue(MarketApi.parseSearchResults("kein json").isEmpty())
        assertTrue(MarketApi.parseSearchResults("""{"finance":{"error":"x"}}""").isEmpty())
    }

    @Test
    fun venuesHomeThenMainThenUsThenRest() {
        val treffer = MarketApi.parseSearchResults(yahooSap)
        // German users: Xetra first, then the country's main exchange (here also .DE), then US, rest in source order
        assertEquals(listOf("SAP.DE", "SAP", "SAPGF", "SAPH", "SAP.F"), Wertsuche.orderListings(treffer, "DE0007164600", "").map { it.symbol })
        // Users in Switzerland: SIX is not available here; the main exchange of the ISIN country (Xetra) stays first
        assertEquals("SAP.DE", Wertsuche.orderListings(treffer, "DE0007164600", "CH").first().symbol)
        // US user with German ISIN: US listing before Xetra if home applies
        assertEquals("SAP", Wertsuche.orderListings(treffer, "DE0007164600", "US").first().symbol)
        // Funds with the ISIN as ticker all the way at the back
        val fonds = MarketApi.parseSearchResults(yahooIsin).reversed()
        assertEquals(listOf("VWRA.L", "IE00BK5BQT80.SG"), Wertsuche.orderListings(fonds, "IE00BK5BQT80", "").map { it.symbol })
    }

    @Test
    fun suffixAndHome() {
        assertEquals(".DE", Wertsuche.extrasOf("SAP.DE"))
        assertEquals(".L", Wertsuche.extrasOf("BT-A.L"))
        assertEquals("", Wertsuche.extrasOf("AAPL"))
        assertEquals("", Wertsuche.extrasOf("BRK-B"))
        assertEquals("?", Wertsuche.extrasOf("^GDAXI"))
        assertEquals(".DE", Wertsuche.homeSuffix(""))
        assertEquals(".SW", Wertsuche.homeSuffix("ch"))
        assertEquals("", Wertsuche.homeSuffix("US"))
        assertNull(Wertsuche.homeSuffix("ZZ"))
    }

    // ------------------------------------------------------------ OpenFIGI

    @Test
    fun figiResponseAndCandidates() {
        val e = WertsucheFigi.readFrom(figiSap)
        assertEquals(5, e.size)
        assertEquals("SAP", e[1].ticker)
        assertEquals("GR", e[1].boerse)
        // Home of the user (Germany) first, then US, then Switzerland and Frankfurt; EO (foreign currency) is missing
        assertEquals(listOf("SAP.DE", "SAPGF", "SAP.SW", "SAP.F"), WertsucheFigi.candidatesFor(e, "DE0007164600", ""))
        assertEquals("SAPGF", WertsucheFigi.candidatesFor(e, "DE0007164600", "US").first())
        assertEquals(2, WertsucheFigi.candidatesFor(e, "DE0007164600", "", max = 2).size)
    }

    @Test
    fun figiWithoutHitsWarningErrorAndGarbage() {
        assertTrue(WertsucheFigi.readFrom("""[{"warning":"No identifier found."}]""").isEmpty())
        assertTrue(WertsucheFigi.readFrom("""{"error":"Too many requests"}""").isEmpty())
        assertTrue(WertsucheFigi.readFrom("").isEmpty())
        assertTrue(WertsucheFigi.readFrom("""[{"data":[{"name":"X","ticker":"A"}]}]""").isEmpty())
    }

    @Test
    fun figiTickerForHongKongCanadaAndClassShares() {
        assertEquals("0700.HK", WertsucheFigi.yahooTicker(WertsucheFigi.Eintrag("700", "HK", "Tencent", "Common Stock")))
        assertEquals("BRK-B", WertsucheFigi.yahooTicker(WertsucheFigi.Eintrag("BRK/B", "US", "Berkshire", "Common Stock")))
        assertEquals("BT-A.L", WertsucheFigi.yahooTicker(WertsucheFigi.Eintrag("BT/A", "LN", "BT", "Common Stock")))
        assertEquals("7203.T", WertsucheFigi.yahooTicker(WertsucheFigi.Eintrag("7203", "JT", "Toyota", "Common Stock")))
        assertNull(WertsucheFigi.yahooTicker(WertsucheFigi.Eintrag("SAPNOK", "EO", "SAP", "Common Stock")))
    }

    @Test
    fun figiRequestContainsOnlyIdentifier() {
        assertEquals("""[{"idType":"ID_ISIN","idValue":"DE0007164600"}]""", WertsucheFigi.buildRequest(false, "DE0007164600"))
        assertEquals("""[{"idType":"ID_WERTPAPIER","idValue":"716460"}]""", WertsucheFigi.buildRequest(true, "716460"))
        assertEquals("""[{"idType":"ID_ISIN","idValue":"DE0007164600"}]""", WertsucheFigi.buildRequest(false, "DE00\"}] 07164600"))
    }

    // ------------------------------------------------------------ Debouncing

    @Test
    fun lateResponseDoesNotOverwriteNewerOne() {
        val folge = Wertsuche.Abruffolge()
        var anzeige = ""
        val a = folge.createNew()
        val b = folge.createNew()
        // The response to „s“ (a) arrives after the one to „sm“ (b)
        if (folge.currentOne(b)) anzeige = "sm"
        if (folge.currentOne(a)) anzeige = "s"
        assertEquals("sm", anzeige)
        assertFalse(folge.currentOne(a))
        assertTrue(folge.currentOne(b))
        val c = folge.createNew()
        assertFalse(folge.currentOne(b))
        assertTrue(folge.currentOne(c))
    }
}
