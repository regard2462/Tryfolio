package app.tryfolio.data

// Mapping of the app's bars and categories to widget kind and preset (0.77): a long press creates the widget
// that belongs to this spot, preset with the selection currently shown there. The setting uses the same
// keys that the widget's settings page writes (see Widgets.anheften).
object WidgetVorgabe {
    class Vorgabe(val art: String, val einstellung: Map<String, String> = emptyMap())

    // Key for the selection of a subpage (tab, market, date type); applies to copytrading, orders, predictions,
    // stock finder and dates.
    const val VARIANTE = "variante"

    const val COPY_GEFOLGT = "gefolgt"
    const val COPY_POLITIK = "politik"
    const val COPY_VORSTAENDE = "vorstaende"
    const val COPY_INVESTOREN = "investoren"
    const val COPY_STRATEGIEN = "strategien"
    const val COPY_SENAT = "politik-senat"
    const val COPY_REGIERUNG = "politik-regierung"
    const val ORDERS_ORDERS = "orders"
    const val ORDERS_PLAENE = "plaene"
    const val PM_POLYMARKET = "polymarket"
    const val PM_KALSHI = "kalshi"
    const val PM_MANIFOLD = "manifold"
    const val PM_METACULUS = "metaculus"
    const val PM_GROSS = "gross"
    const val PM_WETTEN = "wetten"
    const val TERMIN_DIVIDENDEN = "dividenden"
    const val TERMIN_WIRTSCHAFT = "wirtschaft"
    const val TERMIN_QUARTALE = "quartale"
    const val TERMIN_IPO = "ipo"

    val COPY = listOf(COPY_POLITIK, COPY_SENAT, COPY_REGIERUNG, COPY_VORSTAENDE, COPY_INVESTOREN, COPY_STRATEGIEN, COPY_GEFOLGT)
    val ORDERS = listOf(ORDERS_ORDERS, ORDERS_PLAENE)
    val PM = listOf(PM_POLYMARKET, PM_KALSHI, PM_MANIFOLD, PM_METACULUS, PM_GROSS, PM_WETTEN)
    val TERMINE = listOf(TERMIN_DIVIDENDEN, TERMIN_WIRTSCHAFT, TERMIN_QUARTALE, TERMIN_IPO)

    // Since 0.88: scope of the quarterly results widget: only my securities (portfolio and watchlist), members of major indices, the
    // biggest reports of the week by market capitalization. Same page and same calendar as TERMIN_QUARTALE.
    const val TERMIN_QUARTALE_MEINE = "quartale-meine"
    const val TERMIN_QUARTALE_INDEX = "quartale-index"
    const val TERMIN_QUARTALE_GROSS = "quartale-gross"
    val QUARTAL_UMFAENGE = listOf(TERMIN_QUARTALE_MEINE, TERMIN_QUARTALE_INDEX, TERMIN_QUARTALE_GROSS)

    // The kind of calendar behind a variant (the scopes of quarterly results are quarterly results)
    fun eventBaseVariant(variante: String): String = if (variante in QUARTAL_UMFAENGE) TERMIN_QUARTALE else variante

    private val UNIVERSUM = Regex("[A-Z0-9]{2,12}")
    private val SYMBOL = Regex("[A-Za-z0-9.^=:_-]{1,40}")
    // Key of a catalog industry (FinderBranchen), for example SOFTWARE or OEL_GAS
    private val BRANCHE = Regex("[A-Z0-9_]{2,30}")

    // Valid variants per kind; empty: the kind has none. Stock finder accepts every universe.
    fun validated(art: String, variante: String?): String? {
        if (variante.isNullOrBlank()) return null
        return when (art) {
            WidgetKarten.COPYTRADING -> variante.takeIf { it in COPY }
            WidgetKarten.ORDERS -> variante.takeIf { it in ORDERS }
            WidgetKarten.PROGNOSE -> variante.takeIf { it in PM }
            WidgetKarten.TERMINE -> variante.takeIf { it in TERMINE || it in QUARTAL_UMFAENGE }
            WidgetKarten.AKTIENFINDER, WidgetKarten.INDEXBEWEGER -> variante.takeIf { UNIVERSUM.matches(it) }
            // Since 0.78: the security whose signals or volatility the widget shows
            WidgetKarten.SIGNALE, WidgetKarten.VOLATILITAET, WidgetKarten.WARNZEICHEN -> variante.takeIf { SYMBOL.matches(it) }
            // Since 0.77: the industry whose best stocks the widget shows
            WidgetKarten.BRANCHE -> variante.takeIf { BRANCHE.matches(it) }
            else -> null
        }
    }

