package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Country risk premium and total equity risk premium per country by Aswath Damodaran (NYU Stern, free use with
// attribution): globus/laenderpraemie.json (tools/daten/damodaran_laender.py). The premium is the extra that investors
// demand for stocks in a country over a mature market, derived from the sovereign rating.
object LaenderPraemie {

    const val DATEI = "globus/laenderpraemie.json"
    const val SEITE = "https://pages.stern.nyu.edu/~adamodar/New_Home_Page/datahistory.html"

    // Percentage values; geschaetzt: country without a sovereign rating, Damodaran estimates it from a risk score of a data provider
    class Eintrag(val laenderPraemie: Double, val aktienPraemie: Double, val ausfallAufschlag: Double, val geschaetzt: Boolean)

    class Datei(val stand: String, val bezug: String, val reife: Double, val us: Double, val laender: Map<String, Eintrag>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val bezug = (w["bezug"] as? JsonPrimitive)?.content?.takeIf { Regex("\\d{4}-(0[1-9]|1[0-2])").matches(it) } ?: return null
        val reife = (w["reife"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val us = (w["us"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Eintrag>()
        for ((a3, v) in l) {
            val a = v as? JsonArray ?: return null
            if (a.size < 4) return null
            fun d(i: Int) = (a[i] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }
            aus[a3] = Eintrag(d(0) ?: return null, d(1) ?: return null, d(2) ?: return null, (a[3] as? JsonPrimitive)?.intOrNull == 1)
        }
        if (aus.isEmpty()) null else Datei(stand, bezug, reife, us, aus)
    }.getOrNull()

    fun forItem(d: Datei, a3: String): Eintrag? = d.laender[a3]

    // Year and month of the update from "2026-01"
    fun referenceYear(d: Datei): Int = d.bezug.substring(0, 4).toInt()
    fun referenceMonth(d: Datei): Int = d.bezug.substring(5, 7).toInt()
}
