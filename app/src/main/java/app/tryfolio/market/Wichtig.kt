package app.tryfolio.market

import kotlin.math.abs
import kotlin.math.floor

// Important headlines. Points by type of event, bonuses for relation to the portfolio and broad coverage,
// deductions for speculation, previews and explainer pieces. Marked from SCHWELLE points, at most two per story,
// at most ANTEIL of the list in total, without a minimum share. With the built-in feeds that is 10 to 20 percent
// on an ordinary day.
object Wichtig {

    const val SCHWELLE = 5
    const val ANTEIL = 0.20
    // One headline per story (5.94): the same news in different wording does not appear twice.

    data class Bewertung(val punkte: Int, val gruende: List<String>)

    private val I = setOf(RegexOption.IGNORE_CASE)

    // Sites with buy lists, price targets and crypto advertising are never important.
    private val SCHWACHE_HERAUSGEBER = listOf(
        "fool.com", "247wallst.com", "beincrypto.com", "coinspeaker.com", "ccn.com", "cryptonews.com", "unchainedcrypto.com",
        "investorplace.com", "investorshub.advfn.com", "insidermonkey.com", "zacks.com", "gurufocus.com", "simplywall.st",
        "u.today", "coingape.com", "benzinga.com", "motley fool", "insider monkey", "simply wall st", "24/7 wall st.",
    )

    // Guides, buy lists, speeches, interviews, daily round-ups, price targets.
    private val RAMSCH = Regex(
        "(\\bto buy\\b|buy right now|better buy|\\bi'd buy\\b|stocks? to (own|watch|hold)|could be worth|hand over fist|watch these|" +
            "buy, sell,? or hold|\\bmillionaire|passive income|\\bparabolic\\b|\\bshould i\\b|\\bi'm\\b|\\bi am\\b|\\bmy\\b|^i |" +
            "here's (why|how|what|the|where|a few)|what to know|how to\\b|\\btips\\b|in charts|in one chart|explained|\\bby the numbers\\b|" +
            "jetzt kaufen|so reagiert|droht jetzt|warnsignale|was das für .* bedeutet|^darum|das steckt dahinter|tipps|so funktioniert|" +
            "was bedeutet|lists .* (estate|home|mansion)|\\bestate for \\$|questionnaire|keynote|\\bspeech\\b|\\brede\\b|remarks by|interview|" +
            "anlagedepot|depot-update|\\bmein(e|en|em)?\\b|best .{0,30}\\bdeals\\b|\\b(cyber monday|black friday|black-friday|cyber week) (deals|sale|angebote|preis|rabatt)|key takeaways|untapped|% günstiger|% weniger|rabatt|daily news|tägliche nachrichten|data portal|datenportal|^update wirtschaft|wirtschaft vor acht|discount rate meetings|" +
            "great recession|große rezession|analyse-flash|price target|kursziel|upgrades?\\b|downgrades? .* to (buy|sell|hold|neutral))", I,
    )
    private val PRESSEMITTEILUNG = Regex(
        "\\bg/t\\b|\\bdrill|exploration|\\bcommences\\b|\\bidentifies\\b|\\bdefines\\b|\\bpea\\b|preliminary production|" +
            "workover|bohranlagen|^\\d+ [A-Za-z ]+ stocks\\b|\\bprospect\\b|\\bdeposit\\b|\\bclaims?\\b.*\\bproject\\b", I,
    )
    // Celebrity, culture, sport and miscellaneous news are never important unless they have a market, economic or
    // geopolitical connection. Death notices count only for heads of state and government, central bankers and corporate leaders.
    // They remain visible in the list under „Alle“, only the selection „Wichtigste“ does not take them.
    private val SPORT = Regex(
        "(fußball|fussball|\\bfootball\\b|\\bsoccer\\b|bundesliga|champions league|europa league|premier league|la liga|serie a\\b|ligue 1|" +
            "\\bnba\\b|\\bnfl\\b|\\bnhl\\b|\\bmlb\\b|\\bmls\\b|\\bfifa\\b|\\buefa\\b|\\bdfb\\b|formel 1|formula (1|one)|\\bf1\\b|\\bmotogp\\b|tennis|wimbledon|" +
            "olympi|world cup|weltmeisterschaft|europameisterschaft|weltmeister|\\bgrand slam|super bowl|tour de france|handball|basketball|baseball|" +
            "eishockey|ice hockey|\\bcricket\\b|\\brugby\\b|\\bboxing\\b|\\bboxen\\b|\\bufc\\b|\\bpga\\b|golfer|golfturnier|marathon|leichtathletik|" +
            "bayern münchen|borussia|\\bbvb\\b|real madrid|fc barcelona|atletico madrid|manchester (city|united)|liverpool fc|chelsea|arsenal|tottenham|" +
            "juventus|inter mailand|ac mailand|paris saint-germain|\\bpsg\\b|lakers|clippers|celtics|warriors|knicks|yankees|dodgers|red sox|" +
            "\\bplayoffs?\\b|transfer window|transferperiode|ablösesumme|trainer|\\bcoach\\b|torjäger|stürmer|torwart|goalkeeper|\\bstriker\\b|" +
            "league title|meisterschaft|\\bderby\\b|spielstand|\\bpunktspiel|\\bsport\\b|athlet|olympiasieger|gold medal|goldmedaille)", I,
    )
    private val KULTUR = Regex(
        "(popmusik|\\bpopstar|rockband|rockstar|\\bsänger|schauspieler|\\bactor\\b|\\bactress\\b|\\bsinger\\b|\\brapper\\b|\\bband\\b|beach boys|" +
            "\\bgrammy|\\boscars?\\b|\\bemmys?\\b|golden globe|\\bbafta|film festival|filmfestival|berlinale|\\bcannes\\b|box office|kinofilm|\\bmovies?\\b|" +
            "\\balbum\\b|konzert|\\bconcert\\b|\\btournee|\\btv (series|show)|tv-serie|\\bnetflix-serie|reality-tv|reality show|dschungelcamp|\\bbachelor|big brother|\\bgntm\\b|" +
            "\\bpromi|celebrity|\\bcelebs?\\b|royals?\\b|\\bprinz|\\bprince\\b|princess|prinzessin|hochzeit|\\bwedding\\b|scheidung|\\bdivorce\\b|" +
            "horoskop|horoscope|\\blotto\\b|lottery|jackpot|\\brezept|\\brecipe|\\bkomiker|comedian|regisseur|musiker|" +
            "bestsellerliste|bestseller list|schlager|\\bhip-?hop\\b|\\bpodcaster|influencer|\\bkardashian|taylor swift|\\bbeyoncé)", I,
    )
    private val TODESMELDUNG = Regex(
        "(ist tot\\b|\\btot\\b|gestorben|stirbt|verstorben|\\bdies at\\b|\\bdies aged\\b|\\bdies,|has died|dead at|passed away|\\bis dead\\b|" +
            "death of|tod von|\\bnachruf|obituary|trauer um)", I,
    )
    private val GROSSFIRMA_RX = Regex(GROSSFIRMA, I)
    private val AMTSTRAEGER = Regex(
        "(präsident|president|prime minister|premier\\b|ministerpräsident|kanzler|chancellor|\\bking\\b|könig|\\bqueen\\b|königin|papst|\\bpope\\b|" +
            "staatschef|head of state|regierungschef|notenbank|central bank|zentralbank|fed chair|\\bgouverneur|governor|\\bceo\\b|konzernchef|" +
            "vorstandschef|vorstandsvorsitz|chairman|firmengründer|unternehmensgründer|milliardär|billionaire|finanzminister|außenminister)", I,
    )
    // Connection to market, economy or geopolitics: then the news remains eligible for scoring, even with a celebrity or sport word.
    private val MARKTBEZUG = Regex(
        "(\\bdow\\b|s&p 500|nasdaq|\\bdax\\b|wall street|börsen|stock markets?|aktienm[aä]rkt|bitcoin|krypto|crypto|ölpreis|\\boil prices?\\b|\\bopec|" +
            "anleihen|\\byields?\\b|renditen|treasur|inflation|zinsen|leitzins|interest rates?|rezession|recession|konjunktur|\\bgdp\\b|\\bbip\\b|" +
            "volkswirtschaft|bundesbank|finanzsystem|financial system|finanzstabilität|zentralbank|economy|\\bwirtschaft\\b|currency|währung|\\bnotenbank|central bank|\\bfed\\b|\\bezb\\b|\\becb\\b)", I,
    )
    private val GEOPOLITIK = Regex(
        "(ceasefire|waffenstillstand|\\bwar (in|on|with|against)\\b|krieg (in|gegen|um)\\b|ukrain|\\bgaza|israel|\\biran\\b|russland|\\brussia|\\bnato\\b|" +
            "sanktion|sanction|embargo|hormus|hormuz|\\bmissile|luftangriff|airstrike|invasion of|einmarsch|handelskrieg|trade war|\\btariffs?\\b|\\bzölle\\b)", I,
    )
    private val GESCHAEFT = Regex(
        "(acquisition|\\bacquires?\\b|to acquire|merger|takeover|übernahme|übernimmt|\\bipo\\b|börsengang|bankrupt|insolvenz|\\bearnings\\b|quartalszahlen|" +
            "rekordgewinn|profit warning|gewinnwarnung|guidance|stake sale|tender offer|\\blayoffs\\b|stellenabbau|shares (rise|fall|jump|slump|tumble)|aktie (steigt|fällt|bricht))", I,
    )

