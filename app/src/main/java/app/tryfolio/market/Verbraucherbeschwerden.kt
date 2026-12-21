package app.tryfolio.market

// Consumer complaints of the US agency CFPB about banks and financial service providers: only a link to the public
// search page of the complaint database, the app fetches nothing (the API blocks automated fetches).
object Verbraucherbeschwerden {
    const val SUCHSEITE = "https://www.consumerfinance.gov/data-research/consumer-complaints/search/"

    private val branche = Regex("banks|credit services|mortgage finance|consumer lending", RegexOption.IGNORE_CASE)

    // Whether a stock's industry fits the CFPB (Yahoo industry).
    fun affectedOnes(industrie: String): Boolean = branche.containsMatchIn(industrie)

    // Search page with the smoothed company name as search term; without a name, no address.
    fun addressFrom(firma: String): String? {
        val n = Fda.normal(firma)
        if (n.isBlank()) return null
        return SUCHSEITE + "?searchField=company&searchText=" + java.net.URLEncoder.encode(n, "UTF-8") + "&from=0&size=25"
    }
}
