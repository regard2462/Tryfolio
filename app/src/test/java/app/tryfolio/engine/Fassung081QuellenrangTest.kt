package app.tryfolio.engine

import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Quellenrang.Bedingung
import app.tryfolio.engine.Quellenrang.Datenart
import app.tryfolio.engine.Quellenrang.Klasse
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.i18n.QuellenrangTexte
import app.tryfolio.market.EigeneKurse
import app.tryfolio.market.EzbKurse
import app.tryfolio.market.FinnhubKurse
import app.tryfolio.market.FrankfurterKurse
import app.tryfolio.market.KursQuelle
import app.tryfolio.market.KursQuellenKette
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MassiveKurse
import app.tryfolio.market.Quellen
import app.tryfolio.market.Schaltbar
import app.tryfolio.market.Symbolabbild
import app.tryfolio.market.TiingoKurse
import app.tryfolio.market.TwelveDataKurse
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// ranking of the data sources: list complete, chains in the code follow the list, disabled sources are skipped,
// Frankfurt alias, lock of the source bundle overrides the user's switch.
class Fassung081QuellenrangTest {

    @Before
    fun beforeState() { resetState() }

    @After
    fun afterState() { resetState() }

    private fun resetState() {
        Quellenwahl.setTo(emptySet())
        // sources requiring consent: here all are consented, the lock without consent is tested by Fassung084QuellenZustimmungTest
        Quellenwahl.setConsents(Quellenwahl.consentSources().map { it.schluessel }.toSet())
        Quellen.resetForTest(null)
        Symbolabbild.clearAll()
        Quellenstand.resetState()
        QuellenrangZusatz.testEinhaenge = null
        QuellenrangZusatz.testQuellen = null
    }

    // source with recording of the fetches
    private class Fake(val antwort: Map<String, Quote> = emptyMap()) : KursQuelle {
        val gefragt = ArrayList<String>()
        override val praefix = ""
        override val waehrung = ""
        override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> { gefragt += kennungen; return antwort.filterKeys { it in kennungen } }
        override suspend fun candlesFor(kennung: String, range: String, interval: String): Series { gefragt += kennung; return Series(emptyList()) }
        override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = Series(emptyList())
        override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
        override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
    }

    private fun quote(s: String, preis: Double = 10.0, boerse: String = "") = Quote(symbol = s, price = preis, exchange = boerse)

    // ------------------------------------------------------------ list complete