    // Consumer and miscellaneous news (regional recalls, food warnings, lottery, everyday weather, police) and
    // clickbait titles. Recalls count only if a well-known corporation or a large production series is affected.
    private val VERMISCHT = Regex(
        "(rückruf|\\brecall|zurückgerufen|\\bruft\\b.{0,60}\\bzurück|(warnt|warnung|warnen)\\b.{0,30}(betrug|betrüger|phishing|abzocke|verbraucher|lebensmittel|produkte?\\b)|lebensmittelwarnung|produktwarnung|salmonell|listerien|" +
            "food recall|\\bwarns? (consumers|shoppers|customers)|\\blotto\\b|eurojackpot|\\bwetter\\b|unwetter|weather forecast|blaulicht|polizei|" +
            "\\bpolice\\b|festgenommen|verhaftet|\\barrested\\b|\\bjailed\\b|sentenced to|\\bvermisst\\b|\\bmord\\b|\\bmurder\\b|\\bhoroskop)", I,
    )
    private val KLICKKOEDER = Regex(
        "(hat es in sich|\\bdoch dann\\b|das steckt dahinter|sie werden nicht glauben|nicht zu fassen|was dann passiert|ist der wahnsinn|" +
            "you won't believe|you wont believe|here's why|here's what happens|what happens next|will shock you|jeder sollte (das )?wissen)", I,
    )
    private val RUECKRUF = Regex("(rückruf|\\brecall|zurückgerufen|\\bruft\\b.{0,60}\\bzurück)", I)
    private val KONZERN = Regex(
        "(konzern|autobauer|automobilhersteller|automaker|carmaker|börsennotiert|\\d[\\d.,]*\\s?(millionen|million|mio\\.?)\\s(autos|fahrzeuge|geräte|cars|vehicles|units|devices|jets|flugzeuge))", I,
    )

    // Whether the headline is celebrity, culture, sport or miscellaneous without a market, economic or geopolitical connection.
    fun isShowBusiness(t: String): Boolean {
        val tod = TODESMELDUNG.containsMatchIn(t)
        if (RUECKRUF.containsMatchIn(t) && (GROSSFIRMA_RX.containsMatchIn(t) || KONZERN.containsMatchIn(t)) && !SPORT.containsMatchIn(t) && !KULTUR.containsMatchIn(t)) return false
        val thema = SPORT.containsMatchIn(t) || KULTUR.containsMatchIn(t) || tod || VERMISCHT.containsMatchIn(t) || KLICKKOEDER.containsMatchIn(t)
        if (!thema) return false
        if (tod && AMTSTRAEGER.containsMatchIn(t) && !SPORT.containsMatchIn(t) && !KULTUR.containsMatchIn(t)) return false
        return !(MARKTBEZUG.containsMatchIn(t) || GEOPOLITIK.containsMatchIn(t) || GESCHAEFT.containsMatchIn(t))
    }
    private val ERKLAERSTUECK = Regex("(^analysis:|^analyse:|^kommentar|^opinion|^meinung|^column|\\bcommentary\\b)", I)
    private val VORSCHAU = Regex(
        "(\\bexpected to\\b|\\bahead of\\b|\\bawait|\\bpreview\\b|what to expect|vor den zahlen|\\bdürfte\\b|" +
            "options market expects|set to report|is said to|sollen? .* werden)", I,
    )
    // May as a month does not count, e.g. in May or May 2026.
    private val VERMUTUNG = Regex("(\\bcould\\b|\\bmight\\b|(?<!\\bin )\\bmay\\b(?!\\s*\\d)|könnte|würde|\\bwould\\b|\\bif\\b|reportedly|\\brumou?r|gerücht)", I)
    private val ERWOGEN = Regex("(\\bconsiders?\\b|erwägt|\\bweighs\\b|\\bplans? to\\b|\\bplant\\b)", I)

