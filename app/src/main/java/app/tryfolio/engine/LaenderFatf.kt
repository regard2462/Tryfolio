package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Graue und schwarze Liste der FATF (Financial Action Task Force gegen Geldwaesche und Terrorfinanzierung) je Land:
// globus/fatf.json (tools/daten/fatf_listen.py). Nur Laender, die auf einer der Listen stehen, haben eine Stufe.
object LaenderFatf {

    const val DATEI = "globus/fatf.json"
    const val SEITE = "https://www.fatf-gafi.org/"

    // GRAU: verstaerkte Ueberwachung. SCHWARZ_SORGFALT: Aufruf zu verstaerkter Sorgfalt. SCHWARZ_GEGENMASSNAHMEN: Aufruf zu Gegenmassnahmen.
    enum class Stufe(val nummer: Int) { GRAU(1), SCHWARZ_SORGFALT(2), SCHWARZ_GEGENMASSNAHMEN(3) }

    // url: die Seite der grauen Liste dieses Stands (Quellenangabe der FATF: Titel, Monat und Jahr, Adresse)
    class Datei(val stand: String, val url: String, val laender: Map<String, Stufe>)

    fun lesen(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.tag(it) != null } ?: return null
        val url = (w["url"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("https://www.fatf-gafi.org/") } ?: SEITE
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Stufe>()
        for ((a3, v) in l) {
            val n = (v as? JsonPrimitive)?.intOrNull ?: return null
            aus[a3] = Stufe.entries.firstOrNull { it.nummer == n } ?: return null
        }
        if (aus.isEmpty()) null else Datei(stand, url, aus)
    }.getOrNull()

    fun fuer(d: Datei, a3: String): Stufe? = d.laender[a3]
}
