package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.round

// Pure calculation for the corrections of the second test round (0.81): limit warning, quantity rounding, threshold of the
// metrics in the portfolio history, fuzzy search and order of the search hits. Without network and without UI.
object Runde2Logik {

    // ------------------------------------------------------------ Limit order

    // From this deviation from the ask or bid price on the ticket warns before submitting (percent).
    const val LIMIT_WARN_PROZENT = 5.0

    // Deviation of a limit in percent if it lies far on the unfavorable side: a buy clearly above the
    // ask or a sell clearly below the bid. Otherwise null.
    fun limitDeviation(kauf: Boolean, limit: Double, kurs: Double): Double? {
        if (!limit.isFinite() || !kurs.isFinite() || limit <= 0 || kurs <= 0) return null
        val p = if (kauf) (limit / kurs - 1.0) * 100.0 else (1.0 - limit / kurs) * 100.0
        return p.takeIf { it >= LIMIT_WARN_PROZENT }
    }

    // Deviation of a limit in percent on the other side: a buy limit clearly below the ask or a
    // sell limit clearly above the bid. Harmless, but the order only executes when the price reaches the limit.
    fun pendingLimitGap(kauf: Boolean, limit: Double, kurs: Double): Double? {
        if (!limit.isFinite() || !kurs.isFinite() || limit <= 0 || kurs <= 0) return null
        val p = if (kauf) (1.0 - limit / kurs) * 100.0 else (limit / kurs - 1.0) * 100.0
        return p.takeIf { it >= LIMIT_WARN_PROZENT }
    }

    // ------------------------------------------------------------ Quantities

    // Decimal places, like Fmt.qty: from 1 four, below that as many as keep four significant digits (at most ten).
    fun quantityDecimals(v: Double): Int =
        if (abs(v) >= 1.0) 4 else maxOf(4, 3 - floor(log10(abs(v))).toInt()).coerceAtMost(10)

    // Quantity as input text with comma, rounded to sensible places and without trailing zeros.
    fun amountText(v: Double): String {
        if (!v.isFinite() || v <= 0) return ""
        val stellen = quantityDecimals(v)
        var f = 1L
        repeat(stellen) { f *= 10L }
        val ziffern = round(v * f).toLong()
        val ganz = ziffern / f
        val rest = (ziffern % f).toString().padStart(stellen, '0').trimEnd('0')
        return if (rest.isEmpty()) ganz.toString() else "$ganz,$rest"
    }

    // ------------------------------------------------------------ Metrics in the portfolio history

    // Only from this many days of history on are volatility and risk metrics meaningful.
    const val MIN_TAGE_KENNZAHL = 20

    fun spanInDays(punkte: List<Pair<Long, Double>>): Double =
        if (punkte.size < 2) 0.0 else (punkte.last().first - punkte.first().first) / 86_400_000.0

    fun hasEnoughForMetric(punkte: List<Pair<Long, Double>>): Boolean = spanInDays(punkte) >= MIN_TAGE_KENNZAHL

    // ------------------------------------------------------------ Search