    // where a data type applies (everything else is empty)
    private val GILT: Map<Datenart, Set<Klasse>> = mapOf(
        Datenart.KURS to Klasse.values().toSet(),
        Datenart.HISTORIE_TAGE to Klasse.values().toSet() - Klasse.ANLEIHE,
        Datenart.HISTORIE_INTRADAY to Klasse.values().toSet() - Klasse.ANLEIHE,
        Datenart.SUCHE to Klasse.values().toSet(),
        Datenart.PROFIL to Klasse.values().toSet() - Klasse.ANLEIHE,
        Datenart.ABSCHLUESSE to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE),
        Datenart.DIVIDENDEN to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE, Klasse.ETF_USA, Klasse.ETF_EUROPA),
        Datenart.SPLITS to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE, Klasse.ETF_USA, Klasse.ETF_EUROPA),
        Datenart.ETF_BESTAND to setOf(Klasse.ETF_USA, Klasse.ETF_EUROPA),
        Datenart.OPTIONSKETTE to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE, Klasse.ETF_USA, Klasse.INDEX),
        Datenart.TERMINE to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE),
        Datenart.ANALYSTEN to setOf(Klasse.US_AKTIE, Klasse.EU_AKTIE, Klasse.WELT_AKTIE),
        Datenart.NACHRICHTEN to Klasse.values().toSet() - Klasse.ANLEIHE,
    )

    @Test
    fun listIsCompleteForEveryCombination() {
        assertEquals(Datenart.values().toSet(), GILT.keys)
        for (art in Datenart.values()) for (k in Klasse.values()) {
            assertEquals("$art $k", k in GILT.getValue(art), Quellenrang.appliesTo(art, k))
        }
    }

    @Test
    fun everyTierKnowsItsSourceAndPrimaryIsFirst() {
        for (art in Datenart.values()) for (k in Klasse.values()) {
            val liste = Quellenrang.sourcePriority(art, k)
            for (st in liste) assertNotNull("$art $k ${st.quelle}", Quellenrang.quelle(st.quelle))
            if (liste.isEmpty() || k == Klasse.ANLEIHE) continue
            // before the main source there are at most the app's catalog (search) and the special fetch of an exchange
            val vorn = liste.first { it.quelle != Q.LOKAL && it.bedingung != Bedingung.SONDERQUELLE }
            assertEquals("$art $k", Q.YAHOO, vorn.quelle)
        }
    }

    @Test
    fun conditionsFollowFromTheAccess() {
        for (art in Datenart.values()) for (k in Klasse.values()) for (st in Quellenrang.sourcePriority(art, k)) {
            val q = Quellenrang.quelle(st.quelle)!!
            if (q.zugang == Quellenrang.Zugang.SCHLUESSEL) assertEquals(Bedingung.MIT_SCHLUESSEL, st.bedingung)
            if (q.zugang == Quellenrang.Zugang.KONTAKT) assertEquals(Bedingung.MIT_KONTAKT, st.bedingung)
        }
    }

    @Test
    fun noSourceTwiceInAChain() {
        for (art in Datenart.values()) {
            for (k in Klasse.values()) {
                val l = Quellenrang.sourcePriority(art, k).map { it.quelle }
                assertEquals("$art $k", l.size, l.distinct().size)
            }
            val kette = Quellenrang.chainOf(art, strikt = true)
            assertEquals(art.name, kette.size, kette.distinct().size)
            // the order of each class is preserved in the shared chain
            for (k in Klasse.values()) {
                val l = Quellenrang.sourcePriority(art, k).filter { it.bedingung.inKette }.map { it.quelle }
                assertEquals("$art $k", l, kette.filter { it in l })
            }
        }
    }

    @Test
    fun allUsedSourcesAreListed() {
        val genutzt = Datenart.values().flatMap { Quellenrang.sourcesFor(it) }.toSet()
        for (k in listOf(Q.YAHOO, Q.KRAKEN, Q.BINANCE, Q.EZB, Q.FRANKFURTER, Q.EIGENE, Q.SEC, Q.COINGECKO, Q.FINNHUB, Q.MASSIVE, Q.TIINGO, Q.TWELVE, Q.NASDAQ)) {
            assertTrue(k, k in genutzt)
        }
    }

    @Test
    fun classOfAStock() {
        assertEquals(Klasse.US_AKTIE, Quellenrang.classFor("AAPL", AssetType.STOCK))
        assertEquals(Klasse.US_AKTIE, Quellenrang.classFor("BRK-B", AssetType.STOCK))
        assertEquals(Klasse.EU_AKTIE, Quellenrang.classFor("SAP.DE", AssetType.STOCK))
        assertEquals(Klasse.EU_AKTIE, Quellenrang.classFor("SAP.F", AssetType.STOCK))
        assertEquals(Klasse.WELT_AKTIE, Quellenrang.classFor("7203.T", AssetType.STOCK))
        assertEquals(Klasse.WELT_AKTIE, Quellenrang.classFor("MOEX:GAZP", AssetType.STOCK))
        assertEquals(Klasse.ETF_USA, Quellenrang.classFor("SPY", AssetType.ETF))
        assertEquals(Klasse.ETF_EUROPA, Quellenrang.classFor("VWCE.DE", AssetType.ETF))
        assertEquals(Klasse.INDEX, Quellenrang.classFor("^GSPC", AssetType.INDEX))
        assertEquals(Klasse.KRYPTO, Quellenrang.classFor("BTC-USD", AssetType.CRYPTO))
        assertEquals(Klasse.DEVISEN, Quellenrang.classFor("EURUSD=X", AssetType.CURRENCY))
        assertEquals(Klasse.ROHSTOFF, Quellenrang.classFor("GC=F", AssetType.COMMODITY))
        assertEquals(Klasse.ANLEIHE, Quellenrang.classFor("BOND:US:10Y", AssetType.BOND))
    }

    // ------------------------------------------------------------ chains in the code follow the list

    @Test
    fun chainInCodeFollowsTheList() {
        val api = MarketApi()
        assertEquals(Quellenrang.chainOf(Datenart.KURS), api.chainKeys(Datenart.KURS))
        assertEquals(Quellenrang.chainOf(Datenart.HISTORIE_TAGE), api.chainKeys(Datenart.HISTORIE_TAGE))
        // intraday uses the same chain: its sources are in it in the same order
        val tage = api.chainKeys(Datenart.HISTORIE_INTRADAY)
        assertEquals(Quellenrang.chainOf(Datenart.HISTORIE_INTRADAY), tage.filter { it in Quellenrang.chainOf(Datenart.HISTORIE_INTRADAY) })
        // main source first, own price file last
        assertEquals(Q.YAHOO, api.chainKeys(Datenart.KURS).first())
        assertEquals(Q.EIGENE, api.chainKeys(Datenart.KURS).last())
        // each class sees the sources in the order of its list
        for (art in listOf(Datenart.KURS, Datenart.HISTORIE_TAGE)) for (k in Klasse.values()) {
            val soll = Quellenrang.sourcePriority(art, k).filter { it.bedingung.inKette }.map { it.quelle }
            val kette = api.chainKeys(art)
            assertEquals("$art $k", soll, kette.filter { it in soll })
        }
    }

    private fun rootOf(): File =
        listOf("src/main/java/app/tryfolio", "../app/src/main/java/app/tryfolio").map { File(it) }.first { it.isDirectory }

    private val MARKE = Regex("// rang:([a-z_]+):([a-z]+)")

    // order of the markers in the code (by the files in which a data type is located)
    private fun marksOf(art: Datenart, dateien: List<String>): List<String> =
        dateien.flatMap { f ->
            File(rootOf(), f).readLines().mapNotNull { z -> MARKE.find(z)?.takeIf { it.groupValues[1] == art.name.lowercase() }?.groupValues?.get(2) }
        }

    @Test
    fun markersInCodeFollowTheList() {
        val dateien = mapOf(
            Datenart.SUCHE to listOf("market/MarketApi.kt"),
            Datenart.PROFIL to listOf("AppState.kt"),
            Datenart.ABSCHLUESSE to listOf("AppState.kt"),
            Datenart.DIVIDENDEN to listOf("market/MarketApi.kt"),
            Datenart.SPLITS to listOf("market/MarketApi.kt"),
            Datenart.ETF_BESTAND to listOf("AppState.kt"),
            Datenart.OPTIONSKETTE to listOf("market/MarketRepository.kt"),
            Datenart.TERMINE to listOf("AppState.kt"),
            Datenart.ANALYSTEN to listOf("AnalystenAbruf.kt"),
            Datenart.NACHRICHTEN to listOf("AppState.kt"),
        )
        // the app's catalog is in the UI, not in these files
        val ohneMarke = setOf(Q.LOKAL)
        for ((art, f) in dateien) {
            assertEquals(art.name, Quellenrang.chainOf(art).filter { it !in ohneMarke }, marksOf(art, f))
        }
    }

    @Test
    fun optionDataRunsThroughAChain() {
        // all places with option data call market.optionskette; only there does the code ask Yahoo's chain
        val treffer = rootOf().walkTopDown().filter { it.extension == "kt" }
            .filter { f -> f.readLines().any { it.contains("api.optionChain(") && !it.trimStart().startsWith("//") } }
            .map { it.name }.toList()
        assertEquals(listOf("MarketRepository.kt"), treffer)
    }

    // ------------------------------------------------------------ disable switches

    @Test
    fun disabledSourceIsSkipped() = runBlocking {
        val a = Fake(mapOf("AAPL" to quote("AAPL")))
        val b = Fake(mapOf("AAPL" to quote("AAPL", 11.0, "Finnhub")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), a, false), Schaltbar(listOf(Q.FINNHUB), b)), listOf(listOf(Q.YAHOO), listOf(Q.FINNHUB)), Datenart.KURS)
        Quellenwahl.setTo(setOf(Q.YAHOO))
        // the main source is skipped too, without asking
        assertEquals(11.0, kette.pricesOf(listOf("AAPL")).getValue("AAPL").price, 0.0)
        assertTrue(a.gefragt.isEmpty())
        assertEquals(listOf("AAPL"), b.gefragt)
        assertEquals(Q.FINNHUB, kette.zuletztSchluessel)
        // on again: the main source answers first
        Quellenwahl.setTo(emptySet())
        assertEquals(10.0, kette.pricesOf(listOf("AAPL")).getValue("AAPL").price, 0.0)
        assertEquals(Q.YAHOO, kette.zuletztSchluessel)
    }

    @Test
    fun allSourcesOffYieldsAndRequestsNothing() = runBlocking {
        val a = Fake(mapOf("AAPL" to quote("AAPL")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), a, false)))
        Quellenwahl.setTo(setOf(Q.YAHOO))
        assertTrue(kette.pricesOf(listOf("AAPL")).isEmpty())
        assertTrue(kette.candlesFor("AAPL", "1y", "1d").candles.isEmpty())
        assertTrue(a.gefragt.isEmpty())
    }

    @Test
    fun realChainWithDisabledPrimaryMakesNoRequest() = runBlocking {
        // without keys all fallback sources for a US stock are silent; with Yahoo off nothing remains
        Quellenwahl.setTo(setOf(Q.YAHOO))
        assertTrue(MarketApi().quotes(listOf("AAPL")).isEmpty())
    }

    @Test
    fun toggleOfOneSourceLeavesOthersUntouched() {
        Quellenwahl.setTo(setOf(Q.BINANCE))
        assertFalse(Quellenwahl.allowed(Q.BINANCE))
        assertTrue(Quellenwahl.allowed(Q.FRANKFURTER))
        assertTrue(Quellenwahl.allowed(Q.YAHOO))
        // the app's catalog cannot be disabled
        Quellenwahl.setTo(setOf(Q.LOKAL))
        assertTrue(Quellenwahl.allowed(Q.LOKAL))
        assertEquals(setOf(Q.BINANCE), Quellenwahl.toggledSet(emptySet(), Q.BINANCE, an = false))
        assertEquals(emptySet<String>(), Quellenwahl.toggledSet(setOf(Q.BINANCE), Q.BINANCE, an = true))
        assertEquals(emptySet<String>(), Quellenwahl.toggledSet(emptySet(), Q.LOKAL, an = false))
        assertEquals(setOf("a", "b"), Quellenwahl.readFrom(Quellenwahl.text(setOf("b", "a"))))
    }

    @Test
    fun hostOfADisabledSourceIsDetected() {
        assertEquals(Q.YAHOO, Quellenwahl.sourceKeyForHost("query1.finance.yahoo.com"))
        assertEquals(Q.FINNHUB, Quellenwahl.sourceKeyForHost("finnhub.io"))
        assertEquals(Q.KRAKEN, Quellenwahl.sourceKeyForHost("api.kraken.com"))
        assertNull(Quellenwahl.sourceKeyForHost("example.org"))
        // the ECB has no host switch: its rate data keeps running, only the price tier is skipped
        assertNull(Quellenwahl.sourceKeyForHost("data-api.ecb.europa.eu"))
    }

    @Test
    fun bundleBlockOverridesTheUserToggle() {
        val gesperrt = Quellenbuendel.EINGEBAUT.copy(quellen = Quellenbuendel.EINGEBAUT.quellen + ("kursfrei" to Quellenbuendel.Quelle(aus = true)))
        Quellen.resetForTest(gesperrt)
        // the user has disabled nothing, still Binance is not asked
        assertTrue(Quellenwahl.isBlockedByBundle(Q.BINANCE))
        assertFalse(Quellenwahl.allowed(Q.BINANCE))
        assertFalse(Quellenwahl.canEnable(Q.BINANCE))
        // Frankfurter also belongs to this entry, Yahoo does not
        assertFalse(Quellenwahl.allowed(Q.FRANKFURTER))
        assertTrue(Quellenwahl.allowed(Q.YAHOO))
        assertTrue(Quellenwahl.canEnable(Q.YAHOO))
        // the switch row shows the state "locked by the publisher"
        val z = Quellenrang.zustand(Quellenrang.quelle(Q.BINANCE)!!, aus = false, buendelAus = Quellenwahl.isBlockedByBundle(Q.BINANCE), hatZugang = true, pausiertBis = 0, letzte = 0, jetzt = 1_000)
        assertEquals(Quellenrang.Zustand.AusBuendel, z)
        // a user switch alone gives back the user's choice after the lock is lifted
        Quellen.resetForTest(null)
        assertTrue(Quellenwahl.allowed(Q.BINANCE))
    }

    @Test
    fun blockedSourceInChainStaysSilent() = runBlocking {
        Quellen.resetForTest(Quellenbuendel.EINGEBAUT.copy(quellen = Quellenbuendel.EINGEBAUT.quellen + ("kursfrei" to Quellenbuendel.Quelle(aus = true))))
        val f = Fake(mapOf("BTC-USD" to quote("BTC-USD")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.KRAKEN, Q.BINANCE), f)))
        assertTrue(kette.pricesOf(listOf("BTC-USD")).isEmpty())
        assertTrue(f.gefragt.isEmpty())
    }

    // ------------------------------------------------------------ Frankfurt alias

    @Test
    fun aliasGetsTheCanonicalSymbol() = runBlocking {
        // Xetra stock under the Frankfurt alias: Yahoo asks SAP.F, the fallback sources SAP.DE
        Symbolabbild.rememberIt("SAP.F", "SAP.DE")
        val yahoo = Fake()
        val ersatz = Fake(mapOf("SAP.DE" to quote("SAP.DE", 150.0, "Finnhub")))
        val kette = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), yahoo, false), Schaltbar(listOf(Q.FINNHUB), ersatz, true)))
        val r = kette.pricesOf(listOf("SAP.F"))
        assertEquals(listOf("SAP.F"), yahoo.gefragt)
        assertEquals(listOf("SAP.DE"), ersatz.gefragt)
        // the response returns under the requested symbol
        assertEquals(150.0, r.getValue("SAP.F").price, 0.0)
        assertEquals("SAP.F", r.getValue("SAP.F").symbol)
        // candles: canonical too
        kette.candlesFor("SAP.F", "1y", "1d")
        assertEquals(listOf("SAP.DE", "SAP.DE"), ersatz.gefragt)
    }

    @Test
    fun aliasMappingWithIsinAndRevert() {
        Symbolabbild.rememberIt("SAP.F", "SAP.DE")
        val a = Symbolabbild.von("SAP.F")
        assertEquals("SAP.F", a.daten)
        assertEquals("SAP.DE", a.kanonisch)
        // without mapping the symbol is its own canonical one
        assertEquals("AAPL", Symbolabbild.canonicalCycleKey("AAPL"))
        // if the alias is discarded (Frankfurt no longer active), every source asks the symbol itself again
        Symbolabbild.forgetAll("SAP.F")
        assertEquals("SAP.F", Symbolabbild.canonicalCycleKey("SAP.F"))
        Symbolabbild.rememberIt("SAP.F", "SAP.F")
        assertEquals("SAP.F", Symbolabbild.canonicalCycleKey("SAP.F"))
    }

    // ------------------------------------------------------------ status and source

    @Test
    fun lastResponderIsTracked() = runBlocking {
        val leer = Fake()
        val voll = Fake(mapOf("AAPL" to quote("AAPL", 5.0)))
        val kette = KursQuellenKette(listOf(leer, voll), listOf(listOf(Q.YAHOO), listOf(Q.FINNHUB)), Datenart.KURS)
        assertNull(kette.zuletztSchluessel)
        kette.pricesOf(listOf("AAPL"))
        assertEquals(1, kette.zuletztAntwortete)
        assertEquals(Q.FINNHUB, kette.zuletztSchluessel)
        assertTrue(Quellenstand.zuletzt(Datenart.KURS, Q.FINNHUB) > 0)
        assertEquals(0L, Quellenstand.zuletzt(Datenart.KURS, Q.YAHOO))
        assertTrue(Quellenstand.lastAnswerAnywhere(Q.FINNHUB) > 0)
    }

    @Test
    fun candlesCarryTheDataTypeOfTheInterval() = runBlocking {
        val q = object : KursQuelle by Fake() {
            override suspend fun candlesFor(kennung: String, range: String, interval: String) = Series(listOf(Candle(1L, 1.0, 1.0, 1.0, 1.0)))
        }
        val kette = KursQuellenKette(listOf(q), listOf(listOf(Q.KRAKEN)), Datenart.HISTORIE_TAGE)
        kette.candlesFor("BTC-USD", "1d", "5m")
        kette.candlesFor("BTC-USD", "1y", "1d")
        assertTrue(Quellenstand.zuletzt(Datenart.HISTORIE_INTRADAY, Q.KRAKEN) > 0)
        assertTrue(Quellenstand.zuletzt(Datenart.HISTORIE_TAGE, Q.KRAKEN) > 0)
    }

    @Test
    fun stateOfASource() {
        val finnhub = Quellenrang.quelle(Q.FINNHUB)!!
        val yahoo = Quellenrang.quelle(Q.YAHOO)!!
        val sec = Quellenrang.quelle(Q.SEC)!!
        val jetzt = 10_000_000L
        assertEquals(Quellenrang.Zustand.KeinSchluessel, Quellenrang.zustand(finnhub, false, false, false, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.KeinKontakt, Quellenrang.zustand(sec, false, false, false, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.AusNutzer, Quellenrang.zustand(yahoo, true, false, true, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.AusBuendel, Quellenrang.zustand(yahoo, true, true, true, 0, 0, jetzt))
        assertEquals(Quellenrang.Zustand.Ruht(jetzt + 1), Quellenrang.zustand(yahoo, false, false, true, jetzt + 1, jetzt - 5, jetzt))
        assertEquals(Quellenrang.Zustand.Antwortet(120_000), Quellenrang.zustand(yahoo, false, false, true, 0, jetzt - 120_000, jetzt))
        assertEquals(Quellenrang.Zustand.NochNicht, Quellenrang.zustand(yahoo, false, false, true, 0, 0, jetzt))
        // an expired pause no longer counts
        assertEquals(Quellenrang.Zustand.Antwortet(10), Quellenrang.zustand(yahoo, false, false, true, jetzt - 1, jetzt - 10, jetzt))
    }

    @Test
    fun sourceToDisplayForNamesInPrice() {
        for (n in listOf(MassiveKurse.NAME, TiingoKurse.NAME, TwelveDataKurse.NAME, FinnhubKurse.NAME, FrankfurterKurse.NAME, EzbKurse.NAME, EigeneKurse.NAME, "Kraken", "Binance")) {
            assertNotNull(n, Quellenrang.sourceByDisplayName(n))
        }
        assertNull(Quellenrang.sourceByDisplayName(""))
        assertNull(Quellenrang.sourceByDisplayName("NasdaqGS"))
        assertEquals(Q.EZB, Quellenrang.sourceByDisplayName(EzbKurse.NAME)!!.schluessel)
        assertEquals(Q.EIGENE, Quellenrang.sourceByDisplayName(EigeneKurse.NAME)!!.schluessel)
        // only closing prices get the note in the ticket
        assertNotNull(Quellenrang.closingPriceSource(MassiveKurse.NAME))
        assertNotNull(Quellenrang.closingPriceSource(EigeneKurse.NAME))
        assertNotNull(Quellenrang.closingPriceSource(EzbKurse.NAME))
        assertNull(Quellenrang.closingPriceSource(FinnhubKurse.NAME))
        assertNull(Quellenrang.closingPriceSource("Kraken"))
        assertNull(Quellenrang.closingPriceSource("NasdaqGS"))
    }

    // ------------------------------------------------------------ additional sources

    @Test
    fun extraSourcesPlugInWithoutChangingTheList() {
        val vorher = Quellenrang.chainOf(Datenart.KURS)
        QuellenrangZusatz.testQuellen = listOf(Quellenrang.Quelle("test", "Testquelle", hosts = listOf("test.example")))
        QuellenrangZusatz.testEinhaenge = listOf(
            QuellenrangZusatz.Einhang(Datenart.KURS, setOf(Klasse.US_AKTIE), Quellenrang.Stufe("test"), hinter = Q.YAHOO),
            QuellenrangZusatz.Einhang(Datenart.KURS, setOf(Klasse.EU_AKTIE), Quellenrang.Stufe("test")),
        )
        assertEquals(listOf(Q.YAHOO, "test", Q.FINNHUB), Quellenrang.sourcePriority(Datenart.KURS, Klasse.US_AKTIE).map { it.quelle }.take(3))
        // without a value the additional source comes before the own price file
        assertEquals(listOf(Q.YAHOO, "test", Q.EIGENE), Quellenrang.sourcePriority(Datenart.KURS, Klasse.EU_AKTIE).map { it.quelle })
        assertTrue(Quellenrang.chainOf(Datenart.KURS, strikt = true).contains("test"))
        assertEquals(Q.YAHOO, Quellenrang.chainOf(Datenart.KURS).first())
        // no duplication on repeated registration
        assertEquals(1, Quellenrang.sourcePriority(Datenart.KURS, Klasse.US_AKTIE).count { it.quelle == "test" })
        QuellenrangZusatz.testEinhaenge = null
        QuellenrangZusatz.testQuellen = null
        assertEquals(vorher, Quellenrang.chainOf(Datenart.KURS))
    }

    // ------------------------------------------------------------ metrics from the same fill

    @Test
    fun metricGapsAreFilled() {
        val k = KennzahlLuecken
        assertTrue(k.gapIn(null))
        assertTrue(k.gapIn(mapOf("trailingPE" to 20.0)))
        assertFalse(k.gapIn(mapOf("trailingPE" to 20.0, "priceToBook" to 3.0)))
        // existing values stay, empty ones come from the profile
        val m = k.supplemented(mapOf("trailingPE" to 20.0), 99.0, 3.0, 4.5, 2.0)
        assertEquals(20.0, m.getValue("trailingPE"), 0.0)
        assertEquals(3.0, m.getValue("priceToBook"), 0.0)
        assertEquals(4.5, m.getValue("epsTrailingTwelveMonths"), 0.0)
        assertEquals(0.02, m.getValue("trailingAnnualDividendYield"), 1e-12)
        // empty profile values create no fields
        assertTrue(k.supplemented(null, 0.0, 0.0, 0.0, 0.0).isEmpty())
        assertEquals(20, k.HOECHSTENS)
    }

    // ------------------------------------------------------------ Texts

    @Test
    fun textsInBothLanguages() {
        assertEquals(QuellenrangTexte.keyOf(true), QuellenrangTexte.keyOf(false))
        for (de in listOf(true, false)) {
            for (a in Datenart.values()) assertTrue("$a $de", QuellenrangTexte.dataKindText(a, de).isNotBlank())
            for (k in Klasse.values()) assertTrue("$k $de", QuellenrangTexte.classFor(k, de).isNotBlank())
            for (b in Bedingung.values()) if (b != Bedingung.IMMER) assertTrue("$b $de", QuellenrangTexte.sourceCondition(b, de).isNotBlank())
            for (q in Quellenrang.QUELLEN) assertTrue(q.schluessel, q.displayOf(de).isNotBlank())
            for (k in QuellenrangTexte.keyOf(de)) {
                val t = QuellenrangTexte.text(de, k)
                assertFalse("$k $de", t.contains('—') || t.contains('–') || t.contains("..."))
            }
        }
        val z = QuellenrangTexte.zustand(Quellenrang.Zustand.Ruht(1L), { "x" }, { "14:30" }, true)
        assertEquals("ruht bis 14:30 nach Fehler", z)
        assertEquals("zuletzt geantwortet vor 2 Min.", QuellenrangTexte.zustand(Quellenrang.Zustand.Antwortet(120_000), { "vor 2 Min." }, { "" }, true))
        assertEquals("kein Schlüssel hinterlegt", QuellenrangTexte.zustand(Quellenrang.Zustand.KeinSchluessel, { "" }, { "" }, true))
    }

    @Test
    fun yahooShowsTheActualFallbackSources() {
        val namen = QuellenrangTexte.fallbackList(true)
        for (n in listOf("Kraken", "Binance", "EZB", "Frankfurter")) assertTrue(n, n in namen)
        for (n in listOf("Finnhub", "Massive", "Tiingo", "Twelve Data")) assertTrue(n, namen.any { it.startsWith(n) && it.contains("Schlüssel") })
        assertEquals("Kraken", namen.first())
    }
}
