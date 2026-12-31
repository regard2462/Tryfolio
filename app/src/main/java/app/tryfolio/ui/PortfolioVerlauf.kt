package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.tryfolio.plattform.horizontalMouseScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.TxType
import app.tryfolio.engine.Vergleichsrechnung
import app.tryfolio.engine.Zeitraum
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Investoren
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Reihe
import app.tryfolio.market.Portfolioverlauf.Waehrung
import app.tryfolio.market.Strategien
import app.tryfolio.market.Symbols
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

// Time ranges of the portfolio graph in days; 0 = all, YTD = year to date.
enum class VerlaufZeitraum(val tage: Int) { M1(30), M3(91), M6(182), YTD(-1), J1(365), J3(1096), J5(1826), MAX(0) }

// Range in days as of today; for YTD the days since the start of the year.
fun VerlaufZeitraum.currentPeriodDays(heute: java.time.LocalDate = java.time.LocalDate.now()): Int =
    if (this == VerlaufZeitraum.YTD) ytdDays(heute) else tage

// Days elapsed since January 1st, at least 1, because 0 means „alles“ (all).
internal fun ytdDays(heute: java.time.LocalDate): Int = heute.dayOfYear

// Loads portfolio histories for the graph and the comparison. Keys as when following: „m:“ benchmark
// (index or world ETF), „i:“ investor, „s:“ strategy, „k:“ representative. Results stay in memory for three hours;
// the selection of comparisons applies to all pages until it is changed.
object VerlaufLader {

    private val cache = ConcurrentHashMap<String, Pair<Long, Pair<Reihe, Waehrung>>>()
    private val kongressCache = ConcurrentHashMap<String, Pair<Long, Portfolioverlauf.KongressVerlauf>>()
    private val gleichzeitig = Semaphore(4)
    private const val HALTBAR = 3 * 3_600_000L
    // At most this many securities with prices in a person's history.
    private const val MAX_WERTE = 80
    private val PRAESIDENT: String get() = "r:" + app.tryfolio.market.RegierungOge.amt.praesidentId

    // President: precomputed history from all reported trades, carried forward from the reference date to today with
    // the prices of the holdings (one query per 20 securities, the securities with 95 percent of the holdings).
    // Null without a bundled file; then the app computes as for the representatives.
    private suspend fun presidentCycleCard(state: AppState): Portfolioverlauf.KongressVerlauf? {
        val d = state.praesident ?: return null
        val werte = app.tryfolio.market.Praesident.rollForwardSymbols(d)
        val heute = Portfolioverlauf.dayOf(System.currentTimeMillis())
        val bereich = app.tryfolio.market.Praesident.periodFor(d.tage.last(), heute)
        val intervall = app.tryfolio.market.Praesident.intervalOf(d.tage.last(), heute)
        val kurse = HashMap<String, List<Candle>>()
        coroutineScope {
            werte.chunked(20).map { teil -> async { gleichzeitig.withPermit { state.closingPrices(teil, bereich, intervall) } } }.awaitAll()
        }.forEach { kurse.putAll(it) }
        val gehalten = d.copy(bestand = d.bestand.filter { it.k in werte })
        val reihe = app.tryfolio.market.Praesident.seriesOf(d) + app.tryfolio.market.Praesident.rollForward(gehalten, kurse)
        val z = d.zahlen
        fun n(x: Int) = Fmt.num(x.toDouble(), 0)
        fun countIfPresent(x: Int) = if (x > 0) n(x) else null
        val v = Portfolioverlauf.KongressVerlauf(
            reihe, app.tryfolio.market.Praesident.tradeOf(d), z.ohneKurs, z.ohneBestand, d.bestand.map { it.k to it.g },
            hinweis = S.pvNotePresident(
                n(z.geschaefte), n(z.jahresmeldung), n(z.einzelmeldungen), n(z.eingerechnet), n(z.werte), n(z.anleihen),
                Fmt.pct(d.anleihen * 100, 0), countIfPresent(z.ohneKuerzel), countIfPresent(z.ohneKurs), countIfPresent(z.ohneBestand),
                Fmt.date(Portfolioverlauf.iso(d.stichtag)),
            ),
        )
        kongressCache[PRAESIDENT] = System.currentTimeMillis() to v
        cache["k:$PRAESIDENT"] = System.currentTimeMillis() to (v.reihe to Waehrung.USD)
        return v
    }

    // Last selected comparisons (for the next page).
    var zuletzt: List<String> = listOf("m:msci")

    data class Wahl(val schluessel: String, val name: String, val unter: String)

