package app.tryfolio.engine

// Analysis of Reddit posts: securities mentioned, frequency in the German stock market subreddits and
// direction of a post. Word rules, computed on the device, not a recommendation.
object RedditAuswertung {

    // Text truncated, time in milliseconds.
    data class Beitrag(
        val id: String,
        val titel: String,
        val text: String,
        val sub: String,
        val punkte: Int,
        val kommentare: Int,
        val zeit: Long,
        val link: String,
    )

    // symbol is the ticker in the app.
    data class Kandidat(val symbol: String, val name: String)

    // vorher: the 24 hours before, null if the posts do not reach back that far.
    data class Zaehlung(val symbol: String, val name: String, val erwaehnungen: Int, val vorher: Int?, val punkte: Int)

    data class Stimmung(val steigend: Int, val fallend: Int, val offen: Int) {
        val mitRichtung: Int get() = steigend + fallend
    }

    // ID of the source in the trend history, like the filters of ApeWisdom.
    const val QUELLE = "reddit-de"

    // For the ranking and the search on a security's page.
    val DEUTSCHE_SUBS = listOf("wallstreetbetsGER", "mauerstrassenwetten", "Aktien", "Finanzen")

    // Added when searching for a security.
    val ENGLISCHE_SUBS = listOf("wallstreetbets", "stocks", "investing")

    private const val TAG = 86_400_000L

    // Suffixes that are almost never written in the text.
    private val ZUSATZ = Regex(
        """\b(a/s|asa|oyj|abp|ag|se|kgaa|gmbh|co|inc|corp|corporation|company|plc|n\.?v|s\.?a|ltd|limited|holding|holdings|group|vz|st|class [a-c]|adr|& co\.?)\b\.?""",
        RegexOption.IGNORE_CASE,
    )

    // Share class in parentheses: „Alphabet (A)“ becomes „Alphabet“.
    private val KLASSE = Regex("""\s*\([A-Za-z]\)""")

    // „Mercedes-Benz Group“ becomes „Mercedes-Benz“, „Volkswagen Vz.“ becomes „Volkswagen“.
    fun shortSecurityName(name: String): String =
        name.replace(KLASSE, " ").replace(ZUSATZ, " ").replace(Regex("""\s+"""), " ").trim().trim(',', '.', '-', '&').trim()

    // Tickers that are also ordinary words only count with a dollar sign in front, e.g. $ALL.
    private val WOERTER = setOf(
        "A", "AI", "ALL", "AN", "ARE", "BE", "BIG", "CAN", "CAR", "CAT", "DD", "DIE", "DAS", "DER", "EUR", "USD", "ETF", "CEO", "CFO",
        "EPS", "FOR", "FUN", "GO", "HAS", "IPO", "IT", "KEY", "LOW", "MAIN", "NEW", "NOW", "ON", "ONE", "OPEN", "OUT", "REAL", "SEE",
        "SO", "THE", "TOP", "TWO", "UP", "USA", "WELL", "YOLO", "ATH", "DAX", "KGV", "API", "APP", "BUY", "SELL", "HOLD", "LOVE",
        "FAST", "TRUE", "PLAY", "RUN", "WAY", "PM", "AM", "EU", "UK", "US", "OK", "TV", "IMO", "LOL", "TLDR", "EDIT", "PUT", "CALL",
        "MSCI", "DOW", "DTE", "SPX", "NDX", "VIX", "RUT", "DJIA", "DJI",
    )

    // Index abbreviations that happen to be identical to a security's ticker (SPX for Spirax); never count, not even with $.
    private val KUERZEL_INDEX = setOf("SPX", "NDX", "VIX", "RUT", "DJIA", "DJI")

    // Names that are also ordinary words. Such securities only count via their ticker.
    private val NAMEN_NUR_KUERZEL = setOf(
        "block", "target", "gap", "snap", "unity", "match", "carrier", "progressive", "booking", "ball", "crown", "best", "pool",
        "global", "united", "general", "american", "first", "deutsche", "continental", "real", "energy",
        "news", "investor",
    )

    // Names of indices, exchanges and platforms. A hit only counts if Aktie, Kursziel or similar
    // follows directly (such as „Dow Aktie“), otherwise via $ tickers or tickers in capitals.
    private val NAMEN_INDEX = setOf(
        "dow", "nasdaq", "msci", "dax", "mdax", "sdax", "tecdax", "nikkei", "ftse", "russell", "euronext", "reddit", "stoxx", "imi",
    )

