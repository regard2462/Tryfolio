package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// [0.82] A company's revenue share among the listed companies of its industry that are largest by market cap (stock report).
// An approximation, not a market share: the company list is Yahoo's industry page (YahooBranche), the revenue per company
// the last fiscal year from ws/fundamentals-timeseries (annualTotalRevenue). Only companies that report in the same
// reporting currency as the company itself are included, and at least three companies.
// Checked on 22.11.2026 with semiconductors, banks, pharma, software, cars and oil: Yahoo delivered list and revenue per company,
// the shares add up to 100 % and match the known sizes. SEC XBRL (frames) covers only US companies and different fields per
// company and is not used.
object UmsatzAnteil {
    // At most this many other companies are fetched for the calculation (together with the company itself thus at most ten fetches)
    const val MAX_ANDERE = 7
    const val MAX_ABRUFE = 10
    const val MIN_FIRMEN = 3
    const val MAX_ZEILEN = 5
    // A fiscal year that ends more than this many months before the latest of the group is too old to compare
    private const val MAX_ABSTAND_MONATE = 14

    data class Firma(val symbol: String, val name: String, val umsatz: Double, val waehrung: String, val ende: String)

    data class Zeile(val name: String, val anteil: Double, val selbst: Boolean)

    // zeilen: up to five companies (the company itself always included), uebrige: number of further companies of the calculation with their share
    // firmen: number of companies in the calculation; von and bis: earliest and latest months of annual financial statements (yyyy-MM)
    data class Ergebnis(
        val zeilen: List<Zeile>, val uebrige: Int, val uebrigeAnteil: Double, val firmen: Int, val waehrung: String, val von: String, val bis: String,
    )

    private fun JsonElement?.numberFrom(): Double? = when (this) {
        is JsonObject -> this["raw"].numberFrom()
        is JsonPrimitive -> doubleOrNull
        else -> null
    }

