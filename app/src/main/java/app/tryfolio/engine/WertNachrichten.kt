package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig

// Headlines on a security: the security page, the news tab „Depot“ and the portfolio widget get them through the same
// function (Yahoo by ticker, plus Google News by name). Merging and staggering are here.
object WertNachrichten {
    const val JE_WERT = 20

    // Fetches that may run at the same time. Per security there are two (Yahoo and Google).
    const val GLEICHZEITIG = 4

    // This many securities are fetched together so that at most GLEICHZEITIG fetches run.
    fun symbolsPerGroup(gleichzeitig: Int = GLEICHZEITIG): Int = (gleichzeitig / 2).coerceAtLeast(1)

    // Newest first, the same headline (ignoring case) only once; on a tie Yahoo stays.
    // If an item has no time, that of the same headline from the other feed applies (then the version without a time is not in front).
    // rang: 0 = is about the company, larger = company only in passing; such items come after the others.
    fun <T> joinTogether(yahoo: List<T>, google: List<T>, titel: (T) -> String, zeit: (T) -> Long, max: Int = JE_WERT, rang: (T) -> Int = { 0 }): List<T> {
        val alle = yahoo + google
        val besteZeit = HashMap<String, T>()
        for (n in alle) {
            val k = titel(n).trim().lowercase()
            val alt = besteZeit[k]
            if (alt == null || (zeit(alt) <= 0L && zeit(n) > 0L)) besteZeit[k] = n
        }
        val einmalig = alle.map { titel(it).trim().lowercase() }.distinct().map { besteZeit.getValue(it) }
        return einmalig.sortedWith(compareBy<T> { rang(it) }.thenByDescending { zeit(it) }).take(max)
    }

    // Whether an item names the security: title or text contain one of the terms (name without legal form, ticker with "$" in front,
    // see Wichtig.portfolioSearchTerms). Without terms every item counts as related.
    fun isRelatedTo(titel: String, text: String, begriffe: List<String>): Boolean =
        begriffe.isEmpty() || begriffe.any { Wichtig.isWordMatch(titel, it) || Wichtig.isWordMatch(text, it) }

    // ---- [0.86] Company relation for ambiguous short names ("Yamato" for Yamato Holdings: anime, drum group, football player, battleship)

    private val RECHTSFORM_STRIKT = Regex(
        "(?i)[,.]?\\s+(inc|corp|corporation|co|company|ag|se|plc|ltd|limited|n\\.?v|s\\.?a|kgaa|gmbh|class [a-c]|cl [a-c]|adr|etf|ucits)\\.?(?=[\\s,.]|$).*$",
    )

    // Name with additions such as Holdings, Group or Motors, but without legal form: "Yamato Holdings Co., Ltd." -> "Yamato Holdings"
    fun fullName(name: String): String =
        name.replace(Regex("\\(.*?\\)"), " ").replace(RECHTSFORM_STRIKT, "").trim().trimEnd(',', '.', ' ')
            .replace(Regex("(?i)^the\\s+"), "").replace(Regex("\\s+"), " ")

    private fun coreName(name: String): String = app.tryfolio.market.Firmenname.cleaned(name)

    // A single word without the shape of a ticker (not SAP, BASF, ASML): can be a first name, place, work or everyday word
    fun isAmbiguousShortName(name: String): Boolean {
        val k = coreName(name)
        if (k.isBlank() || k.contains(' ')) return false
        return !(k.length >= 2 && k.all { it.isUpperCase() || it.isDigit() })
    }

    // Search query to Google News: the full name if it says more than the short name; otherwise the short name with company words added
    fun googleQuery(name: String, deutsch: Boolean): String {
        val kern = coreName(name)
        if (kern.isBlank()) return ""
        if (!isAmbiguousShortName(name)) return "\"" + kern + "\""
        val voll = fullName(name)
        if (voll.length > kern.length && voll.startsWith(kern, ignoreCase = true)) return "\"" + voll + "\""
        return "\"" + kern + "\" (" + (if (deutsch) "Aktie OR Konzern OR Unternehmen" else "stock OR shares OR company") + ")"
    }

    // Hints that it is about stock and corporation; strong: they also win against entertainment and sports in the same title
    private val FIRMA_STARK = Regex(
        "(?i)\\b(aktie|aktien|aktionär\\w*|umsatz|gewinn|quartal\\w*|ceo|cfo|konzern\\w*|börse\\w*|kursziel|dividende|stock|shares?|earnings|revenue|nasdaq|nyse|investor\\w*|anleger|analyst\\w*|kurs)\\b",
    )
    private val FIRMA_BREIT = Regex(
        "(?i)\\b(unternehmen|firma|hersteller|chef|vorstand|mitarbeiter\\w*|werk|standort\\w*|kunden|geschäft\\w*|markt|übernahme|rückruf|recall|streik\\w*|klage|lawsuit|deal|prognose|outlook|guidance|stellenabbau|layoffs|corp|corporation|inc|ltd|plc|group|gruppe|ag|se|company|ipo|upgrade|downgrade|ergebnis|results|sales|verkauf|absatz|auftrag|investition\\w*|milliarden|mio|mrd|billion|million|produkt\\w*|logistik|paket\\w*|fusion|merger|acquires?|acquisition|kooperation|partnerschaft|preise?|prices?)\\b",
    )
    private val NICHT_FIRMA = Regex(
        "(?i)\\b(anime|manga|trailer|poster|staffel|episode|folge|konzert\\w*|concert|oper|trommler\\w*|album|song|musical|museum|ausstellung|schlachtschiff\\w*|battleship|kriegsschiff\\w*|weltkrieg|fußball\\w*|fussball\\w*|bundesliga|transfermarkt|spieler\\w*|football|soccer|midfielder|striker|rezept\\w*|recipe|horoskop\\w*|horoscope|samurai|singer|sängerin|schauspieler\\w*|actor|actress|fruit|obst|rainforest|regenwald)\\b",
    )

