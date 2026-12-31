package app.tryfolio.market

import java.nio.charset.Charset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import app.tryfolio.engine.findAllSparingly
import app.tryfolio.engine.replaceSparingly

// News feeds: categories, built-in sources, a small reader for RSS 2.0 and Atom and the merging
// of the headlines. The app reads feeds for its user, with source and link to the article. Yahoo Finance: feed only
// unaltered, with source and link to the article, without advertising. CNBC: personal, non-commercial use.
// MarketWatch: article as original page in the web view (Android) or in the window of the embedded browser on the
// computer (WebBaustein), text only on tap from the loaded page.
// tagesschau.de: private use, at most 60 fetches per hour (hence five minutes interval). Public domain as
// works of the US government: Federal Reserve, Bureau of Economic Analysis. Free with attribution: ECB, EU Commission,
// Destatis, Swiss National Bank (non-commercial), Bank of England (personal, non-commercial
// use). Also: BBC News (embedding expressly welcome, source „BBC News“), n-tv (news unaltered),
// Sueddeutsche Zeitung (simple RSS use allowed, images not), Handelsblatt (reader mode only on tap), New
// York Times (RSS for the personal reader), finanznachrichten.de (ad-hoc disclosures), The Defiant and Decrypt
// (crypto, excerpts with source), BIS (speeches of central banks, non-commercial with source), BaFin, EIA (public domain)
// and Google News (headlines with link to the publisher). English-language (0.77, switched off until chosen):
// CBC (feed reader and own UI), Channel NewsAsia and
// Hindustan Times (personal, non-commercial use), Bank of Canada and ECB blog (free with attribution), Fed
// (speeches, public domain), EIA and US Department of Energy (public domain). Blogs whose feed contains the whole post are read by the
// app from the feed; the page is not fetched for that.
// Bundle „Chips und KI“ (0.81, switched off until chosen, see NachrichtenZusatz): IEEE Spectrum (AI), BBC News
// (technology), CNBC (technology) and The Guardian (AI), each only headline, teaser and link.
// Further feeds (agencies, newspapers, broadcasters, portals, crypto, releases, central banks, authorities, technology, blogs) are
// in RssQuellen, all switched off until chosen; their articles open the original page first.
// Reader mode (0.84): the app reads the text of a page automatically only if the host is in AUTOMATISCH (authorities,
// central banks, Wikipedia); blogs with full text read from the feed. For all other pages, including own feeds and unknown
// hosts, the original page loads and „Nur Text anzeigen“ (show text only) reads only on tap. isHeadlineOnly: no teaser and no reader mode.
// Deutsche Bundesbank: its server uses the Telekom Security TLS ECC Root 2020, which Android only knows from 16 on; the app
// ships exactly this root only for www.bundesbank.de (res/xml/network_security_config.xml), all other sites
// still verify only against the system roots.
object Rss {

    // Topics of the feeds; for tagesschau.de, Yahoo and CNBC they are the subcategories of a provider.
    enum class Kategorie { MAERKTE, UNTERNEHMEN, KONJUNKTUR, ZENTRALBANKEN, ROHSTOFFE_DEVISEN, KRYPTO, KRIEG, TRUMP, BRIEFE, BLOGS, EIGENE, GEMERKT }

    // Tabs of the news page, between which one swipes horizontally. Central banks and authorities are one tab each
    // with the individual institutions as subcategories.
    // WICHTIG (5.94): only the important headlines of all sources, one per story.
    // DEPOT (0.77): headlines on the securities in the portfolio, plus new up- and downgrades.
    // PRESSE (5.94): newspapers, broadcasters and crypto media, one subcategory per feed.
    // KRIEG (RssQuellenKrieg): feeds on war and armed conflicts, one subcategory per outlet, unlike the others on by default.
    // WELTPRESSE, AGENTUREN, SENDER, PORTALE, KRYPTO, MITTEILUNGEN and TECHNIK (RssQuellen): per paper or outlet one
    // subcategory (Quelle.gruppe), all feeds switched off until chosen.
    enum class Anbieter {
        ALLE, WICHTIG, DEPOT, TRUMP, AGENTUREN, YAHOO, GOOGLE, TAGESSCHAU, PRESSE, WELTPRESSE, SENDER, PORTALE, CNBC, REUTERS, MARKETWATCH,
        KRYPTO, MITTEILUNGEN, GUARDIAN, FINNHUB, ALPHAVANTAGE, NOTENBANKEN, BEHOERDEN, TECHNIK, KRIEG, BRIEFE, EIGENE, GEMERKT,
    }

    // Type of a source: RSS or an interface with its own key (see NachrichtenApis).
    enum class Art(val gruppe: String) {
        RSS(""), GUARDIAN(Abrufkontingent.GUARDIAN), FINNHUB(Abrufkontingent.FINNHUB), ALPHAVANTAGE(Abrufkontingent.ALPHAVANTAGE),
        // Feed of the archive of Truth Social posts.
        TRUTH(""),
        // Overview page with letters, read according to Briefquellen.Regel.
        SEITE(""),
    }

    // A built-in or self-entered feed. adresse can contain {lang} (region and language of Yahoo).
    // nurSprache: Bundesbank entries come mixed; only links under /de/ or /en/press/press-releases/ count
    // ("/de/" or "/en/"), replaced by the app's language.
    data class Quelle(
        val schluessel: String,
        val name: String,
        val adresse: String,
        val kategorie: Kategorie,
        val anbieter: Anbieter,
        // Short name as subcategory for central banks, authorities and own feeds („EZB“, „Fed“).
        val kurz: String = name,
        val nurSprache: Boolean = false,
        // Minimum interval between two fetches of this feed.
        val abstandMs: Long = 2 * 60_000L,
        // Publisher from the domain of the link (Yahoo collects articles of other sites).
        val sammelt: Boolean = false,
        val art: Art = Art.RSS,
        // Article readable only with script. The source therefore exists only where the app has a web view (Android).
        val nurMitWebAnsicht: Boolean = false,
        // How the letters are to be found on the overview page (only Art.SEITE).
        val regel: Briefquellen.Regel? = null,
        // The feed contains the whole post (content:encoded or Atom content); the app shows it without fetching the page.
        val volltext: Boolean = false,
        // The feed delivers only titles: the teaser comes from the first sentences of the page (ECB, SNB, Fed).
        val anrissVonSeite: Boolean = false,
        // Google News: publisher from <source>, title without appended publisher, no teaser.
        val google: Boolean = false,
        // Fetch with MarketApi.BROWSER_UA, otherwise with the app's identifier.
        val browserKennung: Boolean = false,
        // Only entries of this publisher remain (Google search with site: also delivers other sites).
        val nurHerausgeber: String = "",
        // Language of the headlines ("de", "en" or another code). Empty: the address follows the app's language
        // (Yahoo, Google News, Bundesbank) or the feed is self-entered.
        val sprache: String = "",
        // Additional headers of the fetch (keys of interfaces, never in the address); not in toString
        val kopf: Map<String, String> = emptyMap(),
        // Paper or outlet of several feeds (e.g. „ft“): one subcategory, labeled with kurz.
        val gruppe: String = "",
        // Only reports that deal with war or armed conflict (engine/KriegStichwoerter); for feeds with mixed content.
        val nurKonflikt: Boolean = false,
    ) {
        override fun toString(): String = "Quelle($schluessel)"

        // Subcategory in the provider's tab: the topic, for outlets, press and own feeds the feed itself, for
        // several feeds of one paper the group.
        val unter: String
            get() = if (gruppe.isNotEmpty()) gruppe
            else if (anbieter == Anbieter.NOTENBANKEN || anbieter == Anbieter.BEHOERDEN || anbieter == Anbieter.EIGENE || anbieter == Anbieter.PRESSE) schluessel else kategorie.name
    }

    // Yahoo headlines on several symbols; symbole separated by commas.
    fun yahooFeedUrl(symbole: List<String>, deutsch: Boolean): String =
        "https://feeds.finance.yahoo.com/rss/2.0/headline?s=" + symbole.joinToString(",") { enc(it) } +
            if (deutsch) "&region=DE&lang=de-DE" else "&region=US&lang=en-US"

    // Google News: business headlines or search for a term, in the app's language.
    fun googleNewsReason(deutsch: Boolean): String = "https://news.google.com/rss/headlines/section/topic/BUSINESS?" + googleLanguageParams(deutsch)

    fun googleNewsSearchUrl(begriff: String, deutsch: Boolean): String = "https://news.google.com/rss/search?q=" + enc(begriff) + "&" + googleLanguageParams(deutsch)

    // Reuters (0.77): search in Google News, restricted to reuters.com; only headline and link.
    const val REUTERS_SUCHE = "site:reuters.com"
    const val REUTERS_NAME = "Reuters"

    fun reutersFeedUrl(deutsch: Boolean): String = googleNewsSearchUrl(REUTERS_SUCHE, deutsch)

