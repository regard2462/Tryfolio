package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.DayOfWeek
import java.time.LocalDate

// Quarterly figures of the week (5.94). Since 5.95 key-free from Nasdaq (NasdaqKalender.parseEarningsCalendar, one
// fetch per day, with market cap, estimates and prior year), with the user's key supplemented by Finnhub
// (/calendar/earnings, one fetch per week, with time, expected and actual EPS and revenue),
// alternatively Alpha Vantage (EARNINGS_CALENDAR, three months ahead in one CSV, only upcoming dates). Portfolio and
// watchlist outside the USA are added with the date from the quote fetch (eigene).
object Quartalszahlen {

    const val FINNHUB = "finnhub"
    const val ALPHAVANTAGE = "alphavantage"

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
    // The key goes as a header (FinnhubKurse.kopf), never into the address
    fun finnhubIpoUrl(von: LocalDate, bis: LocalDate) =
        "https://finnhub.io/api/v1/calendar/earnings?from=$von&to=$bis"
    fun alphaVantageCalendarUrl(schluessel: String) =
        "https://www.alphavantage.co/query?function=EARNINGS_CALENDAR&horizon=3month&apikey=" + enc(schluessel)

    // Finnhub calendar for a US symbol (ADR or OTC) in the period; in it Finnhub states the company's home symbol
    fun finnhubSymbolCalendarUrl(us: String, von: LocalDate, bis: LocalDate) =
        "https://finnhub.io/api/v1/calendar/earnings?from=$von&to=$bis&symbol=" + enc(us)

    // Reporting days (days since 1970) from the response for the home symbol; only entries whose symbol matches the home symbol
    // (otherwise Finnhub delivers foreign symbols for an ADR). Null if the response is not readable (error message, no access).
    fun parseFinnhubDays(text: String, heimat: String): List<Long>? =
        parseFinnhubIpos(text)?.filter { it.symbol == symbolFor(heimat) }?.map { it.tag }?.distinct()?.sorted()

    // Pages of the sources for humans
    fun pageFor(anbieter: String?) = if (anbieter == ALPHAVANTAGE) "https://www.alphavantage.co/documentation/#earnings-calendar"
    else "https://finnhub.io/docs/api/earnings-calendar"

    // Provider according to the stored keys: Finnhub before Alpha Vantage, null without a key.
    fun fundProvider(finnhub: String, alpha: String): String? = when {
        finnhub.isNotBlank() -> FINNHUB
        alpha.isNotBlank() -> ALPHAVANTAGE
        else -> null
    }

    // A security counts as well known from this expected quarterly revenue in dollars (about four billion a year) or from
    // BEKANNT_WERT market cap, plus everything from the app's directory; portfolio and watchlist are always shown.
    const val BEKANNT_AB = 1e9
    const val BEKANNT_WERT = 10e9
    // At most this many well-known securities per day and time, the largest first.
    const val JE_GRUPPE = 8

    enum class Zeit { VOR, HANDEL, NACH, OFFEN }

