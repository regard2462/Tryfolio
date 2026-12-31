package app.tryfolio.werkzeuge

import app.tryfolio.data.Candle
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.Analystenbilanz
import app.tryfolio.engine.FinderRueckblick
import app.tryfolio.engine.FinderRisiko
import app.tryfolio.engine.FinderRueckblickMessung
import app.tryfolio.engine.Splits
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Look-back test of the stock finder (tool, not part of the app): at every month end since 2012 it rates the
// members of the S&P 500 at that time with the real engine, only with data that was known then, and measures the
// later return (FinderRueckblickMessung). Stocks that dropped out count as long as Yahoo has prices for them; for each
// reference date the file records how many of the members at that time were measured. Writes only metrics to
// assets/indikatoren/finder_rueckblick.json and tables for the report.
// Invocation: gradlew :desktop:finderRueckblick [-Pfacts=<companyfacts.zip>] [-Pbericht=<file>]
// Sources: members per day from assets/indizes/sp500_mitglieder.json (fja05680/sp500, MIT, built with
// tools/indizes/sp500_mitglieder.py), Yahoo (prices, splits, analyst verdicts, annual values of the last four years) and
// Wikipedia (today's members with CIK, names and changes as a cross-check for renamings, CC BY-SA). The tool fetches
// nothing from the SEC: financial statements from there only from a locally stored companyfacts.zip. All responses
// are cached under werkzeugdaten/rueckblick, a second run requests nothing anew, every ticker is fetched
// at most once. It waits between fetches.

internal const val Q1 = "https://query1.finance.yahoo.com"
internal const val PAUSE_MS = 600L
internal const val START = "2012-01-01"
internal const val MSCI = "URTH"
internal const val SPX = "^GSPC"

private val DATUM_EN = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

internal data class Mitglied(val symbol: String, val name: String, val ab: Long?, val cik: Long?, val branche: String)

