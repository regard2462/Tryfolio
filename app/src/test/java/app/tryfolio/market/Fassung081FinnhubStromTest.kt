package app.tryfolio.market

import app.tryfolio.data.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Rechenkern des Finnhub-Stroms ohne Netz (Testschluessel sind erfunden)
class Fassung081FinnhubStromTest {
    private val schluessel = "testschluessel12345"

    @Test fun adresseMitSchluesselUndMaskiert() {
        val a = FinnhubStrom.adresse(" $schluessel ")
        assertEquals("wss://ws.finnhub.io?token=$schluessel", a)
        assertNull(FinnhubStrom.adresse(""))
        assertNull(FinnhubStrom.adresse("kurz"))
        assertNull(FinnhubStrom.adresse("mit leerzeichen und mehr"))
        val m = FinnhubStrom.maskieren("Failed $a und $schluessel", schluessel)
        assertFalse(m.contains(schluessel))
        assertFalse(FinnhubStrom.maskieren("x?token=abc123&y=1").contains("abc123"))
        assertEquals("", FinnhubStrom.maskieren(null))
    }

    @Test fun auswahlMitPrioritaetUndGrenze() {
        val a = FinnhubStrom.auswaehlen(listOf("MSFT", "AAPL"), listOf("TSLA", "SAP.DE", "AAPL"), listOf("NVDA", "^GSPC", "GC=F"))
        // offene Seite zuerst (die zuletzt geoeffnete vorn), dann Depot, dann Liste; Fremdboersen und Indizes fallen weg
        assertEquals(listOf("AAPL", "MSFT", "TSLA", "NVDA"), a.anbieter)
        val viele = (0 until 80).map { "A" + ('A' + it / 26) + ('A' + it % 26) }
        val b = FinnhubStrom.auswaehlen(listOf("ZZ"), viele, emptyList())
        assertEquals(50, b.anbieter.size)
        assertEquals("ZZ", b.anbieter.first())
        // bei Platznot gewinnt die offene Seite gegen die Beobachtungsliste
        val c = FinnhubStrom.auswaehlen(listOf("OFFEN"), viele.take(50), listOf("LISTE"))
        assertTrue("OFFEN" in c.anbieter)
        assertFalse("LISTE" in c.anbieter)
    }

    @Test fun auswahlKryptoUndKlassen() {
        val a = FinnhubStrom.auswaehlen(emptyList(), listOf("BTC-USD", "BTC-EUR", "BRK-B"), emptyList())
        assertEquals(listOf("BINANCE:BTCUSDT", "BRK.B"), a.anbieter)
        assertEquals(listOf("BTC-USD", "BTC-EUR"), a.zuordnung["BINANCE:BTCUSDT"])
        assertTrue(FinnhubStrom.auswaehlen(emptyList(), emptyList(), emptyList()).leer)
    }

    @Test fun abgleich() {
        val (neu, weg) = FinnhubStrom.abgleich(listOf("A", "B"), listOf("B", "C"))
        assertEquals(listOf("C"), neu)
        assertEquals(listOf("A"), weg)
        assertEquals("{\"type\":\"subscribe\",\"symbol\":\"BRK.B\"}", FinnhubStrom.abonnieren("BRK.B"))
        assertEquals("{\"type\":\"unsubscribe\",\"symbol\":\"AAPL\"}", FinnhubStrom.abbestellen("AAPL"))
    }

    @Test fun nachrichtenLesen() {
        val n = FinnhubStrom.lesen("""{"type":"trade","data":[{"s":"AAPL","p":190.5,"t":1700000000123,"v":10},{"s":"MSFT","p":0,"t":1,"v":1},{"p":1.0,"t":5}]}""")
        assertEquals("trade", n.art)
        assertEquals(1, n.handel.size)
        assertEquals("AAPL", n.handel[0].symbol)
        assertEquals(190.5, n.handel[0].preis, 1e-9)
        assertEquals(1700000000123L, n.handel[0].zeit)
        assertEquals("ping", FinnhubStrom.lesen("""{"type":"ping"}""").art)
        val e = FinnhubStrom.lesen("""{"type":"error","msg":"Limit"}""")
        assertEquals("error", e.art)
        assertEquals("Limit", e.fehler)
        assertEquals("andere", FinnhubStrom.lesen("kein json").art)
        assertEquals("andere", FinnhubStrom.lesen(null).art)
        assertTrue(FinnhubStrom.lesen("""{"type":"trade"}""").handel.isEmpty())
    }

    @Test fun pausenUndAufgeben() {
        assertEquals(listOf(2_000L, 5_000L, 15_000L, 60_000L, 60_000L), (0..4).map { FinnhubStrom.pauseMs(it) })
        assertEquals(2_000L, FinnhubStrom.pauseMs(-3))
        assertTrue(listOf(401, 403, 429).all { FinnhubStrom.aufgeben(it) })
        assertFalse(FinnhubStrom.aufgeben(500))
        assertFalse(FinnhubStrom.aufgeben(null))
        assertEquals(NewsRepository.SCHLUESSEL, FinnhubStrom.meldung(401))
        assertEquals(NewsRepository.SCHLUESSEL, FinnhubStrom.meldung(403))
        assertEquals(NewsRepository.LIMIT, FinnhubStrom.meldung(429))
        assertNull(FinnhubStrom.meldung(502))
    }