    // A date. tag: day since 1970 (date in New York or at the home exchange), wert: market cap in dollars,
    // eps*: EPS in dollars, abweichung: actual against estimate in percent, umsatz: expected quarterly revenue
    // in dollars, eigen: from portfolio or watchlist. zeitpunkt: exact time of publication (ms since 1970),
    // only if the source states a time of day; geschaetzt: the source gives the day only as an estimate (5.97).
    data class Termin(
        val symbol: String,
        val name: String,
        val tag: Long,
        val zeit: Zeit,
        val wert: Double? = null,
        val epsErwartet: Double? = null,
        val schaetzungen: Int? = null,
        val epsVorjahr: Double? = null,
        val eps: Double? = null,
        val abweichung: Double? = null,
        val quartal: String? = null,
        val eigen: Boolean = false,
        val umsatz: Double? = null,
        val zeitpunkt: Long? = null,
        val geschaetzt: Boolean = false,
        // 0.76: reported revenue in dollars (Finnhub only), for the surprise against umsatz
        val umsatzIst: Double? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()
        ?.takeIf { it.isNotEmpty() && it != "--" && it != "N/A" && it != "None" }

    // Number from „1234.5“, „-5.97“ or „($0.12)“ (parentheses: negative); null for „--“ or empty.
    fun numberFrom(s: String?): Double? {
        val t = s?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val negativ = t.startsWith("(") && t.endsWith(")")
        val v = t.removePrefix("(").removeSuffix(")").replace(Regex("[$,\\s]"), "").toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        return if (negativ) -v else v
    }

    // US symbol in the spelling of the price source: „BRK.B“ and „BRK/B“ become „BRK-B“.
    fun symbolFor(us: String): String = us.trim().uppercase().replace('.', '-').replace('/', '-')

    private val RECHTSFORM = Regex(
        "(?i)[,\\s]+(inc|incorporated|corp|corporation|co|company|ltd|limited|plc|n\\.?v|s\\.?a\\.?b\\.?( de c\\.?v)?|s\\.?a|s\\.?e|ag|se|a/s|lp|llc|" +
            "class [a-c]|common stock|common shares|ordinary shares|american depositary shares|ads)\\.?$",
    )

    // Company name without legal form at the end („Advanced Micro Devices, Inc.“ becomes „Advanced Micro Devices“). If the
    // rest ends in „&“ or „and“, the word belonged to the name („Merck & Co.“, „Eli Lilly and Company“).
    fun name(n: String): String {
        var s = n.trim()
        while (true) {
            val k = s.replace(RECHTSFORM, "").trim().trimEnd(',')
            if (k == s || k.length < 2 || Regex("(?i)(&|\\band|\\bund)$").containsMatchIn(k)) return s
            s = k
        }
    }

    // Finnhub response for a period; null if it is not readable (error message, block). Finnhub states
    // no name: it comes from the app's directory, otherwise the symbol is shown.
    fun parseFinnhubIpos(text: String): List<Termin>? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        if (!o.containsKey("earningsCalendar")) return null
        (o["earningsCalendar"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { z ->
            val s = symbolFor(z["symbol"].text() ?: return@mapNotNull null)
            val tag = z["date"].text()?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() } ?: return@mapNotNull null
            val q = z["quarter"].text()?.toDoubleOrNull()?.toInt()
            val j = z["year"].text()?.toDoubleOrNull()?.toInt()
            Termin(
                symbol = s,
                name = Symbols.find(s)?.name ?: s,
                tag = tag,
                zeit = when (z["hour"].text()?.lowercase()) {
                    "bmo" -> Zeit.VOR
                    "amc" -> Zeit.NACH
                    "dmh" -> Zeit.HANDEL
                    else -> Zeit.OFFEN
                },
                epsErwartet = numberFrom(z["epsEstimate"].text()),
                eps = numberFrom(z["epsActual"].text()),
                quartal = if (q != null && j != null) "Q$q $j" else null,
                umsatz = numberFrom(z["revenueEstimate"].text())?.takeIf { it > 0 },
                umsatzIst = numberFrom(z["revenueActual"].text())?.takeIf { it > 0 },
            )
        }.distinctBy { it.symbol to it.tag }
    }.getOrNull()

    // A CSV line with fields in quotation marks (commas in the name).
    private fun fieldsOf(z: String): List<String> {
        val aus = ArrayList<String>()
        val f = StringBuilder()
        var inZitat = false
        var i = 0
        while (i < z.length) {
            val c = z[i]
            when {
                c == '"' && inZitat && i + 1 < z.length && z[i + 1] == '"' -> { f.append('"'); i++ }
                c == '"' -> inZitat = !inZitat
                c == ',' && !inZitat -> { aus += f.toString(); f.clear() }
                else -> f.append(c)
            }
            i++
        }
        aus += f.toString()
        return aus.map { it.trim() }
    }

    // Alpha Vantage CSV (symbol, name, reportDate, fiscalDateEnding, estimate, currency, timeOfTheDay); null if
    // a message arrives instead of the CSV (such as the daily quota). EPS only in dollars.
    fun parseAlphaCalendar(csv: String): List<Termin>? {
        val z = csv.trimStart('\uFEFF').lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val kopf = z.firstOrNull()?.let(::fieldsOf)?.map { it.lowercase() } ?: return null
        val sp = { k: String -> kopf.indexOf(k) }
        if (sp("symbol") < 0 || sp("reportdate") < 0) return null
        return z.drop(1).mapNotNull { zeile ->
            val f = fieldsOf(zeile)
            fun w(k: String) = f.getOrNull(sp(k))?.takeIf { it.isNotEmpty() }
            val s = symbolFor(w("symbol") ?: return@mapNotNull null)
            val tag = w("reportdate")?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() } ?: return@mapNotNull null
            val usd = w("currency")?.equals("USD", true) != false
            Termin(
                symbol = s,
                name = name(w("name") ?: s),
                tag = tag,
                zeit = when (w("timeoftheday")?.lowercase()) {
                    "pre-market" -> Zeit.VOR
                    "post-market" -> Zeit.NACH
                    else -> Zeit.OFFEN
                },
                epsErwartet = if (usd) numberFrom(w("estimate")) else null,
                quartal = w("fiscaldateending"),
            )
        }.distinctBy { it.symbol to it.tag }
    }

    private val GATTUNG = Regex("\\s*\\(([A-C]|class [A-C])\\)$", RegexOption.IGNORE_CASE)

    // Name without the share class marker at the end („Fox (B)“ becomes „Fox“).
    fun stripShareClass(name: String): String = name.replace(GATTUNG, "").trim()

