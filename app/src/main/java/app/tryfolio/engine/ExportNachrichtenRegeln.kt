package app.tryfolio.engine

// [0.82] selection of the news for the report, purely computed (ExportHilfen.nachrichten applies it; the app's news tab
// stays untouched):
// - ads and discount items (Black Friday, discount, offers, vouchers, price comparisons) and entertainment without any statement about the company
//   (memes, satire) are dropped.
// - [0.84] guides ("So geht's", tips, instructions), tabloid (celebrities, gossip, personal wealth) and profile or quote pages
//   (Stock Price, Quote, biography) say nothing new about the company and are dropped.
// - titles that the source itself cut off with "..." are dropped (they say nothing and cannot be completed).
// - items on quarterly figures, results and outlook of the last 100 days take priority (up to three slots), the newest fill the rest.
object NachrichtenRegeln {
    const val ZAHLEN_PLAETZE = 3
    const val ZAHLEN_TAGE = 100
    private const val TAG_MS = 86_400_000L

    private val O = RegexOption.IGNORE_CASE

    // whoever means "Angebot" (offer) writes it alone: "Uebernahme-Angebot" and "Kaufangebot" are company news and stay
    private val WERBUNG_STRIKT = listOf(
        "black[ -]?friday", "black[ -]?week", "cyber[ -]?(monday|week)", "prime[ -]?day", "\\brabatte?\\b", "\\bgutschein(e|en)?\\b", "\\bcoupons?\\b",
        "schn[aä]ppchen", "preisvergleich", "preis-?knaller", "tiefstpreis", "bestpreis", "\\bsale\\b", "\\bdiscounts?\\b", "\\bpromo(tion)?s?\\b",
        "g[uü]nstiger kaufen", "so g[uü]nstig", "g[uü]nstig wie", "g[uü]nstig raus", "g[uü]nstiger als", "billiger", "\\bspar(en|e|t)\\b.{0,20}%",
        "(?<![\\p{L}-])angebote?\\b", "deals? des tages", "deal of the day", "jetzt zuschlagen", "jetzt zugreifen", "\\bbis zu \\d+ ?% (rabatt|sparen|g[uü]nstiger)",
        "\\bbuy now\\b", "\\bon sale\\b", "\\bbest deals?\\b", "\\bsave up to\\b", "\\b\\d+ ?% off\\b",
    ).map { Regex(it, O) }

    // "Deal" alone is often company news (billion deal with OpenAI), in a shopping context it is advertising
    private val DEAL = Regex("(?<![\\p{L}-])deals\\b", O)
    private val EINKAUF = Regex("\\b(airpods|iphone|ipad|macbook|mac mini|apple watch|kopfh[oö]rer|headphones|smartphone|handy|fernseher|laptop|notebook|prime|black|cyber|rabatt|sparen|g[uü]nstig\\w*|cheap\\w*)\\b", O)

    // opinion or speculation about a successor ("Trump plaediert fuer Tim Cook als Nachfolger von Nvidia-Chef Huang"): appeal,
    // demand or speculation together with "Nachfolger" (successor) in the same title. "Nachfolger" alone stays (real personnel news)
    private val SPEKULATION = Regex("(pl[aä]dier\\w*|spekulier\\w*|spekulation\\w*|w[uü]nscht sich|fordert|speculat\\w*|calls? for|pushes? for|urges?).{0,100}(nachfolge\\w*|successor)|(nachfolge\\w*|successor).{0,100}(spekulation\\w*|speculat\\w*)", O)

    private val UNTERHALTUNG = Regex("\\b(memes?|gesp[oö]tt|satire|satirisch|karikatur|witz\\w*|jokes?|parodie)\\b", O)

