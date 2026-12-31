package app.tryfolio.market

import app.tryfolio.data.Quote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Night price from the Nasdaq price page: only real-time in the night window, differing from the close
class NasdaqNachtTest {
    private fun answerFor(letzter: String, zeit: String, echtzeit: Boolean = true, schluss: String = "\$100.00", schlussZeit: String = "Closed at Dec 8, 2026 4:00 PM ET") =
        """{"data":{"symbol":"XYZ","primaryData":{"lastSalePrice":"$letzter","lastTradeTimestamp":"$zeit","isRealTime":$echtzeit},
        "secondaryData":{"lastSalePrice":"$schluss","lastTradeTimestamp":"$schlussZeit","isRealTime":false}},"status":{"rCode":200}}"""

    @Test
    fun nightTradingIsRead() {
        val s = NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 8, 2026 11:19 PM ET"))
        assertNotNull(s)
        assertEquals(98.5, s!!.preis, 0.0001)
        assertEquals(100.0, s.schluss, 0.0001)
        // 23:19 in New York (UTC minus five hours in December) = 04:19 UTC on 9.12.
        assertEquals(java.time.Instant.parse("2026-12-09T04:19:00Z").toEpochMilli(), s.zeitMs)
    }

    @Test
    fun dayOrAfterHoursTradingDoesNotCount() {
        assertNull(NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 8, 2026 7:59 PM ET")))
        assertNull(NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 8, 2026 3:59 PM ET")))
        assertNull(NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 9, 2026 4:01 AM ET")))
    }

    @Test
    fun noQuoteWithoutRealtimeOrEqualToCloseOrWithoutClose() {
        assertNull(NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 8, 2026 11:19 PM ET", echtzeit = false)))
        assertNull(NasdaqNacht.readFrom(answerFor("\$100.00", "Dec 8, 2026 11:19 PM ET")))
        assertNull(NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 8, 2026 11:19 PM ET", schlussZeit = "")))
        assertNull(NasdaqNacht.readFrom("""{"data":null,"status":{"rCode":400}}"""))
        assertNull(NasdaqNacht.readFrom("kein json"))
    }

    @Test
    fun secondsInTimestampAndEarlyMorning() {
        assertNotNull(NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 9, 2026 1:05:33 AM ET")))
        assertTrue(NasdaqNacht.isInNightWindow(java.time.Instant.parse("2026-12-09T08:59:00Z").toEpochMilli()))
        assertTrue(!NasdaqNacht.isInNightWindow(java.time.Instant.parse("2026-12-09T09:01:00Z").toEpochMilli()))
    }

    @Test
    fun applyingSetsPriceTimeAndReference() {
        NasdaqNacht.clearAll()
        val jetzt = java.time.Instant.parse("2026-12-09T04:30:00Z").toEpochMilli()
        val stand = NasdaqNacht.readFrom(answerFor("\$98.50", "Dec 8, 2026 11:19 PM ET"))!!
        NasdaqNacht.setTo("XYZ", stand, jetzt)
        val q = Quote("XYZ", price = 100.0, regularPrice = 100.2, nativeCurrency = "USD")
        val n = NasdaqNacht.applyTo("xyz", q, jetzt)
        assertEquals(98.5, n.overnightPrice, 0.0001)
        assertEquals(100.0, n.overnightBezug, 0.0001)
        assertEquals(stand.zeitMs, n.overnightTime)
        // too old (over eight hours): stays unchanged
        assertEquals(0.0, NasdaqNacht.applyTo("XYZ", q, jetzt + 9 * 3_600_000L).overnightPrice, 0.0)
        NasdaqNacht.clearAll()
    }
}
