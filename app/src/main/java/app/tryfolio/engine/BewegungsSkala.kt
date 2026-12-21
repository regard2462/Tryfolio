package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Common scale for the movement on the results (0.77): 0 is in the middle, the usual range is a band around 0,
// the actual movement a mark. If the mark lies far outside, the band gets at least a fixed part
// of the half width and the rest is compressed behind it, so that both stay readable.
object BewegungsSkala {

    const val MIN_BAND = 0.25

    // halb: value at the edge of the axis, band: half width of the band (percent), bandAnteil: position of the band edge from 0 (middle)
    // to 1 (edge), gestaucht: a different scale applies behind the band
    data class Skala(val halb: Double, val band: Double, val bandAnteil: Double, val gestaucht: Boolean) {
        // Position of a value from -1 (left edge) to 1 (right edge)
        fun situationOf(w: Double): Double {
            val a = abs(w)
            val l = if (a <= band) bandAnteil * a / band else bandAnteil + (1.0 - bandAnteil) * min((a - band) / (halb - band), 1.0)
            return if (w < 0) -l else l
        }
    }

    // band: magnitude of the widest range in percent, marke: movement with sign or null
    fun scaleFor(band: Double, marke: Double?): Skala {
        val b = max(band, 0.05)
        val m = abs(marke ?: 0.0)
        val halb = max(m * 1.15, b * 1.25)
        val linear = b / halb
        return if (linear >= MIN_BAND) Skala(halb, b, linear, false) else Skala(halb, b, MIN_BAND, true)
    }

    // Deviation of the actual from the estimate in percent, null without a usable estimate
    fun deviationFromEstimate(ist: Double, schaetzung: Double): Double? = Gewinnueberraschung.deviationFromEstimate(ist, schaetzung)
}
