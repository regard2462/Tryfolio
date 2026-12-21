package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder
import java.time.Instant

// Prediction markets: Polymarket and Kalshi. Both exchanges publish their markets, prices and
// price histories via open interfaces without login. A price is the price of a share that pays 1 dollar
// if the event occurs, and thus the probability estimated by the market.
// Polymarket: Gamma interface gamma-api.polymarket.com for events, search and markets, CLOB for histories
// (clob.polymarket.com/prices-history).
// Kalshi: search of the website (/v1/search/series, not officially documented) for trends, categories and full text,
// plus the documented trading interface /trade-api/v2 for events, markets and candles.
// This object contains only addresses and parsing; PrognoseRepository does the loading.
object Prognose {
    // wettbar: real-money exchanges on whose prices the app offers practice bets. Manifold trades with play money,
    // Metaculus is a community forecast without money at stake; the app only displays both (PrognoseWeitere).
    enum class Quelle(val anzeige: String, val wettbar: Boolean = true) {
        POLYMARKET("Polymarket"), KALSHI("Kalshi"), MANIFOLD("Manifold", false), METACULUS("Metaculus", false)
    }

    fun visibleCategories(q: Quelle): List<Kategorie> = when (q) {
        Quelle.POLYMARKET -> POLY_KATEGORIEN
        Quelle.KALSHI -> KALSHI_KATEGORIEN
        Quelle.MANIFOLD -> PrognoseWeitere.MANIFOLD_KATEGORIEN
        Quelle.METACULUS -> PrognoseWeitere.METACULUS_KATEGORIEN
    }

    // One side of a market (yes/no or two teams): price, buy price (ask), sell price (bid).
    data class Seite(val name: String, val preis: Double, val kauf: Double, val verkauf: Double, val token: String = "")

    // A market with two sides; for events with several outcomes each outcome is a market of its own.
    data class Markt(
        val quelle: Quelle,
        val id: String,
        val titel: String,
        val frage: String,
        val seiten: List<Seite>,
        // Change in the probability of the first side within 24 hours, in percentage points.
        val aenderung: Double?,
        val volumen: Double,
        val ende: Long,
        val offen: Boolean,
        // For resolved markets the side that won (0 or 1); for 50/50 null with auszahlung.
        val gewinner: Int? = null,
        // Payout per share of the first side after resolution (1, 0 or 0.5); null while open.
        val auszahlung: Double? = null,
        val serie: String = "",
        val regeln: String = "",
    ) {
        val chance: Double get() = seiten.firstOrNull()?.preis ?: 0.0
    }

    data class Ereignis(
        val quelle: Quelle,
        val id: String,
        val titel: String,
        val untertitel: String,
        val kategorie: String,
        val bild: String,
        val beschreibung: String,
        val volumen: Double,
        val volumen24h: Double,
        val ende: Long,
        val maerkte: List<Markt>,
        // Address of the source's event page; empty if the source names no page.
        val link: String,
        val serie: String = "",
        // Number of the event at Polymarket (for querying large bets).
        val nummer: String = "",
        // Markets already resolved with yes in an event that is still running (for thresholds like „ueber 4 %“ (over 4 %) those already
        // reached); not in maerkte, only for the evaluation.
        val erreicht: List<Markt> = emptyList(),
        // Tags of the source, lowercase (Polymarket: slug and name of the tags; Kalshi: the category).
        val schlagworte: List<String> = emptyList(),
        // Number of traders (Manifold) or forecasters (Metaculus); 0 if the source does not state it.
        val teilnehmer: Int = 0,
    ) {
        val binaer: Boolean get() = maerkte.size == 1
    }

    // A large bet at Polymarket: market, side bought or sold, stake in dollars (shares times price).
    data class GrosseWette(
        val titel: String,
        val ausgang: String,
        val kauf: Boolean,
        val betrag: Double,
        val preis: Double,
        val zeit: Long,
        val ereignis: String,
        val bild: String,
        // Key from THEMEN, empty as long as the topic is not known.
        val thema: String = "",
        // Wallet of the bettor, only for matching against the leaderboards (Wettprofis); the app never shows it.
        val wallet: String = "",
    )

    // Periods of the large bets. The longer the period, the higher the lower bound, so that few queries suffice.
    // The query reaches back about two months at Polymarket (since 5.92 also 60 days).
    enum class WettZeit(val stunden: Int, val mindestens: Int) { TAG(24, 10_000), WOCHE(7 * 24, 50_000), MONAT(30 * 24, 200_000), ZWEI_MONATE(60 * 24, 500_000) }

