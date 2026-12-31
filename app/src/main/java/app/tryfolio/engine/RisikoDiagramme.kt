package app.tryfolio.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

// [0.73] Computation engine for underwater chart, return distribution, rolling metrics and the
// return-risk scatter plot. Series are time (ms) and value (price or index), ascending or not;
// days count as calendar days (UTC), as in Risiko.
object RisikoDiagramme {
    private const val TAG = 86_400_000L
    private const val JAHR = 365.25 * TAG

    // Underwater: distance to the previous peak in percent (0 = new high, otherwise negative). Points without
    // a positive value are missing.
    fun underwaterSeries(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        val aus = ArrayList<Pair<Long, Double>>(reihe.size)
        var hoch = 0.0
        for ((t, v) in reihe.sortedBy { it.first }) {
            if (!v.isFinite() || v <= 0.0) continue
            if (v > hoch) hoch = v
            aus += t to (v / hoch - 1.0) * 100.0
        }
        return aus
    }

    // Distribution of returns in equally wide classes. The classes start at untergrenze and are breite wide,
    // anzahl[i] counts values from rand(i) inclusive to rand(i + 1) exclusive. What lies outside is
    // in the first and last class (unterlauf, ueberlauf count these values).
    class Histogramm(val untergrenze: Double, val breite: Double, val anzahl: List<Int>, val unterlauf: Int, val ueberlauf: Int) {
        val n: Int get() = anzahl.sum()
        fun binEdge(i: Int): Double = untergrenze + i * breite
        val obergrenze: Double get() = binEdge(anzahl.size)
    }

    // From this many returns on the distribution shows more than chance; the 5 % value in Risiko needs the same number.
    const val MIN_RENDITEN = 100

    private const val KLASSEN = 24

