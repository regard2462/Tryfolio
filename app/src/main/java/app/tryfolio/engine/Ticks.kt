package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs
import kotlin.math.min

object Ticks {
    // Removes one or two points that deviate from both neighbours by more than threshold in the same direction,
    // while the neighbours lie close together. Yahoo occasionally delivers such bad prices after hours without volume,
    // e.g. Apple on 25.09.2026: 341, 328, 341 dollars. A jump without a return stays, as do the first and last point.
    // maxAbstandMs: a point counts as an outlier only if predecessor and successor are at most this far apart (thin series
    // with prices a quarter of an hour apart: a jump in between can be a real movement).
    fun despike(candles: List<Candle>, threshold: Double = 0.015, maxAbstandMs: Long = Long.MAX_VALUE): List<Candle> {
        if (candles.size < 3) return candles
        val keep = BooleanArray(candles.size) { true }
        var prev = 0
        var i = 1
        while (i < candles.size - 1) {
            val len = spikeLength(candles, prev, i, threshold, maxAbstandMs)
            if (len > 0) {
                for (k in i until i + len) keep[k] = false
                // The point after confirms the outlier and stays; comparison continues with prev.
                i += len
            } else {
                prev = i
                i++
            }
        }
        return if (keep.all { it }) candles else candles.filterIndexed { k, _ -> keep[k] }
    }

    // Threshold and reach for the first price of the daily chart: more than 1 % off the two following prices, which lie
    // close together, and these prices at most 20 minutes after it.
    const val START_SCHWELLE = 0.01
    const val START_ABSTAND_MS = 20 * 60_000L

    // [01.12.] The first price of a day has no predecessor, despike never checks it (first and last point stay). An opening price
    // without volume or a pre-market price of another venue far from the following course pulled the line at the left edge steeply
    // down (Novo Nordisk, Copenhagen and Frankfurt). It is dropped if the two following prices deviate from it in the same direction by more than schwelle
    // and themselves lie close together (at most a quarter of the distance to it). An opening jump that runs over several
    // prices (news), and a first price that is already at the new level, stay. At most one price is dropped.
    fun withoutStartOutliers(candles: List<Candle>, schwelle: Double = START_SCHWELLE, maxAbstandMs: Long = START_ABSTAND_MS): List<Candle> {
        if (candles.size < 4) return candles
        val erster = candles[0].close
        val a = candles[1]
        val b = candles[2]
        if (!(erster > 0.0) || !(a.close > 0.0) || !(b.close > 0.0)) return candles
        if (b.t - candles[0].t > maxAbstandMs) return candles
        val da = a.close / erster - 1.0
        val db = b.close / erster - 1.0
        // Both following prices lie on the same side, above the threshold
        if (!((da > schwelle && db > schwelle) || (da < -schwelle && db < -schwelle))) return candles
        val kleinster = min(abs(da), abs(db))
        // The following prices lie close together (confirm each other), otherwise it is a ramp and not a single price
        if (abs(b.close / a.close - 1.0) >= kleinster / 4) return candles
        return ArrayList(candles.subList(1, candles.size))
    }

    // From this distance between two prices of the daily chart on it counts as a trading gap (after-hours after the home venue closes with
    // single trades an hour apart): the line does not connect the prices, a straight line across hours would draw a
    // course that never existed (Badger Meter, 28.11.2026). Normal breaks of the home exchange and the regional venues are below that.
    const val LUECKE_MS = 45 * 60_000L

    // Limit of a trading gap of a series: at least LUECKE_MS, for thin series (prices an hour apart all day) six times
    // the median distance, so that no point cloud instead of a line appears there. Only a hole after dense trading separates.
    fun limitOf(zeiten: List<Long>): Long {
        if (zeiten.size < 3) return LUECKE_MS
        val abstaende = ArrayList<Long>(zeiten.size - 1)
        for (i in 1 until zeiten.size) abstaende += zeiten[i] - zeiten[i - 1]
        abstaende.sort()
        return maxOf(LUECKE_MS, 6L * abstaende[abstaende.size / 2])
    }

    // Contiguous sections of the series: a new section starts where the distance to the predecessor exceeds grenzeMs.
    fun comexSections(zeiten: List<Long>, grenzeMs: Long = limitOf(zeiten)): List<IntRange> {
        if (zeiten.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        var start = 0
        for (i in 1 until zeiten.size) {
            if (zeiten[i] - zeiten[i - 1] > grenzeMs) { out += start until i; start = i }
        }
        out += start until zeiten.size
        return out
    }

    // [30.11.] Fragments in the daily chart: a section (see abschnitte) with fewer than MIN_ABSCHNITT prices that is not the last one and
    // stands next to one at least three times as large only draws a detached point or a short piece at the edge and stretches the axis
    // (Novo Nordisk: one German price at 8:00, an hour before the first Copenhagen one; COPJ: two pre-market prices, then 108
    // minutes of break). The last section always stays, even a single straggler (current price). Fewer than two prices would give
    // no line, then the series stays as it is.
    const val MIN_ABSCHNITT = 4

    fun withoutFragments(candles: List<Candle>, minKurse: Int = MIN_ABSCHNITT): List<Candle> {
        if (candles.size < 3) return candles
        val teile = comexSections(candles.map { it.t })
        if (teile.size < 2) return candles
        val groesster = teile.maxOf { it.last - it.first + 1 }
        val behalten = ArrayList<Candle>(candles.size)
        for ((i, a) in teile.withIndex()) {
            val n = a.last - a.first + 1
            val splitter = i != teile.lastIndex && n < minKurse && n * 3 <= groesster
            if (!splitter) for (k in a) behalten += candles[k]
        }
        return if (behalten.size < 2 || behalten.size == candles.size) candles else behalten
    }

    // Per grid cell of schrittMs the last point remains, the last point of the series always.
    fun thinOut(candles: List<Candle>, schrittMs: Long): List<Candle> {
        if (schrittMs <= 0L || candles.size < 3) return candles
        val out = ArrayList<Candle>(candles.size / 2 + 2)
        for (i in candles.indices) {
            val c = candles[i]
            val letzter = i == candles.lastIndex
            val feld = Math.floorDiv(c.t, schrittMs)
            val naechstesFeld = if (letzter) Long.MIN_VALUE else Math.floorDiv(candles[i + 1].t, schrittMs)
            // The point stays if the next one already lies in the following grid cell or it is the last one
            if (letzter || naechstesFeld != feld) out += c
        }
        return out
    }

    // 1 or 2 if from i an outlier relative to point prev and the point after begins, otherwise 0.
    private fun spikeLength(c: List<Candle>, prev: Int, i: Int, threshold: Double, maxAbstandMs: Long): Int {
        val before = c[prev].close
        if (before <= 0.0) return 0
        for (len in 1..2) {
            val next = i + len
            if (next >= c.size) return 0
            if (c[next].t - c[prev].t > maxAbstandMs) return 0
            val after = c[next].close
            if (after <= 0.0) return 0
            var sign = 0
            var smallest = Double.MAX_VALUE
            var ok = true
            for (k in i until next) {
                for (ref in doubleArrayOf(before, after)) {
                    val d = c[k].close / ref - 1.0
                    val s = if (d > threshold) 1 else if (d < -threshold) -1 else 0
                    if (s == 0 || (sign != 0 && s != sign)) { ok = false; break }
                    sign = s
                    smallest = min(smallest, abs(d))
                }
                if (!ok) break
            }
            if (ok && abs(after / before - 1.0) < smallest / 4) return len
        }
        return 0
    }
}
