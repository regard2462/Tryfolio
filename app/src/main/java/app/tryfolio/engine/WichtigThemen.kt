package app.tryfolio.engine

import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig

// Tab „Wichtigste“ (0.79): headlines bundled into topics, each topic assigned to a category, the categories
// alternating. First the most important topic of each category, then the second most important of each category and so on. This way
// a big political topic is at the top even if market items are more numerous. Pure computation without network.
object WichtigThemen {

    // The order of the enumeration decides on equal points and on the assignment.
    enum class Kat { POLITIK, KRIEG, ZENTRALBANKEN, KONJUNKTUR, MAERKTE, UNTERNEHMEN, ROHSTOFFE, KRYPTO }

    // kopf: the strongest headline of the topic, weitere: the other headlines of the same story, newest first.
    class Thema(val kopf: Rss.Eintrag, val weitere: List<Rss.Eintrag>, val kat: Kat, val punkte: Int)

    private val I = setOf(RegexOption.IGNORE_CASE)

    private val KRYPTO = Regex(
        "(bitcoin|\\bbtc\\b|ethereum|\\bether\\b|krypto|crypto|stablecoin|solana|\\bxrp\\b|binance|coinbase|blockchain|\\bdefi\\b|" +
            "memecoin|dogecoin|\\bnfts?\\b|digital assets?|digitale vermögenswerte|tether|\\busdt\\b|\\busdc\\b|tokeni[sz]|\\bperps?\\b|\\bweb3\\b)", I,
    )
    private val ZENTRALBANK = Regex(
        "(\\bfed\\b|federal reserve|fomc|\\becb\\b|\\bezb\\b|bank of england|\\bboe\\b|\\bsnb\\b|nationalbank|bank of japan|\\bboj\\b|" +
            "central banks?|notenbank|zentralbank|\\bpboc\\b|bank of canada|\\brba\\b|\\brbi\\b|reserve bank|bundesbank|powell|lagarde|warsh|\\bueda\\b|" +
            "leitzins|interest rates?|\\brate (cuts?|hikes?|decision)|zinsentscheid|zinssenkung|zinserhöhung|zinsen\\b|zinswende|geldpolitik|monetary policy)", I,
    )
    private val POLITIK = Regex(
        "(\\biran(ian|isch\\w*)?\\b|israel|\\bgaza|hamas|hisbollah|hezbollah|huthi|houthi|\\bruss(ia|ian|isch\\w*|land)|ukrain|putin|kreml|" +
            "zelensk|\\btaiwan|nordkorea|north korea|\\bnato\\b|\\btrump(?! media| jr)|\\bbiden|\\bharris\\b|white house|weißes haus|\\bcongress|kongress|" +
            "\\bsenate\\b|\\bsenat\\b|parliament|parlament|bundestag|bundesregierung|regierung|government|shutdown|\\belections?\\b|" +
            "\\bwahl(en|ergebnis|kampf|sieg)?\\b|tariffs?|\\bzoll|zölle|sanction|sanktion|embargo|\\bkrieg|ceasefire|waffenstillstand|" +
            "missile|rakete|\\bdrones?\\b|drohne|military|militär|invasion|diplomat|summit|gipfel|\\bminister|präsident (trump|biden|xi|putin|macron)|" +
            "president (trump|biden|xi|putin|macron|lula|erdogan|zelensky)|kanzler|\\bmerz\\b|scholz|macron|starmer|xi jinping|\\bmodi\\b|erdogan|netanyahu|" +
            "hormuz|hormus|supreme court|\\bg7\\b|\\bg20\\b|\\bg-7\\b|\\beu\\b|\\beu-|handelsabkommen|trade deal|trade war|handelskrieg|" +
            "\\bpolitic|\\bpolitik|\\bvenezuela|\\bsyria|syrien|\\bkorea|\\bfdp\\b|\\bspd\\b|\\bcdu\\b|\\bafd\\b|\\bcsu\\b|wealth tax|steuer|\\bbans?\\b|\\bbanned\\b|verbot|" +
            "\\btaxes\\b|tax (cuts?|hikes?|bill|plan|reform)|\\bcop\\d\\d|klimaschutz|klimagipfel|climate (summit|deal|policy)|subsid(y|ies)|subvention|\\bgesetz|\\blaw\\b|legislation|" +
            "export (bans?|curbs|controls)|exportverbot|bans? (the )?export)", I,
    )
    private val ROHSTOFFE = Regex(
        "(\\boil\\b|crude|brent|\\bwti\\b|opec|ölpreis|\\böl\\b|erdöl|\\bgas\\b|erdgas|\\blng\\b|natural gas|\\bgold\\b|goldpreis|silber|" +
            "\\bsilver|kupfer|copper|platin|palladium|lithium|\\buran|nickel|\\bzinc|aluminium|aluminum|weizen|wheat|\\bcorn\\b|\\bmais\\b|" +
            "kaffee|coffee|cocoa|kakao|zucker|\\bsugar|rohstoff|commodit|iron ore|eisenerz|rare earths?|seltene erden|energiepreis|strompreis|" +
            "benzin|diesel|spritpreis|gasoline|\\bsprit\\b|energy prices?|kohle\\b|\\bcoal\\b|fossil|erneuerbar|renewables?)", I,
    )
    // Market report and indices: if the headline names the market first, it is a market item.
    private val MARKT = Regex(
        "(marktbericht|\\bdax\\b|\\bdow\\b|s&p ?500|nasdaq|stoxx|nikkei|sensex|nifty|kospi|hang seng|aktienm[aä]rkt|" +
            "börsentag|yields?\\b|renditen|anleihen|\\bbonds?\\b|treasur|devisen|currency|forex|wechselkurs|\\bfx\\b)", I,
    )
    // Unambiguous economic terms: if they come first, the item is about data and not about interest rates or politics.
    private val KONJ_KERN = Regex(
        "(inflation|konjunktur|\\bgdp\\b|\\bbip\\b|payrolls?|arbeitslos|unemployment|recession|rezession|verbraucherpreise|consumer prices|\\bcpi\\b)", I,
    )
    private val KONJUNKTUR = Regex(
        "(inflation|konjunktur|\\beconom(y|ic|ies|ists?)\\b|wirtschaftswachstum|wirtschaftsdaten|wirtschaftsleistung|\\bgdp\\b|\\bbip\\b|\\bjobs?\\b|" +
            "payrolls?|arbeitslos|unemployment|arbeitsmarkt|jobless|recession|rezession|retail sales|einzelhandel|\\bifo\\b|\\bzew\\b|\\bpmi\\b|" +
            "einkaufsmanager|verbraucher(preise|vertrauen|stimmung)|consumer (prices|confidence|sentiment|spending)|producer prices|erzeugerpreise|" +
            "\\bcpi\\b|\\bppi\\b|handelsbilanz|trade (deficit|surplus)|industrieproduktion|industrial production|auftragseingang|insolvenzen|" +
            "löhne|\\bwages\\b|staatsverschuldung|staatsschulden|national debt|streik|tarif(kampf|runde|verhandlung)|gewerkschaft|\\bstrikes?\\b|world bank|weltbank|\\bimf\\b|\\biwf\\b|\\boecd\\b|wachstumsprognose|wirtschaftsweise|growth forecast|economic outlook)", I,
    )
    private val UNTERNEHMEN = Regex(
        "(earnings|quartals|quarterly|geschäftszahlen|jahreszahlen|gewinn|umsatz|revenue|\\bprofits?\\b|\\bceo\\b|\\bcfo\\b|übernahme|übernimmt|" +
            "acquisition|acquires|\\bto (buy|acquire|sell)\\b|\\bmerger|fusion|takeover|\\bipo\\b|börsengang|layoffs|job cuts|stellenabbau|insolvenz|" +
            "bankrupt|chapter 11|recall|rückruf|dividend|aktienrückkauf|buyback|guidance|\\bprognose|\\bq[1-4]\\b|\\bresults\\b|ergebnis|" +
            "automaker|carmaker|autobauer|autoindustrie|plant closure|werksschließ|werkschließ|\\bfined?\\b|geldbuße|antitrust|kartell|lawsuit|klage|" +
            "\\bsues?\\b|verklagt|steps down|tritt zurück|\\bcompany\\b|unternehmen|konzern|\\bwerke?\\b|\\bfabrik|\\bfactory|\\bplant\\b|" +
            "\\bairlines?\\b|fluggesellschaft|\\bairport|-zahlen\\b|\\bzahlen\\b)", I,
    )

