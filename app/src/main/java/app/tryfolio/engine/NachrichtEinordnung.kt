package app.tryfolio.engine

import app.tryfolio.engine.Tendenz.Lage
import app.tryfolio.engine.Tendenz.Richtung

// Classification of a headline (5.94): for which stock or which market it is rather bullish or bearish.
// The catalog recognizes companies (name stem or ticker in the title), their direction comes from the topics of BullBear
// (profit warning, upgrade, buyback ...). For general reports keyword rules apply as in the outlook.
// Rough rules of thumb, no recommendation; without a clear signal the list stays empty.
object NachrichtEinordnung {

    // symbol: the named stock (for the link to its page), null for a whole market.
    data class Einordnung(val lage: Lage, val symbol: String?)

    private fun r(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    // General reports: patterns and the tendency they suggest.
    private val MARKT: List<Pair<Regex, Lage>> = listOf(
        r("\\b(cuts?|lowers?|slashes)\\s+(interest\\s+)?rates?\\b|\\brate\\s+cuts?\\b|zinssenkung|senkt\\s+(den\\s+)?(leit)?zins") to Lage(Richtung.BULLISH, Tendenz.AKTIEN),
        r("\\b(raises?|hikes?|lifts?)\\s+(interest\\s+)?rates?\\b|\\brate\\s+hikes?\\b|zinserh(ö|oe)hung|erh(ö|oe)ht\\s+(den\\s+)?(leit)?zins") to Lage(Richtung.BEARISH, Tendenz.AKTIEN),
        r("inflation\\s+(rises|rose|jumps|jumped|accelerates|heats|hotter|higher|steigt|zieht\\s+an)|teuerung\\s+steigt") to Lage(Richtung.BEARISH, Tendenz.ANLEIHEN),
        r("inflation\\s+(eases|eased|cools|cooled|slows|slowed|falls|fell|lower|sinkt|geht\\s+zur(ü|ue)ck|schw(ä|ae)cht)") to Lage(Richtung.BULLISH, Tendenz.ANLEIHEN),
        r("\\boil(\\s+prices?)?\\s+(jumps?|surges?|soars?|rises?|spikes?|rall(y|ies)|climbs?)|(ö|oe)lpreis(e)?\\s+(steigt|steigen|springt|zieht\\s+an|klettert)|opec\\+?\\s+(cuts?|k(ü|ue)rzt)") to Lage(Richtung.BULLISH, Tendenz.OEL),
        r("\\boil(\\s+prices?)?\\s+(falls?|drops?|slumps?|plunges?|tumbles?|sinks?|slides?)|(ö|oe)lpreis(e)?\\s+(f(ä|ae)llt|fallen|sinkt|sinken|bricht\\s+ein|rutscht)") to Lage(Richtung.BEARISH, Tendenz.OEL),
        r("\\b(imposes?|new|raises?|hikes?|threatens?)\\s+(\\w+\\s+)?tariffs?|zoll(e|ä|ae)?(rh(ö|oe)hung)?\\s+(auf|gegen)|verh(ä|ae)ngt\\s+z(ö|oe)lle|droht\\s+mit\\s+z(ö|oe)llen|neue\\s+z(ö|oe)lle") to Lage(Richtung.BEARISH, Tendenz.AKTIEN),
        r("\\b(trade|tariff)\\s+(deal|truce|pause|agreement)|handelsabkommen|zollpause|einigung\\s+im\\s+zollstreit|z(ö|oe)lle\\s+(ausgesetzt|gesenkt)") to Lage(Richtung.BULLISH, Tendenz.AKTIEN),
        r("\\brecession\\s+(fears?\\s+(grow|rise|mount)|risks?\\s+(rise|grow)|looms?|warning|deepens?)|\\b(enters?|slides?\\s+into|falls?\\s+into|tips?\\s+into)\\s+(a\\s+)?recession|rezession\\w*\\s+(droht|befürchtet)|in\\s+die\\s+rezession") to Lage(Richtung.BEARISH, Tendenz.AKTIEN),
        r("\\bgold\\s+(hits|record|jumps?|surges?|soars?|rall(y|ies))|goldpreis\\s+(steigt|springt|auf\\s+rekord)|gold\\s+auf\\s+rekord") to Lage(Richtung.BULLISH, Tendenz.GOLD),
        r("(chip|semiconductor)\\s+export\\s+(ban|curbs?|controls?|restrictions?)|exportverbot\\w*\\s+f(ü|ue)r\\s+(chips|halbleiter)|exportbeschr(ä|ae)nkung\\w*\\s+f(ü|ue)r\\s+(chips|halbleiter)") to Lage(Richtung.BEARISH, Tendenz.CHIPS),
        r("(closes?|closure\\s+of|blocks?|blockade\\s+of|threatens?\\s+to\\s+close|sperrt|blockiert|sperrung\\s+der)\\s+(the\\s+)?(strait\\s+of\\s+hormuz|stra(ß|ss)e\\s+von\\s+hormus)|houthis?\\s+(attack|strike|target)|red\\s+sea\\s+attack|angriff\\w*\\s+im\\s+roten\\s+meer") to Lage(Richtung.BULLISH, Tendenz.OEL),
    )

    // Companies from the catalog as (ticker, name); prepared once per catalog.
    private class Firma(val symbol: String, val name: String, val muster: Regex?, val kuerzel: String?) {
        fun fitsTo(text: String): Boolean = muster?.containsMatchIn(text) == true || (kuerzel != null && isTickerMentioned(text, kuerzel))
    }

    // Companies the text names, in the order of the catalog. If a name only appears within the longer name
    // of another named company („Siemens“ in „Siemens Energy“), the shorter one does not count; its ticker still counts.
    private fun mentionedCompanies(text: String, katalog: List<Pair<String, String>>): List<Firma> {
        val treffer = companiesOf(katalog).filter { it.fitsTo(text) }
        if (treffer.size < 2) return treffer
        val stellen = treffer.associateWith { f -> f.muster?.findAll(text)?.map { it.range }?.toList().orEmpty() }
        return treffer.filter { f ->
            val eigene = stellen[f].orEmpty()
            if (eigene.isEmpty() || (f.kuerzel != null && isTickerMentioned(text, f.kuerzel))) return@filter true
            eigene.any { e ->
                stellen.none { (g, andere) -> g !== f && andere.any { a -> a.first <= e.first && a.last >= e.last && (a.last - a.first) > (e.last - e.first) } }
            }
        }
    }

    // Tickers that are at the same time an ordinary word, an authority or a common abbreviation: they only count with
    // marking ($NOW, „NYSE: NOW“, „(NOW)“), never as a bare word.
    private val MEHRDEUTIG = setOf(
        "NOW", "ICE", "ALL", "ARE", "FOR", "CAR", "KEY", "TRUE", "REAL", "FAST", "COST", "LOW", "WELL", "OPEN", "PLAY", "LOVE", "GOOD",
        "BIG", "ONE", "TWO", "NEW", "OUT", "HAS", "CAN", "MAN", "EAT", "RUN", "FUN", "SEE", "AIR", "ANY", "DAY", "PAY", "BILL", "CASH",
        "EDIT", "LIFE", "LIVE", "MAIN", "NICE", "POST", "SAVE", "TECH", "USA", "CEO", "CFO", "FBI", "CIA", "DOJ", "SEC", "FED", "GDP",
        "WHO", "NATO", "IRS", "EPA", "FDA", "IPO", "ETF", "EPS", "ESG", "NET", "TOP", "HOT", "WIN", "WAR", "TAX", "JOB", "JOBS", "GAS",
        "OIL", "GOLD", "SUN", "SKY", "SEA", "ARM", "BOX", "CUT", "DIG", "FLY", "GAP", "HUT", "JAN", "MAR", "MAY", "DEC", "MET", "NUE",
        "ODD", "OLD", "PEN", "RED", "SIX", "TEN", "USE", "VIA", "WAY", "YOU", "HIGH", "HOME", "HOPE", "JACK", "KIDS", "LAND", "LEAD",
        "LINE", "LOAN", "MASS", "MIND", "NEXT", "ONLY", "PEAK", "PLAN", "RACE", "RIDE", "ROAD", "ROCK", "SAFE", "SELF", "SNOW", "STAR",
        "STEP", "TEAM", "TELL", "TIME", "TREE", "UNIT", "VERY", "WEST", "WISH", "WOLF", "WORK", "ZEAL", "BEST", "BLUE", "CARE", "CITY",
        "CORE", "DOOR", "EVER", "FIVE", "FORM", "FUND", "GAIN", "GOOD", "GROW", "HEAR", "HERE",
    )

    private fun isUppercaseWord(w: String): Boolean = w.count { it.isLetter() } >= 2 && w.none { it.isLowerCase() } && w.any { it.isLetter() }

    // Whether the ticker appears in the text as a stock ticker. With marking ($, exchange with a colon before it, parentheses)
    // always; as a bare word only if it is not ambiguous and no neighboring word is entirely in capitals
    // (sentences written in capitals throughout do not name tickers).
    fun isTickerMentioned(text: String, kuerzel: String): Boolean {
        var von = 0
        while (true) {
            val i = text.indexOf(kuerzel, von)
            if (i < 0) return false
            von = i + 1
            val ende = i + kuerzel.length
            val davor = text.getOrNull(i - 1)
            val danach = text.getOrNull(ende)
            if (davor != null && (davor.isLetterOrDigit() || davor == '.' || davor == '-')) continue
            if (danach != null && (danach.isLetterOrDigit() || danach == '-')) continue
            if (davor == '$') return true
            val kopf = text.substring(0, i).trimEnd()
            if (kopf.endsWith(":") && kopf.dropLast(1).takeLastWhile { it.isLetter() }.let { it.length in 3..8 && isUppercaseWord(it) }) return true
            if (davor == '(' && danach == ')') return true
            if (kuerzel in MEHRDEUTIG) continue
            val vor = kopf.takeLastWhile { !it.isWhitespace() }.trim { !it.isLetterOrDigit() }
            val nach = text.substring(ende).trimStart().takeWhile { !it.isWhitespace() }.trim { !it.isLetterOrDigit() }
            if (isUppercaseWord(vor) || isUppercaseWord(nach)) continue
            return true
        }
    }

    // The last three catalogs (by list identity): headline info and industry assignment work with different lists
    @Volatile private var firmenCache: List<Pair<List<Pair<String, String>>, List<Firma>>> = emptyList()

    private fun companiesOf(katalog: List<Pair<String, String>>): List<Firma> {
        firmenCache.firstOrNull { it.first === katalog }?.let { return it.second }
        val f = katalog.mapNotNull { (s, n) ->
            val stamm = GleicheFirma.stemOf(n)
            // Short or general stems (such as „Sea“, „Arm“) only as tickers in capitals
            val kuerzel = s.substringBefore('.').substringBefore('-')
            // Escape each word individually: \Q...\E around the whole stem turned \s+ into plain text
            val muster = stamm.takeIf { it.length >= 5 }
                ?.let { Regex("\\b" + it.split(' ').filter { w -> w.isNotEmpty() }.joinToString("\\s+") { w -> Regex.escape(w) } + "\\b", RegexOption.IGNORE_CASE) }
            val kurz = kuerzel.takeIf { it.length >= 3 && it.all { c -> c.isUpperCase() } }
            if (muster == null && kurz == null) null else Firma(s, n, muster, kurz)
        }
        firmenCache = (listOf(katalog to f) + firmenCache).take(3)
        return f
    }

    // Named companies in the order of the catalog, at most max (default two).
    fun companiesIn(titel: String, katalog: List<Pair<String, String>>, max: Int = 2): List<Pair<String, String>> =
        mentionedCompanies(titel, katalog).take(max).map { it.symbol to it.name }

    // All stocks an article mentions (end of article): first the already known tickers, then companies whose name
    // or ticker appears in the texts. Same companies (several share classes) count once.
    fun mentionedSymbols(texte: List<String>, katalog: List<Pair<String, String>>, bekannt: List<String> = emptyList(), hoechstens: Int = 8): List<Pair<String, String>> {
        val aus = LinkedHashMap<String, String>()
        val gesehen = HashSet<String>()
        fun takeNext(s: String, n: String) {
            if (aus.size < hoechstens && s !in aus && gesehen.add(GleicheFirma.stemOf(n).ifBlank { n.lowercase() })) aus[s] = n
        }
        bekannt.forEach { s -> katalog.firstOrNull { it.first == s }?.let { takeNext(it.first, it.second) } }
        val text = texte.filter { it.isNotBlank() }.joinToString("\n")
        if (text.isNotEmpty()) mentionedCompanies(text, katalog).forEach { f -> if (aus.size < hoechstens) takeNext(f.symbol, f.name) }
        return aus.map { it.key to it.value }
    }

    fun classify(titel: String, katalog: List<Pair<String, String>>): List<Einordnung> {
        val aus = ArrayList<Einordnung>()
        val themen = BullBear.topicsOf(titel)
        val bull = themen.filter { it.seite == BullBear.Seite.BULL }.sumOf { it.gewicht }
        val bear = themen.filter { it.seite == BullBear.Seite.BEAR }.sumOf { it.gewicht }
        val richtung = when {
            bull > bear -> Richtung.BULLISH
            bear > bull -> Richtung.BEARISH
            else -> null
        }
        if (richtung != null) companiesIn(titel, katalog).forEach { (s, n) -> aus += Einordnung(Lage(richtung, n), s) }
        MARKT.filter { it.first.containsMatchIn(titel) }.map { it.second }.distinct().forEach { aus += Einordnung(it, null) }
        return aus.distinctBy { it.lage }.take(3)
    }
}
