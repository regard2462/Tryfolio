package app.tryfolio.market

import app.tryfolio.data.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Yahoo-Strom (0.88): Protobuf-Leser, Abo-Nachrichten, Auswahl, Pausen und Einspeisen eines Preises. Alle Bytes von Hand gerechnet.
class YahooStromTest {

    // 0A 04 "AAPL" | 15 00 00 C9 42 (Preis 100,5 als Float: 0x42C90000) | 18 + Varint von 2 * 1700000000000 (sint64, ZigZag) |
    // 22 03 "USD" | 2A 03 "NMS" | 38 01 (regulaere Sitzung) | 48 A4 13 (sint64 2468 = 1234 Stueck) | 55 00 00 20 41 (Feld 10, wird uebersprungen)
    private val umschlag = "{\"type\":\"pricing\",\"message\":\"CgRBQVBMFQAAyUIYgKCr/vliIgNVU0QqA05NUzgBSKQTVQAAIEE=\"}"

    @Test
    fun liestSymbolPreisZeitWaehrungSitzungVolumen() {
        val p = YahooStrom.lesen(umschlag)!!
        assertEquals("AAPL", p.symbol)
        assertEquals(100.5, p.preis, 0.0)
        assertEquals(1_700_000_000_000L, p.zeit)
        assertEquals("USD", p.waehrung)
        assertEquals("NMS", p.boerse)
        assertEquals(1, p.sitzung)
        assertEquals(1234L, p.volumen)
    }

    // Echte Nachricht vom 08.12.2026 (BTC-USD): Preis 47832 als Float 0x473AD800, Zeit ZigZag 3593461532000 = 1796730766000 ms.
    // Enthaelt auch Felder mit festen 8 Byte (Wire-Typ 1) und Text (Feld 30), die uebersprungen werden.
    @Test
    fun liestEineEchteNachrichtMitUnbekanntenFeldern() {
        val roh = "{\"type\":\"pricing\",\"message\":\"CgdCVEMtVVNEFQDYOkcY4Ir+18poIgNVU0QqA0NDQzApOAFFV+IOP0iAwNabhwJVW0M7R1012zVHZYC+hEN9uik5R7ABgMDWm4cC2AEE4AGAwNabhwLoAYDA1puHAvIBA0JUQ4ECAAAAQBcwc0GJAgAAQOCrA2xC9QKAvoRD/QJX4g4/\"}"
        val p = YahooStrom.lesen(roh)!!
        assertEquals("BTC-USD", p.symbol)
        assertEquals(47832.0, p.preis, 0.0)
        assertEquals(1_796_730_766_000L, p.zeit)
        assertEquals("USD", p.waehrung)
        assertEquals("CCC", p.boerse)
        assertEquals(1, p.sitzung)
    }

    @Test
    fun zeitInSekundenWirdZuMillisekunden() {
        val b = byteArrayOf(0x0A, 1, 'X'.code.toByte(), 0x15, 0, 0, 0x80.toByte(), 0x3F, 0x18, 0x02)
        // Zeit = ZigZag(2) = 1 Sekunde -> 1000 ms; Preis 1,0 (0x3F800000)
        val p = YahooStrom.satz(b)!!
        assertEquals(1.0, p.preis, 0.0)
        assertEquals(1000L, p.zeit)
    }

    @Test
    fun negativeZeitUndFehlendeFelderGebenNull() {
        // ZigZag(-1) = 1 -> 18 01 ergibt -1: ungueltig
        assertNull(YahooStrom.satz(byteArrayOf(0x0A, 1, 'X'.code.toByte(), 0x15, 0, 0, 0x80.toByte(), 0x3F, 0x18, 0x01)))
        // ohne Zeit
        assertNull(YahooStrom.satz(byteArrayOf(0x0A, 1, 'X'.code.toByte(), 0x15, 0, 0, 0x80.toByte(), 0x3F)))
        // ohne Symbol
        assertNull(YahooStrom.satz(byteArrayOf(0x15, 0, 0, 0x80.toByte(), 0x3F, 0x18, 0x02)))
    }

    @Test
    fun abgeschnittenerSatzUndMuellGebenNullOhneAbsturz() {
        assertNull(YahooStrom.satz(byteArrayOf(0x0A, 9, 'X'.code.toByte())))
        assertNull(YahooStrom.satz(byteArrayOf(0x15, 0, 0)))
        assertNull(YahooStrom.satz(byteArrayOf(0x1F)))
        assertNull(YahooStrom.lesen("kein json"))
        assertNull(YahooStrom.lesen("{\"type\":\"pricing\",\"message\":\"!!!\"}"))
        assertNull(YahooStrom.lesen(null))
    }

