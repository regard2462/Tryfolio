package app.tryfolio.market

import app.tryfolio.engine.Regionen
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

// Key-free calendars of Nasdaq (5.95) for IPOs, quarterly results, dividends, splits and
// economic events. Fetched only when the view is opened, cache and pause after errors are in
// NasdaqAbruf. Only pure functions here, everything testable without network.
object NasdaqKalender {

    // Fetches with MarketApi.BROWSER_UA.
    val KOPF: Map<String, String> = mapOf("User-Agent" to MarketApi.BROWSER_UA, "Accept" to "application/json, text/plain, */*")

    // Pages of the source for humans
    const val SEITE_IPO = "https://www.nasdaq.com/market-activity/ipos"
    const val SEITE_ZAHLEN = "https://www.nasdaq.com/market-activity/earnings"
    const val SEITE_DIVIDENDEN = "https://www.nasdaq.com/market-activity/dividends"
    const val SEITE_SPLITS = "https://www.nasdaq.com/market-activity/stock-splits"
    const val SEITE_WIRTSCHAFT = "https://www.nasdaq.com/market-activity/economic-calendar"

    // ------------------------------------------------------------ Addresses and helpers

    // Assemble the two-digit date ourselves (no String.format, also for iOS)
    private fun z2(n: Int) = n.toString().padStart(2, '0')
    private fun dayText(t: LocalDate) = "${t.year}-${z2(t.monthValue)}-${z2(t.dayOfMonth)}"

    fun ipoCalendarUrl(monat: LocalDate) = "https://api.nasdaq.com/api/ipo/calendar?date=${monat.year}-${z2(monat.monthValue)}"
    fun earningsCalendarUrl(tag: LocalDate) = "https://api.nasdaq.com/api/calendar/earnings?date=" + dayText(tag)
    fun dividendsUrl(tag: LocalDate) = "https://api.nasdaq.com/api/calendar/dividends?date=" + dayText(tag)
    fun splitsUrl(tag: LocalDate) = "https://api.nasdaq.com/api/calendar/splits?date=" + dayText(tag)

    // The endpoint returns the previous day's events, so query with T+1 for day T
    fun economicCalendarUrl(tag: LocalDate) = "https://api.nasdaq.com/api/calendar/economicevents?date=" + dayText(tag.plusDays(1))

    // Shelf life of the IPO months and the splits
    const val MONAT_HALTBAR_MS = 6 * 3_600_000L

    // Shelf life of a daily response: 24 hours only if fetched after the end of the day in New York (start of the
    // following day), otherwise six hours
    fun cacheLifetimeMs(tag: LocalDate, abgerufenMs: Long): Long =
        if (abgerufenMs >= tag.plusDays(1).atStartOfDay(ZoneId.of("America/New_York")).toInstant().toEpochMilli()) 24 * 3_600_000L else 6 * 3_600_000L

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject

    // data object of a response; data null counts as empty only if status.rCode is missing or is in 200..299
    // (valid JSON without data, such as holidays), with an error rCode as null (failure);
    // also null for unreadable text, non-object or a missing key data
    private fun daten(text: String): JsonObject? {
        val wurzel = runCatching { json.parseToJsonElement(text) }.getOrNull().obj() ?: return null
        return when (val d = wurzel["data"]) {
            null -> null
            is JsonNull -> {
                val rc = (wurzel["status"].obj()?.get("rCode") as? JsonPrimitive)?.content?.toIntOrNull()
                if (rc != null && rc !in 200..299) null else JsonObject(emptyMap())
            }
            is JsonObject -> d
            else -> null
        }
    }