    // Key of the card in WidgetDaten.karten: the kind, for a variant with it appended.
    fun cardKeys(art: String, variante: String?): String = validated(art, variante)?.let { "$art:$it" } ?: art

    fun kindFor(schluessel: String): String = schluessel.substringBefore(':')
    fun widgetVariant(schluessel: String): String? = schluessel.substringAfter(':', "").ifBlank { null }

    private fun mit(art: String, variante: String? = null) =
        Vorgabe(art, validated(art, variante)?.let { mapOf(VARIANTE to it) } ?: emptyMap())

    // Markets page: tabs (name of the tab, lower case).
    fun marketsDefault(reiter: String): Vorgabe? = when (reiter.lowercase()) {
        "heatmap" -> heatmapFor("MARKT")
        "globus" -> Vorgabe(WidgetKarten.GLOBUS)
        "trends" -> Vorgabe(WidgetKarten.TRENDS)
        "bewegungen" -> Vorgabe(WidgetKarten.BEWEGUNGEN)
        "stimmung" -> Vorgabe(WidgetKarten.STIMMUNG)
        "ausblick" -> Vorgabe(WidgetKarten.AUSBLICK)
        "lage" -> Vorgabe(WidgetKarten.LAGE)
        else -> null
    }

    // Sections within the markets tabs with their own heading.
    fun sectionOf(name: String): Vorgabe? = when (name) {
        "durchbrueche" -> Vorgabe(WidgetKarten.DURCHBRUECHE)
        "fruehwarnung" -> Vorgabe(WidgetKarten.FRUEHWARNUNG)
        "marktphase" -> Vorgabe(WidgetKarten.MARKTPHASE)
        "blasen" -> Vorgabe(WidgetKarten.BLASEN)
        else -> null
    }

    // Copytrading: tabs POLITIK, VORSTAENDE, INVESTOREN, STRATEGIEN, GEFOLGT; for politics the section KONGRESS, SENAT, REGIERUNG.
    fun copytrading(reiter: String, politikTeil: String? = null): Vorgabe = when (reiter.uppercase()) {
        "VORSTAENDE" -> mit(WidgetKarten.COPYTRADING, COPY_VORSTAENDE)
        "INVESTOREN" -> mit(WidgetKarten.COPYTRADING, COPY_INVESTOREN)
        "STRATEGIEN" -> mit(WidgetKarten.COPYTRADING, COPY_STRATEGIEN)
        "GEFOLGT" -> mit(WidgetKarten.COPYTRADING, COPY_GEFOLGT)
        else -> mit(
            WidgetKarten.COPYTRADING,
            when (politikTeil?.uppercase()) { "SENAT" -> COPY_SENAT; "REGIERUNG" -> COPY_REGIERUNG; else -> COPY_POLITIK },
        )
    }

    // News: provider tab (name from Rss.Anbieter) or own feed (identifier).
    fun news(anbieter: String?, feedKennung: String? = null): Vorgabe = when {
        feedKennung != null -> Vorgabe(WidgetKarten.NEWS, mapOf("news" to WidgetDaten.newsFeed(feedKennung)))
        anbieter.equals("ALLE", true) -> Vorgabe(WidgetKarten.NEWS, mapOf("news" to WidgetDaten.NEWS_ALLE))
        anbieter.equals("DEPOT", true) -> Vorgabe(WidgetKarten.NEWS, mapOf("news" to WidgetDaten.NEWS_DEPOT))
        anbieter.equals("GEMERKT", true) -> Vorgabe(WidgetKarten.NEWS, mapOf("news" to WidgetDaten.NEWS_GEMERKT))
        anbieter.equals("WICHTIG", true) || anbieter == null -> Vorgabe(WidgetKarten.NEWS, mapOf("news" to WidgetDaten.NEWS_WICHTIG))
        else -> Vorgabe(WidgetKarten.NEWS, mapOf("news" to WidgetDaten.newsProvider(anbieter)))
    }

    // Orders: tab 0 orders, 1 savings plans.
    fun orders(reiter: Int): Vorgabe = mit(WidgetKarten.ORDERS, if (reiter == 1) ORDERS_PLAENE else ORDERS_ORDERS)

    // Prediction markets: tabs POLYMARKET, KALSHI, MANIFOLD, METACULUS, GROSS, WETTEN.
    fun forecastOf(reiter: String): Vorgabe = mit(WidgetKarten.PROGNOSE, reiter.lowercase())

    // Stock finder: universe (code), the radar shows the scores of the same universe.
    fun stockFinderCard(universum: String): Vorgabe = mit(WidgetKarten.AKTIENFINDER, universum)

