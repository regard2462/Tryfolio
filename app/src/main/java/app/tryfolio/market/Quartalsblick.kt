package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.ZoneOffset

// Expectations for the next quarterly figures from Yahoo quoteSummary (5.97). The profile fetches the modules
// earningsTrend, earningsHistory and calendarEvents anyway; read from it is quoteSummary.result[0].
object Quartalsblick {

    // Estimates of a security for the current quarter (earningsTrend, period "0q"); wachstum in percent
    // (Yahoo delivers fractions, 0.12 = 12 %).
    @kotlinx.serialization.Serializable
    data class Spanne(val mittel: Double?, val tief: Double?, val hoch: Double?, val analysten: Int?, val vorjahr: Double?, val wachstum: Double?)

    // A reported quarter (earningsHistory.history): ende as "yyyy-MM-dd", abweichung in percent.
    @kotlinx.serialization.Serializable
    data class Quartal(val ende: String, val ist: Double?, val erwartet: Double?, val abweichung: Double?)

    @kotlinx.serialization.Serializable
    data class Daten(
        val quartalsende: String?,        // trend 0q endDate (text "yyyy-MM-dd")
        val gewinn: Spanne?,              // 0q earningsEstimate: avg, low, high, numberOfAnalysts, yearAgoEps, growth
        val umsatz: Spanne?,              // 0q revenueEstimate: avg, low, high, numberOfAnalysts, yearAgoRevenue, growth
        val gewinnWaehrung: String?,      // earningsEstimate.earningsCurrency, otherwise null
        val umsatzWaehrung: String?,      // revenueEstimate.revenueCurrency, otherwise null
        val gewinnJetzt: Double?,         // 0q epsTrend.current
        val gewinnVor7: Double?,          // 0q epsTrend.7daysAgo
        val gewinnVor30: Double?,         // 0q epsTrend.30daysAgo
        val gewinnVor90: Double?,         // 0q epsTrend.90daysAgo
        val hoch30: Int?,                 // 0q epsRevisions.upLast30days
        val runter30: Int?,               // 0q epsRevisions.downLast30days
        val verlauf: List<Quartal>,       // earningsHistory, ascending by ende (oldest first)
        val termin: Long?,                // calendarEvents.earnings.earningsDate[0] in ms
        val terminBis: Long?,             // earningsDate[1] in ms, if present (range for an uncertain date)
        val geschaetzt: Boolean?,         // calendarEvents.earnings.isEarningsDateEstimate, otherwise null
        val konferenz: Long?,             // calendarEvents.earnings.earningsCallDate[0] in ms
        val umsatzTief: Double?,          // calendarEvents.earnings.revenueLow (fallback if earningsTrend is missing)
        val umsatzHoch: Double?,          // revenueHigh
        val umsatzMittel: Double?,        // revenueAverage
        val gewinnTief: Double?,          // earningsLow
        val gewinnHoch: Double?,          // earningsHigh
        val gewinnMittel: Double?,        // earningsAverage
    )

    private val json = Json { ignoreUnknownKeys = true }

    // Number from {"raw":1.23,"fmt":..} or from a bare number; empty object, missing key, null and
    // NaN yield null.
    private fun numberFrom(e: JsonElement?): Double? = when (e) {
        null, is JsonNull -> null
        is JsonObject -> (e["raw"] as? JsonPrimitive)?.content?.toDoubleOrNull()
        is JsonPrimitive -> e.content.toDoubleOrNull()
        else -> null
    }?.takeIf { it.isFinite() }

    private fun integerFrom(e: JsonElement?): Int? = numberFrom(e)?.toInt()

    // Text or null; if it is an object, fmt counts.
    private fun text(e: JsonElement?): String? = when (e) {
        is JsonObject -> (e["fmt"] as? JsonPrimitive)?.content
        is JsonPrimitive -> if (e is JsonNull) null else e.content
        else -> null
    }?.takeIf { it.isNotEmpty() }

    // true/false or null.
    private fun parseBooleanFlag(e: JsonElement?): Boolean? = when (text(e)?.lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }

    // Yahoo states dates in seconds, the app in milliseconds.
    private fun ms(e: JsonElement?): Long? = numberFrom(e)?.let { (it * 1000.0).toLong() }

    // Quarter end "yyyy-MM-dd" from quarter: fmt, otherwise raw in seconds as UTC date.
    private fun quarterEnd(e: JsonElement?): String? =
        (e as? JsonObject)?.get("fmt")?.let { text(it) } ?: numberFrom(e)?.let {
            Instant.ofEpochMilli((it * 1000.0).toLong()).atZone(ZoneOffset.UTC).toLocalDate().toString()
        }

