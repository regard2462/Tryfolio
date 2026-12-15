package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

// Rechnung der Zeichenwerkzeuge im erweiterten Chart, ohne Oberflaeche. Ein Ankerpunkt ist Zeitstempel und Kurs,
// nie ein Bildpunkt: Die Abbildung auf die Kerzen des gewaehlten Zeitraums entsteht erst beim Zeichnen, daher bleibt
// eine Zeichnung bei Wechsel von Zeitraum, Kerzen und Linie an derselben Stelle. Kerzen liegen in gleichem Abstand,
// Zeit dazwischen (Nacht, Wochenende) faellt weg; vor der ersten und nach der letzten Kerze setzt sich der Abstand der
// ersten bzw. letzten beiden Kerzen fort.
object ZeichenGeometrie {

    // Stufen des Fibonacci-Retracements, 0 liegt am Endpunkt der Bewegung, 1 am Startpunkt.
    val FIB_STUFEN: List<Double> = listOf(0.0, 0.236, 0.382, 0.5, 0.618, 0.786, 1.0)

    // Kurs einer Stufe: von p2 (Stufe 0) zurueck bis p1 (Stufe 1).
    fun fibKurs(p1: Double, p2: Double, stufe: Double): Double = p2 - (p2 - p1) * stufe

    fun fibKurse(p1: Double, p2: Double): List<Pair<Double, Double>> = FIB_STUFEN.map { it to fibKurs(p1, p2, it) }

    // Stufe in Prozent als Zahl fuer die Anzeige: ganze Prozent ohne, sonst eine Nachkommastelle.
    fun stufeProzent(stufe: Double): Double = stufe * 100.0

    // Bruchteil der Kerzenfolge an der Zeit t: ganze Zahl = Kerze, Kommastellen = Weg zur naechsten. Vor der ersten
    // Kerze negativ, nach der letzten ueber n - 1. n und zeit beschreiben die Kerzenzeiten in aufsteigender Folge.
    fun position(n: Int, zeit: (Int) -> Long, t: Long): Double {
        if (n <= 1) return 0.0
        val erste = zeit(0)
        val letzte = zeit(n - 1)
        if (t <= erste) return (t - erste).toDouble() / max(zeit(1) - erste, 1L)
        if (t >= letzte) return (n - 1) + (t - letzte).toDouble() / max(letzte - zeit(n - 2), 1L)
        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) {
            val m = (lo + hi) ushr 1
            if (zeit(m) <= t) lo = m else hi = m
        }
        return lo + (t - zeit(lo)).toDouble() / max(zeit(hi) - zeit(lo), 1L)
    }

    // Umkehrung von position: Zeit an einer Stelle der Kerzenfolge.
    fun zeitAn(n: Int, zeit: (Int) -> Long, pos: Double): Long {
        if (n <= 0) return 0L
        if (n == 1) return zeit(0)
        if (pos <= 0.0) return zeit(0) + (pos * max(zeit(1) - zeit(0), 1L)).roundToLong()
        if (pos >= n - 1) return zeit(n - 1) + ((pos - (n - 1)) * max(zeit(n - 1) - zeit(n - 2), 1L)).roundToLong()
        val lo = pos.toInt()
        return zeit(lo) + ((pos - lo) * max(zeit(lo + 1) - zeit(lo), 1L)).roundToLong()
    }

    // Kurs aus einer Bildhoehe und zurueck, gegeben die Skala (hi oben, lo unten) und ihre Hoehe in Bildpunkten.
    fun yVon(kurs: Double, lo: Double, hi: Double, oben: Float, hoehe: Float): Float =
        oben + ((hi - kurs) / (hi - lo)).toFloat() * hoehe

    fun kursVon(y: Float, lo: Double, hi: Double, oben: Float, hoehe: Float): Double =
        hi - (y - oben) / hoehe * (hi - lo)

    // Abstand eines Punkts von einer Strecke in Bildpunkten.
    fun abstandStrecke(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val l2 = dx * dx + dy * dy
        if (l2 <= 0f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    // Abstand eines Tipps (px, py) von einer Zeichnung in Bildpunkten. xVon und yVon bilden Zeit und Kurs auf das Bild
    // ab. Die Stufenlinien des Fibonacci-Retracements laufen vom linken Anker nach rechts bis zum Rand.
    fun abstand(z: Zeichnung, xVon: (Long) -> Float, yVon: (Double) -> Float, px: Float, py: Float): Float = when (z.art) {
        ChartZeichnungen.WAAGERECHT -> abs(py - yVon(z.p1))
        ChartZeichnungen.LINIE -> abstandStrecke(px, py, xVon(z.t1), yVon(z.p1), xVon(z.t2), yVon(z.p2))
        ChartZeichnungen.FIBONACCI -> {
            val links = min(xVon(z.t1), xVon(z.t2))
            val dx = max(links - px, 0f)
            FIB_STUFEN.minOf { hypot(dx, py - yVon(fibKurs(z.p1, z.p2, it))) }
        }
        ChartZeichnungen.ELLIOTT -> ElliottWellen.abstand(z, xVon, yVon, px, py)
        else -> hypot(px - xVon(z.t1), py - yVon(z.p1))
    }

    // Index der naechsten Zeichnung innerhalb der Grenze (Bildpunkte), sonst -1.
    fun treffer(liste: List<Zeichnung>, xVon: (Long) -> Float, yVon: (Double) -> Float, px: Float, py: Float, grenze: Float): Int {
        var beste = -1
        var kleinste = Float.MAX_VALUE
        liste.forEachIndexed { i, z ->
            val d = abstand(z, xVon, yVon, px, py)
            if (d < kleinste) { kleinste = d; beste = i }
        }
        return if (beste >= 0 && kleinste <= grenze) beste else -1
    }

    // Liegt ein Kurs ausserhalb der sichtbaren Skala? Dann wird die Linie am Rand abgeschnitten, nie die Skala erweitert.
    fun sichtbar(kurs: Double, lo: Double, hi: Double): Boolean = kurs.isFinite() && kurs >= lo && kurs <= hi
}