    // Topics of the large bets in the order of the categories at Polymarket, followed by culture and miscellaneous.
    val THEMEN = listOf(
        Kategorie("economy", "Wirtschaft", "Economy"), Kategorie("finance", "Finanzen", "Finance"),
        Kategorie("geopolitics", "Geopolitik", "Geopolitics"), Kategorie("politics", "Politik", "Politics"),
        Kategorie("crypto", "Krypto", "Crypto"), Kategorie("elections", "Wahlen", "Elections"),
        Kategorie("tech", "Technik", "Tech"), Kategorie("world", "Welt", "World"), Kategorie("sports", "Sport", "Sports"),
        Kategorie("culture", "Kultur", "Culture"), Kategorie("other", "Sonstiges", "Other"),
        // More precise topics since 5.92
        Kategorie("fed", "Zinsen", "Interest rates"), Kategorie("tariffs", "Zölle und Handel", "Tariffs and trade"),
        Kategorie("earnings", "Quartalszahlen", "Earnings"), Kategorie("middle-east", "Nahost", "Middle East"),
        Kategorie("ukraine", "Ukraine und Russland", "Ukraine and Russia"), Kategorie("ai", "KI", "AI"),
        Kategorie("weather", "Wetter und Klima", "Weather and climate"), Kategorie("mentions", "Erwähnungen", "Mentions"),
    )

    // Tags per topic. If an event carries several, the order here decides: the more precise topic first.
    private val THEMA_WORTE = listOf(
        "sports" to setOf("sports", "esports", "games"),
        "crypto" to setOf("crypto", "bitcoin", "ethereum", "crypto-prices"),
        "mentions" to setOf("mentions"),
        "fed" to setOf("fed", "fed-rates", "interest-rates", "fomc", "ecb", "central-banks"),
        "tariffs" to setOf("tariffs", "trade-war"),
        "earnings" to setOf("earnings", "earnings-calls"),
        "middle-east" to setOf("middle-east", "iran", "israel", "gaza", "strait-of-hormuz"),
        "ukraine" to setOf("ukraine", "russia", "ukraine-russia"),
        "ai" to setOf("ai", "openai"),
        "weather" to setOf("weather", "climate", "climate-science", "hurricanes"),
        "elections" to setOf("elections", "midterms", "global-elections", "us-presidential-election"),
        "geopolitics" to setOf("geopolitics", "ukraine", "middle-east", "china", "israel"),
        "economy" to setOf("economy", "fed", "economic-policy", "fed-rates", "inflation", "tariffs"),
        "finance" to setOf("finance", "business", "stocks", "earnings", "ipos", "corporate-financials"),
        "politics" to setOf("politics", "us-politics", "trump"),
        "tech" to setOf("tech", "ai", "science"),
        "culture" to setOf("culture", "pop-culture", "entertainment", "movies", "music", "awards"),
        "world" to setOf("world"),
    )

    fun topicOf(schlagworte: List<String>): String {
        val s = schlagworte.map { it.lowercase() }.toSet()
        return THEMA_WORTE.firstOrNull { (_, worte) -> worte.any { it in s } }?.first ?: "other"
    }

    // Tags (slug) of an event from /events/slug/<slug>.
    fun polyTags(text: String): List<String> = runCatching {
        json.parseToJsonElement(text).obj()?.get("tags").arr()?.mapNotNull { it.obj()?.get("slug").text() }
    }.getOrNull().orEmpty()

    // One page of the list and, if it continues, the value for the next page (offset or cursor).
    // verborgen: questions whose probability the source does not give to the account (Metaculus).
    data class Seitenliste(val ereignisse: List<Ereignis>, val weiter: String?, val verborgen: Int = 0)

    data class Kategorie(val schluessel: String, val de: String, val en: String)

