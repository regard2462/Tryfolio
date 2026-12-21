package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Risk factors of the latest 10-K against those of the previous year (Item 1A, 0.88): which risks were added and which were
// dropped. Compared are the heading sentences of the risks (bold at the start of each risk, BerichtText.risikoliste) in the company's
// wording. A reworded heading counts as the same risk if enough words are the same. If the structure of the two
// reports does not yield a reliable comparison (too few headings, a section cut off, hardly any match), no
// comparison is shown and nothing is reported as new or removed. Source: SEC EDGAR, public submissions.
object RisikoVergleich {
    const val QUELLE = "U.S. Securities and Exchange Commission (EDGAR)"

    enum class Status { OK, NICHT_VERGLEICHBAR, KEIN_VORJAHR, KEIN_10K, FEHLER, OHNE_KONTAKT }

    // Evaluation per security; eingangNeu and eingangAlt are the submission dates (YYYY-MM-DD) of both reports, accNeu the latest
    // report (without a change of the report nothing has to be reread), abgerufen the last query to the SEC (ms)
    @Serializable
    class Ergebnis(
        val status: Int = Status.OK.ordinal,
        val neu: List<String> = emptyList(),
        val gestrichen: List<String> = emptyList(),
        val gleich: Int = 0,
        val eingangNeu: String = "",
        val eingangAlt: String = "",
        val accNeu: String = "",
        val abgerufen: Long = 0L,
    ) {
        val art: Status get() = Status.entries.getOrElse(status) { Status.FEHLER }
    }

