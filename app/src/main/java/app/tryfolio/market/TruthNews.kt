package app.tryfolio.market

// Donald Trump's posts on Truth Social as headlines: all in the Trump tab, under Alle only those with topics.
// The heading is the first sentence, the whole post is in the sheet. Named companies come from the app's
// catalogue (only large US securities with an unambiguous name).
// Topics exist only with a market connection (tariffs, trade, central bank, stock market, economic data, energy, crypto, taxes, dollar,
// laws and regulations, sectors, geopolitics, named companies). Local politics, disputes over names, congratulations, personnel matters
// and campaigning get no topics; so they are never important either (Wichtig.bewerten reads only these topics).
object TruthNews {

    val THEMEN: List<Pair<String, Regex>> = listOf(
        "zoelle" to Regex(
            "(?i)\\btariffs?\\b|\\bimport (tax|taxes|duties)\\b|\\bcustoms duties\\b|\\bduties on\\b"
        ),
        "handel" to Regex(
            "(?i)\\btrade (deals?|wars?|deficits?|surplus(es)?|agreements?|talks|relations|negotiations|barriers|imbalances?|partners?)\\b|" +
                "\\btrading partners?\\b|\\b(on|of|about) trade\\b|\\bexport (controls?|bans?|restrictions?)\\b|\\brare earths?\\b|" +
                "\\bsupply chains?\\b"
        ),
        "notenbank" to Regex(
            "(?i)\\bfederal reserve\\b|\\bthe fed\\b|\\bfed (chair|chairman|governor)\\b|\\bpowell\\b|\\binterest rates?\\b|\\brate cuts?\\b|" +
                "\\b(lower|lowering|cut|cutting|raise|raising|hike|hiking) (the )?(interest )?rates\\b|\\bmortgage rates?\\b"
        ),
        "boerse" to Regex(
            "(?i)\\bstock markets?\\b|\\bstocks?\\b|\\bdow( jones)?\\b|\\bs&p\\b|\\bnasdaq\\b|\\bwall street(?! journal)\\b|\\b401\\(?k\\)?s?\\b|" +
                "\\bthe market (is|has|was|went|will|would|could)? ?(up|down|crash\\w*|soar\\w*|plung\\w*|surg\\w*|drop\\w*|fall\\w*)\\b|" +
                "\\brecord highs?\\b"
        ),
        "konjunktur" to Regex(
            "(?i)\\beconomy\\b|\\beconomic (growth|data|numbers|report)s?\\b|\\bgdp\\b|\\brecession\\b|\\binflation\\b|" +
                "\\bjobs? (report|numbers|data)\\b|\\bunemployment\\b|\\bmanufacturing\\b|\\bpayrolls?\\b|" +
                "\\bconsumer (prices|confidence|sentiment|spending)\\b|\\bism\\b|\\bretail sales\\b|\\b\\d[\\d.,]*\\s(billion|trillion)\\b|" +
                "\\\$\\s?\\d[\\d.,]*\\s?(billion|trillion)\\b|\\btrillions of dollars\\b"
        ),
        "energie" to Regex(
            "(?i)\\boil\\b|\\bgas(oline)? prices\\b|\\bnatural gas\\b|\\blng\\b|\\bopec\\b|\\bdrill(ing)?\\b|" +
                "\\benergy (prices?|costs?|independence|dominance)\\b|\\bpipelines?\\b|\\bcoal\\b|\\bgasoline\\b"
        ),
        "krypto" to Regex(
            "(?i)\\bcrypto(currenc(y|ies))?\\b|\\bbitcoin\\b|\\bethereum\\b|\\bstablecoins?\\b|\\bdigital assets?\\b|\\bgenius act\\b|" +
                "\\bclarity act\\b"
        ),
        "steuern" to Regex(
            "(?i)\\btax(es|ation)?\\b|\\birs\\b"
        ),
        "dollar" to Regex(
            "(?i)\\bu\\.?s\\.? dollar\\b|\\bthe dollar\\b|\\bcurrenc(y|ies)\\b"
        ),
        "gesetze" to Regex(
            "(?i)\\bexecutive orders?\\b|\\bregulations?\\b|\\bderegulat\\w+|\\bpermitting (reform|bill)\\b|" +
                "\\b(signed|signing|sign) (the |this |a )?(bill|act|law)\\b|\\bbig beautiful bill\\b|\\bfarm bill\\b|" +
                "\\b(affordability|jobs|reform|relief|investment) act\\b|\\blegislation\\b|\\bshutdown\\b|\\bdebt ceiling\\b|" +
                "\\breconciliation bill\\b|\\bact of 20\\d\\d\\b"
        ),
        "branche" to Regex(
            "(?i)\\bdrug prices?\\b|\\bmedicines?\\b|\\bobesity\\b|\\bpharma(ceuticals?)?\\b|\\bsemiconductors?\\b|\\bdata cent(er|re)s?\\b|" +
                "\\bsteel\\b|\\balumin(i)?um\\b|\\bautomakers?\\b|\\bauto(mobile)? industry\\b|\\bshipbuilding\\b|\\bhousing market\\b|" +
                "\\bhome prices?\\b|\\bsoybeans?\\b|\\bfarmers\\b|\\bagricultur\\w*|\\bbanks\\b"
        ),
        "geopolitik" to Regex(
            "(?i)(?<!secretary of )(?<!department of )\\bwars?\\b|" +
                "\\b(military|missile|drone|air|terror\\w*|surprise|deadly|nuclear) attacks?\\b|" +
                "\\battacks? (on|against) (israel|iran|ukraine|russia|china|the (u\\.?s|united states|american \\w+|ships?|tankers?|bases?))\\b|" +
                "\\bmilitary\\b|\\btroops\\b|\\bmissiles?\\b|\\bnuclear\\b|\\bceasefire\\b|" +
                "\\binvasion\\b(?! of (our|the u|america|the united|the country|the border))|\\bsanctions?\\b|\\bnato\\b|\\beuropean union\\b|" +
                "\\bthe eu\\b|\\biran\\b|\\biraq\\b|\\bisrael\\b|\\bgaza\\b|\\bhamas\\b|\\brussia\\b|\\bputin\\b|\\bukraine\\b|\\bzelensky\\b|" +
                "\\bnorth korea\\b|\\bvenezuela\\b|\\bchina\\b|\\bchinese\\b|\\bxi jinping\\b|\\btaiwan\\b|\\bhormuz\\b|\\bblockade\\b|\\bairstrikes?\\b|" +
                "\\bbomb(ing|ed|s)?\\b|\\bpeace (deal|agreement|talks)\\b"
        ),
    )