    // Central bank and agency feeds set the category if the text says nothing more precise.
    private val ZB_QUELLEN = setOf("ezb", "fed", "boe", "snb", "bbk", "boc", "bis", "ezb-blog", "fed-reden")
    private val AMT_QUELLEN = setOf("destatis", "bea", "eu-kommission", "bafin")
    // Feeds that are only about individual companies (the general business feeds say nothing about the type).
    private val UNT_QUELLEN = setOf("fn-adhoc", "yahoo-unternehmen", "aktionaer", "finnhub-uebernahmen", "bafin-massnahmen")

    // Post of the president by main topic (TruthNews.themen): central bank, crypto, named company, energy, stock market, then
    // economy (only without a political topic), dollar; otherwise politics (tariffs, trade, laws, taxes, geopolitics).
    internal fun trumpCategory(themen: List<String>): Kat {
        val politisch = themen.any { it == "zoelle" || it == "handel" || it == "geopolitik" || it == "gesetze" || it == "steuern" }
        return when {
            "notenbank" in themen -> Kat.ZENTRALBANKEN
            "krypto" in themen -> Kat.KRYPTO
            themen.any { it.startsWith("firma:") } -> Kat.UNTERNEHMEN
            "energie" in themen -> Kat.ROHSTOFFE
            "boerse" in themen -> Kat.MAERKTE
            "konjunktur" in themen && !politisch -> Kat.KONJUNKTUR
            "dollar" in themen && !politisch -> Kat.MAERKTE
            else -> Kat.POLITIK
        }
    }

