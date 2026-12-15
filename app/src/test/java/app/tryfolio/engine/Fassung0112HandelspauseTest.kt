package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.ui.dayAxis
import app.tryfolio.ui.nearestX
import app.tryfolio.ui.xPositions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

// Tageschart: Handelspausen mitten im Tag (Mittagspause) nehmen auf der Achse keine Breite ein, die Linie laeuft durch.
class Fassung0112HandelspauseTest {
    private val min = 60_000L
    private fun c(t: Long, v: Double) = Candle(t, v, v, v, v)
    private fun ms(zone: String, datum: LocalDate, uhr: LocalTime) = datum.atTime(uhr).atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
    private val mittwoch = LocalDate.of(2026, 11, 4)

    // Erfundene Ticks im Zweiminutentakt in den Sitzungen
    private fun ticks(zone: String, sitzungen: List<Pair<LocalTime, LocalTime>>, tag: LocalDate = mittwoch): List<Candle> {
        val out = ArrayList<Candle>()
        var v = 100.0
        for ((von, bis) in sitzungen) {
            var t = ms(zone, tag, von)
            val ende = ms(zone, tag, bis)
            while (t <= ende) { out += c(t, v); v += 0.01; t += 2 * min }
        }
        return out
    }
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    @Test fun tokioPauseZusammengezogen() {
        val z = "Asia/Tokyo"
        val k = ticks(z, listOf(t(9) to t(11, 30), t(12, 30) to t(15, 30)))
        val achse = dayAxis(Range.D1, ms(z, mittwoch, t(9)), ms(z, mittwoch, t(15, 30)), k, 0L, "9064.T")!!
        assertEquals(listOf(ms(z, mittwoch, t(11, 30)) to ms(z, mittwoch, t(12, 30))), achse.pausen)
        // Vor und nach der Pause stehen auf derselben Stelle, das Ende bleibt am Rand
        assertEquals(achse.anteil(ms(z, mittwoch, t(11, 30))), achse.anteil(ms(z, mittwoch, t(12, 30))), 1e-6f)
        assertEquals(150f / 330f, achse.anteil(ms(z, mittwoch, t(11, 30))), 1e-4f)
        assertEquals(1f, achse.anteil(ms(z, mittwoch, t(15, 30))), 1e-6f)
        // Die Linie bleibt ein Abschnitt (vorher zwei: Pause 60 Minuten ueber der Grenze)
        assertEquals(1, Ticks.abschnitte(k.map { achse.komp(it.t) }).size)
        assertEquals(2, Ticks.abschnitte(k.map { it.t }).size)
        // Keine Luecke in der Zeichnung: der Abstand zweier Nachbarn ist an der Pause nicht groesser als sonst
        val xs = xPositions(k, 1000f, 0f, achse)
        val schritt = xs[1] - xs[0]
        val nachPause = k.indexOfFirst { it.t == ms(z, mittwoch, t(12, 30)) }
        assertTrue(xs[nachPause] - xs[nachPause - 1] <= schritt * 1.01f)
        // Fadenkreuz: Antippen an einem Punkt nach der Pause liefert die echte Uhrzeit dieses Punkts
        val gewaehlt = k[nearestX(xs, xs[nachPause + 5])]
        assertEquals(ms(z, mittwoch, t(12, 40)), gewaehlt.t)
    }

    @Test fun hongkongUndAndereBoersenMitPause() {
        for ((land, symbol) in listOf("HK" to "0700.HK", "CN" to "600519.SS", "MY" to "1155.KL", "TH" to "PTT.BK", "PH" to "SM.PS", "VN" to "VNM.VN", "SG" to "D05.SI").filter { Intraday.platz(it.second) != null }) {
            val b = Boersenzeiten.NACH_LAND[land]!!
            val s = b.sitzungenAm(mittwoch)
            val zone = b.zone.id
            val k = ticks(zone, s)
            val achse = dayAxis(Range.D1, ms(zone, mittwoch, s.first().first), ms(zone, mittwoch, s.last().second), k, 0L, symbol)!!
            assertEquals(land, 1, achse.pausen.size)
            assertEquals(land, 1, Ticks.abschnitte(k.map { achse.komp(it.t) }).size)
        }
    }

