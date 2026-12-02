package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// ND-GAIN Country Index der University of Notre Dame: wie verwundbar ein Land gegenueber dem Klimawandel ist und wie bereit
// es zur Anpassung ist. Das Geraet laedt die Daten von der Quelle und speichert sie als Datei dieser Schnittstelle
// (market/NdGainAbruf.kt). Werte von 0 bis 100, hoeher ist besser, nur bei der Verwundbarkeit ist niedriger besser.
object LaenderNdGain {

    const val SEITE = "https://gain.nd.edu/our-work/country-index/"

    class Eintrag(val gesamt: Double, val verwundbarkeit: Double, val bereitschaft: Double, val gesamtVor: Double?)

    class Datei(val stand: String, val jahr: Int, val vor: Int, val laender: Map<String, Eintrag>)

    fun lesen(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.tag(it) != null } ?: return null
        val jahr = (w["jahr"] as? JsonPrimitive)?.intOrNull ?: return null
        val vor = (w["vor"] as? JsonPrimitive)?.intOrNull ?: return null
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Eintrag>()
        for ((a3, v) in l) {
            val a = v as? JsonArray ?: return null
            if (a.size < 4) return null
            fun d(i: Int) = (a[i] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it in 0.0..100.0 }
            val vorher = if (a[3] is JsonNull) null else d(3) ?: return null
            aus[a3] = Eintrag(d(0) ?: return null, d(1) ?: return null, d(2) ?: return null, vorher)
        }
        if (aus.isEmpty()) null else Datei(stand, jahr, vor, aus)
    }.getOrNull()

    // Datei im Schema von lesen: {"stand","schema","jahr","vor","l":{A3:[Gesamtwert,Verwundbarkeit,Bereitschaft,Gesamtwert vor]}}
    fun schreiben(d: Datei): String = buildJsonObject {
        put("stand", d.stand)
        put("schema", 1)
        put("jahr", d.jahr)
        put("vor", d.vor)
        put("l", buildJsonObject {
            for ((a3, e) in d.laender) put(a3, buildJsonArray {
                add(JsonPrimitive(e.gesamt)); add(JsonPrimitive(e.verwundbarkeit)); add(JsonPrimitive(e.bereitschaft))
                add(e.gesamtVor?.let { JsonPrimitive(it) } ?: JsonNull)
            })
        })
    }.toString()

    fun fuer(d: Datei, a3: String): Eintrag? = d.laender[a3]

    class Platz(val rang: Int, val von: Int)

    // Platz 1 hat den hoechsten Gesamtwert; gleiche Werte teilen den Platz
    fun platz(d: Datei, a3: String): Platz? {
        val w = d.laender[a3]?.gesamt ?: return null
        return Platz(1 + d.laender.values.count { it.gesamt > w + 1e-9 }, d.laender.size)
    }

    // Veraenderung des Gesamtwerts gegenueber dem Vergleichsjahr in Punkten
    fun aenderung(e: Eintrag): Double? = e.gesamtVor?.let { e.gesamt - it }
}