    // What can be compared, in groups: benchmarks, investors, strategies, followed representatives.
    fun candidatesFor(state: AppState, gefolgt: Set<String>): List<Pair<String, List<Wahl>>> {
        val de = I18n.lang == Lang.DE
        val personen = gefolgt.filter { it.startsWith("k:") || it.startsWith("n:") || it.startsWith("r:") }.map { Wahl(it, name(state, it), "") }
        val depot = if (state.account.value.positions.isNotEmpty() || state.account.value.transactions.any { it.type == TxType.BUY })
            S.ptYourDepot to listOf(Wahl(DEPOT, S.ptYourDepot, S.pvDepotSub)) else null
        return listOfNotNull(
            depot,
            S.pvGroupIndex to Portfolioverlauf.MASSSTAEBE.map { Wahl("m:" + it.id, S.ptBenchName(it.schluessel), it.symbol) },
            S.copyInvestors to state.investoren.filter { it.id in state.verlaeufe.investoren }.map { Wahl("i:" + it.id, it.name, it.firma) },
            S.copyStrategies to Strategien.alle.map { Wahl("s:" + it.id, if (de) it.nameDe else it.nameEn, "") },
            if (personen.isEmpty()) null else S.pvGroupMembers to personen,
        )
    }

    // Key of your own portfolio.
    const val DEPOT = "d:depot"

