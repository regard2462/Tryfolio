package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

// Tracking difference to the index [0.78]: US index funds report to the SEC in the annual report Form N-CEN (Item C.3.b) by how much their
// return in the fiscal year deviated from that of the index, before and after the fund's costs. The file etf-abstand.json
// (tools/daten/index_abstand.py) carries the values per fund with exchange symbol and per year the distribution over all
// index funds. All differences in percentage points (fund minus index); the file stores hundredths.
// The form does not name the index. The figures are statements of the funds and unverified.
object IndexAbstand {

    const val DATEI = "etf-abstand.json"
    const val ADRESSE = "https://www.sec.gov/data-research/sec-markets-data/form-n-cen-data-sets"

    // jahr: calendar year in which the fiscal year ends. vor: before costs (may be missing), nach: after costs.
    class Jahr(val jahr: Int, val vor: Double?, val nach: Double)

    // monat: month of the fiscal year end (1 to 12)
    class Fonds(val kuerzel: List<String>, val name: String, val monat: Int, val jahre: List<Jahr>)

    // klassen: number of funds per class of the difference after costs; class i extends up to grenzen[i] (exclusive), the
    // last one lies above. median and medianVor in percentage points.
    class Verteilung(val jahr: Int, val anzahl: Int, val median: Double, val medianVor: Double?, val klassen: List<Int>)

    class Datei(val stand: String, val grenzen: List<Double>, val verteilung: List<Verteilung>, val fonds: Map<String, Fonds>)

    private fun numberFrom(e: JsonElement?): Double? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull?.div(100.0)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val grenzen = (w["grenzen"] as? JsonArray)?.map { numberFrom(it) ?: return null } ?: return null
        if (grenzen.isEmpty() || grenzen.zipWithNext().any { (a, b) -> a >= b }) return null
        val verteilung = (w["verteilung"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val k = (o["k"] as? JsonArray)?.map { (it as JsonPrimitive).intOrNull ?: return@mapNotNull null } ?: return@mapNotNull null
            val n = (o["n"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
            if (k.size != grenzen.size + 1 || k.any { it < 0 } || k.sum() != n || n <= 0) return@mapNotNull null
            Verteilung((o["j"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null, n, numberFrom(o["m"]) ?: return@mapNotNull null, numberFrom(o["mv"]), k)
        }.sortedBy { it.jahr }
        val fonds = LinkedHashMap<String, Fonds>()
        for (e in (w["fonds"] as? JsonArray).orEmpty()) {
            val o = e as? JsonObject ?: continue
            val t = (o["t"] as? JsonArray)?.map { (it as JsonPrimitive).content.uppercase() }?.filter { it.isNotBlank() }.orEmpty()
            val ab = (o["ab"] as? JsonPrimitive)?.intOrNull ?: continue
            val vor = o["v"] as? JsonArray ?: continue
            val nach = o["a"] as? JsonArray ?: continue
            if (t.isEmpty() || vor.size != nach.size) continue
            val jahre = nach.indices.mapNotNull { i -> numberFrom(nach[i])?.let { Jahr(ab + i, numberFrom(vor[i]), it) } }
            if (jahre.isEmpty()) continue
            val f = Fonds(t, (o["n"] as? JsonPrimitive)?.content.orEmpty(), (o["m"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..12 } ?: 12, jahre)
            for (k in t) fonds[k] = f
        }
        if (fonds.isEmpty() || verteilung.isEmpty()) null else Datei(stand, grenzen, verteilung, fonds)
    }.getOrNull()

    // Fund for a symbol of the app. Only symbols without an exchange suffix (US listing) match: "VOO", not "VUSA.L".
    fun forItem(d: Datei, symbol: String): Fonds? {
        val s = symbol.trim().uppercase()
        return if (s.isEmpty() || '.' in s || '=' in s || '^' in s) null else d.fonds[s]
    }

    // mittel: mean of the difference after costs over the reported years. mittelVor and kosten only from the years
    // that state both values; kosten = vor minus nach, i.e. what the fund's costs took away on average.
    class Kern(val mittel: Double, val mittelVor: Double?, val kosten: Double?, val von: Int, val bis: Int, val jahre: Int)

    fun coreOf(f: Fonds): Kern {
        val beide = f.jahre.filter { it.vor != null }
        return Kern(
            mittel = f.jahre.sumOf { it.nach } / f.jahre.size,
            mittelVor = if (beide.isEmpty()) null else beide.sumOf { it.vor!! } / beide.size,
            kosten = if (beide.isEmpty()) null else beide.sumOf { it.vor!! - it.nach } / beide.size,
            von = f.jahre.first().jahr, bis = f.jahre.last().jahr, jahre = f.jahre.size,
        )
    }

    // Most recent year in which almost all funds have reported: the last one with at least three quarters of the largest number.
    // The current year is incomplete until the spring of the following year.
    fun fullYearDistribution(d: Datei): Verteilung {
        val max = d.verteilung.maxOf { it.anzahl }
        return d.verteilung.last { it.anzahl * 4 >= max * 3 }
    }

    // Share of the funds (0 to 1) that lagged their index after costs (difference below zero)
    fun shareBehind(d: Datei, v: Verteilung): Double {
        val bis = d.grenzen.indexOfFirst { it >= 0.0 }.let { if (it < 0) d.grenzen.size else if (d.grenzen[it] == 0.0) it else it - 1 }
        return v.klassen.take(bis + 1).sum().toDouble() / v.anzahl
    }

    // Class of a difference in the distribution (0 to grenzen.size)
    fun classFor(d: Datei, abstand: Double): Int = d.grenzen.indexOfFirst { abstand < it }.let { if (it < 0) d.grenzen.size else it }
}