    @Test fun ohnePauseBleibtDieAchseLinear() {
        // Korea und Frankfurt haben keine Mittagspause
        val z = "Asia/Seoul"
        val k = ticks(z, listOf(t(9) to t(15, 30)))
        val achse = dayAxis(Range.D1, ms(z, mittwoch, t(9)), ms(z, mittwoch, t(15, 30)), k, 0L, "005930.KS")!!
        assertTrue(achse.pausen.isEmpty())
        assertEquals(240f / 390f, achse.anteil(ms(z, mittwoch, t(13))), 1e-5f)
        assertTrue(dayAxis(Range.D1, ms(z, mittwoch, t(9)), ms(z, mittwoch, t(15, 30)), k, 0L, null)!!.pausen.isEmpty())
    }

    @Test fun kursInDerPauseHaeltDieAchseLinear() {
        // Stimmt die Pause nicht (Handel laeuft), bleibt die Achse unveraendert
        val z = "Asia/Tokyo"
        val k = ticks(z, listOf(t(9) to t(15, 30)))
        val achse = dayAxis(Range.D1, ms(z, mittwoch, t(9)), ms(z, mittwoch, t(15, 30)), k, 0L, "9064.T")!!
        assertTrue(achse.pausen.isEmpty())
    }

    @Test fun auktionskurseVorDemEndeDerPauseSindKeinHandel() {
        // Singapur: ein Kurs der Auktion um 12:58, Thailand: Kurse der Voreroeffnung ab 13:56
        for ((zone, sitz, sym, extra) in listOf(
            Quad("Asia/Singapore", listOf(t(9) to t(12), t(13) to t(17)), "D05.SI", listOf(t(12, 58))),
            Quad("Asia/Bangkok", listOf(t(10) to t(12, 30), t(14) to t(16, 30)), "PTT.BK", listOf(t(13, 56), t(13, 58))),
        )) {
            val k = (ticks(zone, sitz) + extra.map { c(ms(zone, mittwoch, it), 100.0) }).sortedBy { it.t }
            val achse = dayAxis(Range.D1, ms(zone, mittwoch, sitz.first().first), ms(zone, mittwoch, sitz.last().second), k, 0L, sym)!!
            assertEquals(sym, 1, achse.pausen.size)
            assertEquals(sym, 1, Ticks.abschnitte(k.map { achse.komp(it.t) }).size)
        }
    }

    private data class Quad(val a: String, val b: List<Pair<LocalTime, LocalTime>>, val c: String, val d: List<LocalTime>)

    @Test fun fehlendeKurseAnderswoBleibenEineLuecke() {
        // Zwei Stunden ohne Kurse mitten in der Sitzung (keine Pause): seit 0.88 zieht die Achse die Luecke zusammen (Handelspausen.luecken),
        // die Linie laeuft ohne Stunden breite Gerade durch
        val z = "Asia/Tokyo"
        val k = ticks(z, listOf(t(9) to t(10), t(12) to t(15, 30)))
        val achse = dayAxis(Range.D1, ms(z, mittwoch, t(9)), ms(z, mittwoch, t(15, 30)), k, 0L, "9064.T")!!
        assertEquals(1, Ticks.abschnitte(k.map { achse.komp(it.t) }).size)
        assertTrue(achse.pauseZwischen(ms(z, mittwoch, t(10)), ms(z, mittwoch, t(12))))
    }

    @Test fun freitagIndonesienUndLangePausen() {
        val b = Boersenzeiten.NACH_LAND["ID"]!!
        val freitag = LocalDate.of(2026, 11, 6)
        val s = b.sitzungenAm(freitag)
        val k = ticks(b.zone.id, s, freitag)
        val achse = dayAxis(Range.D1, ms(b.zone.id, freitag, s.first().first), ms(b.zone.id, freitag, s.last().second), k, 0L, "BBCA.JK")!!
        assertEquals(1, achse.pausen.size)
        assertEquals(1, Ticks.abschnitte(k.map { achse.komp(it.t) }).size)
    }

    @Test fun tagesgrenzeOhneSymbolUndAndereZeitraeume() {
        assertNull(dayAxis(Range.W1, 1L, 2L, listOf(c(1, 1.0), c(2, 1.0)), 0L, "9064.T"))
    }
}
