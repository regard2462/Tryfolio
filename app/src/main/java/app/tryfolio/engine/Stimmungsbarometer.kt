package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Sentiment barometer on a scale from 0 (extreme fear) to 100 (extreme greed). Not a recommendation.
// Stocks: Fear & Greed Index of CNN Business, seven sub-indicators, US market; alongside it an own
// fear-greed index from five parts (fearGreed), which also steps in when CNN does not answer. It has no
// tile of its own: momentum and breadth go into the overall sentiment (Gesamtstimmung.kt), the bubble detector uses it.
// Crypto: Crypto Fear & Greed Index of alternative.me. Stating the source directly with the data is a condition.
// Reddit: sentiment on r/wallstreetbets according to Tradestie, weighted by comments.
// Safe havens (since 5.93): stocks against government bonds over 20 trading days.
object Stimmungsbarometer {

    const val CNN = "https://production.dataviz.cnn.io/index/fearandgreed/graphdata"
    // CNN's page, linked as source.
    const val CNN_SEITE = "https://www.cnn.com/markets/fear-and-greed"
    const val KRYPTO = "https://api.alternative.me/fng/?limit=31"
    // With enough days that the response connects to the shipped archive (KryptoArchiv.limit)
    fun cryptoMoodUrl(tage: Int): String = "https://api.alternative.me/fng/?limit=$tage"
    const val KRYPTO_SEITE = "https://alternative.me/crypto/fear-and-greed-index/"
    const val WSB = "https://tradestie.com/api/v1/apps/reddit"
    const val WSB_SEITE = "https://tradestie.com/apps/reddit/api/"
    // Tradestie delivers only 5 to 10 securities with 20 to 220 comments per day (mostly SPY and QQQ), so
    // the last WSB_TAGE days are added together. Address of a day: WSB + "?date=JJJJ-MM-TT"
    const val WSB_TAGE = 3
    fun wsbUrl(tag: Long): String {
        val d = java.time.LocalDate.ofEpochDay(tag)
        return WSB + "?date=%04d-%02d-%02d".format(d.year, d.monthValue, d.dayOfMonth)
    }

    // Division into five levels, limits 25, 45, 55 and 75.
    enum class Stufe { EXTREME_ANGST, ANGST, NEUTRAL, GIER, EXTREME_GIER }

    fun levelOf(wert: Double): Stufe = when {
        wert < 25 -> Stufe.EXTREME_ANGST
        wert < 45 -> Stufe.ANGST
        wert <= 55 -> Stufe.NEUTRAL
        wert <= 75 -> Stufe.GIER
        else -> Stufe.EXTREME_GIER
    }

    // From the provider's label, such as „extreme fear“. Null if unknown.
    fun levelOf(text: String): Stufe? = when (text.trim().lowercase()) {
        "extreme fear" -> Stufe.EXTREME_ANGST
        "fear" -> Stufe.ANGST
        "neutral" -> Stufe.NEUTRAL
        "greed" -> Stufe.GIER
        "extreme greed" -> Stufe.EXTREME_GIER
        else -> null
    }

    // Sub-indicator of an index, such as momentum (key from INDEX_TEILE).
    data class Teil(val schluessel: String, val wert: Double, val stufe: Stufe)

    // Comparison values: previous day, a week ago, a month, a year, null if unknown.
    // History: time in milliseconds and value, oldest first.
    data class Barometer(
        val wert: Double,
        val stufe: Stufe,
        val vortag: Double? = null,
        val woche: Double? = null,
        val monat: Double? = null,
        val jahr: Double? = null,
        val verlauf: List<Pair<Long, Double>> = emptyList(),
        val teile: List<Teil> = emptyList(),
        val stand: Long = 0L,
    )

    data class WsbWert(val ticker: String, val steigend: Boolean, val punkte: Double, val kommentare: Int)

