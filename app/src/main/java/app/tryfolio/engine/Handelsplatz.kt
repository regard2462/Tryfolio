package app.tryfolio.engine

// [0.90] Name of the trading venue for display. Yahoo names the exchange with its short form ("Swiss", "XETRA", "NasdaqGS"); the header of the page says
// "SIX Swiss Exchange". One line, one name: known short forms get the name of the exchange, everything unknown stays as delivered.
object Handelsplatz {

    private val NAMEN = mapOf(
        "swiss" to "SIX Swiss Exchange",
        "xetra" to "Xetra",
        "frankfurt" to "Frankfurter Wertpapierbörse",
        "nasdaqgs" to "Nasdaq", "nasdaqgm" to "Nasdaq", "nasdaqcm" to "Nasdaq",
        "nyse" to "NYSE", "nysearca" to "NYSE Arca", "nyseamerican" to "NYSE American",
        "amsterdam" to "Euronext Amsterdam", "paris" to "Euronext Paris", "brussels" to "Euronext Brüssel", "lisbon" to "Euronext Lissabon",
        "milan" to "Borsa Italiana", "madrid" to "Bolsa de Madrid", "vienna" to "Wiener Börse",
        "tokyo" to "Tokyo Stock Exchange", "lse" to "London Stock Exchange", "stockholm" to "Nasdaq Stockholm", "copenhagen" to "Nasdaq Kopenhagen",
        "helsinki" to "Nasdaq Helsinki", "oslo" to "Oslo Børs", "toronto" to "Toronto Stock Exchange", "hkse" to "Hong Kong Stock Exchange",
    )

    fun displayOf(yahoo: String): String = NAMEN[yahoo.trim().lowercase()] ?: yahoo
}