    @Test fun verbindungNurMitSchluesselVordergrundUndSymbol() {
        val mit = FinnhubStrom.auswaehlen(listOf("AAPL"), emptyList(), emptyList())
        val ohne = FinnhubStrom.auswaehlen(emptyList(), emptyList(), emptyList())
        assertTrue(FinnhubStrom.soll(schluessel, true, mit))
        assertFalse(FinnhubStrom.soll(schluessel, false, mit))
        assertFalse(FinnhubStrom.soll("", true, mit))
        assertFalse(FinnhubStrom.soll(schluessel, true, ohne))
    }

    @Test fun drosselEinmalJeSekundeUndJuengsterTrade() {
        val d = FinnhubStrom.Drossel(1_000L)
        d.ein(FinnhubStrom.Handel("AAPL", 1.0, 10, 1.0))
        d.ein(FinnhubStrom.Handel("AAPL", 2.0, 20, 1.0))
        d.ein(FinnhubStrom.Handel("MSFT", 5.0, 15, 1.0))
        val a = d.ab(100_000L)
        assertEquals(setOf("AAPL", "MSFT"), a.map { it.symbol }.toSet())
        assertEquals(2.0, a.first { it.symbol == "AAPL" }.preis, 1e-9)
        d.ein(FinnhubStrom.Handel("AAPL", 3.0, 30, 1.0))
        assertTrue(d.ab(100_500L).isEmpty())
        val b = d.ab(101_000L)
        assertEquals(1, b.size)
        assertEquals(3.0, b[0].preis, 1e-9)
        // ein aelterer Trade verdraengt keinen juengeren
        d.ein(FinnhubStrom.Handel("AAPL", 9.0, 50, 1.0))
        d.ein(FinnhubStrom.Handel("AAPL", 8.0, 40, 1.0))
        assertEquals(9.0, d.ab(103_000L).single().preis, 1e-9)
        assertTrue(d.ab(110_000L).isEmpty())
    }

    private fun quote(waehrung: String = "USD", nativ: Double = 100.0, rate: Double = 1.25, zeit: Long = 1_000L) = Quote(
        symbol = "AAPL", price = nativ / rate, prevClose = 90.0 / rate, dayHigh = 105.0 / rate, dayLow = 95.0 / rate,
        currency = "EUR", nativeCurrency = waehrung, nativePrice = nativ, exchange = "NMS", marketTime = zeit, updatedAt = 5L,
    )

    @Test fun tradeInKursUmgerechnetMitTageswerten() {
        val q = FinnhubStrom.anwenden(quote(), 110.0, 2_000L, 9_000L, 1.25, false)
        assertNotNull(q)
        q!!
        assertEquals(110.0, q.nativePrice, 1e-9)
        assertEquals(88.0, q.price, 1e-9)
        assertEquals(2_000L, q.marketTime)
        assertEquals(9_000L, q.updatedAt)
        assertEquals(90.0 / 1.25, q.prevClose, 1e-9)
        assertEquals(105.0 / 1.25, q.dayHigh, 1e-9)
    }

    @Test fun tradeWirdAbgelehnt() {
        val q = quote()
        assertNull(FinnhubStrom.anwenden(q, 110.0, 1_000L, 9L, 1.25, false)) // nicht juenger
        assertNull(FinnhubStrom.anwenden(q, 110.0, 2_000L, 9L, 0.0, false)) // Dollarkurs unbekannt
        assertNull(FinnhubStrom.anwenden(q, 0.0, 2_000L, 9L, 1.25, false))
        assertNull(FinnhubStrom.anwenden(q, 200.0, 2_000L, 9L, 1.25, false)) // Ausreisser
        assertNull(FinnhubStrom.anwenden(quote("GBp"), 110.0, 2_000L, 9L, 1.25, false))
        assertNull(FinnhubStrom.anwenden(quote("EUR", 100.0, 1.0), 110.0, 2_000L, 9L, 1.25, false)) // EUR nur bei Krypto
    }

    @Test fun kryptoInEuro() {
        val q = FinnhubStrom.anwenden(quote("EUR", 80.0, 1.0), 100.0, 2_000L, 9L, 1.25, true)
        assertNotNull(q)
        q!!
        assertEquals(80.0, q.price, 1e-9)
        assertEquals(80.0, q.nativePrice, 1e-9)
    }

    @Test fun httpKursUndStromMischen() {
        val http = quote(nativ = 100.0, zeit = 1_000L).copy(dayHigh = 99.0)
        val strom = FinnhubStrom.anwenden(http, 101.0, 2_000L, 9L, 1.25, false)!!
        val neuerHttp = http.copy(dayHigh = 120.0, marketTime = 1_500L)
        val m = FinnhubStrom.mischen(strom, neuerHttp)
        assertEquals(strom.price, m.price, 1e-9)
        assertEquals(2_000L, m.marketTime)
        assertEquals(120.0, m.dayHigh, 1e-9)
        val juenger = neuerHttp.copy(marketTime = 3_000L)
        assertEquals(juenger, FinnhubStrom.mischen(strom, juenger))
        assertEquals(neuerHttp, FinnhubStrom.mischen(null, neuerHttp))
    }

    @Test fun liveAnzeige() {
        assertTrue(FinnhubStrom.live(5L, 5L, 1_000L, 30_000L))
        assertFalse(FinnhubStrom.live(5L, 5L, 1_000L, 70_000L))
        assertFalse(FinnhubStrom.live(6L, 5L, 1_000L, 2_000L))
        assertFalse(FinnhubStrom.live(5L, null, null, 2_000L))
    }
}
