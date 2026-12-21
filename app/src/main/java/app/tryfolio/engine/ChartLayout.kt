package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Computation rules for the extended chart [0.77]: display type, marks in the axis column, avoidance of the axis numbers,
// candle geometry in whole pixels. Pure functions without drawing.
object ChartLayout {

    val ARTEN = listOf("kerzen", "linie", "heikin")

    // Saved choice or, as long as none has been made, Heikin-Ashi.
    fun art(wahl: String): String = if (wahl in ARTEN) wahl else "heikin"

    // Left edge of an axis text: to the right of the drawing area, shifted left when space is short so that the
    // text stays within the total width.
    fun achsenTextX(zeichenBreite: Float, gesamt: Float, textBreite: Float, abstand: Float, rand: Float): Float =
        min(zeichenBreite + abstand, gesamt - textBreite - rand).coerceAtLeast(0f)

    // Vertical centers of marks that do not overlap: sorted by target, with at least hoehe spacing,
    // within 0 to gesamt. Returned in the order of the input.
    fun markenMitten(soll: List<Float>, hoehe: Float, gesamt: Float): List<Float> {
        if (soll.isEmpty()) return emptyList()
        val ordnung = soll.indices.sortedBy { soll[it] }
        val ys = FloatArray(soll.size)
        val unten = gesamt - hoehe / 2f
        val oben = hoehe / 2f
        var vorher = Float.NEGATIVE_INFINITY
        ordnung.forEachIndexed { k, i ->
            var y = max(soll[i], oben)
            if (k > 0) y = max(y, vorher + hoehe)
            ys[k] = y; vorher = y
        }
        // If there is not enough room at the bottom, push backwards upwards
        var grenze = unten
        for (k in ordnung.indices.reversed()) {
            if (ys[k] > grenze) ys[k] = grenze
            grenze = ys[k] - hoehe
        }
        val ergebnis = FloatArray(soll.size)
        ordnung.forEachIndexed { k, i -> ergebnis[i] = ys[k] }
        return ergebnis.toList()
    }

    // Which axis numbers stay visible: a number gives way as soon as its row touches a mark.
    fun achsenSichtbar(achsenY: List<Float>, achsenHoehe: Float, markenY: List<Float>, markenHoehe: Float): List<Boolean> =
        achsenY.map { y -> markenY.none { abs(it - y) < (achsenHoehe + markenHoehe) / 2f } }

    // Whether a label with its value still fits in the axis column; otherwise it is in the header line.
    fun bezeichnungPasst(spalte: Float, wertBreite: Float, bezeichnungBreite: Float, abstand: Float): Boolean =
        wertBreite + bezeichnungBreite + abstand <= spalte

    // Buy price for the ring mark: the booked price, pulled into the range of the candle; without a price, the close.
    fun markenKurs(kurs: Double, tief: Double, hoch: Double, schluss: Double): Double =
        if (kurs.isFinite() && kurs > 0) kurs.coerceIn(min(tief, hoch), max(tief, hoch)) else schluss

    // Horizontal position of a candle column in whole pixels. links and breite apply to the body, dochtLinks and
    // dochtBreite to the wick, centered in the body.
    class Spalte(val links: Float, val breite: Float, val dochtLinks: Float, val dochtBreite: Float)

    // mitte: center of the candle, schritt: spacing of two candles, dp: one dp in pixels. Body about 70 % of the spacing,
    // wick 1 dp. Below 3 px spacing the body fills the cell, neighbors adjoin without a gap.
    fun spalte(mitte: Float, schritt: Float, dp: Float): Spalte {
        val eins = max(1, dp.roundToInt()).toFloat()
        if (schritt < 3f) {
            val l = floor(mitte - schritt / 2f)
            val r = floor(mitte + schritt / 2f)
            val b = max(1f, r - l)
            val d = if (b > 1f && eins < b) 1f else b
            return Spalte(l, b, l + floor((b - d) / 2f), d)
        }
        val b = max(1f, (schritt * 0.7f).roundToInt().toFloat())
        val l = (mitte - b / 2f).roundToInt().toFloat()
        var d = min(eins, b)
        if (((b - d).toInt() % 2) != 0 && d < b) d += 1f
        return Spalte(l, b, l + (b - d) / 2f, d)
    }

    // Height of a candle body: at least 1 dp so that a doji remains as a line.
    fun koerperHoehe(oben: Float, unten: Float, dp: Float): Float = max(unten - oben, max(1f, dp))
}