    // Text as in IpoKalender, additionally empty for „N/A“ and „&nbsp;“
    private fun JsonElement?.text(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()
            ?.takeIf { it.isNotEmpty() && it != "--" && it != "N/A" && it != "&nbsp;" }

    // Number from a field that can be a JSON number or text
    private fun JsonElement?.csvNumber(): String? =
        (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()
            ?.takeIf { it.isNotEmpty() && it != "N/A" && it != "--" }

    // Date „11/02/2026“ or „1/16/2026“ (month/day/year)
    fun dateOf(s: String?): LocalDate? {
        val teile = s?.trim()?.split('/') ?: return null
        if (teile.size != 3) return null
        val jahr = teile[2].toIntOrNull() ?: return null
        val monat = teile[0].toIntOrNull() ?: return null
        val tag = teile[1].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(jahr, monat, tag) }.getOrNull()
    }

    // Resolve HTML entities, &nbsp; as a space; empty yields null
    fun entitiesOf(s: String?): String? = s
        ?.replace("&nbsp;", " ")?.replace("&#039;", "'")?.replace("&quot;", "\"")
        ?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&amp;", "&")
        ?.trim()?.takeIf { it.isNotEmpty() }

    // ------------------------------------------------------------ IPOs

    // A section of the IPO calendar; pfad leads to the object with rows, tagFeld is its date field
    private fun ipoRows(data: JsonObject, pfad: List<String>, status: IpoKalender.Status, tagFeld: String): List<IpoKalender.Angebot> {
        var knoten: JsonElement? = data
        for (p in pfad) knoten = (knoten as? JsonObject)?.get(p)
        val zeilen = ((knoten as? JsonObject)?.get("rows") as? JsonArray).orEmpty()
        return zeilen.mapNotNull { e ->
            val z = e.obj() ?: return@mapNotNull null
            val name = z["companyName"].text() ?: return@mapNotNull null
            IpoKalender.Angebot(
                deal = name.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim(),
                symbol = z["proposedTickerSymbol"].text()?.uppercase(),
                name = name,
                boerse = z["proposedExchange"].text(),
                preis = z["proposedSharePrice"].text(),
                aktien = z["sharesOffered"].text()?.let(IpoKalender::numberFrom)?.toLong()?.takeIf { it > 0 },
                volumen = z["dollarValueOfSharesOffered"].text()?.let(IpoKalender::numberFrom)?.takeIf { it > 0 },
                tag = dateOf(z[tagFeld].text())?.toEpochDay(),
                status = status,
            )
        }
    }

    // Month of the IPO calendar: priced, upcoming, filed, withdrawn; data null yields an empty list
    fun parseIpoStudy(text: String): List<IpoKalender.Angebot>? = runCatching {
        val d = daten(text) ?: return null
        IpoKalender.joinTogether(
            ipoRows(d, listOf("priced"), IpoKalender.Status.PREIS, "pricedDate") +
                ipoRows(d, listOf("upcoming", "upcomingTable"), IpoKalender.Status.ANGEKUENDIGT, "expectedPriceDate") +
                ipoRows(d, listOf("filed"), IpoKalender.Status.EINGEREICHT, "filedDate") +
                ipoRows(d, listOf("withdrawn"), IpoKalender.Status.ZURUECK, "withdrawDate"),
        )
    }.getOrNull()

    // Nasdaq and Finnhub together: per deal the best state by the rule of IpoKalender.zusammen, missing fields
    // from entries of the same deal with the same status (Nasdaq first). Finnhub entries with a Nasdaq symbol
    // take over its deal, so that legal-form variants of the name merge.
    fun mergeIpos(nasdaq: List<IpoKalender.Angebot>?, finnhub: List<IpoKalender.Angebot>?): List<IpoKalender.Angebot>? {
        if (nasdaq == null && finnhub == null) return null
        val dealJeSymbol = nasdaq.orEmpty().filter { it.symbol != null }.associate { it.symbol to it.deal }
        val angepasst = finnhub?.map { f -> f.symbol?.let { dealJeSymbol[it] }?.let { d -> f.copy(deal = d) } ?: f }
        val alle = nasdaq.orEmpty() + angepasst.orEmpty()
        val gruppen = alle.groupBy { it.deal }
        return IpoKalender.joinTogether(alle).map { best ->
            gruppen.getValue(best.deal).filter { it.status == best.status }.fold(best) { r, k ->
                r.copy(
                    symbol = r.symbol ?: k.symbol,
                    boerse = r.boerse ?: k.boerse,
                    preis = r.preis ?: k.preis,
                    aktien = r.aktien ?: k.aktien,
                    volumen = r.volumen ?: k.volumen,
                )
            }.let { IpoKalender.consistentOffer(it) }
        }
    }

    // ------------------------------------------------------------ Quarterly results

    // One day of the earnings calendar; data null or rows null (weekend) yields an empty list
    fun parseEarningsCalendar(text: String, tag: LocalDate): List<Quartalszahlen.Termin>? = runCatching {
        val d = daten(text) ?: return null
        val zeilen = (d["rows"] as? JsonArray).orEmpty()
        zeilen.mapNotNull { e ->
            val z = e.obj() ?: return@mapNotNull null
            val symbol = Quartalszahlen.symbolFor(z["symbol"].text() ?: return@mapNotNull null)
            Quartalszahlen.Termin(
                symbol = symbol,
                name = z["name"].text()?.let { Quartalszahlen.name(it) } ?: symbol,
                tag = tag.toEpochDay(),
                zeit = when (z["time"].text()) {
                    "time-pre-market" -> Quartalszahlen.Zeit.VOR
                    "time-after-hours" -> Quartalszahlen.Zeit.NACH
                    else -> Quartalszahlen.Zeit.OFFEN
                },
                wert = z["marketCap"].text()?.let(Quartalszahlen::numberFrom)?.takeIf { it > 0 },
                epsErwartet = z["epsForecast"].text()?.let(Quartalszahlen::numberFrom),
                schaetzungen = z["noOfEsts"].text()?.toIntOrNull(),
                epsVorjahr = z["lastYearEPS"].text()?.let(Quartalszahlen::numberFrom),
                eps = z["eps"].text()?.let(Quartalszahlen::numberFrom),
                abweichung = z["surprise"].text()?.let(Quartalszahlen::numberFrom),
                quartal = z["fiscalQuarterEnding"].text(),
            )
        }.distinctBy { it.symbol }
    }.getOrNull()

    // Latest reporting dates of a security with day of the filing, EPS, estimate and surprise (0.76)
    data class Ueberraschung(val tag: Long, val quartal: String?, val eps: Double?, val erwartet: Double?, val prozent: Double?)

    fun surpriseUrl(symbol: String) = "https://api.nasdaq.com/api/company/" + symbol.lowercase() + "/earnings-surprise"

    // Stored for twelve hours
    const val UEBERRASCHUNG_HALTBAR_MS = 12 * 3_600_000L

    // Newest first; without table (no US security) null
    fun parseSurprises(text: String): List<Ueberraschung>? = runCatching {
        val d = daten(text) ?: return null
        // valid response without table = empty (no pause for all Nasdaq fetches)
        val zeilen = (d["earningsSurpriseTable"].obj()?.get("rows") as? JsonArray).orEmpty()
        zeilen.mapNotNull { e ->
            val z = e.obj() ?: return@mapNotNull null
            Ueberraschung(
                tag = dateOf(z["dateReported"].text())?.toEpochDay() ?: return@mapNotNull null,
                quartal = z["fiscalQtrEnd"].text(),
                eps = z["eps"].csvNumber()?.let(Quartalszahlen::numberFrom),
                erwartet = z["consensusForecast"].csvNumber()?.let(Quartalszahlen::numberFrom),
                prozent = z["percentageSurprise"].csvNumber()?.let(Quartalszahlen::numberFrom),
            )
        }.sortedByDescending { it.tag }
    }.getOrNull()

    // Nasdaq as the basis, missing fields from the other one (time only if Nasdaq has OFFEN), plus the
    // dates only the other one knows
    fun mergeEarningsDates(nasdaq: List<Quartalszahlen.Termin>?, andere: List<Quartalszahlen.Termin>?): List<Quartalszahlen.Termin>? {
        if (nasdaq == null) return andere
        if (andere == null) return nasdaq
        val eigene = nasdaq.map { it.symbol }.toHashSet()
        val vonAndere = andere.associateBy { it.symbol }
        return nasdaq.map { n ->
            val a = vonAndere[n.symbol] ?: return@map n
            n.copy(
                zeit = if (n.zeit == Quartalszahlen.Zeit.OFFEN) a.zeit else n.zeit,
                wert = n.wert ?: a.wert,
                epsErwartet = n.epsErwartet ?: a.epsErwartet,
                schaetzungen = n.schaetzungen ?: a.schaetzungen,
                epsVorjahr = n.epsVorjahr ?: a.epsVorjahr,
                eps = n.eps ?: a.eps,
                abweichung = n.abweichung ?: a.abweichung,
                quartal = n.quartal ?: a.quartal,
                umsatz = n.umsatz ?: a.umsatz,
            )
        } + andere.filter { it.symbol !in eigene }
    }

    // ------------------------------------------------------------ Dividends

    // A dividend; days since 1970, betrag and jeJahr in dollars per share
    data class Dividende(
        val symbol: String,
        val name: String,
        val exTag: Long,
        val zahltag: Long?,
        val stichtag: Long?,
        val betrag: Double?,
        val jeJahr: Double?,
        val angekuendigt: Long?,
        val eigen: Boolean = false,
    )

    // Company name without „Common Stock“ and the like at the end (doing it twice does no harm)
    private fun dividendCompanyName(n: String): String {
        val ende = Regex("(?i)[,\\s]+(common stock|ordinary shares|american depositary shares|depositary shares)$")
        var s = Quartalszahlen.name(n)
        while (true) {
            val k = s.replace(ende, "").trim()
            if (k == s) return s
            s = k
        }
    }

    // Ex-date calendar of one day; dropped without symbol or ex-date, the same dividend only once; data null yields
    // an empty list
    fun parseDividendEvents(text: String): List<Dividende>? = runCatching {
        val d = daten(text) ?: return null
        val zeilen = (d["calendar"].obj()?.get("rows") as? JsonArray).orEmpty()
        zeilen.mapNotNull { e ->
            val z = e.obj() ?: return@mapNotNull null
            val symbol = Quartalszahlen.symbolFor(z["symbol"].text() ?: return@mapNotNull null)
            Dividende(
                symbol = symbol,
                name = z["companyName"].text()?.let { dividendCompanyName(it) } ?: symbol,
                exTag = dateOf(z["dividend_Ex_Date"].text())?.toEpochDay() ?: return@mapNotNull null,
                zahltag = dateOf(z["payment_Date"].text())?.toEpochDay(),
                stichtag = dateOf(z["record_Date"].text())?.toEpochDay(),
                betrag = z["dividend_Rate"].csvNumber()?.let(Quartalszahlen::numberFrom)?.takeIf { it > 0 },
                jeJahr = z["indicated_Annual_Dividend"].csvNumber()?.let(Quartalszahlen::numberFrom)?.takeIf { it > 0 },
                angekuendigt = dateOf(z["announcement_Date"].text())?.toEpochDay(),
            )
        }.distinctBy { it.symbol to it.exTag }
    }.getOrNull()

    // Own dividends and securities from the app's directory, ordered
    fun knownDividends(liste: List<Dividende>): List<Dividende> =
        sortDividends(liste.filter { it.eigen || Symbols.find(it.symbol) != null })

    // own first, then securities in the directory, then name
    fun sortDividends(liste: List<Dividende>): List<Dividende> = liste.sortedWith(
        compareBy<Dividende> { !it.eigen }.thenBy { Symbols.find(it.symbol) == null }.thenBy { it.name.lowercase() },
    )

    // Preview of a day (0.68): the first anzahl entries of the selected list, own first
    fun dividendPreview(liste: List<Dividende>, alle: Boolean, anzahl: Int = 5): List<Dividende> =
        (if (alle) sortDividends(liste) else knownDividends(liste)).take(anzahl)

    // ------------------------------------------------------------ Splits

    // A split; neu and alt as smallest integers (new : old shares)
    data class Split(val symbol: String, val name: String, val tag: Long, val neu: Int, val alt: Int) {
        val zusammenlegung: Boolean get() = neu < alt
        val verhaeltnis: String get() = "$neu:$alt"
    }

    private fun greatestCommonDivisor(a: Int, b: Int): Int {
        var x = a
        var y = b
        while (y != 0) { val r = x % y; x = y; y = r }
        return x
    }

    // „8:1“, „4 : 1“ or „1.5 : 1“ (becomes 3:2); null without a valid ratio
    private fun ratioOf(r: String?): Pair<Int, Int>? {
        val m = Regex("^(\\d+(?:\\.\\d{1,3})?)\\s*:\\s*(\\d+(?:\\.\\d{1,3})?)$").find(r?.trim() ?: return null) ?: return null
        val a = m.groupValues[1]
        val b = m.groupValues[2]
        val stellen = maxOf(a.substringAfter('.', "").length, b.substringAfter('.', "").length)
        val f = when (stellen) { 1 -> 10.0; 2 -> 100.0; 3 -> 1000.0; else -> 1.0 }
        val neu = (a.toDoubleOrNull() ?: return null) * f
        val alt = (b.toDoubleOrNull() ?: return null) * f
        if (neu <= 0.0 || alt <= 0.0) return null
        val n = neu.roundToInt()
        val g = alt.roundToInt()
        if (n <= 0 || g <= 0) return null
        val t = greatestCommonDivisor(n, g)
        return if (t > 1) n / t to g / t else n to g
    }

    // Upcoming splits, independent of the query day; same symbol and day only once
    fun parseSplits(text: String): List<Split>? = runCatching {
        val d = daten(text) ?: return null
        val zeilen = (d["rows"] as? JsonArray).orEmpty()
        zeilen.mapNotNull { e ->
            val z = e.obj() ?: return@mapNotNull null
            val symbol = Quartalszahlen.symbolFor(z["symbol"].text() ?: return@mapNotNull null)
            val v = ratioOf(z["ratio"].text()) ?: return@mapNotNull null
            val tag = dateOf(z["executionDate"].text())?.toEpochDay() ?: return@mapNotNull null
            Split(symbol, z["name"].text()?.let { Quartalszahlen.name(it) } ?: symbol, tag, v.first, v.second)
        }.distinctBy { it.symbol to it.tag }
    }.getOrNull()

    // ------------------------------------------------------------ Economic events

    // An event; minute = minutes since midnight in New York, null = all day or without time
    data class Wirtschaftstermin(
        val tag: Long,
        val minute: Int?,
        val land: String,
        val name: String,
        val ist: String?,
        val erwartet: String?,
        val vorher: String?,
    )

    // Events of one day; the field is called gmt but contains New York time, time only for pattern HH:MM;
    // same name and same time with different values occur, hence distinct over all fields
    fun parseEconomicEvents(text: String, tag: LocalDate): List<Wirtschaftstermin>? = runCatching {
        val d = daten(text) ?: return null
        val zeilen = (d["rows"] as? JsonArray).orEmpty()
        zeilen.mapNotNull { e ->
            val z = e.obj() ?: return@mapNotNull null
            val land = entitiesOf(z["country"].text()) ?: return@mapNotNull null
            val name = entitiesOf(z["eventName"].text()) ?: return@mapNotNull null
            Wirtschaftstermin(
                tag = tag.toEpochDay(),
                minute = z["gmt"].text()?.let { t ->
                    Regex("^(\\d{1,2}):(\\d{2})$").find(t)?.let { m ->
                        val h = m.groupValues[1].toIntOrNull() ?: return@let null
                        val min = m.groupValues[2].toIntOrNull() ?: return@let null
                        if (h < 24 && min < 60) h * 60 + min else null
                    }
                },
                land = land,
                name = name,
                ist = entitiesOf(z["actual"].text()),
                erwartet = entitiesOf(z["consensus"].text()),
                vorher = entitiesOf(z["previous"].text()),
            )
        }.distinct().sortedWith(compareBy<Wirtschaftstermin>({ it.minute != null }, { it.minute ?: 0 }, { it.land }, { it.name }))
    }.getOrNull()

    // Countries whose events the app highlights (the euro area does not exist in Regionen)
    val WICHTIGE_LAENDER = setOf("United States", "Euro Zone", "Germany", "United Kingdom", "Japan", "China", "Switzerland", "France")

    // only important countries, without holidays (all day and without any value)
    fun importantEconomicEvents(liste: List<Wirtschaftstermin>): List<Wirtschaftstermin> =
        liste.filter { it.land in WICHTIGE_LAENDER && !(it.minute == null && it.ist == null && it.erwartet == null && it.vorher == null) }

    // Milliseconds of the event by the New York clock; null without time
    fun instantOf(t: Wirtschaftstermin): Long? = t.minute?.let { m ->
        LocalDateTime.of(LocalDate.ofEpochDay(t.tag), LocalTime.of(m / 60, m % 60))
            .atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli()
    }

    // Numbers of the source in German notation: swap period and comma
    fun economicValueText(roh0: String, deutsch: Boolean): String {
        // Minus sign instead of hyphen before a number ("-0,4%" becomes "−0,4 %")
        val roh = if (roh0.length > 1 && roh0[0] == '-' && roh0[1].isDigit()) "−" + roh0.substring(1) else roh0
        if (!deutsch) return roh
        val sb = StringBuilder(roh.length)
        for (c in roh) sb.append(if (c == '.') ',' else if (c == ',') '.' else c)
        // Percent sign with a space as everywhere in the app ("0,5 %")
        return sb.toString().let { s -> if (s.endsWith("%") && !s.endsWith(" %") && s.length > 1) s.dropLast(1) + " %" else s }
    }

    // ISO code of the country from the app's directory; the euro area does not exist there
    fun countryCodeFor(land: String): String? =
        if (land == "Euro Zone") "EU" else Regionen.LAENDER.firstOrNull { it.en == land }?.code
}