fun main(args: Array<String>) {
    val ziel = File(args.getOrNull(0)?.ifBlank { null } ?: error("Ziel fehlt"))
    val bericht = args.getOrNull(1)?.ifBlank { null }?.let { File(it) }
    val fakten = args.getOrNull(2)?.ifBlank { null }?.let { File(it) }?.takeIf { it.isFile }
    val katalog = File(args.getOrNull(3) ?: error("Katalog fehlt"))
    val secDatei = args.getOrNull(4)?.let { File(it) }
    val liste = FinderRueckblick.parseMembers(File(args.getOrNull(5) ?: error("Mitgliederliste fehlt")).readText())
        ?: error("Mitgliederliste unlesbar")
    // Universe: empty for the S&P 500, otherwise the name of the member list (ndx100). For other indices the
    // cross-check with Wikipedia is omitted; names then come from the catalogue.
    val universum = args.getOrNull(6).orEmpty()
    val ordner = File(System.getProperty("tryfolio.daten") ?: "build/werkzeugdaten", "rueckblick").apply { mkdirs() }
    val api = MarketApi()

    // Catalogue: name and sector of today's US stocks
    val kat = Json.parseToJsonElement(katalog.readText()).jsonObject["aktien"]!!.jsonArray.map { it.jsonObject }
        .filter { it["c"]?.jsonPrimitive?.content == "US" }
        .associate { o -> o["s"]!!.jsonPrimitive.content to (o["n"]!!.jsonPrimitive.content to o["i"]!!.jsonPrimitive.content) }

    runBlocking {
        // Wikipedia: today's members and changes
        suspend fun fetchWikiPage(titel: String, datei: String): String {
            val f = File(ordner, "wiki/$datei")
            if (f.isFile && f.length() > 10_000) return f.readText()
            val a = api.buildRequest("https://en.wikipedia.org/api/rest_v1/page/html/$titel", kopf = mapOf("Accept" to "text/html"), max = 8_000_000)
            delay(PAUSE_MS)
            val text = a.text?.takeIf { a.ok } ?: error("Wikipedia antwortet nicht (${a.code})")
            f.parentFile.mkdirs()
            f.writeText(text)
            return text
        }
        val heute = if (universum.isEmpty()) parseIndexMembers(fetchWikiPage("List_of_S%26P_500_companies", "sp500.html"), kat) else emptyList<Mitglied>()
        val (aenderungen, frueher) =
            if (universum.isEmpty()) parseIndexChanges(fetchWikiPage("Historical_components_of_the_S%26P_500", "historie.html")) else Pair(emptyList<FinderRueckblick.Aenderung>(), emptyMap<String, String>())
        System.err.println("Wikipedia: ${heute.size} Mitglieder, ${aenderungen.size} Aenderungen")
        // Tickers at Yahoo per section of the member list (renamings resolved)
        val yahoo = FinderRueckblick.yahooTickerPerStint(liste, aenderungen)
        System.err.println("Mitgliederliste ${liste.stand}: ${liste.abschnitte.size} Abschnitte, ${yahoo.count { (a, y) -> y != FinderRueckblick.yahooTicker(a.kuerzel) }} unter neuerem Kuerzel")

        // Comparisons
        val spx = pricesOf(api, ordner, SPX)
        val msci = pricesOf(api, ordner, MSCI)
        val letzterTag = FinderRueckblick.dayOf(spx.last().t)
        // Reference dates: last trading day of each month, as long as twelve months have passed after it
        val stichtage = spx.map { FinderRueckblick.dayOf(it.t) }.filter { it >= LocalDate.parse(START).toEpochDay() }
            .groupBy { LocalDate.ofEpochDay(it).withDayOfMonth(1) }.values.map { it.max() }.sorted()
            .filter { LocalDate.ofEpochDay(it).plusMonths(12).toEpochDay() <= letzterTag && FinderRueckblick.priceOn(msci, it) != null }
        // Per section the first reference date on which it was in the index; sections without a reference date are left out
        val ersterStichtag = liste.abschnitte.mapNotNull { a -> stichtage.firstOrNull { a.isInIndex(it) }?.let { a to it } }.toMap()
        val alle = ersterStichtag.keys.map { yahoo.getValue(it) }.toSortedSet()
        System.err.println("${stichtage.size} Stichtage, ${ersterStichtag.size} Abschnitte mit ${alle.size} Kuerzeln waren in der Zeit Mitglied")

        // Per stock: prices, splits, verdicts, annual values from Yahoo (only if prices match a section)
        val namen = heute.associateBy { it.symbol }
        val eingaben = HashMap<String, FinderRueckblick.Eingaben>()
        val kurseJe = HashMap<String, List<Candle>>()
        var ohneKurse = 0
        var umbenannt = 0
        for ((n, s) in alle.withIndex()) {
            val k = pricesOf(api, ordner, s)
            if (k.size < 60) { ohneKurse++; continue }
            kurseJe[s] = k
            // Ticker that belongs to a different company today: prices only start after the first reference date of every section
            if (ersterStichtag.none { (a, e) -> yahoo[a] == s && FinderRueckblick.hasPricesFor(k, e) }) { umbenannt++; continue }
            val sp = splits(api, ordner, s)
            val ur = fetchAnalystVerdicts(api, ordner, s)
            val ab = if (FinderRueckblick.dayOf(k.last().t) >= LocalDate.parse("2023-01-01").toEpochDay()) yahooFinancialStatements(api, ordner, s) else emptyList()
            val frueherName = frueher[s] ?: ersterStichtag.keys.firstNotNullOfOrNull { a -> if (yahoo[a] == s) frueher[FinderRueckblick.yahooTicker(a.kuerzel)] else null }
            val (name, branche) = kat[s] ?: ((namen[s]?.name ?: frueherName ?: s) to (namen[s]?.branche ?: ""))
            eingaben[s] = FinderRueckblick.Eingaben(s, name, branche.ifBlank { "?$s" }, k, ab, ur, sp)
            if (n % 50 == 0) System.err.println("${n + 1}/${alle.size} $s")
        }
        System.err.println("Mit Kursen: ${eingaben.size}, ohne Kurse bei Yahoo: $ohneKurse, Kuerzel heute anders belegt: $umbenannt")

        // SEC financial statements from the local companyfacts.zip, if present (they replace Yahoo's annual values)
        var mitFakten = false
        if (fakten != null) {
            val cik = HashMap<Long, String>()
            heute.forEach { m -> if (m.cik != null && m.symbol in eingaben) cik[m.cik] = m.symbol }
            secDatei?.takeIf { it.isFile }?.let { d ->
                runCatching {
                    Json.parseToJsonElement(d.readText()).jsonObject["geschaefte"]!!.jsonArray.forEach { g ->
                        val o = g.jsonObject
                        val k = o["k"]?.jsonPrimitive?.content?.let { FinderRueckblick.yahooTicker(it) } ?: return@forEach
                        val c = o["c"]?.jsonPrimitive?.content?.toLongOrNull() ?: return@forEach
                        if (k in eingaben && c !in cik) cik[c] = k
                    }
                }
            }
            val vergeben = cik.values.toHashSet()
            val nachName = eingaben.values.filter { it.symbol !in vergeben }
            val gelesen = FinderRueckblick.statementsFromZip(fakten, { c, n ->
                cik[c] ?: nachName.firstOrNull { Gleichwerte.namesMatch(n, it.name) }?.symbol
            }, { eingaben[it]?.splits.orEmpty() })
            gelesen.forEach { (s, l) -> eingaben[s] = eingaben.getValue(s).copy(abschluesse = l) }
            mitFakten = gelesen.isNotEmpty()
            System.err.println("companyfacts: ${gelesen.size} Werte mit Abschluessen")
        }

        // Rate per reference date with the real engine, concurrently
        val gewichte = FinderRueckblick.testWeights()
        val horizonte = listOf(FinderRueckblickMessung.MONAT) + FinderRueckblickMessung.HORIZONTE + FinderRueckblickMessung.HALTEN + FinderRueckblick.BIS_HEUTE
        // Return to the horizon or, for BIS_HEUTE, from the reference date to the last price day
        fun annualizedOfCurve(k: List<Candle>, t: Long, h: Int) =
            if (h == FinderRueckblick.BIS_HEUTE) FinderRueckblick.returnUntil(k, t, letzterTag)
            else FinderRueckblick.yieldOf(k, t, h, letzterTag)
        // A section is measurable if the prices under its Yahoo ticker belong to the company of that time
        val messbar = { a: FinderRueckblick.Abschnitt ->
            val s = yahoo.getValue(a)
            val e = ersterStichtag[a]
            s in eingaben && e != null && FinderRueckblick.hasPricesFor(kurseJe.getValue(s), e)
        }
        val ergebnis = stichtage.parallelStream().map { t ->
            val (soll, mitglieder) = FinderRueckblick.membersOnDate(liste, yahoo, messbar, t)
            val daten = mitglieder.mapNotNull { s -> eingaben[s]?.let { FinderRueckblick.finderDataOn(it, t, spx) } }
            val bewertet = Aktienfinder.assess(daten, gewichte)
            val werte = bewertet.map { e ->
                FinderRueckblickMessung.Wert(e.symbol, e.bereiche, horizonte.associateWith { h -> annualizedOfCurve(eingaben.getValue(e.symbol).kurse, t, h) }, e.kennzahlen, eingaben.getValue(e.symbol).branche)
            }
            FinderRueckblickMessung.Stichtag(
                t, werte, horizonte.associateWith { annualizedOfCurve(msci, t, it) },
                horizonte.associateWith { annualizedOfCurve(spx, t, it) }, soll,
            )
        }.toList().sortedBy { it.tag }

        val datei = FinderRueckblickMessung.summarize(ergebnis, gewichte, LocalDate.now().toString(), mitFakten, letzterTag, liste.stand, universum,
            spxTaeglich = spx.map { FinderRueckblick.dayOf(it.t) to it.close })
        ziel.parentFile?.mkdirs()
        // The values of MSCI World and S&P 500 (HaltenHeute, JahrWert, Krise) are not serialised: the app computes them from the price series
        ziel.writeText(FinderRueckblickMessung.writeOut(datei) + "\n")
        val umbenennungen = ersterStichtag.keys.sortedBy { it.ab }.mapNotNull { a ->
            yahoo.getValue(a).takeIf { it != FinderRueckblick.yahooTicker(a.kuerzel) }?.let { "${a.kuerzel} (${FinderRueckblick.dateOf(a.ab)} bis ${a.bis?.let { b -> FinderRueckblick.dateOf(b) }}) als $it" }
        }
        val tabellen = htmlTables(datei, ergebnis, eingaben, ohneKurse, umbenannt, alle.size, umbenennungen)
        (bericht ?: File(ordner, "tabellen.md")).apply { parentFile?.mkdirs() }.writeText(tabellen)
        System.err.println(tabellen)
    }
}

