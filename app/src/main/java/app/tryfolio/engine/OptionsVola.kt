package app.tryfolio.engine

import app.tryfolio.engine.Optionsanalyse.Kontrakt
import kotlin.math.abs
import kotlin.math.sqrt

// Volatility card (0.76): IV30 interpolated from the expiries, realized volatility of the last 30 days,
// put premium at 25 delta and term structure of at-the-money volatility.
object OptionsVola {

    data class Punkt(val tage: Int, val iv: Double)

    data class Ergebnis(
        val iv30: Double?,
        val rv30: Double?,
        val putAufschlag: Double?,
        val struktur: List<Punkt>,
    ) {
        val verhaeltnis: Double? get() = if (iv30 != null && rv30 != null && rv30 > 0) iv30 / rv30 else null
    }

    private const val TAG_S = 86_400L
    private const val IV_MIN = 0.01
    private const val IV_MAX = 5.0

    private fun validated(k: Kontrakt) = k.iv in IV_MIN..IV_MAX && (k.geld > 0 || k.offen > 0)

    // At-the-money volatility: mean of call and put at the strike closest to the price.
    fun atmImpliedVolatility(am: List<Kontrakt>, kurs: Double): Double? {
        val s = am.filter { validated(it) }.map { it.strike }.distinct().minByOrNull { abs(it - kurs) } ?: return null
        return am.filter { it.strike == s && validated(it) }.map { it.iv }.average()
    }

    fun structureData(kurs: Double, kontrakte: List<Kontrakt>, jetztS: Long): List<Pair<Long, Punkt>> =
        kontrakte.map { it.verfall }.distinct().sorted().mapNotNull { v ->
            val tage = ((v - jetztS) / TAG_S).toInt()
            if (tage < 2) return@mapNotNull null
            atmImpliedVolatility(kontrakte.filter { it.verfall == v }, kurs)?.let { v to Punkt(tage, it) }
        }

    // Linear in total variance (iv^2 x days) between the two expiries around 30 days. If all expiries lie on
    // one side, the nearest applies only if it is at most 15 days from 30.
    fun iv30(s: List<Punkt>): Double? {
        if (s.isEmpty()) return null
        val unter = s.filter { it.tage <= 30 }.maxByOrNull { it.tage }
        val ueber = s.filter { it.tage >= 30 }.minByOrNull { it.tage }
        if (unter != null && ueber != null) {
            if (unter.tage == ueber.tage) return unter.iv
            val wa = unter.iv * unter.iv * unter.tage
            val wb = ueber.iv * ueber.iv * ueber.tage
            val w = wa + (wb - wa) * (30 - unter.tage).toDouble() / (ueber.tage - unter.tage)
            return sqrt(w / 30.0)
        }
        val n = s.minByOrNull { abs(it.tage - 30) } ?: return null
        return n.iv.takeIf { abs(n.tage - 30) <= 15 }
    }

    // Realized volatility of the last 30 trading days (31 closing prices), annualized.
    fun realizedVolatility(schluesse: List<Double>): Double? {
        if (schluesse.size < 31) return null
        return Pricing.historicalVol(schluesse.takeLast(31), Double.NaN, 252.0).takeIf { it.isFinite() }
    }

    // IV of the put at delta -0.25 minus at-the-money IV, at the expiry around 30 days. The delta comes from Black-Scholes with the
    // volatility of the respective put; the value only arises between two puts that bracket -0.25.
    fun putPremium(kurs: Double, am: List<Kontrakt>, atm: Double, tage: Int): Double? {
        val t = tage / 365.0
        val punkte = am.filter { !it.call && validated(it) && it.strike < kurs * 1.02 }.map { k ->
            Pricing.blackScholes(kurs, k.strike, t, k.iv, false).delta to k.iv
        }.sortedBy { it.first }
        val a = punkte.lastOrNull { it.first <= -0.25 } ?: return null
        val b = punkte.firstOrNull { it.first >= -0.25 } ?: return null
        val iv = if (b.first == a.first) a.second else a.second + (b.second - a.second) * (-0.25 - a.first) / (b.first - a.first)
        return iv - atm
    }

    fun calculate(kurs: Double, kontrakte: List<Kontrakt>, schluesse: List<Double>, jetztS: Long): Ergebnis? {
        if (kurs <= 0) return null
        val mit = structureData(kurs, kontrakte, jetztS)
        val punkte = mit.map { it.second }
        val iv30 = iv30(punkte)
        val rv = realizedVolatility(schluesse)
        if (iv30 == null && rv == null) return null
        val naechster = mit.minByOrNull { abs(it.second.tage - 30) }
        val aufschlag = naechster?.let { (v, p) ->
            if (abs(p.tage - 30) > 20) null else putPremium(kurs, kontrakte.filter { it.verfall == v }, p.iv, p.tage)
        }
        return Ergebnis(iv30, rv, aufschlag, punkte)
    }
}

// Daily values of the 30-day volatility per symbol, stored locally: "day:value" separated by spaces, day as
// day number since 1970, value in per mille. At most 400 days; from 20 days there are rank and percentile.
object IvHistorie {
    const val MAX = 400
    const val MIN_TAGE = 20
    private const val FENSTER = 252

    data class Lage(val tage: Int, val seit: Int, val rang: Double?, val perzentil: Double?)

    fun readFrom(text: String?): List<Pair<Int, Double>> =
        text.orEmpty().split(' ').mapNotNull { z ->
            val i = z.indexOf(':')
            if (i <= 0) return@mapNotNull null
            val tag = z.substring(0, i).toIntOrNull() ?: return@mapNotNull null
            val v = z.substring(i + 1).toIntOrNull() ?: return@mapNotNull null
            tag to v / 1000.0
        }.sortedBy { it.first }

    fun writeOut(l: List<Pair<Int, Double>>): String =
        l.joinToString(" ") { "${it.first}:${Math.round(it.second * 1000)}" }

    // Replaces the value of the same day and keeps only the last MAX days.
    fun rememberIt(text: String?, tag: Int, iv: Double): String {
        val neu = readFrom(text).filter { it.first != tag } + (tag to iv)
        return writeOut(neu.sortedBy { it.first }.takeLast(MAX))
    }

    // Position of the value in the window of the last 252 stored days; rank and percentile only from MIN_TAGE days.
    fun situationOf(l: List<Pair<Int, Double>>, iv: Double): Lage? {
        if (l.isEmpty()) return null
        val f = l.takeLast(FENSTER).map { it.second }
        if (f.size < MIN_TAGE) return Lage(f.size, l.first().first, null, null)
        val lo = f.min()
        val hi = f.max()
        val rang = if (hi > lo) ((iv - lo) / (hi - lo)).coerceIn(0.0, 1.0) else 0.5
        val perz = f.count { it < iv }.toDouble() / f.size
        return Lage(f.size, l.first().first, rang, perz)
    }
}
