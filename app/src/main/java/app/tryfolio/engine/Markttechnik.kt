package app.tryfolio.engine

// Trend from impulse and correction (0.78). The candles are split into high and low points: a high counts once the
// price then falls by at least MINDEST_ATR average daily ranges (ATR over ATR_TAGE candles), a low once it
// then rises by that much. Smaller fluctuations belong to the current move.
// Uptrend: the last high and the last low are each above their predecessor. Downtrend: both below.
// The uptrend breaks when the price falls below the last correction low, the downtrend when it rises above the
// last correction high.
object Markttechnik {

    const val ATR_TAGE = 14
    const val MINDEST_ATR = 2.0

    data class Punkt(val index: Int, val wert: Double, val hoch: Boolean)

    // punkte: confirmed high and low points alternating. kandidat: extreme of the current move (not yet
    // confirmed); hoch = true means the price is currently rising.
    class Zerlegung(val punkte: List<Punkt>, val kandidat: Punkt?)

    fun splitApart(h: List<Double>, l: List<Double>, c: List<Double>, faktor: Double = MINDEST_ATR): Zerlegung {
        val n = c.size
        if (h.size != n || l.size != n || n < ATR_TAGE + 2) return Zerlegung(emptyList(), null)
        val atr = Indikatoren.atr(h, l, c, ATR_TAGE)
        val start = atr.indexOfFirst { it != null }
        if (start < 0) return Zerlegung(emptyList(), null)
        val punkte = ArrayList<Punkt>()
        var hi = start
        var lo = start
        var richtung = 0
        fun lowestIndex(von: Int, bis: Int) = (von..bis).minByOrNull { l[it] } ?: bis
        fun highestIndex(von: Int, bis: Int) = (von..bis).maxByOrNull { h[it] } ?: bis
        for (i in start + 1 until n) {
            val schwelle = faktor * (atr[i] ?: continue)
            if (!(schwelle > 0)) continue
            when (richtung) {
                0 -> {
                    if (h[i] > h[hi]) hi = i
                    if (l[i] < l[lo]) lo = i
                    if (hi < i && h[hi] - l[i] >= schwelle) { punkte += Punkt(hi, h[hi], true); richtung = -1; lo = lowestIndex(hi + 1, i) }
                    else if (lo < i && h[i] - l[lo] >= schwelle) { punkte += Punkt(lo, l[lo], false); richtung = 1; hi = highestIndex(lo + 1, i) }
                }
                1 -> {
                    if (h[i] > h[hi]) hi = i
                    else if (h[hi] - l[i] >= schwelle) { punkte += Punkt(hi, h[hi], true); richtung = -1; lo = lowestIndex(hi + 1, i) }
                }
                else -> {
                    if (l[i] < l[lo]) lo = i
                    else if (h[i] - l[lo] >= schwelle) { punkte += Punkt(lo, l[lo], false); richtung = 1; hi = highestIndex(lo + 1, i) }
                }
            }
        }
        val kandidat = when (richtung) { 1 -> Punkt(hi, h[hi], true); -1 -> Punkt(lo, l[lo], false); else -> null }
        return Zerlegung(punkte, kandidat)
    }

    enum class Zustand { AUF, AB, AUF_GEBROCHEN, AB_GEBROCHEN, KEINER }

    // marke: price at which the trend breaks (AUF: last correction low, AB: last correction high) or has broken;
    // markeIndex: candle of this point.
    class Lage(val zustand: Zustand, val marke: Double?, val markeIndex: Int?, val zerlegung: Zerlegung)

    // 1 = the last point is above the one before it, -1 = below, 0 = too few points or equal.
    private fun sequenceOf(p: List<Punkt>): Int {
        if (p.size < 2) return 0
        val a = p[p.size - 2].wert
        val b = p[p.size - 1].wert
        return if (b > a) 1 else if (b < a) -1 else 0
    }

    fun situationOf(h: List<Double>, l: List<Double>, c: List<Double>): Lage {
        val z = splitApart(h, l, c)
        val hc = z.punkte.filter { it.hoch }
        val tc = z.punkte.filter { !it.hoch }
        val k = z.kandidat
        // The running extreme counts only once it goes beyond the last high or below the last low
        val neuesHoch = k != null && k.hoch && hc.isNotEmpty() && k.wert > hc.last().wert
        val neuesTief = k != null && !k.hoch && tc.isNotEmpty() && k.wert < tc.last().wert
        val hs = if (neuesHoch) hc + k!! else hc
        val ts = if (neuesTief) tc + k!! else tc
        return when {
            sequenceOf(hs) > 0 && sequenceOf(ts) > 0 -> Lage(Zustand.AUF, tc.last().wert, tc.last().index, z)
            sequenceOf(hs) < 0 && sequenceOf(ts) < 0 -> Lage(Zustand.AB, hc.last().wert, hc.last().index, z)
            neuesTief && sequenceOf(hc) > 0 && sequenceOf(tc) > 0 -> Lage(Zustand.AUF_GEBROCHEN, tc.last().wert, tc.last().index, z)
            neuesHoch && sequenceOf(hc) < 0 && sequenceOf(tc) < 0 -> Lage(Zustand.AB_GEBROCHEN, hc.last().wert, hc.last().index, z)
            else -> Lage(Zustand.KEINER, null, null, z)
        }
    }

    // Stop for a buy from the trend: the last correction low of a running uptrend, if it is below the
    // price. abstandPct: distance from the price in percent.
    class Stopp(val kurs: Double, val abstandPct: Double)

    fun suggestedStop(h: List<Double>, l: List<Double>, c: List<Double>): Stopp? {
        val la = situationOf(h, l, c)
        val marke = la.marke ?: return null
        val kurs = c.lastOrNull() ?: return null
        if (la.zustand != Zustand.AUF || !(marke > 0) || marke >= kurs) return null
        return Stopp(marke, (1 - marke / kurs) * 100)
    }

    // Lines for the chart, one value or null per candle: the course from point to point (connected straight, up to the
    // running extreme), the points themselves and the break mark from its point to the last candle.
    class Linien(val verlauf: List<Double?>, val punkte: List<Double?>, val marke: List<Double?>)

    fun lineSet(la: Lage, n: Int): Linien {
        val alle = la.zerlegung.punkte + listOfNotNull(la.zerlegung.kandidat?.takeIf { k -> la.zerlegung.punkte.none { it.index == k.index } })
        val verlauf = arrayOfNulls<Double>(n)
        val punkte = arrayOfNulls<Double>(n)
        alle.zipWithNext { a, b ->
            for (i in a.index..b.index) if (i in 0 until n) {
                verlauf[i] = if (b.index == a.index) a.wert else a.wert + (b.wert - a.wert) * (i - a.index) / (b.index - a.index)
            }
        }
        alle.forEach { if (it.index in 0 until n) punkte[it.index] = it.wert }
        val marke = arrayOfNulls<Double>(n)
        val ab = la.markeIndex
        if (la.marke != null && ab != null) for (i in ab until n) marke[i] = la.marke
        return Linien(verlauf.toList(), punkte.toList(), marke.toList())
    }
}
