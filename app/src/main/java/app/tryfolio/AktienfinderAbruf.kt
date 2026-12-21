package app.tryfolio

import kotlinx.serialization.SerialName
import app.tryfolio.engine.Aktienfinder
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.FinderBilanz
import app.tryfolio.engine.FinderVorlagen
import app.tryfolio.engine.FinderVorlagen.Feld
import app.tryfolio.engine.InsiderTrend
import app.tryfolio.engine.Konflikte
import app.tryfolio.engine.Laenderrisiken
import app.tryfolio.engine.LaenderStrukturen
import app.tryfolio.engine.LandRisiko
import app.tryfolio.engine.Reisehinweise
import app.tryfolio.engine.Taetigkeit
import app.tryfolio.market.Bafin
import app.tryfolio.market.Catalog
import app.tryfolio.market.EuInsider
import app.tryfolio.market.Region
import app.tryfolio.market.Gleichwerte
import app.tryfolio.market.SecInsider
import app.tryfolio.i18n.S
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

// Fields of the batch fetch for the stock finder in addition to those of the portfolio finder.
private val FINDER_FELDER = listOf("forwardPE", "dividendYield", "marketCap", "averageAnalystRating", "fiftyTwoWeekChangePercent", "twoHundredDayAverageChangePercent") +
    // For templates and hard limits (5.94): price, daily change, open, volume, lines, 52-week range, earnings date
    listOf(
        "regularMarketPrice", "regularMarketChangePercent", "regularMarketOpen", "regularMarketPreviousClose", "regularMarketVolume",
        "averageDailyVolume3Month", "averageDailyVolume10Day", "fiftyDayAverage", "fiftyDayAverageChangePercent", "twoHundredDayAverage",
        "fiftyTwoWeekHigh", "fiftyTwoWeekLow", "earningsTimestamp", "earningsTimestampStart",
    )

// Fields of the templates from the batch fetch; price in euros (pence divided by 100). The earnings date is the next of the
// two timestamps that is not more than two days in the past.
internal fun bulkFinderValues(k: Map<String, Double>, eurofaktor: Double?, waehrung: String, jetzt: Long): Pair<Map<Feld, Double>, Long?> {
    val aus = HashMap<Feld, Double>()
    fun positionOrValue(f: String) = k[f]?.takeIf { it > 0 && it.isFinite() }
    val kurs = positionOrValue("regularMarketPrice")
    if (kurs != null && eurofaktor != null && eurofaktor > 0) aus[Feld.KURS] = kurs / eurofaktor / (if (waehrung == "GBp" || waehrung == "GBX") 100.0 else 1.0)
    k["regularMarketChangePercent"]?.takeIf { it.isFinite() }?.let { aus[Feld.TAG] = it }
    positionOrValue("regularMarketOpen")?.let { o -> positionOrValue("regularMarketPreviousClose")?.let { v -> aus[Feld.LUECKE] = (o / v - 1) * 100 } }
    k["regularMarketVolume"]?.takeIf { it >= 0 }?.let { aus[Feld.VOLUMEN] = it }
    positionOrValue("averageDailyVolume3Month")?.let { aus[Feld.VOLUMEN_SCHNITT] = it }
    positionOrValue("averageDailyVolume10Day")?.let { s -> k["regularMarketVolume"]?.let { v -> app.tryfolio.engine.RelativesVolumen.valueFor(v, s) } }
        ?.let { aus[Feld.REL_VOLUMEN] = it }
    k["fiftyDayAverageChangePercent"]?.takeIf { it.isFinite() }?.let { aus[Feld.LINIE50] = it * 100 }
    positionOrValue("fiftyDayAverage")?.let { a -> positionOrValue("twoHundredDayAverage")?.let { b -> aus[Feld.SMA50_200] = (a / b - 1) * 100 } }
    if (kurs != null) {
        positionOrValue("fiftyTwoWeekHigh")?.let { aus[Feld.HOCH52] = (kurs / it - 1) * 100 }
        positionOrValue("fiftyTwoWeekLow")?.let { aus[Feld.TIEF52] = (kurs / it - 1) * 100 }
    }
    val termin = listOfNotNull(positionOrValue("earningsTimestamp"), positionOrValue("earningsTimestampStart"))
        .map { (it * 1000).toLong() }.filter { it > jetzt - 2 * 86_400_000L }.minOrNull()
    return aus to termin
}

// Metrics of the batch fetch 30 minutes, single fetches of the best candidates twelve hours.
private const val SAMMEL_MS = 30 * 60_000L
private const val DETAIL_MS = 12 * 3_600_000L

private val finderKennzahlen = ConcurrentHashMap<String, Pair<Long, Map<String, Double>>>()
private val finderDetails = ConcurrentHashMap<String, Pair<Long, FinderDetails>>()

// Fields of the templates from the daily closing prices of one year (5.94), remembered for six hours; empty if none came.
private val finderKerzen = ConcurrentHashMap<String, Pair<Long, Map<Feld, Double>>>()
private const val KERZEN_MS = 6 * 3_600_000L

// Securities without an answer (k: daily prices, d: profile) with time: not selected again for alerts for one hour,
// so that not every run queries the same securities. They do not count as loaded in the process.
private val finderOhneAntwort = ConcurrentHashMap<String, Long>()
private const val OHNE_ANTWORT_MS = 3_600_000L

private fun recentlyUnanswered(schluessel: String, jetzt: Long): Boolean =
    finderOhneAntwort[schluessel]?.let { jetzt - it < OHNE_ANTWORT_MS } == true

