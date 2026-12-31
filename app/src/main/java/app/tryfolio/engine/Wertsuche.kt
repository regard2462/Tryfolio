package app.tryfolio.engine

import app.tryfolio.data.Instrument
import app.tryfolio.market.MarketApi

// Security search [0.73]: detection of ISIN and WKN, check digit, folding of umlauts, ranking of the suggestions
// (own securities before catalog before network) and ordering of the trading venues. Everything without network and without UI.
object Wertsuche {

    enum class Art {
        // Free text: name or ticker
        TEXT,
        // Complete ISIN with a matching check digit
        ISIN,
        // Twelve characters in the ISIN pattern, check digit does not match
        ISIN_PRUEFZIFFER,
        // Start of an ISIN (eight to eleven characters)
        ISIN_TEIL,
        // Six characters with at least one digit
        WKN,
    }

    // begriff: input without padding and with single spaces; kennung: for ISIN and WKN in upper case without
    // spaces and separators, otherwise empty.
    data class Eingabe(val begriff: String, val art: Art, val kennung: String)

    private val ERLAUBT = Regex("[A-Za-z0-9][A-Za-z0-9 \\t\\r\\n\\u00a0-]*")

    // Read the input: clipboard with line break, spaces in the ISIN and lower case letters are forgiven.
    fun evaluate(roh: String): Eingabe {
        val begriff = roh.replace(Regex("[\\s\\u00a0]+"), " ").trim()
        if (begriff.isEmpty() || !ERLAUBT.matches(begriff)) return Eingabe(begriff, Art.TEXT, "")
        val kennung = begriff.filter { it.isLetterOrDigit() }.uppercase()
        val ziffernAbDritter = kennung.drop(2).count { it in '0'..'9' }
        val zweiBuchstaben = kennung.length >= 2 && kennung[0] in 'A'..'Z' && kennung[1] in 'A'..'Z'
        return when {
            zweiBuchstaben && kennung.length == 12 && kennung.last() in '0'..'9' ->
                Eingabe(begriff, if (isCheckDigitValid(kennung)) Art.ISIN else Art.ISIN_PRUEFZIFFER, kennung)
            // A name with a number („Nasdaq 100“, „Stoxx 600“) is not an ISIN: a word of more than two letters before the first space
            zweiBuchstaben && kennung.length in 8..11 && ziffernAbDritter >= 3 && !isNameWithNumber(begriff) -> Eingabe(begriff, Art.ISIN_TEIL, kennung)
            // WKN entered without spaces, otherwise names such as „Ab 12“ would be affected
            ' ' !in begriff && '-' !in begriff && kennung.length == 6 && kennung.any { it in '0'..'9' } -> Eingabe(begriff, Art.WKN, kennung)
            else -> Eingabe(begriff, Art.TEXT, "")
        }
    }

    // The first word of the input has more than two letters and a space follows: a name, not an ISIN with spaces („US 0378331005“)
    private fun isNameWithNumber(begriff: String): Boolean {
        val wort = begriff.substringBefore(' ')
        return ' ' in begriff && wort.length > 2 && wort.all { it.isLetter() }
    }

    // Check digit according to ISO 6166: letters become 10 to 35, then Luhn over all digits.
    fun isCheckDigitValid(isin: String): Boolean {
        if (isin.length != 12) return false
        val ziffern = StringBuilder()
        for (c in isin) {
            when (c) {
                in '0'..'9' -> ziffern.append(c)
                in 'A'..'Z' -> ziffern.append(c - 'A' + 10)
                else -> return false
            }
        }
        if (isin[0] !in 'A'..'Z' || isin[1] !in 'A'..'Z' || isin.last() !in '0'..'9') return false
        var summe = 0
        for ((i, c) in ziffern.reversed().withIndex()) {
            var n = c - '0'
            if (i % 2 == 1) { n *= 2; if (n > 9) n -= 9 }
            summe += n
        }
        return summe % 10 == 0
    }

    // ------------------------------------------------------------ Folding