    private const val ZB = "(fed\\b|federal reserve|fomc|ecb|ezb|bank of england|\\bboe\\b|snb|nationalbank|bank of japan|\\bboj\\b|central bank|notenbank|zentralbank|pboc)"
    private const val MARKT = "(dow\\b|s&p|nasdaq|dax\\b|mdax|stoxx|nikkei|kospi|hang seng|ftse|wall street|börsen|stock markets?|aktienm[aä]rkt|" +
        "global stocks|bitcoin|ether|krypto|crypto|gold\\b|silber|silver|\\boil\\b|ölpreis|öl\\b|brent|crude|dollar|euro\\b|yen\\b|anleihen|" +
        "bonds?|yields?|renditen|treasur|tech\\b|techwerte|technolog|chip|halbleiter|banks|banken|sector|sektor)"
    private const val GROSSFIRMA = "(apple|microsoft|nvidia|amazon|alphabet|google|meta\\b|tesla|tsmc|taiwan semiconductor|broadcom|berkshire|" +
        "jpmorgan|exxon|walmart|eli lilly|novo nordisk|asml|\\bsap\\b|siemens|allianz|lvmh|samsung|aramco|openai|anthropic|spacex|lufthansa|" +
        "volkswagen|mercedes|\\bbmw\\b|deutsche bank|\\bbayer(?!n)|basf|airbus|rheinmetall|telekom|kroger|intel\\b|amd\\b|oracle|netflix|coreweave|" +
        "unicredit|commerzbank|blackrock|citigroup|hsbc|barclays|bnp paribas|santander|infineon|generali|deutsche börse|palantir|unitedhealth|visa\\b|mastercard|boeing|\\bvw\\b|toyota|\\bford\\b|stellantis|porsche|\\bhonda\\b|hyundai|unilever|pfizer|\\bbosch\\b|goldman|morgan stanley|nestlé|nestle|roche|novartis|ubs\\b|shell\\b|bp\\b|totalenergies)"
    private val STARKE_BEWEGUNG = Regex(
        "(sell-?off|selloff|\\brout\\b|ausverkauf|abverkauf|\\bcrash|kurssturz|kurseinbruch|bricht ein|stürzt|plung|plummet|tumbl|" +
            "\\bsinks?\\b|slump|\\bsoar|record high|all-time high|rekordhoch|allzeithoch|correction territory|bear market|bärenmarkt|" +
            "absacken|sackt ab|liquidation|milestone|einbrech|einbruch|unter druck|worst (month|week|day|year)|best (month|week|day)|" +
            "biggest ever|biggest (one-day|single-day)|\\bdives?\\b|freefall|free fall|abstürz)", I,
    )
    private val BEWEGUNG = Regex("(rise|rises|rose|fall|falls|fell|drop|drops|gain|gains|climb|jump|slide|slides|steig|fäll|fiel|sink|legt zu|verliert|gewinnt)", I)
    private val LAENDER_GROSS = Regex("(u\\.?s\\.?\\b|us-|america|euro|germany|deutschland|deutsche|german|uk\\b|britain|british|china|chines|japan|swiss|schweiz)", I)
    private val LAENDER_KLEIN = Regex(
        "(india|indien|indonesia|philippin|brazil|brasilien|mexico|mexiko|turkey|türkei|argentin|south africa|südafrika|nigeria|vietnam|" +
            "thailand|malaysia|pakistan|egypt|ägypten|kenya|colombia|chile|peru)", I,
    )
    // Word boundaries: no „öl“ in Köln or Zölle, no „nato“ in Senator, no „iran“ in Tirana, no „russ“ in Russell.
    private const val KRIEG_KONTEXT = "(\\biran(ian|isch\\w*)?\\b|israel|\\bruss(ia|ian|isch\\w*|land)|ukrain|\\bchina\\b|\\bchines|taiwan|korea|hormuz|hormus|huthi|houthi|aramco|" +
        "saudi|tanker|warship|kriegsschiff|\\brefiner|raffiner|pipeline|military|militär|missile|rakete|\\bdrones?\\b|drohne|\\bnato\\b|\\boil\\b|\\böl\\b|ölpreis|ölfeld)"

    // Attack as an event: „attack“ and „strike“ only as nouns or with „on“ and „against“ (not „Trump attacks Senator“,
    // not „strike a deal“), German also in compounds (Raketenangriff).
    private const val ANGRIFF = "(\\battacks?\\s+(on|against)\\b|\\b(an?|the|new|deadly|major|massive|overnight|fresh|renewed|military|drone|missile|air|surprise|retaliatory)\\s+attacks?\\b|" +
        "\\b(air|missile|drone|military|retaliatory)\\s?strikes?\\b|\\b(struck|launched)\\b|\\bdrohnen?\\s(treffen|trafen|greifen)|\\bstrikes?\\s+(on|against)\\b|angriff|beschuss|beschossen)"

    private class Ereignis(val punkte: Int, val name: String, val rx: Regex)