    // Category of a headline: event type from the rating (war, rate decision) first, otherwise the keyword
    // that is furthest forward counts („Gold steigt, weil die Fed ...“ is a commodity item). Without a keyword the feed.
    fun categoryOfNews(e: Rss.Eintrag, gruende: List<String>): Kat {
        val t = e.titel
        if (Rss.Kategorie.TRUMP in e.kategorien) return trumpCategory(e.themen)
        if (Rss.Kategorie.KRIEG in e.kategorien) return Kat.KRIEG
        if ("Zinsentscheid" in gruende) return Kat.ZENTRALBANKEN
        // War (0.88): own category; if the headline is about commodity or market prices, it stays politics
        if (KriegStichwoerter.isWarHeadline(t) && !ROHSTOFFE.containsMatchIn(t) && !MARKT.containsMatchIn(t)) return Kat.KRIEG
        if ("Krieg und Konflikt" in gruende) return Kat.POLITIK
        val vorn = listOf(Kat.KRYPTO to KRYPTO, Kat.ZENTRALBANKEN to ZENTRALBANK, Kat.POLITIK to POLITIK, Kat.KONJUNKTUR to KONJ_KERN, Kat.ROHSTOFFE to ROHSTOFFE, Kat.MAERKTE to MARKT)
            .mapNotNull { (k, rx) -> rx.find(t)?.let { k to it.range.first } }
            .minByOrNull { it.second }?.first
        if (vorn != null) return vorn
        if (e.quellen.any { it in ZB_QUELLEN }) return Kat.ZENTRALBANKEN
        if ("Handelspolitik" in gruende) return Kat.POLITIK
        if ("Konjunkturdaten" in gruende || KONJUNKTUR.containsMatchIn(t) || e.quellen.any { it in AMT_QUELLEN }) return Kat.KONJUNKTUR
        if ("Unternehmen" in gruende || Wichtig.mentionsMajorCompany(t) || UNTERNEHMEN.containsMatchIn(t)) return Kat.UNTERNEHMEN
        return when {
            Rss.Kategorie.KRYPTO in e.kategorien -> Kat.KRYPTO
            e.quellen.any { it in UNT_QUELLEN } -> Kat.UNTERNEHMEN
            else -> Kat.MAERKTE
        }
    }