    // First version: ae, oe, ue, ss; this is how Yahoo writes German names („MUENCHENER RUECKVERS.“).
    fun foldUmlautsExpanded(s: String): String {
        val b = StringBuilder(s.length + 4)
        for (c in s.lowercase()) {
            when (c) {
                'ä' -> b.append("ae"); 'ö' -> b.append("oe"); 'ü' -> b.append("ue"); 'ß' -> b.append("ss")
                else -> b.append(unaccented(c))
            }
        }
        return b.toString()
    }

    // Second version: only accents and umlaut dots removed (ä becomes a, ß becomes ss).
    fun foldUmlautsBare(s: String): String {
        val b = StringBuilder(s.length + 2)
        for (c in s.lowercase()) { if (c == 'ß') b.append("ss") else b.append(unaccented(c)) }
        return b.toString()
    }

    private fun unaccented(c: Char): Char = when (c) {
        'ä', 'à', 'á', 'â', 'ã', 'å' -> 'a'
        'ö', 'ò', 'ó', 'ô', 'õ', 'ø' -> 'o'
        'ü', 'ù', 'ú', 'û' -> 'u'
        'è', 'é', 'ê', 'ë' -> 'e'
        'ì', 'í', 'î', 'ï' -> 'i'
        'ç' -> 'c'; 'ñ' -> 'n'; 'ý', 'ÿ' -> 'y'
        else -> c
    }

    // Letters and digits, everything else becomes a single space.
    private fun wordForm(s: String): String = buildString {
        var luecke = true
        for (c in s) {
            if (c.isLetterOrDigit()) { append(c); luecke = false }
            else if (!luecke) { append(' '); luecke = true }
        }
    }.trim()

    // Search term for Yahoo: umlauts as ae, oe, ue, ss (Yahoo finds „Boerse“, but not „Börse“).
    fun networkTerm(begriff: String): String = foldUmlautsExpanded(begriff.trim())

    // Second query if the input looks like ticker plus exchange suffix: „SAP DE“ becomes „SAP.DE“, otherwise null.
    // Both are queried, because „deutsche f“ can also be the start of a name.
    fun tickerVariant(begriff: String): String? {
        val teile = begriff.trim().split(' ').filter { it.isNotEmpty() }
        if (teile.size == 2 && teile[1].uppercase() in BOERSENZUSAETZE && teile[0].none { it == '.' }) {
            return teile[0].uppercase() + "." + teile[1].uppercase()
        }
        return null
    }

    // ------------------------------------------------------------ Hits and levels

    // 0: name or ticker starts with the input, 1: a word of the name starts with it, 2: occurs (only from two
    // characters), null: does not fit.
    fun levelOf(frage: String, symbol: String, name: String, mitEnthalten: Boolean = true): Int? {
        val f1 = wordForm(foldUmlautsExpanded(frage))
        val f2 = wordForm(foldUmlautsBare(frage))
        if (f1.isEmpty()) return null
        val sym = symbol.lowercase()
        val symFrage = frage.trim().lowercase()
        val symFrageMitPunkt = symFrage.replace(' ', '.')
        var beste: Int? = null
        fun recordScore(s: Int) { if (beste == null || s < beste!!) beste = s }
        if (sym.startsWith(symFrage) || sym.startsWith(symFrageMitPunkt)) recordScore(0)
        for ((f, n) in listOf(f1 to wordForm(foldUmlautsExpanded(name)), f2 to wordForm(foldUmlautsBare(name)))) {
            if (f.isEmpty()) continue
            when {
                n.startsWith(f) -> recordScore(0)
                n.contains(" $f") -> recordScore(1)
                mitEnthalten && f.length >= 2 && n.contains(f) -> recordScore(2)
            }
        }
        if (mitEnthalten && symFrage.length >= 2 && sym.contains(symFrage)) recordScore(2)
        return beste
    }

    // 0: ticker is exactly the input, 1: equal without exchange suffix, 2: otherwise.
    private fun tickerRank(frage: String, symbol: String): Int {
        val f = frage.trim().lowercase().replace(' ', '.')
        val s = symbol.lowercase()
        return when {
            s == f -> 0
            s.substringBefore('.') == f -> 1
            else -> 2
        }
    }

    enum class Herkunft { VERLAUF, DEPOT, WATCHLIST, KATALOG, NETZ }

    data class Vorschlag(val symbol: String, val name: String, val herkunft: Herkunft, val stufe: Int, val unterzeile: String = "")

