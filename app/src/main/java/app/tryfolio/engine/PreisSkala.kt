package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import kotlin.math.ln
import kotlin.math.max

// Price axis of the price chart. Linear, only for the period Max with at least about 10 years span logarithmic:
// equal distances then mean equal percentage change.
object PreisSkala {

    // About 10 years with slack for trading days at the edge (9.5 years)
    const val LOG_AB_TAGE = 3470L

    private const val TAG_MS = 86_400_000L

    // Log only for Max, with at least LOG_AB_TAGE span and only with all positive prices
    fun isLogScaleActive(range: Range, candles: List<Candle>): Boolean {
        if (range != Range.MAX || candles.size < 2) return false
        if ((candles.last().t - candles.first().t) / TAG_MS < LOG_AB_TAGE) return false
        return candles.all { it.close > 0.0 }
    }

    class Skala internal constructor(val log: Boolean, private val boden: Double) {
        // Value on the axis; prices below the floor (<= 0) are set to the floor
        fun valueFor(v: Double): Double = if (log) ln(max(v, boden)) else v
    }

    val LINEAR = Skala(false, 1.0)

    fun von(log: Boolean, kurse: List<Double>): Skala {
        if (!log) return LINEAR
        val kleinster = kurse.filter { it > 0.0 }.minOrNull() ?: return LINEAR
        return Skala(true, kleinster * 1e-3)
    }

    // Position of v between lo and hi on the axis, 0 = bottom, 1 = top
    fun shareOf(s: Skala, v: Double, lo: Double, hi: Double): Double {
        val a = s.valueFor(lo)
        val b = s.valueFor(hi)
        val spanne = if (b - a > 1e-12) b - a else 1.0
        return (s.valueFor(v) - a) / spanne
    }
}
