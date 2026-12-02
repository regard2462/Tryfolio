package app.tryfolio.market

import app.tryfolio.data.Candle
import app.tryfolio.engine.Quellenbuendel
import app.tryfolio.i18n.KursRueckfallTexte
import app.tryfolio.market.KryptoFreiKurse.Anbieter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

// Rueckfall hinter Yahoo ohne Schluessel: Krypto (Kraken, Binance) und Wechselkurse (Frankfurter). Die Antworten
// sind kurze, selbst geschriebene Beispiele im Format der Anbieter, ohne Netzabruf.
class Fassung081KryptoDevisenRueckfallTest {

    // Kraken braucht die Zustimmung des Nutzers (Bedingungen: nur zum eigenen Nutzen), die Tests dieser Klasse gehen davon aus, dass sie vorliegt
    @Before fun vorher() {
        app.tryfolio.engine.Quellenwahl.zustimmungSetzen(app.tryfolio.engine.Quellenwahl.zustimmungsQuellen().map { it.schluessel }.toSet())
    }

    @After fun nachher() {
        app.tryfolio.engine.Quellenwahl.zustimmungSetzen(emptySet())
    }

    @Test
    fun ohneZustimmungFragtDieKetteKrakenNicht() = runBlocking {
        app.tryfolio.engine.Quellenwahl.zustimmungSetzen(emptySet())
        val netz = Netz { 200 to krakenTicker }
        assertTrue(quelle(netz).kurse(listOf("BTC-USD")).isEmpty())
        assertEquals(0, netz.anzahl("kraken"))
        // EUR-Paare behalten Binance
        val eur = Netz { if ("kraken" in it) 200 to krakenTicker else 200 to binanceTicker }
        assertEquals("Binance", quelle(eur).kurse(listOf("BTC-EUR")).getValue("BTC-EUR").exchange)
        assertEquals(0, eur.anzahl("kraken"))
        // mit Zustimmung fragt die Kette Kraken
        app.tryfolio.engine.Quellenwahl.zustimmen(app.tryfolio.engine.Quellenrang.Q.KRAKEN, true)
        val mit = Netz { 200 to krakenTicker }
        assertEquals("Kraken", quelle(mit).kurse(listOf("BTC-USD")).getValue("BTC-USD").exchange)
    }

    private val tag = 86_400_000L
    private val heute = MassiveKurse.tagAus("2026-11-14")!!
    private val jetzt = heute * tag + 12 * 3_600_000L

    // Uhr, die bei jedem Aufruf 1,5 Sekunden weiterlaeuft, damit der Mindestabstand der Quellen immer erfuellt ist
    private class Lauf(var t: Long) { fun jetzt(): Long { t += 1_500L; return t } }

    private val krakenTicker = """{"error":[],"result":{"XXBTZUSD":{"a":["64798.10000","1","1.000"],"b":["64798.00000","2","2.000"],"c":["64798.00000","0.00078864"],"v":["2792.9","3249.9"],"p":["64640.7","64697.7"],"t":[162615,195044],"l":["63840.00000","63840.00000"],"h":["65633.50000","65633.50000"],"o":"65314.60000"}}}"""
    private val krakenFehler = """{"error":["EQuery:Unknown asset pair"]}"""
    private val krakenLimit = """{"error":["EAPI:Rate limit exceeded"]}"""
    private val binanceTicker = """{"symbol":"BTCEUR","priceChange":"-56.99","lastPrice":"64860.01000000","prevClosePrice":"64917.0","openPrice":"64917.00000000","highPrice":"65696.16000000","lowPrice":"63905.01000000","volume":"20969.1"}"""
    private val krakenKerzen = """{"error":[],"result":{"XETHZEUR":[[1732579200,"3265.14","3306.03","3107.45","3168.01","3192.06","6605.67",44774],[1732665600,"3168.01","3487.18","3149.53","3460.57","3362.56","8987.73",34198]],"last":1732665600}}"""
    private val binanceKerzen = """[[1794700800000,"64150.01","66132.01","62006.00","65351.05","29231.16",1794787199999,"1884357980.75",7395485,"13224.04","853161645.97","0"],[1794787200000,"65351.05","65696.16","63905.01","64860.00","17645.97",1794873599999,"1141950468.27",3966700,"9062.31","586559363.25","0"]]"""

    // ---------------------------------------------------------------- Zuordnung und Auswahl der Stufe