// Today's members from the table „constituents“: ticker, name, date added, CIK; sector from the catalogue.
internal fun parseIndexMembers(html: String, kat: Map<String, Pair<String, String>>): List<Mitglied> {
    val tabelle = Jsoup.parse(html).getElementById("constituents") ?: error("Tabelle der Mitglieder fehlt")
    return tabelle.select("tr").mapNotNull { tr ->
        val z = tr.select("td").map { it.text().trim() }
        if (z.size < 7) return@mapNotNull null
        val s = FinderRueckblick.yahooTicker(z[0])
        Mitglied(s, z[1], FinderRueckblick.dayOf(z[5]), z[6].toLongOrNull(), kat[s]?.second.orEmpty())
    }
}

// Changes from the table „changes“: date, added (ticker, name), removed (ticker, name), reason.
// Plus the names per ticker (for matching the SEC financial statements of former members).
internal fun parseIndexChanges(html: String): Pair<List<FinderRueckblick.Aenderung>, Map<String, String>> {
    val tabelle = Jsoup.parse(html).getElementById("changes") ?: error("Tabelle der Aenderungen fehlt")
    val aus = ArrayList<FinderRueckblick.Aenderung>()
    val namen = HashMap<String, String>()
    var letzter: Long? = null
    for (tr in tabelle.select("tr")) {
        val z = tr.select("td").map { it.text().trim() }
        if (z.size < 4) continue
        val tag = runCatching { LocalDate.parse(z[0], DATUM_EN).toEpochDay() }.getOrNull()
        // Rows without their own date (merged cell) belong to the date before
        val zellen = if (tag != null) z.drop(1) else z
        val t = tag ?: letzter ?: continue
        letzter = t
        val hinzu = zellen.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { FinderRueckblick.yahooTicker(it) }
        val weg = zellen.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { FinderRueckblick.yahooTicker(it) }
        hinzu?.let { k -> zellen.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { namen.putIfAbsent(k, it) } }
        weg?.let { k -> zellen.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { namen.putIfAbsent(k, it) } }
        if (hinzu != null || weg != null) aus += FinderRueckblick.Aenderung(t, hinzu, weg)
    }
    return aus to namen
}

