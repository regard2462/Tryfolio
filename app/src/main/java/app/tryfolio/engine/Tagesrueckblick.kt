package app.tryfolio.engine

import app.tryfolio.market.Rss
import app.tryfolio.market.Wichtig
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

// Daily review in the evening of each trading day: market, important news and movements in the portfolio, for larger
// movements with the probable cause. woche summarises the reviews of a week.
// The cause is a guess: the best-rated headline of the day that names the security (rating as
// in Wichtig). Without a matching headline it counts whether the security moved with its market.
object Tagesrueckblick {

    // A market of the review: key from MAERKTE and daily change in percent.
    @Serializable
    data class Markt(@SerialName("schluessel") val schluessel: String, @SerialName("aenderung") val aenderung: Double)

    @Serializable
    data class Nachricht(@SerialName("titel") val titel: String, @SerialName("quelle") val quelle: String, @SerialName("link") val link: String, @SerialName("zeit") val zeit: Long)

    // A movement in the portfolio: percent and euros of the day, the presumed news item or the market the security moved with.
    @Serializable
    data class Bewegung(
        @SerialName("symbol") val symbol: String,
        @SerialName("name") val name: String,
        @SerialName("prozent") val prozent: Double,
        @SerialName("betrag") val betrag: Double,
        @SerialName("grund") val grund: Nachricht? = null,
        @SerialName("markt") val markt: String? = null,
        @SerialName("marktAenderung") val marktAenderung: Double? = null,
        // 0.88: multiple of the usual daily volatility (BewegungsDeutung.sigma) and kind of the explaining news item
        // (BewegungsDeutung.Art); both are missing in older states and with too little data.
        @SerialName("sigma") val sigma: Double? = null,
        @SerialName("art") val art: String? = null,
    )

    // A security outside the portfolio (large stock in the market, watchlist): daily change and presumed reason.
    @Serializable
    data class Spitze(@SerialName("symbol") val symbol: String, @SerialName("name") val name: String, @SerialName("prozent") val prozent: Double, @SerialName("grund") val grund: Nachricht? = null)

    @Serializable
    data class Rueckblick(
        // Day (days since 1970, local time).
        @SerialName("tag") val tag: Long,
        @SerialName("erstellt") val erstellt: Long,
        @SerialName("markt") val markt: List<Markt> = emptyList(),
        @SerialName("depotWert") val depotWert: Double = 0.0,
        @SerialName("depotAenderung") val depotAenderung: Double = 0.0,
        @SerialName("depotProzent") val depotProzent: Double? = null,
        @SerialName("bewegungen") val bewegungen: List<Bewegung> = emptyList(),
        @SerialName("nachrichten") val nachrichten: List<Nachricht> = emptyList(),
        // Created by hand before the US market close; the numbers may still change.
        @SerialName("vorlaeufig") val vorlaeufig: Boolean = false,
        // Sectors of the day (key: ticker of the ETF from Branchentrends.BRANCHEN), strongest first.
        @SerialName("branchen") val branchen: List<Markt> = emptyList(),
        // Biggest winners and losers among the large stocks.
        @SerialName("gewinner") val gewinner: List<Spitze> = emptyList(),
        @SerialName("verlierer") val verlierer: List<Spitze> = emptyList(),
        // Strongest movements of the watchlist without securities in the portfolio.
        @SerialName("merkliste") val merkliste: List<Spitze> = emptyList(),
        // Created afterwards from transactions and historical daily prices (day in the past, never generated in the evening).
        @SerialName("nachtraeglich") val nachtraeglich: Boolean = false,
    )

    @Serializable
    data class Archiv(@SerialName("tage") val tage: List<Rueckblick> = emptyList())

    // A security in the portfolio for the review: value and change today in euros, search terms for headlines.
    data class Position(val symbol: String, val name: String, val wert: Double, val aenderung: Double, val begriffe: List<String>, val kursZeit: Long = 0L) {
        val prozent: Double get() = (wert - aenderung).let { basis -> if (basis > 0) aenderung / basis * 100 else 0.0 }
    }

