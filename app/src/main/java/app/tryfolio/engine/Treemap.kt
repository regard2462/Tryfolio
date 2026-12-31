package app.tryfolio.engine

// Areas for the heatmap: „squarified treemap“ after Bruls, Huizing and van Wijk. Each value gets
// an area in proportion to its weight; the tiles are placed so that they are as square as possible.
object Treemap {

    data class Rechteck(val x: Float, val y: Float, val w: Float, val h: Float) {
        operator fun contains(p: Pair<Float, Float>): Boolean = p.first >= x && p.first < x + w && p.second >= y && p.second < y + h
    }

    // Rectangles for gewichte in an area breite x hoehe from (x, y), in the order of the input.
    // Weights <= 0 (or invalid ones) get an empty rectangle.
    fun arrange(gewichte: List<Double>, breite: Float, hoehe: Float, x: Float = 0f, y: Float = 0f): List<Rechteck> {
        val aus = MutableList(gewichte.size) { Rechteck(x, y, 0f, 0f) }
        val gueltig = gewichte.indices.filter { gewichte[it].isFinite() && gewichte[it] > 0 }.sortedByDescending { gewichte[it] }
        val summe = gueltig.sumOf { gewichte[it] }
        if (gueltig.isEmpty() || breite <= 0f || hoehe <= 0f || summe <= 0) return aus
        val flaeche = breite.toDouble() * hoehe
        val f = gueltig.map { gewichte[it] / summe * flaeche }

        var rx = x.toDouble(); var ry = y.toDouble(); var rw = breite.toDouble(); var rh = hoehe.toDouble()
        var i = 0
        while (i < f.size) {
            val kurz = minOf(rw, rh)
            // Extend a row as long as the worst aspect ratio gets better
            var ende = i + 1
            var reihe = f[i]
            var schlechtest = worstAspectRatio(f, i, ende, reihe, kurz)
            while (ende < f.size) {
                val neu = worstAspectRatio(f, i, ende + 1, reihe + f[ende], kurz)
                if (neu > schlechtest) break
                reihe += f[ende]; schlechtest = neu; ende++
            }
            // Lay the row along the short side
            val dicke = if (kurz > 0) reihe / kurz else 0.0
            var pos = 0.0
            for (k in i until ende) {
                val laenge = if (dicke > 0) f[k] / dicke else 0.0
                aus[gueltig[k]] = if (rw >= rh) Rechteck(rx.toFloat(), (ry + pos).toFloat(), dicke.toFloat(), laenge.toFloat())
                else Rechteck((rx + pos).toFloat(), ry.toFloat(), laenge.toFloat(), dicke.toFloat())
                pos += laenge
            }
            if (rw >= rh) { rx += dicke; rw -= dicke } else { ry += dicke; rh -= dicke }
            i = ende
        }
        return aus
    }

    // Worst aspect ratio (>= 1) of the areas f[von, bis) with sum s, laid along a side w.
    private fun worstAspectRatio(f: List<Double>, von: Int, bis: Int, s: Double, w: Double): Double {
        var max = 0.0
        var min = Double.MAX_VALUE
        for (k in von until bis) { if (f[k] > max) max = f[k]; if (f[k] < min) min = f[k] }
        if (s <= 0 || min <= 0 || w <= 0) return Double.MAX_VALUE
        val w2 = w * w
        val s2 = s * s
        return maxOf(w2 * max / s2, s2 / (w2 * min))
    }
}
