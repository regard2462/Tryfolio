package app.tryfolio.engine

// ETF look-through (since 5.91): what is inside an ETF (largest positions, industries, stocks/bonds/cash) and how
// much of the portfolio is in a single company across all ETFs together and directly. Yahoo only names the ten
// largest positions of a fund; the rest stays unknown, so the sums are lower bounds.
object Durchschau {
    // anteil as a share of the fund (0,058 = 5.8 %).
    data class Position(val symbol: String, val name: String, val anteil: Double)

    data class Bestand(
        val positionen: List<Position>,
        // Yahoo sector name (as in Sectors.kt, e.g. „Technology“) and share.
        val branchen: List<Pair<String, Double>>,
        val aktien: Double,
        val anleihen: Double,
        val bar: Double,
        // Ongoing costs (TER) in percent per year, since 5.94; null if not stated
        val ter: Double? = null,
    )

    // Yahoo keys of the sector weights to the names the app uses otherwise.
    private val SEKTOREN = mapOf(
        "realestate" to "Real Estate", "consumer_cyclical" to "Consumer Cyclical", "basic_materials" to "Basic Materials",
        "consumer_defensive" to "Consumer Defensive", "technology" to "Technology", "communication_services" to "Communication Services",
        "financial_services" to "Financial Services", "utilities" to "Utilities", "industrials" to "Industrials",
        "energy" to "Energy", "healthcare" to "Healthcare",
    )

    fun sectorBubble(schluessel: String): String = SEKTOREN[schluessel] ?: schluessel

    // How much of the portfolio is in a company: held directly and via ETFs (weight of the ETF times share of the company
    // in the ETF).
    data class Wirkung(val symbol: String, val name: String, val direkt: Double, val ueberEtfs: Double, val etfs: List<String>) {
        val gesamt: Double get() = direkt + ueberEtfs
    }

    // gewichte: share of each position in the portfolio (symbol to share, sum 1). bestaende: known ETF holdings.
    // namen: display names of held securities. Only companies that are in at least one ETF; largest first.
    fun lookThroughImpact(gewichte: Map<String, Double>, bestaende: Map<String, Bestand>, namen: Map<String, String> = emptyMap()): List<Wirkung> {
        val ueber = HashMap<String, Double>()
        val quellen = HashMap<String, MutableList<String>>()
        val name = HashMap<String, String>()
        for ((etf, b) in bestaende) {
            val g = gewichte[etf] ?: continue
            for (p in b.positionen) {
                val s = isSameAs(p.symbol)
                ueber[s] = (ueber[s] ?: 0.0) + g * p.anteil
                quellen.getOrPut(s) { mutableListOf() }.add(etf)
                name.putIfAbsent(s, p.name)
            }
        }
        val direkt = gewichte.entries.groupBy({ isSameAs(it.key) }, { it.value }).mapValues { it.value.sum() }
        return ueber.map { (s, u) -> Wirkung(s, name[s] ?: namen[s] ?: s, direkt[s] ?: 0.0, u, quellen[s].orEmpty()) }
            .sortedByDescending { it.gesamt }
    }

    // Ticker without exchange suffix, so that e.g. SAP.DE in the portfolio and SAP in the ETF coincide. German tickers for
    // US securities (APC.DE for Apple) do not match.
    fun isSameAs(symbol: String): String = symbol.uppercase().substringBefore('.')
}