    // Estimates of a security (avg, low, high, numberOfAnalysts, growth); only vorjahr differs
    // (yearAgoEps, yearAgoRevenue). Null if all fields are missing.
    private fun spreadOf(o: JsonObject?, vorjahr: String): Spanne? {
        val s = Spanne(
            numberFrom(o?.get("avg")),
            numberFrom(o?.get("low")),
            numberFrom(o?.get("high")),
            integerFrom(o?.get("numberOfAnalysts")),
            numberFrom(o?.get(vorjahr)),
            numberFrom(o?.get("growth"))?.times(100.0),
        )
        return if (s.mittel == null && s.tief == null && s.hoch == null && s.analysten == null && s.vorjahr == null && s.wachstum == null) null else s
    }

    // r is quoteSummary.result[0]; null if it contains nothing usable.
    fun readFrom(r: JsonObject): Daten? = runCatching {
        val q0 = ((r["earningsTrend"] as? JsonObject)?.get("trend") as? JsonArray)
            ?.mapNotNull { it as? JsonObject }?.firstOrNull { text(it["period"]) == "0q" }
        val gewinnSch = q0?.get("earningsEstimate") as? JsonObject
        val umsatzSch = q0?.get("revenueEstimate") as? JsonObject
        val epsTrend = q0?.get("epsTrend") as? JsonObject
        val epsRevision = q0?.get("epsRevisions") as? JsonObject
        val verlauf = ((r["earningsHistory"] as? JsonObject)?.get("history") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { h ->
                val ende = quarterEnd(h["quarter"]) ?: return@mapNotNull null
                val ist = numberFrom(h["epsActual"])
                val erwartet = numberFrom(h["epsEstimate"])
                if (ist == null && erwartet == null) return@mapNotNull null
                // Computed as everywhere in the app; the source's ready-made value only if nothing can be computed
                val abweichung = app.tryfolio.engine.Gewinnueberraschung.deviationFromEstimate(ist, erwartet)
                    ?: numberFrom(h["surprisePercent"])?.times(100.0)
                Quartal(ende, ist, erwartet, abweichung)
            }
            .sortedBy { it.ende }
        val cal = (r["calendarEvents"] as? JsonObject)?.get("earnings") as? JsonObject
        val termine = (cal?.get("earningsDate") as? JsonArray).orEmpty()
        val d = Daten(
            quartalsende = q0?.let { text(it["endDate"]) },
            gewinn = spreadOf(gewinnSch, "yearAgoEps"),
            umsatz = spreadOf(umsatzSch, "yearAgoRevenue"),
            gewinnWaehrung = text(gewinnSch?.get("earningsCurrency")),
            umsatzWaehrung = text(umsatzSch?.get("revenueCurrency")),
            gewinnJetzt = numberFrom(epsTrend?.get("current")),
            gewinnVor7 = numberFrom(epsTrend?.get("7daysAgo")),
            gewinnVor30 = numberFrom(epsTrend?.get("30daysAgo")),
            gewinnVor90 = numberFrom(epsTrend?.get("90daysAgo")),
            hoch30 = integerFrom(epsRevision?.get("upLast30days")),
            runter30 = integerFrom(epsRevision?.get("downLast30days")),
            verlauf = verlauf,
            termin = termine.firstOrNull()?.let(::ms),
            terminBis = termine.getOrNull(1)?.let(::ms),
            geschaetzt = parseBooleanFlag(cal?.get("isEarningsDateEstimate")),
            konferenz = (cal?.get("earningsCallDate") as? JsonArray).orEmpty().firstOrNull()?.let(::ms),
            umsatzTief = numberFrom(cal?.get("revenueLow")),
            umsatzHoch = numberFrom(cal?.get("revenueHigh")),
            umsatzMittel = numberFrom(cal?.get("revenueAverage")),
            gewinnTief = numberFrom(cal?.get("earningsLow")),
            gewinnHoch = numberFrom(cal?.get("earningsHigh")),
            gewinnMittel = numberFrom(cal?.get("earningsAverage")),
        )
        if (emptyOne(d)) null else d
    }.getOrNull()

    // Whole response {"quoteSummary":{"result":[r],...}}; null on error.
    fun parseQuarterOverviewText(body: String): Daten? = runCatching {
        val o = json.parseToJsonElement(body) as? JsonObject ?: return null
        val r = ((o["quoteSummary"] as? JsonObject)?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        readFrom(r)
    }.getOrNull()

    // Nothing usable: all fields null and the history empty.
    private fun emptyOne(d: Daten): Boolean = d.quartalsende == null && d.gewinn == null && d.umsatz == null &&
        d.gewinnWaehrung == null && d.umsatzWaehrung == null && d.gewinnJetzt == null && d.gewinnVor7 == null &&
        d.gewinnVor30 == null && d.gewinnVor90 == null && d.hoch30 == null && d.runter30 == null &&
        d.verlauf.isEmpty() && d.termin == null && d.terminBis == null && d.geschaetzt == null && d.konferenz == null &&
        d.umsatzTief == null && d.umsatzHoch == null && d.umsatzMittel == null && d.gewinnTief == null &&
        d.gewinnHoch == null && d.gewinnMittel == null
}