    fun onlyPublisher(liste: List<Eintrag>, name: String): List<Eintrag> =
        if (name.isBlank()) liste else liste.filter { it.herausgeber.trim().equals(name, ignoreCase = true) }

    // English-language sources of version 0.77: switched off until the user chooses them, so that an existing selection
    // does not grow silently.
    val ENGLISCH_NEU = listOf(
        "cbc", "cna", "hindustan-times", "boc", "ezb-blog", "fed-reden", "eia-presse", "doe",
    )

    // Official authority feeds of version 0.84: switched off until chosen, so that an existing selection
    // does not grow silently.
    val BEHOERDEN_084 = listOf(
        "sec-presse", "cftc-presse", "occ", "fsb", "eba", "ezb-ssm", "fed-bankreg", "fed-enforcement", "uk-ons",
    )

    // Sources that start switched off. Settings.newsAus contains „+Schluessel“ once they are switched on.
    val STANDARD_AUS = setOf("reuters") + ENGLISCH_NEU + BEHOERDEN_084 + NachrichtenZusatz.STANDARD_AUS + RssQuellen.SCHLUESSEL

    private fun partsOf(roh: String): Set<String> = roh.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    // Switched-off sources from the stored text.
    fun disabledSources(roh: String): Set<String> {
        val t = partsOf(roh)
        val an = t.filter { it.startsWith("+") }.map { it.drop(1) }.toSet()
        return t.filterNot { it.startsWith("+") }.toSet() + (STANDARD_AUS - an)
    }

    // Stored text after switching a source on or off.
    fun toggleKind(roh: String, schluessel: String, an: Boolean): String {
        val t = partsOf(roh) - schluessel - "+$schluessel"
        val neu = if (schluessel in STANDARD_AUS) (if (an) t + "+$schluessel" else t) else (if (an) t else t + schluessel)
        return neu.sorted().joinToString(",")
    }

    // „Nur englische Quellen“ (only English sources): English sources and those without a fixed language remain.
    fun onlyEnglishSources(quellen: List<Quelle>, an: Boolean): List<Quelle> =
        if (!an) quellen else quellen.filter { it.sprache.isEmpty() || it.sprache == "en" }

    // Keys of the fixed sources that „Nur englische Quellen“ hides.
    val NICHT_ENGLISCH: Set<String> by lazy {
        val alle = builtInSources(false) + keyedSources("x", "x", "x")
        (alle - onlyEnglishSources(alle, true).toSet()).mapTo(HashSet()) { it.schluessel }
    }

    // Headlines that come only from hidden sources are dropped (stored state, toggling the switch).
    fun dropNonEnglish(liste: List<Eintrag>): List<Eintrag> =
        liste.filterNot { e -> e.quellen.isNotEmpty() && e.quellen.all { it in NICHT_ENGLISCH } }

    private fun googleLanguageParams(deutsch: Boolean) = if (deutsch) "hl=de&gl=DE&ceid=DE:de" else "hl=en-US&gl=US&ceid=US:en"

