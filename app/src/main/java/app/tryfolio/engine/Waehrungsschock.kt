package app.tryfolio.engine

// [0.73] Currency shock in the crash test: the home currency rises or falls by schock against every other currency.
// Only the conversion is calculated: a security in foreign currency stays the same there and in home currency is
// worth 1 / (1 + schock) times as much. The reaction of the companies (foreign revenues, prices) is not part of it.
object Waehrungsschock {

    // Pence, US cent, Agorot and cent as in ExchangeRates as pound, dollar, shekel and rand.
    fun code(waehrung: String): String = when (waehrung) {
        "GBp", "GBX" -> "GBP"
        "USd", "USX" -> "USD"
        "ILA" -> "ILS"
        "ZAc", "ZAC" -> "ZAR"
        else -> waehrung
    }

    // Shares of a lot per currency (sum 1). Funds with country breakdown etf are resolved by the currency of their countries
    // (DepotStreuung.waehrungen), everything else counts in its trading currency.
    fun distributionOf(symbol: String, handel: String, etf: (String) -> Map<String, Double>?): Map<String, Double> {
        val roh = DepotStreuung.currencyShares(listOf(Triple(symbol, 1.0, code(handel))), etf)
        val summe = roh.values.sum()
        return if (summe > 0.0) roh.mapValues { it.value / summe } else mapOf(code(handel) to 1.0)
    }

    // Share of a breakdown outside the home currency.
    fun foreignShare(verteilung: Map<String, Double>, heim: String): Double {
        val summe = verteilung.values.sum()
        if (summe <= 0.0) return 0.0
        val h = code(heim)
        return verteilung.filterKeys { it != h }.values.sum() / summe
    }

    // Change of the value of a foreign currency share in home currency (fraction): if the home currency rises by 10 %
    // (schock 0.1), a value in foreign currency is worth 9.09 % less; with schock -0.1 it is worth 11.11 % more.
    fun conversionFactor(schock: Double): Double = 1.0 / (1.0 + schock.coerceAtLeast(-0.95)) - 1.0

    // Result per lot (movement, share) and the share of foreign currency in the total value.
    class Ergebnis(val bewegung: List<Double>, val fremdanteil: Double)

    // werte: value per lot; verteilungen: currency shares per lot (as verteilung).
    fun calculateIt(werte: List<Double>, verteilungen: List<Map<String, Double>>, heim: String, schock: Double): Ergebnis {
        require(werte.size == verteilungen.size)
        val u = conversionFactor(schock)
        val anteile = verteilungen.map { foreignShare(it, heim) }
        val summe = werte.sumOf { it.coerceAtLeast(0.0) }
        val fremd = if (summe > 0.0) werte.indices.sumOf { werte[it].coerceAtLeast(0.0) * anteile[it] } / summe else 0.0
        return Ergebnis(anteile.map { it * u }, fremd)
    }
}
