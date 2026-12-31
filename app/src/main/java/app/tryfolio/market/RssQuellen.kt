package app.tryfolio.market

import app.tryfolio.market.Rss.Anbieter
import app.tryfolio.market.Rss.Kategorie
import app.tryfolio.market.Rss.Quelle

// Further news feeds, each feed fetched once on 28.11.2026. All start switched off (Rss.STANDARD_AUS, SCHLUESSEL)
// and load only when the user switches them on in the source sheet. Intervals: agencies and portals 10 minutes, press, broadcasters
// and crypto 15, technology 30, central banks and authorities 30 to 60, blogs 60.
// Only title, short teaser and link to the source. The whole post from the feed (volltext) is only for authorities, central banks
// and blogs; from newspapers, broadcasters and portals comes the short teaser, the article opens on the original page and the text only on tap
// (Rss.isAutoReadable). SPIEGEL, manager magazin, 11Freunde and FAZ show only headline and link (Rss.isHeadlineOnly).
// Peculiarities: feeds via Google News deliver only titles and redirects and load only with consent to Google News,
// Bluesky posts have no title (Rss.titleFromText), wallstreet-online puts advertising with id 0 at the start, Markets
// Insider declares ISO-8859-1 and delivers UTF-8, ESMA and Nikkei have no date, the Bank of Canada carries dates in the
// future (only speeches here).
object RssQuellen {

    private const val MIN = 60_000L

    // Only these providers read the whole post from the feed
    private val VOLLTEXT_ANBIETER = setOf(Anbieter.BEHOERDEN, Anbieter.NOTENBANKEN, Anbieter.BRIEFE)

    private fun q(
        s: String, name: String, url: String, k: Kategorie, a: Anbieter, gruppe: String, kurz: String = name, minuten: Long = 15,
        volltext: Boolean = false, google: Boolean = false,
        // Language of the headlines as in Rss.Quelle.sprache; empty if the address follows the app's language
        sprache: String = "en",
    ) = Quelle(s, name, url, k, a, kurz = kurz, abstandMs = minuten * MIN, gruppe = gruppe, volltext = volltext && a in VOLLTEXT_ANBIETER,
        google = google, sprache = sprache)

    private fun blueskyWeek(handle: String) = "https://bsky.app/profile/$handle/rss"

    private fun googleSiteQuery(abfrage: String) = "https://news.google.com/rss/search?q=$abfrage&hl=en-US&gl=US&ceid=US:en"

    // Keys of all feeds of this list: they start switched off
    val SCHLUESSEL: Set<String> by lazy { allOf(true).mapTo(HashSet()) { it.schluessel } }

    fun allOf(deutsch: Boolean): List<Quelle> =
        agencySources() + pressSources() + worldPressSources() + broadcasterSources(deutsch) + portalSources() + cryptoOf() + releaseSources() + centralBankSources() +
            authorityList() + technologyStatement() + blogSources() + RssQuellen0812.sourcesOf() + inEnglish()

    private fun agencySources(): List<Quelle> {
        val a = Anbieter.AGENTUREN
        return listOf(
            q("reuters-bsky", "Reuters", blueskyWeek("reuters.com"), Kategorie.MAERKTE, a, "reuters", minuten = 10),
            q("ap-bsky", "AP", blueskyWeek("apnews.com"), Kategorie.KONJUNKTUR, a, "ap", minuten = 10),
            q("ap-wirtschaft", "AP", googleSiteQuery("site:apnews.com+business"), Kategorie.UNTERNEHMEN, a, "ap", minuten = 10, google = true),
            q("bloomberg-bsky", "Bloomberg", blueskyWeek("bloomberg.com"), Kategorie.MAERKTE, a, "bloomberg", minuten = 10),
                    q("financialjuice", "FinancialJuice", "https://www.financialjuice.com/feed.ashx?xy=rss", Kategorie.MAERKTE, a, "financialjuice", minuten = 10),
        )
    }

