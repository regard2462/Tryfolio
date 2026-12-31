package app.tryfolio.engine

// FRED (Federal Reserve Bank of St. Louis): the terms forbid storing and caching the data and
// require source attribution. Fetches from FRED and ALFRED therefore stay in memory only for the duration of the open
// view; here are the detection of such addresses and the citation per series.
object FredRegeln {
    const val SEITE = "https://fred.stlouisfed.org"
    const val ANBIETER = "Federal Reserve Bank of St. Louis"

    fun seriesPage(id: String) = "$SEITE/series/$id"

    // true for addresses of FRED, ALFRED and the FRED API
    fun isFred(url: String): Boolean {
        val u = url.lowercase()
        return listOf("fred.stlouisfed.org", "alfred.stlouisfed.org", "api.stlouisfed.org").any { u.startsWith("https://$it/") || u.startsWith("http://$it/") }
    }

    // ID of the first series of a FRED address (fredgraph.csv?id=..., series/...); null without a series
    fun seriesIdFromUrl(url: String): String? {
        Regex("[?&]id=([A-Za-z0-9_]+)").find(url)?.let { return it.groupValues[1] }
        return Regex("/series/([A-Za-z0-9_]+)").find(url)?.groupValues?.get(1)
    }

    private val FED = "Board of Governors of the Federal Reserve System (US)"
    private val OECD = "Organisation for Economic Co-operation and Development"

    // owners of the series, where known; otherwise only the ID is in the citation
    private val EIGENTUEMER = mapOf(
        "STLFSI4" to ANBIETER,
        "T10Y3M" to ANBIETER,
        "T10YIE" to ANBIETER,
        "SAHMREALTIME" to ANBIETER,
        "BAMLH0A0HYM2" to "ICE Data Indices, LLC",
        "BAMLC0A1CAAA" to "ICE Data Indices, LLC",
        "BAMLC0A4CBBB" to "ICE Data Indices, LLC",
        "BAMLH0A3HYC" to "ICE Data Indices, LLC",
        "UMCSENT" to "University of Michigan",
        "ICSA" to "U.S. Employment and Training Administration",
        "GDP" to "U.S. Bureau of Economic Analysis",
        "GDPNOW" to "Federal Reserve Bank of Atlanta",
        "CPIAUCNS" to "U.S. Bureau of Labor Statistics",
        "CPIAUCSL" to "U.S. Bureau of Labor Statistics",
        "DFF" to FED, "DGS10" to FED, "DGS1" to FED, "DFII10" to FED, "IPG3344S" to FED,
        "BOGZ1FL663067003Q" to FED,
        "TSIFRGHT" to "U.S. Bureau of Transportation Statistics",
        // cycles (0.88)
        "FEDFUNDS" to FED, "GS10" to FED, "DTWEXBGS" to FED, "TCU" to FED, "DRTSCILM" to FED,
        "HOUST" to "U.S. Census Bureau and U.S. Department of Housing and Urban Development",
        "PERMIT" to "U.S. Census Bureau and U.S. Department of Housing and Urban Development",
        "ISRATIO" to "U.S. Census Bureau", "RETAILIRSA" to "U.S. Census Bureau", "NEWORDER" to "U.S. Census Bureau", "ADEFNO" to "U.S. Census Bureau",
        "PCEPILFE" to "U.S. Bureau of Economic Analysis",
        "PALLFNFINDEXM" to "International Monetary Fund",
        "MCOILWTICO" to "U.S. Energy Information Administration",
    )

    fun seriesOwner(id: String): String? =
        EIGENTUEMER[id] ?: OECD.takeIf { Regex("IRLTLT01[A-Z]{2}M156N|[A-Z]{3}LOLITOAASTSAM").matches(id) }

    // „<Eigentuemer>, <Reihe>, retrieved from FRED, Federal Reserve Bank of St. Louis“ (deutsch: „abgerufen ueber FRED“)
    fun seriesCitation(id: String, deutsch: Boolean): String =
        (seriesOwner(id)?.let { "$it, " } ?: "") + id + ", " + (if (deutsch) "abgerufen über FRED" else "retrieved from FRED") + ", " + ANBIETER
}
