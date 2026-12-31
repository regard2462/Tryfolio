package app.tryfolio.engine

import kotlin.math.abs

// Wave count in the advanced chart: the user sets the points themselves, the app counts nothing. Here is only the
// computation: snapping to high or low, guide lines by Fibonacci ratios and the three basic rules of the impulse.
// Points: 0 to 5 (impulse), then A, B, C. A point is time and price, the computation only uses the prices.
object ElliottWellen {
    const val PUNKTE_MAX = 9

    // An impulse has the points 0 to 5, then follow A, B and C.
    const val IMPULS_PUNKTE = 6

    private val MARKEN = listOf("0", "1", "2", "3", "4", "5", "A", "B", "C")

    fun markOf(index: Int): String = MARKEN.getOrElse(index) { "" }

    // All points of the drawing in the order they were set.
    fun pointsOf(z: Zeichnung): List<ZeichenPunkt> = listOf(ZeichenPunkt(z.t1, z.p1)) + z.punkte

    // At least two points, at most nine, all with time and finite price.
    fun validated(z: Zeichnung): Boolean {
        val alle = pointsOf(z)
        return alle.size in 2..PUNKTE_MAX && alle.all { it.t > 0 && it.p.isFinite() }
    }

    fun buildFrom(punkte: List<ZeichenPunkt>): Zeichnung =
        Zeichnung(ChartZeichnungen.ELLIOTT, punkte.first().t, punkte.first().p, punkte = punkte.drop(1))

    // The drawing without its last point, null if fewer than two points would remain.
    fun withoutLastPoint(z: Zeichnung): Zeichnung? = pointsOf(z).dropLast(1).takeIf { it.size >= 2 }?.let { buildFrom(it) }

    // Price a tap snaps to: the high or the low of the candle, whichever is closer to the tapped price.
    // For a line (closing prices only) it is the close.
    fun snapPrice(hoch: Double, tief: Double, schluss: Double, tipp: Double, nurSchluss: Boolean): Double =
        if (nurSchluss) schluss else if (abs(tipp - hoch) <= abs(tipp - tief)) hoch else tief

    // A guide line: wave it applies to, fraction (0,5 = 50 percent) and price.
    data class Hilfslinie(val welle: Int, val anteil: Double, val kurs: Double)

    // Lines of the next wave, matching the state of the count (kurse: points set so far):
    //  after point 1: retracement of wave 2 with 50 and 61.8 percent of wave 1
    //  after point 2: wave 3 with 161.8 percent of wave 1, from point 2
    //  after point 3: retracement of wave 4 with 23.6 and 38.2 percent of wave 3
    //  after point 4: wave 5 with 61.8 and 100 percent of wave 1, from point 4
    // After that and with fewer than two points, none.
    fun guideLines(kurse: List<Double>): List<Hilfslinie> {
        if (kurse.size < 2 || kurse.any { !it.isFinite() }) return emptyList()
        val w1 = kurse[1] - kurse[0]
        return when (kurse.size) {
            2 -> listOf(0.5, 0.618).map { Hilfslinie(2, it, kurse[1] - w1 * it) }
            3 -> listOf(Hilfslinie(3, 1.618, kurse[2] + w1 * 1.618))
            4 -> {
                val w3 = kurse[3] - kurse[2]
                listOf(0.236, 0.382).map { Hilfslinie(4, it, kurse[3] - w3 * it) }
            }
            5 -> listOf(0.618, 1.0).map { Hilfslinie(5, it, kurse[4] + w1 * it) }
            else -> emptyList()
        }
    }

    enum class Regel { WELLE2, WELLE3, WELLE4 }

    // Violations of the three basic rules, as far as the points for them are already there. Wave 1 gives the direction.
    //  Wave 2 does not go beyond the start of wave 1 (needs point 2)
    //  Wave 4 does not reach into the range of wave 1 (needs point 4)
    //  Wave 3 is not the shortest of waves 1, 3 and 5 (needs point 5)
    // A tie does not count as a violation.
    fun verify(kurse: List<Double>): List<Regel> {
        if (kurse.size < 3 || kurse.any { !it.isFinite() }) return emptyList()
        val richtung = when { kurse[1] > kurse[0] -> 1.0; kurse[1] < kurse[0] -> -1.0; else -> return emptyList() }
        val k = kurse.map { it * richtung }
        val aus = ArrayList<Regel>()
        if (k[2] < k[0]) aus += Regel.WELLE2
        if (k.size >= 6) {
            val l1 = k[1] - k[0]
            val l3 = k[3] - k[2]
            val l5 = k[5] - k[4]
            if (l3 < l1 && l3 < l5) aus += Regel.WELLE3
        }
        if (k.size >= 5 && k[4] < k[1]) aus += Regel.WELLE4
        return aus.sortedBy { it.ordinal }
    }

    // Distance of a tap from the drawing (polyline), in pixels.
    fun gapOf(z: Zeichnung, xVon: (Long) -> Float, yVon: (Double) -> Float, px: Float, py: Float): Float {
        val p = pointsOf(z).map { xVon(it.t) to yVon(it.p) }
        if (p.size == 1) return ZeichenGeometrie.distanceToSegment(px, py, p[0].first, p[0].second, p[0].first, p[0].second)
        return p.zipWithNext().minOf { (a, b) -> ZeichenGeometrie.distanceToSegment(px, py, a.first, a.second, b.first, b.second) }
    }
}
