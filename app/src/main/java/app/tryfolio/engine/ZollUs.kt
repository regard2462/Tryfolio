package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// Effektiver US-Zollsatz auf Einfuhren je Herkunftsland nach ETRX (CC BY 4.0, Zahlen des US Census Bureau): berechneter Zoll
// geteilt durch Zollwert, ohne Anti-Dumping- und Ausgleichszoelle. globus/zoll-us.json (tools/daten/etrx_zoll.py) traegt je
// Land den Satz der letzten drei Monate und den der drei Monate ein Jahr davor, in Prozent.
object ZollUs {

    const val DATEI = "globus/zoll-us.json"
    const val SEITE = "https://etrxindex.com"
    // Zahl der Monate, ueber die der Satz gemittelt ist
    const val MONATE = 3

    class Eintrag(val jetzt: Double, val davor: Double)

    class Datei(val stand: String, val bezug: String, val alle: Eintrag, val laender: Map<String, Eintrag>)

    fun lesen(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.tag(it) != null } ?: return null
        val bezug = (w["bezug"] as? JsonPrimitive)?.content?.takeIf { Regex("\\d{4}-(0[1-9]|1[0-2])").matches(it) } ?: return null
        fun eintrag(v: Any?): Eintrag? {
            val a = v as? JsonArray ?: return null
            if (a.size != 2) return null
            fun d(i: Int) = (a[i] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }
            return Eintrag(d(0) ?: return null, d(1) ?: return null)
        }
        val alle = eintrag(w["us"]) ?: return null
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Eintrag>()
        for ((a3, v) in l) aus[a3] = eintrag(v) ?: return null
        if (aus.isEmpty()) null else Datei(stand, bezug, alle, aus)
    }.getOrNull()

    fun fuer(d: Datei, a3: String): Eintrag? = d.laender[a3]

    fun bezugJahr(d: Datei): Int = d.bezug.substring(0, 4).toInt()
    fun bezugMonat(d: Datei): Int = d.bezug.substring(5, 7).toInt()
}