    // Class width from 1, 2, 2.5 or 5 times a power of ten that divides the range into roughly klassen classes
    // (the next step above). This way zero always lies on an edge.
    fun niceBinWidth(spanne: Double, klassen: Int = KLASSEN): Double {
        val roh = spanne / klassen
        if (!(roh > 0.0) || !roh.isFinite()) return 0.0
        val hoch = floor(log10(roh)).toInt()
        val zehner = 10.0.pow(hoch)
        val m = roh / zehner
        val stufe = listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it >= m - 1e-9 }
        return stufe * zehner
    }

    // The range extends from the 1st to the 99th percentile of the returns (and further if einschliessen requires it, such as
    // VaR and ES), rounded to class edges. Null with fewer than minimum returns or without dispersion.
    fun histogram(
        renditen: List<Double>, breite: Double? = null, minimum: Int = MIN_RENDITEN, einschliessen: List<Double> = emptyList(),
    ): Histogramm? {
        val r = renditen.filter { it.isFinite() }
        if (r.size < minimum || r.isEmpty()) return null
        val sortiert = r.sorted()
        var lo = Risiko.quantileOfSorted(sortiert, 0.01)
        var hi = Risiko.quantileOfSorted(sortiert, 0.99)
        einschliessen.filter { it.isFinite() }.forEach { lo = minOf(lo, it); hi = maxOf(hi, it) }
        val w = breite ?: niceBinWidth(hi - lo)
        if (!(w > 0.0)) return null
        // A small addition against rounding errors: 0,06 / 0,01 gives 5,999...
        val eps = 1e-9
        val kLo = floor(lo / w + eps).toInt()
        var kHi = ceil(hi / w - eps).toInt()
        if (kHi <= kLo) kHi = kLo + 1
        val klassen = kHi - kLo
        val zaehler = IntArray(klassen)
        var unter = 0
        var ueber = 0
        for (v in r) {
            val k = floor(v / w + eps).toInt() - kLo
            when {
                k < 0 -> { zaehler[0]++; unter++ }
                k >= klassen -> { zaehler[klassen - 1]++; ueber++ }
                else -> zaehler[k]++
            }
        }
        return Histogramm(kLo * w, w, zaehler.toList(), unter, ueber)
    }

    // Rolling return over fensterTage calendar days: per point the value against the last point on or before the day
    // fensterTage earlier. If this lies more than toleranzTage before it (gap in the data) or there is none, the
    // point is missing. Fraction, 0,1 = 10 %.
    fun rollingReturn(reihe: List<Pair<Long, Double>>, fensterTage: Int = 365, toleranzTage: Int = 7): List<Pair<Long, Double>> {
        val r = Risiko.dailyOnly(reihe).filter { it.second.isFinite() && it.second > 0.0 }
        val aus = ArrayList<Pair<Long, Double>>()
        var j = 0
        for (i in r.indices) {
            val ziel = r[i].first - fensterTage * TAG
            while (j + 1 < r.size && r[j + 1].first <= ziel) j++
            if (r[j].first > ziel || ziel - r[j].first > toleranzTage * TAG) continue
            aus += r[i].first to (r[i].second / r[j].second - 1.0)
        }
        return aus
    }

    // Rolling volatility per year: standard deviation of the log daily returns of the last fenster
    // returns, times root of proJahr. A window only counts if all returns in it are valid and no more than
    // maxLueckeTage lie between two points. Fraction, 0,25 = 25 %.
    fun rollingVolatility(reihe: List<Pair<Long, Double>>, fenster: Int = 60, proJahr: Double = 252.0, maxLueckeTage: Int = 10): List<Pair<Long, Double>> {
        if (fenster < 2) return emptyList()
        val r = Risiko.dailyOnly(reihe)
        val rendite = arrayOfNulls<Double>(r.size)
        for (k in 1 until r.size) {
            val a = r[k - 1].second
            val b = r[k].second
            if (a.isFinite() && b.isFinite() && a > 0.0 && b > 0.0 && r[k].first - r[k - 1].first <= maxLueckeTage * TAG) rendite[k] = ln(b / a)
        }
        val aus = ArrayList<Pair<Long, Double>>()
        var gueltig = 0
        for (k in 1 until r.size) {
            gueltig = if (rendite[k] != null) gueltig + 1 else 0
            if (gueltig < fenster) continue
            var summe = 0.0
            for (m in k - fenster + 1..k) summe += rendite[m]!!
            val mittel = summe / fenster
            var quadrate = 0.0
            for (m in k - fenster + 1..k) quadrate += (rendite[m]!! - mittel).pow(2)
            aus += r[k].first to sqrt(quadrate / (fenster - 1)) * sqrt(proJahr)
        }
        return aus
    }

    // Return per year from the first and last point; null if the series is shorter than mindestJahre.
    fun annualizedReturn(reihe: List<Pair<Long, Double>>, mindestJahre: Double = 1.0): Double? {
        val r = reihe.filter { it.second.isFinite() && it.second > 0.0 }.sortedBy { it.first }
        if (r.size < 2) return null
        val jahre = (r.last().first - r.first().first) / JAHR
        if (jahre <= 0.0 || jahre < mindestJahre - 1e-9) return null
        return (r.last().second / r.first().second).pow(1.0 / jahre) - 1.0
    }

    // A point in the return-risk chart: volatility and return per year (fractions).
    class RenditeRisiko(val schwankung: Double, val rendite: Double)

    // Volatility and return per year of the series from von. The series must reach back almost that far (deckung = share
    // of the period up to the last point that must be covered by prices), otherwise a young security would be
    // extrapolated to one year. Volatility is the standard deviation of the log daily returns times root of the number
    // of returns per year. Null without 60 returns or under half a year.
    fun returnAndRisk(reihe: List<Pair<Long, Double>>, von: Long, deckung: Double = 0.9): RenditeRisiko? {
        val p = Risiko.dailyOnly(reihe.filter { it.first >= von && it.second.isFinite() && it.second > 0.0 })
        if (p.size < 61) return null
        val bis = p.last().first
        if (p.first().first - von > (1.0 - deckung) * (bis - von)) return null
        val jahre = (bis - p.first().first) / JAHR
        val rendite = annualizedReturn(p, 0.5) ?: return null
        val l = (1 until p.size).map { ln(p[it].second / p[it - 1].second) }
        val mittel = l.average()
        val sd = sqrt(l.sumOf { (it - mittel).pow(2) } / (l.size - 1))
        return RenditeRisiko(sd * sqrt(l.size / jahre), rendite)
    }

    // Labels without overlap

    // Rectangle in pixels; left, top, right, bottom.
    class Rechteck(val l: Float, val o: Float, val r: Float, val u: Float) {
        fun intersects(a: Rechteck): Boolean = l < a.r && a.l < r && o < a.u && a.o < u
        fun intersectsCircle(x: Float, y: Float, radius: Float): Boolean {
            val dx = x - x.coerceIn(l, r)
            val dy = y - y.coerceIn(o, u)
            return dx * dx + dy * dy < radius * radius
        }
    }

    // Point with center and radius; text is the size of the desired label (width, height) or null.
    class Marke(val x: Float, val y: Float, val radius: Float, val text: Pair<Float, Float>?)

    // Room for the labels: in the order prioritaet (indices into marken, most important first) at most
    // maxAnzahl marks with text get the first spot right, left, above or below (then diagonal) where
    // the label stays within flaeche and touches neither another label nor any point or a blocked
    // rectangle. Where nothing is free, the label is missing. Result: index to top-left corner.
    fun placeLabels(
        marken: List<Marke>, prioritaet: List<Int>, flaeche: Rechteck, gesperrt: List<Rechteck> = emptyList(),
        abstand: Float = 3f, maxAnzahl: Int = Int.MAX_VALUE, fern: List<Float> = emptyList(),
    ): Map<Int, Pair<Float, Float>> {
        val belegt = ArrayList<Rechteck>(gesperrt)
        val aus = LinkedHashMap<Int, Pair<Float, Float>>()
        for (i in prioritaet) {
            if (aus.size >= maxAnzahl) break
            val m = marken.getOrNull(i) ?: continue
            val (w, h) = m.text ?: continue
            val a = abstand
            // First directly at the point, then (only with fern) at a larger distance
            val kandidaten = (listOf(0f) + fern).flatMap { mehr ->
                val rad = m.radius + mehr
                val d = rad * 0.7f
                listOf(
                    (m.x + rad + a) to (m.y - h / 2),
                    (m.x - rad - a - w) to (m.y - h / 2),
                    (m.x - w / 2) to (m.y - rad - a - h),
                    (m.x - w / 2) to (m.y + rad + a),
                    (m.x + d + a) to (m.y - d - a - h),
                    (m.x + d + a) to (m.y + d + a),
                    (m.x - d - a - w) to (m.y - d - a - h),
                    (m.x - d - a - w) to (m.y + d + a),
                )
            }
            val frei = kandidaten.firstOrNull { (x, y) ->
                val r = Rechteck(x, y, x + w, y + h)
                r.l >= flaeche.l && r.o >= flaeche.o && r.r <= flaeche.r && r.u <= flaeche.u &&
                    belegt.none { it.intersects(r) } && marken.none { r.intersectsCircle(it.x, it.y, it.radius) }
            } ?: continue
            belegt += Rechteck(frei.first, frei.second, frei.first + w, frei.second + h)
            aus[i] = frei
        }
        return aus
    }

    // Nearest point to (x, y) within reichweite pixels (at least its radius); null if none is close enough.
    fun nextOne(marken: List<Marke>, x: Float, y: Float, reichweite: Float): Int? {
        var best: Int? = null
        var bestAbstand = Float.MAX_VALUE
        marken.forEachIndexed { i, m ->
            val d = sqrt((m.x - x) * (m.x - x) + (m.y - y) * (m.y - y))
            if (d <= maxOf(reichweite, m.radius) && d < bestAbstand) { best = i; bestAbstand = d }
        }
        return best
    }
}