    private val EREIGNISSE = listOf(
        Ereignis(7, "Eilmeldung", Regex("(eilmeldung|\\bbreaking\\b)", I)),
        Ereignis(7, "Zinsentscheid", Regex(
            "(zinsentscheid|monetary policy decision|geldpolitische beschlüsse|fomc statement|bank rate (maintained|reduced|increased|cut|raised)|" +
                "geldpolitische lagebeurteilung|monetary policy assessment|" + ZB + ".{0,40}\\b(cuts?|raises?|hikes?|holds?|keeps?|leaves?|lowers?|" +
                "senkt|erhöht|belässt|hebt)\\b.{0,30}\\b(rates?|zins|zinsen|leitzins|interest)|leitzins.{0,30}\\b(gesenkt|erhöht|unverändert))", I,
        )),
        Ereignis(6, "Konjunkturdaten", Regex(
            "(inflationsrate|verbraucherpreise|consumer prices?|\\bcpi\\b|inflation (rate|rises|rose|falls|fell|jumps|eases|cools|accelerates|hits)|" +
                "retail inflation|payrolls|jobs report|unemployment rate|arbeitslos|\\bgdp\\b|\\bbip\\b|economy (grew|shrank|contracted|expanded)|" +
                "wirtschaft (wächst|schrumpft)|recession|rezession|gross domestic product|personal income and outlays|\\bpce\\b|ifo-|ifo |einkaufsmanager|\\bpmi\\b)", I,
        )),
        Ereignis(5, "Konjunkturdaten", Regex(
            "(producer prices|\\bppi\\b|erzeugerpreise gewerblicher|großhandelspreise|retail sales|einzelhandelsumsatz|" +
                "unternehmensinsolvenzen|handelsüberschuss|trade (surplus|deficit))", I,
        )),
        Ereignis(6, "Krieg und Konflikt", Regex(
            "((?<!\\b(price|bidding|culture|streaming|turf|talent|star|guitar|console|browser|cola|format) )\\bwars?\\b(?! of words)|air raids?|luftangriffe|seemine|naval mine|sea mine|strait of hormuz|straße von hormus|peacekeepers|friedenstruppen|(entsendet|sends|deploys?)\\b.{0,25}(truppen|troops|soldiers)|(?<!preis|kultur|streaming)krieg(?! der sterne)|ceasefire|waffenstillstand|invasion|blockade|airstrike|luftangriff|missile|rakete|" +
                ANGRIFF + ".{0,60}" + KRIEG_KONTEXT + "|" + KRIEG_KONTEXT + ".{0,60}" + ANGRIFF + ")", I,
        )),
        Ereignis(6, "Handelspolitik", Regex(
            "((impos|announc|rais|hik|lift|suspend|verhängt|erhöht|kündigt|setzt|verschärft|lockert|eas)\\w*.{0,40}(tariff|zoll|zölle|sanction|sanktion|embargo|export controls)|" +
                "(tariff|zoll|zölle|sanction|sanktion)\\w*.{0,30}(take effect|in kraft|imposed|verhängt|lifted|aufgehoben)|rare earths|seltene erden|export ban|exportverbot|opec)", I,
        )),
        Ereignis(3, "Handelspolitik", Regex("(tariff|\\bzoll|zölle|sanction|sanktion|embargo)", I)),
        Ereignis(5, "Finanzsystem", Regex(
            "(bank run|bank closure|bank failure|(finanzsystem|financial system|financial stability|finanzstabilität).{0,40}(risik|risk|warn)|bankenpleite|credit concerns?|kreditsorgen|bonds? tumble|anleihen.{0,20}(einbruch|fallen)|" +
                "yields? (spike|surge|near|jump|hit|soar)|renditen (steigen|springen)|junk bonds|sovereign (rating|downgrade)|herabstuf|" +
                "\\bdefault\\b|zahlungsausfall|shutdown|debt ceiling|schuldenobergrenze|staatsschulden|debt crisis|trapped by debt)", I,
        )),
        Ereignis(4, "Institution", Regex("(\\b(imf|iwf|world bank|weltbank|oecd|iea|bank for international settlements|internationale[nr]? zahlungsausgleich)\\b.{0,50}(warn|cuts?|raises?|senkt|hebt|sees|forecast|prognose))", I)),
        // „bis“ is German for „until“: the Bank for International Settlements only as BIS in capital letters
        Ereignis(4, "Institution", Regex("\\bBIS\\b.{0,50}(warn|cuts?|raises?|senkt|hebt|sees|forecast|prognose)")),
        // Systematic check against real titles (29.11.2026): what concerns investors and world events but got no points before.
        Ereignis(6, "Notenbankspitze", Regex(
            "((nachfolger|successor|designiert|nominiert|nominates?|nominated|chooses|chosen|names?|named|appoints?|appointed|soll .{0,30}werden|" +
                "set to lead|to lead|to head|to replace|steps down|tritt zurück|resigns).{0,70}" + ZB + "|" +
                ZB + ".{0,40}(chef|chefin|chair|präsident|president|governor|volkswirt).{0,60}(nachfolger|successor|designiert|nominiert|named|appointed|steps down|tritt zurück)|" +
                ZB + ".{0,60}\\b(chooses|names|picks|nominates|appoints|designates|nominiert)\\b)", I,
        )),
        Ereignis(7, "Zinsausblick", Regex(ZB + ".{0,60}(rate hikes?|rate cuts?|zinserhöhung|zinssenkung)", I)),
        Ereignis(5, "Zinsausblick", Regex("(hike rates|raise rates|cut rates|zinserhöhung|zinssenkung)", I)),
        Ereignis(5, "Wahl", Regex(
            "((?<!local |mayoral |council |school board )\\belections?\\b|parlamentswahl|präsidentschaftswahl|bundestagswahl|neuwahl|wahlsieg|[a-zäöü]+-wahl\\b|exit polls?|wahlprognose)", I,
        )),
        Ereignis(5, "Gipfel", Regex("(eu-?(sonder)?gipfel|eu summit|european council|\\bg7\\b|\\bg20\\b|nato-gipfel|eu-haushalt|eu budget)", I)),
        Ereignis(5, "Konjunkturdaten", Regex(
            "(inflation (gauge|reading|data)|preferred inflation|wholesale (prices|inflation)|großhandelspreise|" +
                "economy (unexpectedly )?(contract|expand|grow|grew|shrank|shrink)\\w*|exports? .{0,30}(surge|jump|plunge|slump|tumble|soar)\\w*|" +
                "real wages|reallöhne|konsumklima|consumer confidence|verbrauchervertrauen|\\bzew\\b|tarifeinigung|tarifabschluss|tarifstreit|" +
                "\\binflation\\b.{0,40}(lässt .{0,20}nach|steigt|sinkt|zieht an|highest|hoch|rises|falls|eases)|(record|record-high) (diesel|gas|energy) prices)", I,
        )),
        Ereignis(5, "Handelspolitik", Regex(
            "(\\b(new|latest|fresh|unveils?|unveiled)\\s+(\\w+\\s+)?(tariffs?|zölle|sanctions?|sanktionen)|tariff (hikes?|threats?)|zollstreit)", I,
        )),
        Ereignis(6, "Handelspolitik", Regex(
            "(export (restrictions|curbs|controls|rules)|tightens? .{0,30}(china|export)|chip (ban|curbs|restrictions)|halts sales)", I,
        )),
        Ereignis(5, "Katastrophe", Regex(
            "(ebola|epidemie|epidemic|cholera|mpox|marburg|" +
                "(erdbeben|earthquake|hurricane|hurrikan|taifun|typhoon|tsunami|überschwemmung\\w*|flood\\w*|waldbrand|wildfire)\\b.{0,60}" +
                "(tote\\b|dead|killed|deaths|opfer|death toll|tausende|thousands))", I,
        )),
        Ereignis(5, "Marktbewegung", Regex(
            "(\\b(stocks|shares|börsen|aktienmärkte|dax|nasdaq(-100)?|s&p 500|dow|wall street|bitcoin|us-börsen)\\b.{0,40}" +
                "\\b(fall|falls|fell|slump|slumps|tumble|tumbles|plunge|plunges|rally|rallies|surge|surges|sink|sinks|rebound|rebounds|" +
                "erholung|rally|verliert|sackt|bricht ein|schließen im plus|schließen im minus)\\b)", I,
        )),
    )
    private val UNTERNEHMEN = Regex(
        "(record (profit|revenue|quarter)|rekordgewinn|rekordumsatz|profit warning|gewinnwarnung|(cuts|raises|lowers|slashes) (its )?(guidance|forecast|outlook)|" +
            "(senkt|hebt|kappt) (die |seine |ihre )?prognose|bankrupt|chapter 11|insolvenz|\\bpleite\\b|to acquire|acquires|acquisition|merger|fusion|" +
            "\\bruft\\b.{0,40}(autos|fahrzeuge|geräte|produkte|flugzeuge).{0,20}\\bzurück|" +
            "übernahme|übernimmt|takeover|collapses|bankruptcy|insolvent|zahlungsunfähig|jobs at risk|(abbau|streichung|streichen|abbauen)\\b.{0,30}(stellen|arbeitsplätze)|\\b(cuts?|slash\\w*|eliminat\\w+|axes?)\\b.{0,30}\\bjobs\\b|\\bipo\\b|börsengang|steps down|resigns|tritt zurück|layoffs|job cuts|losing their jobs|stellenabbau|" +
            "streicht .*stellen|\\bfined?\\b|geldbuße|antitrust|kartell|\\bsued\\b|verklagt|recall|rückruf|stake sale|einstieg|tender offer|" +
            "beats? estimates|misses estimates|übertrifft|verfehlt|\\$\\d[\\d.,]* (trillion|billion)|\\d[\\d.,]* (billionen|milliarden|mrd))", I,
    )
    private val BETRAG = Regex("(\\bmilliarden\\b|\\bbillionen\\b|\\$\\s?\\d[\\d.,]*\\s?(trillion|billion|bn)|\\d[\\d.,]*\\s?(billionen|milliarden|mrd))", I)
    private val PROZENT = Regex("(\\d+(?:[.,]\\d+)?)\\s?%")

