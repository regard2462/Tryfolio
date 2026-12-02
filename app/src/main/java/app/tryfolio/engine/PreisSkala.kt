package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import kotlin.math.ln
import kotlin.math.max

// Preisachse des Kurscharts. Linear, nur beim Zeitraum Max mit mindestens etwa 10 Jahren Spanne logarithmisch:
// Gleiche Abstaende bedeuten dann gleiche prozentuale Veraenderung.
object PreisSkala {

    // Etwa 10 Jahre mit Spielraum fuer Handelstage am Rand (9,5 Jahre)
    const val LOG_AB_TAGE = 3470L

    private const val TAG_MS = 86_400_000L

    // Log nur bei Max, bei mindestens LOG_AB_TAGE Spanne und nur mit lauter positiven Kursen
    fun logAktiv(range: Range, candles: List<Candle>): Boolean {
        if (range != Range.MAX || candles.size < 2) return false
        if ((candles.last().t - candles.first().t) / TAG_MS < LOG_AB_TAGE) return false
        return candles.all { it.close > 0.0 }
    }

    class Skala internal constructor(val log: Boolean, private val boden: Double) {
        // Wert auf der Achse; Preise unter dem Boden (<= 0) werden auf den Boden gesetzt
        fun wert(v: Double): Double = if (log) ln(max(v, boden)) else v
    }

    val LINEAR = Skala(false, 1.0)

    fun von(log: Boolean, kurse: List<Double>): Skala {
        if (!log) return LINEAR
        val kleinster = kurse.filter { it > 0.0 }.minOrNull() ?: return LINEAR
        return Skala(true, kleinster * 1e-3)
    }

    // Lage von v zwischen lo und hi auf der Achse, 0 = unten, 1 = oben
    fun anteil(s: Skala, v: Double, lo: Double, hi: Double): Double {
        val a = s.wert(lo)
        val b = s.wert(hi)
        val spanne = if (b - a > 1e-12) b - a else 1.0
        return (s.wert(v) - a) / spanne
    }
}
