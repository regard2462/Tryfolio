package app.tryfolio.ui

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Room for labels in a history chart (FreeHistoryChart): the envelope remembers per pixel column from where to where the
// line (or a bar) has color there. A label is placed only where its rectangle touches the envelope nowhere.
// Purely computational, without Compose.
internal class VerlaufHuelle(val breite: Int) {
    private val obenSp = FloatArray(breite) { Float.POSITIVE_INFINITY }
    private val untenSp = FloatArray(breite) { Float.NEGATIVE_INFINITY }

    private fun columnOf(c: Int, y0: Float, y1: Float) {
        if (c < 0 || c >= breite) return
        obenSp[c] = min(obenSp[c], min(y0, y1))
        untenSp[c] = max(untenSp[c], max(y0, y1))
    }

    // Polyline of points (x ascending or arbitrary), every pixel column gets the vertical extent of the segments there
    fun lineFor(xs: FloatArray, ys: FloatArray) {
        if (xs.size == 1) columnOf(floor(xs[0]).toInt(), ys[0], ys[0])
        for (i in 1 until xs.size) {
            val x0 = xs[i - 1]; val y0 = ys[i - 1]; val x1 = xs[i]; val y1 = ys[i]
            val xa = min(x0, x1); val xb = max(x0, x1)
            val c0 = floor(xa).toInt().coerceAtLeast(0)
            val c1 = floor(xb).toInt().coerceAtMost(breite - 1)
            fun yAt(x: Float): Float = if (x1 == x0) y0 else y0 + (y1 - y0) * ((x - x0) / (x1 - x0))
            for (c in c0..c1) {
                val xl = max(c.toFloat(), xa); val xr = min(c + 1f, xb)
                if (x1 == x0) columnOf(c, y0, y1) else columnOf(c, yAt(xl), yAt(xr))
            }
        }
    }

    fun drawBox(l: Float, t: Float, r: Float, b: Float) {
        val c0 = floor(l).toInt().coerceAtLeast(0)
        val c1 = ceil(r).toInt().coerceAtMost(breite - 1)
        for (c in c0..c1) columnOf(c, t, b)
    }

    // Does the rectangle touch the envelope, even only within distance rand (half thickness of the line plus room)?
    fun touchesFrame(l: Float, t: Float, r: Float, b: Float, rand: Float): Boolean {
        val c0 = floor(l - rand).toInt().coerceAtLeast(0)
        val c1 = ceil(r + rand).toInt().coerceAtMost(breite - 1)
        for (c in c0..c1) {
            if (obenSp[c] <= b + rand && untenSp[c] >= t - rand) return true
        }
        return false
    }
}

internal object VerlaufPlatz {
    class Stelle(val x: Float, val y: Float, val ausserhalb: Boolean)

    // Position (top left corner) for a rectangle of size w by h on the horizontal line at ys:
    // preferably far left, above or below the line (preferred as specified), never on a line or bar.
    // If no free position next to the line is found, the rectangle is on the left in the free band at the top (ausserhalb = true).
    // maxY: lowest allowed edge. The band at the top (height of the label) is denied to the line, see FreeHistoryChart.
    fun placeOf(
        huelle: VerlaufHuelle, breite: Float, w: Float, h: Float, ys: Float, abstand: Float,
        untenBevorzugt: Boolean, maxY: Float, rand: Float, schritt: Float,
    ): Stelle {
        val untenY = ys + abstand
        val obenY = ys - h
        val reihen = if (untenBevorzugt) listOf(untenY, obenY) else listOf(obenY, untenY)
        val letzteX = (breite - w).coerceAtLeast(0f)
        var x = 0f
        while (true) {
            for (y in reihen) {
                if (y < 0f || y + h > maxY) continue
                if (!huelle.touchesFrame(x, y, x + w, y + h, rand)) return Stelle(x, y, false)
            }
            if (x >= letzteX) break
            x = min(x + schritt, letzteX)
        }
        return Stelle(0f, 0f, true)
    }
}