    // From this amount of the Tradestie score on the tone of a security counts as clear (since 5.93), and only with enough
    // comments (5.94): with few, a single post tips the classification.
    const val WSB_KLAR = 0.1
    const val WSB_MIN_KOMMENTARE = 10
    fun isWsbClear(w: WsbWert) = kotlin.math.abs(w.punkte) >= WSB_KLAR && w.kommentare >= WSB_MIN_KOMMENTARE
    fun isWsbClearlyRising(w: WsbWert) = w.punkte >= WSB_KLAR && w.kommentare >= WSB_MIN_KOMMENTARE
    fun isWsbClearlyFalling(w: WsbWert) = w.punkte <= -WSB_KLAR && w.kommentare >= WSB_MIN_KOMMENTARE

    // Tickers that on r/wallstreetbets almost always occur as ordinary words (5.94): „AI“ stands for artificial
    // intelligence and hardly for C3.ai, „YOU“ or „UP“ are words. They distort barometer and lists.
    val WSB_WOERTER = setOf(
        "AI", "YOU", "GOOD", "VERY", "ON", "UP", "ES", "SK", "NK", "HR", "API", "AR", "SI", "WAR", "RAM", "TACO", "PUMP", "AGI",
        "MSM", "ARR", "CEO", "DD", "ATH", "IMO", "YOLO", "EV", "IT", "ALL", "ARE", "FOR", "NOW", "OR", "SO", "BE", "GO", "CAN", "OUT",
        // Countries, agencies, abbreviations and words that do not mean a company on r/wallstreetbets
        "UK", "SE", "CC", "DC", "DOC", "HAS", "DEI", "COO", "RSI", "NYT", "CIA", "US", "USA", "EU", "FED", "GDP", "IPO", "ETF", "LLM",
        "FAQ", "OP", "AM", "PM", "CPI", "FOMC", "SEC", "IRS", "DOJ", "FBI", "NATO", "OPEC", "LOL", "FUD", "TLDR", "AMA", "BTW", "FYI",
    )

    // Clean up the list (5.94): words out, share classes of the same company (Alphabet A and C, Fox A and B ...) into one
    // entry, comments summed, score weighted by comments. name: company name according to the catalog or null; without
    // a name a ticker stays on its own. The rule is the same as for duplicate tiles (GleicheFirma), all securities
    // count as US listing. The tone is positive as soon as the score is above zero.
    fun cleanedWsb(werte: List<WsbWert>, name: (String) -> String?): List<WsbWert> {
        val rest = werte.filter { it.ticker !in WSB_WOERTER }
        val eintraege = rest.map { GleicheFirma.Eintrag(it.ticker, name(it.ticker) ?: "#" + it.ticker, "US", null) }
        return GleicheFirma.groupsOf(eintraege).map { idx ->
            val g = idx.map { rest[it] }
            if (g.size == 1) return@map g[0]
            val k = g.sumOf { it.kommentare }
            val punkte = if (k > 0) g.sumOf { it.punkte * it.kommentare } / k else g.map { it.punkte }.average()
            // The most discussed share class is shown
            WsbWert(g.maxBy { it.kommentare }.ticker, punkte > 0, punkte, k)
        }.sortedByDescending { it.kommentare }
    }

    // Occasion: most discussed security with a strong price movement (aenderung in percent over five trading days).
    data class WsbAnlass(val ticker: String, val aenderung: Double)

    // klarAnteil: share of comments on securities with a clear direction, 0 to 1.
    // stichprobe: comments on which the value is based (since 0.84); tage: number of days added together.
    // Since 0.84 unclear also means: too few comments for a value, then it stays out of the overall sentiment.
    data class WsbLage(val klarAnteil: Double, val unklar: Boolean, val anlass: WsbAnlass?, val stichprobe: Int = 0, val tage: Int = 1)

    // Share of comments with rising sentiment, 0 to 100.
    // aenderungen (5.94): price change in percent over five trading days per ticker, for the display next to the tone.
    data class RedditBarometer(
        val barometer: Barometer, val werte: List<WsbWert>, val lage: WsbLage? = null, val aenderungen: Map<String, Double> = emptyMap(),
    )