    // Several classes of one company (FOX and FOXA, GOOG and GOOGL) report the same figures: same name and same
    // market cap (at Finnhub same expected revenue) on the same day count once. Kept is the class from
    // portfolio or watchlist, otherwise the one with the most estimates, otherwise the shorter symbol. Without this number or
    // with a different value, companies of the same name stay separate. Call only after marking the own securities.
    fun dedupeShareClasses(liste: List<Termin>): List<Termin> =
        liste.groupBy { t ->
            val g = t.wert ?: t.umsatz
            if (g == null) t.symbol else stripShareClass(t.name).lowercase() + "|" + Math.round(g / 1e6)
        }
            .values.map { g -> g.maxWith(compareBy<Termin> { it.eigen }.thenBy { it.schaetzungen ?: 0 }.thenByDescending { it.symbol.length }) }

    // Trading days Monday to Friday of a week. versatz 0 is the current week, on weekends the coming one.
    fun weekOf(heute: LocalDate, versatz: Int): List<LocalDate> {
        val basis = if (heute.dayOfWeek >= DayOfWeek.SATURDAY) heute.plusDays(8L - heute.dayOfWeek.value) else heute
        val montag = basis.minusDays(basis.dayOfWeek.value - 1L).plusWeeks(versatz.toLong())
        return (0L..4L).map { montag.plusDays(it) }
    }

    // Home exchange by the suffix of the symbol: time zone and main session. German venues with the Xetra session,
    // without suffix the USA; unknown suffixes null.
    private val ENDUNG = mapOf(
        "" to "US", "DE" to "DE", "F" to "DE", "BE" to "DE", "MU" to "DE", "SG" to "DE", "DU" to "DE", "HM" to "DE", "HA" to "DE",
        "VI" to "AT", "SW" to "CH", "L" to "GB", "IL" to "GB", "PA" to "FR", "AS" to "NL", "BR" to "BE", "MI" to "IT", "MC" to "ES",
        "LS" to "PT", "IR" to "IE", "ST" to "SE", "CO" to "DK", "OL" to "NO", "HE" to "FI", "WA" to "PL", "PR" to "CZ", "BD" to "HU",
        "TO" to "CA", "V" to "CA", "NE" to "CA", "MX" to "MX", "SA" to "BR", "T" to "JP", "SS" to "CN", "SZ" to "CN", "HK" to "HK",
        "TW" to "TW", "TWO" to "TW", "KS" to "KR", "KQ" to "KR", "NS" to "IN", "BO" to "IN", "SI" to "SG", "TA" to "IL", "JO" to "ZA",
        "AX" to "AU", "NZ" to "NZ",
    )

    data class Platz(val zone: java.time.ZoneId, val oeffnet: java.time.LocalTime, val schliesst: java.time.LocalTime)

    fun placeFor(symbol: String): Platz? {
        val endung = symbol.substringAfterLast('.', "").uppercase()
        val code = ENDUNG[endung] ?: return null
        if (code == "DE") return Platz(java.time.ZoneId.of("Europe/Berlin"), java.time.LocalTime.of(9, 0), java.time.LocalTime.of(17, 30))
        val l = app.tryfolio.engine.Regionen.countryOf(code).takeIf { it.code == code } ?: return null
        return Platz(l.zoneId, l.oeffnet, l.schliesst)
    }

    // Time from the clock time at the home exchange against its main session: before it, before market open; from the close, after
    // market close; in between, during trading. Exactly midnight usually means „time unknown“ at the source.
    fun releaseTimeFrom(ort: java.time.LocalTime, oeffnet: java.time.LocalTime, schliesst: java.time.LocalTime): Zeit = when {
        ort == java.time.LocalTime.MIDNIGHT -> Zeit.OFFEN
        ort < oeffnet -> Zeit.VOR
        ort >= schliesst -> Zeit.NACH
        else -> Zeit.HANDEL
    }

    private fun largeForm(t: Termin) = (t.umsatz ?: 0.0) >= BEKANNT_AB || (t.wert ?: 0.0) >= BEKANNT_WERT || Symbols.find(t.symbol) != null

    // The well-known securities of a day: own ones always, otherwise the large ones (gross), per time the largest JE_GRUPPE.
    fun mergeKnownDates(liste: List<Termin>): List<Termin> =
        liste.groupBy { it.zeit }.values.flatMap { g ->
            val eigene = g.filter { it.eigen }
            eigene + putInOrder(g.filter { !it.eigen && largeForm(it) }).take((JE_GRUPPE - eigene.size).coerceAtLeast(0))
        }.let(::putInOrder)

    // Order within a day: by time, within that own ones first, then by market cap and expected revenue.
    fun putInOrder(liste: List<Termin>): List<Termin> =
        liste.sortedWith(
            compareBy<Termin> { it.zeit.ordinal }.thenByDescending { it.eigen }.thenByDescending { it.wert ?: -1.0 }.thenByDescending { it.umsatz ?: -1.0 },
        )

    // Preview of a day (0.68): from all or the well-known securities the anzahl largest (own first), ordered by time
    fun previewOf(liste: List<Termin>, alle: Boolean, anzahl: Int = 5): List<Termin> =
        putInOrder((if (alle) liste else mergeKnownDates(liste)).sortedWith(compareByDescending<Termin> { it.eigen }.thenByDescending { it.wert ?: -1.0 }).take(anzahl))
}
