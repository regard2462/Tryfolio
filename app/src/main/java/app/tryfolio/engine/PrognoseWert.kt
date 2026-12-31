package app.tryfolio.engine

import app.tryfolio.market.FirmaName
import app.tryfolio.market.Prognose

// Prediction markets for a security (0.88): which events of the exchange's open search belong to a stock? The assignment
// runs only via the title: the company name is in it as a whole word, or the ticker is in it as a cashtag or in capitals
// as a whole word. Short tickers (under four letters) and company names that are an everyday word only count together with the
// second clue. Then the selection of the page „Wichtigste“ applies (PrognoseAuswahl): no sports, enough volume, not decided.
object PrognoseWert {
    const val MAX = 8
    const val MIN_NAME = 3

    // Company names that are also an ordinary word: no hit on their own
    private val ALLTAGSNAMEN = setOf(
        "target", "visa", "meta", "ford", "shell", "general", "best", "home", "block", "square", "snap", "unity", "match", "gap", "ally",
        "citizens", "discover", "dollar", "first", "key", "united", "southern", "national", "american", "international", "southwest", "delta",
    )

    // Name of the company for search and comparison: without legal form and additions at the end, as written
    fun shortSecurityName(name: String): String = FirmaName.wordList(name).joinToString(" ")

    // Ticker without exchange suffix ("SAP.DE" becomes "SAP")
    fun tickerOf(symbol: String): String = symbol.substringBefore('.').substringBefore('-').uppercase()

    // Terms for the search: company name, plus the ticker if it is long enough
    fun searchTerms(symbol: String, name: String): List<String> {
        val a = ArrayList<String>()
        val n = shortSecurityName(name)
        if (n.length >= MIN_NAME) a += n
        val k = tickerOf(symbol)
        if (k.length >= 4 && k.all { it.isLetter() } && a.none { it.equals(k, true) }) a += k
        return a
    }

    private fun wordRegex(s: String): Regex = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(s) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

    // Whether the title (with subtitle) belongs to the security
    fun fitsTo(titel: String, symbol: String, name: String): Boolean {
        val n = shortSecurityName(name)
        val k = tickerOf(symbol)
        val mitName = n.length >= MIN_NAME && wordRegex(n).containsMatchIn(titel)
        val cashtag = k.isNotEmpty() && Regex("\\$" + Regex.escape(k) + "(?![A-Za-z])", RegexOption.IGNORE_CASE).containsMatchIn(titel)
        val grossWort = k.length >= 4 && k.all { it.isLetter() } && Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(k) + "(?![\\p{L}\\p{N}])").containsMatchIn(titel)
        // The cashtag always counts. An everyday name only counts together with the ticker as a word. The ticker alone (at least four
        // letters, capitals) also suffices.
        if (cashtag) return true
        if (mitName && n.lowercase() in ALLTAGSNAMEN) return grossWort
        return mitName || grossWort
    }

    // Selection from the search hits: matching, important in the sense of the page, largest volume first, at most MAX
    fun pickFrom(alle: List<Prognose.Ereignis>, symbol: String, name: String, jetzt: Long): List<Prognose.Ereignis> =
        alle.distinctBy { it.quelle to it.id }
            .filter { it.quelle == Prognose.Quelle.POLYMARKET }
            .filter { fitsTo(it.titel + " " + it.untertitel, symbol, name) }
            .filter { PrognoseAuswahl.isImportant(it, jetzt) }
            .sortedByDescending { it.volumen }
            .take(MAX)
}