    // Feeds of central banks and authorities: count only with their own decisions and data.
    private val AMTLICH = setOf("ezb", "fed", "boe", "snb", "bbk", "destatis", "eu-kommission", "bea")

    // If a statement comes first and a question only at the end, the statement counts with a deduction, otherwise null.
    private fun stripQuestion(t: String): Pair<String, Int>? {
        if ('?' !in t) return t to 0
        val teile = t.split(Regex("(?<=[.:!])\\s+"))
        return if (teile.size >= 2 && '?' !in teile[0] && teile[0].trim().split(Regex("\\s+")).size >= 4) teile[0] to -1 else null
    }

    // Reason why a headline is never important, otherwise null.
    fun isExcludedTerm(e: Rss.Eintrag): String? {
        val t = e.titel.replace('’', '\'')
        val her = e.herausgeber.lowercase()
        if (SCHWACHE_HERAUSGEBER.any { her.endsWith(it) }) return "Herausgeber"
        if (stripQuestion(t) == null) return "Frage"
        val buchstaben = t.filter { it.isLetter() }
        if (buchstaben.length > 25 && buchstaben.count { it.isUpperCase() } > 0.6 * buchstaben.length) return "Pressemitteilung"
        if (PRESSEMITTEILUNG.containsMatchIn(t)) return "Pressemitteilung"
        if (RAMSCH.containsMatchIn(t)) return "Ratgeber"
        if (PromoMuster.matchFor(t, e.herausgeber) != null) return "Ratgeber"
        if (isShowBusiness(t)) return "Unterhaltung"
        return null
    }

    // Whether the headline is advertising (switch „Promo ausblenden“): weak publisher, guide, buy list, question in the title or
    // press release. Sport and entertainment are not included.
    fun isPromoNews(e: Rss.Eintrag): Boolean = isExcludedTerm(e).let { it == "Herausgeber" || it == "Ratgeber" || it == "Frage" || it == "Pressemitteilung" }

    private fun percentagesOf(t: String): List<Double> = PROZENT.findAll(t).mapNotNull { it.groupValues[1].replace(',', '.').toDoubleOrNull() }.toList()

    private fun affectsPortfolio(t: String, depot: List<String>): Boolean =
        depot.any { d -> isWordMatch(t, d) }

    // Tickers that are an everyday word (NOW, ALL, CAT, KEY, LOW, WELL, BIG ...): they count only with a price marker
    // ($NOW, (NOW), NYSE: NOW), never as an ordinary word.
    private val ALLTAGSKUERZEL: Set<String> = (
        "ago all and any are art bad bar bay bed bet big bit box boy buy can car cat cut day did dig due ear eat end era eye far fat few fit fix fly for fun gap gas get god got guy had has her hit hot how " +
            "ice its job joy key kid law led let lie lot low mad man map may men met mix net new nor not now oil old one our out own pay pet put ran raw red rig run say see set she sit six sky son sun tax ten " +
            "the tip top try two use van via war was way web who why win won yes yet you zip " +
            "able back bank base bear beat best bill blue boat body bond book bull call care cash city club coin cold come cool core cost dark data deal deep door down draw drop duty earn east easy edge " +
            "else even ever face fact fall fast fear feel fill film find fire firm fish five flow fold food form four free from fuel full fund gain game gate gift give glad goal gold good grow hand hard " +
            "have head hear heat help here high hold home hope host hour idea into iron item join jump just keep kind king know lack land last late lead left less life lift like line link list live load " +
            "loan lock long look loss lost love luck made main make many mark mass meet mind mine miss more most move much must name near need next nice note once only open over pace pack page paid pair " +
            "park part pass past path peak pick plan play plus pool poor port post pull pure push race rail rain rank rate read real rent rest rich ride ring rise risk road rock role roll room rule safe " +
            "sale salt same save seat seed seek seem self sell send shop show side sign site size skin slow snap soft sold some song soon sort soul spot star stay step stop such suit sure swap take talk " +
            "task team tell term test text than that them then they thin this thus time tiny told tool tour town tree trip true turn type unit upon used user vast very view vote wait walk wall want warm " +
            "wash wave weak wear week well went were west what when wide wife wild will wind wine wing wire wise wish with wood word work yard year your zero zone " +
            "die der das und mit von bei aus nur wie auch noch sie ihr wir"
        ).split(' ').toSet()