// For the screen: art 'k' daily prices, 'd' profile.
internal fun finderRecentlyUnanswered(art: Char, symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean =
    recentlyUnanswered("$art:$symbol", jetzt)

// Single fetch (profile) of a security for the stock finder; shares in percent. The balance sheet comes from FinderBilanzSpeicher.
data class FinderDetails(
    val kuv: Double? = null,
    val evEbitda: Double? = null,
    val peg: Double? = null,
    val marge: Double? = null,
    val eigenkapitalRendite: Double? = null,
    val verschuldung: Double? = null,
    val kursziel: Double? = null,
    val leerQuote: Double? = null,
    // [0.73] For the scale as on the security page and for the country risk: cash, debt and free cash flow in
    // euros, sector and industry, number of analysts, quarterly results, country of operation (alpha-2)
    val kasse: Double? = null,
    val schulden: Double? = null,
    val freierCashflow: Double? = null,
    val sektor: String = "",
    val industrie: String = "",
    val analysten: Int = 0,
    val ergebnisse: List<Pair<Double, Double>> = emptyList(),
    val taetig: String? = null,
    // Per-share values of the source blocked (do not match the totals): then instead of the batch values
    // these computed or empty values count (P/E, P/B in percent of the source as there, dividend in percent)
    val gesperrt: Boolean = false,
    val kgvNeu: Double? = null,
    val kbvNeu: Double? = null,
    val dividendeNeu: Double? = null,
    // Further fields for templates (5.94)
    val werte: Map<Feld, Double> = emptyMap(),
    // Changes of the earnings estimates for the factor grades (from the profile)
    val faktor: Map<app.tryfolio.engine.Faktornoten.Kz, Double> = emptyMap(),
)

// Last result per universe, so that the stock finder is there immediately on reopening.
object AktienfinderSpeicher {
    @Volatile var universum: String? = null
    @Volatile var daten: List<Aktienfinder.Daten> = emptyList()
    @Volatile var zeit: Long = 0L
}

// Map company names from filings (issuer) to the catalog stocks: same name stem or equal according to
// Gleichwerte.namesMatch. Without a unique mapping the name is missing in the result.
internal fun mapNamesToSymbols(namen: Collection<String>, aktien: List<Catalog.Stock>): Map<String, String> {
    if (aktien.isEmpty()) return emptyMap()
    // The stem of every catalog stock is computed once and stored by the first word: both rules require
    // the same first word. Before, every pair of name and catalog stock was cleaned again several times (around 700,000 pairs for a
    // fund with 500 securities), which kept computer and memory busy for minutes and left the fund's page hanging.
    val staemme = aktien.mapNotNull { a -> Gleichwerte.stemOf(a.n).takeIf { it.isNotEmpty() }?.let { st -> NameStamm(a, st) } }
    val nachWort = staemme.groupBy { it.stamm[0] }
    val nachKompakt = staemme.groupBy { compactStem(it.stamm) }
    val aus = HashMap<String, String>()
    for (n in namen.toSet()) {
        val s = Gleichwerte.stemOf(n)
        if (s.isEmpty()) continue
        val kandidaten = nachWort[s[0]].orEmpty()
        var treffer = kandidaten.filter { k -> (k.stamm == s && !Gleichwerte.incConflict(n, k.aktie.n)) || Gleichwerte.namesMatch(n, k.aktie.n) }
            .distinctBy { it.aktie.s }
        // Several share classes of one company (Alphabet A and C): the share class in the name of the filing decides
        if (treffer.size > 1) {
            val gattung = shareClassInName(n)
            if (gattung != null) treffer.filter { shareClassInCatalog(it.aktie.n) == gattung }.takeIf { it.size == 1 }?.let { treffer = it }
        }
        // Same name without spaces and suffixes ("EXXON MOBIL" and "ExxonMobil", "Amazon.com" and "Amazon", "Eli Lilly & Co" and "Eli Lilly")
        if (treffer.isEmpty()) {
            val k = compactStem(s)
            if (k.length >= 4) treffer = nachKompakt[k].orEmpty().filter { !Gleichwerte.incConflict(n, it.aktie.n) }.distinctBy { it.aktie.s }
        }
        if (treffer.size == 1) aus[n] = treffer[0].aktie.s
    }
    return aus
}

private class NameStamm(val aktie: Catalog.Stock, val stamm: List<String>)

private fun compactStem(stamm: List<String>): String = stamm.filter { it != "and" && it != "com" }.joinToString("")

// Share class at the end of a name of the filing ("ALPHABET INC-CL A", "Berkshire Hathaway Inc Class B"), uppercase; null without share class
internal fun shareClassInName(name: String): String? =
    app.tryfolio.engine.Muster.re("(?i)[\\s-](?:class|cl)\\.?[\\s-]*([A-Z0-9])\\s*$").find(name.trim())?.groupValues?.get(1)?.uppercase()

// Share class of a catalog name in parentheses ("Alphabet (A)"), uppercase; null without share class
internal fun shareClassInCatalog(name: String): String? =
    app.tryfolio.engine.Muster.re("\\(([A-Za-z0-9])\\)\\s*$").find(name.trim())?.groupValues?.get(1)?.uppercase()

private fun poundCurrency(waehrung: String): String = if (waehrung == "GBp" || waehrung == "GBX") "GBP" else waehrung

private fun euroRate(waehrung: String, fx: Map<String, Double>): Double? = ExchangeRates.rate(poundCurrency(waehrung), fx)

// [0.73] Country risk facts per country code (a2) for the stock finder: loaded once, valid for half a day.
// All sources that the country sheets use anyway: World Bank governance (one fetch for all countries),
// sanctions lists, OpenSanctions, UCDP conflicts, US travel advisories and the structural problems from the bundle.
// If the World Bank query came back empty, nothing is fixed and it is only retried after ten minutes.
@Volatile internal var finderLandFakten: Map<String, LandRisiko.Fakten>? = null
@Volatile private var finderLandUm: Long = 0L
@Volatile private var finderLandVersuch: Long = 0L
@Volatile private var strukturStandCache: LaenderStrukturen.Stand? = null
private val finderLandLaeuft = AtomicBoolean(false)

private const val LAND_GUELTIG_MS = 12 * 3_600_000L
private const val LAND_PAUSE_MS = 10 * 60_000L

// Fetch country risk in the background without holding up the start of the finder; then reassemble the state.
internal fun AppState.prepareFinderCountries() {
    if (finderLandFakten != null && System.currentTimeMillis() - finderLandUm < LAND_GUELTIG_MS) return
    if (!finderLandLaeuft.compareAndSet(false, true)) return
    val state = this
    hintergrundScope.launch {
        try {
            safely {
                state.loadFinderCountryRisk()
                FinderLauf.reloadCountries(state)
            }
        } finally {
            finderLandLaeuft.set(false)
        }
    }
}

suspend fun AppState.loadFinderCountryRisk() {
    val jetzt = System.currentTimeMillis()
    if (finderLandFakten != null && jetzt - finderLandUm < LAND_GUELTIG_MS) return
    if (jetzt - finderLandVersuch < LAND_PAUSE_MS) return
    finderLandVersuch = jetzt
    val karte = runCatching { globeMap() }.getOrNull() ?: return
    val wgi = runCatching {
        worldBankMany(Laenderrisiken.WGI.map { Laenderrisiken.wgiId(it) }, quelle = 3)
    }.getOrDefault(emptyMap())
    // Without World Bank figures every calculation would start at 50 and the values would be too low: remember nothing
    if (wgi.values.none { it != null }) return
    val sanktionen = runCatching { sanctionsList() }.getOrNull()
    val os = runCatching { openSanctionsData() }.getOrNull()
    val konflikte = runCatching { conflictState() }.getOrNull()
    val us = runCatching { usTravelAdvice() }.getOrNull()
    if (strukturStandCache == null) {
        strukturStandCache = runCatching {
            app.tryfolio.market.Daten.countryStructures()
        }.getOrNull()
    }
    val aus = HashMap<String, LandRisiko.Fakten>()
    for (land in karte.laender) {
        val perzentile = Laenderrisiken.WGI.mapNotNull { k -> wgi[Laenderrisiken.wgiId(k)]?.let { Laenderrisiken.percentileOf(it, land.a3)?.perzentil } }
        aus[land.a2] = LandRisiko.Fakten(
            wgi = perzentile.takeIf { it.isNotEmpty() }?.map { it.toDouble() }?.average(),
            stabilitaet = wgi[Laenderrisiken.wgiId("PV")]?.let { Laenderrisiken.percentileOf(it, land.a3)?.perzentil }?.toDouble()
                ?.takeIf { perzentile.size == Laenderrisiken.WGI.size },
            sanktionenEu = sanktionen?.eu?.get(land.a2)?.size ?: 0,
            sanktionenUs = sanktionen?.us?.get(land.a2)?.size ?: 0,
            openSanctions = os?.laender?.get(land.a2),
            konflikt = konflikte?.let { LandRisiko.conflictLevel(Konflikte.forItem(it, land), Laenderrisiken.keyOf(land)) },
            reise = us?.let { Reisehinweise.usAdvisoryLevel(it, land) },
            strukturen = strukturStandCache?.let { LaenderStrukturen.forItem(it, land).size } ?: 0,
        )
    }
    finderLandFakten = aus
    finderLandUm = jetzt
}

// Country risk points per country code, or null without facts.
internal fun finderCountryPoints(a2: String): Double? = finderLandFakten?.get(a2)?.let { LandRisiko.pointsOf(it) }

// Clearly risky country according to LandRisiko.hoch, or null without facts.
internal fun isFinderCountryHighRisk(a2: String): Boolean? = finderLandFakten?.get(a2)?.let { LandRisiko.highOf(it) }

// Data of the stock finder for the catalog stocks: one batch fetch per 100 securities (metrics, market cap, analyst
// rating, price trend), plus without a further fetch the insider filings and short sales on the device, the
// Reddit mentions (one fetch, stored for 20 minutes) and the single fetches already made.
suspend fun AppState.loadStockFinder(universum: String, aktien: List<Catalog.Stock>, speichern: Boolean = true, fortschritt: (Float) -> Unit): List<Aktienfinder.Daten> {
    val jetzt = System.currentTimeMillis()
    val alle = aktien.distinctBy { it.s }
    // Prepare country risk in the background, if not there yet; without it the area counts as neutral until it arrives
    prepareFinderCountries()
    val offen = alle.map { it.s }.filter { s -> finderKennzahlen[s]?.takeIf { jetzt - it.first < SAMMEL_MS } == null }
    val teile = offen.chunked(100)
    var erhalten = 0
    for ((i, t) in teile.withIndex()) {
        metricsFor(t, FINDER_FELDER).forEach { (s, m) -> finderKennzahlen[s] = jetzt to m; erhalten++ }
        fortschritt(0.75f * (i + 1) / teile.size)
        // Without a connection no further group helps: the failure is certain right away (the watcher counts only failures
        // at three operators, here only Yahoo asks at first)
        if (erhalten == 0 && (market.isOffline() || !app.tryfolio.engine.Quellenwahl.allowed(app.tryfolio.engine.Quellenrang.Q.YAHOO))) break
    }
    // [0.75] If no answer came for any open security, this is a failure (mostly no connection), not a result:
    // the last state remains, instead of all values standing at 50 points with "Stand gerade eben".
    // [0.81] If there were older metrics for securities of this market (from an earlier market or run), they are shown with their true age
    // and the note is added; without any old state only the note remains. Until now every market change showed an empty page.
    // The same company with home and US symbol (SK hynix) is listed only once
    val liste = app.tryfolio.engine.Runde8cLogik.distinctCompanies(alle) { s -> finderKennzahlen[s]?.second?.isNotEmpty() == true }
    val ausfall = FinderStand.isOutage(offen.size, erhalten, alle.size - offen.size)
    if (ausfall && liste.none { finderKennzahlen.containsKey(it.s) }) throw FinderOhneAntwort()
    val insider = withContext(Dispatchers.Default) { insiderPerStock(liste) }
    fortschritt(0.85f)
    val leer = withContext(Dispatchers.Default) { shortInterestPerStock(liste) }
    val reddit = runCatching { redditTrends() }.getOrDefault(emptyList()).associateBy { it.ticker.uppercase() }
    fortschritt(0.95f)
    val fx = market.fxKurse.value
    prepareFinderFinancials()
    val daten = liste.map { a -> buildFinderData(a, insider[a.s], leer[a.s], reddit[a.s.uppercase()]?.takeIf { a.c == "US" }, fx, jetzt) }
    if (speichern) AktienfinderSpeicher.universum = universum
    if (speichern) AktienfinderSpeicher.daten = daten
    // Status is the oldest batch fetch used, not the time of this run
    if (speichern) AktienfinderSpeicher.zeit = FinderStand.stateOf(liste.mapNotNull { finderKennzahlen[it.s]?.first }, jetzt)
    fortschritt(1f)
    if (ausfall) throw FinderOhneAntwort(daten)
    return daten
}

// [0.75] The batch fetch of the stock finder brought no answer for any open security.
class FinderOhneAntwort(val daten: List<Aktienfinder.Daten> = emptyList()) : Exception("finder: no response")

// [0.75] Rules for failure and status of the stock finder (pure, for tests).
object FinderStand {
    // Failure: there were open securities, but nothing came for any of them. [7b] Only if also no security of the market has fresh metrics:
    // if most are fresh (market change after loading all stocks) and only individual securities never answer (delisted,
    // without metrics), this is a partial failure and not a connection problem.
    fun isOutage(offen: Int, erhalten: Int, frisch: Int = 0): Boolean = offen > 0 && erhalten == 0 && frisch == 0

    // Status of the data: the oldest time of the batch fetches used; without any, now.
    fun stateOf(zeiten: List<Long>, jetzt: Long): Long = zeiten.filter { it > 0 }.minOrNull() ?: jetzt
}

private fun buildFinderData(
    a: Catalog.Stock, ins: InsiderTrend.Ergebnis?, leer: Double?, reddit: app.tryfolio.market.MarketApi.Erwaehnung?,
    fx: Map<String, Double>, jetzt: Long,
): Aktienfinder.Daten {
    val k = finderKennzahlen[a.s]?.second.orEmpty()
    val d = finderDetails[a.s]?.takeIf { jetzt - it.first < DETAIL_MS }?.second
    val bereinigt = cachedAnalysts(a.s)?.bilanz?.takeIf { !it.wenigAussagekraft }?.bereinigt
    val (sammel, termin) = bulkFinderValues(k, euroRate(a.w, fx), a.w, jetzt)
    val kerzen = finderKerzen[a.s]?.takeIf { jetzt - it.first < KERZEN_MS }?.second
    val gesperrt = d?.gesperrt == true
    return withFinancials(Aktienfinder.Daten(
        symbol = a.s, name = a.n, land = a.c, branche = a.i,
        kgv = if (gesperrt) d?.kgvNeu else k["trailingPE"], kgvErwartet = k["forwardPE"],
        kbv = if (gesperrt) d?.kbvNeu else app.tryfolio.engine.Runde10c.consistentPb(k["priceToBook"] ?: 0.0, k["trailingPE"] ?: 0.0, d?.eigenkapitalRendite ?: 0.0, a.c).takeIf { it > 0.0 } ?: k["priceToBook"],
        gewinn = if (gesperrt) null else k["epsTrailingTwelveMonths"], gewinnErwartet = k["epsForward"], buchwert = if (gesperrt) null else k["bookValue"],
        // Finished yield of the source first; dividends in local currency against dollar prices are dropped
        dividende = if (gesperrt) d?.dividendeNeu else app.tryfolio.engine.Runde10c.consistentDividendShare(k["trailingAnnualDividendYield"], k["dividendYield"]),
        boersenwert = k["marketCap"]?.let { mc -> euroRate(a.w, fx)?.let { mc / it } },
        note = k["averageAnalystRating"]?.takeIf { it in 1.0..5.0 },
        jahr = k["fiftyTwoWeekChangePercent"],
        linie200 = k["twoHundredDayAverageChangePercent"]?.times(100.0),
        kuv = d?.kuv, evEbitda = d?.evEbitda, peg = d?.peg, marge = d?.marge, eigenkapitalRendite = d?.eigenkapitalRendite,
        verschuldung = d?.verschuldung, kursziel = d?.kursziel, bereinigt = bereinigt,
        insider = ins?.let { Aktienfinder.insiderScoreValue(it) }, insiderCluster = ins?.cluster == true,
        leer = d?.leerQuote ?: leer, leerUs = d?.leerQuote != null,
        erwaehnungen = reddit?.erwaehnungen, erwaehnungenVorher = reddit?.erwaehnungenVorher,
        landPunkte = finderCountryPoints(d?.taetig ?: a.c), taetig = d?.taetig,
        rohstoffPunkte = app.tryfolio.engine.Einflussverzeichnis.sectorCommodityLink(
            app.tryfolio.engine.Einflussverzeichnis.geladen,
            app.tryfolio.engine.Einflussverzeichnis.Wertbild(a.s, a.i, null, industrie = d?.industrie?.takeIf { it.isNotBlank() }),
        ),
        kasse = d?.kasse, schulden = d?.schulden, freierCashflow = d?.freierCashflow,
        sektor = d?.sektor.orEmpty(), industrie = d?.industrie.orEmpty(), analysten = d?.analysten ?: 0, ergebnisse = d?.ergebnisse.orEmpty(),
        mitDetails = d != null,
        werte = sammel + d?.werte.orEmpty() + kerzen.orEmpty(), zahlenTermin = termin, mitKerzen = kerzen != null,
        faktorWerte = d?.faktor.orEmpty(),
        mitSammel = k.isNotEmpty(),
    ), a.w, fx, jetzt)
}

// Reassemble without a fetch, e.g. after single fetches or balance sheet data have been added.
fun AppState.refreshStockFinder(liste: List<Aktienfinder.Daten>, speichern: Boolean = true): List<Aktienfinder.Daten> {
    val jetzt = System.currentTimeMillis()
    val fx = market.fxKurse.value
    val waehrung = Catalog.loaded()?.aktien?.associate { it.s to it.w }.orEmpty() + FinderEtfLauf.waehrungen
    return liste.map { alt ->
        val d = finderDetails[alt.symbol]?.takeIf { jetzt - it.first < DETAIL_MS }?.second
        val mitDetail = if (d == null) alt else alt.copy(
            kuv = d.kuv, evEbitda = d.evEbitda, peg = d.peg, marge = d.marge, eigenkapitalRendite = d.eigenkapitalRendite,
            // Check price-to-book as on the security page against P/E times return on equity (only known with the details)
            kbv = app.tryfolio.engine.Runde10c.consistentPb(alt.kbv ?: 0.0, alt.kgv ?: 0.0, d.eigenkapitalRendite ?: 0.0, alt.land).takeIf { it > 0.0 } ?: alt.kbv,
            verschuldung = d.verschuldung, kursziel = d.kursziel,
            bereinigt = cachedAnalysts(alt.symbol)?.bilanz?.takeIf { !it.wenigAussagekraft }?.bereinigt ?: alt.bereinigt,
            leer = d.leerQuote ?: alt.leer, leerUs = d.leerQuote != null || alt.leerUs, mitDetails = true,
            taetig = d.taetig, kasse = d.kasse, schulden = d.schulden, freierCashflow = d.freierCashflow,
            sektor = d.sektor, industrie = d.industrie, analysten = d.analysten, ergebnisse = d.ergebnisse,
            werte = alt.werte + d.werte, faktorWerte = alt.faktorWerte + d.faktor,
        ).let { if (d.gesperrt) it.copy(kgv = d.kgvNeu, kbv = d.kbvNeu, gewinn = null, buchwert = null, dividende = d.dividendeNeu) else it }
        val kerzen = finderKerzen[alt.symbol]?.takeIf { jetzt - it.first < KERZEN_MS }?.second
        val mitKerzen = if (kerzen == null) mitDetail else mitDetail.copy(werte = mitDetail.werte + kerzen, mitKerzen = true)
        // Assign country risk anew each time: it comes in the background and may arrive after the profiles
        val neu = mitKerzen.copy(
            landPunkte = finderCountryPoints(mitKerzen.taetig ?: mitKerzen.land) ?: mitKerzen.landPunkte,
            scores = mitKerzen.scores.copy(bewertung = FinderBewertungSpeicher.fetchOrGet(mitKerzen.symbol, jetzt) ?: mitKerzen.scores.bewertung),
        )
        withFinancials(neu, waehrung[alt.symbol].orEmpty(), fx, jetzt)
    }.also { if (speichern) AktienfinderSpeicher.daten = it }
}

// Annual financial statements for balance sheet quality in the stock finder, on the device in finder-bilanz.json (valid 30 days,
// FinderBilanz). This way the balance sheet is there immediately on the second call.
object FinderBilanzSpeicher {
    internal val eintraege = ConcurrentHashMap<String, FinderBilanz.Eintrag>()
    // Counts every new entry; the market power (MarktmachtQuelle) only recomputes if something has changed
    internal val version = AtomicInteger()
    internal val sperre = Mutex()
    @Volatile internal var datei: SichereDatei? = null

    fun isAvailableNow(symbol: String, jetzt: Long = System.currentTimeMillis()): Boolean =
        eintraege[symbol]?.let { FinderBilanz.currentOne(it, jetzt) } == true

    // How many securities with balance sheet (without banks and insurers) already have their annual financial statements, and how many there are.
    fun stateOf(daten: List<Aktienfinder.Daten>): Pair<Int, Int> {
        val jetzt = System.currentTimeMillis()
        val mit = daten.filter { Aktienfinder.withFinancials(it.branche) }
        return mit.count { isAvailableNow(it.symbol, jetzt) } to mit.size
    }
}

// Spacing between two fetches per strand, longer pause after an error, abort after this many errors in a row.
private const val BILANZ_PAUSE_MS = 400L
private const val BILANZ_FEHLER_PAUSE_MS = 4_000L
private const val BILANZ_ABBRUCH = 5

// Read stored annual financial statements from disk once per process.
suspend fun AppState.prepareFinderFinancials() {
    val sp = FinderBilanzSpeicher
    if (sp.datei != null) return
    sp.sperre.withLock {
        if (sp.datei != null) return
        val datei = SichereDatei(File(store.ordner, "finder-bilanz.json"))
        val m = withContext(Dispatchers.IO) { runCatching { FinderBilanz.readFrom(datei.readFrom().toString(Charsets.UTF_8)) }.getOrDefault(emptyMap()) }
        m.forEach { (s, e) -> sp.eintraege.putIfAbsent(s, e) }
        sp.version.incrementAndGet()
        sp.datei = datei
    }
}

private suspend fun saveFinderFinancials() {
    val sp = FinderBilanzSpeicher
    val datei = sp.datei ?: return
    sp.sperre.withLock {
        withContext(Dispatchers.IO) {
            runCatching { datei.writeOut(FinderBilanz.writeOut(HashMap(sp.eintraege), System.currentTimeMillis()).toByteArray(Charsets.UTF_8)) }
        }
    }
}

// Catch up missing annual financial statements via the usual fetch (AppState.jahresabschluesse, self-repair of the
// sources applies): at most two at the same time, after each a short pause, after an error a longer one. After
// five errors in a row the pass ends (false). fertig reports every new security. Saved every 25 securities
// and at the end, also on abort.
suspend fun AppState.fetchFinderFinancials(symbole: List<String>, fertig: (String) -> Unit): Boolean {
    prepareFinderFinancials()
    if (symbole.isEmpty()) return true
    val naechster = AtomicInteger()
    val fehlerFolge = AtomicInteger()
    val abbruch = AtomicBoolean(false)
    val neu = AtomicInteger()
    try {
        coroutineScope {
            repeat(2) {
                launch {
                    while (!abbruch.get()) {
                        val i = naechster.getAndIncrement()
                        if (i >= symbole.size) break
                        val s = symbole[i]
                        if (FinderBilanzSpeicher.isAvailableNow(s)) continue
                        val jahre = annualStatementsOrNull(s)
                        if (jahre == null) {
                            if (fehlerFolge.incrementAndGet() >= BILANZ_ABBRUCH) abbruch.set(true)
                            delay(BILANZ_FEHLER_PAUSE_MS)
                            continue
                        }
                        fehlerFolge.set(0)
                        FinderBilanzSpeicher.eintraege[s] = FinderBilanz.entryFor(jahre, System.currentTimeMillis())
                        FinderBilanzSpeicher.version.incrementAndGet()
                        fertig(s)
                        if (neu.incrementAndGet() % 25 == 0) saveFinderFinancials()
                        delay(BILANZ_PAUSE_MS)
                    }
                }
            }
        }
    } finally {
        if (neu.get() > 0) withContext(NonCancellable) { saveFinderFinancials() }
    }
    return !abbruch.get()
}

// Enter balance sheet quality from the cache; the market cap (euros) in the reporting currency for Altman.
// waehrung: trading currency, if the statement names none.
private fun withFinancials(d: Aktienfinder.Daten, waehrung: String, fx: Map<String, Double>, jetzt: Long): Aktienfinder.Daten =
    withFinancialQuality(d, waehrung, fx, jetzt).copy(marktmacht = MarktmachtQuelle.forItem(d.symbol, fx))

private fun withFinancialQuality(d: Aktienfinder.Daten, waehrung: String, fx: Map<String, Double>, jetzt: Long): Aktienfinder.Daten {
    if (!Aktienfinder.withFinancials(d.branche)) return d
    val e = FinderBilanzSpeicher.eintraege[d.symbol]?.takeIf { FinderBilanz.validated(it, jetzt) } ?: return d
    val bericht = e.j.lastOrNull()?.waehrung?.ifBlank { null } ?: poundCurrency(waehrung)
    val jeEuro = ExchangeRates.rate(bericht, fx)
    val boersenwert = d.boersenwert?.let { b -> jeEuro?.let { b * it } }
    val w = FinderBilanz.valuesOf(e.j, boersenwert, app.tryfolio.engine.Qualitaet.finderVariant(d.branche))
    // [0.78] Fields of the selection grids; an entry from the time before the new fetch fields counts as still open for them
    val neu = e.f >= FinderBilanz.FELDSTAND
    val raster = app.tryfolio.engine.FinderRaster.balanceSheetValues(e.j, boersenwert, jeEuro, neu, jetzt) +
        app.tryfolio.engine.Scores090.balanceSheetValues(e.j, boersenwert, neu, jetzt)
    // [0.90] Further scores (Montier C, Altman EM, raw values for Mohanram G and QMJ-light); not for financials, EM only outside the USA
    val finanz = app.tryfolio.engine.Qualitaet.isExcludedByTemplate(d.sektor, d.industrie)
    val neuScores = e.f >= FinderBilanz.SCORE_STAND
    return d.copy(
        fScore = w?.fScore, zone = w?.zone, bilanz = w?.bilanz?.ampel, bilanzGruende = w?.bilanz?.gruende.orEmpty(),
        werte = d.werte + raster, mitAbschluss = FinderBilanz.currentOne(e, jetzt),
        faktorWerte = d.faktorWerte + app.tryfolio.engine.Faktornoten.metricsFromYears(e.j),
        // Altman value and Beneish from the same years (Beneish not for financials, as in the study)
        scores = d.scores.copy(
            altmanZ = w?.altmanZ,
            beneish = if (app.tryfolio.engine.Qualitaet.isExcludedByTemplate(d.sektor, d.industrie)) null else app.tryfolio.engine.Beneish.computeFrom(e.j)?.m,
            cScore = if (finanz || !neuScores) null else app.tryfolio.engine.Scores090.MontierC.computeFrom(e.j),
            altmanEm = if (finanz || d.land == "US" || app.tryfolio.engine.Qualitaet.finderVariant(d.branche) == null) null else e.j.lastOrNull()?.let { app.tryfolio.engine.Scores090.altmanEm(it) },
            roh090 = if (finanz || !neuScores) null else app.tryfolio.engine.Scores090.rawForm(e.j),
        ),
    )
}

// Single fetches for the best candidates: profile (P/S, EV/EBITDA, PEG, margin, return on equity, leverage,
// price target, short interest). Three at a time, remembered for twelve hours.
suspend fun AppState.loadFinderDetails(symbole: List<String>, katalog: Map<String, Catalog.Stock>, fortschritt: (Float) -> Unit) {
    if (symbole.isEmpty()) return
    val gleichzeitig = Semaphore(3)
    val fertig = AtomicInteger()
    val fx = market.fxKurse.value
    val sitze = (Catalog.loaded()?.aktien ?: emptyList()).associateBy { it.s }
    // Country of operation from the company description as with the portfolio (Taetigkeit); without a map the headquarters applies
    val namen = runCatching { globeMap() }.getOrNull()?.let { k -> Taetigkeit.Namen(k.laender.filter { it.a2.isNotEmpty() }.associate { it.en to it.a2 }) }
    coroutineScope {
        symbole.map { s ->
            async {
                gleichzeitig.withPermit {
                    val jetzt = System.currentTimeMillis()
                    // Without an answer remember nothing (5.94): otherwise the security counts as loaded and drops out of templates
                    val p = runCatching { profileFor(s) }.getOrNull()
                    if (p == null) { finderOhneAntwort["d:$s"] = jetzt; fortschritt(fertig.incrementAndGet().toFloat() / symbole.size); return@withPermit }
                    // [0.76] Buyback of the last twelve months for the template „Rueckkaeufe“; without an answer only this value is missing
                    val rueckText = runCatching { market.annualStatements(market.dataSymbol(s), FinderVorlagen.RUECKKAUF_FELDER) }.getOrNull()
                    val det = run {
                        fun positionOrValue(v: Double) = v.takeIf { it > 0 && it.isFinite() }
                        // Amounts of the statement in euros; without a known reporting currency they are missing
                        val euro = p.financialCurrency.takeIf { it.isNotBlank() }?.let { euroRate(it, fx) }?.takeIf { it > 0 }
                        fun eur(v: Double): Double? = if (euro != null && v.isFinite() && v != 0.0) v / euro else null
                        val k = sitze[s]
                        val taetig = namen?.let { n ->
                            Taetigkeit.originOf(k?.c?.takeIf { it.isNotBlank() }, s, p.description, Taetigkeit.isResourceBusiness(p.sector, k?.i), n).taetig
                        }
                        FinderDetails(
                            kuv = positionOrValue(p.priceToSales), evEbitda = positionOrValue(p.evToEbitda), peg = positionOrValue(p.mehr.peg),
                            marge = p.profitMargin.takeIf { p.revenue > 0 && it != 0.0 },
                            eigenkapitalRendite = p.returnOnEquity.takeIf { it != 0.0 },
                            verschuldung = p.debtToEquity.takeIf { it > 0 },
                            kursziel = if (p.targetPrice > 0 && p.currentPrice > 0) (p.targetPrice / p.currentPrice - 1.0) * 100.0 else null,
                            leerQuote = positionOrValue(p.mehr.leerQuote),
                            kasse = eur(p.totalCash)?.takeIf { it > 0 }, schulden = eur(p.totalDebt)?.takeIf { it > 0 },
                            freierCashflow = eur(p.freeCashflow),
                            sektor = p.sector, industrie = p.industry, analysten = p.analystCount,
                            ergebnisse = p.epsHistory.map { it.actual to it.estimate }, taetig = taetig,
                            gesperrt = p.jeAktieGesperrt, kgvNeu = positionOrValue(p.trailingPe), kbvNeu = positionOrValue(p.priceToBook), dividendeNeu = positionOrValue(p.dividendYield),
                            werte = profileMetrics(p) + listOfNotNull(
                                rueckText?.let { FinderVorlagen.parseBuybackAmount(it) }?.let { eur(it) }?.let { Feld.RUECKKAUF_BETRAG to it },
                            ),
                            faktor = app.tryfolio.engine.Faktornoten.revisionMetrics(p.revisionen),
                        )
                    }
                    finderDetails[s] = jetzt to det
                    fortschritt(fertig.incrementAndGet().toFloat() / symbole.size)
                }
            }
        }.awaitAll()
    }
}

// Fields of the templates from the profile (5.94); 0 means no information at Yahoo, except for the payout ratio.
internal fun profileMetrics(p: app.tryfolio.market.MarketApi.Profile): Map<Feld, Double> {
    val m = p.mehr
    fun nz(v: Double) = v.takeIf { it != 0.0 && it.isFinite() }
    fun positionOrValue(v: Double) = v.takeIf { it > 0 && it.isFinite() }
    return listOfNotNull(
        if (m.leerAktien > 0 && m.leerAktienVormonat > 0) Feld.LEER_TREND to (m.leerAktien / m.leerAktienVormonat - 1.0) * 100.0 else null,
        nz(m.gesamtkapitalRendite)?.let { Feld.ROA to it },
        nz(p.grossMargin)?.takeIf { p.revenue > 0 }?.let { Feld.BRUTTOMARGE to it },
        nz(p.earningsGrowth)?.let { Feld.GEWINN_QUARTAL to it },
        nz(p.revenueGrowth)?.let { Feld.UMSATZ_QUARTAL to it },
        nz(m.gewinnWachstumJahr)?.let { Feld.GEWINN_JAHR to it },
        nz(m.gewinnWachstumFolgejahr)?.let { Feld.GEWINN_FOLGEJAHR to it },
        positionOrValue(m.institutionen)?.let { Feld.INSTITUTIONEN to it },
        nz(p.beta)?.let { Feld.BETA to it },
        positionOrValue(m.liquiditaet1)?.let { Feld.LIQUIDITAET to it },
        positionOrValue(m.liquiditaet2)?.let { Feld.LIQUIDITAET_SCHNELL to it },
        p.payoutRatio.takeIf { it >= 0 && it.isFinite() }?.let { Feld.AUSSCHUETTUNG to it },
    ).toMap()
}

// Daily closing prices of one year for the templates (5.94): 20 securities per query, one after another. If a security is missing in the
// answer, it is not remembered (otherwise a previous alert hit would drop out and come again later).
suspend fun AppState.loadFinderCandles(symbole: List<String>, fortschritt: (Float) -> Unit) {
    if (symbole.isEmpty()) return
    val teile = symbole.distinct().chunked(20)
    teile.forEachIndexed { i, t ->
        val r = closingPrices(t, "1y")
        val jetzt = System.currentTimeMillis()
        if (r.isNotEmpty()) for (s in t) {
            val k = r[s]
            if (k == null) { finderOhneAntwort["k:$s"] = jetzt; continue }
            finderKerzen[s] = jetzt to withContext(Dispatchers.Default) { FinderVorlagen.candleMetrics(k.map { it.t }, k.map { it.close }) }
        }
        fortschritt((i + 1).toFloat() / teile.size)
    }
}

// Whether daily prices exist for a security (still valid).
internal fun hasFinderCandles(symbol: String): Boolean =
    finderKerzen[symbol]?.let { System.currentTimeMillis() - it.first < KERZEN_MS } == true

// Insider trend of the last 180 days per catalog stock from the filings on the device: SEC (symbol), BaFin
// (symbol or name of the issuer) and Europe (name of the issuer in the country of the stock). Without a fetch.
private suspend fun AppState.insiderPerStock(aktien: List<Catalog.Stock>): Map<String, InsiderTrend.Ergebnis> {
    val ab = java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(180).toString()
    val aus = HashMap<String, InsiderTrend.Ergebnis>()
    val nachKuerzel = aktien.associateBy { it.s.uppercase() }
    runCatching { secWithoutNetwork() }
    sec.value?.geschaefte?.filter { it.d >= ab }?.groupBy { it.k.uppercase() }?.forEach { (k, l) ->
        val a = nachKuerzel[k] ?: return@forEach
        SecInsider.trend(l, ab)?.let { aus[a.s] = it }
    }
    runCatching { loadBafin(netz = false) }.getOrNull()?.let { d ->
        val deutsche = aktien.filter { it.c == "DE" }
        val l = d.eigengeschaefte.filter { it.d >= ab }
        val namen = mapNamesToSymbols(l.filter { it.k.isNullOrBlank() }.map { it.e }, deutsche)
        l.groupBy { g -> g.k?.uppercase()?.let { nachKuerzel[it]?.s } ?: namen[g.e] }.forEach { (s, g) ->
            if (s != null && s !in aus) Bafin.trend(g, ab)?.let { aus[s] = it }
        }
    }
    for (land in EuInsider.LAENDER) {
        val d = runCatching { loadEuInsiders(land, netz = false) }.getOrNull() ?: continue
        val l = d.geschaefte.filter { it.d >= ab }
        if (l.isEmpty()) continue
        val namen = mapNamesToSymbols(l.map { it.e }, aktien.filter { it.c == land })
        l.groupBy { namen[it.e] }.forEach { (s, g) -> if (s != null && s !in aus) EuInsider.trend(g, ab)?.let { aus[s] = it } }
    }
    return aus
}

// Reported short sales (share of all shares in percent) from the lists on the device, per catalog stock.
private suspend fun AppState.shortInterestPerStock(aktien: List<Catalog.Stock>): Map<String, Double> {
    val aus = HashMap<String, Double>()
    for (land in listOf("FR", "SE", "GB")) {
        val d = runCatching { loadShortPositions(land, netz = false) }.getOrNull() ?: continue
        val titel = d.titel.values.filter { it.summe > 0 }
        val namen = mapNamesToSymbols(titel.map { it.e }, aktien.filter { it.c == land })
        titel.forEach { t -> namen[t.e]?.let { s -> aus[s] = maxOf(aus[s] ?: 0.0, t.summe) } }
    }
    return aus
}

// Countries that belong to the region Europe.
private val FINDER_EUROPA = setOf("DE","GB","FR","IT","ES","CH","NL","SE","DK","FI","AT","NO","IE","LU","BE","CZ","PT","PL")

// Universes formed by country or region from the catalog (no index).
val FINDER_REGIONEN = setOf("ALLE","USA","EUROPA","DEUTSCHLAND","GROSSBRITANNIEN","SCHWEIZ","JAPAN","KANADA","ASIEN","SCHWELLEN")

// This many of the best securities get the single fetches.
internal const val FINDER_DETAILS = 15

// Single stock for the search in the stock finder: batch fetch, profile, statements, Levermann and model median for this security only.
// Returns the data as in a market list (also for securities outside the catalog); null without an answer from the source.
suspend fun AppState.finderSingleStock(aktie: Catalog.Stock, mitBewertung: Boolean = true): Aktienfinder.Daten? {
    val jetzt = System.currentTimeMillis()
    // Outside the catalog the stock knows its trading currency only from the price
    val a = if (aktie.w.isNotBlank()) aktie else aktie.copy(w = app.tryfolio.market.rethrowCancellation { market.rawQuotes(listOf(aktie.s))[aktie.s] }.getOrNull()?.nativeCurrency.orEmpty())
    prepareFinderCountries()
    if (finderKennzahlen[a.s]?.takeIf { jetzt - it.first < SAMMEL_MS } == null) {
        metricsFor(listOf(a.s), FINDER_FELDER).forEach { (s, m) -> finderKennzahlen[s] = jetzt to m }
    }
    if (finderKennzahlen[a.s]?.second.isNullOrEmpty()) return null
    if (a.w.isNotBlank()) FinderEtfLauf.waehrungen[a.s] = a.w
    prepareFinderFinancials()
    loadFinderDetails(listOf(a.s), emptyMap()) { }
    fetchFinderFinancials(listOf(a.s)) { }
    if (mitBewertung) fetchFinderValuations(listOf(a.s)) { }
    val liste = listOf(a)
    val insider = insiderPerStock(liste)
    val leer = shortInterestPerStock(liste)
    val d = buildFinderData(a, insider[a.s], leer[a.s], null, market.fxKurse.value, System.currentTimeMillis())
    return refreshStockFinder(listOf(d), speichern = mitBewertung).firstOrNull()
}

// Stocks of a universe from the catalog: countries and regions via the country, indices via membership.
fun finderStocksIn(code: String, k: Catalog.Data): List<Catalog.Stock> = when (code) {
    "ALLE" -> k.aktien
    "USA" -> k.aktien.filter { it.c == "US" }
    "EUROPA" -> k.aktien.filter { it.c in FINDER_EUROPA }
    "DEUTSCHLAND" -> k.aktien.filter { it.c == "DE" }
    "GROSSBRITANNIEN" -> k.aktien.filter { it.c == "GB" }
    "SCHWEIZ" -> k.aktien.filter { it.c == "CH" }
    "JAPAN" -> k.aktien.filter { it.c == "JP" }
    "KANADA" -> k.aktien.filter { it.c == "CA" }
    "ASIEN" -> k.aktien.filter { Region.ofCountry(it.c) == "ASIEN_PAZIFIK" }
    "SCHWELLEN" -> k.aktien.filter { Region.ofCountry(it.c) == "SCHWELLENLAENDER" }
    else -> if (app.tryfolio.engine.FinderEtf.isEtf(code)) FinderEtfLauf.stocksOf(code) else k.aktien.filter { code in it.x }
}.distinctBy { it.s }

// Remember the last chosen universe as one line of text, so that the Android background job knows it.
internal suspend fun AppState.writeFinderChoice(code: String) {
    withContext(Dispatchers.IO) { runCatching { SichereDatei(File(store.ordner, "finder-wahl.txt")).writeOut(code.toByteArray()) } }
}

internal suspend fun AppState.readFinderChoice(): String? = withContext(Dispatchers.IO) {
    runCatching { SichereDatei(File(store.ordner, "finder-wahl.txt")).readFrom().toString(Charsets.UTF_8).trim().ifBlank { null } }.getOrNull()
}

// Catch exceptions in the app-wide scope, so that a network error does not terminate the app; cancellations pass through.
private suspend fun safely(block: suspend () -> Unit) {
    try { block() } catch (e: Exception) { if (e is CancellationException) throw e }
}

// Background job of the stock finder: prices, single fetches and annual financial statements run in the app-wide scope, also
// if the screen is left; the screen only reads the state. A new start replaces the old job.
object FinderLauf {

    // Universe, data and progress of the running or last pass.
    data class Zustand(
        val universum: String? = null,
        val daten: List<Aktienfinder.Daten> = emptyList(),
        val stand: Long = 0L,
        val laedt: Float? = null,
        val details: Float? = null,
        val bilanzAktiv: Boolean = false,
        val bilanzNeu: Int = 0,
        // [0.75] The last run got no answer; the data is the previous one
        val ohneAntwort: Boolean = false,
    )

    val zustand = MutableStateFlow(Zustand(AktienfinderSpeicher.universum, AktienfinderSpeicher.daten, AktienfinderSpeicher.zeit))

    // Only one loading or balance sheet pass at a time; single fetches may run in parallel.
    private val sperre = Mutex()
    private var lauf: Job? = null
    private var detailLauf: Job? = null
    // For which market the main job is running; null if none ran (the Android background job does not count).
    private var laufUniversum: String? = null

    // Also active while the Android background job holds the lock; then no second pass starts.
    val aktiv: Boolean get() = lauf?.isActive == true || sperre.isLocked

    fun startUp(state: AppState, universum: String, aktien: List<Catalog.Stock>, gewichte: Map<Aktienfinder.Bereich, Double>) {
        lauf?.cancel()
        detailLauf?.cancel()
        laufUniversum = universum
        lauf = state.hintergrundScope.launch {
            // Claim the universe immediately and remember the choice right away, even if the run is still waiting for the lock
            zustand.update {
                it.copy(
                    universum = universum, daten = if (it.universum == universum) it.daten else emptyList(), laedt = 0f, details = null, bilanzAktiv = false,
                    ohneAntwort = false,
                )
            }
            // ETF basic sets are not remembered: the background job knows only markets of the catalog
            if (!app.tryfolio.engine.FinderEtf.isEtf(universum)) state.writeFinderChoice(universum)
            sperre.withLock { loadCore(state, universum, aktien, gewichte) }
        }
    }

    fun startFinancialsRun(state: AppState, universum: String, gewichte: Map<Aktienfinder.Bereich, Double>) {
        val z = zustand.value
        if (z.universum != universum || z.daten.isEmpty()) return
        // If the job of another market is still running and no market is currently reloading, it is cancelled, so that the
        // new market gets its turn; the new job then waits briefly for the lock. Otherwise the running one takes care of it.
        if (laufUniversum != null && laufUniversum != universum && z.laedt == null) lauf?.cancel() else if (aktiv) return
        laufUniversum = universum
        lauf = state.hintergrundScope.launch {
            sperre.withLock { safely { financialsCore(state, universum, gewichte) } }
        }
    }

    fun startDetailsRun(state: AppState, symbole: List<String>) {
        if (symbole.isEmpty() || detailLauf?.isActive == true) return
        val universum = zustand.value.universum ?: return
        detailLauf = state.hintergrundScope.launch { safely { detailsCore(state, universum, symbole) } }
    }

    // Fetch Levermann and model median for securities when sorting by them (FinderBewertung), then reassemble.
    fun startValuationRun(state: AppState, symbole: List<String>) {
        if (symbole.isEmpty() || detailLauf?.isActive == true) return
        val universum = zustand.value.universum ?: return
        detailLauf = state.hintergrundScope.launch {
            safely {
                zustand.update { if (it.universum == universum) it.copy(details = 0f) else it }
                try {
                    state.fetchFinderValuations(symbole) { p -> zustand.update { if (it.universum == universum) it.copy(details = p) else it } }
                    refreshFinder(state, universum)
                } finally {
                    zustand.update { if (it.universum == universum) it.copy(details = null) else it }
                }
            }
        }
    }

    // For templates (5.94): single fetches and daily prices of the not yet checked securities, then reassemble.
    fun startTemplateRun(state: AppState, einzeln: List<String>, kerzen: List<String>) {
        if ((einzeln.isEmpty() && kerzen.isEmpty()) || detailLauf?.isActive == true) return
        val universum = zustand.value.universum ?: return
        detailLauf = state.hintergrundScope.launch {
            safely {
                zustand.update { if (it.universum == universum) it.copy(details = 0f) else it }
                try {
                    val teil = if (einzeln.isNotEmpty() && kerzen.isNotEmpty()) 0.5f else 1f
                    if (einzeln.isNotEmpty()) state.loadFinderDetails(einzeln, emptyMap()) { p ->
                        zustand.update { if (it.universum == universum) it.copy(details = p * teil) else it }
                    }
                    val start = if (einzeln.isNotEmpty()) teil else 0f
                    state.loadFinderCandles(kerzen) { p -> zustand.update { if (it.universum == universum) it.copy(details = start + p * (1f - start)) else it } }
                    refreshFinder(state, universum, loeseOhneAntwort = true)
                } finally {
                    zustand.update { if (it.universum == universum) it.copy(details = null) else it }
                }
            }
        }
    }

    // Country risk has arrived: reassign the points in the data of the chosen market.
    fun reloadCountries(state: AppState) {
        val universum = zustand.value.universum ?: return
        refreshFinder(state, universum)
    }

    fun cancelIt() { lauf?.cancel() }

    // Take data from the store into the state, if the background job loaded this market last.
    fun takeOver(universum: String) {
        if (AktienfinderSpeicher.universum != universum) return
        val z = zustand.value
        val neuerStand = AktienfinderSpeicher.zeit > z.stand && AktienfinderSpeicher.daten.isNotEmpty()
        if (z.universum == universum && !neuerStand) return
        zustand.update {
            it.copy(
                universum = universum,
                daten = AktienfinderSpeicher.daten,
                stand = AktienfinderSpeicher.zeit,
                ohneAntwort = false,
            )
        }
    }

    // For the Android background job: runs in the worker scope, so that WorkManager can cancel it when the time
    // expires. Touches neither the screen state nor the remembered choice; the result is in the AktienfinderSpeicher
    // and in finder-bilanz.json. If a real job is waiting for the lock, this run gives up the rest.
    suspend fun preloadFinder(state: AppState, universum: String, aktien: List<Catalog.Stock>, gewichte: Map<Aktienfinder.Bereich, Double>) {
        sperre.withLock {
            safely {
                val d = state.loadStockFinder(universum, aktien) { }
                val fehlend = withContext(Dispatchers.Default) { Aktienfinder.needingFinancials(Aktienfinder.assess(d, gewichte)) { FinderBilanzSpeicher.isAvailableNow(it) } }
                // Fetch in chunks, so that a waiting screen job does not block for long
                fehlend.chunked(25).forEach { teil ->
                    if (zustand.value.laedt != null) return@safely
                    state.fetchFinderFinancials(teil) { }
                }
                // Finder alerts of this market with reloading of the open securities (5.94)
                if (zustand.value.laedt == null) state.checkFinderAlerts(universum, d, mitAbruf = true)
            }
        }
    }

    private suspend fun loadCore(state: AppState, universum: String, aktien: List<Catalog.Stock>, gewichte: Map<Aktienfinder.Bereich, Double>) {
        try {
            safely {
                val d = try {
                    state.loadStockFinder(universum, aktien) { p -> zustand.update { if (it.universum == universum) it.copy(laedt = p) else it } }
                } catch (e: FinderOhneAntwort) {
                    // No new state and no alert check; the page shows the note with a button for a new attempt
                    zustand.update {
                        if (it.universum != universum) it
                        else it.copy(ohneAntwort = true, daten = e.daten.ifEmpty { it.daten }, stand = if (e.daten.isEmpty()) it.stand else AktienfinderSpeicher.zeit)
                    }
                    return@safely
                }
                // If another run has changed the market in the meantime, this result no longer counts
                if (zustand.value.universum != universum) return@safely
                zustand.update { it.copy(daten = d, stand = AktienfinderSpeicher.zeit, laedt = null, ohneAntwort = false) }
                // Widgets for the stock finder remember the result, even if the app is closed afterwards
                state.reloadWidgets()
                val besten = withContext(Dispatchers.Default) { Aktienfinder.needingDetails(Aktienfinder.assess(d, gewichte), FINDER_DETAILS) }
                detailsCore(state, universum, besten)
                financialsCore(state, universum, gewichte)
                // Finder alerts with what is loaded now (also on the desktop without a background job)
                if (zustand.value.universum == universum) state.checkFinderAlerts(universum, zustand.value.daten, mitAbruf = false)
            }
        } finally {
            // Only clean up as long as no newer run has already taken over the state
            zustand.update { if (it.universum == universum) it.copy(laedt = null, details = null) else it }
        }
    }

    private suspend fun detailsCore(state: AppState, universum: String, symbole: List<String>) {
        if (symbole.isEmpty()) return
        zustand.update { if (it.universum == universum) it.copy(details = 0f) else it }
        try {
            state.loadFinderDetails(symbole, (Catalog.loaded() ?: return).aktien.associateBy { it.s }) { p -> zustand.update { if (it.universum == universum) it.copy(details = p) else it } }
            refreshFinder(state, universum, loeseOhneAntwort = true)
        } finally {
            zustand.update { if (it.universum == universum) it.copy(details = null) else it }
        }
    }

    // Reassemble without a fetch; pure except for setting the store and therefore repeatable.
    private fun refreshFinder(state: AppState, universum: String, loeseOhneAntwort: Boolean = false) {
        zustand.update {
            if (it.universum != universum) it
            else {
                val neu = state.refreshStockFinder(it.daten)
                it.copy(daten = neu, ohneAntwort = if (loeseOhneAntwort && neu != it.daten) false else it.ohneAntwort)
            }
        }
    }

    private suspend fun financialsCore(state: AppState, universum: String, gewichte: Map<Aktienfinder.Bereich, Double>) {
        state.prepareFinderFinancials()
        refreshFinder(state, universum)
        val fehlend = withContext(Dispatchers.Default) { Aktienfinder.needingFinancials(Aktienfinder.assess(zustand.value.daten, gewichte)) { FinderBilanzSpeicher.isAvailableNow(it) } }
        if (fehlend.isEmpty()) return
        // If another run has changed the market, this one releases the lock instead of continuing to fetch for the old one
        if (zustand.value.universum != universum) return
        zustand.update { it.copy(bilanzAktiv = true) }
        val seit = AtomicInteger()
        try {
            state.fetchFinderFinancials(fehlend) {
                zustand.update { z -> if (z.universum == universum) z.copy(bilanzNeu = z.bilanzNeu + 1, ohneAntwort = false) else z }
                if (seit.incrementAndGet() % 10 == 0) refreshFinder(state, universum)
            }
            refreshFinder(state, universum)
        } finally {
            zustand.update { if (it.universum == universum) it.copy(bilanzAktiv = false) else it }
        }
    }
}

// For the Android background job: refresh the last chosen market and catch up missing annual financial statements.
suspend fun AppState.finderInBackground() {
    if (FinderLauf.aktiv) return
    val code = readFinderChoice() ?: return
    val aktien = finderStocksIn(code, Catalog.get())
    if (aktien.isEmpty()) return
    FinderLauf.preloadFinder(this, code, aktien, Aktienfinder.Bereich.entries.associateWith { it.gewicht.toDouble() })
}

// ------------------------------------------------------------ Finder alerts (5.94)

// Alert on a template in market universum: grenzen are the numbers of the enabled limits of the template, bekannt
// the remembered hits (null before the first check; then they are only remembered, not reported).
// [0.88] Alert on a saved filter (FinderFilterSpeicher.kt): vorlage is then "f:Kennung" (screener "s:Kennung"),
// name the name of the filter and filter the whole selection (screener the choice of the screener, uncensored version only). Old
// files without these fields stay readable.
@kotlinx.serialization.Serializable
data class FinderAlarm(
    @SerialName("universum") val universum: String, @SerialName("vorlage") val vorlage: String, @SerialName("grenzen") val grenzen: List<Int>, @SerialName("bekannt") val bekannt: List<String>? = null,
    @SerialName("name") val name: String? = null, @SerialName("filter") val filter: FinderFilterDaten? = null, @SerialName("screener") val screener: Map<String, String>? = null,
)

private val alarmJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
private val alarmListe = kotlinx.serialization.builtins.ListSerializer(FinderAlarm.serializer())
internal val alarmSperre = Mutex()

// At most this many securities does a background check fetch per alert (daily prices in groups of twenty, profiles individually).
private const val ALARM_KERZEN = 200
private const val ALARM_EINZELN = 40

suspend fun AppState.readFinderAlerts(): List<FinderAlarm> = withContext(Dispatchers.IO) {
    runCatching {
        alarmJson.decodeFromString(alarmListe, SichereDatei(File(store.ordner, "finder-alarme.json")).readFrom().toString(Charsets.UTF_8))
    }.getOrDefault(emptyList())
}

// For changing the file: null if it is there but cannot be read (then write nothing). If it is missing, the list is empty.
internal suspend fun AppState.readFinderAlertsChecked(): List<FinderAlarm>? = withContext(Dispatchers.IO) {
    val d = File(store.ordner, "finder-alarme.json")
    if (!d.exists()) return@withContext emptyList()
    runCatching {
        val text = SichereDatei(d).readFrom().toString(Charsets.UTF_8)
        if (text.isBlank()) emptyList() else alarmJson.decodeFromString(alarmListe, text)
    }.getOrNull()
}

internal suspend fun AppState.writeFinderAlerts(l: List<FinderAlarm>) {
    withContext(Dispatchers.IO) { runCatching { SichereDatei(File(store.ordner, "finder-alarme.json")).writeOut(alarmJson.encodeToString(alarmListe, l).toByteArray()) } }
}

// [0.88] Add alerts from a backup or the sync (market and template only once); the remembered hits stay empty,
// so that the new device does not report everything at once. Returns the number of new alerts.
suspend fun AppState.addFinderAlerts(neu: List<FinderAlarm>): Int = alarmSperre.withLock {
    val alt = readFinderAlertsChecked() ?: return@withLock 0
    val dazu = neu.filter { n -> alt.none { it.universum == n.universum && it.vorlage == n.vorlage } }
        .distinctBy { it.universum to it.vorlage }.map { it.copy(bekannt = null) }
    if (dazu.isNotEmpty()) writeFinderAlerts(alt + dazu)
    dazu.size
}

// Turn the alert for template and market on or off; true if it is on afterwards.
suspend fun AppState.toggleFinderAlert(universum: String, vorlage: String, grenzen: List<Int>): Boolean = alarmSperre.withLock {
    val alt = readFinderAlertsChecked() ?: return@withLock readFinderAlerts().any { it.universum == universum && it.vorlage == vorlage }
    val da = alt.any { it.universum == universum && it.vorlage == vorlage }
    writeFinderAlerts(if (da) alt.filterNot { it.universum == universum && it.vorlage == vorlage } else alt + FinderAlarm(universum, vorlage, grenzen))
    !da
}

// List without the alert for market and template.
fun finderAlertsWithout(l: List<FinderAlarm>, universum: String, vorlage: String): List<FinderAlarm> =
    l.filterNot { it.universum == universum && it.vorlage == vorlage }

// Turn off an alert (bell in the list of notifications); returns the remaining alerts.
suspend fun AppState.disableFinderAlert(universum: String, vorlage: String): List<FinderAlarm> = alarmSperre.withLock {
    val bisher = readFinderAlertsChecked() ?: return@withLock emptyList()
    val neu = finderAlertsWithout(bisher, universum, vorlage)
    writeFinderAlerts(neu)
    neu
}

// Enabled limits of an alert; without a valid number all of the template.
fun finderAlertLimits(v: FinderVorlagen.Vorlage, a: FinderAlarm): List<FinderVorlagen.Grenze> =
    a.grenzen.mapNotNull { v.grenzen.getOrNull(it) }.ifEmpty { v.grenzen }

// New memory list: previous hits and new ones, without the securities that now certainly no longer match. Securities that are only
// still waiting for data stay remembered, so that they are not reported again after the next fetch.
fun matchFinderAlert(daten: List<Aktienfinder.Daten>, v: FinderVorlagen.Vorlage, a: FinderAlarm, jetzt: Long): Pair<List<String>, List<String>> {
    val g = finderAlertLimits(v, a)
    val pruefung = app.tryfolio.engine.FinderRaster.verify(daten.filter { !v.nurUs || it.land == "US" }, g, v, jetzt)
    val treffer = pruefung.filterValues { it == FinderVorlagen.Pruefung.JA }.keys
    val vorher = a.bekannt.orEmpty().toSet()
    val neu = if (a.bekannt == null) emptyList() else treffer.filter { it !in vorher }
    val bekannt = (vorher + treffer).filter { pruefung[it] != FinderVorlagen.Pruefung.NEIN && it in pruefung }
    return bekannt to neu
}

// Checks the alerts of a market and reports new hits. mitAbruf: for still open securities first fetch daily prices and profile
// (background job); otherwise only what is already loaded counts. The fetches run outside the lock, so that
// toggling an alert does not wait for them; reconciling and writing read the file fresh within the lock.
suspend fun AppState.checkFinderAlerts(universum: String, daten: List<Aktienfinder.Daten>, mitAbruf: Boolean) {
    val vorab = readFinderAlerts().filter { it.universum == universum }
    if (vorab.isEmpty() || daten.isEmpty()) return
    var d = refreshStockFinder(daten)
    val jetzt = System.currentTimeMillis()
    if (mitAbruf) for (a in vorab) {
        val v = FinderVorlagen.templateOf(a.vorlage)
        val fd = a.filter
        // Alert on a saved filter: its enabled limits and the simple filters determine what is open
        val g = if (fd != null) FinderFilterUmsetzung.filter(fd).grenzen else finderAlertLimits(v ?: continue, a)
        val stufen = FinderVorlagen.levelsOf(g)
        suspend fun openOnes(): List<Aktienfinder.Daten> {
            if (fd != null) {
                val s = withContext(Dispatchers.Default) { FinderFilterAbgleich.status(d, fd, jetzt) }
                return d.filter { s[it.symbol] == FinderVorlagen.Pruefung.OFFEN }
            }
            val l = d.filter { v?.nurUs != true || it.land == "US" }
            val p = app.tryfolio.engine.FinderRaster.verify(l, g, v, jetzt)
            return l.filter { p[it.symbol] == FinderVorlagen.Pruefung.OFFEN }
        }
        if (FinderVorlagen.Stufe.KERZEN in stufen) {
            val kerzen = openOnes().filter { !it.mitKerzen && !recentlyUnanswered("k:${it.symbol}", jetzt) }.take(ALARM_KERZEN).map { it.symbol }
            if (kerzen.isNotEmpty()) { loadFinderCandles(kerzen) { }; d = refreshStockFinder(d) }
        }
        if (FinderVorlagen.Stufe.EINZEL in stufen) {
            val einzeln = openOnes().filter {
                !it.mitDetails && (it.mitKerzen || FinderVorlagen.Stufe.KERZEN !in stufen) && !recentlyUnanswered("d:${it.symbol}", jetzt)
            }.take(ALARM_EINZELN).map { it.symbol }
            if (einzeln.isNotEmpty()) { loadFinderDetails(einzeln, emptyMap()) { }; d = refreshStockFinder(d) }
        }
    }
    val namen = d.associate { it.symbol to it.name.ifBlank { it.symbol } }
    alarmSperre.withLock {
        val alle = readFinderAlertsChecked() ?: return@withLock
        val hier = alle.filter { it.universum == universum }
        if (hier.isEmpty()) return@withLock
        val neu = hier.map { a ->
            val fd = a.filter
            if (fd != null) {
                val st = withContext(Dispatchers.Default) { FinderFilterAbgleich.status(d, fd, jetzt) }
                val (bekannt, frisch) = FinderFilterAbgleich.matchUp(st, a.bekannt)
                if (frisch.isNotEmpty()) notifyFinderAlert(S.afAlertTitle(a.name.orEmpty()), S.afAlertText(frisch.take(5).map { namen[it] ?: it }, frisch.size - 5))
                return@map a.copy(bekannt = bekannt)
            }
            val v = FinderVorlagen.templateOf(a.vorlage) ?: return@map a
            val (bekannt, frisch) = matchFinderAlert(d, v, a, jetzt)
            if (frisch.isNotEmpty()) notifyFinderAlert(S.afAlertTitle(S.afTemplate(v.id)), S.afAlertText(frisch.take(5).map { namen[it] ?: it }, frisch.size - 5))
            a.copy(bekannt = bekannt)
        }
        writeFinderAlerts(alle.filter { it.universum != universum } + neu)
    }
}

// How long metrics for the market breadth of the overall sentiment are valid (like the single fetches of the stock finder)
private const val BREITE_MS = 12 * 3_600_000L

// Metrics of the S&P 500 securities for the market breadth of the overall sentiment (5.95) from the cache of the stock finder.
// holen: reload missing securities or those older than twelve hours with the same batch fetch (never in the background).
// Returns: metrics per symbol (only entries up to twelve hours) and the oldest timestamp of them (0 without data).
internal suspend fun AppState.sp500Metrics(symbole: List<String>, holen: Boolean): Pair<Map<String, Map<String, Double>>, Long> {
    val jetzt = System.currentTimeMillis()
    if (holen) for (t in symbole.filter { s -> finderKennzahlen[s]?.let { jetzt - it.first < BREITE_MS } != true }.chunked(100))
        metricsFor(t, FINDER_FELDER).forEach { (s, m) -> finderKennzahlen[s] = jetzt to m }
    val aus = LinkedHashMap<String, Map<String, Double>>()
    var aeltester = 0L
    for (s in symbole) {
        val e = finderKennzahlen[s] ?: continue
        if (jetzt - e.first >= BREITE_MS) continue
        aus[s] = e.second
        if (aeltester == 0L || e.first < aeltester) aeltester = e.first
    }
    return aus to aeltester
}