    // The markets of the review: key, name, ticker at Yahoo.
    val MAERKTE = listOf(
        Triple("DAX", "DAX", "^GDAXI"),
        Triple("ESTX50", "Euro Stoxx 50", "^STOXX50E"),
        // MSCI World via the ETF on the US exchange, the index itself cannot be fetched reliably from Yahoo.
        Triple("WORLD", "MSCI World", "URTH"),
        Triple("SP500", "S&P 500", "^GSPC"),
        Triple("NDX", "Nasdaq 100", "^NDX"),
        Triple("NIKKEI", "Nikkei 225", "^N225"),
        Triple("BTC", "Bitcoin", "BTC-EUR"),
        Triple("GOLD", "Gold", "GC=F"),
    )

    fun marketName(schluessel: String): String = MAERKTE.firstOrNull { it.first == schluessel }?.second ?: schluessel

    // Benchmark for the portfolio: the MSCI World, otherwise the S&P 500, otherwise the first market.
    fun leadMarket(markt: List<Markt>): Markt? =
        markt.firstOrNull { it.schluessel == "WORLD" } ?: markt.firstOrNull { it.schluessel == "SP500" } ?: markt.firstOrNull()

    // At most this many winners, losers and securities of the watchlist.
    const val SPITZEN = 3

    // The watchlist only counts from one percent.
    const val MIN_MERKLISTE = 1.0

    // Biggest winners (hoch) or losers among werte.
    fun topDailyMovers(werte: List<Spitze>, hoch: Boolean): List<Spitze> =
        werte.filter { if (hoch) it.prozent >= MIN_PROZENT else it.prozent <= -MIN_PROZENT }
            .sortedBy { if (hoch) -it.prozent else it.prozent }.take(SPITZEN)

    // Strongest movements of the watchlist, without securities that are already in the portfolio.
    fun watchlistSelection(werte: List<Spitze>, imDepot: Set<String>): List<Spitze> =
        werte.filter { it.symbol !in imDepot && abs(it.prozent) >= MIN_MERKLISTE }.sortedByDescending { abs(it.prozent) }.take(SPITZEN)

    // Reviews stay stored this long (a good year).
    const val AUFBEWAHREN_TAGE = 400

    // From this time (local time, minutes since midnight) the review is due, after the US market close.
    const val AB_MINUTE = 22 * 60 + 10

    // Until this time in the morning the previous day's review is caught up.
    const val NACHHOLEN_BIS_MINUTE = 8 * 60

    // Times before this minute count as morning: the review then summarises the previous trading day.
    const val MORGENS_BIS_MINUTE = 12 * 60

    // Selectable times (minutes since midnight, local time); default AB_MINUTE.
    val UHRZEITEN = listOf(7 * 60, 8 * 60, 18 * 60, 19 * 60, 20 * 60, 21 * 60, AB_MINUTE, 23 * 60)

    fun isMorning(ab: Int): Boolean = ab < MORGENS_BIS_MINUTE

    // Time as "22:10" (padStart instead of String.format, which does not exist on iOS).
    fun formatMinuteOfDay(minute: Int): String =
        (minute / 60).toString().padStart(2, '0') + ":" + (minute % 60).toString().padStart(2, '0')

    // At most this many movements and news items per day.
    const val BEWEGUNGEN = 5
    const val NACHRICHTEN = 6

    // Smaller movements (percent) do not count.
    const val MIN_PROZENT = 0.5

    private fun nextUkWorkday(d: LocalDate) = d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY

