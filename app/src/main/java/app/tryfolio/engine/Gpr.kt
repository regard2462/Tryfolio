package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

// Geopolitical Risk Index (Caldara and Iacoviello, CC BY): share of a month's newspaper articles that mention geopolitical
// tensions, threats and acts. The file indikatoren/gpr.json (tools/daten/gpr.py) carries the values of the
// source; classification and rank are computed by this component. 100 corresponds to the mean of the years 1985 to 2019.
//
// Interface for other analyses: lesen(text) returns the series h (historical from 1900, three newspapers), g (from 1985,
// ten newspapers), t (threats), d (acts) and per country lm (months from 1985) and lj (annual means from 1900).
object Gpr {

    const val DATEI = "indikatoren/gpr.json"
    const val SEITE = "https://www.matteoiacoviello.com/gpr.htm"

    // Country index: annual means, historical
    class Jahre(val von: Int, val werte: List<Double?>) {
        val bis: Int get() = von + werte.size - 1
    }

    class Datei(
        val stand: String, val zitat: String,
        val h: Monatsreihe, val g: Monatsreihe, val t: Monatsreihe, val d: Monatsreihe,
        val lm: Map<String, Monatsreihe>, val lj: Map<String, Jahre>,
    )

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val zitat = ((w["quelle"] as? JsonObject)?.get("zitat") as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return null
        val h = Monatsreihe.readFrom(w["h"] as? JsonObject) ?: return null
        val g = Monatsreihe.readFrom(w["g"] as? JsonObject) ?: return null
        val t = Monatsreihe.readFrom(w["t"] as? JsonObject) ?: return null
        val d = Monatsreihe.readFrom(w["d"] as? JsonObject) ?: return null
        val lm = LinkedHashMap<String, Monatsreihe>()
        (w["lm"] as? JsonObject)?.forEach { (k, v) -> lm[k] = Monatsreihe.readFrom(v as? JsonObject) ?: return null }
        val lj = LinkedHashMap<String, Jahre>()
        (w["lj"] as? JsonObject)?.forEach { (k, v) ->
            val (a, ws) = Monatsreihe.parseYears(v as? JsonObject) ?: return null
            lj[k] = Jahre(a, ws)
        }
        if (h.werte.size < 120 || g.werte.size < 120) null else Datei(stand, zitat, h, g, t, d, lm, lj)
    }.getOrNull()

    // Situation of the last month: value, rank against its own series, highest level since
    class Lage(val monat: Int, val wert: Double, val perzentil: Double, val stufe: MonatsreiheRechnung.Stufe, val hoechsterSeit: Int?)

    // Classification of a series by the rank of its last value against all months of the series
    fun situationOf(r: Monatsreihe): Lage? {
        val (m, v) = r.lastValueOf() ?: return null
        val p = MonatsreiheRechnung.percentileOf(r, v) ?: return null
        return Lage(m, v, p, MonatsreiheRechnung.levelOf(p), MonatsreiheRechnung.highestSince(r, m))
    }

    // The countries of the source that belong to an area, those with the most intense situation (highest rank) first
    fun countrySituations(d: Datei, iso: List<String>, maximal: Int = 2): List<Pair<String, Lage>> =
        iso.mapNotNull { k -> d.lm[k]?.let { r -> situationOf(r)?.let { k to it } } }.sortedByDescending { it.second.perzentil }.take(maximal)
}
