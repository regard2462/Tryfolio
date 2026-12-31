package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Return patterns from research before and after their publication (0.78, tool „Markt schlagen“): per signal the
// average monthly return of the long-short portfolio in the sample of the study, then up to the year of
// publication and from the following year. The bundled file assets/indikatoren/anomalien.json carries only these
// averages (built with tools/daten/anomalien.py from the data set of Chen and Zimmermann, CC BY 4.0); the calculation
// happens here. US stocks, returns before costs.
object Anomalien {

    const val DATEI = "indikatoren/anomalien.json"

    // k: short code of the data set, name: designation there (English), jahr: year of publication, von/bis:
    // sample of the study. studie, zwischen, danach: average monthly return in percent; n…: months behind it.
    @Serializable
    data class Signal(
        val k: String, val name: String, val autoren: String = "", val jahr: Int, val von: Int, val bis: Int,
        val studie: Double, val danach: Double, val nStudie: Int = 0, val nDanach: Int = 0,
        val zwischen: Double? = null, val nZwischen: Int = 0,
    )

    // stand: version of the data set (JJJJ-MM), bis: last month of the returns, minMonate: minimum number of months per section
    @Serializable
    data class Datei(val stand: String, val bis: String = "", val minMonate: Int = 0, val signale: List<Signal>)

    // Average over all signals in percent per month. rueckgang: by how many percent the average after publication
    // lies below that of the studies (ratio of the averages), rueckgangZwischen the same for the time until
    // publication, only over the signals with such months. schwaecher: signals whose return afterwards was below that of
    // the study. negativ: signals with a return below zero after publication.
    data class Auswertung(
        val anzahl: Int, val studie: Double, val zwischen: Double?, val danach: Double,
        val rueckgang: Double, val rueckgangZwischen: Double?, val schwaecher: Int, val negativ: Int,
    ) {
        val anteilSchwaecher: Double get() = schwaecher * 100.0 / anzahl
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()
        ?.takeIf { d -> d.signale.isNotEmpty() && d.signale.all { it.studie.isFinite() && it.danach.isFinite() && (it.zwischen?.isFinite() ?: true) } }

    // null without signals or if the average of the studies is not above zero (a decline cannot then be stated)
    fun evaluate(signale: List<Signal>): Auswertung? {
        if (signale.isEmpty()) return null
        val studie = signale.map { it.studie }.average()
        val danach = signale.map { it.danach }.average()
        if (!(studie > 0)) return null
        val mit = signale.filter { it.zwischen != null }
        val zwischen = if (mit.isEmpty()) null else mit.mapNotNull { it.zwischen }.average()
        val studieMit = if (mit.isEmpty()) null else mit.map { it.studie }.average()
        return Auswertung(
            anzahl = signale.size, studie = studie, zwischen = zwischen, danach = danach,
            rueckgang = (1 - danach / studie) * 100,
            rueckgangZwischen = if (zwischen != null && studieMit != null && studieMit > 0) (1 - zwischen / studieMit) * 100 else null,
            schwaecher = signale.count { it.danach < it.studie }, negativ = signale.count { it.danach < 0 },
        )
    }

    // Smallest and largest value of both axes of the scatter plot (study and afterwards), zero included
    fun spreadOf(signale: List<Signal>): Pair<Double, Double> {
        val lo = minOf(0.0, signale.minOfOrNull { minOf(it.studie, it.danach) } ?: 0.0)
        val hi = maxOf(0.0, signale.maxOfOrNull { maxOf(it.studie, it.danach) } ?: 0.0)
        return lo to if (hi - lo < 1e-9) lo + 1 else hi
    }

    // The signal whose point (studie, danach) is closest to the location (x, y) in axis units. breiteZuHoehe:
    // aspect ratio of the drawing area, so that the distance counts as it looks on the screen.
    fun nearestSignal(signale: List<Signal>, x: Double, y: Double, breiteZuHoehe: Double = 1.0): Signal? =
        signale.minByOrNull { ((it.studie - x) * breiteZuHoehe).let { dx -> dx * dx } + (it.danach - y) * (it.danach - y) }

    val datei: Datei? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }
}