    // Day for which a review is now due; otherwise null. Evenings: weekday from the time on, the previous day until
    // NACHHOLEN_BIS_MINUTE. Mornings: the previous day from the time on. With a final review the day is done.
    // A provisional review created at the chosen time before the maerkte close is replaced after their close by
    // the final one; one created by hand before that already at the time.
    fun dueOnes(jetzt: Long, archiv: Archiv, zone: ZoneId = ZoneId.systemDefault(), ab: Int = AB_MINUTE, maerkte: Collection<String> = emptyList()): Long? {
        val z = Instant.ofEpochMilli(jetzt).atZone(zone)
        val minute = z.hour * 60 + z.minute
        val d = when {
            isMorning(ab) -> if (minute >= ab) z.toLocalDate().minusDays(1) else return null
            minute >= ab -> z.toLocalDate()
            minute < NACHHOLEN_BIS_MINUTE -> z.toLocalDate().minusDays(1)
            else -> return null
        }
        if (!nextUkWorkday(d)) return null
        val tag = d.toEpochDay()
        val vorhanden = archiv.tage.firstOrNull { it.tag == tag } ?: return tag
        if (!vorhanden.vorlaeufig) return null
        if (vorhanden.erstellt < scheduledTime(tag, ab, zone)) return tag
        return tag.takeIf { jetzt >= provisionalUntil(tag, maerkte) }
    }

    // Point in time (ms) at which the review for tag is due with the chosen time: evenings on the day itself, mornings on the following day.
    fun scheduledTime(tag: Long, ab: Int = AB_MINUTE, zone: ZoneId = ZoneId.systemDefault()): Long {
        val d = LocalDate.ofEpochDay(if (isMorning(ab)) tag + 1 else tag)
        return d.atTime(ab / 60, ab % 60).atZone(zone).toInstant().toEpochMilli()
    }

    // End of trading on the day (ms) at the exchange the market belongs to, with five minutes of after-run for closing prices;
    // null for markets without a fixed close (Bitcoin, gold).
    fun marketCloseTime(tag: Long, markt: String): Long? {
        val d = LocalDate.ofEpochDay(tag)
        val (zeit, zone) = when (markt) {
            "SP500", "NDX", "WORLD" -> java.time.LocalTime.of(16, 0) to ZoneId.of("America/New_York")
            "DAX", "ESTX50" -> java.time.LocalTime.of(17, 30) to ZoneId.of("Europe/Berlin")
            "NIKKEI" -> java.time.LocalTime.of(15, 30) to ZoneId.of("Asia/Tokyo")
            else -> return null
        }
        return d.atTime(zeit).atZone(zone).toInstant().toEpochMilli() + 5 * 60_000L
    }

    // Until when a review for tag is provisional: close of the last of the maerkte; 0 without a fixed close.
    fun provisionalUntil(tag: Long, maerkte: Collection<String>): Long = maerkte.mapNotNull { marketCloseTime(tag, it) }.maxOrNull() ?: 0L

    // If a scheduled review for tag is created at the time jetzt before the markets close, it is provisional.
    fun shouldScheduleProvisional(jetzt: Long, tag: Long, maerkte: Collection<String>): Boolean = jetzt < provisionalUntil(tag, maerkte)

    // Markets of the positions; without positions the US market counts (S&P 500 and Nasdaq are in the review).
    fun marketsOfPositions(symbole: List<String>): List<String> = symbole.map { marketFor(it) }.distinct().ifEmpty { listOf("SP500") }

    // Does a review created by hand now count as provisional for today? In the mornings always, the final one is created the next morning.
    fun isProvisional(jetzt: Long, ab: Int = AB_MINUTE, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (isMorning(ab)) return true
        val z = Instant.ofEpochMilli(jetzt).atZone(zone)
        return z.hour * 60 + z.minute < ab
    }

    // Next point in time (ms) after jetzt at which it is from the set time and a review becomes due (evenings the day, mornings the previous day is a weekday).
    fun nextReviewRun(jetzt: Long, ab: Int = AB_MINUTE, zone: ZoneId = ZoneId.systemDefault()): Long {
        val heute = Instant.ofEpochMilli(jetzt).atZone(zone).toLocalDate()
        for (i in 0L..9L) {
            val tag = heute.plusDays(i)
            val gilt = if (isMorning(ab)) nextUkWorkday(tag.minusDays(1)) else nextUkWorkday(tag)
            if (!gilt) continue
            val ms = tag.atTime(ab / 60, ab % 60).atZone(zone).toInstant().toEpochMilli()
            if (ms > jetzt) return ms
        }
        return jetzt + 24 * 3_600_000L
    }