    // Own securities that match the input: history (most recent first), then portfolio, then watchlist; ticker or name
    // starts with the input (level 0) or contains it as the start of a word (level 1), already from the first character.
    // Within each group: prefix before word start. Without duplicates.
    fun eigene(
        frage: String,
        verlauf: List<Suchverlauf.Eintrag>,
        depot: List<Pair<String, String>>,
        watchlist: List<Pair<String, String>>,
        max: Int = 8,
    ): List<Vorschlag> {
        if (wordForm(foldUmlautsExpanded(frage)).isEmpty()) return emptyList()
        val roh = ArrayList<Vorschlag>()
        verlauf.sortedByDescending { it.zuletzt }.forEach { e ->
            levelOf(frage, e.symbol, e.name, mitEnthalten = false)?.let { roh += Vorschlag(e.symbol, e.name, Herkunft.VERLAUF, it) }
        }
        depot.forEach { (s, n) -> levelOf(frage, s, n, mitEnthalten = false)?.let { roh += Vorschlag(s, n, Herkunft.DEPOT, it) } }
        watchlist.forEach { (s, n) -> levelOf(frage, s, n, mitEnthalten = false)?.let { roh += Vorschlag(s, n, Herkunft.WATCHLIST, it) } }
        // Stably sorted: level, then origin (history, portfolio, watchlist) in the order of the input
        return roh.distinctBy { it.symbol }.sortedWith(compareBy({ it.stufe }, { it.herkunft.ordinal })).take(max)
    }

    // Catalog hits by level; an exact ticker comes before other prefixes, then ticker prefix before name prefix.
    // ISIN inputs (whole or start) match only via the ISIN.
    fun searchCatalog(eingabe: Eingabe, katalog: List<Instrument>, max: Int = 60): List<Instrument> {
        val isinSuche = eingabe.art == Art.ISIN || eingabe.art == Art.ISIN_TEIL || eingabe.art == Art.ISIN_PRUEFZIFFER
        if (isinSuche) return katalog.filter { (it.isin.isNotEmpty() && it.isin.uppercase().startsWith(eingabe.kennung)) || IsinKatalog.forItem(it.symbol).startsWith(eingabe.kennung) }.take(max)
        val frage = eingabe.begriff
        if (frage.isEmpty()) return emptyList()
        val kennungFrage = eingabe.kennung.takeIf { eingabe.art == Art.WKN }
        val q = frage.lowercase()
        val treffer = ArrayList<Pair<Instrument, Int>>()
        for (i in katalog) {
            var s = levelOf(frage, i.symbol, i.name)
            if (s == null && i.isin.isNotEmpty() && q.length >= 4 && i.isin.lowercase().startsWith(q)) s = 1
            if (s == null && kennungFrage == null && q.length >= 3 && i.sector.lowercase().contains(q)) s = 3
            if (s != null) treffer += i to s
        }
        return treffer.sortedWith(
            compareBy<Pair<Instrument, Int>>(
                { it.second },
                { tickerRank(frage, it.first.symbol) },
                { if (it.first.symbol.lowercase().startsWith(q)) 0 else 1 },
            ),
        ).map { it.first }.take(max)
    }

    // [0.90] A single letter also goes to the network („T“, „V“): tickers such as AT&T and Visa are one character long
    fun shouldSearchOnline(begriff: String): Boolean = begriff.length >= 2 || (begriff.length == 1 && begriff[0].isLetter())

    // [0.90] The ticker is exactly what was typed („GLD“, „sap de“ for SAP.DE)
    fun isExactMatch(frage: String, symbol: String): Boolean {
        val f = frage.trim()
        return f.isNotEmpty() && (symbol.equals(f, ignoreCase = true) || symbol.equals(f.replace(' ', '.'), ignoreCase = true))
    }

    // [0.90] Exact ticker hits come before everything else, otherwise the order stays
    fun <T> exactFirst(frage: String, liste: List<T>, symbol: (T) -> String): List<T> {
        val (genau, rest) = liste.partition { isExactMatch(frage, symbol(it)) }
        return genau + rest
    }

    // [0.90] genau: exact ticker hits of the network search that the catalog does not know; they are above the catalog.
    data class TrefferAnsicht(val genau: List<MarketApi.SearchHit>, val lokal: List<Vorschlag>, val fern: List<MarketApi.SearchHit>)

