package app.tryfolio.werkzeuge

import app.tryfolio.data.Candle
import app.tryfolio.engine.BranchenPeer
import app.tryfolio.engine.FinderRueckblick
import app.tryfolio.engine.SicSector
import app.tryfolio.engine.Splits
import app.tryfolio.engine.ValuationBacktest
import app.tryfolio.engine.ValuationBacktestStats
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecFormen
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

// Look back at the valuation models of the stock page (tool, not part of the app): at every month end since 2012 it values the members of the S&P 500 of that
// time with the real models, only with what was known then (ValuationBacktest), and measures the later return including dividends
// (ValuationBacktestStats). Writes only metrics to assets/indikatoren/valuation_backtest.json and tables for the report.
// Invocation: gradlew :desktop:valuationBacktest [-Pfacts=<companyfacts.zip>] [-PsecAgent=<client name for the SEC>] [-Pbericht=<file>] [-Panzahl=<n stocks>]
// Sources: members per day from assets/indizes/sp500_mitglieder.json (fja05680/sp500, MIT), Yahoo (prices, dividends, splits, rate of ten-year US bonds),
// Wikipedia (today's members with CIK and changes, CC BY-SA) and the SEC (companyfacts, public domain): one request per company, or from a local
// companyfacts.zip. Sector and industry come from the SIC code of the SEC (SicSector). Everything is cached under werkzeugdaten/rueckblick, a second run requests nothing anew. It waits between fetches and aborts if a
// source refuses.

private const val YAHOO_PAUSE_MS = 2_500L
private const val YAHOO_WAIT_MS = 120_000L
private const val RATE = "^TNX"
private const val SEC_PAUSE_MS = 500L
private const val WIKI_WAIT_MS = 30_000L

