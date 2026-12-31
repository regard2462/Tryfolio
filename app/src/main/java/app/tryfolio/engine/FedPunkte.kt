package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDate

// Fed rate projections [0.78]: four times a year every member of the Open Market Committee states the policy rate that he or she
// considers appropriate for the end of the coming years and in the longer run (Summary of Economic Projections, Figure 2).
// The Federal Reserve publishes the number of participants per rate as a table; the file
// indikatoren/fed_punkte.json (tools/daten/fed_punkte.py) carries all meetings since 2021, a new page is read by
// parseProjectionPage. Rates in percent (middle of the target range); the file stores thousandths.
object FedPunkte {

    const val DATEI = "indikatoren/fed_punkte.json"
    const val BASIS = "https://www.federalreserve.gov/monetarypolicy/"
    const val KALENDER = BASIS + "fomccalendars.htm"

    // column of the longer-run rate
    const val LANG = "L"

    // stimmen: number of participants per column of the meeting
    class Zeile(val satz: Double, val stimmen: List<Int>)

    // spalten: years ("2026") and LANG. zeilen: highest rate first, only rates with at least one vote.
    class Sitzung(val tag: LocalDate, val spalten: List<String>, val zeilen: List<Zeile>)

    // sitzungen: oldest first
    class Datei(val stand: String, val sitzungen: List<Sitzung>)

    private fun sessionOf(o: JsonObject): Sitzung? {
        val tag = (o["tag"] as? JsonPrimitive)?.content?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val spalten = (o["j"] as? JsonArray)?.map { (it as? JsonPrimitive)?.content ?: return null } ?: return null
        if (spalten.isEmpty() || spalten.any { it != LANG && it.toIntOrNull() == null }) return null
        val zeilen = (o["p"] as? JsonArray).orEmpty().mapNotNull { e ->
            val a = (e as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null } ?: return@mapNotNull null
            if (a.size != spalten.size + 1 || a.drop(1).any { it < 0 } || a.drop(1).all { it == 0 }) null else Zeile(a[0] / 1000.0, a.drop(1))
        }.sortedByDescending { it.satz }
        return if (zeilen.isEmpty()) null else Sitzung(tag, spalten, zeilen)
    }

    fun readFrom(text: String): Datei? = runCatching {
        val w = Json.parseToJsonElement(text).jsonObject
        val stand = (w["stand"] as? JsonPrimitive)?.content?.takeIf { Alter.dayOf(it) != null } ?: return null
        val liste = (w["sitzungen"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::sessionOf) }.sortedBy { it.tag }
        if (liste.isEmpty()) null else Datei(stand, liste)
    }.getOrNull()

    // meetings in the form of the file (for the cache of a page fetched later)
    fun writeOut(stand: String, sitzungen: List<Sitzung>): String =
        "{\"stand\":\"$stand\",\"sitzungen\":[" + sitzungen.joinToString(",") { s ->
            "{\"tag\":\"${s.tag}\",\"j\":[" + s.spalten.joinToString(",") { "\"$it\"" } + "],\"p\":[" +
                s.zeilen.joinToString(",") { z -> "[" + (listOf(Math.round(z.satz * 1000).toInt()) + z.stimmen).joinToString(",") + "]" } + "]}"
        } + "]}"

    // ---- Federal Reserve pages

