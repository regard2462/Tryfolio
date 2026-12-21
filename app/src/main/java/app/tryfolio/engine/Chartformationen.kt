package app.tryfolio.engine

import kotlin.math.abs

// Chart patterns from the highs and lows of technical analysis (0.78): double top and double bottom,
// head and shoulders (also inverted) and triangles. A pattern only counts once a closing price breaks the neckline
// or the triangle line. Tolerances:
// - Double top/bottom: the two highs (lows) are at most TOL_DOPPEL apart, before that the price came up from
//   below (above) the neckline. Neckline: the low (high) in between.
// - Head and shoulders: the head exceeds both shoulders by at least KOPF_MIN, the shoulders are at most
//   TOL_SCHULTER apart. Neckline: the straight line through the two lows (highs) next to the head.
// - Triangle: two highs and two lows in sequence. A line counts as horizontal if its points are at most TOL_FLACH
//   apart. Symmetrical: highs fall, lows rise. Ascending: highs horizontal, lows rise.
//   Descending: lows horizontal, highs fall. The breakout must come before DREIECK_ANTEIL of the way to the apex.
// - The breakout must come at most as many candles after the last point as the pattern is long. If the price
//   first rises above the higher high (the right shoulder) or falls below it, the pattern lapses.
object Chartformationen {

    const val TOL_DOPPEL = 0.03
    const val TOL_SCHULTER = 0.05
    const val KOPF_MIN = 0.02
    const val TOL_FLACH = 0.015
    const val DREIECK_ANTEIL = 0.8

    // How many trading days back a confirmed pattern is still mentioned in the interpretation.
    const val FENSTER = 10

    val ARTEN = listOf("sks", "sks_umgekehrt", "doppeltop", "doppelboden", "dreieck_sym", "dreieck_auf", "dreieck_ab")

    // richtung: 1 = breakout upward, -1 = downward. von: candle of the first point, bis: candle of the breakout.
    // linie: value of the broken line at this candle.
    data class Treffer(val art: String, val richtung: Int, val von: Int, val bis: Int, val linie: Double)

    // First candle after ab whose price closes below the line; null if before that it rises above grenze or nothing
    // happens up to candle ende.
    private inline fun breakoutIndex(ab: Int, ende: Int, grenze: Double, kurs: (Int) -> Double, linie: (Int) -> Double): Int? {
        for (j in ab + 1..ende) {
            if (kurs(j) > grenze) return null
            if (kurs(j) < linie(j)) return j
        }
        return null
    }

    // Reversal patterns at a high. With s = -1 and mirrored points the same rule finds the counterparts at the low.
    private fun reversalPatterns(p: List<Markttechnik.Punkt>, c: List<Double>, s: Int): List<Treffer> {
        val aus = ArrayList<Treffer>()
        val n = c.size
        val kurs = { j: Int -> s * c[j] }
        for (i in 1 until p.size) {
            if (!p[i].hoch) continue
            val davor = p[i - 1]
            if (i + 2 < p.size) {
                val h1 = p[i]; val t = p[i + 1]; val h2 = p[i + 2]
                if (davor.wert < t.wert && abs(h2.wert - h1.wert) <= TOL_DOPPEL * abs(h1.wert)) {
                    val ende = minOf(n - 1, h2.index + (h2.index - h1.index))
                    breakoutIndex(h2.index, ende, maxOf(h1.wert, h2.wert), kurs) { t.wert }?.let { j ->
                        aus += Treffer(if (s > 0) "doppeltop" else "doppelboden", -s, h1.index, j, s * t.wert)
                    }
                }
            }
            if (i + 4 < p.size) {
                val h1 = p[i]; val t1 = p[i + 1]; val k = p[i + 2]; val t2 = p[i + 3]; val h2 = p[i + 4]
                val schultern = maxOf(h1.wert, h2.wert)
                val mass = abs(k.wert)
                if (davor.wert < minOf(t1.wert, t2.wert) && k.wert - schultern >= KOPF_MIN * mass && abs(h1.wert - h2.wert) <= TOL_SCHULTER * mass) {
                    val steigung = (t2.wert - t1.wert) / (t2.index - t1.index)
                    val nacken = { j: Int -> t1.wert + steigung * (j - t1.index) }
                    val ende = minOf(n - 1, h2.index + (h2.index - h1.index))
                    breakoutIndex(h2.index, ende, h2.wert, kurs, nacken)?.let { j ->
                        aus += Treffer(if (s > 0) "sks" else "sks_umgekehrt", -s, h1.index, j, s * nacken(j))
                    }
                }
            }
        }
        return aus
    }