    // Built-in sources, ordered by provider. The Yahoo feeds bundle the most important securities per topic.
    fun builtInSources(deutsch: Boolean): List<Quelle> = listOf(
        Quelle("tagesschau-boerse", "tagesschau.de", "https://www.tagesschau.de/wirtschaft/finanzen/index~rss2.xml", Kategorie.MAERKTE, Anbieter.TAGESSCHAU, abstandMs = 5 * 60_000L, sprache = "de"),
        Quelle("tagesschau-wirtschaft", "tagesschau.de", "https://www.tagesschau.de/wirtschaft/index~rss2.xml", Kategorie.KONJUNKTUR, Anbieter.TAGESSCHAU, abstandMs = 5 * 60_000L, sprache = "de"),
        Quelle("yahoo-maerkte", "Yahoo Finance", yahooFeedUrl(listOf("^GDAXI", "^STOXX50E", "^GSPC", "^IXIC", "^N225"), deutsch), Kategorie.MAERKTE, Anbieter.YAHOO, sammelt = true),
        Quelle("yahoo-unternehmen", "Yahoo Finance", yahooFeedUrl(listOf("AAPL", "MSFT", "NVDA", "AMZN", "GOOGL", "META", "TSLA", "SAP.DE", "SIE.DE", "ALV.DE", "ASML.AS", "MC.PA", "NOVO-B.CO"), deutsch), Kategorie.UNTERNEHMEN, Anbieter.YAHOO, sammelt = true),
        Quelle("yahoo-rohstoffe", "Yahoo Finance", yahooFeedUrl(listOf("GC=F", "CL=F", "SI=F", "EURUSD=X", "^TNX"), deutsch), Kategorie.ROHSTOFFE_DEVISEN, Anbieter.YAHOO, sammelt = true),
        Quelle("yahoo-krypto", "Yahoo Finance", yahooFeedUrl(listOf("BTC-USD", "ETH-USD", "SOL-USD", "XRP-USD"), deutsch), Kategorie.KRYPTO, Anbieter.YAHOO, sammelt = true),
        Quelle("google-wirtschaft", "Google News", googleNewsReason(deutsch), Kategorie.MAERKTE, Anbieter.GOOGLE, abstandMs = 10 * 60_000L, google = true),
        Quelle("bbc", "BBC News", "https://feeds.bbci.co.uk/news/business/rss.xml", Kategorie.KONJUNKTUR, Anbieter.PRESSE, kurz = "BBC", sprache = "en"),
        Quelle("ntv", "n-tv", "https://www.n-tv.de/wirtschaft/rss", Kategorie.MAERKTE, Anbieter.PRESSE, sprache = "de"),
        Quelle("handelsblatt", "Handelsblatt", "https://www.handelsblatt.com/contentexport/feed/finanzen", Kategorie.MAERKTE, Anbieter.PRESSE, sprache = "de"),
        Quelle("sz", "Süddeutsche Zeitung", "https://rss.sueddeutsche.de/rss/Wirtschaft", Kategorie.KONJUNKTUR, Anbieter.PRESSE, kurz = "SZ", sprache = "de"),
        Quelle("nyt", "The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/Business.xml", Kategorie.UNTERNEHMEN, Anbieter.PRESSE, kurz = "NYT", sprache = "en"),
        Quelle("fn-adhoc", "finanznachrichten.de", "https://www.finanznachrichten.de/rss-aktien-adhoc", Kategorie.UNTERNEHMEN, Anbieter.PRESSE, kurz = "Ad-hoc", sprache = "de"),
        Quelle("defiant", "The Defiant", "https://thedefiant.io/api/feed", Kategorie.KRYPTO, Anbieter.PRESSE, sprache = "en"),
        Quelle("decrypt", "Decrypt", "https://decrypt.co/feed", Kategorie.KRYPTO, Anbieter.PRESSE, sprache = "en"),
        // derStandard.at: only headline, teaser and link, at most one third of each view, no logos.
        // DER AKTIONAER: reader mode only on tap. Nasdaq: without reader mode.
        Quelle("derstandard", "derStandard.at", "https://www.derstandard.at/rss/wirtschaft", Kategorie.KONJUNKTUR, Anbieter.PRESSE, sprache = "de"),
        Quelle("aktionaer", "DER AKTIONÄR", "https://www.deraktionaer.de/aktionaer-news.rss", Kategorie.UNTERNEHMEN, Anbieter.PRESSE, abstandMs = 30 * 60_000L, sprache = "de"),
        Quelle("nasdaq-maerkte", "Nasdaq", "https://www.nasdaq.com/feed/rssoutbound?category=Markets", Kategorie.MAERKTE, Anbieter.PRESSE, abstandMs = 10 * 60_000L, browserKennung = true, sprache = "en"),
        // English-language newspapers and broadcasters (0.77): headline, teaser and link; personal, non-commercial use
        // in the feed reader (CNA, Hindustan Times), embedding in own UI (CBC).
        Quelle("cbc", "CBC News", "https://www.cbc.ca/webfeed/rss/rss-business", Kategorie.KONJUNKTUR, Anbieter.PRESSE, kurz = "CBC", abstandMs = 10 * 60_000L, sprache = "en"),
        Quelle("cna", "Channel NewsAsia", "https://www.channelnewsasia.com/api/v1/rss-outbound-feed?_format=xml&category=6936", Kategorie.KONJUNKTUR, Anbieter.PRESSE, kurz = "CNA", abstandMs = 10 * 60_000L, sprache = "en"),
        Quelle("hindustan-times", "Hindustan Times", "https://www.hindustantimes.com/feeds/rss/business/rssfeed.xml", Kategorie.KONJUNKTUR, Anbieter.PRESSE, abstandMs = 10 * 60_000L, sprache = "en"),
        Quelle("cnbc-maerkte", "CNBC", "https://www.cnbc.com/id/15839069/device/rss/rss.html", Kategorie.MAERKTE, Anbieter.CNBC, sprache = "en"),
        Quelle("cnbc-top", "CNBC", "https://www.cnbc.com/id/100003114/device/rss/rss.html", Kategorie.UNTERNEHMEN, Anbieter.CNBC, sprache = "en"),
        Quelle("cnbc-wirtschaft", "CNBC", "https://www.cnbc.com/id/20910258/device/rss/rss.html", Kategorie.KONJUNKTUR, Anbieter.CNBC, sprache = "en"),
        Quelle("cnbc-finanzen", "CNBC", "https://www.cnbc.com/id/10000664/device/rss/rss.html", Kategorie.MAERKTE, Anbieter.CNBC, sprache = "en"),
        Quelle("cnbc-ergebnisse", "CNBC", "https://www.cnbc.com/id/15839135/device/rss/rss.html", Kategorie.UNTERNEHMEN, Anbieter.CNBC, sprache = "en"),
        Quelle("reuters", REUTERS_NAME, reutersFeedUrl(deutsch), Kategorie.MAERKTE, Anbieter.REUTERS, abstandMs = 30 * 60_000L, google = true, nurHerausgeber = REUTERS_NAME),
        // Posts by Donald Trump via the archive „Trump's Truth“
        Quelle("truth", "Truth Social", TruthArchiv.addressFrom(100), Kategorie.TRUMP, Anbieter.TRUMP, abstandMs = 15 * 60_000L, art = Art.TRUTH, sprache = "en"),
        Quelle("marketwatch", "MarketWatch", "https://feeds.content.dowjones.io/public/rss/mw_topstories", Kategorie.MAERKTE, Anbieter.MARKETWATCH, nurMitWebAnsicht = true, sprache = "en"),
        Quelle("ezb", if (deutsch) "EZB" else "ECB", "https://www.ecb.europa.eu/rss/press.html", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, anrissVonSeite = true, sprache = "en"),
        Quelle("fed", "Federal Reserve", "https://www.federalreserve.gov/feeds/press_all.xml", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, kurz = "Fed", anrissVonSeite = true, sprache = "en"),
        Quelle("boe", "Bank of England", "https://www.bankofengland.co.uk/rss/news", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, sprache = "en"),
        // Press releases of the Bundesbank: German from feed 633286 (German and English entries mixed),
        // English from „Latest“ 633306 (there is no English press feed); filtered in NewsRepository
        Quelle("bbk", "Deutsche Bundesbank", "https://www.bundesbank.de/service/rss/" + (if (deutsch) "de/633286" else "en/633306") + "/feed.rss", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, kurz = "Bundesbank", nurSprache = true),
        Quelle("snb", if (deutsch) "Schweizerische Nationalbank" else "Swiss National Bank", "https://www.snb.ch/public/rss/" + (if (deutsch) "de" else "en") + "/news", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, kurz = "SNB", anrissVonSeite = true),
        Quelle("bis", if (deutsch) "BIZ (Reden der Notenbanken)" else "BIS (central bankers' speeches)", "https://www.bis.org/doclist/cbspeeches.rss", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN,
            kurz = if (deutsch) "BIZ" else "BIS", abstandMs = 15 * 60_000L, sprache = "en"),
        // Bank of Canada (free with attribution), ECB blog (with attribution), Fed speeches (public domain)
        Quelle("boc", "Bank of Canada", "https://www.bankofcanada.ca/content_type/press-releases/feed/", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, kurz = "BoC", abstandMs = 15 * 60_000L, sprache = "en"),
        Quelle("ezb-blog", if (deutsch) "EZB-Blog" else "ECB Blog", "https://www.ecb.europa.eu/rss/blog.html", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, abstandMs = 15 * 60_000L, sprache = "en"),
        Quelle("fed-reden", if (deutsch) "Federal Reserve (Reden)" else "Federal Reserve (speeches)", "https://www.federalreserve.gov/feeds/speeches.xml", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN,
            kurz = if (deutsch) "Fed Reden" else "Fed speeches", abstandMs = 15 * 60_000L, sprache = "en"),
        Quelle("destatis", "Destatis", "https://www.destatis.de/SiteGlobals/Functions/RSSFeed/DE/RSSNewsfeed/Aktuell.xml", Kategorie.KONJUNKTUR, Anbieter.BEHOERDEN, sprache = "de"),
        Quelle("eu-kommission", if (deutsch) "EU-Kommission" else "European Commission", "https://ec.europa.eu/commission/presscorner/api/rss?language=" + if (deutsch) "de" else "en", Kategorie.KONJUNKTUR, Anbieter.BEHOERDEN),
        Quelle("bea", "US Bureau of Economic Analysis", "https://apps.bea.gov/rss/rss.xml", Kategorie.KONJUNKTUR, Anbieter.BEHOERDEN, kurz = "BEA", abstandMs = 15 * 60_000L, sprache = "en"),
        Quelle("bafin", "BaFin", "https://www.bafin.de/DE/service/rss/_function/RSS_Presse.xml?nn=150166", Kategorie.KONJUNKTUR, Anbieter.BEHOERDEN, abstandMs = 15 * 60_000L, sprache = "de"),
        Quelle("bafin-massnahmen", if (deutsch) "BaFin Maßnahmen" else "BaFin measures", "https://www.bafin.de/DE/service/rss/_function/RSS_Massnahmen.xml?nn=150166", Kategorie.UNTERNEHMEN,
            Anbieter.BEHOERDEN, abstandMs = 30 * 60_000L, sprache = "de"),
        Quelle("eia", "US Energy Information Administration", "https://www.eia.gov/rss/todayinenergy.xml", Kategorie.ROHSTOFFE_DEVISEN, Anbieter.BEHOERDEN, kurz = "EIA", abstandMs = 30 * 60_000L, sprache = "en"),
        // Press releases of the EIA and news of the US Department of Energy (public domain, naming the agency)
        Quelle("eia-presse", "US Energy Information Administration", "https://www.eia.gov/rss/press_rss.xml", Kategorie.ROHSTOFFE_DEVISEN, Anbieter.BEHOERDEN,
            kurz = if (deutsch) "EIA Presse" else "EIA press", abstandMs = 30 * 60_000L, sprache = "en"),
        Quelle("doe", "US Department of Energy", "https://www.energy.gov/rss/energygov/2193718", Kategorie.ROHSTOFFE_DEVISEN, Anbieter.BEHOERDEN, kurz = "DOE", abstandMs = 30 * 60_000L, sprache = "en"),
        // Additional official authority and supervisory feeds (0.84, switched off until chosen)
        Quelle("sec-presse", "US Securities and Exchange Commission", "https://www.sec.gov/news/pressreleases.rss", Kategorie.UNTERNEHMEN, Anbieter.BEHOERDEN, kurz = "SEC", abstandMs = 15 * 60_000L, sprache = "en"),
        Quelle("cftc-presse", "US Commodity Futures Trading Commission", "https://www.cftc.gov/RSS/RSSGP/rssgp.xml", Kategorie.ROHSTOFFE_DEVISEN, Anbieter.BEHOERDEN, kurz = "CFTC", abstandMs = 15 * 60_000L, sprache = "en"),
        Quelle("occ", "Office of the Comptroller of the Currency", "https://www.occ.gov/rss/occ_news.xml", Kategorie.UNTERNEHMEN, Anbieter.BEHOERDEN, kurz = "OCC", abstandMs = 30 * 60_000L, sprache = "en"),
        Quelle("fsb", "Financial Stability Board", "https://www.fsb.org/feed/?content_type=announcements%2Cpress-releases&post_type%5B0%5D=post", Kategorie.KONJUNKTUR, Anbieter.BEHOERDEN, kurz = "FSB", abstandMs = 30 * 60_000L, sprache = "en"),
        Quelle("eba", if (deutsch) "Europäische Bankenaufsicht" else "European Banking Authority", "https://www.eba.europa.eu/news-press/news/rss.xml", Kategorie.UNTERNEHMEN, Anbieter.BEHOERDEN, kurz = "EBA", abstandMs = 30 * 60_000L, sprache = "en"),
        Quelle("ezb-ssm", if (deutsch) "EZB Bankenaufsicht" else "ECB Banking Supervision", "https://www.bankingsupervision.europa.eu/rss/press.html", Kategorie.UNTERNEHMEN, Anbieter.BEHOERDEN,
            kurz = if (deutsch) "EZB Aufsicht" else "ECB SSM", abstandMs = 30 * 60_000L, sprache = "en"),
        Quelle("fed-bankreg", if (deutsch) "Federal Reserve (Bankenaufsicht)" else "Federal Reserve (bank regulation)", "https://www.federalreserve.gov/feeds/press_bcreg.xml", Kategorie.UNTERNEHMEN, Anbieter.BEHOERDEN,
            kurz = if (deutsch) "Fed Aufsicht" else "Fed BankReg", abstandMs = 30 * 60_000L, sprache = "en"),
        Quelle("fed-enforcement", if (deutsch) "Federal Reserve (Maßnahmen)" else "Federal Reserve (enforcement)", "https://www.federalreserve.gov/feeds/press_enforcement.xml", Kategorie.UNTERNEHMEN, Anbieter.BEHOERDEN,
            kurz = if (deutsch) "Fed Maßnahmen" else "Fed Enforcement", abstandMs = 30 * 60_000L, sprache = "en"),
        Quelle("uk-ons", "UK Office for National Statistics", "https://www.ons.gov.uk/releasecalendar?rss&highlight=true&limit=25&page=1&release-type=type-published&sort=date-newest", Kategorie.KONJUNKTUR, Anbieter.BEHOERDEN, kurz = "ONS", abstandMs = 30 * 60_000L, sprache = "en"),
    ) + lettersAndBlogs() + NachrichtenZusatz.QUELLEN + RssQuellen.allOf(deutsch) + RssQuellenKrieg.sourcesOf()