    // Names that are also ordinary words or place names. A hit only counts if capitalized in the middle of a
    // sentence (not in titles where every word starts with a capital) or followed by Aktie, Kursziel, Dividende, Earnings.
    private val NAMEN_ALLTAG = setOf(
        "aberdeen", "affirm", "chime", "coherent", "compass", "diploma", "douglas", "dover", "everest", "flex", "ford", "fox", "frontline",
        "gemini", "hera", "indus", "init", "lucid", "mara", "mosaic", "nel", "next", "norma", "orion", "pandora", "partners",
        "rational", "recruit", "screen", "sea", "shell", "shift", "southern", "tapestry", "vale", "waters", "weir",
    )

    // Like NAMEN_ALLTAG, but also nouns in German or otherwise capitalized: capitalization alone
    // is not enough, it needs Aktie, Kursziel, Dividende or Earnings after it.
    private val NAMEN_ALLTAG_GROSS = setOf(
        "admiral", "arm", "disco", "erste", "evolution", "orange", "safran", "sage", "verbund", "visa",
    )

    // Words after a name that clearly identify it as a security.
    private val WERTPAPIER_NACH = setOf("aktie", "aktien", "aktienkurs", "kursziel", "dividende", "quartalszahlen", "earnings", "ticker")
    private val WERTPAPIER_NACH_ENGLISCH = setOf("stock", "shares")
    private val WERTPAPIER_ENGLISCH_FOLGE = setOf("price", "in", "is", "was", "has", "dropped", "jumped", "soars")
    private val WERTPAPIER_VOR = setOf("aktie", "aktien", "kurs", "kursziel")

    private val WORT = Regex("""[\p{L}\p{N}]+""")

    private enum class Stufe { FREI, ALLTAG, ALLTAG_GROSS, INDEX }

    private fun stageOfShort(kurz: String): Stufe {
        val k = kurz.lowercase()
        return when {
            k in NAMEN_INDEX -> Stufe.INDEX
            k in NAMEN_ALLTAG -> Stufe.ALLTAG
            k in NAMEN_ALLTAG_GROSS -> Stufe.ALLTAG_GROSS
            else -> Stufe.FREI
        }
    }

    // Does almost every longer word start with a capital (headline in title case or all capitals)? Then
    // capitalization says nothing.
    private fun isAllCaps(text: String): Boolean {
        val w = WORT.findAll(text).map { it.value }.filter { it.length >= 3 && it.any(Char::isLetter) }.toList()
        return w.size >= 4 && w.count { it[0].isUpperCase() } * 5 >= w.size * 3
    }

    // Is the word at the start of a sentence or line?
    private fun isAtSentenceStart(text: String, start: Int): Boolean {
        var i = start - 1
        while (i >= 0 && (text[i] == ' ' || text[i] == '\t')) i--
        if (i < 0) return true
        return text[i] in ".!?:;\n\r\"'„“”‘’(*#>-–—…"
    }

    private fun makeUnique(text: String, m: MatchResult, stufe: Stufe): Boolean {
        val nach = WORT.findAll(text.substring(m.range.last + 1, minOf(text.length, m.range.last + 1 + 40))).map { it.value.lowercase() }.take(2).toList()
        val davor = WORT.findAll(text.substring(maxOf(0, m.range.first - 40), m.range.first)).map { it.value.lowercase() }.toList().takeLast(2)
        val n1 = nach.getOrNull(0)
        if (stufe == Stufe.INDEX) return n1 in WERTPAPIER_NACH || (n1 in WERTPAPIER_NACH_ENGLISCH && nach.getOrNull(1) == "price")
        if (m.value.first().isLowerCase()) return false
        if (n1 in WERTPAPIER_NACH) return true
        if (n1 in WERTPAPIER_NACH_ENGLISCH && nach.getOrNull(1) in WERTPAPIER_ENGLISCH_FOLGE) return true
        if (davor.size == 2 && davor[0] in WERTPAPIER_VOR && davor[1] in setOf("von", "der", "des")) return true
        return stufe == Stufe.ALLTAG && !isAtSentenceStart(text, m.range.first) && !isAllCaps(text)
    }

