package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.abs

// Data by Aswath Damodaran (NYU Stern, free use): P/E of the US industries per year end and the implied equity
// risk premium of the S&P 500. welt/damodaran.json (tools/daten/damodaran.py).
//
// Interface for other evaluations: lesen(text), branche(d, yahooBranche) and vergleich(kgv, branche).
object Damodaran {

    const val DATEI = "welt/damodaran.json"
    const val SEITE = "https://pages.stern.nyu.edu/~adamodar/New_Home_Page/datahistory.html"

    class Branche(val name: String, val werte: List<Double?>, val firmen: Int)

    // erp: implied risk premium in percent per year from von; rendite: yield of 10-year US Treasuries
    class Praemie(val von: Int, val erp: List<Double?>, val rendite: List<Double?>) {
        val bis: Int get() = von + erp.size - 1
        fun lastOne(): Pair<Int, Double>? {
            for (i in erp.indices.reversed()) erp[i]?.let { return (von + i) to it }
            return null
        }
    }

    class Datei(
        val stand: String, val jahre: List<Int>, val praemie: Praemie, val gesamt: Branche,
        val branchen: Map<String, Branche>, val zuordnung: Map<String, String>,
    )

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val jahre = (w["jahre"] as? JsonArray)?.map { (it as JsonPrimitive).intOrNull ?: return null } ?: return null
        if (jahre.size < 3 || jahre.zipWithNext().any { (a, b) -> b != a + 1 }) return null
        val e = w["erp"] as? JsonObject ?: return null
        val von = (e["a"] as? JsonPrimitive)?.intOrNull ?: return null
        fun listOfItems(k: String): List<Double?>? =
            (e[k] as? JsonArray)?.map { x -> if (x is JsonNull) null else ((x as? JsonPrimitive)?.doubleOrNull ?: return null) }
        val erp = listOfItems("w") ?: return null
        val rendite = listOfItems("r") ?: return null
        if (erp.isEmpty() || rendite.size != erp.size) return null
        val b = LinkedHashMap<String, Branche>()
        (w["b"] as? JsonObject)?.forEach { (name, v) ->
            val o = v as? JsonObject ?: return null
            val ws = (o["w"] as? JsonArray)?.map { x -> if (x is JsonNull) null else ((x as? JsonPrimitive)?.doubleOrNull ?: return null) } ?: return null
            if (ws.size != jahre.size) return null
            b[name] = Branche(name, ws, (o["n"] as? JsonPrimitive)?.intOrNull ?: 0)
        }
        val gesamtName = (w["gesamt"] as? JsonPrimitive)?.content ?: return null
        val gesamt = b[gesamtName] ?: return null
        val z = LinkedHashMap<String, String>()
        (w["z"] as? JsonObject)?.forEach { (k, v) ->
            val ziel = (v as? JsonPrimitive)?.content ?: return null
            if (ziel !in b) return null
            z[k] = ziel
        }
        if (b.isEmpty() || z.isEmpty()) null else Datei(stand, jahre, Praemie(von, erp, rendite), gesamt, b, z)
    }.getOrNull()

    // Industry of a stock by the industry of the security page (Yahoo); null without mapping or without a current value
    fun sectorOf(d: Datei, yahoo: String): Branche? {
        val b = d.branchen[d.zuordnung[yahoo.trim()] ?: return null] ?: return null
        return if (b.werte.lastOrNull() == null) null else b
    }

    // From this industry P/E on, outliers dominate the average: no comparison any more
    const val BRANCHE_KGV_MAX = 60.0

    enum class Ohne { AUSREISSER, LAND }

    // Reason why a comparison with the US industry P/E supports no verdict: outlier value or company outside the USA
    fun noVerdictReason(branche: Double, land: String): Ohne? = when {
        branche > BRANCHE_KGV_MAX -> Ohne.AUSREISSER
        land.isNotBlank() && Bewertungsmodelle085.countryToIso3(land) != "USA" -> Ohne.LAND
        else -> null
    }

    enum class Lage { GUENSTIGER, VERGLEICHBAR, TEURER }

    // Distance of the stock's P/E to the industry P/E in percent (positive: more expensive) and position
    class Vergleich(val kgv: Double, val branche: Double, val abstand: Double, val lage: Lage)

    // Up to this distance in percent the P/E counts as comparable
    const val VERGLEICHBAR_PROZENT = 10.0

    fun comparisonOf(kgv: Double, branche: Double): Vergleich? {
        if (!(kgv > 0.0) || !(branche > 0.0) || !kgv.isFinite() || !branche.isFinite()) return null
        val abstand = (kgv / branche - 1.0) * 100.0
        val lage = when {
            abs(abstand) <= VERGLEICHBAR_PROZENT -> Lage.VERGLEICHBAR
            abstand > 0 -> Lage.TEURER
            else -> Lage.GUENSTIGER
        }
        return Vergleich(kgv, branche, abstand, lage)
    }

    // Mean of the industry's annual values without the last one (which is compared); null with fewer than five values
    fun historicalMean(b: Branche): Double? {
        val w = b.werte.dropLast(1).filterNotNull()
        return if (w.size < 5) null else w.average()
    }

    // Share of the years (0 to 100) in which the industry was cheaper than in the last year
    fun rankOf(b: Branche): Double? {
        val w = b.werte.filterNotNull()
        val letzter = b.werte.lastOrNull() ?: return null
        return if (w.size < 5) null else w.count { it < letzter } * 100.0 / w.size
    }

    // Mean of the risk premium over all years of the series
    fun meanPremium(p: Praemie): Double? {
        val w = p.erp.filterNotNull()
        return if (w.size < 10) null else w.average()
    }

    // Share of the years with a lower premium than most recently (low: investors demand little premium for equity risk)
    fun premiumRank(p: Praemie): Double? {
        val letzte = p.lastOne()?.second ?: return null
        val w = p.erp.filterNotNull()
        return if (w.size < 10) null else w.count { it < letzte } * 100.0 / w.size
    }
}
