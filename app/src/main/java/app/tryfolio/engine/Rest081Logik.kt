package app.tryfolio.engine

// Small logic of the last corrections from the user test (0.81, leftovers from rounds 3 and 4); the UI only calls it.
object Rest081Logik {

    // Cryptocurrencies run as "BTC-EUR", their prices are in the display currency: the ticker names only the currency ("BTC").
    fun anzeigeKuerzel(symbol: String, krypto: Boolean): String =
        if (krypto && symbol.contains('-')) symbol.substringBefore('-').ifBlank { symbol } else symbol

    // Short name at points in charts: crypto tickers without counter currency, currency pairs and other IDs with "=" or "-"
    // as name, otherwise the symbol without exchange suffix.
    fun grafikKuerzel(symbol: String, name: String, krypto: Boolean, devise: Boolean): String = when {
        krypto -> anzeigeKuerzel(symbol, true)
        devise -> name.ifBlank { symbol }
        else -> symbol.substringBefore('.').ifBlank { symbol }
    }

    // Below this percentage it says "unter 0,01 %" instead of a number rounded to 0,00.
    const val ANTEIL_KLEIN = 0.01

    fun anteilKlein(prozent: Double): Boolean = prozent < ANTEIL_KLEIN

    // Share of the fixed fee in the trade value in percent; null without a trade value.
    fun gebuehrAnteil(gebuehr: Double, gegenwert: Double): Double? =
        if (gegenwert.isFinite() && gegenwert > 0 && gebuehr.isFinite() && gebuehr >= 0) gebuehr / gegenwert * 100.0 else null

    // Rotation: with as many slots as securities and without absolute momentum every security stays in the portfolio; the difference to
    // buy and hold is then only the monthly rebalancing of the weights.
    fun rotationBleibtAlles(plaetze: Int, werte: Int, absolut: Boolean): Boolean = !absolut && werte > 0 && plaetze >= werte

    // Signed number for percentage points ("+4,4"); the caller formats the amount.
    fun vorzeichen(v: Double, nachkommastellen: Int): String {
        val f = Math.pow(10.0, nachkommastellen.toDouble())
        val null_ = Math.round(Math.abs(v) * f) == 0L
        return if (null_) "" else if (v > 0) "+" else "−"
    }

    // Names of the positions that did not enter the calculation (price series too short), in the order of selection.
    fun fehlende(alle: List<Pair<String, String>>, dabei: List<Pair<String, String>>): List<String> {
        val da = dabei.map { it.first }.toSet()
        return alle.filter { it.first !in da }.map { it.second }
    }
}