    // Since 0.78 (widgets for sections): theme baskets and sectors in the trends tab, contribution to the index below the heatmap
    // (source: market or index; portfolio and watchlist have no widget), Congress flow, signals box and volatility
    // of the options card (each with the security).
    fun topicsOf(): Vorgabe = Vorgabe(WidgetKarten.THEMEN)
    fun sectorsCard(): Vorgabe = Vorgabe(WidgetKarten.SEKTOREN)
    fun indexMoversCard(quelle: String): Vorgabe? = if (quelle == "DEPOT" || quelle == "WATCHLIST") null else mit(WidgetKarten.INDEXBEWEGER, quelle)
    fun congressFlowCard(): Vorgabe = Vorgabe(WidgetKarten.KONGRESSFLOW)
    fun signalsOf(symbol: String): Vorgabe? = validated(WidgetKarten.SIGNALE, symbol)?.let { mit(WidgetKarten.SIGNALE, it) }
    fun volatilityCard(symbol: String): Vorgabe? = validated(WidgetKarten.VOLATILITAET, symbol)?.let { mit(WidgetKarten.VOLATILITAET, it) }

    // Since 0.77: most bought (all funds in the quarter) and the analysts' house ranking, both without a setting.
    fun mostBoughtCard(): Vorgabe = Vorgabe(WidgetKarten.MEISTGEKAUFT)
    fun firmsCard(): Vorgabe = Vorgabe(WidgetKarten.HAEUSER)

    // Since 0.77: convergence, rare insider purchases, insider simulator (standard rule), suggested portfolio and presidential documents without
    // a setting, industry (the catalog key) and warning signs (the security).
    fun convergenceCard(): Vorgabe = Vorgabe(WidgetKarten.KONVERGENZ)
    fun rareInsiderDefault(): Vorgabe = Vorgabe(WidgetKarten.INSIDERSELTEN)
    fun insiderSimulatorDefault(): Vorgabe = Vorgabe(WidgetKarten.INSIDERSIM)
    fun modelPortfolioDefault(): Vorgabe = Vorgabe(WidgetKarten.VORSCHLAG)
    fun presidentialCard(): Vorgabe = Vorgabe(WidgetKarten.PRAESIDIAL)
    fun sectorOf(schluessel: String): Vorgabe? = validated(WidgetKarten.BRANCHE, schluessel)?.let { mit(WidgetKarten.BRANCHE, it) }
    fun warningFlagsCard(symbol: String): Vorgabe? = validated(WidgetKarten.WARNZEICHEN, symbol)?.let { mit(WidgetKarten.WARNZEICHEN, it) }

    // Heatmap: source (HeatmapQuelle or index key).
    fun heatmapFor(quelle: String, zeitraum: Int = 0): Vorgabe =
        Vorgabe(WidgetKarten.HEATMAP, mapOf("heatmapQuelle" to quelle, "heatmapZeit" to zeitraum.coerceIn(0, 5).toString()))

    // Watchlist tab: the selected list with name and symbols as the Werte widget's own list.
    fun watchlistDefault(name: String, symbole: List<String>): Vorgabe =
        Vorgabe(WidgetKarten.WERTE, mapOf("quelle" to "liste", "name" to name.trim().take(40), "liste" to symbole.distinct().joinToString(",")))

    // Calendar: TERMIN_*.
    fun eventsOf(art: String): Vorgabe = mit(WidgetKarten.TERMINE, art)

    // Portfolio check pages and tools in Analytics (name from PortfolioTool); null without its own widget.
    fun toolDefault(tool: String): Vorgabe? = when (tool.uppercase()) {
        "PERFORMANCE" -> Vorgabe(WidgetKarten.PERFORMANCE)
        "CHECK" -> Vorgabe(WidgetKarten.DEPOTCHECK)
        "DIVERSIFICATION" -> Vorgabe(WidgetKarten.STREUUNG)
        "REBALANCE" -> Vorgabe(WidgetKarten.UMSCHICHTEN)
        "CRASH" -> Vorgabe(WidgetKarten.CRASHTEST)
        "DIVIDENDS" -> Vorgabe(WidgetKarten.DIVIDENDEN)
        "SPARPLAN" -> orders(1)
        "FINDER" -> Vorgabe(WidgetKarten.AKTIENFINDER)
        "STILLHALTER" -> Vorgabe(WidgetKarten.STILLHALTER)
        "HAEUSER" -> Vorgabe(WidgetKarten.HAEUSER)
        else -> null
    }

    // Portfolio history: the portfolio widget with the history since the start of the year.
    fun portfolioHistoryDefault(): Vorgabe = Vorgabe(WidgetKarten.DEPOT, mapOf("zeitraum" to WidgetDaten.ZEIT_JAHR))
}
