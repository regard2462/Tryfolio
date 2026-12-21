package app.tryfolio.engine

import app.tryfolio.engine.Fruehwarnung.Ampel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.YearMonth

// Fallback sources: free, openly usable data on valuation, margin loans, supply chains, freight, semiconductors and
// mentions on the web. Here are addresses, parsers and assessment, the fetches are in market/Ersatzabrufe.kt. Everything is
// only loaded at runtime, none of it ships with the app.
object Ersatzquellen {

    // ------------------------------------------------------------ Addresses

    // FRED CSV of a series from a day on. All series used here are public domain according to FRED (name the source).
    fun fredUrl(reihe: String, von: LocalDate) = "https://fred.stlouisfed.org/graph/fredgraph.csv?id=$reihe&cosd=$von"

    // Loans of securities dealers to their customers (margin loans and other receivables), Financial Accounts
    // of the Fed (Z.1), quarters, million dollars. Fallback for FINRA's margin debt.
    const val MARGIN_REIHE = "BOGZ1FL663067003Q"

    // Robert Shiller's page with the continuously updated file ie_data.xls (the old Yale file ends in 2023).
    const val SHILLER_SEITE = "https://shillerdata.com/"

    // Global Supply Chain Pressure Index of the Federal Reserve Bank of New York, monthly values from January 1998.
    const val GSCPI_DATEI = "https://www.newyorkfed.org/medialibrary/research/interactives/gscpi/downloads/gscpi_data.xlsx"
    const val GSCPI_SEITE = "https://www.newyorkfed.org/research/policy/gscpi"
    val GSCPI_START: YearMonth = YearMonth.of(1998, 1)

    // Search of Hacker News posts (Algolia, open interface without key): hits since seit (Unix seconds).
    fun hackerNewsUrl(begriff: String, seit: Long) =
        "https://hn.algolia.com/api/v1/search_by_date?query=" + java.net.URLEncoder.encode("\"$begriff\"", "UTF-8") +
            "&tags=story&numericFilters=created_at_i%3E$seit&hitsPerPage=0"

    // Use of a hashtag on mastodon.social in the last seven days (only numbers, no posts).
    fun mastodonUrl(tag: String) = "https://mastodon.social/api/v1/tags/" + java.net.URLEncoder.encode(tag, "UTF-8")

    // ------------------------------------------------------------ Signals on freight, supply chains and semiconductors

    const val LIEFERKETTEN = "lieferketten"
    const val FRACHT = "fracht"
    const val BAHN = "bahn"
    const val HALBLEITER = "halbleiter"

    // Display order
    val SIGNALE = listOf(LIEFERKETTEN, FRACHT, BAHN, HALBLEITER)

    // Monthly series at FRED: freight index of the US Department of Transportation (BTS, truck, rail, ship, pipeline, air freight),
    // rail freight cars (BTS, seasonally adjusted) and production of semiconductors and components (Fed).
    val FRED_SIGNALE = mapOf(
        FRACHT to "TSIFRGHT",
        BAHN to "RAILFRTCARLOADSD11",
        HALBLEITER to "IPG3344S",
    )

    // Pages for humans
    fun pageFor(k: String): String = when (k) {
        LIEFERKETTEN -> GSCPI_SEITE
        else -> "https://fred.stlouisfed.org/series/" + (FRED_SIGNALE[k] ?: "")
    }

    // A signal: wert in the unit of the source, stand as day since 1970 (month end or start of month),
    // jahr: change against the same month of the previous year in % (for GSCPI in points), vormonat likewise against the previous month.
    data class Signal(
        val schluessel: String,
        val ampel: Ampel,
        val wert: Double,
        val stand: Long,
        val jahr: Double?,
        val vormonat: Double?,
    )

    // Monthly series against the same month of the previous year. From 3 % less red, less than in the previous year yellow. Null without
    // a previous-year month or with fewer than 13 months.
    fun yearComparison(schluessel: String, reihe: List<Pair<Long, Double>>): Signal? {
        val r = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        if (r.size < 13) return null
        val letzter = r.last()
        val monat = YearMonth.from(LocalDate.ofEpochDay(letzter.first))
        fun valueInMonth(m: YearMonth) = r.lastOrNull { YearMonth.from(LocalDate.ofEpochDay(it.first)) == m }?.second
        val vorjahr = valueInMonth(monat.minusYears(1)) ?: return null
        val vormonat = valueInMonth(monat.minusMonths(1))
        val jahr = (letzter.second / vorjahr - 1) * 100
        val ampel = when {
            jahr <= -3 -> Ampel.ROT
            jahr < 0 -> Ampel.GELB
            else -> Ampel.GRUEN
        }
        return Signal(schluessel, ampel, letzter.second, letzter.first, jahr, vormonat?.let { (letzter.second / it - 1) * 100 })
    }