// If the source answers with 403 or 429, the run aborts (what is already stored stays in the cache).
internal fun abortOnBlock(code: Int) {
    if (code == 403 || code == 429) error("Quelle antwortet mit $code, Abbruch ohne Wiederholung")
}

internal fun fileNameFor(s: String): String = s.replace(Regex("[^A-Za-z0-9._-]"), "_")

// Daily prices (time in ms and closing price), cached. Empty file: Yahoo has no prices.
internal suspend fun pricesOf(api: MarketApi, ordner: File, s: String): List<Candle> {
    val f = File(ordner, "kurse/${fileNameFor(s)}.csv")
    if (!f.isFile) {
        val k = runCatching { api.candlesBetween(s, 0L, System.currentTimeMillis() / 1000).candles }.getOrDefault(emptyList())
        delay(PAUSE_MS)
        // Without candles check once whether the source is blocking (403, 429): then abort, save nothing, do not retry
        if (k.isEmpty()) {
            val a = api.buildRequest("$Q1/v8/finance/chart/${java.net.URLEncoder.encode(s, "UTF-8")}?interval=1mo&range=1mo")
            delay(PAUSE_MS)
            abortOnBlock(a.code)
        }
        f.parentFile.mkdirs()
        f.writeText(k.joinToString("\n") { "${it.t};${it.close}" })
    }
    return f.readLines().mapNotNull { z ->
        val p = z.split(';')
        val t = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
        val c = p.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
        Candle(t, c, c, c, c)
    }.sortedBy { it.t }
}

