package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

// Calculation helpers for chart axes: round tick marks over the data range and selection of the labels without
// overlap.
object Achsen {
    class Bereich(val von: Double, val bis: Double, val ticks: List<Double>)

    // Share of the larger magnitude below which a value counts as near zero (then zero is also on the axis)
    const val NAHE_NULL = 0.25

    // Axis over the data range min..max with some margin and round tick marks (1, 2, 2.5, 5 times a power of ten, not
    // below minSchritt). Zero is only added if values lie around zero or the nearest value is close to zero.
    fun rangeOf(min: Double, max: Double, ziele: Int = 4, minSchritt: Double = 0.0, mitNull: Boolean = true): Bereich {
        var lo = minOf(min, max)
        var hi = maxOf(min, max)
        if (mitNull) {
            if (lo > 0 && lo <= NAHE_NULL * hi) lo = 0.0
            if (hi < 0 && abs(hi) <= NAHE_NULL * abs(lo)) hi = 0.0
        }
        if (hi - lo < 1e-12) {
            val d = maxOf(abs(lo) * 0.05, minSchritt, 1e-6)
            lo -= d
            hi += d
        }
        val rand = (hi - lo) * 0.06
        // Where zero is the limit, it stays the limit
        val von0 = lo == 0.0
        val bis0 = hi == 0.0
        val schritt = stepThrough((hi + (if (bis0) 0.0 else rand)) - (lo - (if (von0) 0.0 else rand)), ziele).coerceAtLeast(minSchritt)
        val von = floor((if (von0) lo else lo - rand) / schritt + 1e-9) * schritt
        val bis = ceil((if (bis0) hi else hi + rand) / schritt - 1e-9) * schritt
        val n = Math.round((bis - von) / schritt).toInt()
        return Bereich(von, bis, (0..n).map { Math.round((von + it * schritt) / schritt) * schritt })
    }

    // Round step that divides the span into roughly ziele parts
    fun stepThrough(spanne: Double, ziele: Int): Double {
        val roh = spanne / ziele.coerceAtLeast(1)
        val zehner = 10.0.pow(floor(log10(roh)))
        val f = roh / zehner
        val basis = when {
            f <= 1.0 -> 1.0
            f <= 2.0 -> 2.0
            f <= 2.5 -> 2.5
            f <= 5.0 -> 5.0
            else -> 10.0
        }
        return basis * zehner
    }

    // Labels at the vertical positions pos (pixels, center of the label), each hoehe high. In the order
    // prioritaet (indices, most important first) a label stays if it does not come closer than hoehe plus luft
    // to any already chosen one. Result: the kept indices.
    fun withoutOverlap(pos: List<Float>, prioritaet: List<Int>, hoehe: Float, luft: Float = 0f): Set<Int> {
        val behalten = LinkedHashSet<Int>()
        for (i in prioritaet) {
            val p = pos.getOrNull(i) ?: continue
            if (behalten.none { abs(pos[it] - p) < hoehe + luft }) behalten += i
        }
        return behalten
    }
}
