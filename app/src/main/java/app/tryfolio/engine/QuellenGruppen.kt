package app.tryfolio.engine

// Gruppen der Seite Datenquellen (Profil): jede Quelle der Rangfolge und jeder Dienst mit eigenem Zugang steht in genau einer
// Gruppe. Quellen ohne Eintrag in der Liste landen in WEITERE; ein Test prueft, dass keine Quelle dort still ankommt.
// Reine Zuordnung, ohne Netz.
object QuellenGruppen {

    enum class Gruppe { KURSE, FUNDAMENTAL, NEWS, INSIDER, STIMMUNG, LOGOS, GERAET, WEITERE }

    private val ZUORDNUNG: Map<String, Gruppe> = buildMap {
        fun g(gruppe: Gruppe, vararg k: String) = k.forEach { put(it, gruppe) }
        g(
            Gruppe.KURSE, "yahoo", "kraken", "binance", "coinbase", "finnhub", "massive", "tiingo", "twelve", "ezb", "frankfurter", "eia", "pinksheet",
            "eigene", "coingecko", "moex", "stooq", "treasury", "bundesbank", "cnbc", "tradegate", "tagesschau",
        )
        g(Gruppe.FUNDAMENTAL, "sec", "nasdaq", "openfigi", "justetf", "digrin", "stock3", "forexfactory")
        g(Gruppe.NEWS, "googlenews", "alphavantage", "tagesschaunews")
        g(Gruppe.INSIDER, "indienboersen")
        g(Gruppe.STIMMUNG, "cnnfg", "aaii", "cboe")
        g(Gruppe.LOGOS, "fmplogos")
        g(Gruppe.GERAET, "lokal")
    }

    fun gruppe(schluessel: String): Gruppe = ZUORDNUNG[schluessel] ?: Gruppe.WEITERE

    fun bekannt(schluessel: String): Boolean = schluessel in ZUORDNUNG

    // Dienste mit eigenem Zugang (Schluessel, Adresse, Anmeldung), die nicht in der Rangfolge stehen. Eingetragen wird auf der
    // Seite Zugaenge; hier stehen Name, Zweck und ob ein Eintrag da ist.
    data class Dienst(val id: String, val gruppe: Gruppe)

    val DIENSTE: List<Dienst> = listOf(
        Dienst("guardian", Gruppe.NEWS),
        Dienst("deepl", Gruppe.NEWS),
        Dienst("eodhd", Gruppe.FUNDAMENTAL),
        Dienst("finra", Gruppe.FUNDAMENTAL),
        Dienst("fec", Gruppe.INSIDER),
        Dienst("courtlistener", Gruppe.INSIDER),
        Dienst("dart", Gruppe.INSIDER),
        Dienst("reddit", Gruppe.STIMMUNG),
        Dienst("bluesky", Gruppe.STIMMUNG),
        Dienst("uspto", Gruppe.WEITERE),
        Dienst("dol", Gruppe.WEITERE),
        Dienst("agsi", Gruppe.WEITERE),
        Dienst("entsoe", Gruppe.WEITERE),
        Dienst("polymarket", Gruppe.WEITERE),
        Dienst("metaculus", Gruppe.WEITERE),
        Dienst("erklaerer", Gruppe.WEITERE),
        Dienst("flex", Gruppe.WEITERE),
    )
}
