package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.ln
import kotlin.math.sqrt

// DVOL (0.88): Volatilitaetsindex der Boerse Deribit fuer Bitcoin und Ether, die aus Optionspreisen abgeleitete erwartete
// Schwankung der naechsten 30 Tage aufs Jahr gerechnet (in %). Dazu die realisierte Schwankung der letzten 30 Tage aus den
// Tagesschlusskursen des unbefristeten Kontrakts. Die Bedingungen von Deribit erlauben Marktdaten nur zum persoenlichen
// Gebrauch: Die App ruft auf dem Geraet ab, zeigt an und speichert nichts (market/KryptoAbrufe.kt, nur Arbeitsspeicher).
object KryptoDvol {

    private const val API = "https://www.deribit.com/api/v2/public"
    const val TAGE = 30
    private const val JAHRESTAGE = 365.0

    // DVOL gibt es nur fuer diese beiden Werte
    fun waehrung(basis: String?): String? = basis?.takeIf { it == "BTC" || it == "ETH" }

    // Erwartete (DVOL) und realisierte Schwankung in % p. a.; realisiert fehlt bei zu kurzer Kursreihe
    data class Stand(val dvol: Double, val realisiert: Double?)

    fun dvolAdresse(basis: String, von: Long, bis: Long) =
        "$API/get_volatility_index_data?currency=$basis&resolution=86400&start_timestamp=$von&end_timestamp=$bis"

    fun kursAdresse(basis: String, von: Long, bis: Long) =
        "$API/get_tradingview_chart_data?instrument_name=$basis-PERPETUAL&resolution=1D&start_timestamp=$von&end_timestamp=$bis"

    private fun objekt(json: String): JsonObject? = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull()

    private fun zahl(e: kotlinx.serialization.json.JsonElement?): Double? = (e as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() }

    // Tageskerzen [Zeit, Eroeffnung, Hoch, Tief, Schluss] des Index: Schluss je Tag (Zeit in ms), aelteste zuerst
    fun dvolLesen(json: String): List<Pair<Long, Double>> {
        val daten = ((objekt(json)?.get("result") as? JsonObject)?.get("data") as? JsonArray).orEmpty()
        return daten.mapNotNull { e ->
            val k = e as? JsonArray ?: return@mapNotNull null
            val zeit = zahl(k.getOrNull(0))?.toLong() ?: return@mapNotNull null
            val schluss = zahl(k.getOrNull(4))?.takeIf { it > 0 } ?: return@mapNotNull null
            zeit to schluss
        }.sortedBy { it.first }
    }

    // Schlusskurse je Tag (Zeit in ms), aelteste zuerst
    fun kurseLesen(json: String): List<Pair<Long, Double>> {
        val r = objekt(json)?.get("result") as? JsonObject ?: return emptyList()
        val zeiten = (r["ticks"] as? JsonArray).orEmpty()
        val schluss = (r["close"] as? JsonArray).orEmpty()
        if (zeiten.size != schluss.size) return emptyList()
        return zeiten.indices.mapNotNull { i ->
            val z = zahl(zeiten[i])?.toLong() ?: return@mapNotNull null
            val k = zahl(schluss[i])?.takeIf { it > 0 } ?: return@mapNotNull null
            z to k
        }.sortedBy { it.first }
    }

    // Realisierte Schwankung: Standardabweichung der taeglichen logarithmischen Renditen der letzten tage Tage, aufs Jahr
    // gerechnet (Wurzel aus 365) in %. Mindestens 20 Renditen, sonst null.
    fun realisiert(kurse: List<Pair<Long, Double>>, tage: Int = TAGE): Double? {
        val k = kurse.takeLast(tage + 1)
        if (k.size < 21) return null
        val r = (1 until k.size).map { ln(k[it].second / k[it - 1].second) }
        val mittel = r.average()
        val varianz = r.sumOf { (it - mittel) * (it - mittel) } / (r.size - 1)
        return sqrt(varianz) * sqrt(JAHRESTAGE) * 100.0
    }

    fun stand(dvol: List<Pair<Long, Double>>, kurse: List<Pair<Long, Double>>): Stand? {
        val d = dvol.lastOrNull()?.second ?: return null
        return Stand(d, realisiert(kurse))
    }
}
