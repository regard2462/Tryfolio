package app.tryfolio.engine

// Credit spreads by rating class (0.88): ICE BofA option-adjusted spreads (OAS) via FRED, one series per class.
// They appear as rows in the expanded high-yield spread of the early warning. FRED forbids storing, the fetch
// stays in memory as with the other FRED series; the source is in the appendix (FredRegeln.zitat).
object KreditSpreads {

    const val AAA = "BAMLC0A1CAAA"
    const val BBB = "BAMLC0A4CBBB"
    const val HOCHZINS = "BAMLH0A0HYM2"
    const val CCC = "BAMLH0A3HYC"

    // Key of the row with the series, in the order of display (best credit quality first)
    val KLASSEN = listOf("aaa" to AAA, "bbb" to BBB, "hy" to HOCHZINS, "ccc" to CCC)

    // Series fetched in addition to the high-yield spread
    val ZUSATZ = KLASSEN.filter { it.second != HOCHZINS }

    fun addressFrom(id: String, von: java.time.LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$id&cosd=$von"

    // Latest value of a series (time in ms, spread in percentage points); null without a value
    fun lastValueOf(reihe: List<Pair<Long, Double>>): Double? = reihe.lastOrNull()?.second?.takeIf { it.isFinite() && it >= 0.0 }

    // Rows for the signal: class and spread, the high-yield value comes from the signal itself. Empty if no
    // additional series arrived (then there would be only a single row).
    fun linesFor(hochzins: Double, zusatz: Map<String, Double>): List<Pair<String, Double>> {
        if (zusatz.isEmpty()) return emptyList()
        return KLASSEN.mapNotNull { (k, id) -> (if (id == HOCHZINS) hochzins else zusatz[id])?.let { k to it } }
    }
}