    // [0.84] guides, tabloid and profile titles; items on insiders, figures or personnel stay (no word here stands for them)
    private val RATGEBER = listOf(
        "\\bratgeber\\b", "\\btipps?\\b", "\\bso (geht|funktioniert|klappt|kaufen sie|investieren sie|legen sie)", "\\bhow to\\b", "\\bguide to\\b", "\\bbeginner'?s?\\b",
        "\\bwhat you (need|should) to know\\b", "\\b\\d+ (gr[uü]nde|tipps|things|reasons|ways|stocks|aktien)\\b", "\\bshould you (buy|sell)\\b", "\\bwarum sie\\b.{0,40}\\b(jetzt|sollten)\\b",
        "\\berkl[aä]rt\\b.{0,30}\\b(einfach|anf[aä]nger)",
    ).map { Regex(it, O) }
    private val BOULEVARD = listOf(
        "\\bpromi\\b", "\\bklatsch\\b", "\\bgossip\\b", "\\bcelebrit(y|ies)\\b", "\\bnet worth\\b", "\\bwie reich\\b", "\\bhoroskop\\b", "\\bscheidung\\b", "\\bhochzeit\\b",
        "\\bluxus-?(villa|yacht|urlaub|anwesen)\\b", "\\bmansion\\b", "\\bviral\\b", "\\bhaben sie das gesehen\\b",
    ).map { Regex(it, O) }
    private val PROFIL = listOf(
        "\\bstock price\\b", "\\bquote (&|and) (history|chart)\\b", "\\bhistorical (prices|data)\\b", "\\bcompany profile\\b", "\\bwho is\\b", "\\bwer ist\\b",
        "\\bbiograph(y|ie)\\b", "\\blebenslauf\\b", "\\bwikipedia\\b", "- profil\\b", "\\b(profile|profil)$", "\\baktie\\b.{0,30}\\b(realtime|echtzeit|kurs und chart|kurs, chart)\\b",
    ).map { Regex(it, O) }

    private val ZAHLEN = listOf(
        "quartal\\w*", "\\bq[1-4]\\b", "\\b[1-4]q\\b", "\\bh[12]\\b", "halbjahr\\w*", "gesch[aä]ftszahlen", "\\bzahlen\\b", "ergebnis(se)?\\b", "\\bausblick\\b", "prognose angehoben",
        "\\bumsatz\\w*", "\\bgewinn\\w*", "\\bearnings\\b", "\\bresults\\b", "\\bguidance\\b", "\\boutlook\\b", "\\brevenue\\b", "\\bprofit\\w*", "\\beps\\b", "\\bbilanz\\b", "jahreszahlen",
    ).map { Regex(it, O) }

    fun istWerbung(titel: String): Boolean {
        if (WERBUNG_STRIKT.any { it.containsMatchIn(titel) }) return true
        return DEAL.containsMatchIn(titel) && EINKAUF.containsMatchIn(titel)
    }

    fun istUnterhaltung(titel: String): Boolean = UNTERHALTUNG.containsMatchIn(titel) || SPEKULATION.containsMatchIn(titel)

    // [0.84] guide, tabloid or profile title
    fun istRatgeberOderProfil(titel: String): Boolean = RATGEBER.any { it.containsMatchIn(titel) } || BOULEVARD.any { it.containsMatchIn(titel) } || PROFIL.any { it.containsMatchIn(titel) }

    // the source truncated the title itself
    fun istAbgeschnitten(titel: String): Boolean {
        val t = titel.trimEnd()
        return t.endsWith("...") || t.endsWith("…") || t.endsWith("..")
    }

    // goes into the report (ads, memes and truncated titles do not)
    fun brauchbar(titel: String): Boolean = !istWerbung(titel) && !istUnterhaltung(titel) && !istRatgeberOderProfil(titel) && !istAbgeschnitten(titel)

    // item on quarterly figures, results or outlook
    fun istZahlenMeldung(titel: String): Boolean = ZAHLEN.any { it.containsMatchIn(titel) }

    // Picks at most max from the usable items (newest first): first up to ZAHLEN_PLAETZE figure reports of the last ZAHLEN_TAGE days,
    // then the newest; the display is again newest first. Without a figure report it is the selection of the newest.
    fun auswaehlen(kandidaten: List<ExportHilfen.Meldung>, max: Int, jetztMs: Long): List<ExportHilfen.Meldung> {
        val neu = kandidaten.sortedByDescending { it.ms }
        if (neu.size <= max) return neu
        val zahlen = neu.filter { it.ms <= 0L || jetztMs - it.ms <= ZAHLEN_TAGE * TAG_MS }.filter { istZahlenMeldung(it.titel) }.take(minOf(ZAHLEN_PLAETZE, max))
        val rest = neu.filter { m -> zahlen.none { it === m } }.take(max - zahlen.size)
        return (zahlen + rest).sortedByDescending { it.ms }
    }
}