    // Supply chains: the GSCPI measures in standard deviations how far the pressure deviates from the long-term average.
    // From 0.5 yellow, from 1.5 red (in 2021 it was at a good 4). Changes in points.
    fun supplyChainSignal(reihe: List<Pair<Long, Double>>): Signal? {
        val r = reihe.filter { it.second.isFinite() }.sortedBy { it.first }
        val letzter = r.lastOrNull() ?: return null
        val ampel = when {
            letzter.second >= 1.5 -> Ampel.ROT
            letzter.second >= 0.5 -> Ampel.GELB
            else -> Ampel.GRUEN
        }
        val vorjahr = r.getOrNull(r.size - 13)
        val vormonat = r.getOrNull(r.size - 2)
        return Signal(LIEFERKETTEN, ampel, letzter.second, letzter.first, vorjahr?.let { letzter.second - it.second }, vormonat?.let { letzter.second - it.second })
    }

    // GSCPI from the Excel file of the New York Fed. The date there is stored as text, which XlsLeser does not read; but the
    // monthly values are in an unbroken column from January 1998. So counting starts from the first value. If
    // the last month does not fit the time (more than half a year old or in the future), the file is structured differently
    // and the result is empty. Result: (month end as day since 1970, value), oldest first.
    fun gscpiFromSheets(blaetter: List<Map<Int, Map<Int, Double>>>, heute: LocalDate = LocalDate.now()): List<Pair<Long, Double>> {
        fun valuesOf(b: Map<Int, Map<Int, Double>>) = b.entries.filter { (_, z) -> z[1]?.let { it.isFinite() && it in -10.0..20.0 } == true && z[0] == null }
            .sortedBy { it.key }
        val blatt = blaetter.maxByOrNull { valuesOf(it).size } ?: return emptyList()
        val zeilen = valuesOf(blatt)
        if (zeilen.size < 24) return emptyList()
        // Unbroken: every row follows directly on the previous one
        if (zeilen.zipWithNext().any { (a, b) -> b.key != a.key + 1 }) return emptyList()
        val letzter = GSCPI_START.plusMonths((zeilen.size - 1).toLong())
        val jetzt = YearMonth.from(heute)
        if (letzter.isAfter(jetzt) || letzter.isBefore(jetzt.minusMonths(6))) return emptyList()
        return zeilen.mapIndexed { i, e -> GSCPI_START.plusMonths(i.toLong()).atEndOfMonth().toEpochDay() to e.value[1]!! }
    }

    fun parseGscpi(datei: ByteArray, heute: LocalDate = LocalDate.now()): List<Pair<Long, Double>> =
        XlsLeser.workbookStream(datei)?.let { gscpiFromSheets(XlsLeser.numbersIn(it), heute) }.orEmpty()

    // ------------------------------------------------------------ Valuation (bubble detector)

    // Shiller P/E (CAPE): price of the S&P 500 divided by the inflation-adjusted earnings of the last ten years.
    // rang: share of the months since 1881 in which it was lower, in %. schnitt: mean of all months. reihe: all
    // months as (first day of the month since 1970, value), oldest first, for the history on the card.
    data class Cape(val wert: Double, val jahr: Int, val monat: Int, val rang: Double, val schnitt: Double, val reihe: List<Pair<Long, Double>> = emptyList()) {
        val stand: Long get() = YearMonth.of(jahr, monat).atDay(1).toEpochDay()
    }