    @Test
    fun symbolZuordnung() {
        val btc = KryptoFreiKurse.paar("BTC-USD")!!
        assertEquals("BTC", btc.basis); assertEquals("USD", btc.gegen)
        assertEquals("XBTUSD", KryptoFreiKurse.produkt(Anbieter.KRAKEN, btc))
        assertEquals("BTCUSD", KryptoFreiKurse.produkt(Anbieter.BINANCE, btc))
        val doge = KryptoFreiKurse.paar("DOGE-EUR")!!
        assertEquals("XDGEUR", KryptoFreiKurse.produkt(Anbieter.KRAKEN, doge))
        assertEquals("DOGEEUR", KryptoFreiKurse.produkt(Anbieter.BINANCE, doge))
        assertEquals("ETHGBP", KryptoFreiKurse.produkt(Anbieter.KRAKEN, KryptoFreiKurse.paar("ETH-GBP")!!))
        for (s in listOf("AAPL", "BRK-B", "EURUSD=X", "^GSPC", "BTC-JPY", "BTC", "btc-usd", "SAP.DE")) assertNull(s, KryptoFreiKurse.paar(s))
    }

    @Test
    fun stufenReihenfolgeOhneBinanceInDollar() {
        assertEquals(listOf(Anbieter.KRAKEN), KryptoFreiKurse.reihenfolge(KryptoFreiKurse.paar("BTC-USD")!!))
        assertEquals(listOf(Anbieter.KRAKEN, Anbieter.BINANCE), KryptoFreiKurse.reihenfolge(KryptoFreiKurse.paar("ETH-EUR")!!))
        assertEquals(Anbieter.BINANCE, KryptoFreiKurse.anbieterZu("Binance"))
        assertNull(KryptoFreiKurse.anbieterZu("Coinbase"))
        assertNull(KryptoFreiKurse.anbieterZu("ECB"))
    }

    @Test
    fun abstaendeJeAnbieter() {
        assertEquals("5", KryptoFreiKurse.abstand(Anbieter.KRAKEN, "2m")!!.code)
        assertEquals("1440", KryptoFreiKurse.abstand(Anbieter.KRAKEN, "1d")!!.code)
        assertEquals("10080", KryptoFreiKurse.abstand(Anbieter.KRAKEN, "1wk")!!.code)
        assertEquals("1mo", KryptoFreiKurse.abstand(Anbieter.KRAKEN, "1mo")!!.verdichten)
        assertNull(KryptoFreiKurse.abstand(Anbieter.KRAKEN, "90m"))
        assertEquals("30m", KryptoFreiKurse.abstand(Anbieter.BINANCE, "30m")!!.code)
        assertEquals("1w", KryptoFreiKurse.abstand(Anbieter.BINANCE, "1wk")!!.code)
        assertEquals("1M", KryptoFreiKurse.abstand(Anbieter.BINANCE, "1mo")!!.code)
        assertEquals(31L, KryptoFreiKurse.zeitraumTage("1mo")); assertEquals(3_660L, KryptoFreiKurse.zeitraumTage("10y")); assertNull(KryptoFreiKurse.zeitraumTage("max"))
    }

    @Test
    fun adressenUndZeitformat() {
        val btc = KryptoFreiKurse.paar("BTC-USD")!!
        assertEquals("https://api.kraken.com/0/public/Ticker?pair=XBTUSD", KryptoFreiKurse.quoteAdresse(Anbieter.KRAKEN, btc))
        val eur = KryptoFreiKurse.paar("BTC-EUR")!!
        assertEquals("https://data-api.binance.vision/api/v3/ticker/24hr?symbol=BTCEUR", KryptoFreiKurse.quoteAdresse(Anbieter.BINANCE, eur))
        val k = KryptoFreiKurse.kerzenAdresse(Anbieter.KRAKEN, btc, KryptoFreiKurse.abstand(Anbieter.KRAKEN, "1d")!!, 1_732_579_200_000L, jetzt)
        assertTrue(k, k.endsWith("interval=1440&since=1732579199"))
        val b = KryptoFreiKurse.kerzenAdresse(Anbieter.BINANCE, eur, KryptoFreiKurse.abstand(Anbieter.BINANCE, "1d")!!, 1_000L, 2_000L)
        assertTrue(b, b.endsWith("symbol=BTCEUR&interval=1d&startTime=1000&endTime=2000&limit=1000"))
    }