    // Letters of investors and companies and blogs on economics and investing, English and German. Letters
    // come from overview pages (Briefquellen), blogs as feeds; letter pages are queried at most every six hours, blogs once per hour.
    private fun lettersAndBlogs(): List<Quelle> {
        fun letterSource(s: String, name: String, url: String, regel: Briefquellen.Regel) =
            Quelle("brief-$s", name, url, Kategorie.BRIEFE, Anbieter.BRIEFE, abstandMs = 6 * 3_600_000L, art = Art.SEITE, regel = regel, sprache = "en")
        fun blogSource(s: String, name: String, url: String, volltext: Boolean = false, sprache: String = "en") =
            Quelle("blog-$s", name, url, Kategorie.BLOGS, Anbieter.BRIEFE, abstandMs = 60 * 60_000L, volltext = volltext, sprache = sprache)
        // Name and page of the senders that „Was Investoren schreiben“ also reads are in engine/Investorenbriefe.kt
        val gemeinsam = app.tryfolio.engine.Investorenbriefe.GEMEINSAM
        // The sender is in the title: identical titles of different senders would otherwise collapse into one row
        val aktionaere = "Brief an die Aktionäre {jahr}" to "Letter to shareholders {jahr}"
        return listOf(
            letterSource("oaktree", gemeinsam.getValue("oaktree").name, gemeinsam.getValue("oaktree").seite,
                Briefquellen.Regel("datetime=\">?(\\d{4}-\\d{2}-\\d{2})T[^\"]*\"[^>]*>[^<]*</time>\\s*<a class=\"oc-title-link\" href=\"(/insights/memo/[^\"]+)\">([^<]+)</a>", 2,
                    "https://www.oaktreecapital.com", "Memo: {titel}", "Memo: {titel}", titel = 3, datum = 1, anzahl = 3)),
            letterSource("markel", "Markel (Tom Gayner)", "https://www.mklgroup.com/who-we-are/shareholder-letters",
                Briefquellen.Regel("(https://content\\.markel\\.com/api/public/content/shareholder-letter-(\\d{4}))", 1, "https://www.mklgroup.com", "Markel: " + aktionaere.first, "Markel: " + aktionaere.second, jahr = 2)),
            letterSource("fairfax", gemeinsam.getValue("fairfax").name, gemeinsam.getValue("fairfax").seite,
                Briefquellen.Regel("href=\"([^\"]*Shareholders?-Letter-(\\d{4})[^\"]*\\.pdf)\"", 1, "https://www.fairfax.ca", "Fairfax: " + aktionaere.first, "Fairfax: " + aktionaere.second, jahr = 2)),
            letterSource("jpm", "JPMorgan Chase (Jamie Dimon)", "https://www.jpmorganchase.com/ir/annual-report",
                Briefquellen.Regel("(/ir/annual-report/(\\d{4})/ar-ceo-letters)", 1, "https://www.jpmorganchase.com", "JPMorgan Chase: " + aktionaere.first, "JPMorgan Chase: " + aktionaere.second, jahr = 2)),
            letterSource("himcap", gemeinsam.getValue("himalaya").name, gemeinsam.getValue("himalaya").seite,
                Briefquellen.Regel("href=\"([^\"]*\\.pdf)\"", 1, "https://www.himcap.com", "{titel}", "{titel}", anzahl = 2, ohne = "Chinese")),
            letterSource("montaka", gemeinsam.getValue("montaka").name, gemeinsam.getValue("montaka").seite,
                Briefquellen.Regel("href=\"(https://montaka\\.com/quarterly-update-q[1-4]-(\\d{4})/)\"", 1, "https://montaka.com", "{titel}", "{titel}", jahr = 2)),
            blogSource("fred", "FRED Blog (Federal Reserve St. Louis)", "https://fred.stlouisfed.org/blog/rss"),
            blogSource("bu", "Bank Underground (Bank of England)", "https://bankunderground.co.uk/feed/", volltext = true),
            blogSource("feds", "FEDS Notes (Federal Reserve)", "https://www.federalreserve.gov/feeds/feds_notes.xml"),
            blogSource("damodaran", "Musings on Markets (Aswath Damodaran)", "https://aswathdamodaran.blogspot.com/feeds/posts/default?max-results=10", volltext = true),
            blogSource("awocs", "A Wealth of Common Sense", "https://awealthofcommonsense.com/feed/"),
            blogSource("odad", "Of Dollars And Data", "https://ofdollarsanddata.com/feed/", volltext = true),
            blogSource("klement", "Klement on Investing", "https://klementoninvesting.substack.com/feed", volltext = true),
            blogSource("ifo", "ifo Institut", "https://www.ifo.de/pressemitteilungen/rss.xml", sprache = "de"),
            blogSource("iw", "IW Köln", "https://www.iwkoeln.de/rss/iw-kurzberichte-deutschsprachig.xml", sprache = "de"),
            blogSource("diw", "DIW Berlin", "https://www.diw.de/de/rss_publications.xml", sprache = "de"),
            blogSource("makronom", "Makronom", "https://makronom.de/feed", sprache = "de"),
            blogSource("kommer", "Gerd Kommer", "https://gerd-kommer.de/feed/", volltext = true, sprache = "de"),
        )
    }

    // Sources with own key; without key the provider is missing. Intervals according to the quotas
    // (Abrufkontingent.REGELN): Guardian two queries per 15 minutes (at most 192 per day, limit 450),
    // Finnhub four categories per 10 minutes, Alpha Vantage one query per hour (limit 22 per day).
    fun keyedSources(guardian: String, finnhub: String, alphaVantage: String): List<Quelle> = buildList {
        if (guardian.isNotBlank()) {
            add(Quelle("guardian-maerkte", "The Guardian", NachrichtenApis.guardianListUrl(guardian, tag = "business/stock-markets"), Kategorie.MAERKTE, Anbieter.GUARDIAN, abstandMs = 15 * 60_000L, art = Art.GUARDIAN, sprache = "en"))
            add(Quelle("guardian-wirtschaft", "The Guardian", NachrichtenApis.guardianListUrl(guardian, rubrik = "business"), Kategorie.KONJUNKTUR, Anbieter.GUARDIAN, abstandMs = 15 * 60_000L, art = Art.GUARDIAN, sprache = "en"))
        }
        if (finnhub.isNotBlank()) {
            add(Quelle("finnhub-maerkte", "Finnhub", NachrichtenApis.finnhubNewsUrl("general"), Kategorie.MAERKTE, Anbieter.FINNHUB, abstandMs = 10 * 60_000L, art = Art.FINNHUB, sprache = "en", kopf = FinnhubKurse.headerOf(finnhub)))
            add(Quelle("finnhub-uebernahmen", "Finnhub", NachrichtenApis.finnhubNewsUrl("merger"), Kategorie.UNTERNEHMEN, Anbieter.FINNHUB, abstandMs = 10 * 60_000L, art = Art.FINNHUB, sprache = "en", kopf = FinnhubKurse.headerOf(finnhub)))
            add(Quelle("finnhub-devisen", "Finnhub", NachrichtenApis.finnhubNewsUrl("forex"), Kategorie.ROHSTOFFE_DEVISEN, Anbieter.FINNHUB, abstandMs = 10 * 60_000L, art = Art.FINNHUB, sprache = "en", kopf = FinnhubKurse.headerOf(finnhub)))
            add(Quelle("finnhub-krypto", "Finnhub", NachrichtenApis.finnhubNewsUrl("crypto"), Kategorie.KRYPTO, Anbieter.FINNHUB, abstandMs = 10 * 60_000L, art = Art.FINNHUB, sprache = "en", kopf = FinnhubKurse.headerOf(finnhub)))
        }
        if (alphaVantage.isNotBlank()) {
            add(Quelle("alphavantage", "Alpha Vantage", NachrichtenApis.alphaVantageNewsUrl(alphaVantage), Kategorie.MAERKTE, Anbieter.ALPHAVANTAGE, abstandMs = 60 * 60_000L, art = Art.ALPHAVANTAGE, sprache = "en"))
        }
    }

