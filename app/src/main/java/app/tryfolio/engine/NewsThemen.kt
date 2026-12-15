package app.tryfolio.engine

// Themen-Marken fuer Nachrichten (0.81): eine einfache Schlagwort-Einordnung aus Titel und Anriss, ohne Netz und ohne Modell,
// Deutsch und Englisch. Jedes Thema hat mehrere Merkmale (Schlagwortgruppen). Ein Treffer im Titel zaehlt zwei Punkte, ein
// Treffer im Anriss einen; schwache Merkmale zaehlen auch im Titel nur einen. Eine Marke gibt es ab zwei Punkten, also bei
// einem starken Merkmal im Titel oder bei zwei verschiedenen Merkmalen. Hoechstens zwei Marken je Meldung, die mit den
// meisten Punkten; lieber keine als eine falsche.
object NewsThemen {
    enum class Thema { QUARTALSZAHLEN, UEBERNAHMEN, ZINSEN, KRIEG, REGULIERUNG, CHIPS_KI, FINANZIERUNG, ROHSTOFFE, KRYPTO, BANKEN, ANALYSEN }

    const val MAX_MARKEN = 2
    private const val SCHWELLE = 2
    private const val ANRISS_ZEICHEN = 500
    // Handelt die Schlagzeile von Konjunktur- oder Handelsdaten, ist der Anriss nur Begruendung (Handelsdefizit wegen KI-Chips):
    // ein Thema, das allein im Anriss steht, braucht dann drei Punkte statt zwei.
    private const val ANRISS_ALLEIN_MAKRO = 3

    private class M(val re: Regex, val titel: Int = 2, val anriss: Int = 1)

    // Gross- und Kleinschreibung egal
    private fun i(s: String, titel: Int = 2) = M(Regex(s, RegexOption.IGNORE_CASE), titel)

    // Gross- und Kleinschreibung zaehlt (Kuerzel wie AI, Fed, Intel)
    private fun g(s: String, titel: Int = 2) = M(Regex(s), titel)

    // Banken (0.88): eigene Merkmale. Zentralbanken, Weltbank und aehnliche Namen zaehlen nicht; Bankhaeuser allein sind schwach.
    // ANALYSEN hat keine Merkmale im Text: die Marke kommt von der Quelle (Blogs und Briefe, NewsThemenCache).
    private val BANKEN_REGELN = listOf(
        i("(?<!central )(?<!world )(?<!food )(?<!blood )(?<!development )\\b(banks|banking|lenders)\\b|\\bbank\\s+(stocks|shares|earnings|lenders|failures?|runs?|capital)\\b|\\bwall\\s+street\\s+(banks|lenders)\\b"),
        i("\\b(basel|capital\\s+(ratios?|requirements?|buffers?)|stress\\s+tests?|deposit\\s+(outflows?|insurance|flight)|loan\\s+losses|credit\\s+losses|net\\s+interest\\s+(income|margin))\\b"),
        i("(?<![\\p{L}])(banken|bankaktien|bankenaufsicht|bankenrettung|kreditinstitute?|sparkassen?|volksbanken?|eigenkapitalquote|kapitalpuffer|stresstests?)(?![\\p{L}])"),
        g("\\b(JPMorgan|Goldman|Morgan\\s+Stanley|Citigroup|Wells\\s+Fargo|Deutsche\\s+Bank|Commerzbank|UBS|HSBC|Barclays|BNP|Santander|UniCredit)\\b", titel = 1),
    )

    private val MAKRO_TITEL = Regex(
        "\\b(trade\\s+(deficit|surplus|balance|gap)|current\\s+account|jobs?\\s+report|payrolls?|unemployment|jobless|inflation|consumer\\s+(prices?|spending|confidence|sentiment)|retail\\s+sales|gdp|economic\\s+growth|housing\\s+(starts|market)|industrial\\s+production|cpi|ppi)\\b" +
            "|handelsbilanz|handelsdefizit|handels(ü|ue)berschuss|au(ß|ss)enhandel|arbeitslosen|arbeitsmarkt|inflationsrate|verbraucherpreise|konsumklima|einzelhandelsums(ä|ae)tze|wirtschaftswachstum|(?<![\\p{L}])bip(?![\\p{L}])|bruttoinlandsprodukt|industrieproduktion",
        RegexOption.IGNORE_CASE,
    )

