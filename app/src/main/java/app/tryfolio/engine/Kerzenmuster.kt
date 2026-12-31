package app.tryfolio.engine

import kotlin.math.abs

// Candlestick patterns from daily candles (5.94), by the usual textbook rules (Nison 1991). A pattern only counts after
// a suitable lead-in: upward reversal patterns only after five days of decline, downward ones only after five days of
// rise. Candles without an opening price (some series only have closing prices) are left out.
object Kerzenmuster {

    // richtung: 1 = rising prices expected, -1 = falling, 0 = indecision (Doji).
    data class Treffer(val index: Int, val muster: String, val richtung: Int)

    // Order of the check: three-day patterns before two-day before one-day, so that a morning star is not reported as a
    // single hammer.
    val MUSTER = listOf(
        "morgenstern", "abendstern", "soldaten", "kraehen",
        "verschlingen_auf", "verschlingen_ab", "durchstossen", "wolke",
        "hammer", "inv_hammer", "haengender", "sternschnuppe", "doji",
    )

    // Days over which the lead-in is measured.
    private const val VORLAUF = 5

    // How many days back a pattern is still named in the interpretation.
    const val FENSTER = 5

    // Per day the detected pattern or null. o, h, l, c: open, high, low, close, ascending and of equal length.
    fun recognize(o: List<Double>, h: List<Double>, l: List<Double>, c: List<Double>): List<Treffer?> {
        val n = c.size
        if (o.size != n || h.size != n || l.size != n) return List(n) { null }
        fun validated(i: Int) = o[i].isFinite() && o[i] > 0 && h[i] >= maxOf(o[i], c[i]) && l[i] <= minOf(o[i], c[i]) && h[i] > l[i]
        fun candleBody(i: Int) = abs(c[i] - o[i])
        fun spreadOf(i: Int) = h[i] - l[i]
        fun oben(i: Int) = h[i] - maxOf(o[i], c[i])
        fun unten(i: Int) = minOf(o[i], c[i]) - l[i]
        fun isRising(i: Int) = c[i] > o[i]
        fun isFalling(i: Int) = c[i] < o[i]
        // Mean body of the ten days before: yardstick for long and small candles
        fun meanOf(i: Int): Double? {
            val r = (maxOf(0, i - 10) until i).filter { validated(it) }
            return if (r.size < 5) null else r.sumOf { candleBody(it) } / r.size
        }
        // Lead-in up to the day before the pattern (ab = first day of the pattern)
        fun isDownTrend(ab: Int) = ab - 1 - VORLAUF >= 0 && c[ab - 1] < c[ab - 1 - VORLAUF]
        fun isUpTrend(ab: Int) = ab - 1 - VORLAUF >= 0 && c[ab - 1] > c[ab - 1 - VORLAUF]
        fun lang(i: Int, m: Double) = candleBody(i) >= m
        fun smallForm(i: Int, m: Double) = candleBody(i) <= m * 0.5

        return List(n) { i ->
            if (!validated(i)) return@List null
            val m = meanOf(i) ?: return@List null
            val zwei = i >= 1 && validated(i - 1)
            val drei = zwei && i >= 2 && validated(i - 2)
            val gefunden = MUSTER.firstOrNull { k ->
                when (k) {
                    // Long down day, small body, long up day reaching above the middle of the first
                    "morgenstern" -> drei && isDownTrend(i - 2) && isFalling(i - 2) && lang(i - 2, m) && smallForm(i - 1, m) &&
                        maxOf(o[i - 1], c[i - 1]) <= c[i - 2] && isRising(i) && c[i] > (o[i - 2] + c[i - 2]) / 2
                    "abendstern" -> drei && isUpTrend(i - 2) && isRising(i - 2) && lang(i - 2, m) && smallForm(i - 1, m) &&
                        minOf(o[i - 1], c[i - 1]) >= c[i - 2] && isFalling(i) && c[i] < (o[i - 2] + c[i - 2]) / 2
                    // Three rising days, each opens within the previous day's body and closes higher, short upper shadows
                    "soldaten" -> drei && isDownTrend(i - 2) && (i - 2..i).all { isRising(it) && oben(it) <= candleBody(it) * 0.5 && candleBody(it) >= m * 0.6 } &&
                        (i - 1..i).all { o[it] in o[it - 1]..c[it - 1] && c[it] > c[it - 1] }
                    "kraehen" -> drei && isUpTrend(i - 2) && (i - 2..i).all { isFalling(it) && unten(it) <= candleBody(it) * 0.5 && candleBody(it) >= m * 0.6 } &&
                        (i - 1..i).all { o[it] in c[it - 1]..o[it - 1] && c[it] < c[it - 1] }
                    // The body engulfs the opposing body of the previous day
                    "verschlingen_auf" -> zwei && isDownTrend(i - 1) && isFalling(i - 1) && isRising(i) &&
                        o[i] <= c[i - 1] && c[i] >= o[i - 1] && candleBody(i) > candleBody(i - 1)
                    "verschlingen_ab" -> zwei && isUpTrend(i - 1) && isRising(i - 1) && isFalling(i) &&
                        o[i] >= c[i - 1] && c[i] <= o[i - 1] && candleBody(i) > candleBody(i - 1)
                    // Opens below the previous day's low and closes above the middle of the long down day (counterpart: dark cloud)
                    "durchstossen" -> zwei && isDownTrend(i - 1) && isFalling(i - 1) && lang(i - 1, m) && isRising(i) &&
                        o[i] < l[i - 1] && c[i] > (o[i - 1] + c[i - 1]) / 2 && c[i] < o[i - 1]
                    "wolke" -> zwei && isUpTrend(i - 1) && isRising(i - 1) && lang(i - 1, m) && isFalling(i) &&
                        o[i] > h[i - 1] && c[i] < (o[i - 1] + c[i - 1]) / 2 && c[i] > o[i - 1]
                    // Small body at the top, lower shadow at least twice as long, hardly any upper shadow
                    "hammer", "haengender" -> candleBody(i) > spreadOf(i) * 0.05 && candleBody(i) <= spreadOf(i) / 3 &&
                        unten(i) >= 2 * candleBody(i) && oben(i) <= spreadOf(i) * 0.1 && (if (k == "hammer") isDownTrend(i) else isUpTrend(i))
                    // Small body at the bottom, upper shadow at least twice as long, hardly any lower shadow
                    "inv_hammer", "sternschnuppe" -> candleBody(i) > spreadOf(i) * 0.05 && candleBody(i) <= spreadOf(i) / 3 &&
                        oben(i) >= 2 * candleBody(i) && unten(i) <= spreadOf(i) * 0.1 && (if (k == "inv_hammer") isDownTrend(i) else isUpTrend(i))
                    // Open and close almost equal with a normal daily range
                    "doji" -> candleBody(i) <= spreadOf(i) * 0.05 && spreadOf(i) >= m
                    else -> false
                }
            } ?: return@List null
            val richtung = when (gefunden) {
                "morgenstern", "soldaten", "verschlingen_auf", "durchstossen", "hammer", "inv_hammer" -> 1
                "doji" -> 0
                else -> -1
            }
            Treffer(i, gefunden, richtung)
        }
    }