    // Names that consist of an everyday word (Target, Block, Gap, Snap ...): only in exactly this spelling and
    // together with a reference to a company or the stock.
    private val ALLTAGSNAMEN: Set<String> = setOf(
        "target", "block", "snap", "gap", "ally", "square", "match", "visa", "shell", "discover", "western", "general", "state", "united",
        "american", "national", "first", "capital", "continental", "puma", "post", "mosaic", "paramount", "best", "key", "global",
        "whirlpool", "carnival",
    )

    // Whether a term from portfolioSearchTerms is an everyday word (then a news item counts only with a reference to the company)
    fun isEverydayName(begriff: String): Boolean = !begriff.startsWith("$") && begriff.lowercase() in ALLTAGSNAMEN
    private val UNTERNEHMENSHINWEIS = Regex(
        "(\\b(corp|corporation|inc|co|ltd|plc|group|gruppe|ag|se|stock|shares?|aktie|aktien|earnings|ceo|cfo|quarter|quartal|results|ergebnis|gewinn|umsatz|revenue|sales|" +
            "layoffs|stellenabbau|prognose|outlook|guidance|ipo|dividend|dividende|upgrade|downgrade|kursziel)\\b|\\$\\s?\\d)", I,
    )

    private fun containsTickerSign(t: String, k: String): Boolean {
        val e = Regex.escape(k)
        return Regex("[\$]" + e + "\\b|\\(" + e + "\\)|\\b(?:NYSE|Nyse|NASDAQ|Nasdaq|AMEX|XETRA|Xetra)\\s?:\\s?" + e + "\\b").containsMatchIn(t)
    }

    // Whether a term from portfolioSearchTerms is in the headline. A leading „$“ marks a ticker: it counts only
    // in capital letters as a whole word, for everyday words only with a price marker. Names count regardless of
    // upper and lower case, unless they are themselves an everyday word.
    fun isWordMatch(t: String, begriff: String): Boolean {
        if (begriff.isBlank()) return false
        if (begriff.startsWith("$")) {
            val k = begriff.substring(1)
            if (k.isBlank()) return false
            return if (k.lowercase() in ALLTAGSKUERZEL) containsTickerSign(t, k) else containsWholeWord(t, k, ignoreCase = false)
        }
        // Part of a product word ("Topseller-Whirlpool") is not the company; a euro amount alone is no reference to the company (round 13, 2056)
        if (begriff.lowercase() in ALLTAGSNAMEN) return containsWholeWord(t, begriff, ignoreCase = false) && !Regex("[\\p{L}]-" + Regex.escape(begriff)).containsMatchIn(t) && UNTERNEHMENSHINWEIS.containsMatchIn(t)
        return containsWholeWord(t, begriff) && app.tryfolio.engine.NewsZuordnung.isTermCompatible(t, begriff)
    }

    // The President's posts on Truth Social: important only with a market connection. TruthNews.themen determines the market connection; without
    // topics there are zero points, even if other publishers report widely on the same occasion (dispute over the name of an
    // airport). The rules for headlines do not fit his posts (first person counts as a guide there, capitals
    // as a press release), hence a scoring of their own.
    private fun scoreTrumpNews(e: Rss.Eintrag, depot: List<String>): Bewertung {
        if (e.themen.isEmpty()) return Bewertung(0, listOf("kein Marktbezug"))
        var p = SCHWELLE + if (e.themen.size >= 2) 1 else 0
        val gruende = mutableListOf("Marktbezug")
        if (affectsPortfolio(e.titel + " " + e.zusammenfassung, depot)) { p += 2; gruende += "im Depot" }
        return Bewertung(p, gruende)
    }

    // Points of a headline without the coverage of other publishers.
    fun assess(e: Rss.Eintrag, depot: List<String> = emptyList()): Bewertung {
        if (Rss.Kategorie.TRUMP in e.kategorien) return scoreTrumpNews(e, depot)
        isExcludedTerm(e)?.let { return Bewertung(0, listOf(it)) }
        val (t, abzug) = stripQuestion(e.titel.replace('’', '\''))!!
        val depotTreffer = affectsPortfolio(t, depot)
        val gross = Regex(GROSSFIRMA, I).containsMatchIn(t)
        val markt = Regex(MARKT, I).containsMatchIn(t)
        val treffer = EREIGNISSE.filter { it.rx.containsMatchIn(t) }.map { it.punkte to it.name }.toMutableList()
        val pz = percentagesOf(t)
        if (STARKE_BEWEGUNG.containsMatchIn(t) && (markt || gross || depotTreffer)) treffer += 5 to "Marktbewegung"
        else if (BEWEGUNG.containsMatchIn(t) && pz.isNotEmpty() && (markt && pz.max() >= 2 || (gross || depotTreffer) && pz.max() >= 7)) treffer += 5 to "Marktbewegung"
        if (UNTERNEHMEN.containsMatchIn(t)) treffer += (if (gross || depotTreffer || BETRAG.containsMatchIn(t)) 5 else 2) to "Unternehmen"
        if (treffer.isEmpty()) return Bewertung(0, listOf("kein Ereignis"))
        treffer.sortByDescending { it.first }
        var p = treffer[0].first
        val gruende = treffer.map { it.second }.distinct().toMutableList()
        if (treffer.size >= 2 && treffer[1].first >= 4) p += 1
        if (depotTreffer) { p += 2; gruende += "im Depot" }
        if ("Konjunkturdaten" in gruende && LAENDER_KLEIN.containsMatchIn(t) && !LAENDER_GROSS.containsMatchIn(t)) { p -= 2; gruende += "kleine Volkswirtschaft" }
        if (VERMUTUNG.containsMatchIn(t)) { p -= 2; gruende += "Vermutung" }
        if (ERWOGEN.containsMatchIn(t) && !gross && !depotTreffer) { p -= 1; gruende += "erwogen" }
        if (VORSCHAU.containsMatchIn(t)) { p -= 2; gruende += "Vorschau" }
        if (ERKLAERSTUECK.containsMatchIn(t)) { p -= 2; gruende += "Erklärstück" }
        p += abzug
        if (e.quellen.any { it in AMTLICH } && gruende.none { it == "Zinsentscheid" || it == "Konjunkturdaten" || it == "Eilmeldung" }) p = minOf(p, 3)
        return Bewertung(p, gruende)
    }