// Splits of the whole history from the chart endpoint (monthly candles keep the response small).
internal suspend fun splits(api: MarketApi, ordner: File, s: String): List<Splits.Split> {
    val f = File(ordner, "splits/${fileNameFor(s)}.csv")
    if (!f.isFile) {
        val bis = System.currentTimeMillis() / 1000
        val a = api.buildRequest("$Q1/v8/finance/chart/${java.net.URLEncoder.encode(s, "UTF-8")}?interval=1mo&period1=0&period2=$bis&events=split")
        delay(PAUSE_MS)
        abortOnBlock(a.code)
        if (!a.ok) return emptyList()
        val l = runCatching {
            val r = (Json.parseToJsonElement(a.text!!).jsonObject["chart"]!!.jsonObject["result"] as JsonArray).first().jsonObject
            ((r["events"] as? JsonObject)?.get("splits") as? JsonObject)?.values.orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                fun z(k: String) = (o[k] as? JsonPrimitive)?.content?.toDoubleOrNull()
                val t = z("date") ?: return@mapNotNull null
                val zaehler = z("numerator")?.takeIf { it > 0 } ?: return@mapNotNull null
                val nenner = z("denominator")?.takeIf { it > 0 } ?: return@mapNotNull null
                "${t.toLong() * 1000L};$zaehler;$nenner"
            }
        }.getOrDefault(emptyList())
        f.parentFile.mkdirs()
        f.writeText(l.joinToString("\n"))
    }
    return f.readLines().mapNotNull { z ->
        val p = z.split(';')
        Splits.Split(p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null, p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null, p.getOrNull(2)?.toDoubleOrNull() ?: return@mapNotNull null)
    }.sortedBy { it.t }
}

// Upgrades and downgrades (upgradeDowngradeHistory), ascending by time. Without a response nothing is saved.
internal suspend fun fetchAnalystVerdicts(api: MarketApi, ordner: File, s: String): List<Analystenbilanz.Urteil> {
    val f = File(ordner, "analysten/${fileNameFor(s)}.tsv")
    if (!f.isFile) {
        val v = api.analystSituation(s)
        delay(PAUSE_MS)
        if (v == null) return emptyList()
        f.parentFile.mkdirs()
        f.writeText(v.urteile.joinToString("\n") { u ->
            listOf(u.zeit.toString(), u.haus, u.nach, u.von, u.aktion, u.ziel.toString(), u.zielVorher.toString()).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ') }
        })
    }
    return f.readLines().mapNotNull { z ->
        val p = z.split('\t')
        if (p.size < 7) return@mapNotNull null
        Analystenbilanz.Urteil(p[1], p[0].toLongOrNull() ?: return@mapNotNull null, p[2], p[3], p[4], p[5].toDoubleOrNull() ?: 0.0, p[6].toDoubleOrNull() ?: 0.0)
    }.sortedBy { it.zeit }
}

// Annual values from Yahoo (ws/fundamentals-timeseries), raw text cached.
internal suspend fun yahooFinancialStatements(api: MarketApi, ordner: File, s: String): List<FinderRueckblick.Abschluss> {
    val f = File(ordner, "yahoo/${fileNameFor(s)}.json")
    if (!f.isFile) {
        val text = api.annualStatements(s, FinderRueckblick.YAHOO_FELDER.map { it.first }.distinct())
        delay(PAUSE_MS)
        if (text == null) return emptyList()
        f.parentFile.mkdirs()
        f.writeText(text)
    }
    return FinderRueckblick.statementsFromYahoo(f.readText())
}

private fun p(x: Double, stellen: Int = 1): String = String.format(Locale.GERMAN, "%+.${stellen}f %%", x * 100)
private fun q(x: Double, stellen: Int = 0): String = String.format(Locale.GERMAN, "%.${stellen}f %%", x * 100)
private fun z(x: Double, stellen: Int = 3): String = String.format(Locale.GERMAN, "%.${stellen}f", x)

