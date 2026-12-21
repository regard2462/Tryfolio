package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// Real house prices since 1975 [0.78]: International House Price Database of the Federal Reserve Bank of Dallas, quarterly,
// real house prices (RHPI) and real disposable income (RPDI) per country. The file globus/hauspreise.json
// (tools/daten/historie.py) carries the index values in hundredths. The display only states numbers, no judgement.
object Hauspreise {

    const val DATEI = "globus/hauspreise.json"

    // preis and einkommen: index values, one value per quarter from Datei.ab
    class Land(val a3: String, val preis: List<Double>, val einkommen: List<Double>)

    // ab and bis: first and last quarter like "1975Q1"
    class Datei(val stand: String, val ab: String, val bis: String, val laender: Map<String, Land>, val zitat: List<String>, val hinweis: String)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val ab = (w["ab"] as? JsonPrimitive)?.content?.takeIf { quarterOf(it) != null } ?: return null
        val bis = (w["bis"] as? JsonPrimitive)?.content?.takeIf { quarterOf(it) != null } ?: return null
        val zitat = (w["zitat"] as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()
        val hinweis = (w["hinweis"] as? JsonPrimitive)?.content.orEmpty()
        val l = w["l"] as? JsonObject ?: return null
        val n = countOf(ab, bis)
        val aus = LinkedHashMap<String, Land>()
        for ((k, v) in l) {
            val o = v.jsonObject
            val p = (o["p"] as? JsonArray)?.map { (it as JsonPrimitive).doubleOrNull?.div(100.0) ?: return null } ?: return null
            val e = (o["e"] as? JsonArray)?.map { (it as JsonPrimitive).doubleOrNull?.div(100.0) ?: return null } ?: return null
            if (p.size != n || e.size != n || p.any { it <= 0.0 } || e.any { it <= 0.0 }) return null
            aus[k] = Land(k, p, e)
        }
        if (aus.isEmpty()) null else Datei(stand, ab, bis, aus, zitat, hinweis)
    }.getOrNull()

    // "1975Q1" to (year, quarter); null for any other form
    fun quarterOf(s: String): Pair<Int, Int>? {
        if (s.length != 6 || s[4] != 'Q') return null
        val j = s.substring(0, 4).toIntOrNull() ?: return null
        val q = s[5].digitToIntOrNull() ?: return null
        return if (q in 1..4) j to q else null
    }

    // Number of quarters from ab to bis inclusive
    fun countOf(ab: String, bis: String): Int {
        val a = quarterOf(ab) ?: return 0
        val b = quarterOf(bis) ?: return 0
        return (b.first - a.first) * 4 + (b.second - a.second) + 1
    }

    // Quarter number i of the series (0 = first) as year and quarter
    fun quarterAt(d: Datei, i: Int): Pair<Int, Int> {
        val a = quarterOf(d.ab)!!
        val k = a.first * 4 + (a.second - 1) + i
        return (k / 4) to (k % 4 + 1)
    }

    // Key figures of a country: aenderung = real change of house prices from the first to the last quarter (percent);
    // abweichung = price-to-income ratio in the last quarter against the mean of all quarters (percent, positive: above).
    class Kern(val aenderung: Double, val abweichung: Double, val ab: Pair<Int, Int>, val bis: Pair<Int, Int>)

    fun ratioOf(l: Land): List<Double> = l.preis.indices.map { l.preis[it] / l.einkommen[it] }

    fun coreOf(d: Datei, l: Land): Kern {
        val v = ratioOf(l)
        val schnitt = v.sum() / v.size
        return Kern(
            aenderung = (l.preis.last() / l.preis.first() - 1.0) * 100.0,
            abweichung = (v.last() / schnitt - 1.0) * 100.0,
            ab = quarterAt(d, 0), bis = quarterAt(d, l.preis.size - 1),
        )
    }

    // Both curves set to 100 in the first quarter (index in percent of the starting level)
    fun rebaseTo100(reihe: List<Double>): List<Double> = reihe.map { it / reihe.first() * 100.0 }
}
