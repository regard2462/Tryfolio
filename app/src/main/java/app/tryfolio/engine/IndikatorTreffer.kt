package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.abs
import kotlin.math.sqrt

// Hit record of the indicators (since 5.92): how often was a signal of an indicator right for this security in the
// past? A signal arises at the daily close when the indicator changes sides according to the usual reading
// (e.g. price crosses the average). Right means: TAGE trading days later the price stood in the
// direction of the signal. For comparison it counts how often the price moved in this direction anyway over the same time; only the
// distance to that says something about the informative value. For the ATR (without direction) a turbulence warning counts as
// right if the move afterwards was larger than the usual one.
object IndikatorTreffer {

    // Trading days until a signal is checked.
    const val TAGE = 20

    // Fewer signals are not enough for a record.
    const val MIN_SIGNALE = 5

    enum class Stufe { ERKENNBAR, GERING, UMGEKEHRT, ZU_WENIG }

    // treffer and vergleich as a fraction (0.58 = 58 %); null with too few signals. ab: day number of the first
    // checkable day.
    data class Bilanz(
        val art: String,
        val signale: Int,
        val richtig: Int,
        val treffer: Double?,
        val vergleich: Double?,
        val stufe: Stufe,
        val ab: Long,
    )

    // Signals per day: 1 = rising prices expected, -1 = falling, 0 = none. For the ATR 1 stands for a
    // turbulence warning. Empty if the indicator cannot be computed for this series (OBV without volumes).
    // eroeffnung is only needed by the candle pattern; without it the pattern cannot be computed.
    fun signalsOf(art: String, schluss: List<Double>, hoch: List<Double>, tief: List<Double>, umsatz: List<Double>, eroeffnung: List<Double> = emptyList()): IntArray {
        val n = schluss.size
        val s = IntArray(n)
        // Crossing of a above b (1) or below it (-1) between day i-1 and i.
        fun crossings(a: List<Double?>, b: List<Double?>) {
            for (i in 1 until n) {
                val a0 = a[i - 1] ?: continue; val b0 = b[i - 1] ?: continue
                val a1 = a[i] ?: continue; val b1 = b[i] ?: continue
                if (a0 <= b0 && a1 > b1) s[i] = 1 else if (a0 >= b0 && a1 < b1) s[i] = -1
            }
        }
        // Leaving the zones: back above unten (1), back below oben (-1).
        fun indicatorZones(r: List<Double?>, unten: Double, oben: Double) {
            for (i in 1 until n) {
                val v0 = r[i - 1] ?: continue; val v1 = r[i] ?: continue
                if (v0 < unten && v1 >= unten) s[i] = 1 else if (v0 > oben && v1 <= oben) s[i] = -1
            }
        }
        when (art) {
            "sma50" -> crossings(schluss, Indikatoren.sma(schluss, 50))
            "sma200" -> crossings(schluss, Indikatoren.sma(schluss, 200))
            "kreuz" -> crossings(Indikatoren.sma(schluss, 50), Indikatoren.sma(schluss, 200))
            "bb" -> {
                // Fallen below the lower band: recovery expected; risen above the upper one: pullback expected
                val b = Indikatoren.bollinger(schluss)
                for (i in 1 until n) {
                    val u0 = b.unten[i - 1] ?: continue; val u1 = b.unten[i] ?: continue
                    val o0 = b.oben[i - 1] ?: continue; val o1 = b.oben[i] ?: continue
                    if (schluss[i - 1] >= u0 && schluss[i] < u1) s[i] = 1
                    else if (schluss[i - 1] <= o0 && schluss[i] > o1) s[i] = -1
                }
            }
            "rsi" -> indicatorZones(Indikatoren.rsi(schluss, 14), 30.0, 70.0)
            "stoch" -> indicatorZones(Indikatoren.stochastics(hoch, tief, schluss).k, 20.0, 80.0)
            "macd" -> Indikatoren.macd(schluss).let { crossings(it.linie, it.signal) }
            "ichimoku" -> {
                // Price leaves the cloud upwards or downwards
                val ich = Indikatoren.ichimoku(hoch, tief)
                fun pageFor(i: Int): Int? {
                    val a = ich.spanA[i] ?: return null; val b = ich.spanB[i] ?: return null
                    return when { schluss[i] > maxOf(a, b) -> 1; schluss[i] < minOf(a, b) -> -1; else -> 0 }
                }
                for (i in 1 until n) {
                    val v = pageFor(i - 1) ?: continue; val j = pageFor(i) ?: continue
                    if (j != v && j != 0) s[i] = j
                }
            }
            "sar" -> {
                val sr = Indikatoren.sar(hoch, tief)
                for (i in 2 until n) if (sr.aufwaerts[i] != sr.aufwaerts[i - 1]) s[i] = if (sr.aufwaerts[i]) 1 else -1
            }
            "obv" -> {
                // Only with volumes on most days; OBV crosses its 20-day average
                if (n == 0 || umsatz.size != n || umsatz.count { it > 0 } < n * 2 / 3) return IntArray(0)
                val o = Indikatoren.obv(schluss, umsatz)
                crossings(o, Indikatoren.sma(o, 20))
            }
            "kerzen" -> {
                // Pattern with direction (5.94); only if most days have an opening price
                if (n == 0 || eroeffnung.size != n || eroeffnung.count { it.isFinite() && it > 0 } < n * 2 / 3) return IntArray(0)
                return Kerzenmuster.signalsOf(eroeffnung, hoch, tief, schluss)
            }
            "atr" -> {
                // Turbulence warning: ATR in percent of the price rises above 1.3 times its median of the year before
                val a = Indikatoren.atr(hoch, tief, schluss)
                val p = schluss.indices.map { i -> a[i]?.let { it / schluss[i] } }
                var vorher = false
                for (i in 250 until n) {
                    val v = p[i] ?: continue
                    val fenster = p.subList(i - 250, i).filterNotNull().sorted()
                    if (fenster.size < 100) continue
                    val jetzt = v >= fenster[fenster.size / 2] * 1.3
                    if (jetzt && !vorher) s[i] = 1
                    vorher = jetzt
                }
            }
        }
        return s
    }

