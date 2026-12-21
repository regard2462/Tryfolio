package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

// More sources: data whose terms permit fetching for one's own,
// non-commercial use on the device. CBOE put/call ratio, Drewry container freight rates,
// weekly figures of the US railroads (AAR), worldwide semiconductor sales (WSTS), with your own token the financial disclosures of
// US federal judges (CourtListener) and with your own app password the search on Bluesky. Addresses and readers are here,
// the fetches in market/WeitereAbrufe.kt. None of this ships with the app and nothing is stored permanently.
object WeitereQuellen {

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.numberFrom(k: String): Long? = (this[k] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    // Text of an HTML page without scripts, styles and tags, whitespace collapsed.
    fun textFromHtml(html: String): String =
        html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ").replace(Regex("<[^>]+>"), " ")
            .let { app.tryfolio.market.InsiderQuellen.entitiesOf(it) }
            .replace(' ', ' ').replace(Regex("\\s+"), " ").trim()

    private fun readInteger(s: String): Long? = s.replace(",", "").trim().toLongOrNull()

    // ------------------------------------------------------------ CBOE put/call

    // Daily statistics of the CBOE options exchange as JSON. The terms allow loading a copy for personal, non-
    // commercial use, but not collecting it in a data set: therefore only the last day and
    // only in memory.
    fun cboeUrl(tag: LocalDate) = "https://cdn.cboe.com/data/us/options/market_statistics/daily/${tag}_daily_options"
    const val CBOE_SEITE = "https://www.cboe.com/us/options/market_statistics/daily/"

    // Easter Sunday by the Gregorian Easter formula (Meeus/Jones/Butcher).
    fun easterSunday(jahr: Int): LocalDate {
        val a = jahr % 19
        val b = jahr / 100
        val c = jahr % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val monat = (h + l - 7 * m + 114) / 31
        val tag = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(jahr, monat, tag)
    }

    // Holidays of the US exchanges: on a Saturday, the Friday before is off, on a Sunday the Monday after (New Year on a Saturday
    // gets no substitute day).
    fun usHoliday(d: LocalDate): Boolean {
        val j = d.year
        fun nthOf(monat: Month, n: Int, tag: DayOfWeek) = LocalDate.of(j, monat, 1).with(TemporalAdjusters.dayOfWeekInMonth(n, tag))
        fun asFixed(m: Month, t: Int, ersatzFreitag: Boolean = true): LocalDate {
            val x = LocalDate.of(j, m, t)
            return when (x.dayOfWeek) {
                DayOfWeek.SATURDAY -> if (ersatzFreitag) x.minusDays(1) else x
                DayOfWeek.SUNDAY -> x.plusDays(1)
                else -> x
            }
        }
        val tage = buildList {
            add(asFixed(Month.JANUARY, 1, ersatzFreitag = false))
            add(nthOf(Month.JANUARY, 3, DayOfWeek.MONDAY))
            add(nthOf(Month.FEBRUARY, 3, DayOfWeek.MONDAY))
            add(easterSunday(j).minusDays(2))
            add(LocalDate.of(j, Month.MAY, 31).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
            if (j >= 2022) add(asFixed(Month.JUNE, 19))
            add(asFixed(Month.JULY, 4))
            add(nthOf(Month.SEPTEMBER, 1, DayOfWeek.MONDAY))
            add(nthOf(Month.NOVEMBER, 4, DayOfWeek.THURSDAY))
            add(asFixed(Month.DECEMBER, 25))
        }
        return d in tage
    }

    fun isUsTradingDay(d: LocalDate) = d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && !usHoliday(d)

    // Day whose statistics are certainly available: the last trading day before today, from 22:00 New York time today as well.
    // This way the app requests no day without a file (the CBOE then answers with 403).
    fun cboeDay(jetztNewYork: LocalDateTime): LocalDate {
        var d = if (jetztNewYork.hour >= 22) jetztNewYork.toLocalDate() else jetztNewYork.toLocalDate().minusDays(1)
        while (!isUsTradingDay(d)) d = d.minusDays(1)
        return d
    }

    // Ratio of traded put to call options: all options, equities only, indices only.
    data class PutCall(val tag: Long, val gesamt: Double?, val aktien: Double?, val index: Double?)

    fun parsePutCall(json: String, tag: LocalDate): PutCall? = runCatching {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: return null
        val werte = (o["ratios"] as? JsonArray).orEmpty().mapNotNull { e ->
            val x = e as? JsonObject ?: return@mapNotNull null
            val name = x.text("name")?.trim()?.uppercase() ?: return@mapNotNull null
            val v = x.text("value")?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return@mapNotNull null
            name to v
        }.toMap()
        val p = PutCall(tag.toEpochDay(), werte["TOTAL PUT/CALL RATIO"], werte["EQUITY PUT/CALL RATIO"], werte["INDEX PUT/CALL RATIO"])
        p.takeIf { it.gesamt != null || it.aktien != null }
    }.getOrNull()

    // Classification of the ratio for equity options: 0 carefree (below 0.5: far more calls than puts),
    // 1 usual, 2 cautious (from 0.8: many hedges). Over the years it mostly lay between 0.5 and 0.8.
    fun putCallLevel(aktien: Double): Int = when {
        aktien < 0.5 -> 0
        aktien >= 0.8 -> 2
        else -> 1
    }

    // ------------------------------------------------------------ Drewry World Container Index

    // Weekly value of the container index. The terms allow loading excerpts for one's own use; robots.txt
    // demands ten seconds between requests, the app asks at most every twelve hours.
    const val DREWRY_SEITE = "https://www.drewry.co.uk/supply-chain-advisors/supply-chain-expertise/world-container-index-assessed-by-drewry"

    // Dollars per 40-foot container and change from the previous week in %.
    data class Wci(val tag: Long, val dollar: Double, val woche: Double)

    private val STEIGT = listOf("increased", "rose", "grew", "climbed", "jumped", "surged", "soared", "inched up", "edged up", "went up", "rallied", "spiked", "gained")
    private val FAELLT = listOf("decreased", "fell", "dropped", "declined", "slipped", "eased", "inched down", "edged down", "went down", "plunged", "plummeted", "slumped", "tumbled", "dipped", "lost", "retreated", "softened", "slid")

    private val MONATE = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    // Day of the assessment and value from the page text („Our detailed assessment for Thursday, 22 Oct 2026 The Drewry
    // World Container Index (WCI) ... increased 2% to $4,585 per 40ft container“). Null if the layout differs.
    fun parseWci(html: String): Wci? =
        runCatching { parseRawWci(html) }.getOrNull()?.takeIf { it.dollar in 100.0..100_000.0 && kotlin.math.abs(it.woche) < 100 }

    private fun parseRawWci(html: String): Wci? {
        val t = textFromHtml(html)
        val kopf = Regex("(?i)assessment for \\w+,?\\s+(\\d{1,2})\\s+([A-Za-z]{3,9})\\.?\\s+(\\d{4})").find(t) ?: return null
        val monat = MONATE.indexOf(kopf.groupValues[2].take(3).lowercase()) + 1
        if (monat == 0) return null
        val tag = LocalDate.of(kopf.groupValues[3].toInt(), monat, kopf.groupValues[1].toInt())
        val rest = t.substring(kopf.range.last).take(800)
        val index = rest.indexOf("World Container Index", ignoreCase = true).takeIf { it >= 0 } ?: return null
        val satz = rest.substring(index).take(400)
        val verben = (STEIGT + FAELLT).joinToString("|") { it.replace(" ", "\\s+") }
        // The first figure after the name counts (the individual routes follow)
        val bewegt = Regex("(?i)($verben)\\s+(?:by\\s+)?(\\d+(?:\\.\\d+)?)\\s*%\\s+to\\s+(?:US)?\\$\\s?([\\d,]+(?:\\.\\d+)?)").find(satz)
        val gleich = Regex("(?i)(?:remained|was|stayed|held)\\s+(?:stable|unchanged|flat|steady)\\s+at\\s+(?:US)?\\$\\s?([\\d,]+(?:\\.\\d+)?)").find(satz)
        if (gleich != null && (bewegt == null || gleich.range.first < bewegt.range.first)) {
            return Wci(tag.toEpochDay(), gleich.groupValues[1].replace(",", "").toDouble(), 0.0)
        }
        if (bewegt != null) {
            val verb = bewegt.groupValues[1].lowercase().replace(Regex("\\s+"), " ")
            val pct = bewegt.groupValues[2].toDouble() * (if (verb in FAELLT) -1 else 1)
            return Wci(tag.toEpochDay(), bewegt.groupValues[3].replace(",", "").toDouble(), pct)
        }
        return null
    }

    // Traffic light by the move from the previous week: under 5 % green, from 5 % yellow, from 15 % red (strong jumps show bottlenecks
    // or collapsing demand).
    fun wciLight(woche: Double): Ampel = when {
        kotlin.math.abs(woche) >= 15 -> Ampel.ROT
        kotlin.math.abs(woche) >= 5 -> Ampel.GELB
        else -> Ampel.GRUEN
    }

    // ------------------------------------------------------------ AAR: weekly figures of the US railroads

    // Press releases of the railroad association as RSS. No terms of use, robots.txt permits the feed.
    const val AAR_FEED = "https://www.aar.org/aar_news/weekly-rail-traffic-data/feed/"
    const val AAR_SEITE = "https://www.aar.org/data-center/rail-traffic-data/"

    // Week (end as day since 1970), total units and change from the same week of the previous year in %: total, freight cars,
    // containers and trailers.
    data class Bahnwoche(val ende: Long, val einheiten: Long, val gesamt: Double, val wagen: Double?, val container: Double?)

    private fun percentOf(richtung: String, wert: String): Double? = wert.toDoubleOrNull()?.let { if (richtung.equals("down", true)) -it else it }

    private val MONATSNAMEN = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

    // Latest week from the feed; null if no item matches.
    fun parseAarRail(rss: String): Bahnwoche? = runCatching {
        Regex("(?s)<item>(.*?)</item>").findAllSparingly(rss).firstNotNullOfOrNull { item ->
            val roh = item.groupValues[1]
            val titel = Regex("(?s)<title>(.*?)</title>").find(roh)?.groupValues?.get(1).orEmpty()
            val ende = Regex("(?i)week ending (\\w+) (\\d{1,2}),? (\\d{4})").find(titel)?.let { m ->
                val monat = MONATSNAMEN.indexOf(m.groupValues[1].lowercase()) + 1
                if (monat == 0) null else LocalDate.of(m.groupValues[3].toInt(), monat, m.groupValues[2].toInt())
            } ?: return@firstNotNullOfOrNull null
            val inhalt = Regex("(?s)<content:encoded>(.*?)</content:encoded>").find(roh)?.groupValues?.get(1)
                ?: Regex("(?s)<description>(.*?)</description>").find(roh)?.groupValues?.get(1).orEmpty()
            val t = textFromHtml(inhalt.replace("<![CDATA[", "").replace("]]>", ""))
            val gesamt = Regex("(?i)total U\\.S\\. weekly rail traffic was ([\\d,]+) carloads and intermodal units,? (up|down) ([\\d.]+) percent").find(t)
                ?: return@firstNotNullOfOrNull null
            val wagen = Regex("(?i)Total carloads for the week ending [^.]*? were ([\\d,]+) carloads,? (up|down) ([\\d.]+) percent").find(t)
            val container = Regex("(?i)weekly intermodal volume was ([\\d,]+) containers and trailers,? (up|down) ([\\d.]+) percent").find(t)
            Bahnwoche(
                ende.toEpochDay(), readInteger(gesamt.groupValues[1]) ?: return@firstNotNullOfOrNull null,
                percentOf(gesamt.groupValues[2], gesamt.groupValues[3]) ?: return@firstNotNullOfOrNull null,
                wagen?.let { percentOf(it.groupValues[2], it.groupValues[3]) },
                container?.let { percentOf(it.groupValues[2], it.groupValues[3]) },
            )
        }
    }.getOrNull()

    // Like the monthly series: from 3 % less than in the same week of the previous year red, less yellow.
    fun yearOverYearLight(pct: Double): Ampel = when {
        pct <= -3 -> Ampel.ROT
        pct < 0 -> Ampel.GELB
        else -> Ampel.GRUEN
    }

    // ------------------------------------------------------------ WSTS: worldwide semiconductor sales

    // The WSTS offers the monthly figures since 1986 as a free file without registration. The address of the file changes
    // every month and is on this page.
    const val WSTS_SEITE = "https://www.wsts.org/67/Historical-Billings-Report"

    fun wstsLink(html: String): String? =
        Regex("(?i)href=\"([^\"]*WSTS-Historical-Billings-Report[^\"]*\\.xlsx)\"").find(html)?.groupValues?.get(1)
            ?.replace("&amp;", "&")
            ?.let { if (it.startsWith("http")) it else "https://www.wsts.org" + (if (it.startsWith("/")) it else "/$it") }

    // Worldwide sales in the latest month (billion dollars) and change from the same month of the previous year in %.
    data class Halbleiter(val jahr: Int, val monat: Int, val milliarden: Double, val vorjahr: Double) {
        val stand: Long get() = YearMonth.of(jahr, monat).atEndOfMonth().toEpochDay()
    }

    // Largest plausible change from the same month of the previous year in %; above that the file counts as misread
    private const val MAX_AENDERUNG = 400.0

    // Sheet „Monthly Data“: per year a row with the year number, below it regions and „Worldwide“ with January to
    // December in columns 1 to 12 (thousand dollars). Missing months are empty.
    fun semiconductorsFromSheets(blaetter: Map<String, List<List<String>>>): Halbleiter? {
        val blatt = blaetter.entries.firstOrNull { it.key.contains("Monthly", true) }?.value ?: blaetter.values.firstOrNull() ?: return null
        val welt = HashMap<Int, List<Double?>>()
        var jahr: Int? = null
        for (z in blatt) {
            val a = z.firstOrNull()?.trim().orEmpty()
            when {
                Regex("^(19|20)\\d{2}$").matches(a) -> jahr = a.toInt()
                a.equals("Worldwide", true) && jahr != null ->
                    welt[jahr!!] = (1..12).map { i -> z.getOrNull(i)?.trim()?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } }
            }
        }
        val letztesJahr = welt.keys.filter { j -> welt[j]!!.any { it != null } }.maxOrNull() ?: return null
        val monate = welt[letztesJahr]!!
        val m = monate.indexOfLast { it != null }
        val wert = monate[m] ?: return null
        val vorher = welt[letztesJahr - 1]?.getOrNull(m) ?: return null
        // Sales from April to September 2026 were 112 to 156 % above the same month of the previous year (file of September 2026). Only more than
        // fivefold or a drop of over 80 % means that the columns do not fit
        val aenderung = (wert / vorher - 1) * 100
        if (aenderung > MAX_AENDERUNG || aenderung < -80.0) return null
        return Halbleiter(letztesJahr, m + 1, wert / 1_000_000, aenderung)
    }

    // ------------------------------------------------------------ CourtListener: financial disclosures of federal judges

    // REST interface of the Free Law Project. Only with your own free token; without payment the limits are 5 requests per minute,
    // 50 per hour and 125 per day. Under US law the disclosures may only be used non-commercially.
    const val CL_API = "https://www.courtlistener.com/api/rest/v4/"
    const val CL_TOKEN_SEITE = "https://www.courtlistener.com/help/api/rest/"
    const val CL_SEITE = "https://www.courtlistener.com/financial-disclosures/"
    const val JEFS_SEITE = "https://pub.jefs.uscourts.gov/"

    // Most recently recorded disclosures with their attachments, only the fields the app needs.
    fun courtListenerDisclosuresUrl(): String = CL_API + "financial-disclosures/?order_by=-date_created&fields=" +
        listOf(
            "id", "year", "person", "investments", "investments__description", "investments__transaction_during_reporting_period",
            "investments__transaction_date", "investments__transaction_value_code", "investments__redacted",
        ).joinToString(",")

    fun courtListenerPersonUrl(id: Long) = CL_API + "people/$id/?fields=id,name_first,name_middle,name_last,name_suffix"

    fun courtListenerPersonId(url: String): Long? = Regex("/people/(\\d+)/?").find(url)?.groupValues?.get(1)?.toLongOrNull()
        ?: url.trim().toLongOrNull()

    // A reported transaction: person (ID), year of the disclosure, attachment verbatim, type (K purchase, V sale,
    // S other), day (JJJJ-MM-TT or empty) and value code of the range.
    data class RichterGeschaeft(val person: Long, val jahr: Int, val erklaerung: Long, val anlage: String, val art: String, val tag: String, val code: String)

    fun courtListenerKind(text: String): String {
        val t = text.trim().lowercase()
        return when {
            t.startsWith("buy") || t.startsWith("purchase") || t.startsWith("bought") -> "K"
            t.startsWith("sold") || t.startsWith("sale") || t.startsWith("sell") -> "V"
            else -> "S"
        }
    }

    fun parseJudgeDisclosures(json: String): List<RichterGeschaeft> = runCatching {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: return emptyList()
        (o["results"] as? JsonArray).orEmpty().flatMap { e ->
            val d = e as? JsonObject ?: return@flatMap emptyList()
            val person = courtListenerPersonId(d.text("person").orEmpty()) ?: return@flatMap emptyList()
            val jahr = d.numberFrom("year")?.toInt() ?: 0
            val id = d.numberFrom("id") ?: 0L
            (d["investments"] as? JsonArray).orEmpty().mapNotNull { a ->
                val x = a as? JsonObject ?: return@mapNotNull null
                if (x.text("redacted") == "true") return@mapNotNull null
                val geschaeft = x.text("transaction_during_reporting_period")?.trim().orEmpty()
                if (geschaeft.isEmpty() || geschaeft == "-1") return@mapNotNull null
                val anlage = x.text("description")?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                // At CourtListener the year 1750 stands for an unknown date
                val tag = x.text("transaction_date")?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) && !it.startsWith("1750") }.orEmpty()
                RichterGeschaeft(person, jahr, id, anlage, courtListenerKind(geschaeft), tag, x.text("transaction_value_code")?.trim().orEmpty())
            }
        }
    }.getOrDefault(emptyList())

    fun parseJudgeName(json: String): String? = runCatching {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: return null
        listOf("name_first", "name_middle", "name_last", "name_suffix").mapNotNull { o.text(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .joinToString(" ").takeIf { it.isNotEmpty() }
    }.getOrNull()

    // Value range of a code in dollars (from, to; to null: open upwards). Null for an unknown code.
    fun courtListenerRange(code: String): Pair<Long, Long?>? = when (code.trim().uppercase()) {
        "J" -> 1L to 15_000L
        "K" -> 15_001L to 50_000L
        "L" -> 50_001L to 100_000L
        "M" -> 100_001L to 250_000L
        "N" -> 250_001L to 500_000L
        "O" -> 500_001L to 1_000_000L
        "P1" -> 1_000_001L to 5_000_000L
        "P2" -> 5_000_001L to 25_000_000L
        "P3" -> 25_000_001L to 50_000_000L
        "P4" -> 50_000_001L to null
        else -> null
    }

    // ------------------------------------------------------------ Bluesky

    // Search on Bluesky requires signing in. For third-party apps Bluesky issues app passwords (settings,
    // privacy and security, app passwords); the app never accepts the main password. App passwords always have
    // the form xxxx-xxxx-xxxx-xxxx.
    const val BSKY_ANMELDUNG = "https://bsky.social/xrpc/com.atproto.server.createSession"
    const val BSKY_PASSWOERTER = "https://bsky.app/settings/app-passwords"

    fun isAppPasswordValid(s: String): Boolean = Regex("^[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}-[a-z0-9]{4}$").matches(s.trim())

    // Handle („name.bsky.social“, own domain) or DID; without leading @, no e-mail address.
    fun cleanedHandle(s: String): String? {
        val t = s.trim().removePrefix("@").lowercase()
        if (t.isEmpty() || t.contains('@') || t.length > 253) return null
        return t.takeIf {
            Regex("^did:plc:[a-z2-7]{24}$").matches(it) ||
                Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$").matches(it)
        }
    }

    // Session: access token, refresh token and the server (PDS) through which the fetches run.
    data class BskySitzung(val zugriff: String, val erneuern: String, val pds: String)

    fun parseBskySession(json: String): BskySitzung? = runCatching {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: return null
        val zugriff = o.text("accessJwt")?.takeIf { it.isNotBlank() } ?: return null
        val pds = ((o["didDoc"] as? JsonObject)?.get("service") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("id")?.endsWith("#atproto_pds") == true }?.text("serviceEndpoint")
            ?.trimEnd('/')?.takeIf { Regex("^https://[a-z0-9.-]+(:\\d+)?$").matches(it) }
            ?: "https://bsky.social"
        BskySitzung(zugriff, o.text("refreshJwt").orEmpty(), pds)
    }.getOrNull()

    fun searchUrl(pds: String, begriff: String, seit: Instant, bis: Instant, cursor: String? = null): String =
        "$pds/xrpc/app.bsky.feed.searchPosts?q=" + java.net.URLEncoder.encode("\"$begriff\"", "UTF-8") +
            "&sort=latest&limit=100&since=$seit&until=$bis" + (cursor?.let { "&cursor=" + java.net.URLEncoder.encode(it, "UTF-8") } ?: "")

    // One page of the search: number of posts and the cursor to the next page.
    data class Suchseite(val beitraege: Int, val cursor: String?)

    fun parseSearchPage(json: String): Suchseite? = runCatching {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: return null
        val posts = o["posts"] as? JsonArray ?: return null
        Suchseite(posts.size, o.text("cursor")?.takeIf { it.isNotBlank() && posts.isNotEmpty() })
    }.getOrNull()

    // Posts in the last seven days and in the seven days before. gekappt: more than counted (the app reads
    // at most three pages per week).
    data class BlueskyWoche(val woche: Int, val vorwoche: Int, val gekappt: Boolean) {
        val veraenderung: Double? get() = if (vorwoche > 0 && !gekappt) (woche.toDouble() / vorwoche - 1) * 100 else null
    }
}