    fun name(state: AppState, schluessel: String): String {
        val id = schluessel.substringAfter(':')
        return when (schluessel.substringBefore(':')) {
            "d" -> S.ptYourDepot
            "m" -> Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == id }?.let { S.ptBenchName(it.schluessel) }
            "i" -> state.investoren.firstOrNull { it.id == id }?.name
            "s" -> Strategien.findMatch(id)?.let { if (I18n.lang == Lang.DE) it.nameDe else it.nameEn }
            "n" -> state.senat?.meldungen?.firstOrNull { it.person == id }?.name
            "r" -> state.regierung?.personen?.firstOrNull { it.id == id }?.name
            "k" -> state.copy?.stand?.value?.meldungen?.firstOrNull { it.person == id }?.name
                ?: id.split('|').let { "${it.getOrElse(1) { "" }.substringBefore(' ')} ${it[0]}".trim() }
            "a" -> VergleichZiele.namen[schluessel] ?: Symbols.name(id)
            "l" -> Vergleichsrechnung.labRule(id)?.let { rebalanceRuleName(it) }
            else -> null
        } ?: id
    }

    // Number of a person's trades included, from the history cache (stored under the k key without prefix).
    fun tradesOf(schluessel: String): Int? =
        kongressCache[if (schluessel.startsWith("k:")) schluessel.substringAfter(':') else schluessel]?.second?.handel?.size

    // Like reihe, but benchmarks at the resolution of the portfolio curve: for a young portfolio prices every 30
    // minutes instead of once a day, so that the comparison is as fine as the portfolio.
    suspend fun portfolioStyleSeries(state: AppState, schluessel: String): Pair<Reihe, Waehrung>? {
        if (!schluessel.startsWith("m:")) return seriesOf(state, schluessel)
        // From one year on the portfolio resolution would come as weekly candles with Sunday dates, which drop out on the
        // trading-time axis; then the daily prices as for the other comparisons.
        val ersterKauf = app.tryfolio.engine.Trading.firstPurchase(state.account.value)
        if (ersterKauf <= 0L || System.currentTimeMillis() - ersterKauf > 370L * 86_400_000L) return seriesOf(state, schluessel)
        val k = "$schluessel#depot"
        val m = Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == schluessel.substringAfter(':') } ?: return null
        cache[k]?.takeIf { System.currentTimeMillis() - it.first < 15 * 60_000L }?.let { return withLivePoint(state, m.symbol, it.second) }
        val kerzen = state.benchmarkSeries(m.symbol, app.tryfolio.data.Range.MAX)
        // Fine candles stay fine (no merging per day), otherwise a young portfolio has no comparison line
        val r = Portfolioverlauf.seriesFromCandles(kerzen).takeIf { it.size >= 2 }?.let { it to Waehrung.EUR } ?: return seriesOf(state, schluessel)
        cache[k] = System.currentTimeMillis() to r
        return withLivePoint(state, m.symbol, r)
    }

    // The comparison line reaches the current price like the portfolio line (cached series are up to 15 minutes old)
    private suspend fun withLivePoint(state: AppState, symbol: String, r: Pair<Reihe, Waehrung>): Pair<Reihe, Waehrung> {
        val q = state.quotes.value[symbol] ?: runCatching { state.market.refreshOne(symbol) }.getOrNull() ?: return r
        val jetzt = System.currentTimeMillis()
        val neu = app.tryfolio.engine.Runde9bLogik.seriesWithLivePoint(
            r.first, q.price, q.marketTime.takeIf { it > 0 } ?: q.updatedAt, jetzt, state.marketOpen(symbol, null),
        )
        return if (neu === r.first) r else neu to r.second
    }

    suspend fun seriesOf(state: AppState, schluessel: String): Pair<Reihe, Waehrung>? {
        // your own portfolio changes with every purchase: cache for only five minutes
        val haltbar = if (schluessel == DEPOT) 5 * 60_000L else HALTBAR
        cache[schluessel]?.takeIf { System.currentTimeMillis() - it.first < haltbar }?.let { return it.second }
        val id = schluessel.substringAfter(':')
        val r: Pair<Reihe, Waehrung>? = when (schluessel.substringBefore(':')) {
            "m" -> Portfolioverlauf.MASSSTAEBE.firstOrNull { it.id == id }?.let { m ->
                // Euro prices; the daily prices of the price list (converted at today's rate) have the same changes
                val kurse = state.nativePrices(m.symbol).ifEmpty { state.dailyCloses(m.symbol) }
                Portfolioverlauf.seriesFromPrices(kurse).takeIf { it.size >= 2 }?.let { it to Waehrung.EUR }
            }
            "i" -> investor(state, id)?.let { it to Waehrung.USD }
            "s" -> strategyOf(state, id)?.let { it to Waehrung.EUR }
            "k" -> congressOf(state, id)?.reihe?.takeIf { it.size >= 2 }?.let { it to Waehrung.USD }
            "n" -> state.senat?.meldungen?.filter { it.person == id }?.takeIf { it.isNotEmpty() }?.let { m ->
                congressOf(state, schluessel, app.tryfolio.market.Politik.daten(m).flatMap { it.second.orEmpty() })?.reihe?.takeIf { it.size >= 2 }?.let { it to Waehrung.USD }
            }
            "r" -> state.regierung?.personen?.firstOrNull { it.id == id }?.let { p ->
                congressOf(state, schluessel, app.tryfolio.market.Politik.daten(p).flatMap { it.second.orEmpty() })?.reihe?.takeIf { it.size >= 2 }?.let { it to Waehrung.USD }
            }
            "a" -> stockOf(state, id)
            "d" -> portfolioOf(state)?.let { it to Waehrung.EUR }
            else -> null
        }
        if (r != null) cache[schluessel] = System.currentTimeMillis() to r
        return r
    }

    // Bundled series in dollars, then carried forward with the ten largest stocks of the last quarter.
    suspend fun investor(state: AppState, id: String): Reihe? {
        val v = state.verlaeufe.investoren[id] ?: return null
        val reihe = v.usd.takeIf { it.size >= 2 } ?: return null
        if (System.currentTimeMillis() - reihe.last().first < 4 * 86_400_000L) return reihe
        val inv = state.investoren.firstOrNull { it.id == id } ?: return reihe
        val q = inv.aktuell ?: return reihe
        val gewichte = Investoren.weightsOf(inv, 10).map { CopyRouten.symbolFor(it.first) to it.second }
        val kurse = coroutineScope { gewichte.map { (s, _) -> async { gleichzeitig.withPermit { s to state.nativePrices(s) } } }.awaitAll() }.toMap()
        return Portfolioverlauf.rollForward(reihe, Portfolioverlauf.iso(q.stichtag), gewichte, kurse)
    }

    // Time-weighted history of your own portfolio over its whole time: securities at real prices,
    // purchases and sales do not change the history; in euros, starting from 100.
    suspend fun portfolioOf(state: AppState): Reihe? {
        val parts = state.portfolioParts(app.tryfolio.data.Range.MAX) ?: return null
        val v = state.valuation.value
        val jetzt = System.currentTimeMillis()
        var werte = parts.raw.candles.map { it.t to it.close }
        if (v.positions.isNotEmpty() && v.securities > 0 && (werte.lastOrNull()?.first ?: 0L) < jetzt - 60_000L) werte = werte + (jetzt to v.securities)
        if (werte.size < 2) return null
        return app.tryfolio.engine.PortfolioTools.timeWeighted(werte, parts.flows).map { it.first to 100.0 + it.second }
            .takeIf { it.size >= 2 }
    }

    suspend fun strategyOf(state: AppState, id: String): Reihe? {
        val s = Strategien.findMatch(id) ?: return null
        val reihen = coroutineScope { s.anteile.map { (sym, _) -> async { sym to state.dailyTotalReturn(sym) } }.awaitAll() }.toMap()
        return Strategien.metricsFor(reihen, s.anteile, System.currentTimeMillis())?.verlauf?.map { it.first to it.second * 100 }
    }

    // Stock or ETF as a comparison series: in dollars from the native prices, otherwise from the euro daily prices
    // at today's rate, whose changes follow those of the trading currency.
    suspend fun stockOf(state: AppState, symbol: String): Pair<Reihe, Waehrung>? {
        val waehrung = runCatching { state.market.refreshOne(symbol)?.nativeCurrency }.getOrNull()
        val (kerzen, w) = when (waehrung) {
            "USD" -> state.nativeTotalReturnPrices(symbol) to Waehrung.USD
            "EUR" -> state.nativeTotalReturnPrices(symbol) to Waehrung.EUR
            else -> state.dailyTotalReturn(symbol) to Waehrung.EUR
        }
        return Portfolioverlauf.seriesFromPrices(kerzen).takeIf { it.size >= 2 }?.let { it to w }
    }

    // History from all reported trades of a person (index of the current and the previous year).
    suspend fun congressOf(state: AppState, schluessel: String, geschaefte: List<Kongress.Geschaeft>? = null): Portfolioverlauf.KongressVerlauf? {
        kongressCache[schluessel]?.takeIf { System.currentTimeMillis() - it.first < HALTBAR }?.let { return it.second }
        if (schluessel == PRAESIDENT) presidentCycleCard(state)?.let { return it }
        val meldungen: List<List<Kongress.Geschaeft>> = if (geschaefte != null) listOf(geschaefte) else run {
            val repo = state.copy ?: return null
            if (repo.stand.value.meldungen.isEmpty()) runCatching { repo.investorDirectory() }
            // The reporting day is the filing day; the Notification Date of the line is usually near the trade date (round 13, 2514)
            // The network index only reaches back to the current and the previous year: older filings in the window
            // (the year before, paper filings by Wied from December 2024) come from the bundled file.
            val imVerzeichnis = repo.filingsOfPerson(schluessel, tage = 800)
            val bekannt = imVerzeichnis.map { it.docId }.toSet()
            val schwelle = System.currentTimeMillis() - 800L * 86_400_000L
            val ausLieferung = state.haus?.meldungen.orEmpty().filter { it.person == schluessel && it.docId !in bekannt && it.datum >= schwelle }
            repo.tradesOf(imVerzeichnis + ausLieferung).map { (m, g) ->
                g.orEmpty().map { if (it.eingereicht > 0 || m.datum <= 0) it else it.copy(eingereicht = m.datum) }
            }
        }
        val roh = meldungen.map { m -> m.flatMap { Portfolioverlauf.toPortfolioTrades(it) } }
        val handel = Portfolioverlauf.deduplicateHeatmap(roh)
        // Reported trades without those filed twice; the option of an exercise is not a trade of its own
        val gemeldet = meldungen.sumOf { it.size } - (roh.sumOf { m -> m.count { !it.ausuebung } } - handel.count { !it.ausuebung })
        if (handel.isEmpty()) return null
        // With very many securities only the most traded ones with prices, the rest counts as without a price
        val werte = handel.groupBy { it.kuerzel }.map { (k, l) -> k to l.sumOf { it.betrag } }.sortedByDescending { it.second }.take(MAX_WERTE).map { it.first }
        val kurse = coroutineScope {
            werte.map { k -> async { gleichzeitig.withPermit { k to state.nativePrices(CopyRouten.symbolFor(k)) } } }.awaitAll()
        }.toMap()
        val jetztMs = System.currentTimeMillis()
        val v0 = (Portfolioverlauf.congressOf(handel, kurse, jetztMs) ?: return null).copy(gemeldet = gemeldet)
        // The same portfolio if you buy and sell only on the day of the filing
        val spaet = handel.map { h -> if (h.gemeldet > h.t) h.copy(t = h.gemeldet) else h }
        val v = if (spaet == handel) v0.copy(abMeldung = v0.reihe) else v0.copy(abMeldung = Portfolioverlauf.congressOf(spaet, kurse, jetztMs)?.reihe.orEmpty())
        kongressCache[schluessel] = System.currentTimeMillis() to v
        cache["k:$schluessel"] = System.currentTimeMillis() to (v.reihe to Waehrung.USD)
        return v
    }
}