// Tables for the report (Markdown).
private fun htmlTables(
    d: FinderRueckblickMessung.Datei, st: List<FinderRueckblickMessung.Stichtag>, eingaben: Map<String, FinderRueckblick.Eingaben>,
    ohneKurse: Int, umbenannt: Int, alle: Int, umbenennungen: List<String>,
): String = buildString {
    appendLine("Zeitraum ${d.von} bis ${d.bis}, ${d.stichtage} Stichtage, im Schnitt ${d.werte} bewertete Werte, fehlend ${q(d.fehlend, 1)}")
    appendLine("Werte je Mitgliedschaft: $alle, ohne Kurse $ohneKurse, Kuerzel anders belegt $umbenannt, mit Urteilen ${eingaben.values.count { it.urteile.isNotEmpty() }}, mit Abschluessen ${eingaben.values.count { it.abschluesse.isNotEmpty() }}")
    val ersteUrteile = eingaben.values.mapNotNull { e -> e.urteile.firstOrNull()?.zeit }.sorted()
    if (ersteUrteile.isNotEmpty()) appendLine("Erste Urteile: Median ${FinderRueckblick.dateOf(FinderRueckblick.dayOf(ersteUrteile[ersteUrteile.size / 2]))}, frueheste ${FinderRueckblick.dateOf(FinderRueckblick.dayOf(ersteUrteile.first()))}")
    appendLine("Gewichte im Test: ${d.gewichte}")
    appendLine("Datenlage (Anteil Stichtage mit Daten bei mind. der Haelfte): ${d.datenlage.mapValues { q(it.value) }}")
    appendLine()
    fun hz(titel: String, l: List<FinderRueckblickMessung.Horizont>) {
        appendLine("### $titel")
        appendLine("| Monate | Stichtage | Top 10 | Top 20 | MSCI World | S&P 500 | Universum | Top 20 minus MSCI (SE) | Trefferquote | IC (SE) | Fuenftel-Spanne (SE) |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|")
        l.forEach { h ->
            appendLine("| ${h.monate} | ${h.stichtage} | ${p(h.top10)} | ${p(h.top20)} | ${p(h.msci)} | ${p(h.spx)} | ${p(h.universum)} | ${p(h.mehr)} (${p(h.mehrSe)}) | ${q(h.treffer)} | ${z(h.ic)} (${z(h.icSe)}) | ${p(h.spanne)} (${p(h.spanneSe)}) |")
        }
        appendLine()
    }
    hz("Gesamter Zeitraum", d.horizonte)
    hz("Pruefzeitraum ab ${FinderRueckblickMessung.PRUEF_AB}", d.pruefzeit)
    hz("Kaufen und halten (Monate)", d.halten)
    d.haltenHeute?.let { h ->
        appendLine("### Erster Stichtag bis heute")
        appendLine("Von ${h.von} bis ${h.bis} (${z(h.jahre, 1)} Jahre): Top 20 ${p(h.top20)}, MSCI World ${p(h.msci ?: 0.0)}, S&P 500 ${p(h.spx ?: 0.0)}, Universum ${p(h.universum)}; ${h.anzahl} Werte mit Rendite")
        appendLine()
    }
    appendLine("### Rang-Korrelation je Bereich")
    appendLine("| Bereich | Monate | IC | SE | t | Stichtage | ab |")
    appendLine("|---|---|---|---|---|---|---|")
    d.ics.forEach { appendLine("| ${it.bereich} | ${it.monate} | ${z(it.ic)} | ${z(it.se)} | ${z(if (it.se > 0) it.ic / it.se else 0.0, 1)} | ${it.stichtage} | ${it.ab} |") }
    appendLine()
    val pruef = st.filter { it.jahr >= FinderRueckblickMessung.PRUEF_AB }
    appendLine("### Rang-Korrelation je Bereich ab ${FinderRueckblickMessung.PRUEF_AB}")
    appendLine("| Bereich | Monate | IC | SE | Stichtage |")
    appendLine("|---|---|---|---|---|")
    FinderRueckblick.IM_TEST.forEach { b -> FinderRueckblickMessung.HORIZONTE.forEach { h ->
        FinderRueckblickMessung.categoryStats(pruef, b, h)?.let { appendLine("| ${b.name} | $h | ${z(it.ic)} | ${z(it.se)} | ${it.stichtage} |") }
    } }
    appendLine()
    appendLine("### Jahr fuer Jahr (monatlich umgeschichtet, Top 20)")
    appendLine("| Jahr | Monate | Top 20 | Top 20 nach Kosten | MSCI World | S&P 500 | Universum | Top 20 minus MSCI |")
    appendLine("|---|---|---|---|---|---|---|---|")
    d.jahre.forEach { appendLine("| ${it.jahr} | ${it.monate} | ${p(it.top20)} | ${p(it.top20Netto)} | ${p(it.msci)} | ${p(it.spx)} | ${p(it.universum)} | ${p(it.top20Netto - it.msci)} |") }
    appendLine()
    d.strategie?.let { s ->
        appendLine("### Monatliches Umschichten")
        appendLine("Pro Jahr: Top 20 ${p(s.top20)}, nach Kosten ${p(s.top20Netto)}, MSCI World ${p(s.msci)}, S&P 500 ${p(s.spx)}, Universum ${p(s.universum)}")
        appendLine("Umschlag je Monat ${q(s.umschlag)}, Kosten pro Jahr ${q(s.kostenJahr, 2)}; groesster Rueckstand gegen MSCI World ${p(-s.rueckstand)} (${s.rueckstandVon} bis ${s.rueckstandBis}); groesster Verlust der Top 20 ${p(-s.tiefstand)}")
        appendLine()
    }
    // Other weights for comparison (chosen in hindsight, therefore only for context)
    val standard = FinderRueckblick.testWeights()
    val varianten = listOf(
        "Standard" to standard,
        "nur Trend" to standard.mapValues { (b, _) -> if (b == Aktienfinder.Bereich.TREND) 1.0 else 0.0 },
        "nur Analysten" to standard.mapValues { (b, _) -> if (b == Aktienfinder.Bereich.ANALYSTEN) 1.0 else 0.0 },
        "nur Bewertung" to standard.mapValues { (b, _) -> if (b == Aktienfinder.Bereich.BEWERTUNG) 1.0 else 0.0 },
        "nur Qualitaet" to standard.mapValues { (b, _) -> if (b == Aktienfinder.Bereich.QUALITAET) 1.0 else 0.0 },
        "Analysten 10, Trend 20" to standard + mapOf(Aktienfinder.Bereich.ANALYSTEN to 10.0, Aktienfinder.Bereich.TREND to 20.0),
        "Analysten 10, Qualitaet 25" to standard + mapOf(Aktienfinder.Bereich.ANALYSTEN to 10.0, Aktienfinder.Bereich.QUALITAET to 25.0),
        "Analysten 10, Bewertung 35" to standard + mapOf(Aktienfinder.Bereich.ANALYSTEN to 10.0, Aktienfinder.Bereich.BEWERTUNG to 35.0),
    )
    appendLine("### Andere Gewichte (Top 20 minus MSCI, IC; gesamt und ab ${FinderRueckblickMessung.PRUEF_AB})")
    appendLine("| Gewichte | 6 M gesamt | 12 M gesamt | IC 6 M | 6 M ab 2019 | 12 M ab 2019 | IC 6 M ab 2019 | 6 M ab 2023 | IC 6 M ab 2023 |")
    appendLine("|---|---|---|---|---|---|---|---|---|")
    val ab2023 = st.filter { it.jahr >= 2023 }
    varianten.forEach { (name, g) ->
        val a6 = FinderRueckblickMessung.bestHorizon(st, g, 6)
        val a12 = FinderRueckblickMessung.bestHorizon(st, g, 12)
        val p6 = FinderRueckblickMessung.bestHorizon(pruef, g, 6)
        val p12 = FinderRueckblickMessung.bestHorizon(pruef, g, 12)
        val n6 = FinderRueckblickMessung.bestHorizon(ab2023, g, 6)
        appendLine("| $name | ${a6?.let { p(it.mehr) }} | ${a12?.let { p(it.mehr) }} | ${a6?.let { z(it.ic) }} | ${p6?.let { p(it.mehr) }} | ${p12?.let { p(it.mehr) }} | ${p6?.let { z(it.ic) }} | ${n6?.let { p(it.mehr) }} | ${n6?.let { z(it.ic) }} |")
    }
    appendLine()
    // Share of the members at that time that were measured, per year and the weakest reference date (survivorship)
    appendLine("### Abdeckung (gemessen je Stichtag, Mitgliederliste Stand ${d.mitgliederStand})")
    appendLine("Schnitt ${d.averageCoverage()?.let { q(it, 1) }}; je Jahr: " + d.coveragePerYear().joinToString(", ") { (j, a) -> "$j: ${q(a)}" })
    d.abdeckung.minByOrNull { it.anteil }?.let { appendLine("Niedrigste: ${it.tag} ${it.gemessen} von ${it.mitglieder} (${q(it.anteil, 1)})") }
    appendLine()
    appendLine("### Abschnitte unter neuerem Kuerzel")
    appendLine(umbenennungen.joinToString(", "))
    appendLine()
    d.risiko?.let { r ->
        appendLine("### Krisen (Einbrueche des S&P 500 um mindestens ${q(FinderRisiko.KRISE)}, Monatsenden, Top 20 nach Kosten)")
        appendLine("| Hoch | Tief | Top 20 Verlust (Monate bis alt) | MSCI World | S&P 500 |")
        appendLine("|---|---|---|---|---|")
        fun ph(x: FinderRisiko.Phase?) = if (x == null) "–" else "${p(-x.verlust)} (${x.erholung?.toString() ?: "offen"})"
        r.krisen.forEach { appendLine("| ${it.hoch} | ${it.tief} | ${ph(it.top20)} | ${ph(it.msci)} | ${ph(it.spx)} |") }
        appendLine()
        r.richtung?.let { x ->
            appendLine("### Richtung (Monatsrendite im Schnitt, S&P 500 fiel ${x.monateAb} Monate, stieg ${x.monateAuf})")
            appendLine("| | Top 20 | MSCI World | S&P 500 |")
            appendLine("|---|---|---|---|")
            appendLine("| S&P fiel | ${p(x.top20.ab, 2)} | ${p(x.msci.ab, 2)} | ${p(x.spx.ab, 2)} |")
            appendLine("| S&P stieg | ${p(x.top20.auf, 2)} | ${p(x.msci.auf, 2)} | ${p(x.spx.auf, 2)} |")
            appendLine("| Abwaertsanteil | ${x.downCaptureRatio(x.top20)?.let { v -> q(v) }} | ${x.downCaptureRatio(x.msci)?.let { v -> q(v) }} | 100 % |")
            appendLine("| Aufwaertsanteil | ${x.upCaptureRatio(x.top20)?.let { v -> q(v) }} | ${x.upCaptureRatio(x.msci)?.let { v -> q(v) }} | 100 % |")
            appendLine()
        }
        r.schwankung?.let { x ->
            appendLine("### Schwankung (${x.monate} Monate)")
            appendLine("| | Top 20 | MSCI World | S&P 500 |")
            appendLine("|---|---|---|---|")
            fun zeile(n: String, f: (FinderRisiko.Kennzahl) -> String) = appendLine("| $n | ${f(x.top20)} | ${f(x.msci)} | ${f(x.spx)} |")
            zeile("Schwankung pro Jahr") { q(it.schwankung, 1) }
            zeile("Groesster Rueckgang") { p(-it.rueckgang) }
            zeile("Schlechteste 12 Monate") { p(it.schlecht12) }
            zeile("Rendite pro Jahr") { p(it.rendite) }
            zeile("Rendite je Schwankung") { z(it.jeSchwankung, 2) }
            appendLine()
        }
        r.streuung?.let { x ->
            appendLine("### Streuung (${x.stichtage} Stichtage, Branche bei ${q(x.bekannt)} der Top-20-Werte bekannt)")
            appendLine("Top 20: im Schnitt ${z(x.branchen, 1)} Branchen, groesster Anteil im Schnitt ${q(x.anteil)}, hoechstens ${q(x.anteilMax)}, am haeufigsten vorn ${x.vorn} (${q(x.vornAnteil)} der Stichtage)")
            appendLine("Alle bewerteten Werte (gleich gewichtet): ${z(x.spxBranchen, 1)} Branchen, groesster Anteil ${q(x.spxAnteil)}, hoechstens ${q(x.spxAnteilMax)}, am haeufigsten vorn ${x.spxVorn}")
            appendLine("Austausch je Monat ${q(x.austausch)}")
            appendLine()
        }
    }
    d.lernen?.let { l ->
        appendLine("### Walk-forward (${l.monate} Monate, Pruefung ab ${l.ab})")
        appendLine("Stichtage ${l.stichtage}, Jahre ${l.jahre}, Jahre besser ${l.jahreBesser}")
        appendLine("IC Standard ${z(l.icStandard)}, gelernt ${z(l.icGelernt)}, Differenz ${z(l.icDiff)} (SE ${z(l.icDiffSe)})")
        appendLine("Top 20 minus MSCI: Standard ${p(l.mehrStandard)}, gelernt ${p(l.mehrGelernt)}, Differenz ${p(l.mehrDiff)} (SE ${p(l.mehrDiffSe)})")
        appendLine("Gelernte Gewichte (alle Daten): ${l.gewichte.mapValues { z(it.value, 1) }}")
        l.jeJahr.forEach { (j, g) -> appendLine("- $j: ${g.mapValues { z(it.value, 1) }}") }
        appendLine("Klar und stabil besser: ${l.klarBesser}")
    }
}