fun main(args: Array<String>) {
    fun arg(i: Int) = args.getOrNull(i)?.ifBlank { null }
    val target = File(arg(0) ?: error("target missing"))
    val assets = File(arg(1) ?: error("assets missing"))
    val table = arg(2)?.let { File(it) }
    val zip = arg(3)?.let { File(it) }?.takeIf { it.isFile }
    val agent = arg(4) ?: "valuation-backtest/1.0"
    val limit = arg(5)?.toIntOrNull()
    val folder = File(System.getProperty("tryfolio.daten") ?: "build/werkzeugdaten", "rueckblick").apply { mkdirs() }
    val members = FinderRueckblick.parseMembers(File(assets, "indizes/sp500_mitglieder.json").readText()) ?: error("member list unreadable")
    val sicOf = BranchenPeer.parseSicMapping(File(assets, BranchenPeer.SIC_DATEI).readText())?.sic.orEmpty()

    runBlocking {
        // null if Wikipedia refuses; then it is not asked again (delete *.refused to retry)
        suspend fun page(title: String, file: String): String? = cachedText(File(folder, "wiki/$file")) {
            val refused = File(folder, "wiki/$file.refused")
            if (refused.isFile) return@cachedText null
            suspend fun fetch() = request("https://en.wikipedia.org/api/rest_v1/page/html/$title", agent)
            var a = fetch()
            // Wikipedia names a waiting time of a few seconds when it is asked too often: wait once, clearly longer
            if (a.code == 429) { delay(WIKI_WAIT_MS); a = fetch() }
            delay(PAUSE_MS)
            if (!a.ok) { refused.parentFile.mkdirs(); refused.writeText("${a.code}") }
            a.text?.takeIf { a.ok }
        }
        val today = parseIndexMembers(page("List_of_S%26P_500_companies", "sp500.html") ?: error("no list of today's members"), emptyMap())
        val changes = page("Historical_components_of_the_S%26P_500", "historie.html")?.let { parseIndexChanges(it).first }
        // Without the changes a company that left could be mistaken for the one that replaced it on the same day. Then only renamings that lead to a member of
        // today count, for them the member list states the date of admission.
        val current = members.abschnitte.filter { it.bis == null }.map { FinderRueckblick.yahooTicker(it.kuerzel) }.toSet()
        val yahoo = FinderRueckblick.yahooTickerPerStint(members, changes.orEmpty())
            .mapValues { (a, s) -> if (changes != null || s in current) s else FinderRueckblick.yahooTicker(a.kuerzel) }
        System.err.println(if (changes == null) "Wikipedia: changes not available" else "Wikipedia: ${changes.size} changes")

        val index = chartOf(folder, SPX, agent).prices
        val rate = chartOf(folder, RATE, agent).prices
        check(index.size > 1000 && rate.size > 1000) { "index or rate missing" }
        val lastDay = FinderRueckblick.dayOf(index.last().t)
        // Last trading day of every month, as long as the shortest horizon is over
        val days = index.map { FinderRueckblick.dayOf(it.t) }.filter { it >= LocalDate.parse(START).toEpochDay() }
            .groupBy { LocalDate.ofEpochDay(it).withDayOfMonth(1) }.values.map { it.max() }.sorted()
            .filter { LocalDate.ofEpochDay(it).plusMonths(ValuationBacktestStats.HORIZONS.min().toLong()).toEpochDay() <= lastDay }
        val firstDay = members.abschnitte.mapNotNull { a -> days.firstOrNull { a.isInIndex(it) }?.let { a to it } }.toMap()
        val tickers = firstDay.keys.map { yahoo.getValue(it) }.toSortedSet().toList().let { l -> limit?.let { n -> l.filterIndexed { i, _ -> i % maxOf(1, l.size / n) == 0 } } ?: l }
        System.err.println("${days.size} days, ${tickers.size} tickers")

        // Prices first: without prices no further request
        val charts = tickers.withIndex().associate { (i, s) ->
            if (i % 50 == 0) System.err.println("prices ${i + 1}/${tickers.size}")
            s to chartOf(folder, s, agent)
        }
        System.err.println("without prices: ${charts.count { it.value.prices.isEmpty() }}")
        val prices = charts.mapValues { it.value.prices }
            .filter { (s, k) -> firstDay.any { (a, e) -> yahoo[a] == s && FinderRueckblick.hasPricesFor(k, e) } }
        System.err.println("with matching prices: ${prices.size}")

        // CIK: today's members from Wikipedia, others from the ticker list of the SEC
        val cik = HashMap<String, Long>()
        if (zip == null || prices.keys.any { s -> today.none { it.symbol == s } }) {
            val list = cachedText(File(folder, "sec/company_tickers.json")) { secText("https://www.sec.gov/files/company_tickers.json", agent) }!!
            (Json.parseToJsonElement(list) as JsonObject).values.forEach { e ->
                val o = e as? JsonObject ?: return@forEach
                val s = (o["ticker"] as? JsonPrimitive)?.content?.let { FinderRueckblick.yahooTicker(it) } ?: return@forEach
                (o["cik_str"] as? JsonPrimitive)?.content?.toLongOrNull()?.let { cik.putIfAbsent(s, it) }
            }
        }
        today.forEach { m -> m.cik?.let { cik[m.symbol] = it } }
        val missing = prices.keys.filter { it !in cik }
        System.err.println("without CIK: ${missing.size} $missing")

        val companies = ArrayList<ValuationBacktest.Company>()
        val withoutReports = ArrayList<String>()
        val withoutSector = ArrayList<String>()
        val archive = zip?.let { java.util.zip.ZipFile(it) }
        for ((n, entry) in prices.entries.withIndex()) {
            val (s, k) = entry
            val id = cik[s] ?: continue
            suspend fun reportsOf(cikNumber: Long): ValuationBacktest.Reports? {
                val name = "CIK" + cikNumber.toString().padStart(10, '0') + ".json"
                val text = if (archive != null) archive.getEntry(name)?.let { e -> archive.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
                else cachedReports(File(folder, "sec/$name.gz")) { secText("https://data.sec.gov/api/xbrl/companyfacts/$name", agent, true) }
                return text?.let { ValuationBacktest.parseReports(it) }
            }
            val predecessors = SecFormen.VORGAENGER[s].orEmpty().mapNotNull { it.trimStart('0').toLongOrNull() }.filter { it != id }
            val reports = (listOf(id) + predecessors).mapNotNull { reportsOf(it) }.reduceOrNull { a, b -> a.withPredecessor(b) }
            if (reports == null || reports.filingDays.isEmpty()) { withoutReports += s; continue }
            // The bundled mapping has gaps, then the SEC's own entry of the company counts
            val sic = sicOf[id] ?: sicFromSec(File(folder, "sic/$id.txt"), id, agent)
            val sector = SicSector.entryFor(sic)
            if (sector == null) { withoutSector += s; continue }
            val chart = charts.getValue(s)
            companies += ValuationBacktest.Company(s, sector.sector, sector.industry, k, chart.dividends, chart.splits, reports)
            if (n % 50 == 0) System.err.println("${n + 1}/${prices.size} $s")
        }
        archive?.close()
        System.err.println("companies: ${companies.size}, without reports: ${withoutReports.size} $withoutReports, without sector: ${withoutSector.size} $withoutSector")

        val measurable = { a: FinderRueckblick.Abschnitt -> prices[yahoo.getValue(a)]?.let { k -> firstDay[a]?.let { FinderRueckblick.hasPricesFor(k, it) } } == true }
        val wanted = days.associateWith { FinderRueckblick.membersOnDate(members, yahoo, measurable, it) }
        val market = ValuationBacktest.Market(index, rate)
        val byDay = ConcurrentHashMap<Long, MutableList<ValuationBacktest.Observation>>()
        days.forEach { byDay[it] = java.util.Collections.synchronizedList(ArrayList()) }
        companies.parallelStream().forEach { c ->
            val memo = ValuationBacktest.Memo()
            for (d in days) {
                if (c.symbol !in wanted.getValue(d).second) continue
                ValuationBacktest.observe(c, market, d, lastDay, ValuationBacktestStats.HORIZONS, memo)?.let { byDay.getValue(d) += it }
            }
        }
        val result = days.map { d -> ValuationBacktestStats.Day(d, wanted.getValue(d).first, byDay.getValue(d).sortedBy { it.symbol }) }
        val report = ValuationBacktestStats.report(result, LocalDate.now().toString())
        writeRaw(File(folder, "valuation_observations.csv"), result)
        val text = tables(report)
        (table ?: File(folder, "valuation_backtest.md")).apply { parentFile?.mkdirs() }.writeText(text)
        System.err.println(text)
        // A trial with a few stocks does not overwrite the file of the app
        if (limit == null) {
            target.parentFile?.mkdirs()
            target.writeText(ValuationBacktestStats.write(report) + "\n")
        }
    }
}

private class Answer(val code: Int, val text: String?, val retryAfter: Long?) {
    val ok: Boolean get() = code in 200..299 && text != null
}

// Plain request without the source management of the app (ranking, pauses), so that a refusal is seen as such. code 0: no connection, text is the reason.
private fun request(url: String, agent: String): Answer = try {
    val c = URI(url).toURL().openConnection() as HttpURLConnection
    c.connectTimeout = 15_000
    c.readTimeout = 60_000
    c.setRequestProperty("User-Agent", agent)
    c.setRequestProperty("Accept-Encoding", "gzip")
    val code = c.responseCode
    val stream = (if (code >= 400) c.errorStream else c.inputStream)?.let { if (c.contentEncoding == "gzip") GZIPInputStream(it) else it }
    Answer(code, stream?.use { it.readBytes().toString(Charsets.UTF_8) }, c.getHeaderField("Retry-After")?.toLongOrNull())
} catch (e: IOException) {
    Answer(0, e.toString(), null)
}

private suspend fun cachedText(f: File, fetch: suspend () -> String?): String? {
    if (f.isFile && f.length() > 1_000) return f.readText()
    val text = fetch() ?: return null
    f.parentFile.mkdirs()
    f.writeText(text)
    return text
}

// Empty file: the SEC has no figures for the company
private suspend fun cachedReports(f: File, fetch: suspend () -> String): String? {
    if (!f.isFile) {
        val text = fetch()
        f.parentFile.mkdirs()
        val part = File(f.parentFile, f.name + ".part")
        GZIPOutputStream(part.outputStream()).use { it.write(text.toByteArray()) }
        check(part.renameTo(f)) { "cannot store ${f.name}" }
    }
    return GZIPInputStream(f.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }.ifBlank { null }
}

private suspend fun secText(url: String, agent: String, emptyIfMissing: Boolean = false): String {
    val a = request(url, agent)
    delay(SEC_PAUSE_MS)
    abortOnBlock(a.code)
    if (a.code == 404 && emptyIfMissing) return ""
    return a.text?.takeIf { a.ok } ?: error("SEC does not answer (${a.code}) for $url")
}

// SIC code from the company's entry at the SEC, empty if it has none
private suspend fun sicFromSec(f: File, cik: Long, agent: String): String {
    if (!f.isFile) {
        val text = secText("https://data.sec.gov/submissions/CIK" + cik.toString().padStart(10, '0') + ".json", agent, true)
        f.parentFile.mkdirs()
        f.writeText(((runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject)?.get("sic") as? JsonPrimitive)?.content.orEmpty())
    }
    return f.readText().trim()
}

// Daily closing prices, dividends and splits of the whole history, as Yahoo states them today (adjusted for splits)
private class Chart(val prices: List<Candle>, val dividends: List<MarketApi.DividendEvent>, val splits: List<Splits.Split>)

// One request per stock. Yahoo limits requests per address: after a refusal one long wait, after the second one the run ends and continues from the cache next
// time. Only a real answer is stored: the file is empty if Yahoo does not know the ticker (404), never after a failed request.
private suspend fun chartOf(folder: File, s: String, agent: String): Chart {
    val f = File(folder, "charts/${fileNameFor(s)}.csv")
    if (!f.isFile) {
        val until = System.currentTimeMillis() / 1000
        suspend fun fetch() = request("$Q1/v8/finance/chart/${URLEncoder.encode(s, "UTF-8")}?interval=1d&period1=0&period2=$until&events=div,split", agent)
        var a = fetch()
        if (a.code == 429 || a.code == 0) {
            System.err.println("Yahoo: ${a.code} ${a.text?.take(80)} for $s, asks for ${a.retryAfter} s, waiting")
            delay(maxOf(YAHOO_WAIT_MS, (a.retryAfter ?: 0L) * 1000L)); a = fetch()
        }
        delay(YAHOO_PAUSE_MS)
        val body = if (a.code == 404) null else a.text?.takeIf { a.ok } ?: error("Yahoo does not answer (${a.code}) for $s, continue later")
        val lines = body?.let { chartLines(it) }.orEmpty()
        f.parentFile.mkdirs()
        f.writeText(lines.joinToString("\n"))
    }
    val rows = f.readLines().map { it.split(';') }
    fun of(kind: String) = rows.filter { it[0] == kind }.sortedBy { it[1].toLong() }
    return Chart(
        of("p").map { r -> r[2].toDouble().let { Candle(r[1].toLong(), it, it, it, it) } }, of("d").map { MarketApi.DividendEvent(it[1].toLong(), it[2].toDouble()) },
        of("s").map { Splits.Split(it[1].toLong(), it[2].toDouble(), it[3].toDouble()) },
    )
}

// Lines "p;time;close", "d;time;amount", "s;time;numerator;denominator" from the answer of the chart endpoint
internal fun chartLines(body: String): List<String> {
    val r = (((Json.parseToJsonElement(body) as? JsonObject)?.get("chart") as? JsonObject)?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject ?: return emptyList()
    fun number(e: Any?) = (e as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    val times = (r["timestamp"] as? JsonArray).orEmpty()
    val close = ((((r["indicators"] as? JsonObject)?.get("quote") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("close") as? JsonArray).orEmpty()
    // Days before 1970 have negative times
    fun ms(e: Any?) = (e as? JsonPrimitive)?.content?.toDoubleOrNull()?.let { it.toLong() * 1000L }
    val out = times.indices.mapNotNullTo(ArrayList()) { i -> number(close.getOrNull(i))?.let { c -> ms(times[i])?.let { "p;$it;$c" } } }
    fun events(kind: String) = ((r["events"] as? JsonObject)?.get(kind) as? JsonObject)?.values.orEmpty().mapNotNull { it as? JsonObject }
    events("dividends").forEach { e -> number(e["amount"])?.let { v -> ms(e["date"])?.let { out += "d;$it;$v" } } }
    events("splits").forEach { e -> number(e["numerator"])?.let { n -> number(e["denominator"])?.let { d -> ms(e["date"])?.let { out += "s;$it;$n;$d" } } } }
    return out
}

// Every single valuation, only for checking (stays in the cache folder)
private fun writeRaw(f: File, days: List<ValuationBacktestStats.Day>) = f.bufferedWriter().use { w ->
    w.write("day;symbol;price;fair;plain;earningsYield;rating;uncertainty;r12;r36;r60;models\n")
    for (d in days) for (o in d.stocks) {
        w.write(
            listOf(
                FinderRueckblick.dateOf(d.day), o.symbol, o.price, o.fair, o.plainMedian, o.earningsYield, o.rating, o.uncertainty, o.returns[12], o.returns[36], o.returns[60],
                o.models.entries.joinToString(" ") { "${it.key}=${it.value}" },
            ).joinToString(";") { it?.toString().orEmpty() } + "\n",
        )
    }
}

private fun n(x: Double?, digits: Int = 3): String = if (x == null) "–" else String.format(Locale.ROOT, "%.${digits}f", x)

private fun tables(r: ValuationBacktestStats.Report): String = buildString {
    appendLine("${r.from} to ${r.to}, ${r.days} days; per day ${r.members} members, ${r.measured} measured, ${r.valued} with a verdict; median of fair value / price ${n(r.level, 2)}; ratings ${r.shares.mapValues { n(it.value, 2) }}")
    fun signals(title: String, l: List<ValuationBacktestStats.Signal>) {
        appendLine("\n### $title\n| name | months | correlation | error | t | before ${ValuationBacktestStats.SPLIT_YEAR} | since | positive | spread p.a. | days | stocks | evidence |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|")
        l.forEach { appendLine("| ${it.name} | ${it.months} | ${n(it.correlation)} | ${n(it.error)} | ${n(if (it.error > 0) it.correlation / it.error else 0.0, 1)} | ${n(it.before)} | ${n(it.since)} | ${n(it.positive, 2)} | ${n(it.spread)} | ${it.days} | ${it.stocks} | ${it.evidence} |") }
    }
    signals("Fair value against simple measures", r.signals)
    signals("Single models", r.models)
    signals("Fair value by uncertainty", r.uncertainty)
    appendLine("\n### Ratings\n| rating | months | excess p.a. | error | before | since | ahead | days | stocks | evidence |\n|---|---|---|---|---|---|---|---|---|---|")
    r.ratings.forEach { appendLine("| ${it.name} | ${it.months} | ${n(it.excess)} | ${n(it.error)} | ${n(it.before)} | ${n(it.since)} | ${n(it.ahead, 2)} | ${it.days} | ${it.stocks} | ${it.evidence} |") }
}