    // German-language press.
    private fun pressSources(): List<Quelle> {
        val a = Anbieter.PRESSE
        return listOf(
            q("welt-finanzen", "WELT", "https://www.welt.de/feeds/section/finanzen.rss", Kategorie.MAERKTE, a, "welt", sprache = "de"),
            q("welt-wirtschaft", "WELT", "https://www.welt.de/feeds/section/wirtschaft.rss", Kategorie.KONJUNKTUR, a, "welt", sprache = "de"),
            q("faz-finanzen", "FAZ", "https://www.faz.net/rss/aktuell/finanzen/", Kategorie.MAERKTE, a, "faz", sprache = "de"),
            q("faz-wirtschaft", "FAZ", "https://www.faz.net/rss/aktuell/wirtschaft/", Kategorie.KONJUNKTUR, a, "faz", sprache = "de"),
            q("spiegel-wirtschaft", "DER SPIEGEL", "https://www.spiegel.de/wirtschaft/index.rss", Kategorie.KONJUNKTUR, a, "spiegel", kurz = "SPIEGEL", sprache = "de"),
            q("spiegel-unternehmen", "DER SPIEGEL", "https://www.spiegel.de/wirtschaft/unternehmen/index.rss", Kategorie.UNTERNEHMEN, a, "spiegel", kurz = "SPIEGEL", sprache = "de"),
            q("zeit-wirtschaft", "ZEIT ONLINE", "https://newsfeed.zeit.de/wirtschaft/index", Kategorie.KONJUNKTUR, a, "zeit", kurz = "ZEIT", sprache = "de"),
            q("wiwo", "WirtschaftsWoche", "https://www.wiwo.de/contentexport/feed/rss/schlagzeilen", Kategorie.UNTERNEHMEN, a, "wiwo", kurz = "WiWo", sprache = "de"),
            q("mm-finanzen", "manager magazin", "https://www.manager-magazin.de/finanzen/index.rss", Kategorie.MAERKTE, a, "mm", sprache = "de"),
            q("focus-finanzen", "FOCUS online", "https://rss.focus.de/finanzen/", Kategorie.MAERKTE, a, "focus", kurz = "FOCUS", sprache = "de"),
            q("focus-boerse", "FOCUS online", "https://rss.focus.de/finanzen/boerse/", Kategorie.MAERKTE, a, "focus", kurz = "FOCUS", sprache = "de"),
            q("tonline", "t-online", "https://www.t-online.de/finanzen/feed.rss", Kategorie.KONJUNKTUR, a, "tonline", sprache = "de"),
            q("tagesspiegel", "Tagesspiegel", "https://www.tagesspiegel.de/contentexport/feed/wirtschaft", Kategorie.KONJUNKTUR, a, "tagesspiegel", sprache = "de"),
            q("nzz", "NZZ", "https://www.nzz.ch/wirtschaft.rss", Kategorie.KONJUNKTUR, a, "nzz", sprache = "de"),
            q("fn-aktien", "finanznachrichten.de", "https://www.finanznachrichten.de/rss-aktien-nachrichten", Kategorie.UNTERNEHMEN, a, "fn-aktien", minuten = 10, sprache = "de"),
        )
    }