    // The first category is preselected.
    val POLY_KATEGORIEN = listOf(
        Kategorie("economy", "Wirtschaft", "Economy"), Kategorie("finance", "Finanzen", "Finance"), Kategorie("geopolitics", "Geopolitik", "Geopolitics"),
        Kategorie("politics", "Politik", "Politics"), Kategorie("world", "Welt", "World"), Kategorie("elections", "Wahlen", "Elections"),
        Kategorie("tech", "Technik", "Tech"), Kategorie("crypto", "Krypto", "Crypto"), Kategorie("", "Trends", "Trending"),
        Kategorie("sports", "Sport", "Sports"),
    )
    val KALSHI_KATEGORIEN = listOf(
        Kategorie("Economics", "Wirtschaft", "Economics"), Kategorie("Financials", "Finanzen", "Financials"),
        Kategorie("Politics", "Politik", "Politics"), Kategorie("Elections", "Wahlen", "Elections"),
        Kategorie("Science and Technology", "Wissenschaft und Technik", "Science and technology"), Kategorie("Crypto", "Krypto", "Crypto"),
        Kategorie("", "Trends", "Trending"), Kategorie("Companies", "Unternehmen", "Companies"),
        Kategorie("Climate and Weather", "Klima und Wetter", "Climate and weather"),
        Kategorie("Entertainment", "Unterhaltung", "Entertainment"), Kategorie("Health", "Gesundheit", "Health"), Kategorie("Sports", "Sport", "Sports"),
    )

    // Periods of the history and their query on both exchanges.
    enum class Bereich(val sekunden: Long, val polyIntervall: String, val polyFidelity: Int, val kalshiMinuten: Int) {
        TAG(86_400L, "1d", 10, 60), WOCHE(7 * 86_400L, "1w", 60, 60), MONAT(30 * 86_400L, "1m", 360, 1440), MAX(3 * 365 * 86_400L, "max", 1440, 1440)
    }

    const val POLY = "https://gamma-api.polymarket.com"
    const val KALSHI = "https://api.elections.kalshi.com"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // Addresses

    fun polyListUrl(tag: String, versatz: Int, n: Int = 15): String =
        "$POLY/events?active=true&closed=false&archived=false&order=volume24hr&ascending=false&limit=$n&offset=$versatz" +
            if (tag.isNotBlank()) "&tag_slug=${enc(tag)}" else ""

    fun polySearchUrl(q: String): String = "$POLY/public-search?q=${enc(q)}&limit_per_type=20&events_status=active"
    fun polyEventUrl(slug: String): String = "$POLY/events/slug/${enc(slug)}"
    fun polyMarketUrl(id: String): String = "$POLY/markets/${enc(id)}"
    fun polyHistoryUrl(token: String, b: Bereich): String =
        "https://clob.polymarket.com/prices-history?market=${enc(token)}&interval=${b.polyIntervall}&fidelity=${b.polyFidelity}"

    // Price history of a side (token) between two times in seconds, fidelity in minutes.
    fun polyHistoryBetweenUrl(token: String, vonSek: Long, bisSek: Long, fidelity: Int): String =
        "https://clob.polymarket.com/prices-history?market=${enc(token)}&startTs=$vonSek&endTs=$bisSek&fidelity=$fidelity"

    fun kalshiListUrl(kategorie: String, cursor: String?, n: Int = 15): String =
        "$KALSHI/v1/search/series?order_by=trending&page_size=$n" +
            (if (kategorie.isNotBlank()) "&category=${enc(kategorie)}" else "") +
            (if (!cursor.isNullOrBlank()) "&cursor=${enc(cursor)}" else "")

    fun kalshiSearchUrl(q: String): String = "$KALSHI/v1/search/series?query=${enc(q)}&order_by=querymatch&page_size=20"
    fun kalshiEventUrl(ticker: String): String = "$KALSHI/trade-api/v2/events/${enc(ticker)}?with_nested_markets=true"
    fun kalshiMarketUrl(ticker: String): String = "$KALSHI/trade-api/v2/markets/${enc(ticker)}"
    fun kalshiHistoryUrl(serie: String, ticker: String, von: Long, bis: Long, minuten: Int): String =
        "$KALSHI/trade-api/v2/series/${enc(serie)}/markets/${enc(ticker)}/candlesticks?start_ts=$von&end_ts=$bis&period_interval=$minuten"

    // Image of a Kalshi series. Kalshi stores it under a fixed address (as also named by
    // /trade-api/v2/events/<ticker>/metadata); the search itself delivers no images.
    fun kalshiImageUrl(serie: String): String = if (serie.isBlank()) "" else "https://assets.kalshi.com/series-images-webp/${enc(serie)}.webp"


    // Helpers

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.numberFrom(): Double? = text()?.toDoubleOrNull()
    private fun JsonElement?.isTrueValue(): Boolean? = text()?.toBooleanStrictOrNull()