    // Start of a day's news window: the previous evening from 22:00 (reports after the US close count too).
    fun reviewWindowStart(tag: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        LocalDate.ofEpochDay(tag).atStartOfDay(zone).toInstant().toEpochMilli() - 2 * 3_600_000L

    // The market a security mainly moves with: US securities with the S&P 500, German ones with the DAX, crypto with Bitcoin.
    fun marketFor(symbol: String): String {
        val s = symbol.uppercase()
        return when {
            s.endsWith("-EUR") || s.endsWith("-USD") -> "BTC"
            s.endsWith(".T") -> "NIKKEI"
            s.endsWith(".DE") || s.endsWith(".F") || s.endsWith(".SG") || s.endsWith(".MU") || s.endsWith(".BE") || s.endsWith(".DU") || s.endsWith(".HM") -> "DAX"
            '.' in s -> "ESTX50"
            else -> "SP500"
        }
    }

    // Review for tag. nachrichten: headlines of the feeds; eigene: headlines per ticker (news on the
    // security); both are limited to the day's window.
    fun buildOverview(
        tag: Long,
        jetzt: Long,
        markt: List<Markt>,
        positionen: List<Position>,
        nachrichten: List<Rss.Eintrag>,
        eigene: Map<String, List<Rss.Eintrag>> = emptyMap(),
        vorlaeufig: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
        branchen: List<Markt> = emptyList(),
        // Daily change of the large stocks in the market (without reason).
        marktwerte: List<Spitze> = emptyList(),
        // Daily change of the securities on the watchlist (without reason).
        merkliste: List<Spitze> = emptyList(),
        // Important news only in English (Settings.wichtigNurEnglisch)
        nurEnglisch: Boolean = false,
        // Daily change of the portfolio (amount, percent) as the home page calculates it (Valuation.dayChange/dayChangePct); without it
        // the review calculates from the prices of the positions. Both numbers are then the same (round 13, 2562).
        depotVorgabe: Pair<Double, Double>? = null,
        // Multiple of the usual daily volatility per security (symbol), see BewegungsDeutung
        sigmen: Map<String, Double> = emptyMap(),
    ): Rueckblick {
        val von = reviewWindowStart(tag, zone)
        val bis = LocalDate.ofEpochDay(tag + 1).atStartOfDay(zone).toInstant().toEpochMilli() + NACHHOLEN_BIS_MINUTE * 60_000L
        val imFenster = { e: Rss.Eintrag -> e.zeit in von..minOf(bis, jetzt) }
        val tagesNachrichten = nachrichten.filter(imFenster)
        val alleBegriffe = positionen.flatMap { it.begriffe }.distinct()

        // Important news as on the news page: per story the strongest, the categories alternating
        val wichtig = WichtigThemen.topicsOf(tagesNachrichten, alleBegriffe, nurEnglisch)
            .take(NACHRICHTEN)
            .map { messageFor(it.kopf) }

        val wert = positionen.sumOf { it.wert }
        val aenderung = positionen.sumOf { it.aenderung }
        val basis = wert - aenderung
        val maerkte = markt.associate { it.schluessel to it.aenderung }

        val bewegungen = positionen.filter { abs(it.prozent) >= MIN_PROZENT && it.wert > 0 &&
                    // For provisional (created now) only a price that is still current counts (freshness rule)
                    (!vorlaeufig || it.kursZeit <= 0L || BewegungenStand.currentOne(it.kursZeit, jetzt)) }
            .sortedByDescending { abs(it.aenderung) }
            .take(BEWEGUNGEN)
            .map { p ->
                val kandidaten = tagesNachrichten.filter { e -> p.begriffe.any { b -> Wichtig.isWordMatch(e.titel, b) } }
                    .map { it to false } + eigene[p.symbol].orEmpty().filter(imFenster).map { it to true }
                val grund = groundFor(kandidaten, p.begriffe)
                val m = marketFor(p.symbol)
                val ma = maerkte[m]
                // Without a news item it counts whether the security moved in the same direction as its market.
                val mitMarkt = grund == null && ma != null && ma * p.prozent > 0 && abs(p.prozent) <= abs(ma) * 3 + 1
                Bewegung(p.symbol, p.name, p.prozent, p.aenderung, grund?.let { messageFor(it) }, if (mitMarkt) m else null, if (mitMarkt) ma else null,
                    sigma = sigmen[p.symbol], art = grund?.let { BewegungsDeutung.kindFor(it.titel)?.name })
            }

        // Securities outside the portfolio: the reason as for the movements, without the comparison with the market
        val mitGrund = { sp: Spitze ->
            val begriffe = Wichtig.portfolioSearchTerms(listOf(sp.name), listOf(sp.symbol))
            val kandidaten = tagesNachrichten.filter { e -> begriffe.any { b -> Wichtig.isWordMatch(e.titel, b) } }
                .map { it to false } + eigene[sp.symbol].orEmpty().filter(imFenster).map { it to true }
            sp.copy(grund = groundFor(kandidaten, begriffe)?.let { messageFor(it) })
        }
        val imDepot = positionen.map { it.symbol }.toSet()

        return Rueckblick(
            tag = tag, erstellt = jetzt, markt = markt,
            depotWert = wert, depotAenderung = depotVorgabe?.first ?: aenderung,
            depotProzent = depotVorgabe?.second ?: if (basis > 0) aenderung / basis * 100 else null,
            bewegungen = bewegungen, nachrichten = wichtig, vorlaeufig = vorlaeufig,
            branchen = branchen.sortedByDescending { it.aenderung },
            gewinner = topDailyMovers(marktwerte, hoch = true).map(mitGrund),
            verlierer = topDailyMovers(marktwerte, hoch = false).map(mitGrund),
            merkliste = watchlistSelection(merkliste, imDepot).map(mitGrund),
        )
    }

    // The best-rated headline; news on the security itself take precedence at equal score.
    private fun groundFor(kandidaten: List<Pair<Rss.Eintrag, Boolean>>, begriffe: List<String>): Rss.Eintrag? {
        val bewertet = kandidaten.distinctBy { it.first.titel.lowercase() }
            .filter { Wichtig.isExcludedTerm(it.first) == null }
            .map { (e, eigen) -> Triple(e, eigen, Wichtig.assess(e, begriffe).punkte) }
        val beste = bewertet.maxWithOrNull(compareBy<Triple<Rss.Eintrag, Boolean, Int>> { it.third }.thenBy { it.second }.thenBy { it.first.zeit })
            ?: return null
        // Without a recognised event only a news item on the security itself
        return beste.first.takeIf { beste.third > 0 || beste.second }
    }

    private fun messageFor(e: Rss.Eintrag) = Nachricht(e.titel, e.herausgeber.ifBlank { e.quelle }, e.link, e.zeit)

    // Enter review: replaces an existing one of the same day, old days are dropped; newest first.
    fun enterInto(a: Archiv, r: Rueckblick): Archiv {
        val alle = a.tage.filter { it.tag != r.tag } + r
        // Measured from the newest day, so that an old day created afterwards does not displace the newer ones
        val neuester = alle.maxOf { it.tag }
        return Archiv(alle.filter { it.tag > neuester - AUFBEWAHREN_TAGE }.sortedByDescending { it.tag })
    }

    // Review for the past

    // A security in the holdings of a past day (today's units, like Yahoo's prices after splits).
    data class Bestand(val symbol: String, val name: String, val stueck: Double)

    // Close of a day and the one before. amTag: the security traded on that day (otherwise holiday or gap).
    data class Tagesschluss(val schluss: Double, val davor: Double?, val amTag: Boolean) {
        val prozent: Double? get() = if (amTag && davor != null && davor > 0) (schluss / davor - 1) * 100 else null
    }

    // Day (days since 1970) of a daily candle. Yahoo stamps it with the exchange's open: for Europe, America and
    // Asia the UTC day is correct, but the session of ASX and NZX starts in summer time already the evening before (from 20:00
    // UTC there is otherwise no open) and counts to the following day.
    fun candleDay(t: Long): Long = Math.floorDiv(t + 4L * 3_600_000L, 86_400_000L)

    // The last close before the day may be at most this old, otherwise the security counts as not listed (days).
    const val MAX_LUECKE_TAGE = 10

    fun closingTimeOn(kerzen: List<app.tryfolio.data.Candle>, tag: Long): Tagesschluss? {
        val gueltig = kerzen.filter { it.close.isFinite() && it.close > 0 }
        val i = gueltig.indexOfLast { candleDay(it.t) <= tag }
        if (i < 0) return null
        val d = candleDay(gueltig[i].t)
        if (tag - d > MAX_LUECKE_TAGE) return null
        return if (d == tag) Tagesschluss(gueltig[i].close, gueltig.getOrNull(i - 1)?.close, true)
        else Tagesschluss(gueltig[i].close, null, false)
    }

    // Securities in the portfolio at the end of tag, from the transactions (derivatives and securities without price do not count).
    // splits: stock splits of adopted portfolios, see Trading.holdingsAt.
    fun holdingsOnDay(konto: app.tryfolio.data.Account, tag: Long, zone: ZoneId = ZoneId.systemDefault(), splits: Map<String, List<Splits.Split>> = emptyMap()): List<Bestand> {
        val ende = startOf(tag + 1, zone) - 1
        return Trading.holdingsAt(konto, ende, splits).values
            .filter { it.derivative == null && it.symbol.isNotBlank() && !it.symbol.startsWith(TradeRepublicImport.OHNE_KURS) }
            .groupBy { it.symbol }
            .map { (sym, l) -> Bestand(sym, l.first().name.ifBlank { sym }, l.sumOf { it.qty }) }
            .sortedBy { it.symbol }
    }

    // Yahoo range that reaches from tag to now; null if the day is more than ten years back.
    fun fetchRange(tag: Long, jetzt: Long): String? {
        val alter = dayOf(jetzt) - tag + MAX_LUECKE_TAGE
        return when {
            alter <= 30 -> "1mo"
            alter <= 90 -> "3mo"
            alter <= 180 -> "6mo"
            alter <= 365 -> "1y"
            alter <= 730 -> "2y"
            alter <= 1825 -> "5y"
            alter <= 3650 -> "10y"
            else -> null
        }
    }

    // Review for a past day: holdings from the transactions, daily changes from daily prices.
    // kurse: per symbol of the holdings (EUR); marktKurse: per Yahoo ticker of the markets and sectors (only percentages count).
    // Null if neither market nor portfolio has prices for the day.
    fun reviewForPastDay(
        tag: Long,
        jetzt: Long,
        bestand: List<Bestand>,
        kurse: Map<String, List<app.tryfolio.data.Candle>>,
        marktKurse: Map<String, List<app.tryfolio.data.Candle>>,
        nachrichten: List<Rss.Eintrag> = emptyList(),
        zone: ZoneId = ZoneId.systemDefault(),
        nurEnglisch: Boolean = false,
    ): Rueckblick? {
        val markt = MAERKTE.mapNotNull { (k, _, sym) -> marktKurse[sym]?.let { closingTimeOn(it, tag) }?.prozent?.let { Markt(k, it) } }
        val branchen = Branchentrends.BRANCHEN.mapNotNull { b -> marktKurse[b.symbol]?.let { closingTimeOn(it, tag) }?.prozent?.let { Markt(b.symbol, it) } }
        val positionen = bestand.mapNotNull { b ->
            val s = kurse[b.symbol]?.let { closingTimeOn(it, tag) } ?: return@mapNotNull null
            val aenderung = if (s.amTag && s.davor != null) b.stueck * (s.schluss - s.davor) else 0.0
            Position(b.symbol, b.name, b.stueck * s.schluss, aenderung, Wichtig.portfolioSearchTerms(listOf(b.name), listOf(b.symbol)))
        }
        if (markt.isEmpty() && positionen.isEmpty()) return null
        return buildOverview(tag, jetzt, markt, positionen, nachrichten, zone = zone, branchen = branchen, nurEnglisch = nurEnglisch).copy(nachtraeglich = true)
    }

    // Week

    data class Woche(
        // Monday of the week (days since 1970).
        val montag: Long,
        // Reviews of the week, newest first.
        val tage: List<Rueckblick>,
        val depotAenderung: Double,
        val depotProzent: Double?,
        // Weekly change per market in percent (days chained).
        val markt: List<Markt>,
        // Biggest movements of the week: euros and chained percent per security.
        val bewegungen: List<Bewegung>,
        val nachrichten: List<Nachricht>,
        // Sectors in the week (days chained), strongest first.
        val branchen: List<Markt> = emptyList(),
    ) {
        val freitag: Long get() = montag + 4
    }

    fun mondayOf(tag: Long): Long = tag - (LocalDate.ofEpochDay(tag).dayOfWeek.value - 1)

    // All weeks of the archive, newest first.
    fun groupByWeek(a: Archiv): List<Woche> = a.tage.groupBy { mondayOf(it.tag) }.entries.sortedByDescending { it.key }.map { (m, t) -> weekOf(m, t) }

    fun weekOf(montag: Long, tage: List<Rueckblick>): Woche {
        val sortiert = tage.sortedByDescending { it.tag }
        val chrono = sortiert.reversed()
        val prozent = chrono.mapNotNull { it.depotProzent }
        val markt = MAERKTE.mapNotNull { (k, _, _) ->
            val werte = chrono.mapNotNull { r -> r.markt.firstOrNull { it.schluessel == k }?.aenderung }
            if (werte.isEmpty()) null else Markt(k, (werte.fold(1.0) { acc, v -> acc * (1 + v / 100) } - 1) * 100)
        }
        val bewegungen = chrono.flatMap { it.bewegungen }.groupBy { it.symbol }.map { (s, l) ->
            val p = (l.fold(1.0) { acc, b -> acc * (1 + b.prozent / 100) } - 1) * 100
            // The news item of the day with the largest movement of this security
            val staerkste = l.maxBy { abs(it.betrag) }
            Bewegung(s, l.last().name, p, l.sumOf { it.betrag }, staerkste.grund, staerkste.markt, staerkste.marktAenderung)
        }.sortedByDescending { abs(it.betrag) }.take(BEWEGUNGEN)
        val nachrichten = sortiert.flatMap { it.nachrichten.take(2) }.distinctBy { it.titel.lowercase() }.take(8).sortedByDescending { it.zeit }
        val branchen = chrono.flatMap { it.branchen }.groupBy { it.schluessel }
            .map { (k, l) -> Markt(k, (l.fold(1.0) { acc, b -> acc * (1 + b.aenderung / 100) } - 1) * 100) }
            .sortedByDescending { it.aenderung }
        return Woche(
            montag = montag, tage = sortiert, depotAenderung = chrono.sumOf { it.depotAenderung },
            depotProzent = if (prozent.isEmpty()) null else (prozent.fold(1.0) { acc, v -> acc * (1 + v / 100) } - 1) * 100,
            markt = markt, bewegungen = bewegungen, nachrichten = nachrichten, branchen = branchen,
        )
    }

    // true on the last trading day of the week (Friday); then the weekly review comes with the daily review.
    fun isFriday(tag: Long): Boolean = LocalDate.ofEpochDay(tag).dayOfWeek == DayOfWeek.FRIDAY

    // Day number of a point in time in local time.
    fun dayOf(ms: Long, zone: ZoneId = ZoneId.systemDefault()): Long = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay()

    // Midnight of a day in milliseconds (local time), for displaying the date.
    fun startOf(tag: Long, zone: ZoneId = ZoneId.systemDefault()): Long = LocalDate.ofEpochDay(tag).atStartOfDay(zone).toInstant().toEpochMilli()
}
