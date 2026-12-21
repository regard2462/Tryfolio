package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.roundToLong

// Stop distance from the average daily range (0.78): ATR over 20 days in percent of the last closing price, for the
// stop suggestion in the position size and the distance of a trailing stop. Orders stay in percent.
object AtrAbstand {
    const val TAGE = 20
    val FAKTOREN = listOf(2, 3)

    // Upper limit of the distance of a trailing order in percent (Trading.orderError).
    const val MAX_PROZENT = 50.0

    // ATR in percent of the last closing price; null with too few daily candles. If high and low are missing, the close counts.
    fun percentOf(kerzen: List<Candle>, n: Int = TAGE): Double? {
        val l = kerzen.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        if (l.size <= n) return null
        val hoch = l.map { if (it.high.isFinite() && it.high > 0) maxOf(it.high, it.close) else it.close }
        val tief = l.map { if (it.low.isFinite() && it.low > 0) minOf(it.low, it.close) else it.close }
        val atr = Indikatoren.atr(hoch, tief, l.map { it.close }, n).last() ?: return null
        return (atr / l.last().close * 100.0).takeIf { it.isFinite() && it > 0 }
    }

    // Distance in percent for a multiple of the ATR, to two decimals; null if it is not suitable as a stop.
    fun gapOf(atrProzent: Double, faktor: Int, max: Double = 100.0): Double? {
        val v = (atrProzent * faktor * 100.0).roundToLong() / 100.0
        return v.takeIf { it > 0 && it < 100.0 && it <= max }
    }

    // Distance as input of the number field of the order form (comma, at most two decimals, without trailing zeros).
    fun inputFor(prozent: Double): String {
        val c = (prozent * 100.0).roundToLong()
        val nach = (c % 100).toString().padStart(2, '0').trimEnd('0')
        return (c / 100).toString() + if (nach.isEmpty()) "" else ",$nach"
    }
}
