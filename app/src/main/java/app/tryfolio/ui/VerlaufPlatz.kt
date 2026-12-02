package app.tryfolio.ui

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Platz fuer Beschriftungen in einem Verlaufsdiagramm (VerlaufFrei): Die Huelle merkt sich je Pixelspalte, von wo bis wo die
// Linie (oder ein Balken) dort Farbe hat. Eine Beschriftung steht nur dort, wo ihr Rechteck die Huelle nirgends beruehrt.
// Rein rechnerisch, ohne Compose.
internal class VerlaufHuelle(val breite: Int) {
    private val obenSp = FloatArray(breite) { Float.POSITIVE_INFINITY }
    private val untenSp = FloatArray(breite) { Float.NEGATIVE_INFINITY }

    private fun spalte(c: Int, y0: Float, y1: Float) {
        if (c < 0 || c >= breite) return
        obenSp[c] = min(obenSp[c], min(y0, y1))
        untenSp[c] = max(untenSp[c], max(y0, y1))
    }

    // Linienzug aus Punkten (x aufsteigend oder beliebig), jede Pixelspalte bekommt die senkrechte Ausdehnung der Strecken dort
    fun linie(xs: FloatArray, ys: FloatArray) {
        if (xs.size == 1) spalte(floor(xs[0]).toInt(), ys[0], ys[0])
        for (i in 1 until xs.size) {
            val x0 = xs[i - 1]; val y0 = ys[i - 1]; val x1 = xs[i]; val y1 = ys[i]
            val xa = min(x0, x1); val xb = max(x0, x1)
            val c0 = floor(xa).toInt().coerceAtLeast(0)
            val c1 = floor(xb).toInt().coerceAtMost(breite - 1)
            fun yAt(x: Float): Float = if (x1 == x0) y0 else y0 + (y1 - y0) * ((x - x0) / (x1 - x0))
            for (c in c0..c1) {
                val xl = max(c.toFloat(), xa); val xr = min(c + 1f, xb)
                if (x1 == x0) spalte(c, y0, y1) else spalte(c, yAt(xl), yAt(xr))
            }
        }
    }

    fun rechteck(l: Float, t: Float, r: Float, b: Float) {
        val c0 = floor(l).toInt().coerceAtLeast(0)
        val c1 = ceil(r).toInt().coerceAtMost(breite - 1)
        for (c in c0..c1) spalte(c, t, b)
    }

    // Beruehrt das Rechteck die Huelle, auch nur im Abstand rand (Halbdicke der Linie plus Luft)?
    fun beruehrt(l: Float, t: Float, r: Float, b: Float, rand: Float): Boolean {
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

    // Stelle (linke obere Ecke) fuer ein Rechteck der Groesse w mal h an der waagerechten Linie bei ys:
    // am liebsten ganz links, ueber oder unter der Linie (bevorzugt wie angegeben), nie auf Linie oder Balken.
    // Findet sich keine freie Stelle neben der Linie, steht das Rechteck links im freien Band oben (ausserhalb = true).
    // maxY: unterste erlaubte Kante. Das Band oben (Hoehe der Beschriftung) bleibt der Linie verwehrt, siehe VerlaufFrei.
    fun stelle(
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
                if (!huelle.beruehrt(x, y, x + w, y + h, rand)) return Stelle(x, y, false)
            }
            if (x >= letzteX) break
            x = min(x + schritt, letzteX)
        }
        return Stelle(0f, 0f, true)
    }
}
