package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

// Computation of the drawing tools in the extended chart, without UI. An anchor point is timestamp and price,
// never a pixel: the mapping onto the candles of the chosen period is created only when drawing, so a
// drawing stays in the same place when switching period, candles and line. Candles are equally spaced,
// time in between (night, weekend) is dropped; before the first and after the last candle the spacing of the
// first or last two candles continues.
object ZeichenGeometrie {

    // Levels of the Fibonacci retracement, 0 is at the end point of the move, 1 at the start point.
    val FIB_STUFEN: List<Double> = listOf(0.0, 0.236, 0.382, 0.5, 0.618, 0.786, 1.0)

    // Price of a level: from p2 (level 0) back to p1 (level 1).
    fun fibPrice(p1: Double, p2: Double, stufe: Double): Double = p2 - (p2 - p1) * stufe

    fun fibPrices(p1: Double, p2: Double): List<Pair<Double, Double>> = FIB_STUFEN.map { it to fibPrice(p1, p2, it) }

    // Level in percent as a number for display: whole percents without, otherwise one decimal place.
    fun fibLevelPercent(stufe: Double): Double = stufe * 100.0

    // Fraction of the candle sequence at time t: integer = candle, decimals = way to the next one. Negative before the first
    // candle, above n - 1 after the last. n and zeit describe the candle times in ascending order.
    fun position(n: Int, zeit: (Int) -> Long, t: Long): Double {
        if (n <= 1) return 0.0
        val erste = zeit(0)
        val letzte = zeit(n - 1)
        if (t <= erste) return (t - erste).toDouble() / max(zeit(1) - erste, 1L)
        if (t >= letzte) return (n - 1) + (t - letzte).toDouble() / max(letzte - zeit(n - 2), 1L)
        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) {
            val m = (lo + hi) ushr 1
            if (zeit(m) <= t) lo = m else hi = m
        }
        return lo + (t - zeit(lo)).toDouble() / max(zeit(hi) - zeit(lo), 1L)
    }

    // Inverse of position: time at a point of the candle sequence.
    fun timeAtPosition(n: Int, zeit: (Int) -> Long, pos: Double): Long {
        if (n <= 0) return 0L
        if (n == 1) return zeit(0)
        if (pos <= 0.0) return zeit(0) + (pos * max(zeit(1) - zeit(0), 1L)).roundToLong()
        if (pos >= n - 1) return zeit(n - 1) + ((pos - (n - 1)) * max(zeit(n - 1) - zeit(n - 2), 1L)).roundToLong()
        val lo = pos.toInt()
        return zeit(lo) + ((pos - lo) * max(zeit(lo + 1) - zeit(lo), 1L)).roundToLong()
    }

    // Price from a pixel height and back, given the scale (hi top, lo bottom) and its height in pixels.
    fun yOfPrice(kurs: Double, lo: Double, hi: Double, oben: Float, hoehe: Float): Float =
        oben + ((hi - kurs) / (hi - lo)).toFloat() * hoehe

    fun priceAtY(y: Float, lo: Double, hi: Double, oben: Float, hoehe: Float): Double =
        hi - (y - oben) / hoehe * (hi - lo)

    // Distance of a point from a line segment in pixels.
    fun distanceToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val l2 = dx * dx + dy * dy
        if (l2 <= 0f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    // Distance of a tap (px, py) from a drawing in pixels. xVon and yVon map time and price onto the
    // image. The level lines of the Fibonacci retracement run from the left anchor to the right up to the edge.
    fun gapOf(z: Zeichnung, xVon: (Long) -> Float, yVon: (Double) -> Float, px: Float, py: Float): Float = when (z.art) {
        ChartZeichnungen.WAAGERECHT -> abs(py - yVon(z.p1))
        ChartZeichnungen.LINIE -> distanceToSegment(px, py, xVon(z.t1), yVon(z.p1), xVon(z.t2), yVon(z.p2))
        ChartZeichnungen.FIBONACCI -> {
            val links = min(xVon(z.t1), xVon(z.t2))
            val dx = max(links - px, 0f)
            FIB_STUFEN.minOf { hypot(dx, py - yVon(fibPrice(z.p1, z.p2, it))) }
        }
        ChartZeichnungen.ELLIOTT -> ElliottWellen.gapOf(z, xVon, yVon, px, py)
        else -> hypot(px - xVon(z.t1), py - yVon(z.p1))
    }

    // Index of the nearest drawing within the limit (pixels), otherwise -1.
    fun matchFor(liste: List<Zeichnung>, xVon: (Long) -> Float, yVon: (Double) -> Float, px: Float, py: Float, grenze: Float): Int {
        var beste = -1
        var kleinste = Float.MAX_VALUE
        liste.forEachIndexed { i, z ->
            val d = gapOf(z, xVon, yVon, px, py)
            if (d < kleinste) { kleinste = d; beste = i }
        }
        return if (beste >= 0 && kleinste <= grenze) beste else -1
    }

    // Is a price outside the visible scale? Then the line is cut off at the edge, the scale is never extended.
    fun isShown(kurs: Double, lo: Double, hi: Double): Boolean = kurs.isFinite() && kurs >= lo && kurs <= hi
}
