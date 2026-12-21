package app.tryfolio.engine

// Round 13, part b: figures that contradict each other, and remainder of the retests. Pure calculation, testable without network.
object Runde13b {

    // EPS of the last twelve months against the expected one (1605): if it is more than 2.4 times above the expectation and
    // gives a P/E under 5, the source's figure is not reliable (denomination, one-off item, wrong share count). P/E,
    // price-to-book and EPS then stay empty instead of showing a value such as P/E 3.
    fun trailingUnbrauchbar(epsLetzte: Double?, epsErwartet: Double?, kgv: Double?): Boolean {
        val l = epsLetzte ?: return false
        val e = epsErwartet ?: return false
        val k = kgv ?: return false
        return l.isFinite() && e.isFinite() && k.isFinite() && l > 0.0 && e > 0.0 && k > 0.0 && k < 5.0 && l >= e * 2.4
    }

    // Bulk metrics of a security without the unusable fields. A dividend above the expected EPS is thrown out
    // too if the earnings of the last twelve months are already unusable (otherwise the security would be at the very top of the dividend sorting).
    fun kennzahlenBereinigt(k: Map<String, Double>): Map<String, Double> {
        if (!trailingUnbrauchbar(k["epsTrailingTwelveMonths"], k["epsForward"], k["trailingPE"])) return k
        val m = k.toMutableMap()
        for (f in listOf("trailingPE", "priceToBook", "epsTrailingTwelveMonths", "bookValue")) m.remove(f)
        val rate = k["trailingAnnualDividendRate"]
        val erwartet = k["epsForward"]
        if (rate != null && erwartet != null && rate > erwartet) m.remove("trailingAnnualDividendYield")
        return m
    }

    // Factor decomposition not reliable (1520): the model explains less than a quarter of the volatility, a loading is above 3
    // (the USA values are between -1 and +1) or a range is wider than 6 units. Then the page shows no figures.
    fun faktorUnbrauchbar(r2: Double, ladungen: List<Double>, breiten: List<Double>): Boolean =
        !r2.isFinite() || r2 < 0.25 || ladungen.any { !it.isFinite() || kotlin.math.abs(it) > 3.0 } || breiten.any { !it.isFinite() || it > 6.0 }

    // Value of today's mix, calculated back (1501): share count per position from its value today and the last price,
    // held over the whole period. A day counts if at least half of the positions have a price there (crypto alone on the
    // weekend does not make a trading day); if a price is missing, the last one before applies. Start: the latest first price.
    fun mischungReihe(reihen: List<List<Pair<Long, Double>>>, werte: List<Double>, von: Long): List<Pair<Long, Double>> {
        class Teil(val t: LongArray, val kurs: DoubleArray, val stueck: Double)
        val teile = reihen.indices.mapNotNull { i ->
            // per day the last price (exchanges close at different times)
            val s = reihen[i].filter { it.second.isFinite() && it.second > 0.0 }.sortedBy { it.first }
                .groupBy { Math.floorDiv(it.first, 86_400_000L) }.map { (d, l) -> d to l.last().second }.sortedBy { it.first }
            val wert = werte.getOrNull(i) ?: return@mapNotNull null
            if (s.isEmpty() || !(wert > 0.0)) null
            else Teil(LongArray(s.size) { s[it].first }, DoubleArray(s.size) { s[it].second }, wert / s.last().second)
        }
        if (teile.size < 2) return emptyList()
        val start = maxOf(Math.floorDiv(von, 86_400_000L), teile.maxOf { it.t.first() })
        val zaehler = HashMap<Long, Int>()
        for (t in teile) for (x in t.t) if (x >= start) zaehler[x] = (zaehler[x] ?: 0) + 1
        val noetig = (teile.size + 1) / 2
        val tage = zaehler.filter { it.value >= noetig }.keys.sorted()
        fun kursAm(t: Teil, x: Long): Double {
            val i = java.util.Arrays.binarySearch(t.t, x).let { if (it >= 0) it else (-it - 2).coerceAtLeast(0) }
            return t.kurs[i]
        }
        return tage.map { x -> (x * 86_400_000L) to teile.sumOf { it.stueck * kursAm(it, x) } }
    }
}
