package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset

// Macro regime (0.86): growth and inflation, each the direction over six months, yield four quadrants.
//   Growth rising, inflation falling:  AUFSCHWUNG
//   Growth rising, inflation rising:   UEBERHITZUNG
//   Growth falling, inflation rising:  STAGFLATION
//   Growth falling, inflation falling: ABSCHWUNG
// Growth: OECD composite leading indicator (CLI, monthly values, long-term mean 100), the same as for the economic cycle phase.
// Inflation: annual rate of consumer prices from the monthly index (price index today against twelve months ago); its direction is the
// comparison with the annual rate six months ago. Equal values count as rising, as with the economic cycle phase.
// Assignment to industries: solely from the prices of the industry ETFs of the industry phase. Per month the regime of the end of the previous month applies;
// the monthly return of each industry minus the average of all industries of the region is considered. The mean of this
// excess return per regime shows which industries were ahead and behind in such months. This is a look back, not a forecast.
// Pure calculation without network.
object Makroregime {
    enum class Regime { AUFSCHWUNG, UEBERHITZUNG, STAGFLATION, ABSCHWUNG }

    const val RICHTUNG_MONATE = 6

    // The newest month of the situation may be at most this old
    const val MAX_ALTER_MONATE = 4

    // Minimum number of months of a regime per industry, minimum number of industries with a return in one month, number of mentions per side
    const val MIN_MONATE = 12
    const val MIN_BRANCHEN = 5
    const val SPITZE = 3

    fun regimeOf(wachstumSteigt: Boolean, inflationSteigt: Boolean): Regime = when {
        wachstumSteigt && !inflationSteigt -> Regime.AUFSCHWUNG
        wachstumSteigt && inflationSteigt -> Regime.UEBERHITZUNG
        !wachstumSteigt && inflationSteigt -> Regime.STAGFLATION
        else -> Regime.ABSCHWUNG
    }

    // ------------------------------------------------------------ Series

    fun monthOf(text: String): YearMonth? = runCatching { YearMonth.parse(text.take(7)) }.getOrNull()

    // Monthly series from (text "JJJJ-MM", value); invalid months and values are dropped
    fun seriesOf(punkte: List<Pair<String, Double>>): Map<YearMonth, Double> {
        val aus = HashMap<YearMonth, Double>()
        for ((m, w) in punkte) {
            val ym = monthOf(m) ?: continue
            if (w.isFinite()) aus[ym] = w
        }
        return aus
    }

    // Mean of several countries per month, only months in which at least this many countries have a value
    fun meanOf(reihen: List<Map<YearMonth, Double>>, mindestens: Int = 1): Map<YearMonth, Double> {
        val alle = reihen.flatMap { it.keys }.toSet()
        val aus = HashMap<YearMonth, Double>()
        for (m in alle) {
            val w = reihen.mapNotNull { it[m] }
            if (w.size >= mindestens) aus[m] = w.average()
        }
        return aus
    }

