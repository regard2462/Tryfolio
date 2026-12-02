package app.tryfolio.market

import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.engine.Splits
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Finnhub als Rueckfall hinter Yahoo und die Referenzkurse der EZB fuer Wechselkurse. Die Quote-Antworten und die
// Fehlerantwort stammen vom 14.11.2026 (Testschluessel), die EZB-Zeilen sind echte Zeilen der Reihe EXR vom selben Tag
// (Spalten gekuerzt auf die vorhandenen Felder); Profil, Kennzahlen, Suche und Kerzen sind nach der Dokumentation aufgebaut
// mit gesetzten Werten.
class Fassung080FinnhubKurseTest {
    // 13.11.2026, 22 Uhr UTC; t der Beispielantwort liegt eine Stunde davor
    private val jetzt = 1_794_607_200_000L

    private val aapl = """{"c":356.27,"d":1.39,"dp":0.3917,"h":360.83,"l":355.75,"o":357.96,"pc":354.88,"t":1794603600}"""
    private val btc = """{"c":119000.5,"d":-500.25,"dp":-0.4186,"h":120100.0,"l":118000.0,"o":119500.0,"pc":119500.75,"t":1794607100}"""
    private val verboten = """{"error":"You don't have access to this resource."}"""
    private val unbekannt = """{"c":0,"d":null,"dp":null,"h":0,"l":0,"o":0,"pc":0,"t":0}"""
    private val profil = """{"country":"US","currency":"USD","exchange":"NASDAQ NMS - GLOBAL MARKET","finnhubIndustry":"Technology","marketCapitalization":3450000.5,"name":"Apple Inc","ticker":"AAPL"}"""
    private val metrik = """{"metric":{"10DayAverageTradingVolume":48.2,"52WeekHigh":372.5,"52WeekLow":201.3},"metricType":"all","symbol":"AAPL"}"""
    private val suche = """{"count":6,"result":[
        {"description":"APPLE INC","displaySymbol":"AAPL","symbol":"AAPL","type":"Common Stock"},
        {"description":"APPLE INC","displaySymbol":"AAPL.SW","symbol":"AAPL.SW","type":"Common Stock"},
        {"description":"SIEMENS AG","displaySymbol":"SIEMENS.BD","symbol":"SIEMENS.BD","type":"Common Stock"},
        {"description":"SPDR S&P 500 ETF TRUST","displaySymbol":"SPY","symbol":"SPY","type":"ETP"},
        {"description":"APPLE WARRANT","displaySymbol":"AAPLW","symbol":"AAPLW","type":"Right"},
        {"description":"APPLE INC","displaySymbol":"AAPL","symbol":"AAPL","type":"Common Stock"}]}"""
    private val kerzen = """{"c":[231.6,234.0],"h":[232.0,235.1],"l":[229.9,231.2],"o":[230.0,231.5],"s":"ok","t":[1794528000,1794614400],"v":[40000000,41000000]}"""

