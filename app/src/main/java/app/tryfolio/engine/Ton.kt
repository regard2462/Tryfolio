package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sqrt

// Tone of the reporting on a company (GDELT 2.0 DOC API, mode timelinetone, English-language media, free with
// attribution): average tone of all articles of a day in which the company and a term from the stock context
// appear. GDELT rates each article on a scale around zero (negative below zero, positive above); news
// is on average below zero, so what counts is the comparison with the months before, not the value alone.
// GDELT allows one request per five seconds (see Spannungen.ABSTAND_MS).
object Ton {
    const val GUELTIG_MS = 6 * 3_600_000L
    // The index of the DOC API goes back three months
    const val TAGE = 92
    // Last weeks that are compared against the rest of the series
    const val NEU_TAGE = 30
    // Minimum number of daily values in the new part and in the part before
    const val MIND_NEU = 15
    const val MIND_DAVOR = 30
    // Smallest distance of the means (tone points) from which a change is reported, and from which it is marked
    const val SCHWELLE = 0.3
    const val DEUTLICH = 0.8

    // Terms from the stock context: without them the company name alone also reports fruit, cities and people
    private const val UMFELD = "(shares OR stock OR earnings OR \"stock price\" OR CEO OR investors)"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // Search expression of the company in GDELT spelling from the names of the page; null for a name too short (below four letters
    // GDELT rejects the expression or finds too much)
    fun suche(namen: List<String>): String? {
        for (n in namen) {
            val w = app.tryfolio.market.FirmaName.wordList(n).filter { it.all { c -> c.isLetterOrDigit() } }
            val phrase = w.joinToString(" ")
            if (phrase.length >= 4 && w.isNotEmpty()) return "\"$phrase\" $UMFELD"
        }
        return null
    }

    fun addressFrom(suche: String): String =
        Spannungen.ADRESSE + "?query=" + enc("$suche sourcelang:eng") + "&mode=timelinetone&format=json&timespan=3months"

    // Daily tone: day (days since 1970) and tone
    class Tag(val t: Int, val ton: Double)

    // Response: {"timeline":[{"series":"Average Tone","data":[{"date":"20261010T000000Z","value":-1.52}, ...]}]}.
    // Empty ({}) or the request to keep a distance (text) yield null.
    fun readFrom(text: String): List<Tag>? = runCatching {
        val w = Laenderrisiken.json.parseToJsonElement(text).jsonObject
        val daten = ((w["timeline"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("data") as? JsonArray ?: return null
        val aus = ArrayList<Tag>(daten.size)
        for (e in daten) {
            val o = e as? JsonObject ?: continue
            val d = o["date"]?.jsonPrimitive?.contentOrNull ?: continue
            val v = o["value"]?.jsonPrimitive?.doubleOrNull ?: continue
            if (!v.isFinite() || abs(v) > 30.0) continue
            val tag = LocalDate.of(d.substring(0, 4).toInt(), d.substring(4, 6).toInt(), d.substring(6, 8).toInt()).toEpochDay().toInt()
            aus += Tag(tag, v)
        }
        aus.sortBy { it.t }
        if (aus.isEmpty()) null else aus
    }.getOrNull()

    enum class Richtung { DEUTLICH_NEGATIVER, NEGATIVER, UNVERAENDERT, POSITIVER, DEUTLICH_POSITIVER }

    // neu: mean of the last NEU_TAGE days; davor: mean of the days before; abstand = neu - davor in tone points
    @Serializable
    class Wert(val abgerufen: Long, val tage: List<Int>, val ton: List<Double>)

    class Ergebnis(val neu: Double, val davor: Double, val abstand: Double, val richtung: Richtung, val bis: Int, val tage: List<Tag>)

    fun valueFor(tage: List<Tag>, jetzt: Long): Wert = Wert(jetzt, tage.map { it.t }, tage.map { it.ton })

    fun daysOf(w: Wert): List<Tag> = if (w.tage.size != w.ton.size) emptyList() else w.tage.indices.map { Tag(w.tage[it], w.ton[it]) }

    private fun meanOf(w: List<Double>) = w.average()

    private fun dispersionOf(w: List<Double>, m: Double): Double =
        if (w.size < 2) 0.0 else sqrt(w.sumOf { (it - m) * (it - m) } / (w.size - 1))

    // Comparison of the last days with the days before. A change only counts if it is above the threshold and
    // stands out from the noise of the daily values (distance at least twice its standard error).
    fun assess(tage: List<Tag>): Ergebnis? {
        if (tage.isEmpty()) return null
        val bis = tage.maxOf { it.t }
        val neu = tage.filter { it.t > bis - NEU_TAGE }.map { it.ton }
        val davor = tage.filter { it.t <= bis - NEU_TAGE }.map { it.ton }
        if (neu.size < MIND_NEU || davor.size < MIND_DAVOR) return null
        val mn = meanOf(neu)
        val md = meanOf(davor)
        val abstand = mn - md
        val fehler = sqrt(dispersionOf(neu, mn).let { it * it } / neu.size + dispersionOf(davor, md).let { it * it } / davor.size)
        val echt = abs(abstand) >= SCHWELLE && (fehler <= 0.0 || abs(abstand) >= 2.0 * fehler)
        val richtung = when {
            !echt -> Richtung.UNVERAENDERT
            abstand < 0 -> if (abs(abstand) >= DEUTLICH) Richtung.DEUTLICH_NEGATIVER else Richtung.NEGATIVER
            else -> if (abstand >= DEUTLICH) Richtung.DEUTLICH_POSITIVER else Richtung.POSITIVER
        }
        return Ergebnis(mn, md, abstand, richtung, bis, tage)
    }

    // Weekly means for the line (daily values fluctuate too much): one point per seven days (day in the middle, mean), only
    // with at least three daily values in the week; the last week ends on the last day.
    fun groupByWeek(tage: List<Tag>): List<Pair<Int, Double>> {
        if (tage.isEmpty()) return emptyList()
        val bis = tage.maxOf { it.t }
        val aus = ArrayList<Pair<Int, Double>>()
        var ende = bis
        while (ende - 6 >= tage.minOf { it.t }) {
            val w = tage.filter { it.t in (ende - 6)..ende }
            if (w.size >= 3) aus += (ende - 3) to w.map { it.ton }.average()
            ende -= 7
        }
        return aus.reversed()
    }
}
