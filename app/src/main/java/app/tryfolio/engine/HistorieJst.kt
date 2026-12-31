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

// Country returns and crises since 1870 [0.78]: 18 countries, annual, from the Jorda-Schularick-Taylor Macrohistory Database
// (CC BY-NC-SA 4.0). The file that HistorieJstAbruf builds on the device carries real returns as hundredths of a percent (500 = 5 %, read here
// as fractions), credit to GDP in percent and the crisis years. All statements of the display are computed here from the numbers.
object HistorieJst {

    // The 18 countries of the database (ISO-3 codes)
    val LAENDER = setOf("AUS", "BEL", "CAN", "CHE", "DEU", "DNK", "ESP", "FIN", "FRA", "GBR", "IRL", "ITA", "JPN", "NLD", "NOR", "PRT", "SWE", "USA")

    enum class Art(val schluessel: String) { AKTIEN("akt"), ANLEIHEN("anl"), IMMOBILIEN("imm"), ZINS("zins"), INFLATION("infl") }

    // reihen: per kind one value per year from `von`, null for a gap. If a kind is missing entirely (Canada, Ireland: no returns), the key is missing.
    class Land(
        val a3: String, val von: Int, val reihen: Map<Art, List<Double?>>, val kredit: List<Double?>, val krisen: List<Int>,
        // Years without values due to hyperinflation (first and last), otherwise null
        val leer: Pair<Int, Int>? = null,
    )

    class Datei(val stand: String, val ende: Int, val laender: Map<String, Land>, val zitat: List<String>, val lizenz: String)

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val ende = (w["ende"] as? JsonPrimitive)?.intOrNull ?: return null
        val zitat = (w["zitat"] as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty()
        val lizenz = (w["lizenz"] as? JsonPrimitive)?.content.orEmpty()
        val l = w["l"] as? JsonObject ?: return null
        val aus = LinkedHashMap<String, Land>()
        for ((k, v) in l) {
            val o = v.jsonObject
            val von = (o["a"] as? JsonPrimitive)?.intOrNull ?: return null
            val reihen = HashMap<Art, List<Double?>>()
            for (a in Art.entries) (o[a.schluessel] as? JsonArray)?.let { r -> reihen[a] = r.map { x -> numberFrom(x)?.div(10000.0) } }
            val kredit = (o["kredit"] as? JsonArray)?.map { numberFrom(it) }.orEmpty()
            val krisen = (o["krise"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }.orEmpty()
            val leer = (o["leer"] as? JsonArray)?.let { a -> ((a[0] as JsonPrimitive).intOrNull ?: return null) to ((a[1] as JsonPrimitive).intOrNull ?: return null) }
            aus[k] = Land(k, von, reihen, kredit, krisen, leer)
        }
        if (aus.isEmpty()) null else Datei(stand, ende, aus, zitat, lizenz)
    }.getOrNull()

    private fun numberFrom(e: kotlinx.serialization.json.JsonElement): Double? = if (e is JsonNull) null else (e as? JsonPrimitive)?.doubleOrNull

    // Average return per year (geometric, fraction) over all years with a value between ab and bis; jahre = number of these years.
    class Spanne(val rendite: Double, val erstes: Int, val letztes: Int, val jahre: Int)

    fun spreadOf(land: Land, art: Art, ab: Int = 0, bis: Int = Int.MAX_VALUE): Spanne? {
        val r = land.reihen[art] ?: return null
        var wachstum = 1.0
        var n = 0
        var erstes = 0
        var letztes = 0
        for (i in r.indices) {
            val j = land.von + i
            val x = r[i] ?: continue
            if (j < ab || j > bis) continue
            wachstum *= 1.0 + x
            if (n == 0) erstes = j
            letztes = j
            n++
        }
        if (n == 0 || wachstum <= 0.0) return null
        return Spanne(wachstum.pow(1.0 / n) - 1.0, erstes, letztes, n)
    }

    // Curve of real wealth: 1 in the year before the first value, then for each year with a value the previous year's value times (1 + return);
    // gaps leave the level unchanged. The year of a point is the year at whose end the level applies.
    fun wealthSeries(land: Land, art: Art): List<Pair<Int, Double>> {
        val r = land.reihen[art] ?: return emptyList()
        val erster = r.indexOfFirst { it != null }
        if (erster < 0) return emptyList()
        val aus = ArrayList<Pair<Int, Double>>(r.size)
        var stand = 1.0
        aus += (land.von + erster - 1) to stand
        for (i in erster until r.size) {
            val x = r[i] ?: continue
            stand *= 1.0 + x
            aus += (land.von + i) to stand
        }
        return aus
    }

    // A ten-year period with return per year; von and bis inclusive.
    class Jahrzehnt(val von: Int, val bis: Int, val rendite: Double)

    // The n worst ten-year periods of the kind, without common years (the worst first). A period only counts
    // if all ten years have a value.
    fun schlechteste(land: Land, art: Art = Art.AKTIEN, n: Int = 3): List<Jahrzehnt> {
        val r = land.reihen[art] ?: return emptyList()
        val alle = ArrayList<Jahrzehnt>()
        for (i in 0..r.size - 10) {
            var w = 1.0
            var voll = true
            for (k in i until i + 10) {
                val x = r[k]
                if (x == null) { voll = false; break }
                w *= 1.0 + x
            }
            if (voll && w > 0.0) alle += Jahrzehnt(land.von + i, land.von + i + 9, w.pow(0.1) - 1.0)
        }
        val gewaehlt = ArrayList<Jahrzehnt>()
        for (j in alle.sortedBy { it.rendite }) {
            if (gewaehlt.size >= n) break
            if (gewaehlt.none { j.von <= it.bis && it.von <= j.bis }) gewaehlt += j
        }
        return gewaehlt
    }

    // Real stock return per year in percent since `ab` (0: from the first year of the series); null without a stock series or with fewer
    // than minJahre years with a value.
    fun stockReturn(land: Land, ab: Int = 0, minJahre: Int = 30): Double? =
        spreadOf(land, Art.AKTIEN, ab)?.takeIf { it.jahre >= minJahre }?.let { it.rendite * 100.0 }

    // Ranking of the countries by real stock return per year since `ab`, the best first. Countries without a stock series are missing.
    fun rankingOf(d: Datei, ab: Int = 0, minJahre: Int = 30): List<GlobusEbenen.Rang> =
        d.laender.values.mapNotNull { l -> stockReturn(l, ab, minJahre)?.let { GlobusEbenen.Rang(l.a3, it) } }.sortedByDescending { it.wert }

    // Credit to GDP (percent) in the last year with a value
    fun latestCredit(land: Land): Pair<Int, Double>? {
        val i = land.kredit.indexOfLast { it != null }
        return if (i < 0) null else (land.von + i) to land.kredit[i]!!
    }
}