    // International press. Paid papers: headline and teaser from the feed.
    private fun worldPressSources(): List<Quelle> {
        val a = Anbieter.WELTPRESSE
        val ft = "Financial Times"
        val bb = "Bloomberg"
        val ec = "The Economist"
        return listOf(
            q("nyt-economy", "The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/Economy.xml", Kategorie.KONJUNKTUR, a, "nyt", kurz = "NYT"),
            q("nyt-dealbook", "The New York Times", "https://rss.nytimes.com/services/xml/rss/nyt/Dealbook.xml", Kategorie.UNTERNEHMEN, a, "nyt", kurz = "NYT"),
            q("ft-home", ft, "https://www.ft.com/rss/home", Kategorie.MAERKTE, a, "ft", kurz = "FT"),
            q("ft-maerkte", ft, "https://www.ft.com/markets?format=rss", Kategorie.MAERKTE, a, "ft", kurz = "FT"),
            q("ft-unternehmen", ft, "https://www.ft.com/companies?format=rss", Kategorie.UNTERNEHMEN, a, "ft", kurz = "FT"),
            q("ft-weltwirtschaft", ft, "https://www.ft.com/global-economy?format=rss", Kategorie.KONJUNKTUR, a, "ft", kurz = "FT"),
            q("bloomberg-maerkte", bb, "https://feeds.bloomberg.com/markets/news.rss", Kategorie.MAERKTE, a, "bloomberg"),
            q("bloomberg-technik", bb, "https://feeds.bloomberg.com/technology/news.rss", Kategorie.UNTERNEHMEN, a, "bloomberg"),
            q("bloomberg-wirtschaft", bb, "https://feeds.bloomberg.com/economics/news.rss", Kategorie.KONJUNKTUR, a, "bloomberg"),
            q("bloomberg-politik", bb, "https://feeds.bloomberg.com/politics/news.rss", Kategorie.KONJUNKTUR, a, "bloomberg"),
            q("wsj-bsky", "The Wall Street Journal", blueskyWeek("wsj.com"), Kategorie.MAERKTE, a, "wsj", kurz = "WSJ", minuten = 10),
            q("barrons", "Barron's", googleSiteQuery("site:barrons.com"), Kategorie.MAERKTE, a, "barrons", google = true),
            q("economist-business", ec, "https://www.economist.com/business/rss.xml", Kategorie.UNTERNEHMEN, a, "economist", kurz = "Economist", minuten = 30),
            q("economist-finanzen", ec, "https://www.economist.com/finance-and-economics/rss.xml", Kategorie.KONJUNKTUR, a, "economist", kurz = "Economist", minuten = 30),
            q("economist-bsky", ec, blueskyWeek("economist.com"), Kategorie.KONJUNKTUR, a, "economist", kurz = "Economist"),
            q("presse-guardian", "The Guardian", "https://www.theguardian.com/uk/business/rss", Kategorie.KONJUNKTUR, a, "guardian", kurz = "Guardian"),
            q("nikkei", "Nikkei Asia", "https://asia.nikkei.com/rss/feed/nar", Kategorie.KONJUNKTUR, a, "nikkei", kurz = "Nikkei", minuten = 30),
            q("scmp-business", "South China Morning Post", "https://www.scmp.com/rss/92/feed", Kategorie.UNTERNEHMEN, a, "scmp", kurz = "SCMP"),
            q("scmp-wirtschaft", "South China Morning Post", "https://www.scmp.com/rss/12/feed", Kategorie.KONJUNKTUR, a, "scmp", kurz = "SCMP"),
            q("et-maerkte", "The Economic Times", "https://economictimes.indiatimes.com/markets/rssfeeds/1977021501.cms", Kategorie.MAERKTE, a, "et", kurz = "Economic Times"),
            q("businessinsider", "Business Insider", "https://www.businessinsider.com/rss", Kategorie.UNTERNEHMEN, a, "bi"),
            q("forbes", "Forbes", "https://www.forbes.com/business/feed/", Kategorie.UNTERNEHMEN, a, "forbes"),
            q("fortune", "Fortune", "https://fortune.com/feed/", Kategorie.UNTERNEHMEN, a, "fortune"),
            q("axios", "Axios", "https://api.axios.com/feed/", Kategorie.KONJUNKTUR, a, "axios"),
            q("politico", "Politico", "https://rss.politico.com/economy.xml", Kategorie.KONJUNKTUR, a, "politico", minuten = 60),
        )
    }

