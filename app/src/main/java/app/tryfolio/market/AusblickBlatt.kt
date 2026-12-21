package app.tryfolio.market

// Selection of forecast sentences for the quarterly figures sheet: at most four are in the section, the rest is left to the sheet.
object AusblickBlatt {
    const val MAX_SAETZE = 4

    fun sichtbar(saetze: List<String>, max: Int = MAX_SAETZE): List<String> =
        saetze.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(max)
}