    fun resultView(frage: String, lokal: List<Vorschlag>, remote: List<MarketApi.SearchHit>): TrefferAnsicht {
        val bekannt = lokal.map { it.symbol }.toSet()
        val neu = remote.filter { it.symbol !in bekannt }
        val (genau, fern) = neu.partition { isExactMatch(frage, it.symbol) }
        return TrefferAnsicht(genau, exactFirst(frage, lokal) { it.symbol }, fern)
    }

    // Overall order of the suggestions: own, catalog, network; each ticker only once.
    fun blendColors(eigene: List<Vorschlag>, katalog: List<Vorschlag>, netz: List<Vorschlag>): List<Vorschlag> =
        (eigene + katalog + netz).distinctBy { it.symbol }

    // ------------------------------------------------------------ Trading venues

    // Yahoo suffix of the main exchange per country (ISO code); empty stands for US securities without suffix, null for unknown.
    private val HAUPTBOERSE = mapOf(
        "DE" to ".DE", "US" to "", "GB" to ".L", "FR" to ".PA", "NL" to ".AS", "BE" to ".BR", "IT" to ".MI", "ES" to ".MC",
        "PT" to ".LS", "CH" to ".SW", "AT" to ".VI", "SE" to ".ST", "DK" to ".CO", "NO" to ".OL", "FI" to ".HE", "IE" to ".IR",
        "PL" to ".WA", "CA" to ".TO", "AU" to ".AX", "NZ" to ".NZ", "JP" to ".T", "HK" to ".HK", "KR" to ".KS", "TW" to ".TW",
        "SG" to ".SI", "IN" to ".NS", "BR" to ".SA", "MX" to ".MX", "ZA" to ".JO", "TR" to ".IS", "CN" to ".SS",
    )

    private val BOERSENZUSAETZE = (HAUPTBOERSE.values.filter { it.isNotEmpty() }.map { it.removePrefix(".") } +
        listOf("F", "SG", "MU", "HM", "DU", "BE", "HA", "V", "CN", "BO", "SZ")).toSet()

    // Exchange suffix of a Yahoo symbol (with dot) or empty; crypto pairs and indices have none.
    fun extrasOf(symbol: String): String {
        if (symbol.startsWith("^") || '=' in symbol) return "?"
        val i = symbol.lastIndexOf('.')
        return if (i > 0 && symbol.length - i <= 4 && symbol.substring(i + 1).all { it.isLetter() }) symbol.substring(i).uppercase() else ""
    }

    // Suffix of the main exchange for the country, null if unknown. Empty country means Germany (as in the settings).
    fun homeSuffix(land: String): String? = HAUPTBOERSE[land.trim().uppercase().ifEmpty { "DE" }]

    // Orders the venues of an identifier: first the user's home exchange, then the main exchange of the ISIN country,
    // then US listings, then the rest in the order of the source.
    fun orderListings(treffer: List<MarketApi.SearchHit>, kennung: String, land: String): List<MarketApi.SearchHit> {
        val heimat = homeSuffix(land)
        val haupt = if (kennung.length >= 2) HAUPTBOERSE[kennung.substring(0, 2)] else null
        fun rankOf(h: MarketApi.SearchHit): Int {
            val z = extrasOf(h.symbol)
            return when {
                // Funds with the ISIN as ticker (Stuttgart) at the very end
                h.symbol.startsWith(kennung) && kennung.isNotEmpty() -> 5
                heimat != null && z == heimat -> 0
                haupt != null && z == haupt -> 1
                z.isEmpty() -> 2
                z == ".DE" || z == ".L" || z == ".PA" || z == ".SW" -> 3
                else -> 4
            }
        }
        return treffer.sortedBy { rankOf(it) }
    }

    // ------------------------------------------------------------ Fetches

    // Numbers fetches so that a late response does not overwrite the newer one: each fetch takes a number
    // at the start and writes its result only if that number is still the latest.
    class Abruffolge {
        private var zaehler = 0L
        fun createNew(): Long { zaehler += 1; return zaehler }
        fun currentOne(nummer: Long): Boolean = zaehler == nummer
    }
}
