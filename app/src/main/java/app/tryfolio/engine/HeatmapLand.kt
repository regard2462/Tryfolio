package app.tryfolio.engine

// Order of the indices in the heatmap selection: the indices of the selected country first (USA: S&P 500, Nasdaq 100,
// Dow Jones; Germany: DAX, MDAX, TecDAX, SDAX), after them the others in the previous order. The selection
// thus depends on the country, not on the language.
object HeatmapLand {

    private val HEIMAT = mapOf(
        "US" to listOf("SP500", "NDX", "DJIA"),
        "DE" to listOf("DAX", "MDAX", "TECDAX", "SDAX"),
        "GB" to listOf("FTSE100"),
        "FR" to listOf("CAC40"),
        "CH" to listOf("SMI"),
        "NL" to listOf("AEX"),
        "ES" to listOf("IBEX35"),
        "IT" to listOf("FTSEMIB"),
        "AT" to listOf("ATX"),
        "SE" to listOf("OMXS30"),
        "DK" to listOf("OMXC25"),
        "FI" to listOf("OMXH25"),
        "NO" to listOf("OBX"),
        "JP" to listOf("NIKKEI225"),
    )

    // Countries with the euro: the Euro Stoxx 50 is also their leading index.
    private val EURO = setOf("DE", "FR", "NL", "ES", "IT", "AT", "FI", "BE", "IE", "PT", "LU", "GR")

    fun putInOrder(indizes: List<String>, land: String): List<String> {
        val vorn = HEIMAT[land].orEmpty() + if (land in EURO) listOf("ESTX50") else emptyList()
        return indizes.filter { it in vorn }.sortedBy { vorn.indexOf(it) } + indizes.filter { it !in vorn }
    }
}
