package app.tryfolio.engine

import app.tryfolio.market.Quartalszahlen

// [0812, item 12 of the additional list] Selection in the quarterly calendar: well-known (previous choice), S&P 500, Nasdaq-100, watchlist
// or all. The members of the indices are in the shipped lists (indizes/*.json), the current ones are the sections without
// an end. The choice stays saved in the settings (empty = well-known or all according to the previous switch).
object QuartalAuswahl {

    const val SP500 = "SP500"
    const val NDX100 = "NDX100"
    const val MERKLISTE = "MERKLISTE"

    // Make tickers comparable: capitals, period like hyphen (BRK.B and BRK-B)
    fun norm(symbol: String): String = symbol.trim().uppercase().replace('.', '-')

    // Current members of a list in the format of the files indizes/*.json; empty for unreadable text
    fun todaysTickers(text: String?): Set<String> =
        text?.let { FinderRueckblick.parseMembers(it) }?.abschnitte?.filter { it.bis == null }?.map { norm(it.kuerzel) }?.toSet().orEmpty()

    // Events of a day according to the choice, in the usual order (by time, own first, largest first)
    fun showIt(
        gesamt: List<Quartalszahlen.Termin>, wahl: String, alle: Boolean, sp500: Set<String>, ndx100: Set<String>, merkliste: Set<String>,
    ): List<Quartalszahlen.Termin> = when (wahl) {
        SP500 -> Quartalszahlen.putInOrder(gesamt.filter { norm(it.symbol) in sp500 })
        NDX100 -> Quartalszahlen.putInOrder(gesamt.filter { norm(it.symbol) in ndx100 })
        MERKLISTE -> merkliste.map(::norm).toSet().let { m -> Quartalszahlen.putInOrder(gesamt.filter { norm(it.symbol) in m }) }
        else -> if (alle) Quartalszahlen.putInOrder(gesamt) else Quartalszahlen.mergeKnownDates(gesamt)
    }
}