    // Prepared search patterns for a security so that many posts can be searched quickly.
    class Sucher(val k: Kandidat) {
        private val basis = k.symbol.substringBefore('.').substringBefore('-').uppercase()
        private val dollar = basis.takeIf { it.isNotEmpty() && it !in KUERZEL_INDEX }?.let { Regex("""\$${Regex.escape(it)}\b""", RegexOption.IGNORE_CASE) }
        // Ticker in capitals only from three letters on and if it is not an ordinary word.
        private val kuerzel = basis.takeIf { it.length >= 3 && it !in WOERTER && it.all { c -> c.isLetter() } }
            ?.let { Regex("""(?<![A-Za-z0-9$])${Regex.escape(it)}(?![A-Za-z0-9])""") }
        private val kurz = shortSecurityName(k.name)
        // Only one-word names are ambiguous; „Dow Jones“ or „Orange Belgium“ name more than the word.
        private val stufe = if (kurz.any { it.isWhitespace() }) Stufe.FREI else stageOfShort(kurz)
        private val name = kurz.takeIf { it.length >= 3 && it.lowercase() !in NAMEN_NUR_KUERZEL }
            ?.let { Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE) }
        // Full name („Lucid Group Inc“) if the short word is ambiguous: it is unambiguous.
        private val voll = k.name.trim().trimEnd('.').takeIf { stufe != Stufe.FREI && it.any(Char::isWhitespace) }
            ?.let { Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE) }

        // Length of the short name, to recognize that a name is contained in a longer one.
        val laenge: Int get() = kurz.length

        // Ticker mentioned with a $ sign or in capitals.
        fun identifierOf(text: String): Boolean = dollar?.containsMatchIn(text) == true || kuerzel?.containsMatchIn(text) == true

        // Places where the name clearly names the security.
        fun nameRanges(text: String): List<IntRange> {
            val re = name ?: return emptyList()
            if (stufe == Stufe.FREI) return re.findAll(text).map { it.range }.toList()
            val eindeutige = re.findAll(text).filter { m ->
                // „Dow Jones“ is the index, not Dow Inc.
                !(stufe == Stufe.INDEX && text.substring(m.range.last + 1).trimStart().startsWith("Jones", true)) && makeUnique(text, m, stufe)
            }.map { it.range }.toList()
            return eindeutige + (voll?.findAll(text)?.map { it.range }?.toList() ?: emptyList())
        }

        fun isFoundIn(text: String): Boolean = identifierOf(text) || nameRanges(text).isNotEmpty()
    }

    // With a $ sign always, as a ticker in capitals, otherwise via the name.
    fun mentions(text: String, k: Kandidat): Boolean = Sucher(k).isFoundIn(text)

    // Securities mentioned; if a name is contained in a longer mentioned one („Siemens“ in „Siemens Energy“), only the longer counts.
    fun valuesOf(b: Beitrag, sucher: List<Sucher>): List<Kandidat> {
        val t = b.titel + "\n" + b.text
        val treffer = sucher.filter { it.isFoundIn(t) }
        if (treffer.size < 2) return treffer.map { it.k }
        val spannen = treffer.associateWith { it.nameRanges(t) }
        return treffer.filter { s ->
            s.identifierOf(t) || spannen.getValue(s).any { sp ->
                treffer.none { o -> o !== s && o.laenge > s.laenge && spannen.getValue(o).any { it.first <= sp.first && sp.last <= it.last } }
            }
        }.map { it.k }
    }

    private val STEIGEND = listOf(
        "call", "calls", "long", "moon", "to the moon", "rakete", "🚀", "bullish", "bull", "bulle", "kaufen", "gekauft", "nachgekauft",
        "nachkaufen", "aufgestockt", "all in", "yolo", "tendies", "rally", "ausbruch", "breakout", "undervalued", "unterbewertet",
        "buy the dip", "btfd", "kursziel", "squeeze", "📈", "buy", "bought", "hodl",
    )
    private val FALLEND = listOf(
        "put", "puts", "short", "bearish", "bear", "bär", "baer", "verkauft", "verkaufen", "abverkauf", "crash", "crasht", "absturz",
        "überbewertet", "ueberbewertet", "overvalued", "blase", "bubble", "dump", "📉", "sell", "sold", "rip", "verlust", "loss porn",
        "bag holder", "bagholder", "pleite", "insolvenz",
    )

    private fun matchFor(text: String, woerter: List<String>): Int = woerter.count { w ->
        if (w.any { !it.isLetterOrDigit() && it != ' ' }) text.contains(w)
        else Regex("""(?<![\p{L}])${Regex.escape(w)}(?![\p{L}])""", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }

    // 1 rather rising, -1 rather falling, 0 no clear direction.
    fun directionOf(b: Beitrag): Int {
        val t = (b.titel + "\n" + b.text).lowercase()
        val auf = matchFor(t, STEIGEND)
        val ab = matchFor(t, FALLEND)
        return when {
            auf > ab -> 1
            ab > auf -> -1
            else -> 0
        }
    }

    // Posts per 24 hours of the last tage days, oldest day first (last entry: the 24 hours before now).
    fun dailyMentionSeries(beitraege: List<Beitrag>, jetzt: Long, tage: Int = 30): List<Int> {
        val reihe = IntArray(tage)
        for (b in beitraege.distinctBy { it.id }) {
            val alter = ((jetzt - b.zeit) / TAG).toInt()
            if (b.zeit > 0 && alter in 0 until tage) reihe[tage - 1 - alter]++
        }
        return reihe.toList()
    }

    // Change of the last seven days versus the seven before in percent; null without posts before.
    fun weeklyChange(reihe: List<Int>): Double? {
        val woche = reihe.takeLast(7).sum()
        val davor = reihe.takeLast(14).take(7).sum()
        return if (davor <= 0) null else (woche.toDouble() / davor - 1) * 100
    }

    fun moodOf(beitraege: List<Beitrag>): Stimmung {
        val r = beitraege.map(::directionOf)
        return Stimmung(r.count { it > 0 }, r.count { it < 0 }, r.count { it == 0 })
    }

    // Secondary share classes of the same company (Alphabet A and C, Berkshire A and B) count together under the first candidate
    // of the group; tickers without an exchange suffix are treated as US listings.
    fun representatives(kandidaten: List<Kandidat>): Map<String, Kandidat> {
        val gruppen = GleicheFirma.groupsOf(kandidaten.map { GleicheFirma.Eintrag(it.symbol, it.name, it.symbol.substringAfter('.', "US"), null) })
        val aus = HashMap<String, Kandidat>()
        for (g in gruppen) if (g.size > 1) for (i in g) aus[kandidaten[i].symbol] = kandidaten[g.first()]
        return aus
    }

    // A post counts once per security. Counted are the 24 hours before now. Before that: the 24 hours before,
    // from the posts themselves if they reach back two days (direct), otherwise from the stored state of
    // about 24 hours ago (vorstand: count per ticker), otherwise null. Most mentioned first.
    fun countThem(
        beitraege: List<Beitrag>, kandidaten: List<Kandidat>, jetzt: Long, vorstand: Map<String, Int>? = null,
        direkt: Boolean = beitraege.minOfOrNull { it.zeit }?.let { it <= jetzt - 2 * TAG } == true,
    ): List<Zaehlung> {
        val heute = HashMap<String, Int>()
        val davor = HashMap<String, Int>()
        val punkte = HashMap<String, Int>()
        val namen = HashMap<String, String>()
        val einzeln = kandidaten.distinctBy { it.symbol }
        val sucher = einzeln.map(::Sucher)
        val vertreter = representatives(einzeln)
        for (b in beitraege.distinctBy { it.id }) {
            val alter = jetzt - b.zeit
            if (alter < 0 || alter >= 2 * TAG) continue
            if (alter >= TAG && !direkt) continue
            for (k in valuesOf(b, sucher).map { vertreter[it.symbol] ?: it }.distinctBy { it.symbol }) {
                namen[k.symbol] = k.name
                if (alter < TAG) {
                    heute[k.symbol] = (heute[k.symbol] ?: 0) + 1
                    punkte[k.symbol] = (punkte[k.symbol] ?: 0) + b.punkte
                } else davor[k.symbol] = (davor[k.symbol] ?: 0) + 1
            }
        }
        val frueher: (String) -> Int? = { s -> if (direkt) davor[s] ?: 0 else vorstand?.let { it[s] ?: 0 } }
        return heute.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenByDescending { punkte[it.key] ?: 0 })
            .map { (s, n) -> Zaehlung(s, namen[s].orEmpty(), n, frueher(s), punkte[s] ?: 0) }
    }
}
