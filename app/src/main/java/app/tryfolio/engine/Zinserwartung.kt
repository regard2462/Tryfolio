package app.tryfolio.engine

// Rate expectation for the USA (since 5.92) from the 30-day Fed funds futures of the CME, as Yahoo shows them. A contract
// settles on the average overnight rate (Fed funds) of its month; 100 minus price is thus the rate
// the market expects for that month. Computed without term premium, therefore only an approximation.
object Zinserwartung {

    // Month code letters of the futures exchanges, January to December.
    private const val MONATE = "FGHJKMNQUVXZ"

    data class Kontrakt(val jahr: Int, val monat: Int, val symbol: String)

    // Tickers at Yahoo for the current and following months, for example ZQZ26.CBT for December 2026.
    fun futuresContracts(jahr: Int, monat: Int, anzahl: Int = 14): List<Kontrakt> = (0 until anzahl).map { i ->
        val m0 = monat - 1 + i
        val j = jahr + m0 / 12
        val m = m0 % 12 + 1
        Kontrakt(j, m, "ZQ" + MONATE[m - 1] + (j % 100).toString().padStart(2, '0') + ".CBT")
    }

    data class Monat(val jahr: Int, val monat: Int, val zins: Double)

    // Expected rate per month from the prices; prices outside 80 to 100 count as errors.
    fun pathFor(kontrakte: List<Kontrakt>, kurse: Map<String, Double>): List<Monat> = kontrakte.mapNotNull { k ->
        kurse[k.symbol]?.takeIf { it.isFinite() && it in 80.0..100.0 }?.let { Monat(k.jahr, k.monat, 100 - it) }
    }

    // heute: rate of the first known month; plus the expected rate after three, six and twelve months (null if
    // the contract is missing) and the number of quarter-point steps until twelve months from now (negative: cuts).
    data class Erwartung(val heute: Monat, val in3: Monat?, val in6: Monat?, val in12: Monat?, val schritte: Double?, val pfad: List<Monat>)

    fun expectationOf(pfad: List<Monat>): Erwartung? {
        val erster = pfad.firstOrNull() ?: return null
        if (pfad.size < 2) return null
        fun nach(n: Int): Monat? {
            val ziel = erster.jahr * 12 + erster.monat - 1 + n
            return pfad.firstOrNull { it.jahr * 12 + it.monat - 1 == ziel }
        }
        val in12 = nach(12) ?: nach(11)
        return Erwartung(erster, nach(3), nach(6), in12, in12?.let { (it.zins - erster.zins) / 0.25 }, pfad)
    }
}
