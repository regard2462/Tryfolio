package app.tryfolio.engine

// [0.90] Name des Handelsplatzes fuer die Anzeige. Yahoo nennt die Boerse mit seiner Kurzform ("Swiss", "XETRA", "NasdaqGS"); der Kopf der Seite sagt
// "SIX Swiss Exchange". Eine Zeile, ein Name: bekannte Kurzformen bekommen den Namen der Boerse, alles Unbekannte bleibt wie geliefert.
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

    fun anzeige(yahoo: String): String = NAMEN[yahoo.trim().lowercase()] ?: yahoo
}