    // All annual revenues from the same response, oldest first, with their currency; null without values or with changing currencies
    fun seriesOf(body: String, json: Json = Json { ignoreUnknownKeys = true }): Pair<String, List<Pair<String, Double>>>? = runCatching {
        val result = json.parseToJsonElement(body).jsonObject["timeseries"]?.jsonObject?.get("result") as? JsonArray ?: return null
        val rows = listOf("annualTotalRevenue", "annualOperatingRevenue").firstNotNullOfOrNull { type ->
            result.firstNotNullOfOrNull { (it as? JsonObject)?.get(type) as? JsonArray }?.takeIf { it.isNotEmpty() }
        } ?: return null
        val points = rows.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val v = o["reportedValue"].numberFrom()?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val end = (o["asOfDate"] as? JsonPrimitive)?.content.orEmpty().takeIf { it.length >= 7 } ?: return@mapNotNull null
            Triple(end, v, (o["currencyCode"] as? JsonPrimitive)?.content.orEmpty())
        }.sortedBy { it.first }
        val currency = points.map { it.third }.distinct().singleOrNull()?.takeIf { it.isNotBlank() } ?: return null
        currency to points.map { it.first to it.second }
    }.getOrNull()

    // Last annual revenue from the response of ws/fundamentals-timeseries (type=annualTotalRevenue); null without value or currency
    fun revenueOf(body: String, symbol: String, name: String, json: Json = Json { ignoreUnknownKeys = true }): Firma? = runCatching {
        val result = json.parseToJsonElement(body).jsonObject["timeseries"]?.jsonObject?.get("result") as? JsonArray ?: return null
        // Total revenue takes precedence; if it is missing (Yahoo leaves it empty for some securities, e.g. Apple), operating revenue applies
        fun revenueSeriesOf(typ: String) = result.firstNotNullOfOrNull { (it as? JsonObject)?.get(typ) as? JsonArray }?.takeIf { it.isNotEmpty() }
        val reihe = revenueSeriesOf("annualTotalRevenue") ?: revenueSeriesOf("annualOperatingRevenue") ?: return null
        var best: Firma? = null
        for (e in reihe) {
            val o = e as? JsonObject ?: continue
            val v = o["reportedValue"].numberFrom()?.takeIf { it > 0.0 } ?: continue
            val ende = (o["asOfDate"] as? JsonPrimitive)?.content.orEmpty()
            val w = (o["currencyCode"] as? JsonPrimitive)?.content.orEmpty()
            if (ende.length < 7 || w.isBlank()) continue
            if (best == null || ende > best.ende) best = Firma(symbol, name, v, w, ende)
        }
        best
    }.getOrNull()

    // Companies of the industry page that are to be fetched: by weight, without the company itself
    fun candidatesFor(blatt: YahooBranche.Blatt, symbol: String): List<YahooBranche.Eintrag> =
        blatt.firmen.filter { !it.symbol.equals(symbol, true) }.sortedByDescending { it.gewicht ?: -1.0 }.take(MAX_ABRUFE - 1)

    private fun monthsOf(ende: String): Int = (ende.take(4).toIntOrNull() ?: 0) * 12 + (ende.drop(5).take(2).toIntOrNull() ?: 0)

    // Limits beyond which the block no longer says anything: the company alone has more than 70 %, the others together less than 10 %, or fewer than
    // three companies of the group (the company included) have at least 2 % (Apple with "100 %" next to two small companies)
    const val MAX_ANTEIL_SELBST = 0.70
    const val MIN_ANTEIL_REST = 0.10
    const val MIN_ANTEIL_FIRMA = 0.02
    const val MIN_GROSSE_FIRMEN = 3

    // selbst: share of the company, alle: shares of all companies in the calculation (the company included), each as a fraction
    fun isMeaningfulRatio(selbst: Double, alle: List<Double>): Boolean {
        if (selbst > MAX_ANTEIL_SELBST) return false
        if (1.0 - selbst < MIN_ANTEIL_REST) return false
        return alle.count { it >= MIN_ANTEIL_FIRMA } >= MIN_GROSSE_FIRMEN
    }

    // Calculation: selbst and the other companies with the same reporting currency. null with fewer than three companies
    // or if the block says nothing (aussagekraeftig).
    // Two share classes of the same company (same revenue in the same year) count once.
    fun calculate(selbst: Firma, andere: List<Firma>): Ergebnis? {
        val gleich = andere.filter { it.waehrung == selbst.waehrung && it.symbol != selbst.symbol }
        val juengst = (gleich.map { monthsOf(it.ende) } + monthsOf(selbst.ende)).max()
        val alle = ArrayList<Firma>()
        alle += selbst
        for (f in gleich) {
            if (juengst - monthsOf(f.ende) > MAX_ABSTAND_MONATE) continue
            if (alle.any { it.umsatz == f.umsatz && it.ende == f.ende }) continue
            if (alle.size > MAX_ANDERE) break
            alle += f
        }
        if (monthsOf(selbst.ende) < juengst - MAX_ABSTAND_MONATE) return null
        if (alle.size < MIN_FIRMEN) return null
        val summe = alle.sumOf { it.umsatz }
        if (summe <= 0.0) return null
        if (!isMeaningfulRatio(selbst.umsatz / summe, alle.map { it.umsatz / summe })) return null
        val sortiert = alle.sortedByDescending { it.umsatz }
        val gezeigt = (listOf(selbst) + sortiert.filter { it !== selbst }.take(MAX_ZEILEN - 1)).sortedByDescending { it.umsatz }
        val rest = alle.filter { f -> gezeigt.none { it === f } }
        val enden = alle.map { it.ende.take(7) }.sorted()
        return Ergebnis(
            zeilen = gezeigt.map { Zeile(it.name, it.umsatz / summe, it === selbst) },
            uebrige = rest.size, uebrigeAnteil = rest.sumOf { it.umsatz } / summe,
            firmen = alle.size, waehrung = selbst.waehrung, von = enden.first(), bis = enden.last(),
        )
    }
}