    // Breakthroughs as a subcategory of „Wichtigste“ (0.79): the items of the last 14 days from the topics of the trend list,
    // one group per topic (at most five items, newest first), the topic with the freshest item first.
    class DurchbruchTeil(val gruppen: List<Durchbrueche.Gruppe>) {
        val anzahl: Int get() = gruppen.sumOf { it.meldungen.size }
        val themen: Int get() = gruppen.size
    }

    // null without an item: then the subcategory is not shown
    fun breakthroughsOf(meldungen: List<Durchbrueche.Meldung>?, jetzt: Long): DurchbruchTeil? =
        Durchbrueche.groupByTopic(meldungen.orEmpty(), jetzt).takeIf { it.isNotEmpty() }?.let { DurchbruchTeil(it) }

    // The item as a headline, so that a tap opens the article in the news sheet
    fun toFeedEntry(m: Durchbrueche.Meldung): Rss.Eintrag = Rss.Eintrag(titel = m.titel, link = m.link, zeit = m.zeit, herausgeber = m.quelle, quelle = m.quelle)

    // Path to the topic's row in Maerkte, Trends
    fun topicRoute(thema: String): String = "maerkte/trends/durchbrueche:$thema"

    // The topics alternating between categories. Round 1: the most important topic of each category, ordered by points
    // (on a tie the newer one), round 2: the second most important of each category, and so on.
    fun interleaveTopics(themen: List<Thema>): List<Thema> {
        val vergleich = compareByDescending<Thema> { it.punkte }.thenByDescending { it.kopf.zeit }.thenBy { it.kat.ordinal }
        val jeKat = themen.groupBy { it.kat }.mapValues { (_, l) -> l.sortedWith(vergleich) }
        val runden = jeKat.values.maxOfOrNull { it.size } ?: 0
        val aus = ArrayList<Thema>(themen.size)
        for (r in 0 until runden) aus += jeKat.values.mapNotNull { it.getOrNull(r) }.sortedWith(vergleich)
        return aus
    }

    // Topics from the headlines: the same selection as Wichtig.wichtige, one topic per story, in the order of
    // interleaveTopics(). depot: terms from portfolio and watchlist (Wichtig.portfolioSearchTerms).
    fun topicsOf(liste: List<Rss.Eintrag>, depot: List<String> = emptyList(), nurEnglisch: Boolean = false): List<Thema> {
        val gruppen = Wichtig.groupsOf(liste, depot, nurEnglisch)
        if (gruppen.isEmpty()) return emptyList()
        val nachId = HashMap<String, Rss.Eintrag>(liste.size * 2)
        for (e in liste) nachId.putIfAbsent(e.id, e)
        val themen = gruppen.mapNotNull { g ->
            val kopf = nachId[g.kopf] ?: return@mapNotNull null
            val weitere = g.weitere.mapNotNull { nachId[it] }.sortedByDescending { it.zeit }
            Thema(kopf, weitere, categoryOfNews(kopf, Wichtig.assess(kopf, depot).gruende), g.punkte)
        }
        return interleaveTopics(themen)
    }
}