// Buy and sell marks from a representative's trades: one mark per day and direction, partial sales
// (filing type Partial Sale) separate from sales. Both count as sales (triangle pointing down, red).
fun congressMarkers(v: Portfolioverlauf.KongressVerlauf): List<Marke> =
    v.handel.groupBy { Triple(Portfolioverlauf.dayOf(it.t), it.kauf, !it.kauf && it.teil) }.map { (k, l) ->
        val (tag, kauf, teil) = k
        val werte = l.groupBy { it.kuerzel }.map { (s, h) -> s to h.sumOf { it.betrag } }.sortedByDescending { it.second }
            .joinToString(", ") { (s, b) -> "$s ≈ ${Fmt.compactDollar(b)}" }
        val datum = Fmt.date(Portfolioverlauf.ms(tag))
        Marke(Portfolioverlauf.ms(tag), if (kauf) S.pvMarkBuys(datum, werte) else if (teil) S.pvMarkPartial(datum, werte) else S.pvMarkSells(datum, werte), kauf, teil = teil)
    }.sortedWith(compareBy({ it.t }, { it.kauf }, { it.text }))

// Short form of a quarterly move: „AAPL neu“ (new), „OXY +12 %“, „HPQ raus“ (out).
private fun shortMoveText(b: Portfolioverlauf.Bewegung): String = when (b.art) {
    "neu" -> "${b.kuerzel} ${S.copyNew}"
    "raus" -> "${b.kuerzel} ${S.pvMoveOut}"
    else -> "${b.kuerzel} ${Fmt.signedPct(b.prozent, 0)}"
}

