package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.pow

// Calculations for the display of the holders card (5.96): shares below the smallest decimal place, changes rounded
// to zero and the size of the name list. Pure functions so that the display is easy to test.
object HalterAnzeige {

    // Share in percent for the display with stellen decimal places. A share above zero that would round to zero
    // is shown as "below" the smallest place (wert = 10^-stellen, unter = true).
    data class Anteil(val wert: Double, val unter: Boolean)

    fun shareOf(p: Double, stellen: Int): Anteil {
        val stufe = 10.0.pow(stellen)
        return if (p > 0 && p * stufe < 0.5) Anteil(1 / stufe, true) else Anteil(p, false)
    }

    // Change in the share count from the previous quarter in percent: null if not stated or for NaN/infinity; 0.0 if it
    // is zero when rounded to one decimal place (abs < 0.05), otherwise the value.
    fun changeOf(a: Double?): Double? =
        if (a == null || !a.isFinite()) null else if (abs(a) < 0.05) 0.0 else a

    // Type of the list: KEINE without an entry, ZEHN with ten entries (the source names at most ten), otherwise TEIL.
    enum class Liste { KEINE, TEIL, ZEHN }

    fun listOfItems(gezeigt: Int): Liste = when (gezeigt) {
        0 -> Liste.KEINE
        10 -> Liste.ZEHN
        else -> Liste.TEIL
    }
}