    // Names that are also ordinary words, places or surnames; they do not count as companies.
    private val KEINE_FIRMA = setOf(
        "Target", "Visa", "Block", "Match", "Shell", "Gap", "Booking", "Progressive", "Travelers", "Allstate", "Southern", "Dominion",
        "Republic", "American", "General", "United", "Union", "First", "Public", "Global", "National", "Trade", "Energy", "Caterpillar",
        "Delta", "Chase", "Fox", "Sherwin", "Moody", "Marathon", "Constellation", "Ball", "Masco", "Mosaic", "Equity", "Realty", "Prudential",
        "Ross", "Waters", "Hess", "Jacobs", "Franklin", "Cooper", "Henry", "Wynn", "Nasdaq", "Dow",
    )

    // Company names for recognition: stocks of the large US indices from the catalogue, one word of at least four letters.
    fun companiesOf(): List<String> {
        val k = Catalog.loaded() ?: return emptyList()
        return k.aktien.filter { a -> a.x.any { it == "SP500" || it == "NDX" || it == "DJIA" } }
            .map { it.n.trim() }.filter { n -> n.length >= 4 && ' ' !in n && n !in KEINE_FIRMA && n.first().isUpperCase() }
            .distinct()
    }

    // Strong keywords make a post important on their own. Weak ones such as economy, military or taxes constantly occur in
    // political posts; they count only in pairs (different topics) and not in rants.
    private val STARK = Regex(
        "(?i)\\btariffs?\\b|\\bimport (taxes|tax|duties)\\b|\\bfederal reserve\\b|\\bthe fed\\b|\\bfed chair\\b|\\bpowell\\b|" +
            "\\binterest rates?\\b|\\brate cuts?\\b|\\bmortgage rates?\\b|\\bstock markets?\\b|\\bdow jones\\b|\\bs&p\\b|\\bnasdaq\\b|" +
            "\\bwall street(?! journal)\\b|\\bthe market (is|has|was|went|will|would|could)? ?(up|down|crash\\w*|soar\\w*|plung\\w*)\\b|" +
            "\\bopec\\b|\\boil prices?\\b|\\bgas(oline)? prices\\b|\\bnatural gas\\b|\\bbitcoin\\b|\\bcrypto\\b|\\bethereum\\b|\\bstablecoins?\\b|" +
            "\\bsanctions?\\b|\\bceasefire\\b|\\bmissiles?\\b|\\bairstrikes?\\b|" +
            "\\binvasion\\b(?! of (our|the u|america|the united|the country|the border))|\\bnuclear\\b|" +
            "\\btrade (deals?|wars?|deficits?|agreements?)\\b|\\bexport controls?\\b|\\brare earths?\\b|\\brecession\\b|\\binflation\\b|" +
            "\\bgdp\\b|\\bjobs report\\b|\\bunemployment\\b|\\bjobs? (numbers|data)\\b|\\bnumbers on the economy\\b|\\bism\\b|\\btroops\\b|" +
            "\\bdeclared? war\\b|\\bwar with\\b|\\b(iran|ukraine|russia|gaza) war\\b|" +
            "\\bwar (in|against) (iran|ukraine|russia|gaza|the middle east)\\b|\\bhormuz\\b|\\bblockade\\b|\\bexecutive orders?\\b|" +
            "\\bderegulat\\w+|\\bpermitting (reform|bill)\\b|\\breconciliation bill\\b|\\b(affordability|jobs) act\\b|\\bdrug prices?\\b|" +
            "\\bsemiconductors?\\b|\\bdata cent(er|re)s?\\b|\\bautomakers?\\b|\\bshipbuilding\\b|" +
            "\\b(spending|budget|funding)\\b.{0,80}\\b(military|defense)\\b|\\bmilitary (spending|budget)\\b|" +
            "\\bdefense (budget|spending)\\b"
    )