    private fun timeOf(iso: String?): Long = iso?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L

    // Polymarket delivers lists as JSON text in a field, i.e. as a string instead of an array.
    private fun listOfItems(e: JsonElement?): List<String> {
        val t = e.text() ?: return e.arr()?.mapNotNull { it.text() } ?: emptyList()
        return runCatching { json.parseToJsonElement(t).arr()?.mapNotNull { it.text() } }.getOrNull() ?: emptyList()
    }

    private fun isInsidePlot(p: Double): Double = p.coerceIn(0.001, 0.999)

    // Polymarket

    fun parsePolyMarketObject(m: JsonObject): Markt? {
        val namen = listOfItems(m["outcomes"])
        val preise = listOfItems(m["outcomePrices"]).map { it.toDoubleOrNull() ?: 0.0 }
        val tokens = listOfItems(m["clobTokenIds"])
        if (namen.size != 2 || preise.size != 2) return null
        val bid = m["bestBid"].numberFrom()
        val ask = m["bestAsk"].numberFrom()
        val geschlossen = m["closed"].isTrueValue() == true
        val p0 = preise[0]
        val kauf0 = ask?.takeIf { it > 0 } ?: isInsidePlot(p0 + 0.005)
        val verkauf0 = bid?.takeIf { it > 0 } ?: isInsidePlot(p0 - 0.005)
        val seiten = listOf(
            Seite(namen[0], p0, kauf0, verkauf0, tokens.getOrElse(0) { "" }),
            Seite(namen[1], preise[1], isInsidePlot(1.0 - verkauf0), isInsidePlot(1.0 - kauf0), tokens.getOrElse(1) { "" }),
        )
        val aufgeloest = geschlossen && (preise.all { it <= 0.001 || it >= 0.999 } || m["umaResolutionStatus"].text() == "resolved")
        val auszahlung = if (aufgeloest) p0.let { if (it >= 0.999) 1.0 else if (it <= 0.001) 0.0 else it } else null
        return Markt(
            quelle = Quelle.POLYMARKET,
            id = m["id"].text() ?: return null,
            titel = m["groupItemTitle"].text().orEmpty().ifBlank { m["question"].text().orEmpty() },
            frage = m["question"].text().orEmpty(),
            seiten = seiten,
            aenderung = m["oneDayPriceChange"].numberFrom()?.let { it * 100.0 },
            volumen = m["volumeNum"].numberFrom() ?: m["volume"].numberFrom() ?: 0.0,
            ende = timeOf(m["endDate"].text()),
            offen = !geschlossen && m["active"].isTrueValue() != false,
            gewinner = when (auszahlung) { 1.0 -> 0; 0.0 -> 1; else -> null },
            auszahlung = auszahlung,
            regeln = m["description"].text().orEmpty(),
        )
    }

    fun parsePolyEventObject(e: JsonObject, nurOffen: Boolean = true): Ereignis? {
        val slug = e["slug"].text() ?: return null
        val alle = (e["markets"].arr() ?: JsonArray(emptyList())).mapNotNull { it.obj() }
            .filter { m -> m["archived"].isTrueValue() != true }
            .mapNotNull { parsePolyMarketObject(it) }
        val maerkte = alle.filter { !nurOffen || it.offen }.sortedByDescending { it.chance }
        if (maerkte.isEmpty()) return null
        val tags = e["tags"].arr()?.mapNotNull { it.obj()?.get("label").text() }.orEmpty()
        return Ereignis(
            quelle = Quelle.POLYMARKET,
            id = slug,
            titel = e["title"].text().orEmpty(),
            untertitel = "",
            kategorie = tags.firstOrNull { t -> POLY_KATEGORIEN.any { it.en.equals(t, true) } } ?: tags.firstOrNull().orEmpty(),
            bild = e["icon"].text() ?: e["image"].text().orEmpty(),
            beschreibung = e["description"].text().orEmpty(),
            volumen = e["volume"].numberFrom() ?: maerkte.sumOf { it.volumen },
            volumen24h = e["volume24hr"].numberFrom() ?: 0.0,
            ende = timeOf(e["endDate"].text()).takeIf { it > 0 } ?: maerkte.minOf { it.ende },
            maerkte = maerkte,
            link = "",
            nummer = e["id"].text().orEmpty(),
            erreicht = if (nurOffen) alle.filter { !it.offen && it.gewinner == 0 } else emptyList(),
            schlagworte = e["tags"].arr()?.mapNotNull { it.obj() }.orEmpty().flatMap { t -> listOfNotNull(t["slug"].text(), t["label"].text()) }.map { it.lowercase() }.distinct(),
        )
    }