    @Test
    fun blaetternUndAbgeschnitten() {
        val voll = List(1000) { Candle(it * 1000L, 1.0, 1.0, 1.0, 1.0) }
        assertEquals(999_001L, KryptoFreiKurse.naechsterStart(Anbieter.BINANCE, voll, 0L, 1000L))
        assertNull(KryptoFreiKurse.naechsterStart(Anbieter.BINANCE, voll.take(10), 0L, 1000L))
        assertNull(KryptoFreiKurse.naechsterStart(Anbieter.KRAKEN, List(720) { Candle(it * 1000L, 1.0, 1.0, 1.0, 1.0) }, 0L, 1000L))
        val spaet = listOf(Candle(100 * tag, 1.0, 1.0, 1.0, 1.0))
        assertTrue(KryptoFreiKurse.abgeschnitten(Anbieter.KRAKEN, spaet, true, 0L, tag))
        assertFalse(KryptoFreiKurse.abgeschnitten(Anbieter.KRAKEN, spaet, false, 0L, tag))
        assertFalse(KryptoFreiKurse.abgeschnitten(Anbieter.BINANCE, spaet, true, 0L, tag))
        assertFalse(KryptoFreiKurse.abgeschnitten(Anbieter.KRAKEN, listOf(Candle(tag, 1.0, 1.0, 1.0, 1.0)), true, 0L, tag))
    }

    @Test
    fun statusUndSperre() {
        assertEquals(429, KryptoFreiKurse.statusVon(Anbieter.KRAKEN, 200, krakenLimit))
        assertEquals(200, KryptoFreiKurse.statusVon(Anbieter.KRAKEN, 200, krakenTicker))
        assertEquals(200, KryptoFreiKurse.statusVon(Anbieter.BINANCE, 200, krakenLimit))
        for (c in listOf(403, 418, 429, 451)) assertTrue(c.toString(), KryptoFreiKurse.sperrend(c))
        for (c in listOf(200, 400, 404, 500)) assertFalse(c.toString(), KryptoFreiKurse.sperrend(c))
    }

    // ---------------------------------------------------------------- Leser

    @Test
    fun kurseDerBeidenAnbieter() {
        val usd = KryptoFreiKurse.paar("BTC-USD")!!
        val k = KryptoFreiKurse.quoteLesen(Anbieter.KRAKEN, usd, "BTC-USD", krakenTicker, jetzt)!!
        assertEquals(64798.0, k.price, 1e-9); assertEquals(65314.6, k.prevClose, 1e-9)
        assertEquals(65633.5, k.dayHigh, 1e-9); assertEquals(63840.0, k.dayLow, 1e-9)
        assertEquals("Kraken", k.exchange); assertEquals("USD", k.nativeCurrency); assertEquals("REGULAR", k.marketState)
        val b = KryptoFreiKurse.quoteLesen(Anbieter.BINANCE, KryptoFreiKurse.paar("BTC-EUR")!!, "BTC-EUR", binanceTicker, jetzt)!!
        assertEquals(64860.01, b.price, 1e-9); assertEquals(64917.0, b.prevClose, 1e-9)
        assertEquals("EUR", b.nativeCurrency); assertEquals("Binance", b.exchange)
        assertNull(KryptoFreiKurse.quoteLesen(Anbieter.KRAKEN, usd, "BTC-USD", krakenFehler, jetzt))
        assertNull(KryptoFreiKurse.quoteLesen(Anbieter.BINANCE, usd, "BTC-USD", """{"code":-1121,"msg":"Invalid symbol."}""", jetzt))
        assertNull(KryptoFreiKurse.quoteLesen(Anbieter.KRAKEN, usd, "BTC-USD", "<html>", jetzt))
    }