    // Endorsements always list the same points (Strong Military, Lower Taxes): never a topic
    private val EMPFEHLUNG = Regex("(?i)\\bendorsement\\b|\\bendorse\\b|\\bhas my complete\\b|\\bvote for\\b|\\bprimary (election|race|challenge\\w*)\\b|" +
        "\\bin the primary\\b|\\bre-?election\\b")

    // Rants against media and opponents mention taxes, war and the economy in passing: weak keywords do not count there
    private val POLEMIK = Regex("(?i)\\b(fake news|failing|lowlife|loser|deranged|dumocrats?|crooked|radical left|radical democrats?|disgrace|hoax|witch hunt|communists?|rinos?)\\b")

    // Advertising for shows and interviews, greetings and congratulations
    private val WERBUNG = Regex(
        "(?i)\\b(tonight at|show\\b.{0,20}\\btonight|tune in|watch (it|now|live)|must (read|see|watch)|will be (doing|interviewed|on)|interview(ed)?|" +
            "\\d{1,2}(:\\d\\d)? ?(am|pm) et)\\b"
    )
    private val GRUSS = Regex(
        "(?i)^\\W*(happy|merry|congratulations|congrats|thank you|condolences|best wishes)\\b|" +
            "\\bhappy (thanksgiving|birthday|new year|easter|fourth of july|christmas)\\b"
    )