    private fun broadcasterSources(deutsch: Boolean): List<Quelle> {
        val a = Anbieter.SENDER
        return listOf(
            q("dlf-wirtschaft", "Deutschlandfunk", "https://www.deutschlandfunk.de/wirtschaft-106.rss", Kategorie.KONJUNKTUR, a, "dlf", kurz = "DLF", sprache = "de"),
            q("dlf-nachrichten", "Deutschlandfunk", "https://www.deutschlandfunk.de/nachrichten-100.rss", Kategorie.KONJUNKTUR, a, "dlf", kurz = "DLF", sprache = "de"),
            q("zdf", "ZDFheute", "https://www.zdfheute.de/rss/zdf/nachrichten/wirtschaft", Kategorie.KONJUNKTUR, a, "zdf", kurz = "ZDF", sprache = "de"),
            q("srf", "SRF", "https://www.srf.ch/news/bnf/rss/1926", Kategorie.KONJUNKTUR, a, "srf", sprache = "de"),
            q("dw", "DW", "https://rss.dw.com/rdf/rss-en-bus", Kategorie.KONJUNKTUR, a, "dw"),
            q("euronews", "Euronews", if (deutsch) "https://de.euronews.com/rss?level=vertical&name=business" else "https://www.euronews.com/rss?level=vertical&name=business",
                Kategorie.KONJUNKTUR, a, "euronews", sprache = ""),
            q("france24", "France 24", "https://www.france24.com/en/business-tech/rss", Kategorie.KONJUNKTUR, a, "france24"),
            q("aljazeera", "Al Jazeera", "https://www.aljazeera.com/xml/rss/all.xml", Kategorie.KONJUNKTUR, a, "aljazeera"),
            q("npr-wirtschaft", "NPR", "https://feeds.npr.org/1006/rss.xml", Kategorie.UNTERNEHMEN, a, "npr"),
            q("npr-konjunktur", "NPR", "https://feeds.npr.org/1017/rss.xml", Kategorie.KONJUNKTUR, a, "npr"),
            q("pbs", "PBS News", "https://www.pbs.org/newshour/feeds/rss/economy", Kategorie.KONJUNKTUR, a, "pbs", kurz = "PBS"),
            q("fox-maerkte", "Fox Business", "https://moxie.foxbusiness.com/google-publisher/markets.xml", Kategorie.MAERKTE, a, "fox"),
            q("fox-wirtschaft", "Fox Business", "https://moxie.foxbusiness.com/google-publisher/economy.xml", Kategorie.KONJUNKTUR, a, "fox"),
            q("sky", "Sky News", "https://feeds.skynews.com/feeds/rss/business.xml", Kategorie.KONJUNKTUR, a, "sky", kurz = "Sky"),
            q("abc", "ABC News (Australia)", "https://www.abc.net.au/news/feed/51892/rss.xml", Kategorie.KONJUNKTUR, a, "abc", kurz = "ABC"),
            q("rnz", "RNZ", "https://www.rnz.co.nz/rss/business.xml", Kategorie.KONJUNKTUR, a, "rnz"),
        )
    }

    // Financial portals, plus commodities and currencies.
    private fun portalSources(): List<Quelle> {
        val a = Anbieter.PORTALE
        return listOf(
            q("onvista", "onvista", "https://www.onvista.de/news/feed/rss.xml", Kategorie.MAERKTE, a, "onvista", minuten = 10, sprache = "de"),
            q("wo-alle", "wallstreet-online", "https://www.wallstreet-online.de/rss/nachrichten-alle.xml", Kategorie.MAERKTE, a, "wo", minuten = 10, sprache = "de"),
            q("wo-aktien", "wallstreet-online", "https://www.wallstreet-online.de/rss/nachrichten-aktien-indizes.xml", Kategorie.MAERKTE, a, "wo", minuten = 10, sprache = "de"),
                    q("marketbeat", "MarketBeat", "https://www.marketbeat.com/feed/", Kategorie.MAERKTE, a, "marketbeat"),
            q("fool", "The Motley Fool", "https://www.fool.com/feeds/index.aspx", Kategorie.MAERKTE, a, "fool", kurz = "Motley Fool"),
            q("benzinga", "Benzinga", "https://www.benzinga.com/feed", Kategorie.MAERKTE, a, "benzinga", minuten = 10),
            q("sa-alle", "Seeking Alpha", "https://seekingalpha.com/feed.xml", Kategorie.MAERKTE, a, "sa", minuten = 10),
            q("sa-news", "Seeking Alpha", "https://seekingalpha.com/market_currents.xml", Kategorie.MAERKTE, a, "sa", minuten = 10),
            q("sa-breakfast", "Seeking Alpha", "https://seekingalpha.com/tag/wall-st-breakfast.xml", Kategorie.MAERKTE, a, "sa", minuten = 60),
            q("markets-insider", "Markets Insider", "https://markets.businessinsider.com/rss/news", Kategorie.UNTERNEHMEN, a, "mi", minuten = 10),
            q("zacks", "Zacks", googleSiteQuery("site:zacks.com"), Kategorie.MAERKTE, a, "zacks", google = true),
            q("finextra", "Finextra", "https://www.finextra.com/rss/headlines.aspx", Kategorie.UNTERNEHMEN, a, "finextra"),
            q("fxstreet", "FXStreet", "https://www.fxstreet.com/rss/news", Kategorie.ROHSTOFFE_DEVISEN, a, "fxstreet", minuten = 10),
            q("forexlive", "investingLive", "https://www.forexlive.com/feed/news", Kategorie.ROHSTOFFE_DEVISEN, a, "forexlive", minuten = 10),
            q("oilprice", "OilPrice.com", "https://oilprice.com/rss/main", Kategorie.ROHSTOFFE_DEVISEN, a, "oilprice", kurz = "OilPrice"),
            q("kitco", "Kitco", googleSiteQuery("site:kitco.com"), Kategorie.ROHSTOFFE_DEVISEN, a, "kitco", google = true),
        )
    }

