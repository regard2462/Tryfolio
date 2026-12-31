package app.tryfolio.engine

// [0.81] Metrics for lists (portfolio finder, stock finder) come from Yahoo's bulk query. If core figures are missing there,
// the same gap filling as on the security page (profile with calculation from the SEC financial statements) fills the empty fields; existing
// values stay. Pure calculation.
object KennzahlLuecken {
    // Fields of the bulk query that the filling can replace
    val KERN_FELDER = listOf("trailingPE", "priceToBook", "epsTrailingTwelveMonths")

    // At most this many securities per list are queried
    const val HOECHSTENS = 20

    // If at least two of the three core fields (or the whole value) are missing, the query is worthwhile
    fun gapIn(vorhanden: Map<String, Double>?): Boolean = (vorhanden?.let { m -> KERN_FELDER.count { it in m } } ?: 0) < 2

    // Existing fields plus the empty ones from the profile: P/E, P/B and EPS; the profile's dividend yield is in percent
    fun supplemented(vorhanden: Map<String, Double>?, kgv: Double, kbv: Double, eps: Double, dividendeProzent: Double): Map<String, Double> {
        val m = (vorhanden ?: emptyMap()).toMutableMap()
        if ("trailingPE" !in m && kgv.isFinite() && kgv > 0) m["trailingPE"] = kgv
        if ("priceToBook" !in m && kbv.isFinite() && kbv > 0) m["priceToBook"] = kbv
        if ("epsTrailingTwelveMonths" !in m && eps.isFinite() && eps != 0.0) m["epsTrailingTwelveMonths"] = eps
        if ("trailingAnnualDividendYield" !in m && dividendeProzent.isFinite() && dividendeProzent > 0) m["trailingAnnualDividendYield"] = dividendeProzent / 100.0
        return m
    }
}