    private val REGELN: List<Pair<Thema, List<M>>> = listOf(
        Thema.QUARTALSZAHLEN to listOf(
            // earnings, aber nicht als Einkommen (median earnings, average earnings)
            i("(?<!median )(?<!average )(?<!weekly )(?<!hourly )(?<!real )(?<!mean )\\bearnings\\b"),
            i("\\b(quarterly\\s+(results|profits?|revenues?|sales)|q[1-4]\\s+(results|revenues?|profits?|sales)|(first|second|third|fourth)[- ]quarter\\s+(results|profits?|revenues?|sales)|full[- ]year\\s+(results|profits?|revenues?|sales)|half[- ]year\\s+(results|profits?)|profit\\s+warning)\\b"),
            i("\\b(raises?|lifts?|cuts?|lowers?|reaffirms?|confirms?|withdraws?|slashes?|trims?)\\s+(its\\s+|their\\s+|full[- ]year\\s+|annual\\s+|sales\\s+|profit\\s+|revenue\\s+)*(guidance|outlook)\\b"),
            i("quartalszahlen|quartalsbilanz|quartalsergebnis|quartalsgewinn|quartalsumsatz|gesch(ä|ae)ftszahlen|jahreszahlen|halbjahreszahlen|neunmonatszahlen|jahresergebnis|halbjahresbilanz|gewinnwarnung|rekordgewinn|rekordumsatz|q[1-4][- ]zahlen|(hebt|senkt|bekräftigt|best(ä|ae)tigt|kappt)\\s+(die\\s+|seine\\s+|ihre\\s+)?(jahres)?prognose|prognose\\s+(angehoben|gesenkt|gekappt)|(quartal|halbjahr|gesch(ä|ae)ftsjahr)\\w*\\W+(\\w+\\W+){0,8}(prognose|ausblick)|(prognose|ausblick)\\W+(\\w+\\W+){0,8}(quartal|halbjahr)"),
            i("\\b(beats?|misses?|tops?|trails?|exceeds?)\\s+(\\w+\\s+){0,2}(estimates?|expectations?|forecasts?|consensus)\\b|\\bnet\\s+(income|loss)\\b|\\b(revenue|profit|sales)\\s+(rises?|falls?|jumps?|drops?|climbs?|declines?|surges?|slumps?)\\b|\\bEPS\\b", titel = 1),
            i("(umsatz|gewinn|ergebnis)\\s+(steigt|sinkt|bricht|w(ä|ae)chst|springt|legt|schrumpft)|gewinnsprung|gewinneinbruch|(ü|ue)bertrifft\\s+(die\\s+)?erwartungen|verfehlt\\s+(die\\s+)?erwartungen|\\b(erstes|zweites|drittes|viertes)\\s+quartal", titel = 1),
        ),
        Thema.UEBERNAHMEN to listOf(
            // Machtuebernahme, Kernfusion und Konfusion zaehlen nicht
            i("\\b(acquires?|acquired|acquisition|acquisitions|takeover|take[- ]over|mergers?|buyout|buy[- ]out|demerger|spin[- ]?off)\\b"),
            i("\\b(agrees?|agreed|plans?|moves?|set)\\s+to\\s+(buy|acquire|merge\\s+with)\\b|\\bto\\s+acquire\\b|\\bmerge\\s+with\\b|\\b(bids?|offers?)\\s+(\\S+\\s+){0,3}(for|to\\s+acquire)\\b"),
            i("(?<!macht)(?<!amts)(?<!regierungs)(?<!kern)(?<!geschäfts)(ü|ue)bernahme|(?<![\\p{L}])fusion(?!s?reaktor|s?forschung|s?energie|s?kraftwerk)|fusioniert|fusionieren|zusammenschluss|abspaltung|aufkauf|(ü|ue)bernimmt\\s+(den\\s+|die\\s+|das\\s+)?(konkurrent|rivalen|wettbewerber|hersteller|anbieter)|kauft\\s+(den\\s+)?(konkurrent|rivalen|wettbewerber)"),
        ),
        Thema.ZINSEN to listOf(
            i("\\b(interest\\s+rates?|rate\\s+(cuts?|hikes?|decisions?)|monetary\\s+policy|central\\s+banks?|FOMC|Federal\\s+Reserve|bank\\s+of\\s+(england|japan|canada)|ecb)\\b"),
            g("\\bFed\\b(?!\\s+up)"),
            i("leitzins|zinsentscheid|zinssenkung|zinserh(ö|oe)hung|zinswende|zinspolitik|zinsniveau|(?<![\\p{L}])zinsen?(?![\\p{L}])|notenbank|zentralbank|(?<![\\p{L}])ezb(?![\\p{L}])|bundesbank|geldpolitik"),
        ),
        // Krieg und bewaffneter Konflikt (KriegStichwoerter): ein Treffer im Titel genuegt, im Anriss allein braeuchte es zwei Merkmale
        Thema.KRIEG to listOf(
            M(KriegStichwoerter.STARK),
        ),
        Thema.REGULIERUNG to listOf(
            i("\\b(regulat(ion|ions|or|ors|ory)|antitrust|competition\\s+(authority|watchdog|regulator))\\b"),
            i("\\b(sanctions?|tariffs?|export\\s+(controls?|bans?|restrictions?)|trade\\s+war)\\b"),
            i("\\b(lawmakers?|legislation|white\\s+house|senate|parliament|european\\s+commission|FTC|DOJ|justice\\s+department)\\b"),
            i("regulierung|regulierer|aufsichtsbeh(ö|oe)rde|finanzaufsicht|bafin|kartellamt|kartellverfahren|kartellstrafe|wettbewerbsh(ü|ue)ter|exportkontrollen|exportverbot"),
            i("sanktionen|(?<![\\p{L}])z(ö|oe)lle(?![\\p{L}])|strafz(ö|oe)lle|handelsstreit|gesetzentwurf|bundestag|bundesregierung|eu-kommission|eu-parlament|wei(ß|ss)es\\s+haus"),
        ),
        Thema.CHIPS_KI to listOf(
            g("\\b(AI|KI|GPUs?|LLMs?)\\b|\\bA\\.I\\."),
            i("artificial\\s+intelligence|k(ü|ue)nstliche\\s+intelligenz|machine\\s+learning|maschinelles\\s+lernen|chatgpt|large\\s+language|(language|sprach)\\s*models?|sprachmodell|chatbots?|gpt-?\\d"),
            // Firmennamen allein sind schwach: ein Börsengang oder Token von Anthropic ist keine KI-Meldung
            i("\\b(openai|anthropic|deepseek)\\b", titel = 1),
            i("chipmakers?|chip\\s+makers?|chip\\s+(stocks|shares|giant|designer|export|shortage|war|rules|curbs|controls|restrictions|sales|demand|suppliers?|bans?)|semiconductors?|halbleiter|chiphersteller|\\bnvidia\\b|\\btsmc\\b|\\basml\\b"),
            i("optoelectronic\\w*|photonics?|optical\\s+(transceivers?|networking|interconnects?|components)|optoelektronik"),
            g("\\b(AMD|Intel|Broadcom|Qualcomm)\\b"),
            i("\\bdata\\s+cent(er|re)s?\\b|datacenter|rechenzentr(um|en)", titel = 1),
        ),
        Thema.FINANZIERUNG to listOf(
            i("\\b(ipos?|initial\\s+public\\s+offering|goes?\\s+public|going\\s+public|files?\\s+for\\s+(an\\s+)?ipo|direct\\s+listing|spacs?)\\b|b(ö|oe)rsengang|b(ö|oe)rsendeb(ü|ue)t|erstnotiz|b(ö|oe)rsenneuling"),
            i("\\b(funding\\s+rounds?|series\\s+[a-f]\\b|seed\\s+(round|funding)|pre-?seed|venture\\s+(capital|funding)|venture-backed)|(raises?|raised|secures?|secured)\\s+[\\u0024€£]\\s?[\\d.,]+|valuation\\s+of\\s+[\\u0024€£]"),
            i("finanzierungsrunde|wagniskapital|risikokapital|kapitalspritze|sammelt\\s+[\\d.,]+\\s*(mio|mrd|millionen|milliarden)\\s+(euro|dollar)"),
            i("\\b(unicorn|fundraising)\\b|kapitalerh(ö|oe)hung", titel = 1),
        ),
        Thema.ROHSTOFFE to listOf(
            i("\\b(crude\\s+oil|crude\\s+(prices?|futures)|oil\\s+(prices?|futures|output|production|market|supply)|brent|opec\\+?|natural\\s+gas|lng|gas\\s+prices?|energy\\s+(prices?|crisis|market))\\b|price\\s+of\\s+(oil|gas)\\b"),
            g("\\bWTI\\b"),
            i("\\b(commodit(y|ies)|copper|lithium(?![- ]ion)|uranium|(gold|silver|wheat|cocoa|coffee|sugar|corn)\\s+(prices?|futures)|price\\s+of\\s+(gold|copper))\\b"),
            i("(?<![\\p{L}])(ö|oe)lpreis|roh(ö|oe)l|erd(ö|oe)l|erdgas|gaspreis|energiepreis|strompreis|rohstoff|kupfer|lithium(?![- ]?ion)|(?<![\\p{L}])uran(?![\\p{L}])|goldpreis|silberpreis|weizenpreis|opec|f(ö|oe)rdermenge"),
        ),
        Thema.KRYPTO to listOf(
            i("\\b(bitcoin|ethereum|solana|xrp|dogecoin|stablecoins?|altcoins?)\\b|krypto(?!graf|log|nit)\\w*|bitcoin"),
            i("\\bcrypto(currenc(y|ies)|\\s+(market|markets|exchange|exchanges|firm|industry|prices?|assets?|lender|miners?|token|tokens))?\\b"),
            i("\\b(defi|nfts?)\\b"),
            // Börsennamen allein sind schwach
            i("\\b(binance|coinbase)\\b", titel = 1),
            i("\\b(tokens?|wallets?)\\b", titel = 1),
            i("\\b(blockchain|web3|digital\\s+assets?|tokeniz\\w+)\\b|digitale\\s+verm(ö|oe)genswerte", titel = 1),
        ),
    ) + (Thema.BANKEN to BANKEN_REGELN)