    @Serializable
    class Datei(val werte: Map<String, Ergebnis> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // ------------------------------------------------------------ Comparison of the headings

    // Words without filler words, year numbers and plural s, so that „We may be subject to ... in 2025“ and „We may be subject to ... in
    // 2026“ read the same
    private val FUELLER = setOf(
        "the", "and", "our", "for", "from", "that", "with", "this", "these", "those", "may", "might", "could", "would", "will", "can", "its", "their", "have", "has",
        "are", "was", "were", "been", "not", "any", "such", "also", "than", "into", "over", "under", "which", "who", "other", "some", "all", "more", "most", "being",
    )

    internal fun wordList(s: String): Set<String> =
        s.lowercase().replace(Regex("[^a-z ]"), " ").split(' ').filter { it.length > 2 && it !in FUELLER }
            .map { if (it.length > 4 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }.toSet()

    // Similarity of two headings (0 to 1): Dice coefficient of the word sets; if the shorter one is almost entirely contained in the longer
    // (from five words), at least 0.7 applies
    internal fun isSimilar(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val gemeinsam = a.count { it in b }
        val dice = 2.0 * gemeinsam / (a.size + b.size)
        val kurz = minOf(a.size, b.size)
        val enthalten = if (kurz >= 5 && gemeinsam.toDouble() / kurz >= 0.9) 0.7 else 0.0
        return maxOf(dice, enthalten)
    }

    const val SCHWELLE = 0.45

    class Vergleich(val neu: List<String>, val gestrichen: List<String>, val gleich: Int)

    // One-to-one assignment, the most similar pairs first; what has no partner is new (in the new report) or removed
    // (only in the old one). The order of the lists is that of the respective report.
    fun compareWith(neu: List<String>, alt: List<String>): Vergleich {
        val wn = neu.map { wordList(it) }
        val wa = alt.map { wordList(it) }
        val paare = ArrayList<Triple<Int, Int, Double>>()
        for (i in neu.indices) for (j in alt.indices) {
            val w = isSimilar(wn[i], wa[j])
            if (w >= SCHWELLE) paare += Triple(i, j, w)
        }
        paare.sortWith(compareByDescending<Triple<Int, Int, Double>> { it.third }.thenBy { it.first }.thenBy { it.second })
        val neuBelegt = BooleanArray(neu.size)
        val altBelegt = BooleanArray(alt.size)
        var gleich = 0
        for ((i, j, _) in paare) {
            if (neuBelegt[i] || altBelegt[j]) continue
            neuBelegt[i] = true; altBelegt[j] = true; gleich++
        }
        return Vergleich(neu.filterIndexed { i, _ -> !neuBelegt[i] }, alt.filterIndexed { j, _ -> !altBelegt[j] }, gleich)
    }

    // Minimum number of recognized headings per report, limit for the ratio of the counts and share of the matched ones
    const val MIN_UEBERSCHRIFTEN = 5
    private const val MAX_VERHAELTNIS = 2.5
    private const val MIN_ANTEIL_GLEICH = 0.4
    const val MAX_LISTE = 40

    // Result from the lists of both reports; without a reliable basis NICHT_VERGLEICHBAR
    fun evaluate(neu: BerichtText.Risikoliste?, alt: BerichtText.Risikoliste?, eingangNeu: String, eingangAlt: String, acc: String, t: Long): Ergebnis {
        fun rejectInput() = Ergebnis(Status.NICHT_VERGLEICHBAR.ordinal, eingangNeu = eingangNeu, eingangAlt = eingangAlt, accNeu = acc, abgerufen = t)
        if (neu == null || alt == null || !neu.vollstaendig || !alt.vollstaendig) return rejectInput()
        val n = neu.ueberschriften; val a = alt.ueberschriften
        if (n.size < MIN_UEBERSCHRIFTEN || a.size < MIN_UEBERSCHRIFTEN) return rejectInput()
        if (maxOf(n.size, a.size).toDouble() / minOf(n.size, a.size) > MAX_VERHAELTNIS) return rejectInput()
        val v = compareWith(n, a)
        if (v.gleich < MIN_ANTEIL_GLEICH * minOf(n.size, a.size)) return rejectInput()
        return Ergebnis(
            Status.OK.ordinal, v.neu.take(MAX_LISTE), v.gestrichen.take(MAX_LISTE), v.gleich, eingangNeu, eingangAlt, acc, t,
        )
    }

    // ------------------------------------------------------------ Submissions (10-K)

    class Bericht(val acc: String, val eingang: String, val datei: String)

    // 10-K from columns of a submission list (only form 10-K, no amendments), newest first
    private fun reportsFromColumns(o: JsonObject): List<Bericht> {
        fun columnOf(k: String) = o[k]?.jsonArray?.map { it.jsonPrimitive.contentOrNull.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val nummern = columnOf("accessionNumber"); val tage = columnOf("filingDate"); val dateien = columnOf("primaryDocument")
        return formen.indices.filter { formen[it] == "10-K" }.mapNotNull { i ->
            val acc = nummern.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val datei = dateien.getOrNull(i)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Bericht(acc, tage.getOrNull(i).orEmpty(), datei)
        }.sortedByDescending { it.eingang }
    }

    // 10-K of the recent submissions (response of data.sec.gov/submissions)
    fun parseReports(subs: String): List<Bericht> = runCatching {
        reportsFromColumns(json.parseToJsonElement(subs).jsonObject["filings"]!!.jsonObject["recent"]!!.jsonObject)
    }.getOrDefault(emptyList())

    // 10-K of a file with older submissions (the columns are there without a wrapper)
    fun parseOlderReports(text: String): List<Bericht> = runCatching { reportsFromColumns(json.parseToJsonElement(text).jsonObject) }.getOrDefault(emptyList())

    // Names of the files with older submissions that submissions lists (newest first)
    fun olderFilingFiles(subs: String): List<String> = runCatching {
        json.parseToJsonElement(subs).jsonObject["filings"]!!.jsonObject["files"]!!.jsonArray
            .mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }.filter { Regex("^[A-Za-z0-9._-]+\\.json$").matches(it) }
    }.getOrDefault(emptyList())

    // The previous year's report: the next older 10-K, if it was filed about one year before the new one (250 to 500 days);
    // otherwise a year is missing or it is a different period and there is no comparison
    fun previousYear(neu: Bericht, liste: List<Bericht>): Bericht? {
        val tag = runCatching { java.time.LocalDate.parse(neu.eingang).toEpochDay() }.getOrNull() ?: return null
        return liste.filter { it.eingang < neu.eingang }.maxByOrNull { it.eingang }?.takeIf {
            val d = runCatching { java.time.LocalDate.parse(it.eingang).toEpochDay() }.getOrNull() ?: return@takeIf false
            tag - d in 250..500
        }
    }
}

// Network for the comparison: response text of the SEC (identifier with contact belongs in the implementation) and the main document of a 10-K
// (HTML) up to well beyond the start of the risk factors; null on error
interface RisikoAbruf {
    suspend fun sec(url: String): String?
    suspend fun reportOf(url: String): String?
}

// Fetch and storage of the comparison. Reading happens only when the person expands the row; the SEC is queried at most once
// per week per security, the two reports only if there is a new 10-K. A network error is not stored.
class RisikoVergleichAbruf(
    private val abruf: RisikoAbruf,
    private val speicher: FirmenSpeicher,
    private val jetzt: () -> Long,
    private val warte: suspend (Long) -> Unit = { delay(it) },
) {
    companion object {
        const val DATEI = "risiko_vergleich.json"
        const val WOCHE_MS = 7 * 86_400_000L
        const val PAUSE_MS = 1_000L
        private const val MAX_WERTE = 200
    }

    private val sperre = Mutex()
    private var stand: MutableMap<String, RisikoVergleich.Ergebnis>? = null

    private fun valuesOf(): MutableMap<String, RisikoVergleich.Ergebnis> =
        stand ?: (speicher.readFrom(DATEI)?.let { RisikoVergleich.readFrom(it) }?.werte?.toMutableMap() ?: HashMap()).also { stand = it }

    private fun putAway(symbol: String, e: RisikoVergleich.Ergebnis): RisikoVergleich.Ergebnis {
        val m = valuesOf()
        m[symbol] = e
        if (m.size > MAX_WERTE) m.entries.sortedBy { it.value.abgerufen }.take(m.size - MAX_WERTE).forEach { m.remove(it.key) }
        runCatching { speicher.writeOut(DATEI, RisikoVergleich.writeOut(RisikoVergleich.Datei(m))) }
        return e
    }

    // Stored state without fetch; null without state
    suspend fun storedValue(symbol: String): RisikoVergleich.Ergebnis? = sperre.withLock { valuesOf()[symbol] }

    private fun fehler(alt: RisikoVergleich.Ergebnis?) = alt ?: RisikoVergleich.Ergebnis(RisikoVergleich.Status.FEHLER.ordinal)

    suspend fun loadFrom(symbol: String, cik: String, mitSec: Boolean): RisikoVergleich.Ergebnis = sperre.withLock {
        val alt = valuesOf()[symbol]
        val t = jetzt()
        if (alt != null && alt.art != RisikoVergleich.Status.FEHLER && t - alt.abgerufen < WOCHE_MS) return@withLock alt
        if (!mitSec) return@withLock alt ?: RisikoVergleich.Ergebnis(RisikoVergleich.Status.OHNE_KONTAKT.ordinal)
        val subs = abruf.sec(SecBericht.submissionsUrl(cik)) ?: return@withLock fehler(alt)
        var liste = RisikoVergleich.parseReports(subs)
        val neu = liste.maxByOrNull { it.eingang }
            ?: return@withLock putAway(symbol, RisikoVergleich.Ergebnis(RisikoVergleich.Status.KEIN_10K.ordinal, abgerufen = t))
        // The same report as last time: only note the query
        if (alt != null && alt.accNeu == neu.acc && alt.art in setOf(RisikoVergleich.Status.OK, RisikoVergleich.Status.NICHT_VERGLEICHBAR, RisikoVergleich.Status.KEIN_VORJAHR)) {
            return@withLock putAway(symbol, RisikoVergleich.Ergebnis(alt.status, alt.neu, alt.gestrichen, alt.gleich, alt.eingangNeu, alt.eingangAlt, alt.accNeu, t))
        }
        var vor = RisikoVergleich.previousYear(neu, liste)
        // If the previous year's report is not among the recent submissions (many filings), the first file with older ones helps
        if (vor == null) {
            val datei = RisikoVergleich.olderFilingFiles(subs).firstOrNull()
            if (datei != null) {
                warte(PAUSE_MS)
                val text = abruf.sec("https://data.sec.gov/submissions/$datei") ?: return@withLock fehler(alt)
                liste = liste + RisikoVergleich.parseOlderReports(text)
                vor = RisikoVergleich.previousYear(neu, liste)
            }
        }
        if (vor == null) return@withLock putAway(symbol, RisikoVergleich.Ergebnis(RisikoVergleich.Status.KEIN_VORJAHR.ordinal, eingangNeu = neu.eingang, accNeu = neu.acc, abgerufen = t))
        warte(PAUSE_MS)
        val htmlNeu = abruf.reportOf(SecBericht.filingArchiveUrl(cik, neu.acc, neu.datei)) ?: return@withLock fehler(alt)
        warte(PAUSE_MS)
        val htmlAlt = abruf.reportOf(SecBericht.filingArchiveUrl(cik, vor.acc, vor.datei)) ?: return@withLock fehler(alt)
        val e = runCatching {
            RisikoVergleich.evaluate(BerichtText.riskList(htmlNeu), BerichtText.riskList(htmlAlt), neu.eingang, vor.eingang, neu.acc, t)
        }.getOrNull() ?: return@withLock fehler(alt)
        putAway(symbol, e)
    }
}