    // Concrete market subject: tariff or sanction with a target, interest rate or tax with a rate, stock market move, commodity price, blockade
    // with a country, named law. Only then does a rant, advertising or greeting post with a strong keyword count as important.
    private val KONKRET = Regex(
        "(?i)\\b(tariffs?|sanctions?|duties|embargo)\\b.{0,30}\\b(on|against)\\b|" +
            "\\b(impos\\w+|rais\\w+|doubl\\w+|cut\\w*|lift\\w*|lower\\w*)\\b.{0,30}\\b(tariffs?|sanctions?|interest rates?|rates|taxes)\\b|" +
            "\\b\\d[\\d.,]*\\s?%.{0,40}\\b(tariffs?|rates?|taxes|tax)\\b|\\b(tariffs?|rates?|tax(es)?)\\b.{0,40}\\b\\d[\\d.,]*\\s?%|" +
            "\\b(stock markets?|stocks?|dow|nasdaq|s&p|the market)\\b.{0,60}\\b(crash\\w*|down|up|record|lost|worst|plung\\w*|soar\\w*|drop\\w*)\\b|" +
            "\\b(oil|gas(oline)?|gold|copper|bitcoin|crypto)\\b.{0,30}\\b(prices?|barrel)\\b|\\bprices?\\b.{0,20}\\b(oil|gas(oline)?|gold|bitcoin)\\b|" +
            "\\bblockade (of|on|against|around) (the )?(iran|venezuela|cuba|strait|hormuz|china|russia)\\w*|" +
            "\\b(iran|venezuela|cuba|hormuz)\\w*(’s|'s)? (naval )?blockade\\b|" +
            "\\b(affordability|jobs|reform|relief|investment) act\\b|\\bpermitting\\b|\\breconciliation bill\\b|\\bexecutive orders?\\b"
    )

    private val ERSTER_BUCHSTABE_WORT = Regex("[A-Z][a-z]+ $")
    private val PARTEI_KUERZEL = Regex("^ ?[RD]\\)")
    private val firmaRx = java.util.concurrent.ConcurrentHashMap<String, Regex>()

    // Whether the text names the company: the name or its upper-case form as a whole word. If a capitalised word precedes it
    // (Gerald Ford, Maxine Waters) or a party abbreviation follows it (Ford R), it is a person.
    private fun mentionsCompany(text: String, firma: String): Boolean {
        val rx = firmaRx.getOrPut(firma) {
            Regex("(?<![A-Za-z])(?:" + Regex.escape(firma) + "|" + Regex.escape(firma.uppercase()) + "|" +
                Regex.escape(firma.lowercase().replaceFirstChar { it.uppercase() }) + ")(?![A-Za-z])")
        }
        return rx.findAll(text).any { m ->
            !ERSTER_BUCHSTABE_WORT.containsMatchIn(text.substring(0, m.range.first)) &&
                !PARTEI_KUERZEL.containsMatchIn(text.substring(m.range.last + 1).take(4))
        }
    }

    // Keys from THEMEN and firma:Name for named companies; empty if the post has no market connection.
    fun topicsOf(text: String, firmen: List<String>): List<String> {
        if (EMPFEHLUNG.containsMatchIn(text)) return emptyList()
        val aus = ArrayList<String>()
        for ((k, rx) in THEMEN) if (rx.containsMatchIn(text)) aus += k
        for (f in firmen) if (mentionsCompany(text, f)) aus += "firma:$f"
        Regex("\\$([A-Z]{1,5})\\b").findAll(text).forEach { aus += "firma:" + it.groupValues[1] }
        val themen = aus.distinct()
        val firma = themen.any { it.startsWith("firma:") }
        // Rant, advertising and greeting posts: strong keywords too count only with a concrete market subject
        val gedaempft = POLEMIK.containsMatchIn(text) || WERBUNG.containsMatchIn(text) || GRUSS.containsMatchIn(text)
        val wichtig = if (gedaempft) firma || KONKRET.containsMatchIn(text) else STARK.containsMatchIn(text) || firma || themen.size >= 2
        return if (wichtig) themen.take(6) else emptyList()
    }

    // First sentence of the first paragraph, not shortened.
    fun deriveHeadline(text: String): String {
        val erste = text.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return Regex("^(.{25,}?[.!?])(\\s|$)").find(erste)?.groupValues?.get(1)?.trim() ?: erste
    }

    // Headlines from the archive's feed; posts without text (only image or video) and deleted ones are dropped.
    fun listEntries(xml: String, q: Rss.Quelle): List<Rss.Eintrag> {
        val firmen = companiesOf()
        return TruthArchiv.readFrom(xml).filter { !it.geloescht && it.text.isNotBlank() }.map { b ->
            Rss.Eintrag(
                titel = deriveHeadline(b.text), link = b.link, zeit = b.zeit, zusammenfassung = b.text,
                herausgeber = "Donald J. Trump", quelle = q.name, kategorien = setOf(q.kategorie), quellen = setOf(q.schluessel),
                themen = topicsOf(b.text, firmen),
            )
        }
    }
}
