package app.tryfolio.engine

import kotlin.math.abs

// Target weights for reallocation toward a diversification goal. Each function returns the share per position key
// (sum 1) and only includes positions with value > 0.
object Diversifizieren {

    // A position: key, current value, country allocation (alpha-2 to share, sum at most 1; empty if
    // unknown) and industry (null if unknown).
    class Wert(val key: String, val wert: Double, val land: Map<String, Double> = emptyMap(), val branche: String? = null)

    private fun validated(werte: List<Wert>) = werte.filter { it.wert > 0 && it.wert.isFinite() }

    private fun heute(werte: List<Wert>): Map<String, Double> {
        val summe = werte.sumOf { it.wert }
        return werte.associate { it.key to it.wert / summe }
    }

    // Every position the same amount.
    fun isSameAs(werte: List<Wert>): Map<String, Double> {
        val w = validated(werte)
        if (w.isEmpty()) return emptyMap()
        return w.associate { it.key to 1.0 / w.size }
    }

    // Every existing industry the same amount, within the industry in the current proportion. Positions without industry
    // together form their own group.
    fun sectorsOf(werte: List<Wert>): Map<String, Double> {
        val w = validated(werte)
        if (w.isEmpty()) return emptyMap()
        val gruppen = w.groupBy { it.branche ?: "" }
        val aus = HashMap<String, Double>()
        for ((_, g) in gruppen) {
            val summe = g.sumOf { it.wert }
            for (p in g) aus[p.key] = p.wert / summe / gruppen.size
        }
        return aus
    }

    // At most grenze (share, 0,10 = 10 %) per position: what lies above is capped and the rest distributed in the current
    // proportion to the others until none is above it any more. If the limit is not enough for 100 %
    // (positions times limit below 1), only equal distribution remains.
    fun cappedWeights(werte: List<Wert>, grenze: Double): Map<String, Double> {
        val w = validated(werte)
        if (w.isEmpty()) return emptyMap()
        if (!(grenze > 0) || grenze * w.size < 1.0 - 1e-9) return isSameAs(w)
        val a = DoubleArray(w.size) { w[it].wert }.let { v -> val s = v.sum(); DoubleArray(v.size) { v[it] / s } }
        val gekappt = BooleanArray(w.size)
        repeat(w.size + 1) {
            var ueber = 0.0
            var neu = false
            for (i in a.indices) if (!gekappt[i] && a[i] > grenze + 1e-12) { ueber += a[i] - grenze; a[i] = grenze; gekappt[i] = true; neu = true }
            if (!neu) return@repeat
            val frei = a.indices.filter { !gekappt[it] }
            if (frei.isEmpty()) return@repeat
            val summe = frei.sumOf { a[it] }
            for (i in frei) a[i] += if (summe > 0) ueber * a[i] / summe else ueber / frei.size
        }
        return w.indices.associate { w[it].key to a[it] }
    }

    // Countries by share of world GDP. bip: share per country (alpha-2). Only countries in which the portfolio has a position
    // count; their GDP shares are scaled to 100 %. Positions with several countries (funds) are weighted iteratively
    // so that the country shares of the portfolio approach the target shares. Positions without a country or only in
    // countries without a GDP value keep their current share. Null if no position can be assigned.
    fun countryGdpWeights(werte: List<Wert>, bip: Map<String, Double>): Map<String, Double>? {
        val w = validated(werte)
        if (w.isEmpty()) return null
        val heute = heute(w)
        // Country shares per position, restricted to countries with a GDP value and normalized to 1
        val verteilung = w.map { p ->
            val m = p.land.filter { (l, a) -> a > 0 && (bip[l] ?: 0.0) > 0 }
            val s = m.values.sum()
            if (s > 0) m.mapValues { it.value / s } else emptyMap()
        }
        val fest = w.indices.filter { verteilung[it].isEmpty() }
        val frei = w.indices.filter { verteilung[it].isNotEmpty() }
        if (frei.isEmpty()) return null
        val laender = frei.flatMap { verteilung[it].keys }.toSet()
        val bipSumme = laender.sumOf { bip.getValue(it) }
        val ziel = laender.associateWith { bip.getValue(it) / bipSumme }
        val festAnteil = fest.sumOf { heute.getValue(w[it].key) }
        val frei0 = frei.sumOf { w[it].wert }
        var g = DoubleArray(frei.size) { w[frei[it]].wert / frei0 }
        repeat(500) {
            val land = HashMap<String, Double>()
            for (j in frei.indices) for ((l, a) in verteilung[frei[j]]) land[l] = (land[l] ?: 0.0) + g[j] * a
            val faktor = laender.associateWith { l -> land[l]?.takeIf { it > 1e-12 }?.let { ziel.getValue(l) / it } ?: 1.0 }
            val neu = DoubleArray(g.size) { j -> g[j] * verteilung[frei[j]].entries.sumOf { (l, a) -> a * faktor.getValue(l) } }
            val s = neu.sum()
            if (!(s > 0)) return@repeat
            for (j in neu.indices) neu[j] /= s
            g = neu
        }
        val aus = HashMap<String, Double>()
        for (i in fest) aus[w[i].key] = heute.getValue(w[i].key)
        for (j in frei.indices) aus[w[frei[j]].key] = g[j] * (1.0 - festAnteil)
        return aus
    }

    // How far the country shares of the weights are from the target shares (half the sum of the absolute values, 0 to 1);
    // for tests and checking.
    fun countryDistance(werte: List<Wert>, gewichte: Map<String, Double>, bip: Map<String, Double>): Double {
        val land = HashMap<String, Double>()
        for (p in werte) {
            val g = gewichte[p.key] ?: continue
            for ((l, a) in p.land) if ((bip[l] ?: 0.0) > 0) land[l] = (land[l] ?: 0.0) + g * a
        }
        val s = land.values.sum()
        if (!(s > 0)) return 1.0
        val bs = land.keys.sumOf { bip.getValue(it) }
        return land.keys.sumOf { abs(land.getValue(it) / s - bip.getValue(it) / bs) } / 2.0
    }
}