    @Test
    fun nurDieRegulaereSitzungWirdHandel() {
        val p = YahooStrom.lesen(umschlag)!!
        val h = YahooStrom.alsHandel(p, "AAPL")!!
        assertEquals(100.5, h.preis, 0.0)
        assertNull(YahooStrom.alsHandel(YahooStrom.Preis("AAPL", 1.0, 5L, sitzung = 0), "AAPL"))
        assertNull(YahooStrom.alsHandel(YahooStrom.Preis("AAPL", 1.0, 5L, sitzung = 2), "AAPL"))
    }

    @Test
    fun aboNachrichten() {
        assertEquals("{\"subscribe\":[\"AAPL\",\"SAP.DE\"]}", YahooStrom.abonnieren(listOf("AAPL", "SAP.DE")))
        assertEquals("{\"unsubscribe\":[\"BTC-USD\"]}", YahooStrom.abbestellen(listOf("BTC-USD")))
        val (neu, weg) = YahooStrom.abgleich(listOf("A", "B"), listOf("B", "C"))
        assertEquals(listOf("C"), neu)
        assertEquals(listOf("A"), weg)
    }

    @Test
    fun pausenWachsenBis60SekundenUndBleiben() {
        assertEquals(listOf(2_000L, 5_000L, 15_000L, 60_000L, 60_000L, 60_000L), (0..5).map { YahooStrom.pauseMs(it) })
        assertEquals(2_000L, YahooStrom.pauseMs(-3))
    }

    @Test
    fun aufgebenNurBeiAblehnung() {
        assertTrue(YahooStrom.aufgeben(403)); assertTrue(YahooStrom.aufgeben(429)); assertTrue(YahooStrom.aufgeben(401))
        assertEquals(false, YahooStrom.aufgeben(500)); assertEquals(false, YahooStrom.aufgeben(null))
    }

    @Test
    fun verbindungNurMitSchalterVordergrundUndSymbol() {
        val mit = FinnhubStrom.Abos(listOf("A"), mapOf("A" to listOf("A")))
        val leer = FinnhubStrom.Abos(emptyList(), emptyMap())
        assertTrue(YahooStrom.soll(true, true, mit))
        assertEquals(false, YahooStrom.soll(false, true, mit))
        assertEquals(false, YahooStrom.soll(true, false, mit))
        assertEquals(false, YahooStrom.soll(true, true, leer))
    }

    @Test
    fun auswahlOffenDannDepotDannMerklisteMitObergrenze() {
        val a = YahooStrom.auswaehlen(listOf("O1", "O2"), listOf("D1"), listOf("M1", "M2"), max = 4)
        // Die zuletzt geoeffnete Seite zuerst (offen umgedreht)
        assertEquals(listOf("O2", "O1", "D1", "M1"), a.anbieter)
        // Zwei App-Symbole auf demselben Anbieter-Symbol bleiben beide zugeordnet
        val b = YahooStrom.auswaehlen(listOf("X.DE", "X"), emptyList(), emptyList(), abbilden = { it.substringBefore('.') })
        assertEquals(listOf("X"), b.anbieter)
        assertEquals(listOf("X", "X.DE"), b.zuordnung["X"])
        assertEquals(20, YahooStrom.MAX_SYMBOLE)
    }

    @Test
    fun anwendenRechnetMitDemFaktorDesKurses() {
        // Kurs in Euro 90, Handelspreis 100 Dollar: Faktor 100/90; neuer Dollarpreis 110 gibt 99 Euro
        val q = Quote(symbol = "AAPL", price = 90.0, nativePrice = 100.0, nativeCurrency = "USD", marketTime = 1_000L)
        val k = YahooStrom.anwenden(q, 110.0, 2_000L, 5_000L, "USD")!!
        assertEquals(99.0, k.price, 1e-9)
        assertEquals(110.0, k.nativePrice, 0.0)
        assertEquals(2_000L, k.marketTime)
        assertNotNull(k)
        // gleiche oder aeltere Zeit, falsche Waehrung, Ausreisser, Kurs ohne Preis
        assertNull(YahooStrom.anwenden(q, 110.0, 1_000L, 5_000L, "USD"))
        assertNull(YahooStrom.anwenden(q, 110.0, 2_000L, 5_000L, "EUR"))
        assertNull(YahooStrom.anwenden(q, 126.1, 2_000L, 5_000L, "USD"))
        assertNull(YahooStrom.anwenden(q.copy(nativePrice = 0.0), 110.0, 2_000L, 5_000L, ""))
    }
}
