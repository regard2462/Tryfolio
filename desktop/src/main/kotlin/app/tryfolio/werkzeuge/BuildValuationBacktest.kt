package app.tryfolio.werkzeuge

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
// Sources: members per day from assets/indizes/sp500_mitglieder.json (fja05680/sp500, MIT), Yahoo (prices, dividends, splits, sector, rate of ten-year US bonds),
// Wikipedia (today's members with CIK and changes, CC BY-SA) and the SEC (companyfacts, public domain): one request per company, or from a local
// companyfacts.zip. Everything is cached under werkzeugdaten/rueckblick, a second run requests nothing anew. It waits between fetches and aborts if a
// source refuses.

private const val RATE = "^TNX"
private const val SEC_PAUSE_MS = 500L
private const val MAX_FACTS = 60_000_000

fun main(args: Array<String>) {
    fun arg(i: Int) = args.getOrNull(i)?.ifBlank { null }
    val target = File(arg(0) ?: error("target missing"))
    val assets = File(arg(1) ?: error("assets missing"))
    val table = arg(2)?.let { File(it) }
    val zip = arg(3)?.let { File(it) }?.takeIf { it.isFile }
    val agent = arg(4) ?: "valuation-backtest/1.0"
    val limit = arg(5)?.toIntOrNull()
    val folder = File(System.getProperty("tryfolio.daten") ?: "build/werkzeugdaten", "rueckblick").apply { mkdirs() }
    val api = MarketApi()
    val members = FinderRueckblick.parseMembers(File(assets, "indizes/sp500_mitglieder.json").readText()) ?: error("member list unreadable")
    val sicOf = BranchenPeer.parseSicMapping(File(assets, BranchenPeer.SIC_DATEI).readText())?.sic.orEmpty()

    runBlocking {
        suspend fun page(title: String, file: String): String = cachedText(File(folder, "wiki/$file")) {
            val a = api.buildRequest("https://en.wikipedia.org/api/rest_v1/page/html/$title", kopf = mapOf("Accept" to "text/html"), max = 8_000_000)
            delay(PAUSE_MS)
            a.text?.takeIf { a.ok } ?: error("Wikipedia does not answer (${a.code})")
        }
        val today = parseIndexMembers(page("List_of_S%26P_500_companies", "sp500.html"), emptyMap())
        val (changes, _) = parseIndexChanges(page("Historical_components_of_the_S%26P_500", "historie.html"))
        val yahoo = FinderRueckblick.yahooTickerPerStint(members, changes)

        val index = pricesOf(api, folder, SPX)
        val rate = pricesOf(api, folder, RATE)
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
        val prices = tickers.associateWith { pricesOf(api, folder, it) }
            .filter { (s, k) -> firstDay.any { (a, e) -> yahoo[a] == s && FinderRueckblick.hasPricesFor(k, e) } }
        System.err.println("with matching prices: ${prices.size}")

        // CIK: today's members from Wikipedia, others from the ticker list of the SEC
        val cik = HashMap<String, Long>()
        if (zip == null || prices.keys.any { s -> today.none { it.symbol == s } }) {
            val list = cachedText(File(folder, "sec/company_tickers.json")) { secText(api, "https://www.sec.gov/files/company_tickers.json", agent) }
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
        var fromSic = 0
        val archive = zip?.let { java.util.zip.ZipFile(it) }
        for ((n, entry) in prices.entries.withIndex()) {
            val (s, k) = entry
            val id = cik[s] ?: continue
            suspend fun reportsOf(cikNumber: Long): ValuationBacktest.Reports? {
                val name = "CIK" + cikNumber.toString().padStart(10, '0') + ".json"
                val text = if (archive != null) archive.getEntry(name)?.let { e -> archive.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
                else cachedReports(File(folder, "sec/$name.gz")) { secText(api, "https://data.sec.gov/api/xbrl/companyfacts/$name", agent, true) }
                return text?.let { ValuationBacktest.parseReports(it) }
            }
            val predecessors = SecFormen.VORGAENGER[s].orEmpty().mapNotNull { it.trimStart('0').toLongOrNull() }.filter { it != id }
            val reports = (listOf(id) + predecessors).mapNotNull { reportsOf(it) }.reduceOrNull { a, b -> a.withPredecessor(b) }
            if (reports == null || reports.filingDays.isEmpty()) { withoutReports += s; continue }
            val split: List<Splits.Split> = splits(api, folder, s)
            val (sector, industry) = profileOf(api, folder, s) ?: SicSector.entryFor(sicOf[id].orEmpty())?.let { fromSic++; it.sector to it.industry } ?: continue
            companies += ValuationBacktest.Company(s, sector, industry, k, dividendsOf(api, folder, s), split, reports)
            if (n % 50 == 0) System.err.println("${n + 1}/${prices.size} $s")
        }
        archive?.close()
        System.err.println("companies: ${companies.size}, without reports: ${withoutReports.size} $withoutReports, sector from SIC: $fromSic")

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

private suspend fun cachedText(f: File, fetch: suspend () -> String): String {
    if (f.isFile && f.length() > 1_000) return f.readText()
    val text = fetch()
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

private suspend fun secText(api: MarketApi, url: String, agent: String, emptyIfMissing: Boolean = false): String {
    val a = api.buildRequest(url, mapOf("User-Agent" to agent, "Accept" to "application/json"), max = MAX_FACTS)
    delay(SEC_PAUSE_MS)
    abortOnBlock(a.code)
    if (a.code == 404 && emptyIfMissing) return ""
    return a.text?.takeIf { a.ok } ?: error("SEC does not answer (${a.code}) for $url")
}

// Dividends per share of the whole history, adjusted for splits
private suspend fun dividendsOf(api: MarketApi, folder: File, s: String): List<MarketApi.DividendEvent> {
    val f = File(folder, "dividends/${fileNameFor(s)}.csv")
    if (!f.isFile) {
        val until = System.currentTimeMillis() / 1000
        val a = api.buildRequest("$Q1/v8/finance/chart/${URLEncoder.encode(s, "UTF-8")}?interval=1mo&period1=0&period2=$until&events=div")
        delay(PAUSE_MS)
        abortOnBlock(a.code)
        val body = a.text?.takeIf { a.ok } ?: error("no dividends for $s (${a.code})")
        val result = (((Json.parseToJsonElement(body) as JsonObject)["chart"] as? JsonObject)?.get("result") as? JsonArray)?.firstOrNull() as? JsonObject
        val lines = ((result?.get("events") as? JsonObject)?.get("dividends") as? JsonObject)?.values.orEmpty().mapNotNull { e ->
            fun v(k: String) = ((e as? JsonObject)?.get(k) as? JsonPrimitive)?.content?.toDoubleOrNull()
            "${(v("date") ?: return@mapNotNull null).toLong() * 1000L};${v("amount") ?: return@mapNotNull null}"
        }
        f.parentFile.mkdirs()
        f.writeText(lines.joinToString("\n"))
    }
    return f.readLines().mapNotNull { z ->
        val p = z.split(';')
        MarketApi.DividendEvent(p[0].toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null)
    }.sortedBy { it.exDate }
}

// Sector and industry of today; null without a profile (delisted)
private suspend fun profileOf(api: MarketApi, folder: File, s: String): Pair<String, String>? {
    val f = File(folder, "profile/${fileNameFor(s)}.txt")
    if (!f.isFile) {
        val p = api.profile(s)
        delay(PAUSE_MS)
        f.parentFile.mkdirs()
        f.writeText(p?.let { it.sector + "\n" + it.industry + "\n" }.orEmpty())
    }
    val l = f.readLines()
    return if (l.size >= 2 && l[0].isNotBlank()) l[0] to l[1] else null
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
    appendLine("${r.from} to ${r.to}, ${r.days} days; per day ${r.members} members, ${r.measured} measured, ${r.valued} with a verdict; median of fair value / price ${n(r.level, 2)}")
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
