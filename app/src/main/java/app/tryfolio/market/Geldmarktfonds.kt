package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// Geldmarktfonds der USA in der Dollar-Liquiditaet [0.88]: Vermoegen aller Geldmarktfonds, Anteil der Rueckkaufvereinbarungen (Repo) und
// der Staatsanleihen (Treasuries). Die Zahlen stammen aus den Monatsmeldungen der Fonds an die SEC (Form N-MFP). Die App liest sie nicht
// aus den Zips der SEC (zehn MB je Monat, 330 Meldungen), sondern aus den fertigen Monatsreihen des Office of Financial Research des
// US-Finanzministeriums (Short-term Funding Monitor, Datensatz "mmf", ohne Schluessel): drei kleine Reihen, rund 5 KB.
object Geldmarktfonds {
    const val SEITE = "https://www.financialresearch.gov/short-term-funding-monitor/datasets/mmf/"
    const val GESAMT = "MMF-MMF_TOT-M"
    const val REPO = "MMF-MMF_RP_TOT-M"
    const val TREASURY = "MMF-MMF_T_TOT-M"

    // Monatsende (JJJJ-MM-TT) und Betraege in Milliarden Dollar; vorMrd: Gesamtvermoegen des Vormonats.
    data class Stand(val datum: String, val gesamtMrd: Double, val repoMrd: Double, val treasuryMrd: Double, val vorMrd: Double?) {
        val repoAnteil: Double get() = repoMrd / gesamtMrd * 100.0
        val treasuryAnteil: Double get() = treasuryMrd / gesamtMrd * 100.0
        val aenderungMrd: Double? get() = vorMrd?.let { gesamtMrd - it }
    }

    fun adresse(ab: String): String =
        "https://data.financialresearch.gov/v1/series/multifull?mnemonics=$GESAMT,$REPO,$TREASURY&start_date=$ab"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun reihe(wurzel: JsonObject, name: String): List<Pair<String, Double>> {
        val a = (wurzel[name] as? JsonObject)?.get("timeseries")?.jsonObject?.get("aggregation") as? JsonArray ?: return emptyList()
        return a.mapNotNull { p ->
            val z = (p as? JsonArray) ?: return@mapNotNull null
            val d = (z.getOrNull(0) as? JsonPrimitive)?.content ?: return@mapNotNull null
            val w = (z.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            d to w
        }
    }

    // Juengster Monat, fuer den alle drei Reihen einen Wert haben; null, wenn das nicht der Fall ist oder das Vermoegen nicht stimmig ist
    // (Repo und Treasuries zusammen duerfen das Gesamtvermoegen nicht uebersteigen).
    fun lesen(text: String): Stand? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val g = reihe(w, GESAMT).toMap()
        val r = reihe(w, REPO).toMap()
        val t = reihe(w, TREASURY).toMap()
        val datum = g.keys.filter { it in r && it in t }.maxOrNull() ?: return null
        val gesamt = g.getValue(datum) / 1e9
        val repo = r.getValue(datum) / 1e9
        val tr = t.getValue(datum) / 1e9
        if (gesamt <= 0.0 || repo < 0.0 || tr < 0.0 || repo + tr > gesamt * 1.001) return null
        val vor = g.keys.filter { it < datum }.maxOrNull()?.let { g.getValue(it) / 1e9 }
        Stand(datum, gesamt, repo, tr, vor)
    }.getOrNull()
}
