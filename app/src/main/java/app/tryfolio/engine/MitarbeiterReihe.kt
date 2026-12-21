package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

// Number of employees of a company over the years from Wikidata (CC0, property P1128 with point in time P585). The SEC
// does not carry the number as an XBRL item, so the series comes from there. An entry only counts if its ticker on
// the exchange (P414 with P249) matches the stock's symbol; so no number of a different company with the same name slips in.
object MitarbeiterReihe {

    class Punkt(val jahr: Int, val anzahl: Long)

    private val json = Json { ignoreUnknownKeys = true }

    private fun norm(s: String) = s.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    // Ticker of the stock without exchange suffix ("SAP.DE" -> "SAP"); "BRK-B" and "BRK.B" become equal
    fun tickerOf(symbol: String): Set<String> {
        val s = symbol.trim()
        val ohne = if (s.contains('.') && s.substringAfterLast('.').length >= 2) s.substringBeforeLast('.') else s
        return setOf(norm(s), norm(ohne)).filter { it.isNotEmpty() }.toSet()
    }

    private fun listOfItems(o: JsonObject?, k: String): List<JsonObject> = (o?.get(k) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun valueFor(snak: JsonObject?): JsonObject? = (snak?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject

    private fun tickersOfClaims(claims: JsonObject): List<String> {
        val aus = ArrayList<String>()
        for (st in listOfItems(claims, "P414")) {
            val q = (st["qualifiers"] as? JsonObject)?.get("P249") as? JsonArray ?: continue
            q.forEach { s -> ((s as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull?.let { aus += norm(it) } }
        }
        for (st in listOfItems(claims, "P249")) {
            ((st["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull?.let { aus += norm(it) }
        }
        return aus
    }

    // Response of wbgetentities (props=claims): series of the first entry in the order whose ticker matches the symbol.
    // Per year the last statement counts; without at least two years null.
    fun readFrom(antwort: String, reihenfolge: List<String>, symbol: String): List<Punkt>? = runCatching {
        val e = json.parseToJsonElement(antwort) as JsonObject
        val eintraege = e["entities"] as JsonObject
        val gesucht = tickerOf(symbol)
        for (id in reihenfolge) {
            val claims = (eintraege[id] as? JsonObject)?.get("claims") as? JsonObject ?: continue
            if (tickersOfClaims(claims).none { it in gesucht }) continue
            val punkte = HashMap<Int, Long>()
            for (st in listOfItems(claims, "P1128")) {
                val menge = valueFor(st["mainsnak"] as? JsonObject)?.get("amount")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong() ?: continue
                if (menge <= 0) continue
                val zeit = (st["qualifiers"] as? JsonObject)?.get("P585") as? JsonArray
                val z = valueFor(zeit?.firstOrNull() as? JsonObject)?.get("time")?.jsonPrimitive?.contentOrNull
                val jahr = z?.let { Regex("^[+-]?(\\d{4})").find(it)?.groupValues?.get(1)?.toIntOrNull() } ?: continue
                punkte[jahr] = menge
            }
            val reihe = punkte.map { Punkt(it.key, it.value) }.sortedBy { it.jahr }
            return@runCatching reihe.takeIf { it.size >= 2 }
        }
        null
    }.getOrNull()
}
