package app.tryfolio.engine

import app.tryfolio.market.Quartalszahlen

// [0812, Punkt 12 der Zusatzliste] Auswahl im Quartalskalender: Bekannte (bisherige Wahl), S&P 500, Nasdaq-100, Merkliste
// oder Alle. Die Mitglieder der Indizes stehen in den mitgelieferten Listen (indizes/*.json), die heutigen sind die Abschnitte ohne
// Ende. Die Wahl bleibt in den Einstellungen gespeichert (leer = Bekannte oder Alle nach dem bisherigen Schalter).
object QuartalAuswahl {

    const val SP500 = "SP500"
    const val NDX100 = "NDX100"
    const val MERKLISTE = "MERKLISTE"

    // Kuerzel vergleichbar machen: Grossbuchstaben, Punkt wie Bindestrich (BRK.B und BRK-B)
    fun norm(symbol: String): String = symbol.trim().uppercase().replace('.', '-')

    // Heutige Mitglieder einer Liste im Format der Dateien indizes/*.json; leer bei unlesbarem Text
    fun heutige(text: String?): Set<String> =
        text?.let { FinderRueckblick.mitgliederLesen(it) }?.abschnitte?.filter { it.bis == null }?.map { norm(it.kuerzel) }?.toSet().orEmpty()

    // Termine eines Tages nach der Wahl, in der ueblichen Reihenfolge (nach Zeitpunkt, eigene zuerst, groesste zuerst)
    fun zeigen(
        gesamt: List<Quartalszahlen.Termin>, wahl: String, alle: Boolean, sp500: Set<String>, ndx100: Set<String>, merkliste: Set<String>,
    ): List<Quartalszahlen.Termin> = when (wahl) {
        SP500 -> Quartalszahlen.ordnen(gesamt.filter { norm(it.symbol) in sp500 })
        NDX100 -> Quartalszahlen.ordnen(gesamt.filter { norm(it.symbol) in ndx100 })
        MERKLISTE -> merkliste.map(::norm).toSet().let { m -> Quartalszahlen.ordnen(gesamt.filter { norm(it.symbol) in m }) }
        else -> if (alle) Quartalszahlen.ordnen(gesamt) else Quartalszahlen.bekannte(gesamt)
    }
}
