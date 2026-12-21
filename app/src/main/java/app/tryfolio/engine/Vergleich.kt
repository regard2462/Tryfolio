package app.tryfolio.engine

// Small helpers for comparison tables and key statements of the section rows (strategy test, rotation).
object Vergleich {
    // Narrowest value column and padding to its left, in dp
    const val MIN_SPALTE_DP = 80f
    const val POLSTER_DP = 8f
    // Colour dot (8 dp) and spacing (4 dp) before the column name
    const val PUNKT_DP = 12f

    // Width of a value column from the widest value of the column (and thus never narrower than the header allows).
    fun spaltenBreite(breitesterWertDp: Float): Float = maxOf(MIN_SPALTE_DP, breitesterWertDp + POLSTER_DP)

    // Index of the largest existing value, null without values.
    fun bester(werte: List<Double?>): Int? {
        var best: Int? = null
        werte.forEachIndexed { i, v -> if (v != null && (best == null || v > werte[best!!]!!)) best = i }
        return best
    }

    // Each row of a comparison table needs a value per column; missing ones are filled with a dash.
    fun auffuellen(werte: List<String>, spalten: Int): List<String> =
        if (werte.size >= spalten) werte.take(spalten) else werte + List(spalten - werte.size) { "–" }
}