    // Whether an item concerns the company as a company when the name is an ambiguous word. An item from the name search must carry the
    // full name, a ticker with a price symbol or the word with company context; entertainment, sports and culture without a strong
    // company hint are always dropped. Tickers and multi-word names stay as before.
    fun isCompanyNews(titel: String, text: String, name: String, symbol: String, ausSuche: Boolean): Boolean {
        if (!isAmbiguousShortName(name)) return true
        val t = "$titel $text"
        val stark = FIRMA_STARK.containsMatchIn(t)
        if (NICHT_FIRMA.containsMatchIn(titel) && !stark) return false
        if (!ausSuche) return true
        val kern = coreName(name)
        val voll = fullName(name)
        if (voll.length > kern.length && Regex("(?i)\\b" + Regex.escape(voll) + "\\b").containsMatchIn(t)) return true
        val begriffe = Wichtig.portfolioSearchTerms(listOf(name), listOf(symbol))
        if (begriffe.any { it.startsWith("$") && Wichtig.isWordMatch(t, it) }) return true
        return begriffe.any { !it.startsWith("$") && Wichtig.isWordMatch(titel, it) } && (stark || FIRMA_BREIT.containsMatchIn(t))
    }

    // Commodities: the name is an everyday word and part of many companies and people („Leon Gold“, „Cabral Gold“). An item belongs to the
    // commodity if it names it (as a word or in a market word such as „Goldpreis“) AND talks about the market (price, quote, ounce, futures,
    // barrel, rises, falls ...); items about mining and exploration companies, wine or advertising are dropped. Applies to every commodity,
    // the name comes from the catalog.
    private val MARKTWORT = Regex(
        "(?i)(preis|price|kurs|notier|unze|ounce|future|rally|rallye|rekord|record|barrel|tonne|bushel|opec|nachfrage|demand|angebot|supply|etf|" +
            "zentralbank|central bank|inflation|zins|dollar|steigt|steigen|faellt|fällt|fallen|sinkt|rises?|falls?|drops?|jumps?|surges?|slips?|gains?|climbs?|" +
            "slides?|sinks?|hoch|tief|crude|spot|bullion)"
    )
    private val FIRMENWORT = Regex("(?i)\\b(mining|resources|explorations?|minerals|winzer\\w*|weingut|winery|vineyard|drill\\w*|stock tips?|penny stock|aktie des tages)\\b")
    private val WORT = Regex("[\\p{L}]+")

    // Endings with which a commodity name forms a market word: Goldpreis, Goldkurs, Ölpreise, Silberunze, Goldrally
    private val MARKTENDUNG = listOf("preis", "kurs", "notier", "unze", "rally", "rallye", "future", "etf", "nachfrage", "markt", "reserve")

    private fun mentions(text: String, begriff: String): Boolean {
        val b = begriff.lowercase()
        if (b.isBlank()) return false
        if (b.contains(' ')) return text.lowercase().contains(b)
        return WORT.findAll(text).any { m ->
            val w = m.value.lowercase()
            w == b || (w.startsWith(b) && MARKTENDUNG.any { w.substring(b.length).startsWith(it) })
        }
    }

    // Search terms per commodity in both languages (items are often in English); unknown IDs take the name
    private val ROHSTOFF_BEGRIFFE = mapOf(
        "GC=F" to listOf("Gold"), "SI=F" to listOf("Silver", "Silber"), "HG=F" to listOf("Copper", "Kupfer"), "PL=F" to listOf("Platinum", "Platin"),
        "PA=F" to listOf("Palladium"), "CL=F" to listOf("Crude", "WTI", "Rohöl", "Öl", "Oil"), "BZ=F" to listOf("Brent", "Rohöl", "Öl", "Oil"),
        "NG=F" to listOf("Natural gas", "Erdgas"), "ZW=F" to listOf("Wheat", "Weizen"), "ZC=F" to listOf("Corn", "Mais"),
        "ZS=F" to listOf("Soybeans", "Sojabohnen", "Soja"), "KC=F" to listOf("Coffee", "Kaffee"), "CC=F" to listOf("Cocoa", "Kakao"),
        "SB=F" to listOf("Sugar", "Zucker"), "CT=F" to listOf("Cotton", "Baumwolle"),
    )

    fun commodityTerms(symbol: String, name: String): List<String> =
        (ROHSTOFF_BEGRIFFE[symbol.uppercase()].orEmpty() + name.substringBefore('(').trim()).filter { it.isNotBlank() }.distinct()

    fun isCommodityRelated(titel: String, text: String, begriffe: List<String>): Boolean {
        if (begriffe.isEmpty()) return true
        val t = titel + " " + text
        if (begriffe.none { mentions(t, it) }) return false
        if (FIRMENWORT.containsMatchIn(titel)) return false
        return MARKTWORT.containsMatchIn(t)
    }

    // Feed a headline comes from (for the source attribution of the list)
    fun quelle(link: String): String = if ("news.google." in link) "Google News" else "Yahoo Finance"

    // Headline on the security as an entry of the news page: for the „Depot“ tab, the sheet and remembering.
    fun entryFor(n: MarketApi.NewsItem): Rss.Eintrag = Rss.Eintrag(
        titel = n.title, link = n.link, zeit = n.published, zusammenfassung = n.summary, herausgeber = n.source,
        quelle = quelle(n.link), kategorien = setOf(Rss.Kategorie.UNTERNEHMEN), zusammenfassungGekuerzt = n.summaryGekuerzt,
    )
}