    const val POLY_DATEN = "https://data-api.polymarket.com/v2/trades"

    // Largest bets across all markets (from mindestens dollars) or of one event (nummer).
    fun largeBetsUrl(mindestens: Int, nummer: String? = null, cursor: String? = null): String =
        "$POLY_DATEN?filter_type=CASH&filter_amount=$mindestens&limit=500" +
            (nummer?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }?.let { "&event_id=$it" } ?: "") +
            (cursor?.takeIf { it.isNotBlank() }?.let { "&cursor=${enc(it)}" } ?: "")

    // Next page of the query, null at the end.
    fun largeBetsNextCursor(text: String): String? = runCatching {
        val p = json.parseToJsonElement(text).obj()?.get("pagination").obj()
        if (p?.get("has_more").isTrueValue() == true) p?.get("next_cursor").text() else null
    }.getOrNull()

    // Names of the bettors are left out, the wallet only for matching against the leaderboards.
    fun parseLargeBets(text: String): List<GrosseWette> = runCatching {
        val wurzel = json.parseToJsonElement(text)
        (wurzel.obj()?.get("data").arr() ?: wurzel.arr() ?: return emptyList()).mapNotNull { it.obj() }.mapNotNull { o ->
            val menge = o["size"].numberFrom() ?: return@mapNotNull null
            val preis = o["price"].numberFrom() ?: return@mapNotNull null
            GrosseWette(
                titel = o["title"].text().orEmpty(),
                ausgang = o["outcome"].text().orEmpty(),
                kauf = o["side"].text().equals("BUY", true),
                betrag = menge * preis,
                preis = preis,
                zeit = (o["timestamp"].numberFrom() ?: 0.0).toLong() * 1000L,
                ereignis = o["event_slug"].text() ?: o["eventSlug"].text().orEmpty(),
                bild = o["icon"].text().orEmpty(),
                wallet = (o["proxy_wallet"].text() ?: o["proxyWallet"].text()).orEmpty().takeIf { isValidWalletAddress(it) }.orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    // Leaderboards of traders by profit (since 5.92), per category (POLITICS, ECONOMICS, FINANCE) and period
    // (ALL, MONTH). Read are wallet, rank, profit, volume and display name (user_name); profile pages and images stay unused.
    fun leaderboardUrl(kategorie: String, zeit: String, n: Int = 50): String =
        "https://data-api.polymarket.com/v2/leaderboard?category=${enc(kategorie)}&timePeriod=${enc(zeit)}&orderBy=PNL&limit=$n"

    // v2 (since 5.94, v1 is shut down): {"data":[{"rank":1,"user_id":"0x…","pnl":…,"volume":…,"user_name":"…"}],"pagination":{…}}
    // A name that begins with the wallet address (default without an own name) counts as missing.
    private val WALLET_NAME = Regex("^0x[0-9a-fA-F]{6,}.*")
    private fun traderName(o: JsonObject): String =
        (o["user_name"].text() ?: o["userName"].text() ?: o["pseudonym"].text() ?: o["name"].text()).orEmpty().trim()
            .takeIf { !WALLET_NAME.matches(it) }.orEmpty()

    fun parseLeaderboard(text: String, kategorie: String, zeit: String): List<app.tryfolio.engine.Wettprofis.Platz> = runCatching {
        val wurzel = json.parseToJsonElement(text)
        (wurzel.obj()?.get("data").arr() ?: wurzel.arr()).orEmpty().mapNotNull { it.obj() }.mapNotNull { o ->
            val w = (o["user_id"].text() ?: o["proxy_wallet"].text() ?: o["proxyWallet"].text())?.takeIf { isValidWalletAddress(it) } ?: return@mapNotNull null
            app.tryfolio.engine.Wettprofis.Platz(
                w.lowercase(), kategorie, zeit, o["rank"].numberFrom()?.toInt() ?: return@mapNotNull null,
                o["pnl"].numberFrom() ?: 0.0, (o["volume"].numberFrom() ?: o["vol"].numberFrom()) ?: 0.0, traderName(o),
            )
        }
    }.getOrDefault(emptyList())

    // Latest transactions of a trader from mindestens dollars, null for an invalid wallet.
    fun traderTradesUrl(wallet: String, mindestens: Int = 1_000, n: Int = 100): String? =
        if (isValidWalletAddress(wallet)) "$POLY_DATEN?user=${wallet.trim().lowercase()}&filter_type=CASH&filter_amount=$mindestens&limit=$n" else null

    // Own positions at Polymarket, read via the public address. Without key and without login:
    // the app cannot buy, sell or withdraw anything with it.
    data class EchtePosition(
        val titel: String,
        val ausgang: String,
        val anteile: Double,
        val einstand: Double,
        val kurs: Double,
        val wert: Double,
        val gewinn: Double,
        val ereignis: String,
        // Market decided, winnings can be redeemed at Polymarket.
        val einloesbar: Boolean,
    )

    private val ADRESSE = Regex("^0x[0-9a-fA-F]{40}$")
    private val SCHLUESSEL = Regex("^(0x)?[0-9a-fA-F]{64}$")

    fun isValidWalletAddress(s: String): Boolean = ADRESSE.matches(s.trim())

    // Looks like a private key or seed words. The app never stores anything like that.
    fun looksLikeSecret(s: String): Boolean {
        val t = s.trim()
        return SCHLUESSEL.matches(t) || t.split(' ', '\n', '\t').count { it.isNotBlank() } >= 12
    }

    // Address of the query (v2, since 5.94), null for an invalid address; that way nothing else gets into the request.
    // status: OPEN (open ones) or REDEEMABLE (decided, winnings redeemable); v2 separates the two.
    fun positionsUrl(adresse: String, status: String = "OPEN"): String? =
        if (isValidWalletAddress(adresse)) "https://data-api.polymarket.com/v2/positions?user=${adresse.trim().lowercase()}&status=$status&limit=200" else null

    // v2: {"data":[{"title","outcome","current_size","avg_price","current_price","current_value","unrealized_pnl",
    // "event_slug","redeemable"}],"pagination":{…}}; v1 fields (camelCase, bare array) are still read.
    fun parsePositions(text: String): List<EchtePosition> = runCatching {
        val wurzel = json.parseToJsonElement(text)
        (wurzel.obj()?.get("data").arr() ?: wurzel.arr()).orEmpty().mapNotNull { it.obj() }.mapNotNull { o ->
            val anteile = (o["current_size"].numberFrom() ?: o["size"].numberFrom()) ?: return@mapNotNull null
            EchtePosition(
                titel = o["title"].text().orEmpty(),
                ausgang = o["outcome"].text().orEmpty(),
                anteile = anteile,
                einstand = (o["avg_price"].numberFrom() ?: o["avgPrice"].numberFrom()) ?: 0.0,
                kurs = (o["current_price"].numberFrom() ?: o["curPrice"].numberFrom()) ?: 0.0,
                wert = (o["current_value"].numberFrom() ?: o["currentValue"].numberFrom()) ?: 0.0,
                gewinn = (o["unrealized_pnl"].numberFrom() ?: o["cashPnl"].numberFrom()) ?: 0.0,
                ereignis = (o["event_slug"].text() ?: o["eventSlug"].text()).orEmpty(),
                einloesbar = o["redeemable"].isTrueValue() == true,
            )
        }
    }.getOrDefault(emptyList())

    // List of events (/events) or hits of the search (/public-search, field events).
    fun parsePolyList(text: String): List<Ereignis> {
        val wurzel = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return emptyList()
        val liste = wurzel.arr() ?: wurzel.obj()?.get("events").arr() ?: return emptyList()
        return liste.mapNotNull { it.obj()?.let { e -> if (e["closed"].isTrueValue() == true) null else parsePolyEventObject(e) } }
    }

    fun parsePolyEvent(text: String): Ereignis? =
        runCatching { json.parseToJsonElement(text).obj() }.getOrNull()?.let { parsePolyEventObject(it, nurOffen = false) }

    fun parsePolyMarket(text: String): Markt? =
        runCatching { json.parseToJsonElement(text).obj() }.getOrNull()?.let { parsePolyMarketObject(it) }

    // History from prices-history: time in milliseconds, price 0 to 1.
    fun parsePolyHistory(text: String): List<Pair<Long, Double>> {
        val h = runCatching { json.parseToJsonElement(text).obj()?.get("history").arr() }.getOrNull() ?: return emptyList()
        return h.mapNotNull { p ->
            val o = p.obj() ?: return@mapNotNull null
            val t = o["t"].numberFrom() ?: return@mapNotNull null
            val v = o["p"].numberFrom() ?: return@mapNotNull null
            (t * 1000).toLong() to v
        }
    }

    // Kalshi

    private fun kalshiProbability(bid: Double?, ask: Double?, last: Double?): Double = when {
        bid != null && ask != null && bid > 0 && ask > 0 && ask >= bid && ask - bid <= 0.1 -> (bid + ask) / 2
        last != null && last > 0 -> last
        bid != null && ask != null && ask > 0 -> (bid + ask) / 2
        else -> 0.0
    }

    private fun kalshiMarketFrom(
        ticker: String, titel: String, frage: String, bid: Double?, ask: Double?, last: Double?, vorher: Double?,
        volumen: Double, ende: Long, status: String, ergebnis: String, serie: String, regeln: String, nein: String,
    ): Markt {
        val p = kalshiProbability(bid, ask, last)
        val kauf = ask?.takeIf { it > 0 } ?: isInsidePlot(p + 0.01)
        val verkauf = bid?.takeIf { it > 0 } ?: isInsidePlot(p - 0.01)
        val aufgeloest = ergebnis == "yes" || ergebnis == "no"
        return Markt(
            quelle = Quelle.KALSHI, id = ticker, titel = titel, frage = frage,
            seiten = listOf(Seite("Yes", p, kauf, verkauf), Seite(nein.ifBlank { "No" }, 1.0 - p, isInsidePlot(1.0 - verkauf), isInsidePlot(1.0 - kauf))),
            aenderung = if (vorher != null && vorher > 0 && last != null && last > 0) (last - vorher) * 100.0 else null,
            volumen = volumen, ende = ende,
            offen = status.isBlank() || status == "active" || status == "open" || status == "initialized",
            gewinner = when (ergebnis) { "yes" -> 0; "no" -> 1; else -> null },
            auszahlung = when (ergebnis) { "yes" -> 1.0; "no" -> 0.0; else -> null },
            serie = serie, regeln = regeln,
        )
    }

    // One hit of the Kalshi search (trends, category or full text).
    private fun kalshiSearchHit(x: JsonObject): Ereignis? {
        val ticker = x["event_ticker"].text() ?: return null
        val serie = x["series_ticker"].text().orEmpty()
        val titel = x["event_title"].text().orEmpty().ifBlank { x["series_title"].text().orEmpty() }
        val maerkte = (x["markets"].arr() ?: return null).mapNotNull { it.obj() }.mapNotNull { m ->
            val t = m["ticker"].text() ?: return@mapNotNull null
            if (m["result"].text().orEmpty().isNotBlank()) return@mapNotNull null
            kalshiMarketFrom(
                ticker = t,
                titel = m["yes_subtitle"].text().orEmpty().ifBlank { m["title"].text().orEmpty() }.ifBlank { titel },
                frage = m["title"].text().orEmpty().ifBlank { titel },
                bid = m["yes_bid_dollars"].numberFrom(), ask = m["yes_ask_dollars"].numberFrom(), last = m["last_price_dollars"].numberFrom(),
                vorher = m["previous_price_dollars"].numberFrom(), volumen = m["volume"].numberFrom() ?: 0.0,
                ende = timeOf(m["close_ts"].text()), status = "", ergebnis = "", serie = serie, regeln = "", nein = m["no_subtitle"].text().orEmpty(),
            )
        }.sortedByDescending { it.chance }
        if (maerkte.isEmpty()) return null
        return Ereignis(
            quelle = Quelle.KALSHI, id = ticker, titel = titel,
            untertitel = x["event_subtitle"].text().orEmpty().takeIf { it != titel }.orEmpty(),
            kategorie = x["category"].text().orEmpty(), bild = kalshiImageUrl(serie), beschreibung = "",
            volumen = x["total_volume"].numberFrom() ?: maerkte.sumOf { it.volumen },
            volumen24h = x["recent_volume"].numberFrom() ?: 0.0,
            ende = maerkte.filter { it.ende > 0 }.minOfOrNull { it.ende } ?: 0L,
            maerkte = maerkte, link = "", serie = serie,
            schlagworte = listOfNotNull(x["category"].text()?.lowercase()?.takeIf { it.isNotBlank() }),
        )
    }

    fun parseKalshiList(text: String): Seitenliste {
        val wurzel = runCatching { json.parseToJsonElement(text).obj() }.getOrNull() ?: return Seitenliste(emptyList(), null)
        val treffer = wurzel["current_page"].arr()?.mapNotNull { it.obj()?.let { x -> kalshiSearchHit(x) } }.orEmpty()
        return Seitenliste(treffer, wurzel["next_cursor"].text()?.takeIf { it.isNotBlank() })
    }

    private fun kalshiV2Market(m: JsonObject, serie: String, eventTitel: String): Markt? {
        val t = m["ticker"].text() ?: return null
        return kalshiMarketFrom(
            ticker = t,
            titel = m["yes_sub_title"].text().orEmpty().ifBlank { m["title"].text().orEmpty() }.ifBlank { eventTitel },
            frage = m["title"].text().orEmpty().ifBlank { eventTitel },
            bid = m["yes_bid_dollars"].numberFrom(), ask = m["yes_ask_dollars"].numberFrom(), last = m["last_price_dollars"].numberFrom(),
            vorher = m["previous_price_dollars"].numberFrom(),
            volumen = m["volume_fp"].numberFrom() ?: m["volume"].numberFrom() ?: 0.0,
            ende = timeOf(m["close_time"].text()),
            status = m["status"].text().orEmpty(), ergebnis = m["result"].text().orEmpty(),
            serie = serie.ifBlank { t.substringBefore('-') },
            regeln = listOfNotNull(m["rules_primary"].text(), m["rules_secondary"].text()).filter { it.isNotBlank() }.joinToString("\n\n"),
            nein = m["no_sub_title"].text().orEmpty(),
        )
    }

    // Event with all markets (/trade-api/v2/events/<ticker>?with_nested_markets=true).
    fun parseKalshiEvent(text: String): Ereignis? {
        val w = runCatching { json.parseToJsonElement(text).obj() }.getOrNull() ?: return null
        val e = w["event"].obj() ?: return null
        val ticker = e["event_ticker"].text() ?: return null
        val serie = e["series_ticker"].text().orEmpty()
        val titel = e["title"].text().orEmpty()
        val roh = (e["markets"].arr() ?: w["markets"].arr() ?: JsonArray(emptyList())).mapNotNull { it.obj() }
        val maerkte = roh.mapNotNull { kalshiV2Market(it, serie, titel) }.sortedByDescending { it.chance }
        if (maerkte.isEmpty()) return null
        return Ereignis(
            quelle = Quelle.KALSHI, id = ticker, titel = titel, untertitel = e["sub_title"].text().orEmpty(),
            kategorie = e["category"].text().orEmpty(), bild = kalshiImageUrl(serie),
            beschreibung = maerkte.firstOrNull()?.regeln.orEmpty(),
            volumen = maerkte.sumOf { it.volumen }, volumen24h = 0.0,
            ende = maerkte.filter { it.ende > 0 }.minOfOrNull { it.ende } ?: 0L,
            maerkte = maerkte, link = "", serie = serie,
        )
    }

    // Single market (/trade-api/v2/markets/<ticker>), for price and resolution of remembered bets.
    fun parseKalshiMarket(text: String): Markt? {
        val m = runCatching { json.parseToJsonElement(text).obj()?.get("market").obj() }.getOrNull() ?: return null
        return kalshiV2Market(m, "", m["title"].text().orEmpty())
    }

    // Candles (candlesticks): closing price, otherwise the middle of bid and ask.
    fun parseKalshiHistory(text: String): List<Pair<Long, Double>> {
        val k = runCatching { json.parseToJsonElement(text).obj()?.get("candlesticks").arr() }.getOrNull() ?: return emptyList()
        return k.mapNotNull { c ->
            val o = c.obj() ?: return@mapNotNull null
            val t = o["end_period_ts"].numberFrom() ?: return@mapNotNull null
            val preis = o["price"].obj()?.get("close_dollars").numberFrom()
            val bid = o["yes_bid"].obj()?.get("close_dollars").numberFrom()
            val ask = o["yes_ask"].obj()?.get("close_dollars").numberFrom()
            val v = preis?.takeIf { it > 0 } ?: if (bid != null && ask != null && ask > 0) (bid + ask) / 2 else null
            v?.let { (t * 1000).toLong() to it }
        }
    }
}