    // Signals per day for the hit record; Doji without direction do not count.
    fun signalsOf(o: List<Double>, h: List<Double>, l: List<Double>, c: List<Double>): IntArray {
        val t = recognize(o, h, l, c)
        return IntArray(c.size) { t[it]?.richtung ?: 0 }
    }

    // Number of days a pattern spans.
    fun patternLength(muster: String): Int = when (muster) {
        "morgenstern", "abendstern", "soldaten", "kraehen" -> 3
        "verschlingen_auf", "verschlingen_ab", "durchstossen", "wolke" -> 2
        else -> 1
    }

    // The most recent pattern of the last FENSTER trading days with its days (day numbers, first and last day of the
    // pattern), for the jump to the expanded chart. null without a pattern or without opening prices.
    data class Marke(val muster: String, val richtung: Int, val vonTag: Long, val bisTag: Long)

    fun markOf(tage: List<Long>, o: List<Double>, h: List<Double>, l: List<Double>, c: List<Double>): Marke? {
        val n = c.size
        if (n < 30 || tage.size != n || o.size != n) return null
        if ((maxOf(0, n - 20) until n).count { o[it].isFinite() && o[it] > 0 } < 15) return null
        val t = recognize(o, h, l, c)
        // Most recent pattern with a direction in the whole series (Doji show no direction), so that the jump shows the
        // last detected one even without a pattern in the last days
        val j = (n - 1 downTo 0).firstOrNull { (t[it]?.richtung ?: 0) != 0 } ?: return null
        val treffer = t[j]!!
        return Marke(treffer.muster, treffer.richtung, tage[maxOf(0, j - patternLength(treffer.muster) + 1)], tage[j])
    }

    // Interpretation as of the latest price: the most recent pattern of the last FENSTER trading days, else "keins". wert: trading days
    // since the pattern, kreuzTag: its day. null without opening prices in the recent period.
    fun patternReading(tage: List<Long>, o: List<Double>, h: List<Double>, l: List<Double>, c: List<Double>): Indikatoren.Deutung? {
        val n = c.size
        if (n < 30 || tage.size != n || o.size != n) return null
        if ((maxOf(0, n - 20) until n).count { o[it].isFinite() && o[it] > 0 } < 15) return null
        val t = recognize(o, h, l, c)
        val j = (n - 1 downTo maxOf(0, n - FENSTER)).firstOrNull { t[it] != null }
            ?: return Indikatoren.Deutung("kerzen", 0, "keins", 0.0)
        val treffer = t[j]!!
        return Indikatoren.Deutung("kerzen", treffer.richtung, treffer.muster, (n - 1 - j).toDouble(), tage[j], treffer.richtung > 0)
    }
}