    // Record of one indicator. Signals without a full check period do not count.
    fun balanceOf(art: String, schluss: List<Double>, hoch: List<Double>, tief: List<Double>, umsatz: List<Double>, tage: List<Long>, h: Int = TAGE, eroeffnung: List<Double> = emptyList()): Bilanz? {
        val n = schluss.size
        if (n <= h + 30 || tage.size != n) return null
        val s = signalsOf(art, schluss, hoch, tief, umsatz, eroeffnung)
        if (s.isEmpty()) return null
        val ende = n - h
        val bewegung = DoubleArray(ende) { i -> schluss[i + h] / schluss[i] - 1 }
        // Only signals whose check periods do not overlap: at least h trading days after the last counted one.
        // Otherwise the same price move would count several times, and the standard error would be too small (Hansen and Hodrick 1980).
        val gezaehlt = ArrayList<Int>()
        for (i in 0 until ende) if (s[i] != 0 && (gezaehlt.isEmpty() || i - gezaehlt.last() >= h)) gezaehlt += i
        val anzahl: Int
        val richtig: Int
        val vergleich: Double
        if (art == "atr") {
            // Larger than usual: above the median of the absolute values of all moves
            val betrag = bewegung.map { abs(it) }
            val median = betrag.sorted()[betrag.size / 2]
            val idx = gezaehlt
            anzahl = idx.size
            richtig = idx.count { betrag[it] > median }
            vergleich = betrag.count { it > median }.toDouble() / betrag.size
        } else {
            // Without a signal: share of all days after which the price rose or fell, weighted by the signals
            val auf = bewegung.count { it > 0 }.toDouble() / ende
            val ab = bewegung.count { it < 0 }.toDouble() / ende
            val idx = gezaehlt
            anzahl = idx.size
            richtig = idx.count { (s[it] > 0 && bewegung[it] > 0) || (s[it] < 0 && bewegung[it] < 0) }
            vergleich = if (anzahl == 0) 0.0 else idx.sumOf { if (s[it] > 0) auf else ab } / anzahl
        }
        // First day with a signal: before it lies the warm-up time of the indicator (SMA 200, Ichimoku), which checks nothing
        val ab = tage[s.indexOfFirst { it != 0 }.takeIf { it >= 0 } ?: 0]
        if (anzahl < MIN_SIGNALE) return Bilanz(art, anzahl, richtig, null, null, Stufe.ZU_WENIG, ab)
        val treffer = richtig.toDouble() / anzahl
        return Bilanz(art, anzahl, richtig, treffer, vergleich, levelOf(treffer, vergleich, anzahl), ab)
    }

    // Detectable: at least 5 percentage points and two standard errors above the comparison; reversed: just as clearly
    // below it; otherwise low. Small samples thus mostly stay at low.
    fun levelOf(treffer: Double, vergleich: Double, anzahl: Int): Stufe {
        if (anzahl < MIN_SIGNALE) return Stufe.ZU_WENIG
        val p = vergleich.coerceIn(0.05, 0.95)
        val fehler = sqrt(p * (1 - p) / anzahl)
        val d = treffer - vergleich
        return when {
            d >= 0.05 && d >= 2 * fehler -> Stufe.ERKENNBAR
            d <= -0.05 && d <= -2 * fehler -> Stufe.UMGEKEHRT
            else -> Stufe.GERING
        }
    }

    // Records of all indicators from daily candles (ascending); some series lack high and low, then the
    // closing price counts.
    fun allOf(kerzen: List<Candle>, arten: List<String>, h: Int = TAGE): Map<String, Bilanz> {
        val l = kerzen.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        val schluss = l.map { it.close }
        val hoch = l.map { if (it.high > 0 && it.high.isFinite()) maxOf(it.high, it.close) else it.close }
        val tief = l.map { if (it.low > 0 && it.low.isFinite()) minOf(it.low, it.close) else it.close }
        val umsatz = l.map { if (it.volume.isFinite() && it.volume > 0) it.volume else 0.0 }
        val tage = l.map { Math.floorDiv(it.t, 86_400_000L) }
        val eroeffnung = l.map { if (it.open > 0 && it.open.isFinite()) it.open else Double.NaN }
        return arten.mapNotNull { a -> balanceOf(a, schluss, hoch, tief, umsatz, tage, h, eroeffnung)?.let { a to it } }.toMap()
    }
}