    private val SEITE = Regex("fomcprojtabl(\\d{4})(\\d{2})(\\d{2})\\.htm")
    private val REIHE = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val ZELLE = Regex("<t[hd][^>]*>(.*?)</t[hd]>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val MARKE = Regex("<[^>]+>")

    private fun cellOf(s: String): String = MARKE.replace(s, "").replace("&nbsp;", " ").replace(' ', ' ').trim()

    // latest page with projections in the meeting calendar: day of the meeting and file name; null without a match
    fun latestProjectionPage(kalender: String): Pair<LocalDate, String>? =
        SEITE.findAllSparingly(kalender).mapNotNull { m ->
            runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()?.let { it to m.value }
        }.maxByOrNull { it.first }

    // day from a file name such as fomcprojtabl20260916.htm
    fun dayFromIso(name: String): LocalDate? = latestProjectionPage(name)?.first

    // Figure 2 of a projections page: header row with years and "Longer run", per row the rate and the number of
    // participants per column (empty cells count as zero). null if the table is missing or structured differently.
    fun parseProjectionPage(html: String, tag: LocalDate): Sitzung? {
        val i = html.indexOf("Midpoint of target range or target level for the federal funds rate")
        if (i < 0) return null
        val a = html.indexOf("<table", i)
        if (a < 0) return null
        val b = html.indexOf("</table>", a)
        if (b < 0) return null
        val reihen = REIHE.findAllSparingly(html.substring(a, b)).map { r -> ZELLE.findAllSparingly(r.groupValues[1]).map { cellOf(it.groupValues[1]) }.toList() }.toList()
        if (reihen.size < 2 || reihen[0].size < 2) return null
        val spalten = reihen[0].drop(1).map { k ->
            when {
                k.length == 4 && k.toIntOrNull() != null -> k
                k.startsWith("Longer", ignoreCase = true) -> LANG
                else -> return null
            }
        }
        val zeilen = reihen.drop(1).mapNotNull { t ->
            if (t.size != spalten.size + 1) return@mapNotNull null
            val satz = t[0].toDoubleOrNull()?.takeIf { it.isFinite() && it in -5.0..30.0 } ?: return@mapNotNull null
            val stimmen = t.drop(1).map { if (it.isEmpty()) 0 else it.toIntOrNull()?.takeIf { n -> n in 0..40 } ?: return@mapNotNull null }
            if (stimmen.all { it == 0 }) null else Zeile(satz, stimmen)
        }.sortedByDescending { it.satz }
        return if (zeilen.isEmpty()) null else Sitzung(tag, spalten, zeilen)
    }

    // file with one more meeting; a meeting of the same day is replaced
    fun mit(d: Datei, neu: Sitzung): Datei = Datei(d.stand, (d.sitzungen.filter { it.tag != neu.tag } + neu).sortedBy { it.tag })

    // ---- Evaluation

    // dots of a column: rate and number of participants, highest rate first
    fun pointsOf(s: Sitzung, spalte: String): List<Pair<Double, Int>> {
        val i = s.spalten.indexOf(spalte)
        if (i < 0) return emptyList()
        return s.zeilen.mapNotNull { z -> z.stimmen[i].takeIf { it > 0 }?.let { z.satz to it } }
    }

    fun participantCount(s: Sitzung, spalte: String): Int = pointsOf(s, spalte).sumOf { it.second }

    // median of the participants of a column; with an even number the mean of the two middle values (as the Fed does)
    fun median(s: Sitzung, spalte: String): Double? {
        val p = pointsOf(s, spalte).sortedBy { it.first }
        val n = p.sumOf { it.second }
        if (n == 0) return null
        fun an(k: Int): Double {
            var bisher = 0
            for ((satz, zahl) in p) { bisher += zahl; if (k < bisher) return satz }
            return p.last().first
        }
        return if (n % 2 == 1) an(n / 2) else (an(n / 2 - 1) + an(n / 2)) / 2.0
    }

    // core line: median at the end of the first year of the latest meeting; vorher: median of the same column in the meeting
    // before (null if it does not list the year).
    class Kern(val sitzung: Sitzung, val jahr: Int, val median: Double, val teilnehmer: Int, val vorher: Double?, val vorherTag: LocalDate?)

    fun coreOf(d: Datei): Kern? {
        val s = d.sitzungen.lastOrNull() ?: return null
        val spalte = s.spalten.firstOrNull { it != LANG } ?: return null
        val m = median(s, spalte) ?: return null
        val davor = d.sitzungen.dropLast(1).lastOrNull()
        val alt = davor?.let { median(it, spalte) }
        return Kern(s, spalte.toInt(), m, participantCount(s, spalte), alt, davor?.tag.takeIf { alt != null })
    }

    // what the market expects for December of a year (Fed funds futures); null if the path does not reach that far
    fun marketYearEndRate(pfad: List<Zinserwartung.Monat>, jahr: Int): Double? = pfad.firstOrNull { it.jahr == jahr && it.monat == 12 }?.zins
}
