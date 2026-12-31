package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Grey and black list of the FATF (Financial Action Task Force against money laundering and terrorist financing) per country:
// globus/fatf.json (tools/daten/fatf_listen.py). Only countries that are on one of the lists have a level.
object LaenderFatf {

    const val DATEI = "globus/fatf.json"
    const val SEITE = "https://www.fatf-gafi.org/"

    // GRAU: increased monitoring. SCHWARZ_SORGFALT: call for enhanced due diligence. SCHWARZ_GEGENMASSNAHMEN: call for counter-measures.
    enum class Stufe(val nummer: Int) { GRAU(1), SCHWARZ_SORGFALT(2), SCHWARZ_GEGENMASSNAHMEN(3) }

    // url: the page of the grey list of this state (FATF source citation: title, month and year, address)
    class Datei(val stand: String, val url: String, val laender: Map<String, Stufe>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val url = (w["url"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("https://www.fatf-gafi.org/") } ?: SEITE
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Stufe>()
        for ((a3, v) in l) {
            val n = (v as? JsonPrimitive)?.intOrNull ?: return null
            aus[a3] = Stufe.entries.firstOrNull { it.nummer == n } ?: return null
        }
        if (aus.isEmpty()) null else Datei(stand, url, aus)
    }.getOrNull()

    fun forItem(d: Datei, a3: String): Stufe? = d.laender[a3]
}