    // Crypto.
    private fun cryptoOf(): List<Quelle> {
        val a = Anbieter.KRYPTO
        val k = Kategorie.KRYPTO
        return listOf(
            q("coindesk", "CoinDesk", "https://www.coindesk.com/arc/outboundfeeds/rss", k, a, "coindesk"),
            q("cointelegraph", "Cointelegraph", "https://cointelegraph.com/rss", k, a, "cointelegraph"),
            q("theblock", "The Block", "https://www.theblock.co/rss.xml", k, a, "theblock"),
            q("blockworks", "Blockworks", "https://blockworks.com/feed", k, a, "blockworks"),
            q("cryptoslate", "CryptoSlate", "https://cryptoslate.com/feed/", k, a, "cryptoslate"),
                    q("bitcoinmagazine", "Bitcoin Magazine", "https://bitcoinmagazine.com/feed", k, a, "bitcoinmagazine"),
            q("btc-echo", "BTC-ECHO", "https://www.btc-echo.de/feed/", k, a, "btcecho", sprache = "de"),
        )
    }

    private fun releaseSources(): List<Quelle> {
        val a = Anbieter.MITTEILUNGEN
        return listOf(
            q("businesswire", "Business Wire", "https://feed.businesswire.com/rss/home/?rss=G1QFDERJXkJeEFtRWQ==", Kategorie.UNTERNEHMEN, a, "businesswire"),
            q("prn-alle", "PR Newswire", "https://www.prnewswire.com/rss/news-releases-list.rss", Kategorie.UNTERNEHMEN, a, "prn"),
            q("prn-finanz", "PR Newswire", "https://www.prnewswire.com/rss/financial-services-latest-news/financial-services-latest-news-list.rss", Kategorie.UNTERNEHMEN, a, "prn"),
        )
    }

    private fun centralBankSources(): List<Quelle> {
        val a = Anbieter.NOTENBANKEN
        val z = Kategorie.ZENTRALBANKEN
        return listOf(
            q("boc-reden", "Bank of Canada", "https://www.bankofcanada.ca/content_type/speeches/feed/", z, a, "boc", kurz = "BoC", minuten = 30),
            q("boj", "Bank of Japan", "https://www.boj.or.jp/en/rss/whatsnew.xml", z, a, "boj", kurz = "BoJ", minuten = 30),
            q("rbnz", "Reserve Bank of New Zealand", "https://www.rbnz.govt.nz/feeds/news", z, a, "rbnz", kurz = "RBNZ", minuten = 30),
            q("riksbank", "Sveriges Riksbank", "https://www.riksbank.se/en-gb/rss/press-releases/", z, a, "riksbank", kurz = "Riksbank", minuten = 30),
            q("bis-forschung", "BIS Research", "https://www.bis.org/doclist/bis_fsi_publs.rss", z, a, "bis-forschung", kurz = "BIS Research", minuten = 60),
        )
    }