    @Test
    fun kerzenDerBeidenAnbieter() {
        val k = KryptoFreiKurse.kerzenLesen(Anbieter.KRAKEN, krakenKerzen)!!
        assertEquals(2, k.size); assertEquals(1_732_579_200_000L, k[0].t)
        assertEquals(3265.14, k[0].open, 1e-9); assertEquals(3306.03, k[0].high, 1e-9); assertEquals(3107.45, k[0].low, 1e-9)
        assertEquals(3168.01, k[0].close, 1e-9); assertEquals(6605.67, k[0].volume, 1e-9)
        val b = KryptoFreiKurse.kerzenLesen(Anbieter.BINANCE, binanceKerzen)!!
        assertEquals(2, b.size); assertEquals(1_794_700_800_000L, b[0].t); assertEquals(65351.05, b[0].close, 1e-9); assertEquals(62006.0, b[0].low, 1e-9)
        assertNull(KryptoFreiKurse.kerzenLesen(Anbieter.KRAKEN, krakenFehler))
        assertNull(KryptoFreiKurse.kerzenLesen(Anbieter.BINANCE, "kein json"))
        assertTrue(KryptoFreiKurse.kerzenLesen(Anbieter.BINANCE, "[]")!!.isEmpty())
    }

    // ---------------------------------------------------------------- Stufen und Kette

    private fun krakenTage(n: Int): String {
        val ende = Math.floorDiv(jetzt, tag)
        return (n - 1 downTo 0).joinToString(",", "{\"error\":[],\"result\":{\"XXBTZUSD\":[", "],\"last\":1}}") { i ->
            "[${(ende - i) * 86_400L},\"10\",\"12\",\"9\",\"11\",\"10\",\"5\",1]"
        }
    }

