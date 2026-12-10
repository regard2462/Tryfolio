package app.tryfolio.market

import app.tryfolio.data.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Nachtkurs aus der Kursseite der Nasdaq: nur Echtzeit im Nachtfenster, abweichend vom Schluss
class NasdaqNachtTest {
    private fun antwort(letzter: String, zeit: String, echtzeit: Boolean = true, schluss: String = "\$100.00", schlussZeit: String = "Closed at Dec 8, 2026 4:00 PM ET") =
        """{"data":{"symbol":"XYZ","primaryData":{"lastSalePrice":"$letzter","lastTradeTimestamp":"$zeit","isRealTime":$echtzeit},
        "secondaryData":{"lastSalePrice":"$schluss","lastTradeTimestamp":"$schlussZeit","isRealTime":false}},"status":{"rCode":200}}"""

    @Test
    fun nachtHandelWirdGelesen() {
        val s = NasdaqNacht.lesen(antwort("\$98.50", "Dec 8, 2026 11:19 PM ET"))
        assertNotNull(s)
        assertEquals(98.5, s!!.preis, 0.0001)
        assertEquals(100.0, s.schluss, 0.0001)
        // 23:19 in New York (UTC minus fuenf Stunden im Dezember) = 04:19 UTC am 9.12.
        assertEquals(java.time.Instant.parse("2026-12-09T04:19:00Z").toEpochMilli(), s.zeitMs)
    }

    @Test
    fun handelAmTagOderNachboerseZaehltNicht() {
        assertNull(NasdaqNacht.lesen(antwort("\$98.50", "Dec 8, 2026 7:59 PM ET")))
        assertNull(NasdaqNacht.lesen(antwort("\$98.50", "Dec 8, 2026 3:59 PM ET")))
        assertNull(NasdaqNacht.lesen(antwort("\$98.50", "Dec 9, 2026 4:01 AM ET")))
    }

    @Test
    fun ohneEchtzeitOderGleichVomSchlussOderOhneSchlussKeinStand() {
        assertNull(NasdaqNacht.lesen(antwort("\$98.50", "Dec 8, 2026 11:19 PM ET", echtzeit = false)))
        assertNull(NasdaqNacht.lesen(antwort("\$100.00", "Dec 8, 2026 11:19 PM ET")))
        assertNull(NasdaqNacht.lesen(antwort("\$98.50", "Dec 8, 2026 11:19 PM ET", schlussZeit = "")))
        assertNull(NasdaqNacht.lesen("""{"data":null,"status":{"rCode":400}}"""))
        assertNull(NasdaqNacht.lesen("kein json"))
    }

    @Test
    fun sekundenImZeitstempelUndKleinerFrueherMorgen() {
        assertNotNull(NasdaqNacht.lesen(antwort("\$98.50", "Dec 9, 2026 1:05:33 AM ET")))
        assertTrue(NasdaqNacht.imNachtfenster(java.time.Instant.parse("2026-12-09T08:59:00Z").toEpochMilli()))
        assertTrue(!NasdaqNacht.imNachtfenster(java.time.Instant.parse("2026-12-09T09:01:00Z").toEpochMilli()))
    }

    @Test
    fun anwendenSetztPreisZeitUndBezug() {
        NasdaqNacht.leeren()
        val jetzt = java.time.Instant.parse("2026-12-09T04:30:00Z").toEpochMilli()
        val stand = NasdaqNacht.lesen(antwort("\$98.50", "Dec 8, 2026 11:19 PM ET"))!!
        NasdaqNacht.setzen("XYZ", stand, jetzt)
        val q = Quote("XYZ", price = 100.0, regularPrice = 100.2, nativeCurrency = "USD")
        val n = NasdaqNacht.anwenden("xyz", q, jetzt)
        assertEquals(98.5, n.overnightPrice, 0.0001)
        assertEquals(100.0, n.overnightBezug, 0.0001)
        assertEquals(stand.zeitMs, n.overnightTime)
        // zu alt (ueber acht Stunden): bleibt unveraendert
        assertEquals(0.0, NasdaqNacht.anwenden("XYZ", q, jetzt + 9 * 3_600_000L).overnightPrice, 0.0)
        NasdaqNacht.leeren()
    }
}
