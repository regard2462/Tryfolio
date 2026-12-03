package app.tryfolio.engine

// Reihenfolge der Indizes in der Auswahl der Heatmap: die Indizes des gewaehlten Landes zuerst (USA: S&P 500, Nasdaq 100,
// Dow Jones; Deutschland: DAX, MDAX, TecDAX, SDAX), dahinter die uebrigen in der bisherigen Reihenfolge. Die Auswahl
// haengt damit am Land, nicht an der Sprache.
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

    // Laender mit dem Euro: ihr Leitindex ist auch der Euro Stoxx 50.
    private val EURO = setOf("DE", "FR", "NL", "ES", "IT", "AT", "FI", "BE", "IE", "PT", "LU", "GR")

    fun ordnen(indizes: List<String>, land: String): List<String> {
        val vorn = HEIMAT[land].orEmpty() + if (land in EURO) listOf("ESTX50") else emptyList()
        return indizes.filter { it in vorn }.sortedBy { vorn.indexOf(it) } + indizes.filter { it !in vorn }
    }
}