    private class Netz(val antworten: (String) -> Pair<Int, String>) {
        val adressen = ArrayList<String>()
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, _ ->
            adressen += a
            val r = antworten(a)
            MarketApi.Antwort(r.first, r.second)
        }
        fun anzahl(teil: String) = adressen.count { teil in it }
    }

    private fun quelle(netz: Netz, lauf: Lauf = Lauf(jetzt)) =
        KryptoFreiQuelle(Anbieter.values().map { KryptoFreiStufe(it, netz.abruf, { null }, lauf::jetzt) }, lauf::jetzt)

    @Test
    fun krakenAntwortetUndBinanceBleibtUnberuehrt() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenTicker else 200 to binanceTicker }
        val q = quelle(netz).kurse(listOf("BTC-USD", "AAPL", "EURUSD=X"))
        assertEquals(setOf("BTC-USD"), q.keys)
        assertEquals("Kraken", q.getValue("BTC-USD").exchange)
        assertEquals(1, netz.adressen.size)
    }

    @Test
    fun unbekanntesPaarBeiKrakenDannBinance() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenFehler else 200 to binanceTicker }
        val q = quelle(netz).kurse(listOf("BTC-EUR"))
        assertEquals("Binance", q.getValue("BTC-EUR").exchange)
        assertEquals(1, netz.anzahl("kraken")); assertEquals(1, netz.anzahl("binance"))
        // Ein Dollar-Paar hat hinter Kraken keine Stufe mehr
        assertTrue(quelle(netz).kurse(listOf("BTC-USD")).isEmpty())
    }

    @Test
    fun sperreEinerStufeGiltFuerDieSitzung() = runBlocking {
        val netz = Netz { if ("kraken" in it) 429 to "" else 200 to binanceTicker }
        val quelle = quelle(netz)
        assertEquals("Binance", quelle.kurse(listOf("BTC-EUR")).getValue("BTC-EUR").exchange)
        assertEquals("Binance", quelle.kurse(listOf("ETH-EUR")).getValue("ETH-EUR").exchange)
        assertEquals(1, netz.anzahl("kraken"))
    }

    @Test
    fun krakenMeldetBegrenzungImKoerperAlsSperre() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenLimit else 200 to binanceTicker }
        val quelle = quelle(netz)
        quelle.kurse(listOf("BTC-USD")); quelle.kurse(listOf("ETH-USD"))
        assertEquals(1, netz.anzahl("kraken"))
    }

    @Test
    fun binanceNurOhneDollarPaar() = runBlocking {
        val netz = Netz { if ("binance" in it) 200 to binanceTicker else 403 to "" }
        val usd = quelle(netz).kurse(listOf("BTC-USD"))
        assertTrue(usd.isEmpty()); assertEquals(0, netz.anzahl("binance"))
        val eur = quelle(netz).kurse(listOf("BTC-EUR"))
        assertEquals("Binance", eur.getValue("BTC-EUR").exchange)
        assertEquals(1, netz.anzahl("binance.vision/api/v3/ticker/24hr?symbol=BTCEUR"))
    }

    @Test
    fun kerzenAbKraken() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenTage(40) else 404 to "" }
        val s = quelle(netz).kerzen("BTC-USD", "1mo", "1d")
        assertEquals(32, s.candles.size)
        assertEquals(1, netz.adressen.size)
        assertTrue(netz.adressen[0], netz.adressen[0].contains("pair=XBTUSD&interval=1440&since="))
    }

    @Test
    fun abgeschnittenerVerlaufGehtAnDieNaechsteStufe() = runBlocking {
        // Kraken liefert 720 Tageskerzen, gefragt sind zehn Jahre: Anfang fehlt, Binance (Euro-Paar) uebernimmt
        val netz = Netz {
            when {
                "kraken" in it -> 200 to krakenTage(720)
                else -> 200 to "[[${heute * tag},\"1\",\"2\",\"0.5\",\"1.5\",\"3\"]]"
            }
        }
        val s = quelle(netz).kerzenZwischen("BTC-EUR", jetzt - 3_660 * tag, jetzt, "1d")
        assertEquals(1, s.candles.size)
        assertEquals(1, netz.anzahl("kraken")); assertEquals(1, netz.anzahl("binance.vision/api/v3/klines?symbol=BTCEUR"))
        val frei = Netz { if ("kraken" in it) 200 to krakenTage(720) else 404 to "" }
        assertTrue(quelle(frei).kerzenZwischen("BTC-USD", jetzt - 3_660 * tag, jetzt, "1d").candles.isEmpty())
        // ein Zeitraum innerhalb der 720 Kerzen reicht
        val ok = Netz { if ("kraken" in it) 200 to krakenTage(720) else 404 to "" }
        assertEquals(365, quelle(ok).kerzenZwischen("BTC-USD", jetzt - 364 * tag, jetzt, "1d").candles.size)
    }

    @Test
    fun zuVieleSeitenGebenKeinenTeilverlauf() = runBlocking {
        val voll = (0 until 1000).joinToString(",", "[", "]") { "[${it * 86_400_000L},\"1\",\"2\",\"0.5\",\"1.5\",\"3\"]" }
        val netz = Netz { if ("binance" in it) 200 to voll else 404 to "" }
        val s = quelle(netz).kerzen("ETH-EUR", "10y", "1d")
        assertTrue(s.candles.isEmpty())
        assertEquals(Anbieter.BINANCE.maxSeiten, netz.anzahl("klines"))
    }

    @Test
    fun kerzenZweiMinutenKommenAlsFuenfMinuten() = runBlocking {
        val netz = Netz { if ("kraken" in it) 200 to krakenTage(3) else 404 to "" }
        quelle(netz).kerzen("BTC-USD", "1d", "2m")
        assertTrue(netz.adressen[0], netz.adressen[0].contains("interval=5&"))
    }

    @Test
    fun zwischenspeicherSpartAbrufe() = runBlocking {
        val netz = Netz { 200 to krakenTicker }
        val q = quelle(netz)
        q.kurse(listOf("BTC-USD")); q.kurse(listOf("BTC-USD"))
        assertEquals(1, netz.adressen.size)
    }

    // ---------------------------------------------------------------- Frankfurter

    private val reihe = """{"amount":1.0,"base":"EUR","start_date":"2026-11-05","end_date":"2026-11-13","rates":{"2026-11-05":{"JPY":177.85,"USD":1.1224},"2026-11-06":{"JPY":176.77,"USD":1.1165},"2026-11-09":{"JPY":176.79,"USD":1.1193},"2026-11-10":{"JPY":177.38,"USD":1.1214},"2026-11-11":{"JPY":177.18,"USD":1.1127},"2026-11-12":{"JPY":176.96,"USD":1.1081},"2026-11-13":{"JPY":176.83,"USD":1.1052}}}"""
    private val einTag = """{"amount":1.0,"base":"EUR","date":"2026-11-13","rates":{"USD":1.1052,"JPY":176.83}}"""

    @Test
    fun frankfurterLeser() {
        val r = FrankfurterKurse.lesen(reihe)!!
        assertEquals(7, r.size)
        assertEquals(1.1052, r.getValue(MassiveKurse.tagAus("2026-11-13")!!).getValue("USD"), 1e-9)
        val e = FrankfurterKurse.lesen(einTag)!!
        assertEquals(setOf(MassiveKurse.tagAus("2026-11-13")!!), e.keys)
        assertEquals(176.83, e.values.single().getValue("JPY"), 1e-9)
        assertNull(FrankfurterKurse.lesen("""{"message":"not found"}"""))
        assertNull(FrankfurterKurse.lesen("kein json"))
        assertTrue(FrankfurterKurse.lesen("""{"rates":{}}""")!!.isEmpty())
    }

    @Test
    fun frankfurterKursUndVortag() {
        val r = FrankfurterKurse.lesen(reihe)!!
        val eurusd = FrankfurterKurse.quote("EURUSD=X", r, jetzt)!!
        assertEquals(1.1052, eurusd.price, 1e-9); assertEquals(1.1081, eurusd.prevClose, 1e-9)
        assertEquals("Frankfurter", eurusd.exchange); assertEquals("CLOSED", eurusd.marketState); assertEquals("USD", eurusd.nativeCurrency)
        assertEquals(MassiveKurse.tagAus("2026-11-13")!! * tag + 13 * 3_600_000L + 15 * 60_000L, eurusd.marketTime)
        val usdjpy = FrankfurterKurse.quote("USDJPY=X", r, jetzt)!!
        assertEquals(176.83 / 1.1052, usdjpy.price, 1e-9); assertEquals(176.96 / 1.1081, usdjpy.prevClose, 1e-9)
        val euro = FrankfurterKurse.quote("USDEUR=X", r, jetzt)!!
        assertEquals(1.0 / 1.1052, euro.price, 1e-9)
        assertNull(FrankfurterKurse.quote("EURXXX=X", r, jetzt))
        assertNull(FrankfurterKurse.quote("EUREUR=X", r, jetzt))
        assertNull(FrankfurterKurse.quote("AAPL", r, jetzt))
        assertEquals(setOf("USD", "JPY"), FrankfurterKurse.wechselkurse(r).keys)
    }

    @Test
    fun frankfurterKerzenAbschnitteUndAdressen() {
        val r = FrankfurterKurse.lesen(reihe)!!
        val k = FrankfurterKurse.kerzen("EURUSD=X", r)
        assertEquals(7, k.size); assertEquals(1.1224, k[0].close, 1e-9); assertEquals(k[0].close, k[0].high, 0.0)
        assertTrue(k.zipWithNext().all { (a, b) -> a.t < b.t })
        assertEquals(2, MassiveKurse.verdichten(k, "1wk").size)
        assertEquals(1, MassiveKurse.verdichten(k, "1mo").size)
        assertEquals(listOf("USD"), FrankfurterKurse.waehrungen("EURUSD=X"))
        assertEquals(listOf("USD", "JPY"), FrankfurterKurse.waehrungen("USDJPY=X"))
        assertEquals(listOf("USD"), FrankfurterKurse.waehrungen("USDEUR=X"))
        assertTrue(FrankfurterKurse.waehrungen("BTC-USD").isEmpty())
        assertEquals("https://api.frankfurter.dev/v1/2026-11-02..?base=EUR", FrankfurterKurse.tabelleAdresse(MassiveKurse.tagAus("2026-11-02")!!))
        assertEquals("https://api.frankfurter.dev/v1/2026-11-02..2026-11-13?base=EUR&symbols=USD,JPY",
            FrankfurterKurse.reiheAdresse(MassiveKurse.tagAus("2026-11-02")!!, MassiveKurse.tagAus("2026-11-13")!!, listOf("USD", "JPY")))
        assertEquals(listOf(0L to 729L, 730L to 1459L, 1460L to 1500L), FrankfurterKurse.abschnitte(0L, 1500L))
        assertTrue(FrankfurterKurse.abschnitte(5L, 4L).isEmpty())
    }

    private fun frankfurter(netz: Netz) = FrankfurterQuelle(netz.abruf, { null }, Lauf(jetzt)::jetzt)

    @Test
    fun frankfurterQuelleKurseKerzenWechselkurse() = runBlocking {
        val netz = Netz { 200 to reihe }
        val q = frankfurter(netz)
        val k = q.kurse(listOf("EURUSD=X", "AAPL", "BTC-USD"))
        assertEquals(setOf("EURUSD=X"), k.keys)
        assertEquals(1.1052, k.getValue("EURUSD=X").price, 1e-9)
        assertEquals(1, netz.adressen.size)
        assertEquals(setOf("USD", "JPY"), q.wechselkurse().keys)
        assertEquals(1, netz.adressen.size)
        val s = q.kerzen("EURUSD=X", "1mo", "1d")
        assertEquals(7, s.candles.size)
        assertEquals(2, netz.adressen.size)
        assertTrue(netz.adressen[1], netz.adressen[1].endsWith("?base=EUR&symbols=USD"))
        assertEquals(2, q.kerzen("EURUSD=X", "1mo", "1wk").candles.size)
        assertTrue(q.kerzen("EURUSD=X", "1d", "2m").candles.isEmpty())
        assertTrue(q.kerzen("AAPL", "1mo", "1d").candles.isEmpty())
        assertTrue(q.kerzenZwischen("EURUSD=X", jetzt - 20 * tag, jetzt, "1d").candles.isNotEmpty())
    }

    @Test
    fun frankfurterZehnJahreInAbschnitten() = runBlocking {
        val netz = Netz { 200 to reihe }
        val s = frankfurter(netz).kerzen("EURUSD=X", "10y", "1d")
        assertEquals(6, netz.adressen.size)
        assertEquals(7, s.candles.size)
        val zuLang = Netz { 200 to reihe }
        assertTrue(frankfurter(zuLang).kerzenZwischen("EURUSD=X", 0L, jetzt, "1d").candles.isEmpty())
        assertEquals(0, zuLang.adressen.size)
    }

    @Test
    fun frankfurterSperreUndFehler() = runBlocking {
        val gesperrt = Netz { 429 to "" }
        val q = frankfurter(gesperrt)
        assertTrue(q.kurse(listOf("EURUSD=X")).isEmpty())
        assertTrue(q.kerzen("EURUSD=X", "1y", "1d").candles.isEmpty())
        assertTrue(q.gesperrt)
        assertEquals(1, gesperrt.adressen.size)
        val unbekannt = Netz { 404 to """{"message":"not found"}""" }
        assertTrue(frankfurter(unbekannt).kurse(listOf("EURUSD=X")).isEmpty())
    }

    @Test
    fun frankfurterHintereinanderInKetteMitEzb() = runBlocking {
        // EZB ohne Antwort, Frankfurter springt ein
        val ezb = EzbQuelle({ _, _ -> MarketApi.Antwort(500, null) }, uhr = Lauf(jetzt)::jetzt)
        val netz = Netz { 200 to reihe }
        val kette = KursQuellenKette(listOf(ezb, frankfurter(netz)))
        assertEquals("Frankfurter", kette.kurse(listOf("EURUSD=X")).getValue("EURUSD=X").exchange)
        assertEquals(7, kette.kerzen("EURUSD=X", "1mo", "1d").candles.size)
    }

    // ---------------------------------------------------------------- Verzeichnis und Texte

    @Test
    fun quellenverzeichnisFuehrtDieHosts() {
        for (h in listOf("api.kraken.com", "data-api.binance.vision", "api.frankfurter.dev")) {
            assertEquals(h, "kursfrei", Quellenbuendel.quelleZu(h))
        }
        val art = Quellenbuendel.ARTEN.single { it.id == "kursfrei" }
        assertTrue(art.bedingungen.all { it.startsWith("https://") })
        assertFalse(art.ersatzSchluessel)
    }

    @Test
    fun kontingentRegeln() {
        for (g in listOf(Abrufkontingent.KRAKEN, Abrufkontingent.BINANCE, Abrufkontingent.FRANKFURTER)) {
            val r = Abrufkontingent.REGELN.getValue(g)
            assertTrue(g, r.abstandMs >= 300L && r.grenzen.size == 2)
        }
        assertEquals(Anbieter.values().map { it.gruppe }.toSet(), setOf(Abrufkontingent.KRAKEN, Abrufkontingent.BINANCE))
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(KursRueckfallTexte.schluessel(true), KursRueckfallTexte.schluessel(false))
        for (deutsch in listOf(true, false)) {
            for (a in Anbieter.values()) assertEquals(a.anzeige, KursRueckfallTexte.text(deutsch, "name." + a.anzeige.lowercase()))
            assertTrue(KursRueckfallTexte.text(deutsch, "name.frankfurter").startsWith(FrankfurterKurse.NAME))
            val z = KursRueckfallTexte.text(deutsch, "zweck.frei")
            assertTrue(z.isNotBlank() && !z.contains('–') && !z.contains('—'))
        }
        assertNotNull(KursRueckfallTexte.text(true, "zweck.frei"))
    }
}