    // Anbieter im Test: antwortet je nach Pfad der Adresse; merkt sich Adressen und Kopfzeilen
    private class Netz {
        var quote: Pair<Int, String> = 200 to ""
        var profil: Pair<Int, String> = 200 to ""
        var metrik: Pair<Int, String> = 200 to ""
        var suche: Pair<Int, String> = 200 to ""
        var kerzen: Pair<Int, String> = 403 to """{"error":"You don't have access to this resource."}"""
        val adressen = ArrayList<String>()
        val koepfe = ArrayList<Map<String, String>>()
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, k ->
            adressen += a; koepfe += k
            val r = when {
                "/quote?" in a -> quote
                "/stock/profile2?" in a -> profil
                "/stock/metric?" in a -> metrik
                "/search?" in a -> suche
                "/stock/candle?" in a -> kerzen
                else -> 404 to ""
            }
            MarketApi.Antwort(r.first, r.second)
        }
        fun anzahl(teil: String) = adressen.count { teil in it }
    }

    // Hauptquelle der Kette im Test: liefert oder bleibt leer
    private class Haupt(var liefert: Boolean) : KursQuelle {
        override val praefix = ""
        override val waehrung = ""
        override suspend fun kurse(kennungen: List<String>): Map<String, Quote> =
            if (liefert) kennungen.associateWith { Quote(it, name = "haupt", price = 1.0) } else emptyMap()
        override suspend fun kerzen(kennung: String, range: String, interval: String): Series = Series(emptyList())
        override suspend fun kerzenZwischen(kennung: String, vonMs: Long, bisMs: Long, interval: String): Series = Series(emptyList())
        override suspend fun dividenden(kennung: String): List<MarketApi.DividendEvent> = emptyList()
        override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
        override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
        override suspend fun wechselkurse(): Map<String, Double> = emptyMap()
    }

    // Uhr im Test: jede Ablesung ist 300 Millisekunden spaeter, damit der Mindestabstand der Gruppe Finnhub nie wartet
    private fun uhr(): () -> Long { var t = jetzt; return { t += 300L; t } }

    private fun netz(): Netz = Netz().also { it.quote = 200 to aapl; it.profil = 200 to profil; it.metrik = 200 to metrik; it.suche = 200 to suche }

    @Test
    fun symbolAbbildung() {
        assertEquals("AAPL", FinnhubKurse.abbilden("AAPL")!!.symbol)
        assertEquals("BRK.B", FinnhubKurse.abbilden("BRK-B")!!.symbol)
        assertEquals("SPY", FinnhubKurse.abbilden("SPY")!!.symbol)
        val usd = FinnhubKurse.abbilden("BTC-USD")!!
        assertEquals("BINANCE:BTCUSDT", usd.symbol)
        assertTrue(usd.krypto)
        assertFalse(usd.euro)
        val eur = FinnhubKurse.abbilden("BTC-EUR")!!
        assertEquals("BINANCE:BTCUSDT", eur.symbol)
        assertTrue(eur.euro)
        for (s in listOf("SAP.DE", "^GSPC", "EURUSD=X", "GC=F", "MOEX:GAZP", "7203.T", "aapl", "", "ABCDEF", "BTC-GBP", "BT-A.L")) {
            assertNull(s, FinnhubKurse.abbilden(s))
        }
    }

    @Test
    fun adressenOhneSchluessel() {
        assertEquals("https://finnhub.io/api/v1/quote?symbol=AAPL", FinnhubKurse.quoteAdresse("AAPL"))
        assertEquals("https://finnhub.io/api/v1/quote?symbol=BINANCE:BTCUSDT", FinnhubKurse.quoteAdresse("BINANCE:BTCUSDT"))
        assertEquals("https://finnhub.io/api/v1/stock/profile2?symbol=AAPL", FinnhubKurse.profilAdresse("AAPL"))
        assertEquals("https://finnhub.io/api/v1/stock/metric?symbol=AAPL&metric=all", FinnhubKurse.metrikAdresse("AAPL"))
        assertEquals("https://finnhub.io/api/v1/search?q=apple+inc", FinnhubKurse.sucheAdresse(" apple inc "))
        assertEquals(mapOf("X-Finnhub-Token" to "geheim"), FinnhubKurse.kopf("geheim"))
        // Alle Finnhub-Abrufe der App: kein Schluessel in der Adresse
        val tag = java.time.LocalDate.of(2026, 11, 13)
        assertFalse(IpoKalender.finnhubAdresse(tag, tag).contains("token"))
        assertFalse(Quartalszahlen.finnhubAdresse(tag, tag).contains("token"))
        assertFalse(NachrichtenApis.finnhubListe("general").contains("token"))
        val q = Rss.mitSchluessel("", "geheim", "")
        assertEquals(4, q.size)
        for (x in q) {
            assertFalse(x.adresse.contains("geheim"))
            assertFalse(x.toString().contains("geheim"))
            assertEquals(mapOf("X-Finnhub-Token" to "geheim"), x.kopf)
        }
    }

    @Test
    fun quoteLeser() {
        val q = FinnhubKurse.quoteLesen("AAPL", aapl, jetzt)!!
        assertEquals(356.27, q.price, 1e-9)
        assertEquals(354.88, q.prevClose, 1e-9)
        assertEquals(357.96, q.open, 1e-9)
        assertEquals(360.83, q.dayHigh, 1e-9)
        assertEquals(355.75, q.dayLow, 1e-9)
        assertEquals(1.39, q.change, 1e-9)
        assertEquals(0.3917, q.changePct, 1e-3)
        assertEquals(1_794_603_600_000L, q.marketTime)
        assertEquals("USD", q.nativeCurrency)
        assertEquals(FinnhubKurse.NAME, q.exchange)
        // Krypto in Euro: Dollar je Euro
        val e = FinnhubKurse.quoteLesen("BTC-EUR", btc, jetzt, 1.25)!!
        assertEquals(119000.5 / 1.25, e.price, 1e-6)
        assertEquals(119500.75 / 1.25, e.prevClose, 1e-6)
        assertEquals("EUR", e.nativeCurrency)
        assertNull(FinnhubKurse.quoteLesen("BTC-EUR", btc, jetzt, 0.0))
        // Fehlerantwort (403), unbekannter Wert mit Nullen, anderes
        assertNull(FinnhubKurse.quoteLesen("SAP.DE", verboten, jetzt))
        assertNull(FinnhubKurse.quoteLesen("XYZ", unbekannt, jetzt))
        assertNull(FinnhubKurse.quoteLesen("AAPL", "<html>", jetzt))
        assertNull(FinnhubKurse.quoteLesen("AAPL", "[]", jetzt))
    }

    @Test
    fun fehlerLeser() {
        assertEquals("You don't have access to this resource.", FinnhubKurse.fehlerLesen(verboten))
        assertNull(FinnhubKurse.fehlerLesen(aapl))
        assertNull(FinnhubKurse.fehlerLesen("<html>"))
        assertNull(FinnhubKurse.fehlerLesen(null))
    }

    @Test
    fun profilUndMetrikErgaenzenDenKurs() {
        val p = FinnhubKurse.profilLesen(profil)!!
        assertEquals("Apple Inc", p.name)
        assertEquals(3_450_000.5e6, p.marktwert, 1.0)
        assertNull(FinnhubKurse.profilLesen("{}"))
        assertNull(FinnhubKurse.profilLesen(verboten))
        val s = FinnhubKurse.metrikLesen(metrik)!!
        assertEquals(372.5, s.hoch, 1e-9)
        assertEquals(201.3, s.tief, 1e-9)
        assertNull(FinnhubKurse.metrikLesen("""{"metric":{},"metricType":"all"}"""))
        assertNull(FinnhubKurse.metrikLesen(verboten))
        val q = FinnhubKurse.ergaenzen(FinnhubKurse.quoteLesen("AAPL", aapl, jetzt)!!, p, s)
        assertEquals("Apple Inc", q.name)
        assertEquals(3_450_000.5e6, q.marketCap, 1.0)
        assertEquals(372.5, q.weekHigh52, 1e-9)
        assertEquals(201.3, q.weekLow52, 1e-9)
        // Ohne Angaben bleibt der Kurs, wie er ist
        val roh = FinnhubKurse.quoteLesen("AAPL", aapl, jetzt)!!
        assertEquals(roh, FinnhubKurse.ergaenzen(roh, null, null))
    }

    @Test
    fun suchfilter() {
        val t = FinnhubKurse.sucheLesen(suche)
        assertEquals(listOf("AAPL", "SPY"), t.map { it.symbol })
        assertEquals(listOf("EQUITY", "ETF"), t.map { it.type })
        assertEquals("APPLE INC", t[0].name)
        assertTrue(FinnhubKurse.sucheLesen(verboten).isEmpty())
        assertTrue(FinnhubKurse.sucheLesen("<html>").isEmpty())
    }

    @Test
    fun kerzenLeser() {
        val k = FinnhubKurse.kerzenLesen(kerzen)!!
        assertEquals(2, k.size)
        assertEquals(1_794_528_000_000L, k[0].t)
        assertEquals(231.6, k[0].close, 1e-9)
        assertEquals(41_000_000.0, k[1].volume, 1e-9)
        assertEquals(emptyList<Any>(), FinnhubKurse.kerzenLesen("""{"s":"no_data"}"""))
        assertNull(FinnhubKurse.kerzenLesen(verboten))
        assertNull(FinnhubKurse.kerzenLesen("<html>"))
    }

    @Test
    fun ketteHauptquelleLeerDannFinnhub() = runBlocking {
        val n = netz()
        val haupt = Haupt(true)
        val finnhub = FinnhubQuelle(n.abruf, { " geheim " }, uhr = uhr())
        val kette = KursQuellenKette(listOf(haupt, finnhub))
        // Yahoo liefert: kein Abruf bei Finnhub
        assertEquals("haupt", kette.kurse(listOf("AAPL")).getValue("AAPL").name)
        assertEquals(0, n.adressen.size)
        // Yahoo bleibt leer: Finnhub antwortet mit Kurs, Name, Boersenwert und Jahresspanne
        haupt.liefert = false
        val q = kette.kurse(listOf("AAPL")).getValue("AAPL")
        assertEquals(1, kette.zuletztAntwortete)
        assertEquals(356.27, q.price, 1e-9)
        assertEquals("Apple Inc", q.name)
        assertEquals(372.5, q.weekHigh52, 1e-9)
        assertEquals(3, n.adressen.size)
        // Der Schluessel steht nur in der Kopfzeile
        assertTrue(n.adressen.none { it.contains("geheim") })
        assertTrue(n.koepfe.all { it == mapOf("X-Finnhub-Token" to "geheim") })
        // Zwischenspeicher: Kurs 30 Sekunden, Name und Spanne bleiben laenger
        kette.kurse(listOf("AAPL"))
        assertEquals(3, n.adressen.size)
        assertNull(finnhub.meldung)
    }

    @Test
    fun nurWasDerTarifLiefert() = runBlocking {
        val n = netz()
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = uhr())
        for (s in listOf("SAP.DE", "^GSPC", "EURUSD=X", "GC=F", "MOEX:GAZP")) assertTrue(s, finnhub.kurse(listOf(s)).isEmpty())
        assertEquals(0, n.adressen.size)
        // Kerzen, Dividenden, Splits: ohne Abruf leer, wo es sie nie gibt
        assertTrue(finnhub.dividenden("AAPL").isEmpty())
        assertTrue(finnhub.splits("AAPL").isEmpty())
        assertTrue(finnhub.kerzen("BTC-USD", "1y", "1d").candles.isEmpty())
        assertTrue(finnhub.kerzen("AAPL", "1d", "2m").candles.isEmpty())
        assertEquals(0, n.adressen.size)
        // Ohne Schluessel fragt nichts
        val stumm = FinnhubQuelle(n.abruf, { "" }, uhr = uhr())
        assertTrue(stumm.kurse(listOf("AAPL")).isEmpty())
        assertTrue(stumm.suche("apple").isEmpty())
        assertEquals(0, n.adressen.size)
    }

    @Test
    fun kryptoInUsdUndEuro() = runBlocking {
        val n = netz()
        n.quote = 200 to btc
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, usdJeEuro = { 1.25 }, uhr = uhr())
        val aus = finnhub.kurse(listOf("BTC-USD", "BTC-EUR"))
        assertEquals(119000.5, aus.getValue("BTC-USD").price, 1e-6)
        assertEquals("USD", aus.getValue("BTC-USD").nativeCurrency)
        assertEquals(119000.5 / 1.25, aus.getValue("BTC-EUR").price, 1e-6)
        assertEquals("EUR", aus.getValue("BTC-EUR").nativeCurrency)
        // Krypto hat weder Profil noch Kennzahlen: nur Kursabrufe
        assertEquals(2, n.adressen.size)
        assertTrue(n.adressen.all { "symbol=BINANCE:BTCUSDT" in it })
        // Ohne Eurokurs entfaellt BTC-EUR
        val ohne = FinnhubQuelle(n.abruf, { "geheim" }, usdJeEuro = { null }, uhr = uhr())
        assertEquals(listOf("BTC-USD"), ohne.kurse(listOf("BTC-USD", "BTC-EUR")).keys.toList())
    }

    @Test
    fun verbotenUnbekanntUndKontingent() = runBlocking {
        val n = netz()
        n.quote = 403 to verboten
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = uhr())
        assertTrue(finnhub.kurse(listOf("ABC")).isEmpty())
        assertTrue(finnhub.kurse(listOf("ABC")).isEmpty())
        // 403 kennt der Tarif nicht: kein zweiter Abruf, keine Meldung
        assertEquals(1, n.adressen.size)
        assertNull(finnhub.meldung)
        // Abgelehnter Schluessel: Meldung, kein zweiter Versuch
        val n2 = netz()
        n2.quote = 401 to """{"error":"Invalid API key"}"""
        val f2 = FinnhubQuelle(n2.abruf, { "falsch" }, uhr = uhr())
        assertTrue(f2.kurse(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.SCHLUESSEL, f2.meldung)
        f2.kurse(listOf("MSFT"))
        assertEquals(1, n2.adressen.size)
        // Limit des Anbieters: Pause
        val n3 = netz()
        n3.quote = 429 to """{"error":"API limit reached."}"""
        val f3 = FinnhubQuelle(n3.abruf, { "geheim" }, uhr = uhr())
        assertTrue(f3.kurse(listOf("AAPL")).isEmpty())
        assertEquals(NewsRepository.LIMIT, f3.meldung)
        // Unbekannter Wert (Nullen): leer und zehn Minuten nicht erneut gefragt
        val n4 = netz()
        n4.quote = 200 to unbekannt
        val f4 = FinnhubQuelle(n4.abruf, { "geheim" }, uhr = uhr())
        assertTrue(f4.kurse(listOf("XYZ")).isEmpty())
        assertTrue(f4.kurse(listOf("XYZ")).isEmpty())
        assertEquals(1, n4.adressen.size)
        // Fast aufgebrauchtes Kontingent: der Kurs kommt, Profil und Kennzahlen entfallen (zehn Abrufe bleiben frei)
        val n5 = netz()
        val gemeinsam = uhr()
        val kontingent = Abrufkontingent(null, gemeinsam)
        repeat(45) { kontingent.buchen(Abrufkontingent.FINNHUB) }
        val f5 = FinnhubQuelle(n5.abruf, { "geheim" }, { kontingent }, uhr = gemeinsam)
        val q = f5.kurse(listOf("AAPL")).getValue("AAPL")
        assertEquals(356.27, q.price, 1e-9)
        assertEquals(1, n5.adressen.size)
        assertEquals(0.0, q.weekHigh52, 0.0)
        // Ist es ganz aufgebraucht, antwortet die Quelle nicht
        repeat(4) { kontingent.buchen(Abrufkontingent.FINNHUB) }
        assertTrue(f5.kurse(listOf("MSFT")).isEmpty())
        assertEquals(1, n5.adressen.size)
    }

    @Test
    fun kerzenEinVersuchJeSitzung() = runBlocking {
        val n = netz()
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = uhr())
        // Freier Tarif: 403, danach kein Abruf mehr
        assertTrue(finnhub.kerzen("AAPL", "1y", "1d").candles.isEmpty())
        assertTrue(finnhub.kerzen("MSFT", "1y", "1d").candles.isEmpty())
        assertTrue(finnhub.kerzenZwischen("AAPL", 0L, jetzt, "1d").candles.isEmpty())
        assertEquals(1, n.anzahl("/stock/candle?"))
        assertTrue(n.adressen.none { it.contains("geheim") })
        // Bezahlter Tarif: Kerzen kommen und werden gemerkt
        val n2 = netz()
        n2.kerzen = 200 to kerzen
        val bezahlt = FinnhubQuelle(n2.abruf, { "geheim" }, uhr = uhr())
        assertEquals(2, bezahlt.kerzen("AAPL", "1y", "1d").candles.size)
        // Die zweite Kerze liegt nach jetzt, daher reicht der Zeitraum zwei Tage weiter
        assertEquals(2, bezahlt.kerzenZwischen("AAPL", 0L, jetzt + 2 * 86_400_000L, "1d").candles.size)
        assertEquals(1, n2.anzahl("/stock/candle?"))
    }

    @Test
    fun sucheNurUsTreffer() = runBlocking {
        val n = netz()
        val finnhub = FinnhubQuelle(n.abruf, { "geheim" }, uhr = uhr())
        assertEquals(listOf("AAPL", "SPY"), finnhub.suche("apple").map { it.symbol })
        assertTrue(n.adressen.single().contains("/search?q=apple"))
    }

    // ------------------------------------------------------------------ EZB

    private val kopf = "KEY,FREQ,CURRENCY,CURRENCY_DENOM,EXR_TYPE,EXR_SUFFIX,TIME_PERIOD,OBS_VALUE,OBS_STATUS,OBS_CONF,OBS_PRE_BREAK,OBS_COM," +
        "TIME_FORMAT,BREAKS,COLLECTION,COMPILING_ORG,DISS_ORG,DOM_SER_IDS,PUBL_ECB,PUBL_MU,PUBL_PUBLIC,UNIT_INDEX_BASE,COMPILATION,COVERAGE," +
        "DECIMALS,NAT_TITLE,SOURCE_AGENCY,SOURCE_PUB,TITLE,TITLE_COMPL,UNIT,UNIT_MULT"

    private fun zeile(w: String, tag: String, wert: String, titel: String = "$w/Euro ECB reference exchange rate") =
        "EXR.D.$w.EUR.SP00.A,D,$w,EUR,SP00,A,$tag,$wert,A,F,,,P1D,,A,,,,,,,99Q1=100,,,4,,4F0,,$titel," +
            "\"ECB reference exchange rate, $w/Euro, 2.15 pm (C.E.T.)\",$w,0"

    private val csv = listOf(
        kopf,
        "EXR.D.ARS.EUR.SP00.A,D,ARS,EUR,SP00,A,2020-10-30,91.5953,A,F,,Indicative rate,P1D,,A,,,,,,,99Q1=100,,,5,,4F0,,Argentine peso/Euro,\"Indicative exchange rate, Euro/Argentine peso, 2:15 pm (C.E.T.)\",ARS,0",
        zeile("BGN", "2025-12-30", "1.9558"), zeile("BGN", "2025-12-31", "1.9558"),
        zeile("JPY", "2026-11-12", "176.96"), zeile("JPY", "2026-11-13", "176.83"),
        zeile("USD", "2026-11-12", "1.1081"), zeile("USD", "2026-11-13", "1.1052"),
        zeile("ZAR", "2026-11-13", "19.5"),
    ).joinToString("\n") + "\n"

    private val tag13 = java.time.LocalDate.of(2026, 11, 13).toEpochDay()

    @Test
    fun ezbCsvLeser() {
        val s = EzbKurse.csvLesen(csv)!!
        // Eingestellte Reihen (Peso, Lew) fallen weg, die Anfuehrungszeichen mit Komma im Titel stoeren nicht
        assertEquals(setOf("JPY", "USD", "ZAR"), s.saetze.keys)
        assertEquals(1.1052, s.saetze.getValue("USD").wert, 1e-9)
        assertEquals(1.1081, s.saetze.getValue("USD").davor!!, 1e-9)
        assertEquals(tag13, s.saetze.getValue("USD").tag)
        assertNull(s.saetze.getValue("ZAR").davor)
        assertEquals(tag13, s.neuesterTag)
        assertNull(EzbKurse.csvLesen("<html>"))
        assertNull(EzbKurse.csvLesen(""))
        assertNull(EzbKurse.csvLesen(kopf + "\n"))
        assertNull(EzbKurse.csvLesen("A,B\n1,2\n"))
        assertEquals(listOf("a", "b,c", "d\"e", ""), EzbKurse.felder("a,\"b,c\",\"d\"\"e\","))
    }

    @Test
    fun ezbKurseAlsQuote() {
        val s = EzbKurse.csvLesen(csv)!!
        val q = EzbKurse.quote("EURUSD=X", s, jetzt)!!
        assertEquals(1.1052, q.price, 1e-9)
        assertEquals(1.1081, q.prevClose, 1e-9)
        assertEquals("USD", q.nativeCurrency)
        assertEquals(EzbKurse.NAME, q.exchange)
        assertEquals(tag13 * 86_400_000L + 13 * 3_600_000L + 15 * 60_000L, q.marketTime)
        // Umgekehrt und Kreuzkurs ueber den Euro
        assertEquals(1.0 / 1.1052, EzbKurse.quote("USDEUR=X", s, jetzt)!!.price, 1e-9)
        assertEquals(176.83 / 1.1052, EzbKurse.quote("USDJPY=X", s, jetzt)!!.price, 1e-9)
        assertEquals(176.96 / 1.1081, EzbKurse.quote("USDJPY=X", s, jetzt)!!.prevClose, 1e-9)
        // Ohne Vortag keine Tagesaenderung
        val z = EzbKurse.quote("EURZAR=X", s, jetzt)!!
        assertEquals(19.5, z.price, 1e-9)
        assertEquals(z.price, z.prevClose, 0.0)
        assertEquals(0.0, z.changePct, 0.0)
        // Unbekannte Waehrung, gleiche Waehrung, andere Kuerzel
        assertNull(EzbKurse.quote("EURXYZ=X", s, jetzt))
        assertNull(EzbKurse.quote("EUREUR=X", s, jetzt))
        assertNull(EzbKurse.quote("AAPL", s, jetzt))
        assertNull(EzbKurse.quote("^GSPC", s, jetzt))
        assertNull(EzbKurse.paar("EURUSD"))
        assertEquals("EUR" to "USD", EzbKurse.paar("EURUSD=X"))
    }

    @Test
    fun ezbStandUeberlebtDenNeustart() {
        val s = EzbKurse.csvLesen(csv)!!
        val text = EzbKurse.kodieren(s)
        assertFalse(text.contains('\n'))
        val z = EzbKurse.dekodieren(text)!!
        assertEquals(s.saetze.keys, z.saetze.keys)
        assertEquals(1.1081, z.saetze.getValue("USD").davor!!, 1e-9)
        assertNull(z.saetze.getValue("ZAR").davor)
        assertNull(EzbKurse.dekodieren(""))
        assertNull(EzbKurse.dekodieren("muell"))
    }

    @Test
    fun ezbQuelleLaedtEinmalUndLiestVomGeraet() = runBlocking {
        var t = jetzt
        var gespeichert: StandSpeicher.Eintrag? = null
        var abrufe = 0
        var antwort = MarketApi.Antwort(200, csv)
        val abruf: suspend (String, Map<String, String>) -> MarketApi.Antwort = { a, _ ->
            abrufe++
            assertEquals(EzbKurse.ADRESSE, a)
            antwort
        }
        val quelle = EzbQuelle(abruf, { gespeichert }, { gespeichert = StandSpeicher.Eintrag(t, it) }, { t })
        // Viele Kuerzel, ein Abruf; Werte ohne Wechselkurs-Kuerzel fragen nicht
        assertTrue(quelle.kurse(listOf("AAPL")).isEmpty())
        assertEquals(0, abrufe)
        val aus = quelle.kurse(listOf("EURUSD=X", "EURJPY=X", "EURXYZ=X", "AAPL"))
        assertEquals(setOf("EURUSD=X", "EURJPY=X"), aus.keys)
        assertEquals(1, abrufe)
        assertNotNull(gespeichert)
        assertEquals(1.1052, quelle.jeEuro("USD")!!, 1e-9)
        assertEquals(1, abrufe)
        // Nach zwoelf Stunden wieder; schlaegt es fehl, bleibt der alte Stand und eine halbe Stunde Ruhe
        t += 13 * 3_600_000L
        antwort = MarketApi.Antwort(0, null)
        assertEquals(1.1052, quelle.jeEuro("USD")!!, 1e-9)
        assertEquals(2, abrufe)
        quelle.jeEuro("USD")
        assertEquals(2, abrufe)
        // Neustart ohne Netz: der Stand vom Geraet genuegt
        val neu = EzbQuelle(abruf, { gespeichert }, {}, { t })
        assertEquals(1.1052, neu.kurse(listOf("EURUSD=X")).getValue("EURUSD=X").price, 1e-9)
        // Ganz ohne Stand und ohne Netz: leer, und nicht bei jeder Anfrage neu probieren
        val leer = EzbQuelle(abruf, { null }, {}, { t })
        assertTrue(leer.kurse(listOf("EURUSD=X")).isEmpty())
        val vorher = abrufe
        assertTrue(leer.kurse(listOf("EURJPY=X")).isEmpty())
        assertEquals(vorher, abrufe)
        // Kerzen, Dividenden, Splits, Suche gibt es nicht
        assertTrue(quelle.kerzen("EURUSD=X", "1y", "1d").candles.isEmpty())
        assertTrue(quelle.suche("euro").isEmpty())
        assertEquals(1.1052, quelle.wechselkurse().getValue("USD"), 1e-9)
    }

    // Ein Kurs aus dem gemerkten Stand ohne Abruf in dieser Sitzung ist nicht handelbar; mit Netz wird er bestaetigt
    @Test
    fun ezbKursAusGemerktemStandIstNichtHandelbar() = runBlocking {
        val gemerkt = StandSpeicher.Eintrag(jetzt - 6 * 3_600_000L, EzbKurse.kodieren(EzbKurse.csvLesen(csv)!!))
        var t = jetzt
        // Ohne Netz: Kurs da, Abrufzeit ist die alte Zeit des Stands
        val ohne = EzbQuelle({ _, _ -> MarketApi.Antwort(0, null) }, { gemerkt }, {}, { t })
        val alt = ohne.kurse(listOf("EURUSD=X")).getValue("EURUSD=X")
        assertEquals(gemerkt.t, alt.updatedAt)
        assertFalse(app.tryfolio.engine.Trading.isQuoteFresh(alt, t))
        // Mit Netz: bestaetigt, handelbar; nach vier Minuten ohne neuen Abruf nicht mehr
        var abrufe = 0
        val mit = EzbQuelle({ _, _ -> abrufe++; MarketApi.Antwort(200, csv) }, { gemerkt }, {}, { t })
        val neu = mit.kurse(listOf("EURUSD=X")).getValue("EURUSD=X")
        assertEquals(t, neu.updatedAt)
        assertTrue(app.tryfolio.engine.Trading.isQuoteFresh(neu, t))
        t += 60_000L
        mit.kurse(listOf("EURUSD=X"))
        assertEquals(1, abrufe)
        t += 3 * 60_000L
        assertEquals(t, mit.kurse(listOf("EURUSD=X")).getValue("EURUSD=X").updatedAt)
        assertEquals(2, abrufe)
    }

    @Test
    fun ketteWechselkursFaelltAufEzbZurueck() = runBlocking {
        val haupt = Haupt(false)
        val ezb = EzbQuelle({ _, _ -> MarketApi.Antwort(200, csv) }, uhr = { jetzt })
        val finnhub = FinnhubQuelle({ _, _ -> MarketApi.Antwort(200, aapl) }, { "geheim" }, uhr = uhr())
        val kette = KursQuellenKette(listOf(haupt, finnhub, ezb))
        val q = kette.kurse(listOf("EURUSD=X")).getValue("EURUSD=X")
        assertEquals(1.1052, q.price, 1e-9)
        assertEquals(2, kette.zuletztAntwortete)
    }

    // 403 heisst bei Finnhub „nicht im Tarif“ und pausiert die Gruppe nicht; andere Hosts bleiben bei der Sperre
    @Test fun tarif403NurBeiFinnhub() {
        assertTrue(Quellen.nurTarif403("finnhub.io"))
        assertTrue(Quellen.nurTarif403("api.finnhub.io"))
        assertFalse(Quellen.nurTarif403("content.guardianapis.com"))
        assertFalse(Quellen.nurTarif403("fakefinnhub.io"))
    }
}
