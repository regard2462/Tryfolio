package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

// Globus exchange hours: trading window with lunch break, weekend, display in user time, position of the sun and night area.
class BoersenzeitenTest {
    private fun at(s: String) = Instant.parse(s)

    @Test
    fun tokyoWithLunchBreak() {
        // Wednesday 4.11.2026, 09:30 local time = 00:30 UTC
        val offen = Boersenzeiten.status("JP", at("2026-11-04T00:30:00Z"))!!
        assertTrue(offen.offen)
        assertEquals(at("2026-11-04T02:30:00Z"), offen.wechsel.toInstant())
        // 12:00 local time: break, next start 12:30
        val pause = Boersenzeiten.status("JP", at("2026-11-04T03:00:00Z"))!!
        assertFalse(pause.offen)
        assertEquals(at("2026-11-04T03:30:00Z"), pause.wechsel.toInstant())
    }

    @Test
    fun weekendStaysClosed() {
        // Saturday 7.11.2026 12:00 UTC: Frankfurt opens Monday 9:00 (8:00 UTC)
        val s = Boersenzeiten.status("DE", at("2026-11-07T12:00:00Z"))!!
        assertFalse(s.offen)
        assertEquals(at("2026-11-09T08:00:00Z"), s.wechsel.toInstant())
        val text = Boersenzeiten.shortForm(s.wechsel, ZoneId.of("Europe/Berlin"), at("2026-11-07T12:00:00Z"), Locale.GERMAN)
        assertTrue(text, text.startsWith("Mo") && text.endsWith("09:00"))
        // on the same day only the time
        val offen = Boersenzeiten.status("DE", at("2026-11-04T10:00:00Z"))!!
        assertTrue(offen.offen)
        assertEquals("17:30", Boersenzeiten.shortForm(offen.wechsel, ZoneId.of("Europe/Berlin"), at("2026-11-04T10:00:00Z"), Locale.GERMAN))
    }

    @Test
    fun saudiArabiaTradesSundayToThursday() {
        // Sunday 8.11.2026, 11:00 local time
        assertEquals(true, Boersenzeiten.openOnes("SA", at("2026-11-08T08:00:00Z")))
        // Friday
        assertEquals(false, Boersenzeiten.openOnes("SA", at("2026-11-06T08:00:00Z")))
        assertNull(Boersenzeiten.status("XX", at("2026-11-06T08:00:00Z")))
    }

    @Test
    fun tableTimeZonesAreValid() {
        for ((land, b) in Boersenzeiten.NACH_LAND) {
            assertNotNull(land, Boersenzeiten.status(land, at("2026-11-06T12:00:00Z")))
            for ((von, bis) in b.sitzungen) assertTrue(land, von.isBefore(bis))
        }
    }

    @Test
    fun positionOfSun() {
        val maerz = Boersenzeiten.sunPosition(at("2026-03-20T12:00:00Z"))
        assertTrue(abs(maerz.breite) < 1.0)
        assertTrue(abs(maerz.laenge) < 4.0)
        val juni = Boersenzeiten.sunPosition(at("2026-06-21T12:00:00Z"))
        assertEquals(23.4, juni.breite, 0.4)
        // six hours later 90 degrees further west
        val spaeter = Boersenzeiten.sunPosition(at("2026-06-21T18:00:00Z"))
        assertEquals(-90.0, spaeter.laenge - juni.laenge, 2.0)
    }

    private class Flaeche : GlobusPfad {
        val x = ArrayList<Float>()
        val y = ArrayList<Float>()
        override fun nach(x: Float, y: Float) { this.x += x; this.y += y }
        override fun lineFor(x: Float, y: Float) { this.x += x; this.y += y }
        override fun closeIt() {}
        fun contentOf(): Double {
            var a = 0.0
            for (i in x.indices) {
                val j = (i + 1) % x.size
                a += x[i].toDouble() * y[j] - x[j].toDouble() * y[i]
            }
            return abs(a) / 2
        }
    }

    @Test
    fun nightAreaFullHalfOrEmpty() {
        val sonne = Boersenzeiten.Sonne(0.0, 0.0)
        val a = GlobusAnsicht()
        // View of the middle of the night (antipode of the sun): whole disk
        a.setValueOf(180.0, 0.0, 100f, 100f, 100f)
        val voll = Flaeche()
        assertTrue(Boersenzeiten.nightPath(sonne, a, voll))
        assertEquals(Math.PI * 100 * 100, voll.contentOf(), 400.0)
        // View of the sun: no night
        a.setValueOf(0.0, 0.0, 100f, 100f, 100f)
        assertFalse(Boersenzeiten.nightPath(sonne, a, Flaeche()))
        // Terminator through the middle: half disk
        a.setValueOf(90.0, 0.0, 100f, 100f, 100f)
        val halb = Flaeche()
        assertTrue(Boersenzeiten.nightPath(sonne, a, halb))
        assertEquals(Math.PI * 100 * 100 / 2, halb.contentOf(), 400.0)
    }
}
