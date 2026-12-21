package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlin.math.pow

// Very long annual series in the country sheet [0.78]: consumer prices, short-term interest rate and government bond yield
// from the historical statistics of the central banks (Sweden from 1290, Norway from 1516). The file globus/langreihen.json
// (tools/daten/langreihen.py) carries the values of the sources; all statements of the display are computed here.
//
// Interface for other evaluations: lesen(text).laender[ISO3].reihen[Art] delivers the series with first year and
// one value per year (null for a gap); pointsOf(reihe) the pairs of year and value.
object Langreihen {

    const val DATEI = "globus/langreihen.json"

    // PREISE: consumer price index in the source's base. ZINS, ANLEIHE: percent, annual average.
    enum class Art(val schluessel: String) { PREISE("preise"), ZINS("zins"), ANLEIHE("anleihe") }

    class Reihe(val von: Int, val werte: List<Double?>) {
        val bis: Int get() = von + werte.size - 1
        fun valueFor(jahr: Int): Double? = werte.getOrNull(jahr - von)
    }

    class Land(val a3: String, val quelle: String, val adresse: String, val zitat: List<String>, val reihen: Map<Art, Reihe>)

    class Datei(val stand: String, val laender: Map<String, Land>)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Land>()
        for ((k, v) in l) {
            val o = v.jsonObject
            val quelle = (o["quelle"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return null
            val adresse = (o["adresse"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("https://") } ?: return null
            val zitat = (o["zitat"] as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()
            val reihen = LinkedHashMap<Art, Reihe>()
            for (a in Art.entries) {
                val r = o[a.schluessel] as? JsonObject ?: continue
                val von = (r["a"] as? JsonPrimitive)?.intOrNull ?: return null
                val werte = (r["w"] as? JsonArray)?.map { x -> if (x is JsonNull) null else ((x as? JsonPrimitive)?.doubleOrNull ?: return null) } ?: return null
                // Prices must be positive (ratios and logarithmic axis)
                if (werte.isEmpty() || (a == Art.PREISE && werte.any { it != null && it <= 0.0 })) return null
                reihen[a] = Reihe(von, werte)
            }
            if (reihen.isEmpty()) return null
            aus[k] = Land(k, quelle, adresse, zitat, reihen)
        }
        if (aus.isEmpty()) null else Datei(stand, aus)
    }.getOrNull()

    // Year and value of all years with a value
    fun pointsOf(r: Reihe): List<Pair<Int, Double>> = r.werte.mapIndexedNotNull { i, v -> v?.let { (r.von + i) to it } }

    // Price increase between the first and last year with a value in [ab, bis]: proJahr as geometric mean in percent,
    // faktor = price at the end divided by price at the start.
    class Teuerung(val proJahr: Double, val erstes: Int, val letztes: Int, val faktor: Double)

    fun inflationStats(r: Reihe, ab: Int = Int.MIN_VALUE, bis: Int = Int.MAX_VALUE): Teuerung? {
        val p = pointsOf(r).filter { it.first in ab..bis }
        if (p.size < 2) return null
        val (j0, v0) = p.first()
        val (j1, v1) = p.last()
        if (v0 <= 0.0 || v1 <= 0.0 || j1 <= j0) return null
        val faktor = v1 / v0
        return Teuerung((faktor.pow(1.0 / (j1 - j0)) - 1.0) * 100.0, j0, j1, faktor)
    }

    // Price increase per century: from the last year of the previous century (or the first year of the series) to the last
    // year of the century (or the series). Sections with fewer than mindestJahre years are dropped.
    fun centuryInflation(r: Reihe, mindestJahre: Int = 10): List<Teuerung> {
        val aus = ArrayList<Teuerung>()
        var anfang = Math.floorDiv(r.von, 100) * 100
        while (anfang <= r.bis) {
            val t = inflationStats(r, maxOf(anfang - 1, r.von), minOf(anfang + 99, r.bis))
            if (t != null && t.letztes - t.erstes >= mindestJahre) aus += t
            anfang += 100
        }
        return aus
    }

    // Year with the strongest price rise against the previous year, percent
    fun strongestYear(r: Reihe): Pair<Int, Double>? {
        var best: Pair<Int, Double>? = null
        for (i in 1 until r.werte.size) {
            val a = r.werte[i - 1] ?: continue
            val b = r.werte[i] ?: continue
            if (a <= 0.0) continue
            val x = (b / a - 1.0) * 100.0
            if (best == null || x > best.second) best = (r.von + i) to x
        }
        return best
    }

    // Mean of an interest rate series over all years with a value, plus the highest and lowest annual value
    class Mittel(val wert: Double, val erstes: Int, val letztes: Int, val jahre: Int, val hoch: Pair<Int, Double>, val tief: Pair<Int, Double>)

    fun meanOf(r: Reihe): Mittel? {
        val p = pointsOf(r)
        if (p.isEmpty()) return null
        return Mittel(p.sumOf { it.second } / p.size, p.first().first, p.last().first, p.size, p.maxByOrNull { it.second }!!, p.minByOrNull { it.second }!!)
    }

    // Price history indexed to 1 in the first year, for the logarithmic axis
    fun priceLevelSeries(r: Reihe): List<Pair<Int, Double>> {
        val p = pointsOf(r)
        val basis = p.firstOrNull()?.second?.takeIf { it > 0.0 } ?: return emptyList()
        return p.map { it.first to it.second / basis }
    }
}
