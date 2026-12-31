package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

// Recession signs of the world (0.69): three US series from FRED (CSV without key, only displayed to the user). Yield curve
// and Sahm rule are shown by the world overview with the value of the early warning (yieldCurveDisplay, sahmDisplay); the FRED series
// for them remain the remembered fallback without network.
// T10Y3M: 10-year minus 3-month yield in percentage points (daily).
// SAHMREALTIME: Sahm rule in percentage points (monthly), threshold 0.5.
// RECPROUSM156N: estimated recession probability in percent (monthly), model by Chauvet and Piger.
object WeltRezession {
    const val ZINSKURVE = "T10Y3M"
    const val SAHM = "SAHMREALTIME"
    const val WAHRSCHEINLICHKEIT = "RECPROUSM156N"

    // Threshold of the Sahm rule in percentage points
    const val SCHWELLE_SAHM = 0.5

    const val GUELTIG_MS = 24 * 3_600_000L

    // tag: days since 1970 (timestamp of the value at FRED)
    @Serializable
    data class Wert(val tag: Long, val wert: Double)

    @Serializable
    data class Daten(val abgerufen: Long = 0L, val zinskurve: Wert? = null, val sahm: Wert? = null, val wahrscheinlichkeit: Wert? = null) {
        val leer: Boolean get() = zinskurve == null && sahm == null && wahrscheinlichkeit == null
    }

    fun addressFrom(reihe: String, von: LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$reihe&cosd=$von"

    // Last value of a FRED CSV
    fun lastValueOf(csv: String): Wert? = Fruehindikatoren.parseFredSeries(csv).lastOrNull()?.let { Wert(it.first, it.second) }

    fun isOutdated(d: Daten?, jetzt: Long) = d == null || jetzt - d.abgerufen >= GUELTIG_MS || jetzt < d.abgerufen

    // Missing values remain from the last state.
    fun joinTogether(neu: Daten, alt: Daten?) = Daten(
        neu.abgerufen, neu.zinskurve ?: alt?.zinskurve, neu.sahm ?: alt?.sahm, neu.wahrscheinlichkeit ?: alt?.wahrscheinlichkeit,
    )

    // Yield curve and Sahm rule in the world overview: value and traffic light of the early warning sign of the sentiment, so that both
    // places show the same number in the same color. Without the early warning sign (no network since start) the remembered
    // FRED value: Sahm with the thresholds of the early warning, the yield curve yellow below zero and otherwise without color, because the
    // early warning rule needs the history of the last 18 months.
    // tag: days since 1970 of the value shown
    data class Anzeige(val wert: Double, val tag: Long, val ampel: Fruehwarnung.Ampel?, val ausFruehwarnung: Boolean)

    private fun moodFromSignal(fw: List<Fruehwarnung.Zeichen>, schluessel: String): Anzeige? {
        val z = fw.firstOrNull { it.schluessel == schluessel } ?: return null
        val t = z.verlauf.lastOrNull()?.first ?: return null
        return Anzeige(z.wert, Math.floorDiv(t, 86_400_000L), z.ampel, true)
    }

    fun yieldCurveDisplay(fw: List<Fruehwarnung.Zeichen>, d: Daten?): Anzeige? =
        moodFromSignal(fw, Fruehwarnung.ZINSKURVE)
            ?: d?.zinskurve?.let { Anzeige(it.wert, it.tag, if (it.wert < 0) Fruehwarnung.Ampel.GELB else null, false) }

    fun sahmDisplay(fw: List<Fruehwarnung.Zeichen>, d: Daten?): Anzeige? =
        moodFromSignal(fw, Fruehwarnung.SAHM) ?: d?.sahm?.let { Anzeige(it.wert, it.tag, Fruehwarnung.sahmTrafficLight(it.wert), false) }

    private val json = Json { ignoreUnknownKeys = true }
    fun writeOut(d: Daten): String = json.encodeToString(Daten.serializer(), d)
    fun parseStoredState(text: String): Daten? = runCatching { json.decodeFromString(Daten.serializer(), text) }.getOrNull()?.takeIf { !it.leer }
}
