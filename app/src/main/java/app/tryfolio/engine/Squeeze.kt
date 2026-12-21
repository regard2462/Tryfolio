package app.tryfolio.engine

// Squeeze (0.78): the Bollinger bands (20, 2) lie within the Keltner channel (EMA 20 with 1.5 times ATR 20). The
// volatility is then unusually small. The signal fires at the first candle at which the bands leave the channel
// again, in the direction of momentum. Momentum: distance of the close from the midpoint of the Donchian middle and
// the average of the last n candles, smoothed as the end value of the regression line over n candles.
object Squeeze {

    const val ART = "squeeze"
    const val N = 20
    const val BB_K = 2.0
    const val KELTNER_K = 1.5

    // eng: bands inside the channel (null as long as values are missing). momentum per candle (null at the start).
    class Reihe(val eng: List<Boolean?>, val momentum: List<Double?>)

    // Exit from the tight phase at candle index, auf: momentum above zero.
    data class Signal(val index: Int, val auf: Boolean)

    fun calculateIt(hoch: List<Double>, tief: List<Double>, schluss: List<Double>, n: Int = N): Reihe {
        val bb = Indikatoren.bollinger(schluss, n, BB_K)
        val kc = Indikatoren.keltner(hoch, tief, schluss, n, KELTNER_K, n)
        val eng = schluss.indices.map { i ->
            val bo = bb.oben[i]; val bu = bb.unten[i]; val ko = kc.oben[i]; val ku = kc.unten[i]
            if (bo == null || bu == null || ko == null || ku == null) null else bo < ko && bu > ku
        }
        val mitte = Indikatoren.sma(schluss, n)
        val abstand = schluss.indices.map { i ->
            val m = mitte[i]
            if (m == null) null else {
                val oben = (i - n + 1..i).maxOf { hoch[it] }
                val unten = (i - n + 1..i).minOf { tief[it] }
                schluss[i] - ((oben + unten) / 2 + m) / 2
            }
        }
        // End value of the regression line over the last n distances
        val xm = (n - 1) / 2.0
        val sxx = (0 until n).sumOf { (it - xm) * (it - xm) }
        val momentum = schluss.indices.map { i ->
            if (i < n - 1 || abstand[i - n + 1] == null) null else {
                var ym = 0.0
                for (j in 0 until n) ym += abstand[i - n + 1 + j]!!
                ym /= n
                var sxy = 0.0
                for (j in 0 until n) sxy += (j - xm) * (abstand[i - n + 1 + j]!! - ym)
                ym + (if (sxx > 0) sxy / sxx else 0.0) * (n - 1 - xm)
            }
        }
        return Reihe(eng, momentum)
    }

    // All exits: previous candle tight, this one no longer; without momentum or with momentum zero no signal.
    fun signalsOf(r: Reihe): List<Signal> {
        val aus = ArrayList<Signal>()
        for (i in 1 until r.eng.size) {
            if (r.eng[i - 1] == true && r.eng[i] == false) {
                val m = r.momentum[i] ?: continue
                if (m != 0.0) aus += Signal(i, m > 0)
            }
        }
        return aus
    }

    // How many candles an exit may lie back and still count as a signal.
    const val FENSTER = 10

    // Interpretation of the last candle: „eng“ (stufe 0, wert = candles in the tight phase), „auf“ or „ab“ after an exit
    // in the last FENSTER candles (stufe 1 or -1, wert = candles since the exit), otherwise „offen“ (stufe 0, wert =
    // momentum). Null as long as the series is too short.
    fun patternReading(r: Reihe): Indikatoren.Deutung? {
        val ende = r.eng.size - 1
        val jetzt = r.eng.lastOrNull() ?: return null
        val m = r.momentum.lastOrNull() ?: return null
        if (jetzt) {
            var seit = 0
            while (ende - seit >= 0 && r.eng[ende - seit] == true) seit++
            return Indikatoren.Deutung(ART, 0, "eng", seit.toDouble())
        }
        val s = signalsOf(r).lastOrNull()?.takeIf { ende - it.index < FENSTER }
            ?: return Indikatoren.Deutung(ART, 0, "offen", m)
        return Indikatoren.Deutung(ART, if (s.auf) 1 else -1, if (s.auf) "auf" else "ab", (ende - s.index).toDouble())
    }

    // Lines for the extended chart: momentum as bars and a dot on the zero line per candle of the tight phase.
    fun pointsOf(r: Reihe): List<Double?> = r.eng.map { if (it == true) 0.0 else null }
}
