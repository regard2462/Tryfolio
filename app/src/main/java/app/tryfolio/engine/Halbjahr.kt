package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.pow

// Half-year rule (0.78): winter half-year (November to April) against summer half-year (May to October) from the same
// long daily series as the seasonal patterns (S&P 500 from 1928, DAX from 1988). The rule goes back to Bouman and Jacobsen
// (2002). One year of the analysis runs from the end of October to the end of October: first the winter, then the summer.
// Plus the comparison the rule has to pass: invested only in winter (without interest in summer) against invested
// throughout, both as return per year over all years of the analysis, without costs and taxes.
// The calculation happens here; the shipped file assets/indikatoren/halbjahr.json carries only the results
// (built with gradlew :desktop:kursmuster -Phalbjahr=<Datei>).
object Halbjahr {

    const val DATEI = "indikatoren/halbjahr.json"

    // Month in the year (0 = January) with whose end the winter begins and ends
    private const val OKTOBER = 9
    private const val APRIL = 3

    // vonJahr: year of the first November, bisJahr: year of the last October. winter, sommer: mean return of the
    // half-year in percent and how often it ended in the plus. winterVorn of jahre: years in which the winter returned more
    // than the summer after it. regelJahr, haltenJahr: return per year in percent.
    @Serializable
    data class Index(
        val id: String, val vonJahr: Int, val bisJahr: Int, val winter: Kursmuster.Wert, val sommer: Kursmuster.Wert,
        val winterVorn: Int, val jahre: Int, val regelJahr: Double, val haltenJahr: Double,
    )

    @Serializable
    data class Datei(val stand: String, val indizes: List<Index>)

    // One year of the analysis: November year, return of the winter and of the following summer in percent
    data class Jahr(val jahr: Int, val winter: Double, val sommer: Double)

    // Is the month (1 to 12) in the winter half-year?
    fun isInWinter(monat: Int): Boolean = monat >= 11 || monat <= 4

    // Years from month ends (year times 12 plus month minus 1, price), oldest first: each year needs the end of
    // October, that of the following April and that of the following October.
    fun yearsOf(enden: List<Pair<Int, Double>>): List<Jahr> {
        val kurs = enden.toMap()
        return enden.filter { it.first % 12 == OKTOBER }.mapNotNull { (m, start) ->
            val april = kurs[m + (12 - OKTOBER) + APRIL] ?: return@mapNotNull null
            val ende = kurs[m + 12] ?: return@mapNotNull null
            if (start <= 0 || april <= 0) return@mapNotNull null
            Jahr(m / 12, (april / start - 1) * 100, (ende / april - 1) * 100)
        }
    }

    private fun roundValue(v: Double): Double = Math.round(v * 100) / 100.0

    private fun valueFor(r: List<Double>): Kursmuster.Wert = Kursmuster.Wert(roundValue(r.average()), r.count { it > 0 }, r.size)

    // Return per year in percent from the returns (percent) of consecutive periods over jahre years
    fun perYear(renditen: List<Double>, jahre: Int): Double {
        if (jahre <= 0) return 0.0
        val faktor = renditen.fold(1.0) { f, r -> f * (1 + r / 100) }
        return if (faktor <= 0) -100.0 else (faktor.pow(1.0 / jahre) - 1) * 100
    }

    // Analysis of the years; null without one full year
    fun evaluate(id: String, jahre: List<Jahr>): Index? {
        if (jahre.isEmpty()) return null
        return Index(
            id, jahre.first().jahr, jahre.last().jahr + 1, valueFor(jahre.map { it.winter }), valueFor(jahre.map { it.sommer }),
            jahre.count { it.winter > it.sommer }, jahre.size,
            roundValue(perYear(jahre.map { it.winter }, jahre.size)),
            roundValue(perYear(jahre.flatMap { listOf(it.winter, it.sommer) }, jahre.size)),
        )
    }

    // Analysis of a daily series (tage: days since 1970)
    fun calculateIt(id: String, tage: LongArray, kurs: DoubleArray): Index? = evaluate(id, yearsOf(Kursmuster.monthEndValues(tage, kurs)))

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.indizes.isNotEmpty() && d.indizes.all { it.jahre > 0 && it.winter.anzahl == it.jahre && it.sommer.anzahl == it.jahre } }

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    fun index(d: Datei?, id: String): Index? = d?.indizes?.firstOrNull { it.id == id }
}
