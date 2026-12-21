package app.tryfolio.engine

// Small calculations of the corrections after the fourth test round (0.81), without network and UI.
object Runde4Logik {

    // Line below the price: trading hours and marking "Live" or "verzoegert" (delayed), separated by a dot. Without trading hours (crypto
    // trades around the clock) the marking stands alone, never with a leading separator dot.
    fun withLiveLabel(zeiten: String, kennzeichnung: String): String =
        listOf(zeiten, kennzeichnung).filter { it.isNotBlank() }.joinToString("  ")

    // Price in pence (GBX, GBp) as pounds; everything else stays as it is.
    fun poundCurrency(kurs: Double, waehrung: String): Pair<Double, String> =
        if (waehrung == "GBX" || waehrung == "GBp") kurs / 100.0 to "GBP" else kurs to waehrung

    // Percentages of a set of shares that add up to exactly 100 (largest remainder rounding). Integers, in the
    // order of the input; empty input or zero sum gives all zeros.
    fun rebaseTo100(anteile: List<Double>): List<Int> {
        val summe = anteile.sumOf { it.coerceAtLeast(0.0) }
        if (anteile.isEmpty() || !(summe > 0.0)) return anteile.map { 0 }
        val roh = anteile.map { it.coerceAtLeast(0.0) / summe * 100.0 }
        val unten = roh.map { Math.floor(it).toInt() }.toMutableList()
        var rest = 100 - unten.sum()
        val reihenfolge = roh.indices.sortedByDescending { roh[it] - unten[it] }
        var i = 0
        while (rest > 0 && reihenfolge.isNotEmpty()) {
            unten[reihenfolge[i % reihenfolge.size]]++
            rest--
            i++
        }
        return unten
    }
}