    // Distance of two words with insertion, deletion, substitution and transposition of adjacent characters.
    fun gapOf(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val k = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + k)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
        }
        return d[a.length][b.length]
    }

    private fun wordList(s: String): List<String> =
        Wertsuche.foldUmlautsBare(s).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    // Names from namen (symbol, name) that resemble a word of the query: typos up to one character (words up to
    // five characters) or two characters (longer). Word from four characters. Exact hits of a word count too, so that
    // „Tesla Motors“ becomes the name „Tesla“. Best first, at most max, without duplicates.
    fun fuzzyMatches(frage: String, namen: List<Pair<String, String>>, max: Int = 3): List<Pair<String, String>> {
        val fw = wordList(frage).filter { it.length >= 4 }
        if (fw.isEmpty()) return emptyList()
        val treffer = ArrayList<Triple<Pair<String, String>, Int, Int>>()
        for (e in namen) {
            var beste = Int.MAX_VALUE
            for (n in wordList(e.second)) {
                if (n.length < 3) continue
                for (w in fw) {
                    val tol = if (w.length <= 5) 1 else 2
                    val d = gapOf(w, n)
                    if (d <= tol && d < n.length) beste = minOf(beste, d)
                }
            }
            if (beste != Int.MAX_VALUE) treffer += Triple(e, beste, e.second.length)
        }
        return treffer.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }.distinctBy { it.second }.take(max)
    }

    // Well-known US ETFs that are not in the catalog: an exact ticker finds them first.
    val BEKANNTE_ETFS: List<Pair<String, String>> = listOf(
        "SPY" to "SPDR S&P 500 ETF Trust",
        "QQQ" to "Invesco QQQ Trust",
        "DIA" to "SPDR Dow Jones Industrial Average ETF Trust",
        "IWM" to "iShares Russell 2000 ETF",
        "VOO" to "Vanguard S&P 500 ETF",
        "VTI" to "Vanguard Total Stock Market ETF",
        "GLD" to "SPDR Gold Shares",
        "SLV" to "iShares Silver Trust",
        "TLT" to "iShares 20+ Year Treasury Bond ETF",
    )

    fun knownEtf(frage: String): Pair<String, String>? {
        val q = frage.trim().uppercase()
        return BEKANNTE_ETFS.firstOrNull { it.first == q }
    }

    // Popularity of the counter currency in pairs with the euro
    private val WAEHRUNGS_RANG = listOf("USD", "GBP", "CHF", "JPY", "CNY", "CAD", "AUD", "SEK", "NOK", "DKK", "PLN")

    private fun pairRank(symbol: String): Int? {
        val paar = symbol.substringBefore('=').uppercase()
        if (!symbol.uppercase().endsWith("=X") || paar.length != 6) return null
        val a = paar.take(3)
        val b = paar.drop(3)
        val gegen = if (a == "EUR") b else if (b == "EUR") a else return null
        return WAEHRUNGS_RANG.indexOf(gegen).let { if (it < 0) WAEHRUNGS_RANG.size else it }
    }

    // „EUR“ shows EUR/USD first, then by importance: the pairs with the euro stand in order at the position of the
    // first pair, all other hits keep their order.
    fun <T> sortCurrencies(frage: String, liste: List<T>, symbol: (T) -> String): List<T> {
        val q = frage.trim().uppercase()
        if (q.length != 3 || q.any { it !in 'A'..'Z' }) return liste
        val paare = liste.filter { pairRank(symbol(it)) != null }
        if (paare.size < 2) return liste
        val geordnet = paare.sortedBy { pairRank(symbol(it)) }
        val erste = liste.indexOfFirst { pairRank(symbol(it)) != null }
        val rest = liste.filter { pairRank(symbol(it)) == null }
        return rest.take(erste) + geordnet + rest.drop(erste)
    }

    // ------------------------------------------------------------ Bonds in the search

    class AnleiheFrage(val aussteller: Set<String>, val laufzeit: Int?)

    private val ANLEIHE_WOERTER = setOf(
        "treasury", "treasuries", "anleihe", "anleihen", "staatsanleihe", "staatsanleihen", "bundesanleihe", "bundesanleihen",
        "bond", "bonds", "bund", "bunds",
    )
    private val AUSSTELLER_WOERTER = mapOf(
        "us" to "US", "usa" to "US", "treasury" to "US", "treasuries" to "US",
        "bund" to "DE", "bunds" to "DE", "bundesanleihe" to "DE", "bundesanleihen" to "DE", "de" to "DE", "deutschland" to "DE",
        "eu" to "EU", "euro" to "EU", "euroraum" to "EU",
        "uk" to "GB", "gilt" to "GB", "gilts" to "GB", "grossbritannien" to "GB", "england" to "GB",
    ) + Anleihen.Aussteller.entries.filter { it.zusatz }.flatMap { a ->
        // Country name in German and English (single-word names only), plus the currency
        listOf(true, false).map { Wertsuche.foldUmlautsBare(a.countryNameOf(it)) }.filter { it.isNotEmpty() && ' ' !in it }.map { it to a.code }
    }.toMap()
    private val FUELLWOERTER = setOf("jahre", "jahr", "year", "years", "yr", "government", "staat", "der", "die", "und")

    // Whether the input asks for a government bond („Treasury“, „Bundesanleihe“, „Anleihe“, „US 10Y“), with issuer
    // and term if they are named. Otherwise null.
    fun bondQuery(frage: String): AnleiheFrage? {
        val w = wordList(frage)
        if (w.isEmpty()) return null
        val jahre = w.mapNotNull { Regex("^(\\d{1,2})y$").find(it)?.groupValues?.get(1)?.toIntOrNull() }.firstOrNull()
            ?: w.mapNotNull { it.toIntOrNull() }.firstOrNull { it in 1..40 }
        val aussteller = w.mapNotNull { AUSSTELLER_WOERTER[it] }.toSet()
        val ausloeser = w.any { it in ANLEIHE_WOERTER } || (w.any { Regex("^\\d{1,2}y$").matches(it) } && aussteller.isNotEmpty())
        if (!ausloeser) return null
        // Every word must belong to the bond, otherwise it is a different name
        val bekannt = w.all { it in ANLEIHE_WOERTER || it in AUSSTELLER_WOERTER || it in FUELLWOERTER || it.toIntOrNull() != null || Regex("^\\d{1,2}y$").matches(it) }
        if (!bekannt) return null
        return AnleiheFrage(aussteller, jahre)
    }

    // ------------------------------------------------------------ Dates in market names

    private val MONATE_EN = listOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
    )
    private val DATUM_EN = Regex(
        "\\b(January|February|March|April|May|June|July|August|September|October|November|December|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sept|Sep|Oct|Nov|Dec)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,\\s*(\\d{4}))?\\b",
    )

    // English dates in a market title („December 31, 2027“, „Apr 1, 2027“, „March 15“) as German date („31.12.2027“, „15.03.“).
    fun germanDate(text: String): String = DATUM_EN.replace(text) { m ->
        val monat = MONATE_EN.indexOfFirst { it.startsWith(m.groupValues[1].lowercase().take(3)) } + 1
        val tag = m.groupValues[2].toInt()
        val jahr = m.groupValues[3]
        "%02d.%02d.".format(tag, monat) + jahr
    }

    // ------------------------------------------------------------ Currency pairs

    // Currency that a pair with the euro delivers as quantity („EURUSD=X“ gives „USD“); otherwise null.
    fun forexCurrency(symbol: String): String? {
        val s = symbol.uppercase()
        if (!s.endsWith("=X") || s.length != 8 || !s.startsWith("EUR")) return null
        return s.substring(3, 6).takeIf { w -> w.all { it in 'A'..'Z' } }
    }
}
