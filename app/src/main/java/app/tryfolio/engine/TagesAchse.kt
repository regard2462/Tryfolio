package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant

// [0.86] Time axis of the daily chart (1T) from the start to the end of the trading window. pausen are trading breaks in the middle of the day
// (lunch break in Tokyo, Hong Kong, Shanghai, Singapore and elsewhere) as pairs (start, end) in milliseconds. The axis compresses them:
// the break time takes up no width, the line runs through. Times (crosshair, time edge) remain real times.
data class TagesAchse(val first: Long, val second: Long, val pausen: List<Pair<Long, Long>> = emptyList()) {
    // Time without the breaks before it: a time within the break sits at the break start
    fun compressTime(t: Long): Long {
        var abzug = 0L
        for ((von, bis) in pausen) {
            if (t >= bis) abzug += bis - von else if (t > von) abzug += t - von
        }
        return t - abzug
    }

    // Total length of the axis without breaks
    val laenge: Long get() = compressTime(second) - compressTime(first)

    // Position of t on the axis as a fraction 0 to 1; outside at the edge
    fun shareOf(t: Long): Float {
        val l = laenge
        if (l <= 0L) return 0f
        return ((compressTime(t) - compressTime(first)).coerceIn(0L, l).toFloat() / l.toFloat())
    }

    // Is there a break between the two times whose time the axis compresses?
    fun isPauseBetween(a: Long, b: Long): Boolean = pausen.any { (von, bis) -> a <= von && b >= bis }
}

object Handelspausen {
    // [0.88] Trading gaps without any volume (Sydney closes at 6:00, the German venues open at 8:00; before the Xetra open
    // only single prices in Munich) are compressed by the axis like a break: LUECKE_REST_MS remains, the line runs through instead of
    // showing a gap or a straight line across hours. Times under the finger remain real.
    const val LUECKE_REST_MS = 2 * 60_000L

    fun dataGaps(kerzen: List<Candle>, start: Long, ende: Long, pausen: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val aus = ArrayList<Pair<Long, Long>>()
        for (i in 1 until kerzen.size) {
            val a = kerzen[i - 1].t
            val b = kerzen[i].t
            if (a < start || b > ende || b - a <= Ticks.LUECKE_MS) continue
            val von = a + LUECKE_REST_MS
            if (pausen.any { (pv, pb) -> pv < b && pb > von }) continue
            aus += von to b
        }
        return aus
    }

    // Prices near the start and end of a break (last trade, first trade after the break) do not yet belong to a break with trading
    private const val RAND_MS = 2 * 60_000L

    // Before the end of the break pre-opening and opening auction run with single prices (Singapore 12:58, Thailand from 13:56): up to five minutes before still counts as a break
    private const val ENDE_RAND_MS = 5 * 60_000L

    // Breaks of the venue of symbol on the day on which the axis starts: the time between two sessions according to exchange hours. Only breaks
    // that lie entirely within the window and in which there is no price (prices during the break would mean: the times are wrong, then the axis stays linear).
    fun tradingPauses(symbol: String?, start: Long, ende: Long, kerzen: List<Candle>): List<Pair<Long, Long>> {
        if (symbol == null || ende <= start) return emptyList()
        val platz = Intraday.placeFor(symbol) ?: return emptyList()
        val zone = platz.handel.zone
        val tag = Instant.ofEpochMilli(start).atZone(zone).toLocalDate()
        val sitzungen = platz.handel.sitzungenAm(tag)
        if (sitzungen.size < 2) return emptyList()
        val aus = ArrayList<Pair<Long, Long>>()
        for (i in 1 until sitzungen.size) {
            val von = tag.atTime(sitzungen[i - 1].second).atZone(zone).toInstant().toEpochMilli()
            val bis = tag.atTime(sitzungen[i].first).atZone(zone).toInstant().toEpochMilli()
            if (bis <= von || von < start || bis > ende) continue
            if (kerzen.any { it.t > von + RAND_MS && it.t < bis - ENDE_RAND_MS }) continue
            aus += von to bis
        }
        return aus
    }
}
