package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import app.tryfolio.engine.findAllSparingly

// Fallbacks behind Yahoo, only with sources that permit automated fetching (SEC, CoinGecko, Wikimedia). Only addresses
// and readers as pure functions live here, without network; the fetching is in SecRueckfallAbruf.kt.
//  1. Metrics from the SEC financial statements (companyfacts) with own calculation: P/E, P/B, margins and market cap from price times share count
//  2. Search: company_tickers_exchange.json (US) and the CoinGecko search (crypto)
//  3. News: 8-K filings as an Atom feed from the SEC
//  4. Trends: trending coins at CoinGecko, most-read articles of Wikipedia
object SecRueckfall {
    const val TICKER_ADRESSE = "https://www.sec.gov/files/company_tickers_exchange.json"
    const val COINGECKO_SUCHE = "https://api.coingecko.com/api/v3/search?query="
    const val COINGECKO_TREND = "https://api.coingecko.com/api/v3/search/trending"
    const val COINGECKO_SEITE = "https://www.coingecko.com"
    const val COINGECKO_NAME = "CoinGecko"

    // The terms of the API require the attribution next to the data
    const val COINGECKO_NENNUNG = "Powered by CoinGecko"

    // The attribution appears only where a hit really comes from CoinGecko.
    fun isFromCoinGecko(treffer: List<MarketApi.SearchHit>): Boolean = treffer.any { it.exchange == COINGECKO_NAME }

    // Tickers of the hits that come from CoinGecko
    fun coinSymbols(treffer: List<MarketApi.SearchHit>): Set<String> = treffer.filter { it.exchange == COINGECKO_NAME }.map { it.symbol }.toSet()

    // Attribution only if one of the shown tickers comes from CoinGecko (hits or trending list).
    fun showsCoinGecko(gezeigt: List<String>, coin: Set<String>): Boolean = gezeigt.any { it in coin }
    const val QUELLE_NAME = "SEC EDGAR"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun companyFactsUrl(cik: Long) = "https://data.sec.gov/api/xbrl/companyfacts/CIK${cik.toString().padStart(10, '0')}.json"

    fun eightKFeedUrl(cik: Long) =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=${cik.toString().padStart(10, '0')}&type=8-K&dateb=&owner=include&count=10&output=atom"

    fun wikiTopViewsUrl(sprache: String, tag: Long): String {
        val d = java.time.LocalDate.ofEpochDay(tag)
        return "https://wikimedia.org/api/rest_v1/metrics/pageviews/top/$sprache.wikipedia/all-access/" +
            "${d.year.toString().padStart(4, '0')}/${d.monthValue.toString().padStart(2, '0')}/${d.dayOfMonth.toString().padStart(2, '0')}"
    }

    // ------------------------------------------------------------ Ticker list

    class Firma(val cik: Long, val name: String, val ticker: String, val boerse: String)