    // Regulierung bei Beitraegen des Praesidenten: Zoelle, Sanktionen, Weisses Haus und Senat stehen dort in fast jedem Beitrag und
    // haben ihre eigenen Themen (TruthNews); die Marke gilt nur bei echter Regulierung und Gesetzgebung.
    private val REGULIERUNG_TRUMP = listOf(
        i("\\b(regulat(ion|ions|or|ors|ory)|antitrust|legislation|executive\\s+orders?)\\b"),
    )

    // Marken der Meldung: nach Punkten absteigend, bei Gleichstand in der Reihenfolge der Themen; leer, wenn nichts sicher passt.
    // trump: Beitrag des Praesidenten auf Truth Social (engere Regulierung).
    fun themen(titel: String, anriss: String = "", trump: Boolean = false): List<Thema> {
        val kurz = anriss.take(ANRISS_ZEICHEN)
        val minAnrissAllein = if (MAKRO_TITEL.containsMatchIn(titel)) ANRISS_ALLEIN_MAKRO else SCHWELLE
        val regeln = if (trump) REGELN.map { (t, m) -> if (t == Thema.REGULIERUNG) t to REGULIERUNG_TRUMP else t to m } else REGELN
        // Punkte gesamt und Punkte nur aus dem Titel je Thema
        val alle = regeln.map { (thema, merkmale) ->
            var p = 0
            var pt = 0
            for (m in merkmale) when {
                m.re.containsMatchIn(titel) -> { p += m.titel; pt += m.titel }
                kurz.isNotEmpty() && m.re.containsMatchIn(kurz) -> p += m.anriss
            }
            Triple(thema, p, pt)
        }.filter { it.second >= SCHWELLE && (it.third > 0 || it.second >= minAnrissAllein) }
        // Ein Thema, das nur mit Hilfe des Anrisses oder schwacher Namen die Schwelle erreicht, tritt hinter ein Thema zurück,
        // das der Titel allein trägt (Börsengang von Anthropic: Finanzierung, nicht Chips und KI).
        val titelThemen = alle.filter { it.third >= SCHWELLE }
        val punkte = if (titelThemen.isEmpty()) alle else alle.filter { it.third >= SCHWELLE }
        return punkte.sortedByDescending { it.second }.take(MAX_MARKEN).map { it.first }
    }
}
