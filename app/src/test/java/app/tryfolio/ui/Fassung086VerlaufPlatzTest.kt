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
 * Beschriftung der Schwelle im Verlauf (Trends, "Aus 1.000 € wären …"): Das Rechteck der Zahl beruehrt die Linie nie.
 * Die Pruefung ist unabhaengig von der Huelle: Sie tastet jede Strecke der Linie dicht ab und prueft jeden Abtastpunkt gegen das Rechteck.
 * Alle Verlaeufe erfunden.
 */
class Fassung086VerlaufPlatzTest {
    private val breite = 640f
    private val oben = 38f          // Band oben: Zeile 32 plus 3 dp Luft fuer den Punkt am Linienende
    private val hoeheGesamt = 156f
    private val textB = 78f         // Zahl "1.000 €" samt Flaeche
    private val textH = 32f
    private val halb = 2f           // halbe Liniendicke (2 dp = 4 px bei Dichte 2)

    private class Fall(val name: String, val werte: List<Double>)

    private fun glatt(n: Int, f: (Int) -> Double) = List(n) { f(it) }

    private val faelle = listOf(
        Fall("flach am Start", glatt(60) { if (it < 12) 1000.0 else 1000.0 + (it - 12) * 91.0 / 47 }),
        Fall("Ausreisser nach oben am Start", glatt(60) { when (it) { 0 -> 1000.0; 1 -> 1080.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } }),
        Fall("Ausreisser nach unten am Start", glatt(60) { when (it) { 0 -> 1000.0; 1 -> 930.0; 2 -> 1000.0; else -> 1000.0 + it * 1.5 } }),
        Fall("Ende am oberen Rand", glatt(60) { 1000.0 + it * it * 91.0 / 3481 }),
        Fall("pendelt um die Schwelle", glatt(60) { 1000.0 + 25 * sin(it / 2.3) + it * 1.5 }),
        Fall("fallend unter die Schwelle", glatt(60) { 1000.0 - it * 2.0 }),
        Fall("steil am Start", glatt(60) { if (it < 3) 1000.0 + it * 400.0 else 1800.0 - it }),
    )

    private fun huelleUndStelle(werte: List<Double>, unten: Boolean): Triple<FloatArray, FloatArray, VerlaufPlatz.Stelle> {
        val lo = min(werte.min(), 1000.0); val hi = max(werte.max(), 1000.0)
        fun y(v: Double) = oben + (hoeheGesamt - oben) * (1f - ((v - lo) / (hi - lo)).toFloat())
        val xs = FloatArray(werte.size) { it.toFloat() / (werte.size - 1) * breite }
        val ys = FloatArray(werte.size) { y(werte[it]) }
        val h = VerlaufHuelle(breite.toInt())
        h.linie(xs, ys)
        // letzter Wert oben rechts und der Punkt am Linienende
        h.rechteck(breite - 80f, 0f, breite, textH)
        h.rechteck(xs.last() - 6f - 0f, ys.last() - 6f, xs.last(), ys.last() + 6f)
        val st = VerlaufPlatz.stelle(h, breite, textB, textH, y(1000.0), 2f, unten, hoeheGesamt + 4f, 4f, 8f)
        return Triple(xs, ys, st)
    }

    // Tastet die Linie ab: beruehrt sie das Rechteck (mit halber Liniendicke Luft)?
    private fun linieBeruehrt(xs: FloatArray, ys: FloatArray, l: Float, t: Float, r: Float, b: Float): Boolean {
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
    fun beschriftungBeruehrtDieLinieNie() {
        for (f in faelle) for (unten in listOf(false, true)) {
            val (xs, ys, st) = huelleUndStelle(f.werte, unten)
            if (st.ausserhalb) {
                // Fallback: links im freien Band, die Linie verlaeuft dort nie
                assertTrue(f.name, textH + halb <= oben)
                assertFalse(f.name + " Band", linieBeruehrt(xs, ys, 0f, 0f, textB, textH))
            } else {
                assertFalse(f.name + " unten=" + unten, linieBeruehrt(xs, ys, st.x, st.y, st.x + textB, st.y + textH))
            }
        }
    }

    @Test
    fun endbeschriftungImBandBeruehrtDieLinieNie() {
        // Die Linie beginnt unterhalb des Bands: nie in Zeilen der Endzahl (0 bis textH) samt Punkt am Ende
        for (f in faelle) {
            val lo = min(f.werte.min(), 1000.0); val hi = max(f.werte.max(), 1000.0)
            val yMin = oben + (hoeheGesamt - oben) * (1f - ((f.werte.max() - lo) / (hi - lo)).toFloat())
            assertTrue(f.name, yMin - 6f >= textH)
        }
    }

    @Test
    fun freiheitAmLinkenRandWennMoeglich() {
        // Verlauf weit weg von der Schwelle: Zahl steht ganz links direkt an der Schwelle
        val werte = glatt(60) { 1000.0 + 40 + it }
        val (_, _, st) = huelleUndStelle(werte, false)
        assertTrue(!st.ausserhalb && st.x == 0f)
    }

    @Test
    fun rechteckeUndHuelle() {
        val h = VerlaufHuelle(100)
        h.rechteck(10f, 10f, 20f, 20f)
        assertTrue(h.beruehrt(15f, 15f, 18f, 18f, 0f))
        assertFalse(h.beruehrt(30f, 10f, 40f, 20f, 0f))
        assertTrue(h.beruehrt(21f, 10f, 40f, 20f, 2f))
        assertFalse(h.beruehrt(10f, 22f, 20f, 30f, 1f))
    }
}