    // Link to ie_data.xls on the page of shillerdata.com (the file is at a storage service, the address
    // changes with every new version).
    fun shillerLink(html: String): String? =
        Regex("""href="((?:https?:)?//[^"]+/ie_data\.xls[^"]*)"""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
            ?.let { if (it.startsWith("//")) "https:$it" else it }
            ?.replace("&amp;", "&")

    // CAPE from ie_data.xls: sheet „Data“, column 0 the date as year.month (1871.01 to 2026.1 for October), column
    // 12 the CAPE. The sheet with the most such rows is searched for; values outside 3 to 100 do not count.
    fun capeFromSheets(blaetter: List<Map<Int, Map<Int, Double>>>, spalte: Int = 12): Cape? {
        fun linesFor(b: Map<Int, Map<Int, Double>>) = b.values.mapNotNull { z ->
            val d = z[0]?.takeIf { it in 1871.0..2200.0 } ?: return@mapNotNull null
            val c = z[spalte]?.takeIf { it.isFinite() && it in 3.0..100.0 } ?: return@mapNotNull null
            val jahr = kotlin.math.floor(d).toInt()
            val monat = Math.round((d - jahr) * 100).toInt()
            if (monat !in 1..12) return@mapNotNull null
            Triple(jahr, monat, c)
        }
        val liste = blaetter.map { linesFor(it) }.maxByOrNull { it.size }?.takeIf { it.size >= 120 } ?: return null
        val letzte = liste.maxBy { it.first * 12 + it.second }
        val darunter = liste.count { it.third < letzte.third }
        val reihe = liste.sortedBy { it.first * 12 + it.second }.distinctBy { it.first * 12 + it.second }
            .map { YearMonth.of(it.first, it.second).atDay(1).toEpochDay() to it.third }
        return Cape(letzte.third, letzte.first, letzte.second, darunter * 100.0 / (liste.size - 1).coerceAtLeast(1), liste.map { it.third }.average(), reihe)
    }

    fun parseCape(datei: ByteArray): Cape? = XlsLeser.workbookStream(datei)?.let { capeFromSheets(XlsLeser.numbersIn(it)) }

    // Margin loans: state of the most recent quarter and growth against the same quarter of the previous year in %. verlauf: this
    // growth per quarter as (day since 1970, %), oldest first.
    data class Margin(val stand: Long, val milliarden: Double, val wachstum: Double, val verlauf: List<Pair<Long, Double>> = emptyList())

    fun margin(reihe: List<Pair<Long, Double>>): Margin? {
        val r = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        val letzter = r.lastOrNull() ?: return null
        fun previousYear(t: Long): Pair<Long, Double>? {
            val ziel = LocalDate.ofEpochDay(t).minusYears(1).toEpochDay()
            return r.lastOrNull { kotlin.math.abs(it.first - ziel) <= 10 }
        }
        val v = previousYear(letzter.first) ?: return null
        val verlauf = r.mapNotNull { p -> previousYear(p.first)?.let { p.first to (p.second / it.second - 1) * 100 } }
        return Margin(letzter.first, letzter.second / 1000, (letzter.second / v.second - 1) * 100, verlauf)
    }

    // ------------------------------------------------------------ Mentions on open networks

    private val RECHTSFORM = Regex(
        "(?i)[,.]?\\s+(inc|incorporated|corp|corporation|co|company|ltd|limited|plc|ag|se|sa|s\\.a|nv|n\\.v|holdings?|group|" +
            "class [a-c]|common stock|ordinary shares|adr|the)\\.?\$",
    )

    // Name of a company without legal form and suffixes, for the search („Alphabet Inc. Class A“ becomes „Alphabet“).
    fun searchName(name: String): String {
        var n = name.replace(Regex("\\(.*?\\)"), " ").replace(Regex("\\s+"), " ").trim()
        while (true) {
            val kuerzer = RECHTSFORM.replace(n, "").trim().trimEnd(',', '.', '-').trim()
            if (kuerzer == n || kuerzer.isEmpty()) break
            n = kuerzer
        }
        return n
    }

    // Hashtag from the search name: only letters and digits, lowercase. Null if too short or too long.
    fun hashtag(name: String): String? =
        searchName(name).lowercase().filter { it.isLetterOrDigit() }.takeIf { it.length in 3..24 }

    // Number of hits in the response of the Hacker News search.
    fun hackerNewsHits(json: String): Int? = runCatching {
        ((Json.parseToJsonElement(json) as? JsonObject)?.get("nbHits") as? JsonPrimitive)?.content?.toIntOrNull()
    }.getOrNull()

    // Day (since 1970), posts and accounts per day from the Mastodon response, oldest first.
    data class TagNutzung(val tag: Long, val beitraege: Int, val konten: Int)

    fun mastodonHistory(json: String): List<TagNutzung> = runCatching {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: return emptyList()
        (o["history"] as? JsonArray).orEmpty().mapNotNull { e ->
            val h = e as? JsonObject ?: return@mapNotNull null
            fun numberFrom(k: String) = (h[k] as? JsonPrimitive)?.content?.toLongOrNull()
            val tag = numberFrom("day") ?: return@mapNotNull null
            TagNutzung(Math.floorDiv(tag, 86_400L), (numberFrom("uses") ?: 0L).toInt(), (numberFrom("accounts") ?: 0L).toInt())
        }.sortedBy { it.tag }
    }.getOrDefault(emptyList())

    // Posts on Hacker News: last seven days and weekly average of the four weeks before (from the hits of the
    // last 35 days). veraenderung in %, null without hits before.
    data class HackerNews(val woche: Int, val schnittVorher: Double) {
        val veraenderung: Double? get() = if (schnittVorher > 0) (woche / schnittVorher - 1) * 100 else null
    }

    fun hackerNews(woche: Int, fuenfWochen: Int): HackerNews =
        HackerNews(woche, (fuenfWochen - woche).coerceAtLeast(0) / 4.0)
}