    // Same story

    private val KANON = listOf(
        "tech" to "(\\btech|technolog|techwerte|\\bchip|halbleiter|semiconductor|\\bai\\b|\\bki\\b|neocloud|software)",
        "abwaerts" to "(sell-?off|selloff|\\brout\\b|ausverkauf|abverkauf|tumbl|plung|slump|crash|absack|rutsch|\\bfall|fäll|\\bdown\\b|\\bsink|drop|verlust|belast)",
        "aufwaerts" to "(rally|soar|surg|\\bjump|record high|allzeithoch|rekordhoch|\\bgain|steig|zuleg|\\brise)",
        "inflation" to "(inflation|\\bcpi\\b|verbraucherpreise|consumer prices|teuerung)",
        "zinsen" to "(rate (cut|hike)|zins|\\bfed\\b|\\becb\\b|\\bezb\\b|leitzins)",
        "oel" to "(\\boil\\b|\\böl|crude|brent|\\bwti\\b|diesel|sprit|fuel)",
        "nahost" to "(iran|hormuz|hormus|huthi|houthi|aramco|saudi)",
        "russland" to "(russ|ukrain|putin|kreml)",
        "anleihen" to "(bond|anleihe|yield|rendite|treasur)",
        "krypto" to "(bitcoin|crypto|krypto|\\bether)",
        "gewinn" to "(profit|gewinn|revenue|umsatz|earnings|quartal|quarter)",
        "asien" to "(asia|asien|nikkei|kospi|hang seng)",
    ).map { (n, rx) -> n to Regex(rx, I) }
    private val FIRMEN = Regex(GROSSFIRMA, I)
    private val STOPP = setOf(
        "eine", "einer", "einem", "einen", "eines", "nicht", "noch", "mehr", "auch", "aber", "wegen", "gegen", "unter", "seit",
        "beim", "dass", "diese", "dieser", "dieses", "heute", "neue", "neuer", "neues", "werden", "wird", "sind", "haben", "nach",
        "über", "sich", "fuer", "für", "with", "from", "that", "this", "have", "will", "over", "after", "about", "into", "their",
        "what", "when", "amid", "says", "said", "than", "just", "your", "report", "reports", "update", "today", "stock", "stocks",
        "aktie", "aktien", "markets", "market", "börse", "börsen", "shares", "price", "prices", "preise", "week", "woche", "sagt",
        "bericht", "roundup", "schluss",
    )

    private class Merkmal(val woerter: Set<String>, val themen: Set<String>)

    private fun stemOf(w: String): String {
        for (s in listOf("ungen", "ung", "en", "es", "er", "s", "e")) if (w.length > 5 && w.endsWith(s)) return w.dropLast(s.length)
        return w
    }

    private fun newsFeature(t: String): Merkmal = Merkmal(
        wordSequences(t.lowercase()).filter { it.length >= 4 && it !in STOPP }.map { stemOf(it) }.toSet(),
        KANON.filter { it.second.containsMatchIn(t) }.map { it.first }.toSet() + FIRMEN.findAll(t).map { "firma:" + it.value.lowercase() },
    )

    // Two headlines tell the same story (for the notifications, 5.94).
    fun isSameStory(a: String, b: String): Boolean = isSameAs(newsFeature(a), newsFeature(b))

    // Same story: three common words (half of the shorter title) or common topics, one of them a company.
    private fun isSameAs(a: Merkmal, b: Merkmal): Boolean {
        val g = a.woerter.count { it in b.woerter }
        if (g >= 3 && g >= 0.5 * minOf(a.woerter.size, b.woerter.size)) return true
        val gk = a.themen.intersect(b.themen)
        if (gk.any { it.startsWith("firma:") } && gk.size >= 2) return true
        return gk.size >= 3 || (gk.size >= 2 && g >= 1)
    }

    private fun originOf(e: Rss.Eintrag): String = e.herausgeber.ifBlank { e.quelle }.lowercase()

    // Including the coverage of other publishers within 24 hours.
    fun pointsOf(liste: List<Rss.Eintrag>, depot: List<String> = emptyList()): List<Bewertung> =
        pointsOf(liste, depot, liste.map { newsFeature(it.titel) })

    private fun pointsOf(liste: List<Rss.Eintrag>, depot: List<String>, merk: List<Merkmal>): List<Bewertung> {
        val basis = liste.map { assess(it, depot) }
        // Identical stories have at least two common features (words and topics together). Via an
        // index per feature the app counts only pairs that share anything at all; with thousands of
        // headlines, comparing each with each would be too slow (0.68).
        val verzeichnis = HashMap<String, MutableList<Int>>()
        merk.forEachIndexed { j, m ->
            if (basis[j].gruende.firstOrNull() == "Herausgeber") return@forEachIndexed
            for (w in m.woerter) verzeichnis.getOrPut(w) { ArrayList() } += j
            for (th in m.themen) verzeichnis.getOrPut("#" + th) { ArrayList() } += j
        }
        val zaehler = IntArray(liste.size)
        val beruehrt = ArrayList<Int>()
        return liste.indices.map { i ->
            val b = basis[i]
            if (b.punkte <= 0 && b.gruende.firstOrNull() != "kein Ereignis") return@map b
            val her = hashSetOf(originOf(liste[i]))
            beruehrt.clear()
            val schluessel = merk[i].woerter.asSequence() + merk[i].themen.asSequence().map { "#" + it }
            for (s in schluessel) for (j in verzeichnis[s].orEmpty()) {
                if (zaehler[j] == 0) beruehrt += j
                zaehler[j]++
            }
            for (j in beruehrt) {
                val gemeinsam = zaehler[j]
                zaehler[j] = 0
                if (gemeinsam < 2 || i == j || abs(liste[i].zeit - liste[j].zeit) > 86_400_000L) continue
                if (isSameAs(merk[i], merk[j])) her += originOf(liste[j])
            }
            val n = her.size
            when {
                b.punkte > 0 && n >= 2 -> Bewertung(b.punkte + if (n == 2) 1 else if (n <= 4) 2 else 3, b.gruende + "$n Herausgeber")
                // No recognised event, but many publishers at once: broad coverage
                b.punkte <= 0 && n >= 4 -> Bewertung(SCHWELLE, listOf("$n Herausgeber"))
                else -> b
            }
        }
    }