    // {"fields":["cik","name","ticker","exchange"],"data":[[320193,"Apple Inc.","AAPL","Nasdaq"], ...]}
    fun companiesOf(text: String): List<Firma> = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["data"]!!.jsonArray
        daten.mapNotNull { e ->
            val z = e as? JsonArray ?: return@mapNotNull null
            val cik = (z.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return@mapNotNull null
            val name = (z.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val ticker = (z.getOrNull(2) as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase().orEmpty()
            if (name.isEmpty() || ticker.isEmpty()) return@mapNotNull null
            Firma(cik, name, ticker, (z.getOrNull(3) as? JsonPrimitive)?.contentOrNull.orEmpty())
        }
    }.getOrDefault(emptyList())

    // Ticker of a US stock as on Yahoo (AAPL, BRK-B); tickers with an exchange suffix (SAP.DE) and indices are not
    val US_KUERZEL = Regex("^[A-Z]{1,5}(-[A-Z])?$")

    fun companyForSymbol(liste: List<Firma>, symbol: String): Firma? {
        val s = symbol.trim().uppercase()
        if (!US_KUERZEL.matches(s)) return null
        return liste.firstOrNull { it.ticker == s }
    }

    private val RECHTSFORM = setOf(
        "inc", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "llc", "lp", "sa", "nv", "ag", "se", "holdings", "holding",
        "group", "the", "trust", "etf", "fund",
    )

    // Compiled once: companyNameCore ran for every company of the list (around ten thousand) and recompiled the expression each time, an ANR on the main thread
    private val NICHT_NAME = Regex("[^a-z0-9 ]")

    // Name without legal form and punctuation, lower case
    fun companyNameCore(s: String): String = s.lowercase().replace('&', ' ').replace(NICHT_NAME, " ").split(' ')
        .filter { it.isNotEmpty() && it !in RECHTSFORM }.joinToString(" ")

    // Hits from the ticker list: the ticker itself first, then names starting with the search term, then names containing it
    fun suche(liste: List<Firma>, text: String, hoechstens: Int = 8): List<MarketApi.SearchHit> {
        val q = text.trim().lowercase()
        if (q.length < 2) return emptyList()
        val k = companyNameCore(q).ifEmpty { q }
        fun rankOf(f: Firma): Int {
            if (f.ticker.lowercase() == q) return 0
            val n = companyNameCore(f.name)
            return when {
                n == k -> 1
                f.name.lowercase().startsWith(q) || n.startsWith(k) -> 2
                n.split(' ').any { it.startsWith(k) } || n.contains(k) -> 3
                else -> 9
            }
        }
        return liste.map { it to rankOf(it) }.filter { it.second < 9 }
            .sortedWith(compareBy<Pair<Firma, Int>>({ it.second }, { it.first.name.length }))
            .distinctBy { it.first.ticker }
            .take(hoechstens)
            .map { (f, _) -> MarketApi.SearchHit(f.ticker, Edgar13f.isReadable(f.name), if (isFundName(f.name)) "ETF" else "EQUITY", f.boerse) }
    }

    // Funds in the ticker list are recognised by their name (suffix ETF, ETN or ETP, large providers): without Yahoo there is no type from the price
    // fetch, and the page showed the fund as a stock without a heatmap
    private val FONDS_NAME = Regex("""\b(ETF|ETN|ETP)\b|^(ishares|spdr|proshares|direxion|wisdomtree|invesco qqq)""", RegexOption.IGNORE_CASE)
    fun isFundName(name: String): Boolean = FONDS_NAME.containsMatchIn(name.trim())

    // ------------------------------------------------------------ Crypto: CoinGecko

    // {"coins":[{"id":"bitcoin","name":"Bitcoin","symbol":"BTC","market_cap_rank":1, ...}]}
    class Coin(val id: String, val name: String, val kuerzel: String, val rang: Int?)

    private fun parseCoinArray(wurzel: JsonArray?, item: Boolean): List<Coin> = wurzel.orEmpty().mapNotNull { e ->
        val o = (e as? JsonObject)?.let { if (item) it["item"] as? JsonObject else it } ?: return@mapNotNull null
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        val kuerzel = (o["symbol"] as? JsonPrimitive)?.contentOrNull?.uppercase() ?: return@mapNotNull null
        Coin(id, name, kuerzel, (o["market_cap_rank"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull())
    }

    fun parseCoinSearch(text: String): List<Coin> = runCatching { parseCoinArray(json.parseToJsonElement(text).jsonObject["coins"] as? JsonArray, false) }.getOrDefault(emptyList())

    fun parseCoinTrending(text: String): List<Coin> = runCatching { parseCoinArray(json.parseToJsonElement(text).jsonObject["coins"] as? JsonArray, true) }.getOrDefault(emptyList())

    // Ticker in the app's form (BTC-USD). Only coins with a rank up to maxRang and a ticker that the price sources know
    // (letters and digits, at most ten characters); the price comes from Kraken or Binance.
    const val COIN_MAX_RANG = 250

    fun coinSymbol(c: Coin): String? {
        val k = c.kuerzel
        if (c.rang == null || c.rang > COIN_MAX_RANG || !Regex("^[A-Z0-9]{2,10}$").matches(k)) return null
        return "$k-USD"
    }

    fun coinSearchHits(coins: List<Coin>, hoechstens: Int = 6): List<MarketApi.SearchHit> =
        coins.mapNotNull { c -> coinSymbol(c)?.let { MarketApi.SearchHit(it, c.name, "CRYPTOCURRENCY", COINGECKO_NAME) } }
            .distinctBy { it.symbol }.take(hoechstens)

    // ------------------------------------------------------------ Metrics from companyfacts

    // One value of companyfacts: start is missing for stock quantities (balance sheet), days since 1970
    class Eintrag(val start: Long?, val ende: Long, val wert: Double, val form: String, val eingereicht: Long, val konto: String) {
        val dauer: Long get() = if (start == null) 0L else ende - start
    }

    // What the calculation needs, in the reporting currency (US dollars); null = not reported. gewinnJeAktie, umsatz, nettoergebnis,
    // bruttogewinn and betriebsergebnis are the last twelve months (fiscal year plus current year minus the prior-year period,
    // otherwise the last fiscal year), eigenkapital and aktien the latest figure. stand: latest reporting date (day since 1970).
    class Fakten(
        val umsatz: Double?, val nettoergebnis: Double?, val bruttogewinn: Double?, val betriebsergebnis: Double?,
        val gewinnJeAktie: Double?, val eigenkapital: Double?, val aktien: Double?, val stand: Long,
    )

    private val UMSATZ = listOf(
        "Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax",
        "SalesRevenueNet", "SalesRevenueGoodsNet",
    )
    private val ERGEBNIS = listOf("NetIncomeLoss", "ProfitLoss", "NetIncomeLossAvailableToCommonStockholdersBasic")
    private val EIGENKAPITAL = listOf("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest")

    // [0.90] All concepts this reader needs from the companyfacts (FaktenFilter)
    val BEGRIFFE: Set<String> = (UMSATZ + ERGEBNIS + EIGENKAPITAL + listOf(
        "EarningsPerShareDiluted", "EarningsPerShareBasic", "GrossProfit", "OperatingIncomeLoss", "EntityCommonStockSharesOutstanding",
    )).toSet()

    private fun seriesOf(konzept: JsonObject?, einheit: String): List<Eintrag> {
        val arr = ((konzept?.get("units") as? JsonObject)?.get(einheit) as? JsonArray).orEmpty()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val form = (o["form"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (!form.startsWith("10-")) return@mapNotNull null
            val wert = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val ende = (o["end"] as? JsonPrimitive)?.contentOrNull?.let(MassiveKurse::dayFromIso) ?: return@mapNotNull null
            val start = (o["start"] as? JsonPrimitive)?.contentOrNull?.let(MassiveKurse::dayFromIso)
            val filed = (o["filed"] as? JsonPrimitive)?.contentOrNull?.let(MassiveKurse::dayFromIso) ?: 0L
            Eintrag(start, ende, wert, form, filed, (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        }
    }

    // Of several possible concepts, the one with the latest reporting date (old names end at some point)
    private fun bestOnes(gaap: JsonObject?, namen: List<String>, einheit: String): List<Eintrag> =
        namen.map { seriesOf(gaap?.get(it) as? JsonObject, einheit) }.filter { it.isNotEmpty() }.maxByOrNull { l -> l.maxOf { it.ende } }.orEmpty()

    // Last twelve months of a flow quantity: last fiscal year (10-K, around 365 days) plus the current period since its
    // end minus the same period of the previous year; if a part is missing, the fiscal year alone applies. null without a fiscal year.
    fun trailingTwelveMonths(e: List<Eintrag>): Double? {
        val jahr = e.filter { it.start != null && it.form.startsWith("10-K") && it.dauer in 340L..380L }.maxByOrNull { it.ende } ?: return null
        val neu = e.filter { it.start != null && it.form.startsWith("10-Q") && it.ende > jahr.ende && it.dauer in 60L..290L }
            .maxWithOrNull(compareBy<Eintrag>({ it.ende }, { it.dauer }))
        if (neu != null) {
            val vor = e.filter { it.start != null && abs((neu.ende - it.ende) - 365L) <= 10L && abs(it.dauer - neu.dauer) <= 10L }.maxByOrNull { it.eingereicht }
            if (vor != null) return jahr.wert + neu.wert - vor.wert
        }
        return jahr.wert
    }

    // Latest figure of a stock quantity
    fun latestMonth(e: List<Eintrag>): Eintrag? = e.filter { it.start == null }.maxWithOrNull(compareBy<Eintrag>({ it.ende }, { it.eingereicht }))

    // Shares outstanding according to the cover page (dei). If the cover page gives one number per share class (same reporting date and
    // same filing, different values), all classes are added together.
    fun shareCount(dei: List<Eintrag>): Double? {
        val neu = latestMonth(dei) ?: return null
        val gleiche = dei.filter { it.start == null && it.ende == neu.ende && it.konto == neu.konto }.map { it.wert }.distinct()
        return gleiche.sum().takeIf { it > 0 }
    }

    fun parseCompanyFacts(text: String): Fakten? = runCatching {
        val facts = json.parseToJsonElement(text).jsonObject["facts"] as? JsonObject ?: return@runCatching null
        val gaap = facts["us-gaap"] as? JsonObject ?: return@runCatching null
        val dei = facts["dei"] as? JsonObject
        val umsatz = bestOnes(gaap, UMSATZ, "USD")
        val ergebnis = bestOnes(gaap, ERGEBNIS, "USD")
        val eigen = bestOnes(gaap, EIGENKAPITAL, "USD")
        val gewinn = bestOnes(gaap, listOf("EarningsPerShareDiluted", "EarningsPerShareBasic"), "USD/shares")
        val brutto = bestOnes(gaap, listOf("GrossProfit"), "USD")
        val betrieb = bestOnes(gaap, listOf("OperatingIncomeLoss"), "USD")
        val aktien = shareCount(seriesOf(dei?.get("EntityCommonStockSharesOutstanding") as? JsonObject, "shares"))
        val f = Fakten(
            umsatz = trailingTwelveMonths(umsatz), nettoergebnis = trailingTwelveMonths(ergebnis), bruttogewinn = trailingTwelveMonths(brutto),
            betriebsergebnis = trailingTwelveMonths(betrieb), gewinnJeAktie = trailingTwelveMonths(gewinn), eigenkapital = latestMonth(eigen)?.wert, aktien = aktien,
            stand = (ergebnis + umsatz + eigen).maxOfOrNull { it.ende } ?: 0L,
        )
        if (f.umsatz == null && f.nettoergebnis == null && f.eigenkapital == null) null else f
    }.getOrNull()

    // Result of the own calculation; null for everything that cannot be calculated
    class Rechnung(
        val kgv: Double?, val kbv: Double?, val nettomarge: Double?, val bruttomarge: Double?, val betriebsmarge: Double?,
        val boersenwert: Double?, val gewinnJeAktie: Double?, val umsatz: Double?, val nettoergebnis: Double?,
        val eigenkapital: Double?, val aktien: Double?, val buchwertJeAktie: Double?, val stand: Long,
    )

    // kurs in US dollars. P/E exists only with positive EPS, P/B only with positive equity.
    fun calculateIt(f: Fakten, kurs: Double): Rechnung {
        val k = kurs.takeIf { it > 0 && it.isFinite() }
        val aktien = f.aktien?.takeIf { it > 0 }
        val wert = if (k != null && aktien != null) k * aktien else null
        val umsatz = f.umsatz?.takeIf { it > 0 }
        fun marginOf(x: Double?) = if (umsatz != null && x != null) x / umsatz * 100.0 else null
        return Rechnung(
            kgv = if (k != null && f.gewinnJeAktie != null && f.gewinnJeAktie > 0) k / f.gewinnJeAktie else null,
            kbv = if (wert != null && f.eigenkapital != null && f.eigenkapital > 0) wert / f.eigenkapital else null,
            nettomarge = marginOf(f.nettoergebnis), bruttomarge = marginOf(f.bruttogewinn), betriebsmarge = marginOf(f.betriebsergebnis),
            boersenwert = wert, gewinnJeAktie = f.gewinnJeAktie, umsatz = f.umsatz, nettoergebnis = f.nettoergebnis,
            eigenkapital = f.eigenkapital, aktien = aktien,
            buchwertJeAktie = if (aktien != null && f.eigenkapital != null && f.eigenkapital > 0) f.eigenkapital / aktien else null, stand = f.stand,
        )
    }

    // Markers of the fields that come from the SEC (MarketApi.Profile.secFelder)
    object Feld {
        const val KGV = "kgv"
        const val KBV = "kbv"
        const val MARGE = "marge"
        const val BOERSENWERT = "boersenwert"
        const val GEWINN = "gewinn"
        const val UMSATZ = "umsatz"
        const val BILANZ = "bilanz"
    }

    // How many of the six core fields Yahoo leaves empty; from three on, the SEC fetch is worthwhile (the file is several MB in size)
    fun emptyFieldCount(p: MarketApi.Profile?): Int {
        if (p == null) return 6
        return listOf(p.trailingPe, p.priceToBook, p.profitMargin, p.marketCap, p.eps, p.revenue).count { it == 0.0 }
    }

    const val MIN_LEER = 3

    // Only empty fields are filled; what Yahoo delivers stays. Every filled field is listed in secFelder.
    fun supplement(p: MarketApi.Profile, r: Rechnung): MarketApi.Profile {
        val felder = LinkedHashSet<String>(p.secFelder)
        var q = p
        fun setValueOf(feld: String, aendern: (MarketApi.Profile) -> MarketApi.Profile) { q = aendern(q); felder += feld }
        if (q.trailingPe == 0.0 && r.kgv != null) setValueOf(Feld.KGV) { it.copy(trailingPe = r.kgv) }
        if (q.priceToBook == 0.0 && r.kbv != null) setValueOf(Feld.KBV) { it.copy(priceToBook = r.kbv) }
        if (q.profitMargin == 0.0 && r.nettomarge != null) setValueOf(Feld.MARGE) { it.copy(profitMargin = r.nettomarge) }
        if (q.grossMargin == 0.0 && r.bruttomarge != null) setValueOf(Feld.MARGE) { it.copy(grossMargin = r.bruttomarge) }
        if (q.operatingMargin == 0.0 && r.betriebsmarge != null) setValueOf(Feld.MARGE) { it.copy(operatingMargin = r.betriebsmarge) }
        if (q.marketCap == 0.0 && r.boersenwert != null) setValueOf(Feld.BOERSENWERT) { it.copy(marketCap = r.boersenwert) }
        if (q.eps == 0.0 && r.gewinnJeAktie != null) setValueOf(Feld.GEWINN) { it.copy(eps = r.gewinnJeAktie) }
        if (q.revenue == 0.0 && r.umsatz != null) setValueOf(Feld.UMSATZ) { it.copy(revenue = r.umsatz) }
        if (q.netIncome == 0.0 && r.nettoergebnis != null) setValueOf(Feld.UMSATZ) { it.copy(netIncome = r.nettoergebnis) }
        if (q.equity == 0.0 && r.eigenkapital != null) setValueOf(Feld.BILANZ) { it.copy(equity = r.eigenkapital) }
        if (q.mehr.aktien == 0.0 && r.aktien != null) setValueOf(Feld.BILANZ) { it.copy(mehr = it.mehr.copy(aktien = r.aktien)) }
        if (q.mehr.buchwertJeAktie == 0.0 && r.buchwertJeAktie != null) setValueOf(Feld.BILANZ) { it.copy(mehr = it.mehr.copy(buchwertJeAktie = r.buchwertJeAktie)) }
        if (felder.isEmpty()) return p
        return q.copy(financialCurrency = q.financialCurrency.ifBlank { "USD" }, secFelder = felder.toList())
    }

    // ------------------------------------------------------------ News: 8-K as an Atom feed

    class AchtK(val tag: Long, val link: String, val punkte: String)

    private fun fieldOf(x: String, tag: String): String =
        Regex("<$tag[^>]*>\\s*([^<]*?)\\s*</$tag>").find(x)?.groupValues?.get(1)?.trim().orEmpty()

    // Filings of type 8-K: day of filing, link to the overview, items ("items 8.01 and 9.01")
    fun parseEightKFeed(atom: String, hoechstens: Int = 8): List<AchtK> =
        Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(atom).mapNotNull { m ->
            val z = m.groupValues[1]
            if (fieldOf(z, "filing-type") != "8-K") return@mapNotNull null
            val tag = MassiveKurse.dayFromIso(fieldOf(z, "filing-date")) ?: return@mapNotNull null
            val link = fieldOf(z, "filing-href").replace("&amp;", "&").takeIf { it.startsWith("https://www.sec.gov/") } ?: return@mapNotNull null
            AchtK(tag, link, fieldOf(z, "items-desc"))
        }.take(hoechstens).toList()

    // ------------------------------------------------------------ Trends: Wikipedia

    // {"items":[{"articles":[{"article":"Jensen_Huang","views":194070,"rank":10}, ...]}]}
    fun parseWikiTop(text: String): List<String> = runCatching {
        val arr = json.parseToJsonElement(text).jsonObject["items"]!!.jsonArray.first().jsonObject["articles"]!!.jsonArray
        arr.mapNotNull { (it as? JsonObject)?.get("article")?.jsonPrimitive?.contentOrNull?.replace('_', ' ') }
    }.getOrDefault(emptyList())

    // Wikipedia articles that name exactly one company of the ticker list (name without legal form equal to the article title without
    // the parenthetical suffix). Wikipedia's order (most read first), each company once, only tickers of a US stock.
    fun trendingTickers(artikel: List<String>, liste: List<Firma>, hoechstens: Int = 10): List<String> {
        val nachName = HashMap<String, MutableList<Firma>>()
        for (f in liste) if (US_KUERZEL.matches(f.ticker)) nachName.getOrPut(companyNameCore(f.name)) { ArrayList() } += f
        val aus = LinkedHashSet<String>()
        for (a in artikel) {
            if (a.contains(':') || a.startsWith("List of")) continue
            val k = companyNameCore(a.substringBefore(" (")).takeIf { it.length >= 3 } ?: continue
            val treffer = nachName[k] ?: continue
            // Several companies with the same name (different share classes or relatives): the one with the shortest ticker, usually the common stock
            treffer.minByOrNull { it.ticker.length }?.let { aus += it.ticker }
            if (aus.size >= hoechstens) break
        }
        return aus.toList()
    }
}
