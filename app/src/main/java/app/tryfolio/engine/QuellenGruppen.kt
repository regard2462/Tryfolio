package app.tryfolio.engine

// Groups of the Datenquellen page (profile): each source of the ranking and each service with its own access is in exactly one
// group. Sources without an entry in the list end up in WEITERE; a test checks that no source arrives there silently.
// Pure assignment, without network.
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

    fun groupFor(schluessel: String): Gruppe = ZUORDNUNG[schluessel] ?: Gruppe.WEITERE

    fun knownFor(schluessel: String): Boolean = schluessel in ZUORDNUNG

    // Services with their own access (key, address, login) that are not in the ranking. Entries are made on the
    // Zugaenge page; here are name, purpose and whether an entry exists.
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
