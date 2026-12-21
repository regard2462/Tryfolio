package app.tryfolio.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Labelling of the threshold in the history (trends, "Aus 1.000 € wären …"): the rectangle of the number never touches the line.
 * The check is independent of the envelope: it samples every segment of the line densely and checks each sample point against the rectangle.
 * All histories invented.
 */
class Fassung086VerlaufPlatzTest {
    private val breite = 640f
    private val oben = 38f          // Band at the top: row 32 plus 3 dp of air for the dot at the end of the line
    private val hoeheGesamt = 156f
    private val textB = 78f         // Number "1.000 €" including area
    private val textH = 32f
    private val halb = 2f           // half line width (2 dp = 4 px at density 2)

    private class Fall(val name: String, val werte: List<Double>)

    private fun smoothed(n: Int, f: (Int) -> Double) = List(n) { f(it) }

    private val faelle = listOf(
        Fall("flach am Start", smoothed(60) { if (it < 12) 1000.0 else 1000.0 + (it - 12) * 91.0 / 47 }),
        Fall("Ausreisser nach oben am Start", smoothed(60) { when (it) { 0 -> 1000.0; 1 -> 1080.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } }),
        Fall("Ausreisser nach unten am Start", smoothed(60) { when (it) { 0 -> 1000.0; 1 -> 930.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } }),
        Fall("Ende am oberen Rand", smoothed(60) { 1000.0 + it * it * 91.0 / 3481 }),
        Fall("pendelt um die Schwelle", smoothed(60) { 1000.0 + 25 * sin(it / 2.3) + it * 1.5 }),
        Fall("fallend unter die Schwelle", smoothed(60) { 1000.0 - it * 2.0 }),
        Fall("steil am Start", smoothed(60) { if (it < 3) 1000.0 + it * 400.0 else 1800.0 - it }),
    )

    private fun envelopeAndSpot(werte: List<Double>, unten: Boolean): Triple<FloatArray, FloatArray, VerlaufPlatz.Stelle> {
        val lo = min(werte.min(), 1000.0); val hi = max(werte.max(), 1000.0)
        fun y(v: Double) = oben + (hoeheGesamt - oben) * (1f - ((v - lo) / (hi - lo)).toFloat())
        val xs = FloatArray(werte.size) { it.toFloat() / (werte.size - 1) * breite }
        val ys = FloatArray(werte.size) { y(werte[it]) }
        val h = VerlaufHuelle(breite.toInt())
        h.lineFor(xs, ys)
        // last value top right and the dot at the end of the line
        h.drawBox(breite - 80f, 0f, breite, textH)
        h.drawBox(xs.last() - 6f - 0f, ys.last() - 6f, xs.last(), ys.last() + 6f)
        val st = VerlaufPlatz.placeOf(h, breite, textB, textH, y(1000.0), 2f, unten, hoeheGesamt + 4f, 4f, 8f)
        return Triple(xs, ys, st)
    }

    // Samples the line: does it touch the rectangle (with half a line width of air)?
    private fun lineTouches(xs: FloatArray, ys: FloatArray, l: Float, t: Float, r: Float, b: Float): Boolean {
        for (i in 1 until xs.size) {
            val n = ceil(max(abs(xs[i] - xs[i - 1]), abs(ys[i] - ys[i - 1])) * 4).toInt().coerceAtLeast(1)
            for (k in 0..n) {
                val x = xs[i - 1] + (xs[i] - xs[i - 1]) * k / n
                val y = ys[i - 1] + (ys[i] - ys[i - 1]) * k / n
                if (x >= l - halb && x <= r + halb && y >= t - halb && y <= b + halb) return true
            }
        }
        return false
    }

    @Test
    fun labelNeverTouchesLine() {
        for (f in faelle) for (unten in listOf(false, true)) {
            val (xs, ys, st) = envelopeAndSpot(f.werte, unten)
            if (st.ausserhalb) {
                // Fallback: left in the free band, the line never runs there
                assertTrue(f.name, textH + halb <= oben)
                assertFalse(f.name + " Band", lineTouches(xs, ys, 0f, 0f, textB, textH))
            } else {
                assertFalse(f.name + " unten=" + unten, lineTouches(xs, ys, st.x, st.y, st.x + textB, st.y + textH))
            }
        }
    }

    @Test
    fun endLabelInBandNeverTouchesLine() {
        // The line starts below the band: never in rows of the final number (0 to textH) including the dot at the end
        for (f in faelle) {
            val lo = min(f.werte.min(), 1000.0); val hi = max(f.werte.max(), 1000.0)
            val yMin = oben + (hoeheGesamt - oben) * (1f - ((f.werte.max() - lo) / (hi - lo)).toFloat())
            assertTrue(f.name, yMin - 6f >= textH)
        }
    }

    @Test
    fun clearanceAtLeftEdgeIfPossible() {
        // History far from the threshold: the number is at the far left directly at the threshold
        val werte = smoothed(60) { 1000.0 + 40 + it }
        val (_, _, st) = envelopeAndSpot(werte, false)
        assertTrue(!st.ausserhalb && st.x == 0f)
    }

    @Test
    fun rectanglesAndEnvelope() {
        val h = VerlaufHuelle(100)
        h.drawBox(10f, 10f, 20f, 20f)
        assertTrue(h.touchesFrame(15f, 15f, 18f, 18f, 0f))
        assertFalse(h.touchesFrame(30f, 10f, 40f, 20f, 0f))
        assertTrue(h.touchesFrame(21f, 10f, 40f, 20f, 2f))
        assertFalse(h.touchesFrame(10f, 22f, 20f, 30f, 1f))
    }
}
