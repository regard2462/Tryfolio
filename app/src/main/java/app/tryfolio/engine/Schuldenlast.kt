package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// [0.78] Debt sustainability in the country sheet: four views on the burden of government debt.
//   SCHULDEN_EINNAHMEN   government debt in percent of one year's government revenue
//   ZINS_EINNAHMEN       interest expenditure in percent of revenue
//   ZINS_WACHSTUM        interest on the debt (interest expenditure divided by debt) minus nominal growth, in percentage points
//   RESERVEN             foreign exchange reserves in percent of government debt
//   KURZFRISTIG          short-term external debt in percent of reserves (only where the World Bank carries it)
// Revenue, interest expenditure, growth and reserves come from the bundled file (World Bank, central government), the
// debt ratio from the sheet's economic data (IMF, general government). In federal states the ratio of debt
// to revenue therefore turns out higher than it would be for general government.
// Traffic light: interest against growth by the sign (if interest is above growth, the debt ratio rises without
// a budget surplus). Short-term external debt above reserves is red (Guidotti-Greenspan rule).
// The other metrics have no established threshold; their traffic light shows the third in comparison with all countries.
object Schuldenlast {
    const val DATEI = "globus/schulden.json"

    class Wert(val jahr: Int, val wert: Double)

    // All quantities in percent: einnahmen and reserven of GDP, zinsen of revenue, wachstum against the previous year,
    // kurzfristig of reserves.
    class Land(val einnahmen: Wert?, val zinsen: Wert?, val wachstum: Wert?, val reserven: Wert?, val kurzfristig: Wert?)

    class Datei(val stand: String, val laender: Map<String, Land>)

    private fun valueFor(e: Any?): Wert? {
        val a = e as? JsonArray ?: return null
        val j = (a.getOrNull(0) as? JsonPrimitive)?.intOrNull ?: return null
        val v = (a.getOrNull(1) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: return null
        return Wert(j, v)
    }

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val aus = LinkedHashMap<String, Land>()
        for ((k, v) in w["l"] as? JsonObject ?: return null) {
            val o = v as? JsonObject ?: return null
            aus[k] = Land(valueFor(o["e"])?.takeIf { it.wert > 0 }, valueFor(o["z"])?.takeIf { it.wert >= 0 }, valueFor(o["w"]), valueFor(o["r"])?.takeIf { it.wert >= 0 }, valueFor(o["k"])?.takeIf { it.wert >= 0 })
        }
        if (aus.isEmpty()) null else Datei(stand, aus)
    }.getOrNull()

    enum class Art { SCHULDEN_EINNAHMEN, ZINS_EINNAHMEN, ZINS_WACHSTUM, RESERVEN, KURZFRISTIG }

    // a, b: the two quantities behind the value (debt and revenue in % of GDP; interest and growth in %; reserves and
    // debt in % of GDP), for the explanation. jahr: year of the World Bank values.
    class Kennzahl(val art: Art, val wert: Double, val jahr: Int, val a: Double? = null, val b: Double? = null, val ampel: Fruehwarnung.Ampel? = null)

    // Guidotti-Greenspan: reserves should cover short-term external debt
    const val SCHWELLE_KURZFRISTIG = 100.0
    // From this many countries with a value on they are divided into thirds
    const val MINDEST_VERGLEICH = 30

    // Metrics of a country without comparison. schulden: debt ratio in % of GDP for a year, null without a value.
    fun calculateIt(l: Land, schulden: (Int) -> Double?): List<Kennzahl> {
        val aus = ArrayList<Kennzahl>()
        val e = l.einnahmen
        val s = e?.let { schulden(it.jahr) }?.takeIf { it > 0 }
        if (e != null && s != null) aus += Kennzahl(Art.SCHULDEN_EINNAHMEN, s / e.wert * 100, e.jahr, s, e.wert)
        l.zinsen?.let { z -> aus += Kennzahl(Art.ZINS_EINNAHMEN, z.wert, z.jahr) }
        val z = l.zinsen
        val w = l.wachstum
        if (e != null && z != null && w != null) {
            // Interest expenditure in % of GDP divided by debt in % of GDP, both in the year of the interest expenditure
            val sz = schulden(z.jahr)?.takeIf { it > 0 }
            if (sz != null) {
                val zins = z.wert * e.wert / 100 / sz * 100
                val d = zins - w.wert
                aus += Kennzahl(Art.ZINS_WACHSTUM, d, z.jahr, zins, w.wert, if (d > 0) Fruehwarnung.Ampel.ROT else Fruehwarnung.Ampel.GRUEN)
            }
        }
        l.reserven?.let { r ->
            val sr = schulden(r.jahr)?.takeIf { it > 0 } ?: return@let
            aus += Kennzahl(Art.RESERVEN, r.wert / sr * 100, r.jahr, r.wert, sr)
        }
        l.kurzfristig?.let { k ->
            aus += Kennzahl(Art.KURZFRISTIG, k.wert, k.jahr, ampel = if (k.wert > SCHWELLE_KURZFRISTIG) Fruehwarnung.Ampel.ROT else Fruehwarnung.Ampel.GRUEN)
        }
        return aus
    }

    // For these metrics a high value is the greater burden; for reserves the smaller one.
    private fun isHighBurden(a: Art) = a != Art.RESERVEN

    // Traffic light by thirds: the third of countries with the smallest burden green, the middle one yellow, the one with the largest red.
    fun tercileLight(wert: Double, alle: List<Double>, hochIstLast: Boolean): Fruehwarnung.Ampel? {
        if (alle.size < MINDEST_VERGLEICH) return null
        val leichter = alle.count { if (hochIstLast) it < wert else it > wert }
        val rang = leichter.toDouble() / alle.size
        return when {
            rang < 1.0 / 3 -> Fruehwarnung.Ampel.GRUEN
            rang < 2.0 / 3 -> Fruehwarnung.Ampel.GELB
            else -> Fruehwarnung.Ampel.ROT
        }
    }

    // Metrics of all countries, the metrics without a fixed threshold with the traffic light from the comparison.
    // schulden: debt ratio of a country (alpha-3) in a year.
    fun tableOf(d: Datei, schulden: (String, Int) -> Double?): Map<String, List<Kennzahl>> {
        val roh = d.laender.mapValues { (a3, l) -> calculateIt(l) { j -> schulden(a3, j) } }.filterValues { it.isNotEmpty() }
        val je = Art.entries.associateWith { a -> roh.values.mapNotNull { k -> k.firstOrNull { it.art == a }?.wert } }
        return roh.mapValues { (_, liste) ->
            liste.map { k -> if (k.ampel != null) k else Kennzahl(k.art, k.wert, k.jahr, k.a, k.b, tercileLight(k.wert, je[k.art].orEmpty(), isHighBurden(k.art))) }
        }
    }
}