    // On Android every source is readable in the app.
    fun isReadableHere(q: Quelle): Boolean = true

    // Sites whose terms expressly permit reading the article text (free with source or public domain): the
    // text is there immediately. For all others the original page loads first as in a browser, „Nur Text anzeigen“
    // then switches to the text (NewsSheet).
    private val TEXT_ERLAUBT = listOf(
        "ecb.europa.eu", "federalreserve.gov", "snb.ch", "bankofengland.co.uk", "destatis.de", "ec.europa.eu", "commission.europa.eu",
        "bea.gov", "bis.org", "eia.gov",
    )

    fun isTextAllowed(link: String): Boolean = host(link).let { h -> TEXT_ERLAUBT.any { h == it || h.endsWith(".$it") } }

    // Allowlist: only pages of these hosts does the app read out on its own (official bodies, central banks, Wikipedia and the
    // hosts of the blogs whose feed carries the whole post). Everything else, including new feeds and the user's own feeds,
    // loads as original page, the text comes from the loaded page only on the tap „Nur Text anzeigen“.
    private val AUTOMATISCH = TEXT_ERLAUBT + listOf(
        "bankingsupervision.europa.eu", "eba.europa.eu", "ema.europa.eu", "bundesbank.de", "bankofcanada.ca", "bafin.de", "energy.gov",
        "cftc.gov", "occ.gov", "fsb.org", "ons.gov.uk", "stlouisfed.org", "wikipedia.org",
        "bankunderground.co.uk", "aswathdamodaran.blogspot.com", "ofdollarsanddata.com", "klementoninvesting.substack.com",
        "gerd-kommer.de", "calculatedrisk.substack.com",
    )

    fun isAutoReadable(link: String): Boolean = host(link).let { h -> AUTOMATISCH.any { h == it || h.endsWith(".$it") } }

    // No automatic extraction: original page first, text only on tap. quelle remains for existing calls, the name of a
    // publisher never turns a Google News page into an automatically read one.
    @Suppress("UNUSED_PARAMETER")
    fun lacksReaderMode(link: String, quelle: String = ""): Boolean = !isAutoReadable(link)

    // Sources whose entries may make up at most one third in every view.
    val DRITTEL = setOf("derstandard")

    // Fetch of a source: keep only the newest entries of a DRITTEL source, at least one.
    fun limited(q: Quelle, liste: List<Eintrag>): List<Eintrag> {
        if (q.schluessel !in DRITTEL || liste.isEmpty()) return liste
        return liste.take(maxOf(1, liste.size / 3))
    }

    // STANDARD article: key of a DRITTEL source, mention in quellenText, herausgeber or quelle or
    // the host of the link.
    fun isDefaultNews(e: Eintrag): Boolean = e.quellen.any { it in DRITTEL } ||
        listOf(e.quellenText, e.herausgeber, e.quelle).any { it.contains("derStandard", true) || it.contains("DER STANDARD", true) } ||
        host(e.link).let { it == "derstandard.at" || it.endsWith(".derstandard.at") }

    // Finished display list: STANDARD articles at most as many as half of the others, i.e. one third
    // of the list; the newest remain, the order is otherwise the same. Without other entries no
    // STANDARD article remains.
    fun tercileLight(liste: List<Eintrag>): List<Eintrag> {
        var uebrig = liste.count { !isDefaultNews(it) } / 2
        return liste.filter { e -> if (isDefaultNews(e)) { if (uebrig > 0) { uebrig--; true } else false } else true }
    }

    private fun isGoogleNewsLink(link: String) = host(link) == "news.google.com"

    // Only headline, teaser and link, no reader mode, not even on tap: derStandard.at, Nasdaq and Reuters (only the
    // source „Reuters“, not Reuters articles in other feeds).
    private val KEIN_LESEMODUS = listOf("derstandard.at", "derstandard.de", "nasdaq.com") + NachrichtenZusatz.KEIN_LESEMODUS
    private val KEIN_LESEMODUS_NAMEN = listOf("derStandard.at", "derStandard", "DER STANDARD", "Nasdaq")

    fun isReaderModeBlocked(link: String, quelle: String = ""): Boolean = host(link).let { h ->
        KEIN_LESEMODUS.any { h == it || h.endsWith(".$it") } ||
            KEIN_LESEMODUS_NAMEN.any { quelle.contains(it, ignoreCase = true) } ||
            quelle.trim().equals(REUTERS_NAME, ignoreCase = true)
    }

