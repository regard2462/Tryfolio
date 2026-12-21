package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Armed conflicts per country and year since 1946 according to the UCDP/PRIO Armed Conflict Dataset (CC BY 4.0), bundled in
// globus/konflikte-reihe.json (tools/daten/ucdp_reihe.py). Supplements konflikte.json, which only knows the last year.
// Level: 0 no conflict in the year, 1 = 25 to 999 battle deaths, 2 = from 1000 (war).
//
// Interface for other evaluations: lesen(text).laender[ISO3] delivers level and number of conflicts per year from von.
object KonfliktReihe {

    const val DATEI = "globus/konflikte-reihe.json"
    const val SEITE = "https://ucdp.uu.se/downloads/"

    class Land(val stufen: List<Int>, val anzahl: List<Int>)

    class Datei(val stand: String, val version: String, val von: Int, val bis: Int, val laender: Map<String, Land>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val version = (w["v"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return null
        val von = (w["a"] as? JsonPrimitive)?.intOrNull ?: return null
        val bis = (w["bis"] as? JsonPrimitive)?.intOrNull ?: return null
        val n = bis - von + 1
        if (n < 10) return null
        val aus = LinkedHashMap<String, Land>()
        (w["l"] as? JsonObject)?.forEach { (k, v) ->
            val o = v as? JsonObject ?: return null
            val s = (o["s"] as? JsonPrimitive)?.content ?: return null
            if (s.length != n || s.any { it !in '0'..'2' }) return null
            val a = (o["n"] as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: return null } ?: return null
            if (a.size != n) return null
            aus[k] = Land(s.map { it - '0' }, a)
        }
        if (aus.isEmpty()) null else Datei(stand, version, von, bis, aus)
    }.getOrNull()

    // Metrics of one country
    // jahreMitKonflikt: years with level 1 or 2; kriegsjahre: years with level 2; aktivSeit: start of the unbroken run up
    // to the last year of the data (null if there was no conflict in the last year); laengste: duration, first and last year of the
    // longest unbroken run; letztesJahr: last year with a conflict, if none is ongoing any more
    class Kennzahlen(
        val jahre: Int, val jahreMitKonflikt: Int, val kriegsjahre: Int, val aktivSeit: Int?,
        val laengste: Triple<Int, Int, Int>?, val letztesJahr: Int?,
    )

    fun metricsFor(d: Datei, l: Land): Kennzahlen {
        val n = d.bis - d.von + 1
        val mit = l.stufen.count { it > 0 }
        val krieg = l.stufen.count { it == 2 }
        var aktivSeit: Int? = null
        if (l.stufen.last() > 0) {
            var i = n - 1
            while (i > 0 && l.stufen[i - 1] > 0) i--
            aktivSeit = d.von + i
        }
        // Longest run; on a tie the more recent one
        var best: Triple<Int, Int, Int>? = null
        var start = -1
        for (i in 0..n) {
            val aktiv = i < n && l.stufen[i] > 0
            if (aktiv && start < 0) start = i
            if (!aktiv && start >= 0) {
                val dauer = i - start
                val b = best
                if (b == null || dauer >= b.first) best = Triple(dauer, d.von + start, d.von + i - 1)
                start = -1
            }
        }
        val letztes = l.stufen.indexOfLast { it > 0 }.takeIf { it >= 0 }?.let { d.von + it }
        return Kennzahlen(n, mit, krieg, aktivSeit, best, if (aktivSeit == null) letztes else null)
    }
}