    private fun authorityList(): List<Quelle> {
        val a = Anbieter.BEHOERDEN
        return listOf(
            q("esma", "ESMA", "https://www.esma.europa.eu/rss.xml", Kategorie.UNTERNEHMEN, a, "esma", minuten = 60, volltext = true),
            q("finma", "FINMA", "https://www.finma.ch/de/rss/news/", Kategorie.UNTERNEHMEN, a, "finma", minuten = 60, sprache = "de"),
            q("bafin-news", "BaFin Newsfeed", "https://www.bafin.de/DE/service/rss/_function/rssnewsfeed.xml?nn=150166", Kategorie.UNTERNEHMEN, a, "bafin-news", minuten = 30, sprache = "de"),
            q("wto", "WTO", "https://www.wto.org/library/rss/latest_news_e.xml", Kategorie.KONJUNKTUR, a, "wto", minuten = 60),
        )
    }

    private fun technologyStatement(): List<Quelle> {
        val a = Anbieter.TECHNIK
        val k = Kategorie.UNTERNEHMEN
        return listOf(
            q("heise", "heise online", "https://www.heise.de/rss/heise-atom.xml", k, a, "heise", kurz = "heise", minuten = 30, sprache = "de"),
            q("techcrunch", "TechCrunch", "https://techcrunch.com/feed/", k, a, "techcrunch", minuten = 30),
            q("ki-techcrunch", "TechCrunch", "https://techcrunch.com/category/artificial-intelligence/feed/", k, a, "techcrunch", kurz = "TechCrunch AI", minuten = 30),
            q("ki-verge", "The Verge", "https://www.theverge.com/rss/ai-artificial-intelligence/index.xml", k, a, "verge", kurz = "The Verge AI", minuten = 30),
            q("ki-ars", "Ars Technica", "https://arstechnica.com/ai/feed/", k, a, "arstechnica", kurz = "Ars Technica AI", minuten = 30),
        )
    }

