package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// Effective US tariff rate on imports per country of origin according to ETRX (CC BY 4.0, figures of the US Census Bureau): calculated duty
// divided by customs value, without anti-dumping and countervailing duties. globus/zoll-us.json (tools/daten/etrx_zoll.py) carries per
// country the rate of the last three months and that of the three months one year before, in percent.
object ZollUs {

    const val DATEI = "globus/zoll-us.json"
    const val SEITE = "https://etrxindex.com"
    // Number of months over which the rate is averaged
    const val MONATE = 3

    class Eintrag(val jetzt: Double, val davor: Double)

    class Datei(val stand: String, val bezug: String, val alle: Eintrag, val laender: Map<String, Eintrag>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val bezug = (w["bezug"] as? JsonPrimitive)?.content?.takeIf { Regex("\\d{4}-(0[1-9]|1[0-2])").matches(it) } ?: return null
        fun entryFor(v: Any?): Eintrag? {
            val a = v as? JsonArray ?: return null
            if (a.size != 2) return null
            fun d(i: Int) = (a[i] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }
            return Eintrag(d(0) ?: return null, d(1) ?: return null)
        }
        val alle = entryFor(w["us"]) ?: return null
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Eintrag>()
        for ((a3, v) in l) aus[a3] = entryFor(v) ?: return null
        if (aus.isEmpty()) null else Datei(stand, bezug, alle, aus)
    }.getOrNull()

    fun forItem(d: Datei, a3: String): Eintrag? = d.laender[a3]

    fun referenceYear(d: Datei): Int = d.bezug.substring(0, 4).toInt()
    fun referenceMonth(d: Datei): Int = d.bezug.substring(5, 7).toInt()
}