fun quarterName(stichtag: Long): String {
    val d = java.time.Instant.ofEpochMilli(stichtag).atZone(java.time.ZoneOffset.UTC).toLocalDate()
    return S.pvQuarter((d.monthValue - 1) / 3 + 1, d.year)
}

// Marks per quarter at the reference date: purchases and sales compared with the previous quarter.
fun investorMarkers(inv: Portfolioverlauf.Investor): List<Marke> =
    Portfolioverlauf.quarterMarks(inv) { q, b, kauf ->
        val werte = b.joinToString(", ") { shortMoveText(it) }
        if (kauf) S.pvMarkQBuys(quarterName(q.stichtag), werte) else S.pvMarkQSells(quarterName(q.stichtag), werte)
    }.map { (t, text, kauf) -> Marke(t, text, kauf) }

// Portfolio graph: history of the portfolio haupt with buy and sell marks and comparison lines.
// All lines start at zero percent at the beginning of the range; currency as the app's display (euros or
// US dollars), converted at the rate of the respective day. Without haupt (comparison page) all lines are
// comparisons. Below, per line, total return, return per year, volatility and maximum drawdown.
@Composable
fun PortfolioChartCard(
    state: AppState,
    titel: String?,
    haupt: Pair<Reihe, Waehrung>?,
    laedt: Boolean,
    hinweis: String,
    eigener: String? = null,
    marken: List<Marke> = emptyList(),
    standardZeitraum: VerlaufZeitraum = VerlaufZeitraum.J3,
    leerText: String = S.pvNone,
    vorauswahl: List<String>? = null,
    // Start of the selected range in ms.
    onZeitraum: ((Long) -> Unit)? = null,
    // Explanation for the day under the crosshair instead of the mark texts.
    erklaerung: (@Composable (Long) -> Unit)? = null,
    // Calendar instead of the graph, switchable next to the time ranges.
    kalender: (@Composable () -> Unit)? = null,
    // Custom range via the range selection next to the time ranges (since 5.93).
    eigenerZeitraum: Boolean = false,
    // End of the selected range in ms, set for a custom selection.
    onEnde: ((Long) -> Unit)? = null,
    // Tap on the „Pro Jahr“ (per year) row of the metrics; the row is then called „zeitgewichtet“ (time-weighted) (portfolio history, 0.78).
    onJahr: (() -> Unit)? = null,
    // The main series is already in the calculation of the metrics above (paper portfolio): do not convert a second time with the
    // daily exchange rate, otherwise volatility and maximum drawdown differ from the header.
    hauptOhneFx: Boolean = false,
) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val ziel = if (Fmt.inUsd) Waehrung.USD else Waehrung.EUR
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var fx by remember { mutableStateOf<List<Candle>?>(null) }
    LaunchedEffect(Unit) { fx = state.nativePrices(Portfolioverlauf.EURUSD) }
    var gewaehltText by rememberSaveable(eigener) {
        mutableStateOf((vorauswahl ?: VerlaufLader.zuletzt).filter { it != eigener }.joinToString("\n"))
    }
    val gewaehlt = gewaehltText.lines().filter { it.isNotBlank() }
    fun setTo(neu: List<String>) {
        gewaehltText = neu.joinToString("\n")
        if (vorauswahl == null) VerlaufLader.zuletzt = neu
    }
    val geladen = remember { mutableStateMapOf<String, Pair<Reihe, Waehrung>?>() }
    val inArbeit = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(gewaehltText) {
        gewaehlt.filter { it !in geladen && inArbeit[it] != true }.forEach { k ->
            inArbeit[k] = true
            scope.launch {
                // up to three attempts in case a price fetch fails (e.g. with many simultaneous fetches)
                var r: Pair<Reihe, Waehrung>? = null
                for (versuch in 0..2) {
                    r = runCatching { if (eigener == VerlaufLader.DEPOT) VerlaufLader.portfolioStyleSeries(state, k) else VerlaufLader.seriesOf(state, k) }.getOrNull()
                    if (r != null) break
                    kotlinx.coroutines.delay(2_000L + versuch * 4_000L)
                }
                geladen[k] = r
                inArbeit[k] = false
            }
        }
    }
    var zeitraum by rememberSaveable(eigener) { mutableStateOf(standardZeitraum) }
    var mehr by rememberSaveable(eigener) { mutableStateOf(false) }
    var kalenderAn by rememberSaveable(eigener) { mutableStateOf(false) }
    var eigenAn by rememberSaveable(eigener) { mutableStateOf(false) }
    var eigenVon by rememberSaveable(eigener) { mutableLongStateOf(0L) }
    var eigenBis by rememberSaveable(eigener) { mutableLongStateOf(0L) }
    var dialog by remember { mutableStateOf(false) }
    var auswahl by remember { mutableStateOf(false) }
    val farbeHaupt = MaterialTheme.colorScheme.onSurface
    val fxStand = fx
    // Lines in the range, converted and set to 100
    val roh: List<Triple<String, Pair<Reihe, Waehrung>, Boolean>> =
        listOfNotNull(if (titel != null && haupt != null) Triple(titel, if (hauptOhneFx) haupt.first to ziel else haupt, true) else null) +
            gewaehlt.mapNotNull { k ->
                // Comparison page: too few included trades give no meaningful history
                if (titel == null && (VerlaufLader.tradesOf(k) ?: Vergleichsrechnung.MIN_GESCHAEFTE) < Vergleichsrechnung.MIN_GESCHAEFTE) null
                else geladen[k]?.let { Triple(VerlaufLader.name(state, k), if (k.startsWith("s:")) it.first to ziel else it, false) }
            }
    val spanneTage = (if (titel != null) haupt?.first else roh.firstOrNull()?.second?.first)
        ?.let { if (it.size < 2) 0L else (it.last().first - it.first().first) / 86_400_000L } ?: 0L
    val angeboten = VerlaufZeitraum.entries.filter { it == VerlaufZeitraum.MAX || it.currentPeriodDays() < spanneTage - 5 }
    val zr = if (zeitraum in angeboten) zeitraum else VerlaufZeitraum.MAX
    val hauptBeginn = haupt?.first?.firstOrNull()?.first ?: 0L
    // End of the custom range (end of the last selected day)
    val ende = if (eigenAn) eigenBis * Zeitraum.TAG + Zeitraum.TAG - 1 else Long.MAX_VALUE
    LaunchedEffect(zr, hauptBeginn, eigenAn, eigenVon, eigenBis) {
        val start = if (eigenAn) maxOf(hauptBeginn, eigenVon * Zeitraum.TAG)
            else if (zr.currentPeriodDays() == 0) hauptBeginn else maxOf(hauptBeginn, System.currentTimeMillis() - zr.currentPeriodDays() * 86_400_000L)
        onZeitraum?.invoke(start)
        onEnde?.invoke(ende)
    }
    val linien = remember(roh, fxStand, ziel, zr, eigenAn, eigenVon, eigenBis) {
        if (roh.isEmpty()) return@remember emptyList<Linie>()
        val umgerechnet = roh.map { (n, r, h) ->
            val (reihe, w) = r
            Triple(n, if (w != ziel && fxStand == null) emptyList() else Portfolioverlauf.convertAmount(reihe, w, ziel, fxStand.orEmpty()), h)
        }.filter { it.second.size >= 2 }
        if (umgerechnet.isEmpty()) return@remember emptyList<Linie>()
        val basis = if (titel != null) umgerechnet.firstOrNull { it.third }?.second?.first()?.first ?: return@remember emptyList<Linie>()
        else umgerechnet.maxOf { it.second.first().first }
        val jetzt = System.currentTimeMillis()
        val start = if (eigenAn) maxOf(basis, eigenVon * Zeitraum.TAG)
            else if (zr.currentPeriodDays() == 0) basis else maxOf(basis, jetzt - zr.currentPeriodDays() * 86_400_000L)
        var farbe = 0
        val l = umgerechnet.map { (n, r, h) ->
            Linie(n, Portfolioverlauf.windowOf(r, start).filter { it.first <= ende }, if (h) farbeHaupt else VERGLEICHS_FARBEN[farbe++ % VERGLEICHS_FARBEN.size])
        }.filter { it.punkte.size >= 2 }
        l
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val kal = kalenderAn && kalender != null
        // Timeline as in the chart instead of pills; the calendar to its right
        TimeBar(
            angeboten.map { if (it == VerlaufZeitraum.YTD) S.pvYtd else S.pvRange(it.currentPeriodDays()) }, selected = if (kal || eigenAn) -1 else angeboten.indexOf(zr),
            onSelect = { i -> zeitraum = angeboten[i]; eigenAn = false; kalenderAn = false },
            modifier = Modifier.padding(horizontal = 12.dp),
            trailing = when {
                kalender != null -> { { CalendarToggle(active = kal) { kalenderAn = !kal } } }
                eigenerZeitraum -> { { PeriodButton(eigenAn) { dialog = true } } }
                else -> null
            },
        )
        if (kal) {
            kalender?.invoke()
        } else {
            val hauptDa = titel == null || linien.any { it.farbe == farbeHaupt }
            when {
                laedt && titel != null -> Text(S.pvLoading, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                !hauptDa -> Text(leerText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                linien.isEmpty() -> Text(if (gewaehlt.any { inArbeit[it] == true }) S.pvLoading else leerText, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
                else -> ComparisonChart(
                    linien = linien,
                    format = { Fmt.signedPct(it - 100.0, 1) },
                    modifier = Modifier.padding(top = 6.dp),
                    hoehe = 210.dp,
                    marken = if (titel != null) marken else emptyList(),
                    nullLinie = 100.0,
                    handelszeit = true,
                    erklaerung = if (titel != null) erklaerung else null,
                )
            }
            // Comparisons: selected ones for removal, plus „Vergleichen“ (compare)
            // Pills move as a whole into the next line, every name is shown in full (round 13, 2522)
            ChipFlow(vertical = 10.dp) {
                gewaehlt.forEach { k ->
                    val l = linien.firstOrNull { it.name == VerlaufLader.name(state, k) }
                    val laeuft = inArbeit[k] == true
                    val fehlt = !laeuft && k in geladen && (geladen[k] == null || l == null)
                    Row(
                        Modifier.clip(RoundedCornerShape(Radius.chip)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { setTo(gewaehlt - k) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(l?.farbe ?: MaterialTheme.colorScheme.outline))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            VerlaufLader.name(state, k) + when { laeuft -> " …"; fehlt -> " (–)"; else -> "" },
                            style = MaterialTheme.typography.labelMedium,
                        )
                        // Remove as a drawn cross
                        Spacer(Modifier.width(6.dp))
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Filled.Close, S.delete, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Chip("+ " + S.pvCompare, active = false) { auswahl = true }
            }
            // Metrics per line in the range as a table
            MetricTable(linien, if (titel != null) linien.firstOrNull { it.farbe == farbeHaupt } else null,
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp), zins = state.riskFree, nurWertpapiere = eigener == VerlaufLader.DEPOT, onJahr = onJahr)
            // Comparison page (5.96): common range and notes on missing or thin histories
            if (titel == null) {
                val vergleichsReihen = remember(roh, fxStand, ziel) {
                    roh.mapNotNull { (n, r, _) ->
                        val (reihe, w) = r
                        val u = if (w != ziel && fxStand == null) emptyList() else Portfolioverlauf.convertAmount(reihe, w, ziel, fxStand.orEmpty())
                        if (u.size < 2) null else n to u
                    }
                }
                val ohne = gewaehlt.filter { it in geladen && geladen[it] == null }.map { VerlaufLader.name(state, it) }
                val wenig = gewaehlt.filter { (VerlaufLader.tradesOf(it) ?: Vergleichsrechnung.MIN_GESCHAEFTE) < Vergleichsrechnung.MIN_GESCHAEFTE }
                    .map { VerlaufLader.name(state, it) }
                val teile = mutableListOf<String>()
                if (linien.isNotEmpty()) {
                    val erste = linien.first().punkte.first().first
                    val letzte = linien.maxOf { it.punkte.last().first }
                    teile += S.vgPeriod(
                        Fmt.date(erste),
                        if (letzte > System.currentTimeMillis() - Vergleichsrechnung.AKTUELL_TAGE * Vergleichsrechnung.TAG) S.vgHeute else Fmt.date(letzte),
                    )
                    // shorter than selected if the latest series only starts after the desired beginning
                    if (eigenAn || zr != VerlaufZeitraum.MAX) {
                        val gewuenscht = if (eigenAn) eigenVon * Zeitraum.TAG else System.currentTimeMillis() - zr.currentPeriodDays() * 86_400_000L
                        Vergleichsrechnung.limitingSeries(vergleichsReihen.map { it.second }, gewuenscht)?.let { b ->
                            teile += S.vgShorter(vergleichsReihen[b].first, Fmt.date(vergleichsReihen[b].second.first().first))
                        }
                    }
                }
                if (ohne.isNotEmpty()) teile += S.vgWithoutData(ohne.joinToString(", "))
                if (wenig.isNotEmpty()) teile += S.vgFewTrades(wenig.joinToString(", "))
                if (teile.isNotEmpty()) Text(
                    teile.joinToString(" "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
                )
            }
            // One sentence below the chart, the rest behind Mehr (more)
            ExpandableText(
                hinweis + " " + S.pvCurrencyNote(if (ziel == Waehrung.USD) "US-Dollar" else "Euro"),
                Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }

    if (auswahl) {
        ComparisonPicker(state, gewaehlt, eigener, onDismiss = { auswahl = false }) { k ->
            setTo(if (k in gewaehlt) gewaehlt - k else if (gewaehlt.size >= 6) gewaehlt else gewaehlt + k)
        }
    }

    // Custom range via the date picker
    if (dialog) DateRangeDialog(eigenVon, eigenBis, onDismiss = { dialog = false }) { v, b ->
        eigenVon = minOf(v, b); eigenBis = maxOf(v, b); eigenAn = true; dialog = false
    }
}

// Selection sheet of the comparisons, the same component as in „Was waere, wenn“ (what if) (5.96).
@Composable
private fun ComparisonPicker(state: AppState, gewaehlt: List<String>, eigener: String?, onDismiss: () -> Unit, onToggle: (String) -> Unit) {
    ComparisonTargetSheet(state, gewaehlt, setOfNotNull(eigener), max = 6, laborSymbol = null, onDismiss = onDismiss, onToggle = onToggle)
}

// Purchases and sales of an investor per quarter (newest first), from the history file.
@Composable
fun QuarterlyMoves(state: AppState, inv: Portfolioverlauf.Investor, onOpen: (String) -> Unit) {
    var alle by rememberSaveable { mutableStateOf(false) }
    val signal = LocalSignal.current
    val quartale = inv.quartale.drop(1).filter { it.bewegungen.isNotEmpty() }.reversed()
    if (quartale.isEmpty()) return
    SectionHeader(S.pvMoves)
    (if (alle) quartale else quartale.take(3)).forEachIndexed { qi, q ->
        if (qi > 0) SeparatorLine()
        Text(
            S.pvQuarterHead(quarterName(q.stichtag), Fmt.date(q.eingereicht)),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 2.dp),
        )
        q.bewegungen.sortedByDescending { kotlin.math.abs(it.usd) }.take(if (alle) Int.MAX_VALUE else 8).forEachIndexed { bi, b ->
            if (bi > 0) SeparatorLine()
            val sym = CopyRouten.symbolFor(b.kuerzel)
            val name = CopyRouten.name(b.kuerzel, b.name)
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(sym) }.padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InstrumentLogo(state, sym, name, size = 28)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("$name (${b.kuerzel})", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        when (b.art) {
                            "neu" -> S.copyNew
                            "mehr" -> S.copyIncreased(Fmt.pct(b.prozent, 0))
                            "weniger" -> S.copyReduced(Fmt.pct(-b.prozent, 0))
                            else -> S.copySold
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (b.kauf) signal.up else signal.down,
                    )
                }
                ChangeValue(if (b.kauf) 1.0 else -1.0, Fmt.compactDollar(b.usd), style = MaterialTheme.typography.bodySmall, nullAusText = false)
            }
        }
    }
    if (quartale.size > 3 || quartale.any { it.bewegungen.size > 8 }) ActionLine(if (alle) S.pvFewerQuarters else if (quartale.size > 3) S.pvAllQuarters(quartale.size) else S.more) { alle = !alle }
}

// Comparison page: several portfolios side by side, without an own main portfolio. vorauswahl „s“ for
// strategies, „i“ for investors.
@Composable
fun PortfolioComparisonScreen(state: AppState, vorauswahl: String, onBack: () -> Unit) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val start = remember(vorauswahl) {
        when (vorauswahl) {
            "i" -> listOf("i:buffett", "i:ackman", "i:wood", "m:msci")
            else -> listOf("s:welt", "s:klassisch", "s:dauer", "s:allwetter")
        }
    }
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(S.pvCompareScreen, null, onBack) }
        item {
            PortfolioChartCard(
                state, titel = null, haupt = null, laedt = false, hinweis = S.pvNoteCompare,
                eigener = "vergleich-$vorauswahl", standardZeitraum = VerlaufZeitraum.J5, vorauswahl = start,
            )
        }
    }
}