    // A topic: the strongest headline (kopf) and the other headlines of the same story, each as identifier.
    class Gruppe(val punkte: Int, val kopf: String, val weitere: List<String>)

    // depot: names and tickers from portfolio and watchlist.
    // nurEnglisch: only English headlines are selected, the scoring still reads all.
    fun selectImportantNews(liste: List<Rss.Eintrag>, depot: List<String> = emptyList(), nurEnglisch: Boolean = false): Set<String> =
        groupsOf(liste, depot, nurEnglisch).mapTo(HashSet()) { it.kopf }

    // The selected stories, strongest first (points, then newest). Each names its strongest headline; the
    // other headlines from SCHWELLE that tell the same story are listed as further ones.
    fun groupsOf(liste: List<Rss.Eintrag>, depot: List<String> = emptyList(), nurEnglisch: Boolean = false): List<Gruppe> {
        if (liste.isEmpty()) return emptyList()
        // The same headlines as last time (e.g. only new teasers): selection from the memo
        val schluessel = Letzte(liste.map { Zeile(it.id, it.titel, it.zeit, it.herausgeber, it.quelle, it.quellen) }, depot, nurEnglisch)
        letzte?.let { (k, w) -> if (k == schluessel) return w }
        val merk = liste.map { newsFeature(it.titel) }
        val p = pointsOf(liste, depot, merk)
        val erlaubt = if (nurEnglisch) liste.map { inEnglish(it) } else null
        val kandidaten = liste.indices.filter { p[it].punkte >= SCHWELLE && (erlaubt == null || erlaubt[it]) }
            .sortedWith(compareByDescending<Int> { p[it].punkte }.thenByDescending { liste[it].zeit })
        val grenze = maxOf(1, floor(ANTEIL * (erlaubt?.count { it } ?: liste.size)).toInt())
        val koepfe = ArrayList<Int>()
        val weitere = ArrayList<MutableList<Int>>()
        for (i in kandidaten) {
            val k = koepfe.indexOfFirst { isSameAs(merk[i], merk[it]) }
            if (k >= 0) { weitere[k] += i; continue }
            if (koepfe.size >= grenze) continue
            koepfe += i
            weitere.add(ArrayList())
        }
        val ergebnis = koepfe.mapIndexed { n, i ->
            Gruppe(p[i].punkte, liste[i].id, weitere[n].filter { liste[it].id != liste[i].id }.map { liste[it].id }.distinct())
        }
        letzte = schluessel to ergebnis
        return ergebnis
    }

    // Whether the headline names a large company (for the classification into topics).
    fun mentionsMajorCompany(t: String): Boolean = GROSSFIRMEN.containsMatchIn(t)
    private val GROSSFIRMEN = Regex(GROSSFIRMA, I)

    // Input of the last selection: what the scoring reads per headline, as well as the terms from the portfolio
    private data class Zeile(val id: String, val titel: String, val zeit: Long, val herausgeber: String, val quelle: String, val quellen: Set<String>)
    private data class Letzte(val eintraege: List<Zeile>, val depot: List<String>, val nurEnglisch: Boolean)
    @Volatile private var letzte: Pair<Letzte, List<Gruppe>>? = null

    // Language of a headline: umlauts or more German than English filler words mean German, more English ones
    // English. Without filler words the address decides (.de, .at, .ch, de.… or /de/ counts as German).
    fun inEnglish(e: Rss.Eintrag): Boolean {
        val text = e.titel + " " + e.zusammenfassung.take(300)
        if (text.any { it in "äöüßÄÖÜ" }) return false
        var de = 0
        var en = 0
        for (w in WORT.findAll(text.lowercase())) {
            if (w.value in FUELL_DE) de++ else if (w.value in FUELL_EN) en++
        }
        if (de != en) return en > de
        val host = HOST.find(e.link)?.groupValues?.get(1)?.lowercase() ?: return true
        return !(host.endsWith(".de") || host.endsWith(".at") || host.endsWith(".ch") || host.startsWith("de.") || "/de/" in e.link)
    }

    private val WORT = Regex("[a-z]+")
    private val HOST = Regex("^https?://([^/:?#]+)", I)
    private val FUELL_DE = setOf(
        "der", "die", "das", "und", "mit", "nicht", "ist", "auf", "im", "zum", "zur", "bei", "nach", "wie", "auch", "sich",
        "ein", "eine", "einen", "einem", "eines", "von", "den", "dem", "des", "wird", "werden", "sind", "hat", "haben", "aus",
        "vor", "gegen", "noch", "nur", "bis", "um", "unter", "zu", "dass", "mehr", "neue", "jetzt", "wegen", "trotz", "droht",
        "fuer", "ueber", "kein", "keine", "doch", "schon", "sein", "ihre", "seine", "steigt", "sinkt", "aktie", "aktien",
    )
    private val FUELL_EN = setOf(
        "the", "and", "of", "to", "for", "on", "with", "is", "are", "as", "after", "from", "at", "by", "its", "new", "says",
        "be", "has", "have", "over", "amid", "more", "than", "into", "up", "could", "would", "why", "how", "what", "this",
        "that", "they", "we", "you", "it", "not", "about", "first", "year", "stocks", "shares", "rises", "falls",
    )

    // Names without legal form and tickers of three letters or more without the exchange suffix; tickers have a leading „$“ (see trifft).
    fun portfolioSearchTerms(namen: List<String>, kuerzel: List<String>): List<String> {
        val rechtsform = Regex("(?i)[,.]?\\s+(inc|corp|corporation|co|company|ag|se|plc|ltd|limited|n\\.?v|s\\.?a|holding|holdings|group|gruppe|class [a-c]|cl [a-c]|adr|etf|ucits)\\.?\\b.*$")
        val n = namen.map { it.replace(rechtsform, "").trim() }.filter { it.length >= 3 }
        val k = kuerzel.filter { '=' !in it && '^' !in it }.map { it.substringBefore('.').substringBefore('-').substringBefore('=').uppercase() }
            .filter { it.length >= 3 && it.all { c -> c.isLetter() } }.map { "$" + it }
        return (n + k).distinct()
    }
}