    // Parts of the CNN index, order as at CNN.
    val TEILE = listOf(
        "market_momentum_sp500", "stock_price_strength", "stock_price_breadth", "put_call_options",
        "market_volatility_vix", "junk_bond_demand", "safe_haven_demand",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.numberFrom(): Double? = text()?.toDoubleOrNull()?.takeIf { it.isFinite() }

    // CNN delivers the time in UTC (+00:00).
    private fun isoMillis(s: String?): Long = s?.let { BrokerExport.timeOf(it) } ?: 0L

    // Null if the response contains no index value.
    fun parseCnn(text: String): Barometer? = runCatching {
        val w = json.parseToJsonElement(text).obj() ?: return null
        val fg = w["fear_and_greed"].obj() ?: return null
        val wert = fg["score"].numberFrom() ?: return null
        val verlauf = (w["fear_and_greed_historical"].obj()?.get("data") as? JsonArray).orEmpty().mapNotNull { p ->
            val o = p.obj() ?: return@mapNotNull null
            val x = o["x"].numberFrom()?.toLong() ?: return@mapNotNull null
            val y = o["y"].numberFrom() ?: return@mapNotNull null
            x to y
        }.sortedBy { it.first }
        val teile = TEILE.mapNotNull { k ->
            val o = w[k].obj() ?: return@mapNotNull null
            val s = o["score"].numberFrom() ?: return@mapNotNull null
            Teil(k, s, o["rating"].text()?.let(::levelOf) ?: levelOf(s))
        }
        Barometer(
            wert = wert, stufe = fg["rating"].text()?.let(::levelOf) ?: levelOf(wert),
            vortag = fg["previous_close"].numberFrom(), woche = fg["previous_1_week"].numberFrom(), monat = fg["previous_1_month"].numberFrom(),
            jahr = fg["previous_1_year"].numberFrom(), verlauf = verlauf, teile = teile, stand = isoMillis(fg["timestamp"].text()),
        )
    }.getOrNull()

    // ------------------------------------------------------------ Own fear-greed index (5.94)

    // Five parts modeled on well-known sentiment indices, each as the rank of today's value among the values of the
    // last year (0 to 100, high means greed). The index is their mean as soon as at least three parts have values.
    // momentum: distance of the S&P 500 to its 125-day line; breite: equal-weighted S&P 500 (RSP) against the
    // cap-weighted (SPY) over 20 trading days; vix: level of the VIX (low is greed); stress: financial stress of the St. Louis
    // Fed (STLFSI4, weekly values, low is greed); sicher: stocks against government bonds over 20 trading days. The
    // put/call ratio stands alongside as its own barometer, high-yield bonds are missing.
    val INDEX_TEILE = listOf("momentum", "breite", "vix", "stress", "sicher")

    private fun dayFrom(t: Long) = Math.floorDiv(t, 86_400_000L)

    // Rank per point from point mindestens: share of the values in the window (at most fenster points up to today) that are smaller
    // or equal (gier) or greater or equal to today's, times 100. Empty with too few points.
    fun rankSeries(reihe: List<Pair<Long, Double>>, gier: Boolean, fenster: Int = 260, mindestens: Int = 100): List<Pair<Long, Double>> {
        if (reihe.size < mindestens) return emptyList()
        return (mindestens - 1 until reihe.size).map { i ->
            val f = reihe.subList(maxOf(0, i - fenster + 1), i + 1)
            val x = reihe[i].second
            reihe[i].first to 100.0 * f.count { if (gier) it.second <= x else it.second >= x } / f.size
        }
    }

    // Distance to the moving line over tage prices in percent, from price number tage.
    fun distanceToAverageSeries(kurse: List<Pair<Long, Double>>, tage: Int = 125): List<Pair<Long, Double>> {
        if (kurse.size < tage) return emptyList()
        var summe = kurse.take(tage).sumOf { it.second }
        val aus = ArrayList<Pair<Long, Double>>()
        for (i in tage - 1 until kurse.size) {
            if (i >= tage) summe += kurse[i].second - kurse[i - tage].second
            val schnitt = summe / tage
            if (schnitt > 0) aus += kurse[i].first to (kurse[i].second / schnitt - 1) * 100
        }
        return aus
    }

    // Lead of a over b over tage trading days in percentage points, only on days on which both have a price.
    fun leadSeries(a: List<Pair<Long, Double>>, b: List<Pair<Long, Double>>, tage: Int = 20): List<Pair<Long, Double>> {
        val bt = b.filter { it.second > 0 }.associate { dayFrom(it.first) to it.second }
        val gem = a.filter { it.second > 0 }.mapNotNull { (t, k) -> bt[dayFrom(t)]?.let { Triple(t, k, it) } }
            .sortedBy { it.first }.distinctBy { dayFrom(it.first) }
        return (tage until gem.size).map { i ->
            gem[i].first to ((gem[i].second / gem[i - tage].second - 1) - (gem[i].third / gem[i - tage].third - 1)) * 100
        }
    }

    // Index from the rank series of the parts (key from INDEX_TEILE, oldest first). One value per day of the daily
    // parts; every part counts with its last value of the past ten days, so the weekly values of the stress carry
    // until the next week. History one year. Null if no day has three parts.
    fun fearGreed(teile: Map<String, List<Pair<Long, Double>>>): Barometer? {
        val karten = teile.mapValues { (_, r) -> java.util.TreeMap<Long, Double>().apply { r.forEach { put(dayFrom(it.first), it.second) } } }
        fun valuesOf(tag: Long) = INDEX_TEILE.mapNotNull { k -> karten[k]?.floorEntry(tag)?.takeIf { tag - it.key <= 10 }?.let { k to it.value } }
        val tage = teile.filterKeys { it != "stress" }.values.flatten().map { it.first }.distinctBy(::dayFrom).sorted()
        val verlauf = tage.mapNotNull { t -> valuesOf(dayFrom(t)).takeIf { it.size >= 3 }?.let { w -> t to w.sumOf { it.second } / w.size } }
        val (stand, wert) = verlauf.lastOrNull() ?: return null
        val n = verlauf.size
        fun beforeThat(k: Int) = verlauf.getOrNull(n - 1 - k)?.second
        return Barometer(
            wert, levelOf(wert), vortag = beforeThat(1), woche = beforeThat(5), monat = beforeThat(21), jahr = beforeThat(252),
            verlauf = verlauf.takeLast(260), teile = valuesOf(dayFrom(stand)).map { (k, v) -> Teil(k, v, levelOf(v)) }, stand = stand,
        )
    }

    // alternative.me delivers the newest first, time in seconds.
    fun parseCryptoMood(text: String): Barometer? = runCatching {
        val daten = (json.parseToJsonElement(text).obj()?.get("data") as? JsonArray).orEmpty().mapNotNull { p ->
            val o = p.obj() ?: return@mapNotNull null
            val t = o["timestamp"].numberFrom()?.toLong() ?: return@mapNotNull null
            val v = o["value"].numberFrom() ?: return@mapNotNull null
            Triple(t * 1000, v, o["value_classification"].text())
        }.sortedByDescending { it.first }
        val jetzt = daten.firstOrNull() ?: return null
        Barometer(
            wert = jetzt.second, stufe = jetzt.third?.let(::levelOf) ?: levelOf(jetzt.second),
            vortag = daten.getOrNull(1)?.second, woche = daten.getOrNull(7)?.second, monat = daten.getOrNull(30)?.second, jahr = daten.getOrNull(365)?.second,
            verlauf = daten.map { it.first to it.second }.reversed(), stand = jetzt.first,
        )
    }.getOrNull()

    // The most discussed securities on r/wallstreetbets with sentiment.
    fun parseWsb(text: String): List<WsbWert> = runCatching {
        (json.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { p ->
            val o = p.obj() ?: return@mapNotNull null
            val t = o["ticker"].text()?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val s = o["sentiment"].text()?.lowercase() ?: return@mapNotNull null
            // Direction from the score (5.94): Tradestie also calls 0,0 „Bearish“, but zero is neutral
            val punkte = o["sentiment_score"].numberFrom()
            WsbWert(t, punkte?.let { it > 0 } ?: s.startsWith("bull"), punkte ?: 0.0, o["no_of_comments"].numberFrom()?.toInt() ?: 0)
        }
    }.getOrDefault(emptyList())

    // Share of comments on securities with rising sentiment, 0 to 100. Null without comments.
    fun wsbBarometer(werte: List<WsbWert>, jetzt: Long): RedditBarometer? {
        val alle = werte.sumOf { it.kommentare }
        if (alle <= 0) return null
        val wert = 100.0 * werte.filter { it.steigend }.sumOf { it.kommentare } / alle
        return RedditBarometer(Barometer(wert, levelOf(wert), stand = jetzt), werte.sortedByDescending { it.kommentare })
    }

    // Percentage change over tage trading days, oldest first. Null with too few prices or base <= 0.
    fun changeOf(kurse: List<Pair<Long, Double>>, tage: Int = 5): Double? {
        if (kurse.size <= tage) return null
        val alt = kurse[kurse.size - 1 - tage].second
        if (alt <= 0) return null
        return (kurse.last().second / alt - 1) * 100
    }

    // Sentiment on r/wallstreetbets with situation (since 5.93): only securities with a clear direction count as rising or falling.
    // With too few clear comments the direction stays open (value 50). aenderungen: percent over five trading days per
    // ticker; the most discussed security with a movement from 10 % is named as occasion. Null without comments.
    fun wsbWithSituation(werte: List<WsbWert>, aenderungen: Map<String, Double>, jetzt: Long): RedditBarometer? {
        val alle = werte.sumOf { it.kommentare }
        if (alle <= 0) return null
        val klar = werte.filter(::isWsbClear)
        val klarK = klar.sumOf { it.kommentare }
        val anteil = klarK.toDouble() / alle
        val unklar = anteil < 0.3 || klar.size < 5
        val steigK = werte.filter(::isWsbClearlyRising).sumOf { it.kommentare }
        val wert = if (unklar) 50.0 else 100.0 * steigK / klarK
        val sortiert = werte.sortedByDescending { it.kommentare }
        // The list is already sorted by comments, the first hit is the most discussed occasion
        val anlass = sortiert.take(5).firstOrNull { aenderungen[it.ticker.uppercase()]?.let { c -> kotlin.math.abs(c) >= 10.0 } == true }
            ?.let { WsbAnlass(it.ticker, aenderungen.getValue(it.ticker.uppercase())) }
        return RedditBarometer(Barometer(wert, levelOf(wert), stand = jetzt), sortiert, WsbLage(anteil, unklar, anlass), aenderungen)
    }

    // ---- 0.84: value from several days with a minimum sample ----
    // Below this many comments there is no value („Zu wenig Daten“, too little data): on quiet days Tradestie counts only just over 20.
    const val WSB_MIN_STICHPROBE = 100
    // Mean tone (Tradestie score, -1 to 1) at which the scale reaches its end: +-0,25 gives 100 or 0.
    const val WSB_SKALA = 0.25
    fun isWsbTonePositive(w: WsbWert) = w.punkte >= WSB_KLAR
    fun isWsbToneNegative(w: WsbWert) = w.punkte <= -WSB_KLAR

    // Lists of several days into one: comments summed per ticker, score weighted by comments.
    fun mergeWsbDays(tage: List<List<WsbWert>>): List<WsbWert> =
        tage.flatten().groupBy { it.ticker.uppercase() }.map { (t, g) ->
            val k = g.sumOf { it.kommentare }
            val p = if (k > 0) g.sumOf { it.punkte * it.kommentare } / k else g.map { it.punkte }.average()
            WsbWert(t, p > 0, p, k)
        }.sortedByDescending { it.kommentare }

    // Value 0 to 100 from the mean tone of all comments (weighted by comments): 50 neutral, WSB_SKALA gives
    // the ends. Below WSB_MIN_STICHPROBE comments the situation is unclear (value 50, no pointer). Null without comments.
    fun wsbMood(werte: List<WsbWert>, aenderungen: Map<String, Double>, tage: Int, jetzt: Long): RedditBarometer? {
        val n = werte.sumOf { it.kommentare }
        if (n <= 0) return null
        val mittel = werte.sumOf { it.punkte * it.kommentare } / n
        val unklar = n < WSB_MIN_STICHPROBE
        val wert = if (unklar) 50.0 else 50.0 + 50.0 * (mittel / WSB_SKALA).coerceIn(-1.0, 1.0)
        val sortiert = werte.sortedByDescending { it.kommentare }
        val klarK = werte.filter { kotlin.math.abs(it.punkte) >= WSB_KLAR }.sumOf { it.kommentare }
        val anlass = sortiert.take(5).firstOrNull { aenderungen[it.ticker.uppercase()]?.let { c -> kotlin.math.abs(c) >= 10.0 } == true }
            ?.let { WsbAnlass(it.ticker, aenderungen.getValue(it.ticker.uppercase())) }
        return RedditBarometer(Barometer(wert, levelOf(wert), stand = jetzt), sortiert, WsbLage(klarK.toDouble() / n, unklar, anlass, n, tage), aenderungen)
    }

    // Put/call ratio of equity options at the Cboe as eighth barometer (5.93): the usual band of 0.5 to 0.8
    // (WeitereQuellen.putCallLevel) lies between 75 and 25, i.e. from greed to fear; below 0.5 (carefree) is extreme
    // greed, from 0.8 (cautious) extreme fear, each continued as a straight line. Without an equity value the total ratio applies.
    fun putCallBarometer(p: WeitereQuellen.PutCall): Barometer? {
        val r = p.aktien ?: p.gesamt ?: return null
        val wert = (Math.round((25.0 + (0.8 - r) / 0.3 * 50.0) * 1e6) / 1e6).coerceIn(0.0, 100.0)
        return Barometer(wert, levelOf(wert), teile = listOf(Teil("putcall", r, levelOf(wert))), stand = p.tag * 86_400_000L)
    }

    // Limits of the VIX for classification (as in the early warning sign): under 20 calm, from 30 panic. The rank in the last
    // year alone calls a VIX of 23 after a calm year „extreme Angst“ (extreme fear); fear only exists from 20, extreme fear from 30.
    const val VIX_RUHIG = 20.0
    const val VIX_PANIK = 30.0

    // Level of the volatility barometer: rank in the last year, but below VIX 20 at most neutral and below VIX 30 at most fear.
    fun vixLevel(rang: Double, vix: Double): Stufe {
        val s = levelOf(rang)
        return when {
            vix < VIX_RUHIG && (s == Stufe.EXTREME_ANGST || s == Stufe.ANGST) -> Stufe.NEUTRAL
            vix < VIX_PANIK && s == Stufe.EXTREME_ANGST -> Stufe.ANGST
            else -> s
        }
    }

    // Volatility barometer (since 5.93) from the VIX closing prices (oldest first): 100 * share of the days of the last 260
    // (at most) on which the VIX was at least as high as now. A low VIX gives much greed. Null with under 100 prices.
    fun vixBarometer(kurse: List<Pair<Long, Double>>): Barometer? {
        if (kurse.size < 100) return null
        fun rankUpTo(i: Int) = kurse.subList(maxOf(0, i - 259), i + 1).let { f -> 100.0 * f.count { it.second >= kurse[i].second } / f.size }
        val n = kurse.size
        val wert = rankUpTo(n - 1)
        val einstufung = vixLevel(wert, kurse.last().second)
        return Barometer(
            wert, einstufung, vortag = rankUpTo(n - 2), woche = rankUpTo(n - 6), monat = rankUpTo(n - 22), jahr = if (n > 252) rankUpTo(n - 253) else null,
            verlauf = (maxOf(99, n - 250) until n).map { kurse[it].first to rankUpTo(it) },
            teile = listOf(Teil("vix", kurse.last().second, einstufung)), stand = kurse.last().first,
        )
    }

    // Safe havens (since 5.93): return of the stock index minus return of government bonds over 20 trading days, in percentage points
    // (as in the CNN index). Both series oldest first, (time in ms, closing price). Only days on which both have a price
    // count (day = floorDiv(t, 86_400_000)). Value = 100 * share of the days of the last 260 (at most) on which the difference
    // was smaller than or equal to today's. If stocks are far ahead, that is much greed. Null with under 120 common days.
    fun safeHavenBarometer(aktien: List<Pair<Long, Double>>, anleihen: List<Pair<Long, Double>>): Barometer? {
        val tag = { t: Long -> Math.floorDiv(t, 86_400_000L) }
        val an = anleihen.filter { it.second > 0 }.associate { tag(it.first) to it.second }
        val gem = aktien.filter { it.second > 0 }.mapNotNull { (t, k) -> an[tag(t)]?.let { Triple(t, k, it) } }
            .sortedBy { it.first }.distinctBy { tag(it.first) }
        if (gem.size < 120) return null
        val d = (20 until gem.size).map { i ->
            (gem[i].second / gem[i - 20].second - 1) * 100 - (gem[i].third / gem[i - 20].third - 1) * 100
        }
        fun rankUpTo(j: Int) = d.subList(maxOf(0, j - 259), j + 1).let { f -> 100.0 * f.count { it <= d[j] } / f.size }
        val n = d.size
        val wert = rankUpTo(n - 1)
        return Barometer(
            wert, levelOf(wert), vortag = rankUpTo(n - 2), woche = rankUpTo(n - 6), monat = rankUpTo(n - 22), jahr = if (n > 252) rankUpTo(n - 253) else null,
            verlauf = (maxOf(0, n - 250) until n).map { gem[it + 20].first to rankUpTo(it) },
            teile = listOf(Teil("sicher", d.last(), levelOf(wert))), stand = gem.last().first,
        )
    }

    // Share of bulls among bulls and bears, 0 to 100.
    data class AaiiBarometer(val barometer: Barometer, val woche: Fruehwarnung.Umfrage)

    // wochen: newest first.
    fun aaiiBarometer(wochen: List<Fruehwarnung.Umfrage>): AaiiBarometer? {
        fun shareOf(u: Fruehwarnung.Umfrage) = (u.bullisch + u.baerisch).takeIf { it > 0 }?.let { 100.0 * u.bullisch / it }
        val neu = wochen.firstOrNull() ?: return null
        val wert = shareOf(neu) ?: return null
        return AaiiBarometer(
            Barometer(wert, levelOf(wert), vortag = wochen.getOrNull(1)?.let(::shareOf), monat = wochen.getOrNull(4)?.let(::shareOf),
                verlauf = wochen.mapNotNull { u -> shareOf(u)?.let { u.zeit to it } }.reversed(), stand = neu.zeit),
            neu,
        )
    }

    // From German subreddits. Null with fewer than mindestens posts with a direction.
    fun postsBarometer(s: RedditAuswertung.Stimmung, jetzt: Long, mindestens: Int = 5): Barometer? {
        if (s.mitRichtung < mindestens) return null
        val wert = 100.0 * s.steigend / s.mitRichtung
        return Barometer(wert, levelOf(wert), stand = jetzt)
    }

    // Worries on Wikipedia (since 5.92): daily views of the English articles on recession and stock market crash as a
    // freely usable substitute for search trends. If they are read more than usual during the year, the worry is great.
    val SORGEN_ARTIKEL = listOf("Recession", "Stock_market_crash")

    // Barometer from the views (per article oldest first, last entry on day letzterTag in milliseconds):
    // 100 minus the rank of the seven-day average in the whole period (see Blasen.rang), i.e. 0 at as much worry as
    // never before. History of the last 120 days. Null with fewer than 60 common days.
    fun worriesOf(reihen: List<List<Int>>, letzterTag: Long): Barometer? {
        val gut = reihen.filter { it.size >= 60 }
        if (gut.isEmpty()) return null
        val n = gut.minOf { it.size }
        val summe = (0 until n).map { i -> gut.sumOf { r -> r[r.size - n + i] } }
        fun rankUpTo(ende: Int): Double? = Blasen.rankOf(summe.subList(0, ende + 1))?.let { 100 - it }
        val wert = rankUpTo(n - 1) ?: return null
        val tag = 86_400_000L
        val verlauf = (maxOf(59, n - 120) until n).mapNotNull { i -> rankUpTo(i)?.let { (letzterTag - (n - 1 - i) * tag) to it } }
        return Barometer(
            wert, levelOf(wert), vortag = rankUpTo(n - 2), woche = if (n > 66) rankUpTo(n - 8) else null,
            monat = if (n > 89) rankUpTo(n - 31) else null, verlauf = verlauf, stand = letzterTag,
        )
    }
}