    // Only headline, source, time and „Im Browser oeffnen“ (open in browser): no reader mode, not even on tap, and no teaser from the feed.
    // Reason: the terms of use of SPIEGEL (also manager magazin, 11Freunde) and FAZ prohibit extraction with technical
    // aids and technology that hides advertising. Hosts and publisher names at Google News; names only in full, so that for example
    // „Tagesspiegel“ is not hit.
    private val NUR_SCHLAGZEILE = listOf("spiegel.de", "manager-magazin.de", "11freunde.de", "faz.net")
    private val NUR_SCHLAGZEILE_NAMEN = setOf(
        "der spiegel", "spiegel", "spiegel.de", "spiegel online", "manager magazin", "manager-magazin.de", "11freunde", "11freunde.de",
        "faz", "f.a.z.", "faz.net", "frankfurter allgemeine", "frankfurter allgemeine zeitung",
    )
    private val NUR_SCHLAGZEILE_MUSTER = listOf(
        Regex("^(?:der\\s+)?spiegel(?:$|\\+|\\.de|[\\s\\-–:|/])", RegexOption.IGNORE_CASE),
        Regex("(?<![\\p{L}\\p{N}])manager[\\s-]magazin(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE),
        Regex("(?<![\\p{L}\\p{N}])11\\s*freunde(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE),
        Regex("(?<![\\p{L}\\p{N}])(?:f\\.a\\.z\\.?|faz)(?:\\.net|\\+|(?![\\p{L}\\p{N}]))", RegexOption.IGNORE_CASE),
        Regex("(?<![\\p{L}\\p{N}])frankfurter\\s+allgemeine(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE),
    )

    // quelle: publisher or source text (also „Herausgeber · Feed“)
    fun isHeadlineOnly(link: String, quelle: String = ""): Boolean = host(link).let { h ->
        NUR_SCHLAGZEILE.any { h == it || h.endsWith(".$it") } ||
            quelle.split(Regex("·|\\s{2,}")).any { teil ->
                val t = teil.trim().lowercase()
                t in NUR_SCHLAGZEILE_NAMEN || NUR_SCHLAGZEILE_MUSTER.any { it.containsMatchIn(t) }
            }
    }

    // Domains without reloaded publisher logos or favicons (derStandard.at and isHeadlineOnly publishers).
    private val OHNE_LOGO_HOSTS = listOf("derstandard.at", "derstandard.de") + NUR_SCHLAGZEILE

    fun hasNoSourceLogo(domain: String): Boolean {
        val d = domain.trim().lowercase().removePrefix("www.")
        return d.isNotEmpty() && OHNE_LOGO_HOSTS.any { d == it || d.endsWith(".$it") }
    }

    // Entry without teaser and full text if it may appear only as a headline.
    fun stripTeaser(e: Eintrag): Eintrag =
        if ((e.zusammenfassung.isNotEmpty() || e.absaetze.isNotEmpty()) && isHeadlineOnly(e.link, e.quellenText))
            e.copy(zusammenfassung = "", zusammenfassungGekuerzt = false, absaetze = emptyList())
        else e

    // Entries only for the news list; widgets, notifications and review leave them out.
    val NUR_ANSICHT = setOf(
        "derstandard", "nasdaq-maerkte", "reuters",
        "faz-finanzen", "faz-wirtschaft", "spiegel-wirtschaft", "spiegel-unternehmen", "mm-finanzen",
    ) + NachrichtenZusatz.NUR_ANSICHT

    fun isViewOnly(e: Eintrag): Boolean =
        e.quellen.any { it in NUR_ANSICHT } || isReaderModeBlocked(e.link, e.quellenText) || isHeadlineOnly(e.link, e.quellenText)

    private fun host(link: String): String = runCatching { java.net.URI(link).host.orEmpty().lowercase() }.getOrDefault("")

    // Articles of this source can be read here only in the browser.
    fun isBrowserOnly(link: String): Boolean = !app.tryfolio.plattform.Plattform.webAnsicht && link.contains("marketwatch.com/")

    // Own feed as a source (provider „Eigene Feeds“).
    fun eigene(name: String, url: String): Quelle =
        Quelle("eigen:$url", name.ifBlank { domain(url) }, url, Kategorie.EIGENE, Anbieter.EIGENE)

    // A headline. quellen: keys of all feeds it appears in; kategorien: their topics.
    @kotlinx.serialization.Serializable
    data class Eintrag(
        val titel: String,
        val link: String,
        val zeit: Long,
        val zusammenfassung: String = "",
        // Publisher (at Yahoo the site of the article, e.g. reuters.com), otherwise the name of the source.
        val herausgeber: String = "",
        // Name of the feed the headline comes from (attribution).
        val quelle: String = "",
        val kategorien: Set<Kategorie> = emptySet(),
        val quellen: Set<String> = emptySet(),
        val autor: String = "",
        val gemerktAm: Long = 0L,
        // Financial topics of a Truth Social post, see TruthNews.themen.
        val themen: List<String> = emptyList(),
        // Whole post from the feed (Quelle.volltext), only in memory.
        val absaetze: List<String> = emptyList(),
        // The summary ends in the middle of the text (teaser from the page); the UI shows the fade there.
        val zusammenfassungGekuerzt: Boolean = false,
    ) {
        val id: String get() = link.ifBlank { titel }

        // Attribution for the list: publisher and, if different, the feed („reuters.com · Yahoo Finance“).
        val quellenText: String
            get() = if (herausgeber.isBlank() || herausgeber.equals(quelle, true)) quelle
            else if (quelle.isBlank()) herausgeber else "$herausgeber  $quelle"
    }

    // Reading

    // Raw data of a feed as text. The encoding is in the XML header line; if it is missing, UTF-8 applies. Going by the
    // HTTP header alone, umlauts of some authority feeds arrive garbled.
    fun text(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        val kopf = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
        val name = Regex("encoding=[\"']([A-Za-z0-9._-]+)[\"']").find(kopf)?.groupValues?.get(1)
        val cs = name?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
        // Some feeds (Handelsblatt, BIS) declare UTF-8 and deliver Windows-1252: then the replacement characters predominate.
        // A truncated end or a stray byte does not tip the feed over, a coincidentally valid pair („ß“ before
        // „““) does not stop the switch.
        if (cs == Charsets.UTF_8) {
            val utf = String(bytes, Charsets.UTF_8)
            // Replacement characters that the source itself sends (EF BF BD) are valid
            val echt = (0 until bytes.size - 2).count { bytes[it] == 0xEF.toByte() && bytes[it + 1] == 0xBF.toByte() && bytes[it + 2] == 0xBD.toByte() }
            val kaputt = utf.count { it == ERSATZ } - echt
            val gut = utf.count { it.code >= 0x80 && it != ERSATZ } + echt
            return if (kaputt > gut) String(bytes, Charset.forName("windows-1252")) else utf
        }
        // The reverse (Markets Insider): header ISO-8859-1, content valid UTF-8 with multi-byte characters
        if ((cs == Charsets.ISO_8859_1 || cs.name().equals("windows-1252", true)) && isMultibyteUtf8(bytes)) return String(bytes, Charsets.UTF_8)
        return String(bytes, cs)
    }

    // Valid UTF-8 with at least one multi-byte character (real Latin-1 with umlauts fails here).
    private fun isMultibyteUtf8(b: ByteArray): Boolean {
        var i = 0
        var mehr = false
        while (i < b.size) {
            val c = b[i].toInt() and 0xFF
            val n = when { c < 0x80 -> 0; c in 0xC2..0xDF -> 1; c in 0xE0..0xEF -> 2; c in 0xF0..0xF4 -> 3; else -> return false }
            if (i + n > b.size - 1 && n > 0) return false
            for (j in 1..n) if ((b[i + j].toInt() and 0xC0) != 0x80) return false
            if (n > 0) mehr = true
            i += n + 1
        }
        return mehr
    }

    private const val ERSATZ = '\uFFFD'

    // Paragraphs of a whole post from the feed (HTML in CDATA or as entities). Without <p> (Blogger)
    // line breaks and blocks separate.
    fun feedParagraphs(roh: String): List<String> {
        var html = stripCdata(roh)
        if (!html.contains('<') && html.contains("&lt;")) {
            html = html.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        }
        html = html.replace(Regex("<(script|style|figure|iframe)\\b[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
        // The paragraph tags carry the text only if they cover most of it (otherwise running text in div/br)
        val p = Regex("""<(p|li|h[2-4])\b[^>]*>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).findAllSparingly(html)
            .map { toPlainText(Sonderleser.entitiesOf(it.groupValues[2].replace(Regex("<[^>]+>"), " "))) }.filter { it.length >= 3 }.toList()
        val gesamt = toPlainText(Sonderleser.entitiesOf(html.replace(Regex("<[^>]+>"), " "))).length
        val zeilen = if (p.sumOf { it.length } >= 200 && p.sumOf { it.length } >= gesamt * 0.6) p
        else html.replace(Regex("(?i)<br\\s*/?>|</(div|p|li|h[1-6])>"), "\n").split('\n')
            .map { toPlainText(Sonderleser.entitiesOf(it.replace(Regex("<[^>]+>"), " "))) }.filter { it.length >= 3 }
        // The reader reads very long posts from the page instead of silently cutting them off
        return if (zeilen.size > MAX_ABSAETZE) emptyList() else zeilen
    }

    private const val MAX_ABSAETZE = 400

    private val itemRx = Regex("<item(?:\\s[^>]*)?>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val entryRx = Regex("<entry(?:\\s[^>]*)?>(.*?)</entry>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

    private fun fieldOf(block: String, name: String): String? =
        Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)?.groupValues?.get(1)

    private fun stripCdata(s: String): String = s.trim().removePrefix("<![CDATA[").removeSuffix("]]>").trim()

    // Display title: an em dash with spaces becomes a middle dot, a lone one an en dash.
    fun cleanFeedTitle(t: String): String =
        t.replace(Regex("\\s+\u2014\\s+"), "  ").replace("\u2014", "\u2013")

    private val RESTENTITAET = Regex("&(quot|apos|amp|lt|gt|nbsp|#\\d+|#x[0-9a-fA-F]+);")

    private fun entitiesOf(s: String): String {
        var t = s.replaceSparingly(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: m.value }
        t = t.replaceSparingly(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: m.value }
        return t.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }

    // Text without markup and with entities resolved.
    fun toPlainText(s: String): String {
        var t = stripCdata(s).replace(Regex("<!\\[CDATA\\[|]]>"), "")
        t = t.replace(Regex("<[^>]+>"), " ")
        t = entitiesOf(t)
        // [0.84] Double-encoded (Nasdaq: "&amp;quot;Magnificent Seven&amp;quot;"): a second pass
        if (RESTENTITAET.containsMatchIn(t)) t = entitiesOf(t)
        // Remove markup written as entities (&lt;b&gt;) only after resolving; only what looks like a tag
        t = t.replace(Regex("</?[A-Za-z][^<>]*>"), " ")
        // Non-breaking spaces (also from &#160; and &nbsp;) become normal spaces
        t = t.replace('\u00A0', ' ')
        return t.replace(Regex("\\s+"), " ").trim()
    }

    // Addresses in the text, with and without scheme („https://reut.rs/4iv9RuX“, „reut.rs/4iv9RuX“).
    private val ADRESSE = Regex("(?i)\\bhttps?://\\S+|\\b(?:[a-z0-9-]+\\.)+[a-z]{2,}/\\S*")

    fun stripUrls(s: String): String = s.replace(ADRESSE, " ").replace(Regex("\\s+"), " ").trim()

    // First address in the text, the full one before the one without scheme.
    fun linkEntries(s: String): String? {
        val voll = Regex("(?i)\\bhttps?://\\S+").find(s)?.value
        val url = voll ?: ADRESSE.find(s)?.value?.let { "https://$it" } ?: return null
        return url.trimEnd('.', ',', ')', ';', ':', '!', '?', '"', '\'', '”', '“')
    }

    // Title for an entry without title (Bluesky): the text without addresses. A long text ends at the first
    // sentence end after 40 characters, otherwise it is shown in full.
    fun titleFromText(text: String): String {
        val t = stripUrls(text)
        if (t.length <= 140) return t
        val satz = Regex("[.!?](\\s|$)").findAll(t.take(141)).map { it.range.first }.firstOrNull { it >= 40 }
        return if (satz != null) t.take(satz + 1) else t
    }

    // Time from RSS (RFC 1123, also with a single-digit day or „GMT“) or Atom (ISO 8601); 0 = unknown.
    fun timeOf(s: String?): Long {
        var t = s?.let { toPlainText(it) }?.takeIf { it.isNotBlank() } ?: return 0L
        // RFC 1123 does not know US time zones as abbreviations (BEA: „08:30:00 EDT“)
        t = t.replace(Regex(" (EDT|EST|CDT|CST|MDT|MST|PDT|PST|CEST|CET|BST|UT|UTC|Z)$")) { m ->
            " " + when (m.groupValues[1]) {
                "EDT" -> "-0400"; "EST", "CDT" -> "-0500"; "CST", "MDT" -> "-0600"; "MST", "PDT" -> "-0700"; "PST" -> "-0800"
                "CEST" -> "+0200"; "CET", "BST" -> "+0100"; else -> "GMT"
            }
        }
        // Without zone: read as UTC
        if (Regex("^[A-Za-z]{3}, \\d{1,2} [A-Za-z]{3} \\d{4} \\d{2}:\\d{2}(:\\d{2})?$").matches(t)) t += " GMT"
        runCatching { return ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        runCatching { return java.time.OffsetDateTime.parse(t).toInstant().toEpochMilli() }
        runCatching { return java.time.Instant.parse(t).toEpochMilli() }
        runCatching { return java.time.LocalDateTime.parse(t).toInstant(java.time.ZoneOffset.UTC).toEpochMilli() }
        return 0L
    }

    // Domain of a link without „www.“, as publisher.
    fun domain(link: String): String = runCatching { java.net.URI(link).host.orEmpty().removePrefix("www.") }.getOrDefault("")

    // Publication time of an entry: for Atom first „published“ (a later change is not a new
    // report), for RSS „pubDate“; the respective other fields serve as fallback.
    private fun releaseTimeFrom(b: String, atom: Boolean): Long {
        val namen = if (atom) listOf("published", "updated", "dc:date") else listOf("pubDate", "published", "dc:date")
        for (n in namen) {
            val z = fieldOf(b, n)?.let { timeOf(it) } ?: 0L
            if (z > 0) return z
        }
        return 0L
    }

    // Link without tracking parameters (utm_…, .tsrc) and without double slashes in the path; query and anchor otherwise stay as they are.
    internal fun cleanLink(link: String): String {
        val ende = link.indexOfFirst { it == '?' || it == '#' }.let { if (it < 0) link.length else it }
        val pfad = link.substring(0, ende).replace(Regex("(?<!:)//"), "/")
        val rest = link.substring(ende)
        if (!rest.startsWith("?")) return pfad + rest
        val anker = rest.indexOf('#').let { if (it < 0) rest.length else it }
        val abfrage = rest.substring(1, anker).split('&').filter { it.isNotEmpty() && !it.startsWith("utm_") && !it.startsWith(".tsrc") }
        return pfad + (if (abfrage.isEmpty()) "" else "?" + abfrage.joinToString("&")) + rest.substring(anker)
    }

    // Entries of an RSS or Atom feed. quelle is the name of the feed; herausgeberAusLink: publisher from
    // the domain of the link (for Yahoo, which collects articles of other sites), otherwise the name of the feed.
    // Resolve relative links (e.g. at DIW „/de/diw_01...html“) against the address of the feed (5.94); without
    // address or with a broken link it stays as it is.
    fun absoluteUrl(link: String, basis: String): String {
        if (link.isBlank() || basis.isBlank() || Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(link)) return link
        return runCatching { java.net.URI(basis).resolve(link.replace(" ", "%20")).toString() }.getOrDefault(link)
    }

    // Link of an Atom entry (5.96): rel="alternate" or without rel, otherwise the first with an address. Blogger puts
    // comment and edit links before the link to the post.
    private val atomLinkRx = Regex("<link(?=[\\s/>])[^>]*>", RegexOption.IGNORE_CASE)
    private val hrefRx = Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
    private val relRx = Regex("rel=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    private fun atomLink(b: String): String {
        val links = atomLinkRx.findAll(b).mapNotNull { m ->
            val href = hrefRx.find(m.value)?.groupValues?.get(1) ?: return@mapNotNull null
            relRx.find(m.value)?.groupValues?.get(1)?.lowercase() to href
        }.toList()
        return (links.firstOrNull { it.first == null || it.first == "alternate" } ?: links.firstOrNull())?.second.orEmpty()
    }

    // basis (5.94): address of the feed for relative links.
    // google: publisher from <source>, without teaser; volltext: whole post from content:encoded or Atom content.
    fun readFrom(
        xml: String, quelle: String, kategorie: Kategorie, herausgeberAusLink: Boolean = false, schluessel: String = "", basis: String = "",
        google: Boolean = false, volltext: Boolean = false,
    ): List<Eintrag> {
        val rss = itemRx.findAllSparingly(xml).map { it.groupValues[1] }.toList()
        val bloecke = rss.ifEmpty { entryRx.findAllSparingly(xml).map { it.groupValues[1] }.toList() }
        val atom = rss.isEmpty()
        return bloecke.mapNotNull { b ->
            // Advertising in the feed (wallstreet-online: entry with id 0)
            if (!atom && fieldOf(b, "id")?.let { toPlainText(it) } == "0") return@mapNotNull null
            val roh = (fieldOf(b, "description") ?: fieldOf(b, "summary") ?: fieldOf(b, "content"))?.let { toPlainText(it) }.orEmpty()
            // Without a leading date as with the SNB, that is shown next to it anyway; without the own name in front
            // („FinancialJuice: …“)
            val feldTitel = fieldOf(b, "title")?.let { t ->
                cleanFeedTitle(toPlainText(t)).replace(Regex("^\\d{4}-\\d{2}-\\d{2}\\s*[-–]\\s*"), "").let { if (quelle.isNotBlank()) it.removePrefix("$quelle: ") else it }
            }?.takeIf { it.isNotBlank() }
            // Posts without title (Bluesky): title from the text
            val ohneTitel = feldTitel == null
            val titel0 = feldTitel ?: titleFromText(roh).takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // Google appends the publisher to the title („… - WELT“)
            val googleQuelle = if (google) fieldOf(b, "source")?.let { toPlainText(it) }.orEmpty() else ""
            val titel = if (googleQuelle.isNotBlank()) titel0.removeSuffix(" - $googleQuelle").trim() else titel0
            val link = if (atom) atomLink(b) else fieldOf(b, "link")?.let { stripCdata(it) }.orEmpty()
            var sauber = cleanLink(absoluteUrl(toPlainText(link).trim(), basis))
            // Bluesky post with link to the article: the article is the target, the post the teaser
            if (ohneTitel && host(sauber) == "bsky.app") linkEntries(roh)?.let { sauber = it }
            val zeit = releaseTimeFrom(b, atom)
            val text = if (google) "" else if (ohneTitel) stripUrls(roh).takeIf { it.length > titel.length }.orEmpty() else roh
            // Whole post from content:encoded, Atom content or a long description (ZeroHedge)
            val vollRoh = if (!volltext) null else fieldOf(b, "content:encoded") ?: (if (atom) fieldOf(b, "content") else null)
                ?: fieldOf(b, "description")?.takeIf { roh.length > 1500 }
            val voll = vollRoh?.let { feedParagraphs(it) }.orEmpty()
            Eintrag(
                titel = titel,
                link = sauber,
                zeit = zeit,
                // Authority feeds often repeat the title as description
                zusammenfassung = text.takeIf { it != titel }.orEmpty().take(400),
                herausgeber = if (googleQuelle.isNotBlank()) googleQuelle else if (herausgeberAusLink) domain(sauber) else quelle,
                absaetze = voll,
                quelle = quelle,
                kategorien = setOf(kategorie),
                quellen = if (schluessel.isBlank()) emptySet() else setOf(schluessel),
            ).let { stripTeaser(it) }
        }
    }

    // [Recht] Teaser of publisher feeds: very short (§ 87g Abs. 2 Nr. 4 UrhG names individual words and very short excerpts), cut off
    // at a word end, the UI then shows the fade. Authorities, central banks, blogs and letters remain unaffected.
    const val ANRISS_PRESSE_MAX = 160

    // Publisher feeds: press, tagesschau.de, CNBC, MarketWatch and the Yahoo aggregate feeds, without full text from the feed
    fun isPublisherFeed(q: Quelle): Boolean =
        !q.volltext && q.art == Art.RSS && q.anbieter in VERLAGS_ANBIETER

    private val VERLAGS_ANBIETER = setOf(
        Anbieter.PRESSE, Anbieter.WELTPRESSE, Anbieter.SENDER, Anbieter.PORTALE, Anbieter.AGENTUREN, Anbieter.KRYPTO, Anbieter.TECHNIK, Anbieter.KRIEG,
        Anbieter.TAGESSCHAU, Anbieter.CNBC, Anbieter.MARKETWATCH, Anbieter.YAHOO,
    )

    fun shortenTeaser(e: Eintrag): Eintrag {
        val z = e.zusammenfassung
        if (z.length <= ANRISS_PRESSE_MAX) return e
        val ende = z.lastIndexOf(' ', ANRISS_PRESSE_MAX).takeIf { it > ANRISS_PRESSE_MAX / 2 } ?: ANRISS_PRESSE_MAX
        return e.copy(zusammenfassung = z.substring(0, ende).trimEnd(',', ';', ':', ' ', '.'), zusammenfassungGekuerzt = true)
    }

    // Keys of the publisher feeds (for stored states of earlier versions that carry longer teasers)
    private val VERLAGS_SCHLUESSEL: Set<String> by lazy { builtInSources(false).filter { isPublisherFeed(it) }.mapTo(HashSet()) { it.schluessel } }

    fun shortenStoredTeasers(liste: List<Eintrag>): List<Eintrag> =
        liste.map { e -> stripTeaser(if (e.quellen.isNotEmpty() && e.quellen.all { it in VERLAGS_SCHLUESSEL }) shortenTeaser(e) else e) }

    // Merging

    // Same headline: same link or same title (case does not matter).
    private fun keyOf(e: Eintrag): String = e.link.ifBlank { e.titel.lowercase() }

    // Headlines of all feeds into one list, newest first. Duplicates (same link or same title) become
    // one and carry all categories and feeds. Entries without time are at the end; those older than tage days are dropped.
    fun joinTogether(listen: List<List<Eintrag>>, now: Long, tage: Int = 7): List<Eintrag> {
        val grenze = now - tage * 86_400_000L
        val grenzeLang = now - 90 * 86_400_000L
        val nachLink = LinkedHashMap<String, Eintrag>()
        val nachTitel = HashMap<String, String>()
        for (liste in listen) for (e in liste) {
            // Letters, blogs, Trump and own feeds (which rarely publish anything) keep their entries longer
            if (e.zeit in 1 until (if (Kategorie.BRIEFE in e.kategorien || Kategorie.BLOGS in e.kategorien || Kategorie.TRUMP in e.kategorien || Kategorie.EIGENE in e.kategorien) grenzeLang else grenze)) continue
            // Up to one hour in the future (wrong time zone of the source) counts as now; further ahead are permanent
            // entries with a fantasy date (SNB: „Web-TV“), they do not belong in the daily stream
            if (e.zeit > now + 3_600_000L) continue
            // The first fetch fixes the time: otherwise on every further load the entry would stay „gerade eben“ (just now) for an hour
            val f = if (e.zeit > now + 300_000L) e.copy(zeit = firstSeenForFutureDated(e.id, now)) else e
            // Same title counts as the same report only if it appeared within 24 hours (general titles like
            // „Marktbericht“ recur daily)
            val titelKey = nachTitel[f.titel.lowercase()]?.takeIf { k ->
                val a = nachLink[k]
                a == null || a.zeit <= 0 || f.zeit <= 0 || kotlin.math.abs(a.zeit - f.zeit) <= 86_400_000L
            }
            val k = titelKey ?: keyOf(f)
            val alt = nachLink[k]
            nachLink[k] = if (alt == null) f else alt.copy(
                // The direct link takes precedence over the Google redirect
                link = if (isGoogleNewsLink(alt.link) && !isGoogleNewsLink(f.link)) f.link else alt.link,
                kategorien = alt.kategorien + f.kategorien,
                quellen = alt.quellen + f.quellen,
                zusammenfassung = alt.zusammenfassung.ifBlank { f.zusammenfassung },
                zusammenfassungGekuerzt = if (alt.zusammenfassung.isNotBlank()) alt.zusammenfassungGekuerzt else f.zusammenfassungGekuerzt,
                absaetze = alt.absaetze.ifEmpty { f.absaetze },
                zeit = maxOf(alt.zeit, f.zeit),
            )
            nachTitel[f.titel.lowercase()] = k
        }
        return nachLink.values.map { stripTeaser(it) }.sortedWith(compareByDescending<Eintrag> { it.zeit > 0 }.thenByDescending { it.zeit })
    }

    private val ersteSicht = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun firstSeenForFutureDated(id: String, now: Long): Long {
        if (ersteSicht.size > 500) ersteSicht.clear()
        return ersteSicht.getOrPut(id) { now }
    }

    // Entries of a provider from the feeds quellen; with unter only those of one subcategory. ALLE shows everything,
    // GEMERKT does not exist here (AppState keeps the list).
    fun filter(liste: List<Eintrag>, a: Anbieter, quellen: List<Quelle>, unter: String? = null): List<Eintrag> {
        // Under „Alle“: no letters and blogs, from Trump only posts with significance for the economy, markets and world situation
        if (a == Anbieter.ALLE) return liste.filter {
            Kategorie.BRIEFE !in it.kategorien && Kategorie.BLOGS !in it.kategorien && (Kategorie.TRUMP !in it.kategorien || it.themen.isNotEmpty())
        }
        val schluessel = quellen.filter { it.anbieter == a && (unter == null || it.unter == unter) }.mapTo(HashSet()) { it.schluessel }
        return liste.filter { e -> e.quellen.any { it in schluessel } }
    }

    // Subcategories of a provider in the order of the feeds, one source each as an example (for the labeling).
    // Sources with a one-third limit do not form a subcategory of their own.
    fun sourceSubcategories(a: Anbieter, quellen: List<Quelle>): List<Quelle> =
        quellen.filter { it.anbieter == a && it.schluessel !in DRITTEL }.distinctBy { it.unter }

    // Important headlines

    // IDs of the important headlines, see Wichtig. depot: names and symbols from portfolio and watchlist.
    fun selectImportantNews(liste: List<Eintrag>, depot: List<String> = emptyList(), nurEnglisch: Boolean = false): Set<String> = Wichtig.selectImportantNews(liste, depot, nurEnglisch)

    // Headlines for notifications: published after bis, at most twelve hours old and not more than five
    // minutes in the future; with wichtige only these. Oldest first.
    // schon: IDs that have already been notified. Feeds load at different times; a late delivered report
    // with an older time thus stays notifiable as long as it is not older than twelve hours.
    fun toNotify(liste: List<Eintrag>, bis: Long, now: Long, wichtige: Set<String>? = null, schon: Set<String> = emptySet()): List<Eintrag> {
        val ab = maxOf(bis, now - 12 * 3_600_000L)
        return liste.filter { it.zeit > ab && it.zeit <= now + 5 * 60_000L && it.id !in schon && (wichtige == null || it.id in wichtige) }.sortedBy { it.zeit }
    }

    // Domain of the publisher for the logo: the publisher if it is a domain, otherwise the host of the link.
    fun domain(e: Eintrag): String {
        val h = e.herausgeber.trim().lowercase()
        if (h.contains('.') && !h.contains(' ')) return h.removePrefix("www.")
        return runCatching { java.net.URI(e.link).host?.removePrefix("www.") }.getOrNull().orEmpty()
    }

    // Entries with a search term in title, summary or source.
    fun suche(liste: List<Eintrag>, begriff: String): List<Eintrag> {
        val q = begriff.trim()
        if (q.isEmpty()) return liste
        return liste.filter { e -> e.titel.contains(q, true) || e.zusammenfassung.contains(q, true) || e.quellenText.contains(q, true) }
    }

    // Saved

    // At most this many saved headlines; the oldest drop out.
    const val MAX_GEMERKT = 200

    private fun withoutSeparators(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    // Saved headlines as text: per line time, link, title, source, separated by tabs.
    fun serializeCachedNews(liste: List<Eintrag>): String =
        liste.take(MAX_GEMERKT).joinToString("\n") { e -> listOf(e.zeit.toString(), e.link, e.titel, e.quellenText, e.gemerktAm.toString()).joinToString("\t") { withoutSeparators(it) } }

    // Saved headlines from the text of serializeCachedNews; unreadable lines are dropped.
    fun parseCachedNews(text: String): List<Eintrag> = text.lines().mapNotNull { z ->
        val t = z.split('\t')
        if (t.size < 4 || t[2].isBlank()) return@mapNotNull null
        Eintrag(titel = t[2], link = t[1], zeit = t[0].toLongOrNull() ?: 0L, quelle = t[3], kategorien = setOf(Kategorie.GEMERKT),
            gemerktAm = t.getOrNull(4)?.toLongOrNull() ?: 0L)
    }

    // Remove saved Guardian articles 24 hours after saving (terms of the Content API). Saved
    // entries without reader mode or with headline only (host and source text) are dropped.
    fun validCachedNews(liste: List<Eintrag>, jetzt: Long): List<Eintrag> =
        liste.filter { e -> !isReaderModeBlocked(e.link, e.quellenText) && !isHeadlineOnly(e.link, e.quellenText) && (!NachrichtenApis.isGuardianLink(e.link) || (e.gemerktAm > 0 && jetzt - e.gemerktAm < 24 * 3_600_000L)) }.distinctBy { it.id }

    // Save a headline or, if already saved, remove it again; newest saved first.
    fun toggleIt(gemerkt: List<Eintrag>, e: Eintrag): List<Eintrag> =
        if (gemerkt.any { it.id == e.id }) gemerkt.filter { it.id != e.id }
        else (listOf(e.copy(herausgeber = "", quelle = e.quellenText, kategorien = setOf(Kategorie.GEMERKT), quellen = emptySet(), gemerktAm = System.currentTimeMillis())) + gemerkt).take(MAX_GEMERKT)

    // The entered address looks like a feed (http or https).
    fun isValidWalletAddress(url: String): Boolean = Regex("^https?://[^\\s/]+\\.[^\\s]+$", RegexOption.IGNORE_CASE).matches(url.trim())

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
}