    // DBnomics response of the OECD leading indicator: monthly series per country (alpha-3) over the whole history, only the requested countries
    fun cliSeries(text: String, laender: Set<String>): Map<String, Map<YearMonth, Double>> {
        val docs = runCatching { Json.parseToJsonElement(text).jsonObject["series"]?.jsonObject?.get("docs")?.jsonArray }.getOrNull() ?: return emptyMap()
        val aus = LinkedHashMap<String, Map<YearMonth, Double>>()
        for (e in docs) {
            val o = e as? JsonObject ?: continue
            val code = (o["dimensions"] as? JsonObject)?.get("REF_AREA")?.jsonPrimitive?.content ?: continue
            if (code !in laender) continue
            val perioden = o["period"] as? JsonArray ?: continue
            val werte = o["value"] as? JsonArray ?: continue
            val punkte = perioden.indices.mapNotNull { i ->
                val m = (perioden[i] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val w = (werte.getOrNull(i) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                m to w
            }
            val r = seriesOf(punkte)
            if (r.isNotEmpty()) aus[code] = r
        }
        return aus
    }

    // ------------------------------------------------------------ Direction and situation

    // Annual rate of prices in percent: index in the month against the same month of the previous year
    fun yearlyInflation(index: Map<YearMonth, Double>, m: YearMonth): Double? {
        val jetzt = index[m] ?: return null
        val vor = index[m.minusMonths(12)]?.takeIf { it > 0 } ?: return null
        return (jetzt / vor - 1) * 100
    }

    // Growth in the month against six months before: true rising (equal counts as rising); null if a value is missing
    fun isGrowthRising(cli: Map<YearMonth, Double>, m: YearMonth): Boolean? {
        val jetzt = cli[m] ?: return null
        val vor = cli[m.minusMonths(RICHTUNG_MONATE.toLong())] ?: return null
        return jetzt >= vor
    }

    fun isInflationRising(index: Map<YearMonth, Double>, m: YearMonth): Boolean? {
        val jetzt = yearlyInflation(index, m) ?: return null
        val vor = yearlyInflation(index, m.minusMonths(RICHTUNG_MONATE.toLong())) ?: return null
        return jetzt >= vor
    }

    fun regimeInMonth(cli: Map<YearMonth, Double>, index: Map<YearMonth, Double>, m: YearMonth): Regime? {
        val w = isGrowthRising(cli, m) ?: return null
        val i = isInflationRising(index, m) ?: return null
        return regimeOf(w, i)
    }

    class Lage(val regime: Regime, val monat: YearMonth, val wachstumSteigt: Boolean, val inflationSteigt: Boolean, val inflation: Double)

    // Situation in the newest month for which both series have all values; null if that month lies more than MAX_ALTER_MONATE back
    fun situationOf(cli: Map<YearMonth, Double>, index: Map<YearMonth, Double>, jetzt: YearMonth): Lage? {
        val spaetester = minOf(cli.keys.maxOrNull() ?: return null, index.keys.maxOrNull() ?: return null)
        var m = spaetester
        repeat(3) {
            val w = isGrowthRising(cli, m)
            val i = isInflationRising(index, m)
            val rate = yearlyInflation(index, m)
            if (w != null && i != null && rate != null) {
                if (m < jetzt.minusMonths(MAX_ALTER_MONATE.toLong())) return null
                return Lage(regimeOf(w, i), m, w, i, rate)
            }
            m = m.minusMonths(1)
        }
        return null
    }

    // Regime of every month between von and bis in which both series reach
    fun historyOf(cli: Map<YearMonth, Double>, index: Map<YearMonth, Double>, von: YearMonth, bis: YearMonth): Map<YearMonth, Regime> {
        val aus = LinkedHashMap<YearMonth, Regime>()
        var m = von
        while (m <= bis) {
            regimeInMonth(cli, index, m)?.let { aus[m] = it }
            m = m.plusMonths(1)
        }
        return aus
    }

    // ------------------------------------------------------------ Industries

    class Wert(val symbol: String, val ueberrendite: Double, val monate: Int)

    // vorn: highest mean monthly excess return in months of this regime, hinten: lowest; monate: number of regime months in the history;
    // seit: first month of the evaluation
    class Zuordnung(val regime: Regime, val monate: Int, val seit: YearMonth, val vorn: List<Wert>, val hinten: List<Wert>)

    private fun monthOfMonthIndex(ms: Long): YearMonth = YearMonth.from(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC))

    // Monthly returns in percent from daily closing prices: close of the month against close of the previous month, only consecutive months
    fun monthlyReturns(kurse: List<Pair<Long, Double>>): Map<YearMonth, Double> {
        val ende = java.util.TreeMap<YearMonth, Double>()
        for ((t, k) in kurse.sortedBy { it.first }) if (k > 0 && k.isFinite()) ende[monthOfMonthIndex(t)] = k
        val aus = HashMap<YearMonth, Double>()
        for ((m, k) in ende) {
            val vor = ende[m.minusMonths(1)] ?: continue
            aus[m] = (k / vor - 1) * 100
        }
        return aus
    }

    // Assignment for one regime. kurse: closing prices per industry ETF of the region (symbol). null if there are too few months or industries.
    fun regimeAssignment(regime: Regime, verlauf: Map<YearMonth, Regime>, kurse: Map<String, List<Pair<Long, Double>>>): Zuordnung? {
        val renditen = kurse.mapValues { monthlyReturns(it.value) }.filterValues { it.isNotEmpty() }
        if (renditen.size < MIN_BRANCHEN) return null
        val monate = renditen.values.flatMap { it.keys }.toSortedSet()
        val summe = HashMap<String, Double>()
        val zahl = HashMap<String, Int>()
        val genutzt = ArrayList<YearMonth>()
        for (m in monate) {
            if (verlauf[m.minusMonths(1)] != regime) continue
            val r = renditen.mapNotNull { (s, x) -> x[m]?.let { s to it } }
            if (r.size < MIN_BRANCHEN) continue
            val schnitt = r.sumOf { it.second } / r.size
            genutzt += m
            for ((s, x) in r) { summe[s] = (summe[s] ?: 0.0) + (x - schnitt); zahl[s] = (zahl[s] ?: 0) + 1 }
        }
        if (genutzt.size < MIN_MONATE) return null
        val werte = zahl.filterValues { it >= MIN_MONATE }.map { (s, n) -> Wert(s, summe.getValue(s) / n, n) }
        if (werte.size < 2) return null
        val sortiert = werte.sortedByDescending { it.ueberrendite }
        val k = minOf(SPITZE, sortiert.size / 2)
        return Zuordnung(regime, genutzt.size, genutzt.first(), sortiert.take(k), sortiert.takeLast(k).reversed())
    }
}