    private fun trianglePatterns(p: List<Markttechnik.Punkt>, c: List<Double>): List<Treffer> {
        val aus = ArrayList<Treffer>()
        val n = c.size
        for (i in 0..p.size - 4) {
            val vier = p.subList(i, i + 4)
            val (ha, hb) = vier.filter { it.hoch }
            val (ta, tb) = vier.filter { !it.hoch }
            val hFlach = abs(hb.wert - ha.wert) <= TOL_FLACH * ha.wert
            val tFlach = abs(tb.wert - ta.wert) <= TOL_FLACH * ta.wert
            val hFaellt = hb.wert < ha.wert && !hFlach
            val tSteigt = tb.wert > ta.wert && !tFlach
            val art = when {
                hFaellt && tSteigt -> "dreieck_sym"
                hFlach && tSteigt -> "dreieck_auf"
                tFlach && hFaellt -> "dreieck_ab"
                else -> continue
            }
            val sh = (hb.wert - ha.wert) / (hb.index - ha.index)
            val st = (tb.wert - ta.wert) / (tb.index - ta.index)
            val oben = { j: Int -> ha.wert + sh * (j - ha.index) }
            val unten = { j: Int -> ta.wert + st * (j - ta.index) }
            if (st - sh <= 1e-12) continue
            val erste = vier.first().index
            val letzte = vier.last().index
            // Candle at which the lines meet
            val spitze = erste + (oben(erste) - unten(erste)) / (st - sh)
            val ende = minOf(n - 1, (erste + DREIECK_ANTEIL * (spitze - erste)).toInt())
            for (j in letzte + 1..ende) {
                if (c[j] > oben(j)) { aus += Treffer(art, 1, erste, j, oben(j)); break }
                if (c[j] < unten(j)) { aus += Treffer(art, -1, erste, j, unten(j)); break }
            }
        }
        return aus
    }

    // All confirmed patterns, ordered by breakout candle; for the same candle the reversal pattern comes
    // after the triangle (ARTEN gives the ranking), so that it counts as the most recent.
    fun recognize(h: List<Double>, l: List<Double>, c: List<Double>): List<Treffer> {
        val p = Markttechnik.splitApart(h, l, c).punkte
        if (p.size < 4) return emptyList()
        val gespiegelt = p.map { Markttechnik.Punkt(it.index, -it.wert, !it.hoch) }
        return (reversalPatterns(p, c, 1) + reversalPatterns(gespiegelt, c, -1) + trianglePatterns(p, c))
            .sortedWith(compareBy<Treffer> { it.bis }.thenByDescending { ARTEN.indexOf(it.art) })
    }

    // Interpretation for the last price: the most recent pattern whose breakout is at most FENSTER trading days back.
    // wert: trading days since the breakout, kreuzTag: its day. null without such a pattern.
    fun patternReading(tage: List<Long>, h: List<Double>, l: List<Double>, c: List<Double>): Indikatoren.Deutung? {
        val n = c.size
        if (n < 60 || tage.size != n) return null
        val t = recognize(h, l, c).lastOrNull()?.takeIf { it.bis >= n - FENSTER } ?: return null
        return Indikatoren.Deutung(ART, t.richtung, t.art, (n - 1 - t.bis).toDouble(), tage[t.bis], t.richtung > 0)
    }

    // Key of the interpretation next to the candlestick patterns.
    const val ART = "formation"
}