    // Further English-language newspapers, broadcasters, authorities and specialist sites.
    private fun inEnglish(): List<Quelle> {
        val w = Anbieter.WELTPRESSE
        return listOf(
            q("guardian-us", "The Guardian", "https://www.theguardian.com/us/business/rss", Kategorie.KONJUNKTUR, w, "guardian-rss", kurz = "Guardian US"),
            q("irishtimes", "The Irish Times", "https://www.irishtimes.com/arc/outboundfeeds/rss/category/business/", Kategorie.KONJUNKTUR, w, "irishtimes", kurz = "Irish Times"),
            q("straitstimes", "The Straits Times", "https://www.straitstimes.com/news/business/rss.xml", Kategorie.KONJUNKTUR, w, "straitstimes", kurz = "Straits Times"),
            q("smh", "The Sydney Morning Herald", "https://www.smh.com.au/rss/business.xml", Kategorie.KONJUNKTUR, w, "smh", kurz = "SMH"),
            q("globemail", "The Globe and Mail", "https://www.theglobeandmail.com/arc/outboundfeeds/rss/category/business/", Kategorie.KONJUNKTUR, w, "globemail", kurz = "Globe and Mail"),
            q("thehindu", "The Hindu", "https://www.thehindu.com/business/feeder/default.rss", Kategorie.KONJUNKTUR, w, "thehindu"),
            q("mint", "Mint (Livemint)", "https://www.livemint.com/rss/markets", Kategorie.MAERKTE, w, "mint", kurz = "Mint"),
            q("business-standard", "Business Standard", "https://www.business-standard.com/rss/markets-106.rss", Kategorie.MAERKTE, w, "business-standard"),
            q("japantimes", "The Japan Times", "https://www.japantimes.co.jp/feed/", Kategorie.KONJUNKTUR, w, "japantimes", kurz = "Japan Times"),
            q("independent", "The Independent", "https://www.independent.co.uk/news/business/rss", Kategorie.KONJUNKTUR, w, "independent", kurz = "Independent"),
            q("latimes", "Los Angeles Times", "https://www.latimes.com/business/rss2.0.xml", Kategorie.KONJUNKTUR, w, "latimes", kurz = "LA Times"),
            q("washingtonpost", "The Washington Post", "https://feeds.washingtonpost.com/rss/business", Kategorie.KONJUNKTUR, w, "washingtonpost", kurz = "Washington Post"),
            q("moneyweb", "Moneyweb", "https://www.moneyweb.co.za/feed/", Kategorie.KONJUNKTUR, w, "moneyweb"),
            q("rigzone", "Rigzone", "https://www.rigzone.com/news/rss/rigzone_latest.aspx", Kategorie.ROHSTOFFE_DEVISEN, w, "rigzone", minuten = 30),
            q("biopharmadive", "BioPharma Dive", "https://www.biopharmadive.com/feeds/news/", Kategorie.UNTERNEHMEN, w, "biopharmadive", minuten = 30),
            q("rte", "RTÉ", "https://www.rte.ie/feeds/rss/?index=/news/business/", Kategorie.KONJUNKTUR, Anbieter.SENDER, "rte"),
            q("rbi", "Reserve Bank of India", "https://www.rbi.org.in/pressreleases_rss.xml", Kategorie.ZENTRALBANKEN, Anbieter.NOTENBANKEN, "rbi", kurz = "RBI", minuten = 30),
            q("census", "US Census Bureau", "https://www.census.gov/economic-indicators/indicator.xml", Kategorie.KONJUNKTUR, Anbieter.BEHOERDEN, "census", kurz = "Census", minuten = 60),
            q("semieng", "Semiconductor Engineering", "https://semiengineering.com/feed/", Kategorie.UNTERNEHMEN, Anbieter.TECHNIK, "semieng", kurz = "Semi Engineering", minuten = 30),
            q("eetimes", "EE Times", "https://www.eetimes.com/feed/", Kategorie.UNTERNEHMEN, Anbieter.TECHNIK, "eetimes", minuten = 30),
            // arXiv: only title and link to the abstract page (metadata CC0), one request per three seconds (FeedAnzeige)
            q("arxiv-optics", "arXiv Optics", "https://rss.arxiv.org/rss/physics.optics", Kategorie.UNTERNEHMEN, Anbieter.TECHNIK, "arxiv-optics", kurz = "arXiv Optics", minuten = 360),
            q("arxiv-mesoscale", "arXiv Mesoscale Physics", "https://rss.arxiv.org/rss/cond-mat.mes-hall", Kategorie.UNTERNEHMEN, Anbieter.TECHNIK, "arxiv-mesoscale", kurz = "arXiv Mesoscale", minuten = 360),
            q("arxiv-signal", "arXiv Signal Processing", "https://rss.arxiv.org/rss/eess.SP", Kategorie.UNTERNEHMEN, Anbieter.TECHNIK, "arxiv-signal", kurz = "arXiv Signals", minuten = 360),
        )
    }

    // Blogs in the tab „Briefe und Blogs“, once per hour.
    private fun blogSources(): List<Quelle> {
        fun blogSource(s: String, name: String, url: String, volltext: Boolean = false) =
            Quelle("blog-$s", name, url, Kategorie.BLOGS, Anbieter.BRIEFE, abstandMs = 60 * MIN, volltext = volltext, sprache = "en")
        return listOf(
            blogSource("zerohedge", "ZeroHedge", "https://cms.zerohedge.com/fullrss2.xml"),
            blogSource("calculatedrisk", "Calculated Risk", "https://calculatedrisk.substack.com/feed", volltext = true),
            blogSource("abnormal", "Abnormal Returns", "https://abnormalreturns.com/feed/"),
            blogSource("wolfstreet", "Wolf Street", "https://wolfstreet.com/feed/"),
            blogSource("libertystreet", "Liberty Street Economics (New York Fed)", "https://libertystreeteconomics.newyorkfed.org/feed/"),
            blogSource("atlantafed", "Atlanta Fed", "https://www.atlantafed.org/rss/macroblog"),
            blogSource("voxeu", "VoxEU (CEPR)", "https://cepr.org/rss/vox-content"),
        )
    }
}
