package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// US money market funds in dollar liquidity [0.88]: assets of all money market funds, share of repurchase agreements (repo) and
// of government bonds (Treasuries). The figures come from the funds' monthly filings with the SEC (Form N-MFP). The app does not read them
// from the SEC's zips (ten MB per month, 330 filings), but from the finished monthly series of the Office of Financial Research of the
// US Department of the Treasury (Short-term Funding Monitor, dataset "mmf", without a key): three small series, about 5 KB.
object Geldmarktfonds {
    const val SEITE = "https://www.financialresearch.gov/short-term-funding-monitor/datasets/mmf/"
    const val GESAMT = "MMF-MMF_TOT-M"
    const val REPO = "MMF-MMF_RP_TOT-M"
    const val TREASURY = "MMF-MMF_T_TOT-M"

    // Month end (YYYY-MM-DD) and amounts in billions of dollars; vorMrd: total assets of the previous month.
    data class Stand(val datum: String, val gesamtMrd: Double, val repoMrd: Double, val treasuryMrd: Double, val vorMrd: Double?) {
        val repoAnteil: Double get() = repoMrd / gesamtMrd * 100.0
        val treasuryAnteil: Double get() = treasuryMrd / gesamtMrd * 100.0
        val aenderungMrd: Double? get() = vorMrd?.let { gesamtMrd - it }
    }

    fun addressFrom(ab: String): String =
        "https://data.financialresearch.gov/v1/series/multifull?mnemonics=$GESAMT,$REPO,$TREASURY&start_date=$ab"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun seriesOf(wurzel: JsonObject, name: String): List<Pair<String, Double>> {
        val a = (wurzel[name] as? JsonObject)?.get("timeseries")?.jsonObject?.get("aggregation") as? JsonArray ?: return emptyList()
        return a.mapNotNull { p ->
            val z = (p as? JsonArray) ?: return@mapNotNull null
            val d = (z.getOrNull(0) as? JsonPrimitive)?.content ?: return@mapNotNull null
            val w = (z.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            d to w
        }
    }

    // Latest month for which all three series have a value; null if that is not the case or the assets are not consistent
    // (repo and Treasuries together must not exceed total assets).
    fun readFrom(text: String): Stand? = runCatching {
        val w = json.parseToJsonElement(text).jsonObject
        val g = seriesOf(w, GESAMT).toMap()
        val r = seriesOf(w, REPO).toMap()
        val t = seriesOf(w, TREASURY).toMap()
        val datum = g.keys.filter { it in r && it in t }.maxOrNull() ?: return null
        val gesamt = g.getValue(datum) / 1e9
        val repo = r.getValue(datum) / 1e9
        val tr = t.getValue(datum) / 1e9
        if (gesamt <= 0.0 || repo < 0.0 || tr < 0.0 || repo + tr > gesamt * 1.001) return null
        val vor = g.keys.filter { it < datum }.maxOrNull()?.let { g.getValue(it) / 1e9 }
        Stand(datum, gesamt, repo, tr, vor)
    }.getOrNull()
}
