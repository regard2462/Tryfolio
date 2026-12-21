package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Patterns of the past from long daily series (S&P 500 from 1928, DAX from 1988): mean annual return and share
// of positive years per year of the US presidential cycle, mean return and share of positive months per calendar month.
// The calculation happens here; the bundled file assets/indikatoren/kursmuster.json carries only the results
// (built with gradlew :desktop:kursmuster from the raw series of tools/warnrueckblick/holen.py).
object Kursmuster {

    const val DATEI = "indikatoren/kursmuster.json"

    // mittel: mean return in percent; positiv out of anzahl years (months) ended in the plus
    @Serializable
    data class Wert(val mittel: Double, val positiv: Int, val anzahl: Int)

    // zyklus: year 1 to 4 after a US election (empty for indices outside the USA), monate: January to December.
    // Years: first and last full calendar year, months: first and last full month (JJJJ-MM).
    @Serializable
    data class Index(
        val id: String, val vonJahr: Int, val bisJahr: Int, val zyklus: List<Wert> = emptyList(),
        val monate: List<Wert>, val monatVon: String, val monatBis: String,
    )

    @Serializable
    data class Datei(val stand: String, val indizes: List<Index>)

    // Year in the cycle: 1 is the year after a presidential election, 4 the election year (elections every four years: 2024, 2028 …)
    fun cycleYear(jahr: Int): Int = ((jahr - 1) % 4 + 4) % 4 + 1

    // Last closing price per month as (year * 12 + month - 1, price), oldest first. The month of the last day of the series
    // counts as incomplete and is dropped. tage: days since 1970.
    fun monthEndValues(tage: LongArray, kurs: DoubleArray): List<Pair<Int, Double>> {
        val aus = ArrayList<Pair<Int, Double>>()
        for (i in tage.indices) {
            val d = java.time.LocalDate.ofEpochDay(tage[i])
            val m = d.year * 12 + d.monthValue - 1
            if (aus.isNotEmpty() && aus.last().first == m) aus[aus.size - 1] = m to kurs[i] else aus += m to kurs[i]
        }
        if (aus.isNotEmpty()) aus.removeAt(aus.size - 1)
        return aus
    }

    // Return per month in percent (month end against the end of the previous month); months without a previous month are dropped
    fun monthReturns(enden: List<Pair<Int, Double>>): List<Pair<Int, Double>> =
        enden.zipWithNext().mapNotNull { (a, b) -> if (b.first == a.first + 1 && a.second > 0) b.first to (b.second / a.second - 1) * 100 else null }

    // Return per calendar year in percent (December against the December before); full years only
    fun calendarYearReturns(enden: List<Pair<Int, Double>>): List<Pair<Int, Double>> {
        val dez = enden.filter { it.first % 12 == 11 }
        return dez.zipWithNext().mapNotNull { (a, b) -> if (b.first == a.first + 12 && a.second > 0) b.first / 12 to (b.second / a.second - 1) * 100 else null }
    }

    private fun valueFor(renditen: List<Double>): Wert =
        Wert(if (renditen.isEmpty()) 0.0 else roundValue(renditen.average()), renditen.count { it > 0 }, renditen.size)

    private fun roundValue(v: Double): Double = Math.round(v * 100) / 100.0

    // Per year of the cycle (1 to 4) from annual returns
    fun electionCycleStats(jahre: List<Pair<Int, Double>>): List<Wert> = (1..4).map { z -> valueFor(jahre.filter { cycleYear(it.first) == z }.map { it.second }) }

    // Per calendar month (January to December) from monthly returns
    fun seasonalStats(monate: List<Pair<Int, Double>>): List<Wert> = (0..11).map { m -> valueFor(monate.filter { it.first % 12 == m }.map { it.second }) }

    private fun yearMonthLabel(m: Int): String = "%04d-%02d".format(m / 12, m % 12 + 1)

    // Evaluation of a daily series; null if it does not contain a full year
    fun calculateIt(id: String, tage: LongArray, kurs: DoubleArray, mitZyklus: Boolean): Index? {
        val enden = monthEndValues(tage, kurs)
        val monate = monthReturns(enden)
        val jahre = calendarYearReturns(enden)
        if (monate.isEmpty() || jahre.isEmpty()) return null
        return Index(
            id, jahre.first().first, jahre.last().first, if (mitZyklus) electionCycleStats(jahre) else emptyList(), seasonalStats(monate),
            yearMonthLabel(monate.first().first), yearMonthLabel(monate.last().first),
        )
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.indizes.isNotEmpty() && d.indizes.all { it.monate.size == 12 && (it.zyklus.isEmpty() || it.zyklus.size == 4) } }

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    fun index(d: Datei?, id: String): Index? = d?.indizes?.firstOrNull { it.id == id }
}
