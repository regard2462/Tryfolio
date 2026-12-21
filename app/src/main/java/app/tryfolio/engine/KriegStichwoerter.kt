package app.tryfolio.engine

// News category war (0.88): detection of reports about war and armed conflicts, German and English,
// without network. Serves the filter of feeds with mixed content (Rss.Quelle.nurKonflikt), the war topic tag (NewsThemen) and the
// war category in the tab „Wichtigste“ (WichtigThemen). The event „Krieg und Konflikt“ from Wichtig does not serve this purpose: it
// matches every German „war“ and the trade war.
// Economic wars and figures of speech do not count (Handelskrieg, price war, War on drugs, Weltkrieg as a look back).
object KriegStichwoerter {
    private val I = setOf(RegexOption.IGNORE_CASE)

    private const val KEIN_KRIEG = "(?<!\\b(?:trade|price|culture|cultural|tariff|currency|chip|bidding|streaming|turf|talent|star|cola|browser|format|console|cold|world|rate|tech|gender) )"

    // „war“ on its own is German („Er war dort“): in English it only counts with a companion word (the war, Ukraine war, war between)
    private const val WAR_VOR = "(the|this|that|a|an|of|against|amid|during|despite|civil|nuclear|ground|air|proxy|full-scale|ongoing|new|ending|end|stop|ukraine|gaza|iran|iranian|israel|israeli|russia|russian|sudan|yemen|syria|lebanon|iraq|congo|afghanistan|hamas|putin's|trump's)"
    private const val WAR_NACH = "(between|against|ends?|ended|escalat\\w+|strains?|grinds?|drags?|intensifi\\w+|erupts?|resum\\w+|ravag\\w+|devastat\\w+|zone|zones|dead|victims|rages|enters|continues|widens|spreads|toll|in (ukraine|gaza|iran|israel|sudan|yemen|syria|lebanon|iraq|the middle east))"

    private val EN = "(\\b$WAR_VOR wars?\\b(?! of words| on (drugs|terror|cancer|poverty|crime|christmas))|$KEIN_KRIEG\\bwars? $WAR_NACH\\b|\\bwartime\\b|\\bwarfare\\b|\\bwarplanes?\\b|\\bwarships?\\b|\\bwar crimes?\\b|\\bwar-torn\\b|" +
        "cease-?fires?|\\btruce\\b|air ?strikes?|air raids?|drone (strikes?|attacks?)|missile (strikes?|attacks?|barrage)|\\bshelling\\b|\\bshelled\\b|\\bbombard\\w*|\\bbombings?\\b|\\bbombed\\b|" +
        "\\binvasion\\b|\\binvaded\\b|front[- ]?lines?|(ground|military|major|new|renewed) offensive|offensive (in|on|against)|\\btroops\\b|\\bartillery\\b|\\bbattlefield\\b|\\bhostages?\\b|" +
        "armed conflicts?|military operation|peacekeepers|(naval|sea) mines?|peace (talks|deal|plan|agreement|negotiations)|\\bwarring\\b|" +
        "\\b(hamas|hezbollah|hizballah|houthis?|huthis?|islamic state|taliban|al-shabaab|boko haram|m23)\\b|\\bgaza\\b)"

    private val DE = "((?<![\\p{L}])[\\p{L}]*(?<!handels|preis|zoll|wirtschafts|kultur|stern|welt|kalter |kalten )krieg(?!er)[\\p{L}]*|" +
        "waffenstillstand|waffenruhe|feuerpause|(luft|raketen|drohnen|artillerie|bomben|terror|selbstmord)angriff\\w*|luftangriffe?|\\bbeschuss\\b|beschossen|bombardier\\w+|kampfhandlungen|\\bgefechte\\b|" +
        "frontlinie|\\bfront\\b|\\binvasion\\b|\\btruppen\\b|bodenoffensive|offensive (in|auf|gegen)|\\bgeiseln?\\b|bewaffnete[nr]? konflikte?|friedensverhandlungen|friedensgespr(ä|ae)che|friedenstruppen|seeminen?|" +
        "\\bhisbollah|\\bhuthi|\\bgazastreifen|\\bgaza\\b|\\bhamas\\b|islamischer staat)"

    val STARK: Regex = Regex("($EN|$DE)", I)

    // Report is about war or armed conflict: title, otherwise the first characters of the teaser
    fun isWarHeadline(titel: String, anriss: String = ""): Boolean =
        STARK.containsMatchIn(titel) || (!SENDUNG.containsMatchIn(titel) && anriss.isNotEmpty() && STARK.containsMatchIn(anriss.take(300)))

    // Whole broadcasts („Sendung vom 9. Dezember“, „heute journal vom 9.12.2026“) count only via the title: their teaser
    // lists all topics of the broadcast
    private val SENDUNG: Regex = Regex("\\b(sendung|ausgabe|folge) vom\\b|\\bvom \\d{1,2}\\.", I)

    // Signal words that the search for current news appends per conflict (ThemaNachrichten)
    const val SIGNAL_DE = "Krieg OR Angriff OR Kämpfe OR Waffenruhe OR Offensive"
    const val SIGNAL_EN = "war OR attack OR strikes OR fighting OR ceasefire OR offensive"
}
