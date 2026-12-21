package app.tryfolio.ui

import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import app.tryfolio.plattform.mouseSwipe
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.tryfolio.data.Account
import app.tryfolio.engine.Testdepot
import app.tryfolio.engine.KrisenErsatz
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Range
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.TxType
import app.tryfolio.data.ValuedPosition
import app.tryfolio.engine.Analysis
import app.tryfolio.engine.Diversifizieren
import app.tryfolio.engine.HistorieRechner
import app.tryfolio.engine.Kategorien
import app.tryfolio.engine.KategorienStand
import app.tryfolio.engine.PortfolioTools
import app.tryfolio.engine.Pricing
import app.tryfolio.engine.Trading
import app.tryfolio.engine.Umschichtschwelle
import app.tryfolio.engine.Waehrungsschock
import app.tryfolio.i18n.Historie0112Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Catalog
import app.tryfolio.market.Region
import app.tryfolio.market.Symbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

// Tools in Analytics that compute with the whole portfolio.
enum class PortfolioTool { PERFORMANCE, CHECK, FINDER, WEALTH, SPARPLAN, WITHDRAWAL, CRASH, SCENARIO, DIVIDENDS, DIVERSIFICATION, REBALANCE, STILLHALTER, AUFFAELLIG, STUFEN, HAEUSER, OPTIONS, MARKT, HEBEL, GRENZE, BACKTEST, LANGSICHT, ROTATION, FAKTOREN, WEISHEITEN }

// Pages in the portfolio check in this order, together one row of the tool list.
internal val CHECK_SEITEN = listOf(PortfolioTool.CHECK, PortfolioTool.DIVERSIFICATION, PortfolioTool.REBALANCE, PortfolioTool.CRASH, PortfolioTool.SCENARIO)

// Third page of Analytics: groups with one row per bundle each (groups and order in WerkzeugListe.kt).
@Composable
fun PortfolioToolsList(state: AppState? = null, onDepotVerlauf: (() -> Unit)? = null, onSeite: ((String) -> Unit)? = null, onOpen: (PortfolioTool) -> Unit) {
    Spacer(Modifier.height(4.dp))
    // [0812] Recently opened bundles come first in their group (stored in the settings)
    val zuletztText = if (state != null) state.settingsFlow.collectAsStateWithLifecycle().value.werkzeugZuletzt else ""
    val merkScope = androidx.compose.runtime.rememberCoroutineScope()
    val merke = { k: String ->
        if (state != null) merkScope.launch { state.settings.update { s -> s.copy(werkzeugZuletzt = app.tryfolio.engine.ListenAuswahl.rememberIt(s.werkzeugZuletzt, k)) } }
        Unit
    }
    WERKZEUG_GRUPPEN.forEach { (gruppe, buendel) ->
        // Portfolio history is its own sheet, but is listed here as another row; without a caller it is dropped
        val sichtbar = buendel.filter { !it.verlauf || onDepotVerlauf != null }
        if (sichtbar.isEmpty()) return@forEach
        ToolGroupHeading(gruppe())
        val reihe = app.tryfolio.engine.ListenAuswahl.putInOrder(sichtbar.map { it.schluessel }, app.tryfolio.engine.ListenAuswahl.zuletzt(zuletztText))
            .mapNotNull { k -> sichtbar.firstOrNull { it.schluessel == k } }
        reihe.forEachIndexed { i, b ->
            // Divider only between two rows of a group
            if (i > 0) SeparatorLine()
            if (b.verlauf) {
                // Long press places the corresponding widget (Android only)
                if (state != null) WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.portfolioHistoryDefault()) { ToolRow(b.symbol, b.titleOf(), b.toolListSubtitle()) { merke(b.schluessel); onDepotVerlauf?.invoke() } }
                else ToolRow(b.symbol, b.titleOf(), b.toolListSubtitle()) { merke(b.schluessel); onDepotVerlauf?.invoke() }
            } else {
                val erste = b.tools.first()
                BundleWidgetLongPress(state, b) {
                    ToolRow(b.symbol, b.titleOf(), b.toolListSubtitle()) {
                        // The stock finder is the page behind the home page tile
                        if (erste == PortfolioTool.FINDER && onSeite != null) { merke(b.schluessel); onSeite(AKTIENFINDER_ROUTE) }
                        else {
                            // Opened from the list, the sheet starts on its first page
                            merke(b.schluessel)
                            reopenBundle(erste.name)
                            onOpen(erste)
                        }
                    }
                }
            }
        }
    }
}

// Portfolio history as a sheet that can be swiped down like the tools.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioHistorySheet(state: AppState, onDismiss: () -> Unit, onOpen: (String) -> Unit, sofort: Boolean = false) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        PortfolioHistoryScreen(state, onBack = onDismiss, onOpen = onOpen, imBlatt = true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioToolSheet(state: AppState, tool: PortfolioTool, onDismiss: () -> Unit, onOpen: (String) -> Unit, sofort: Boolean = false, merk: String? = null) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetStateFor(sofort),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        PortfolioToolContent(state, tool, onOpen, merk)
    }
}

// Also as an image under a page opened from it (see Wiederkehr). If the tool belongs to a bundle with several
// tools, it is a page in the bundle's sheet; for people only with the pages that can compute for them.
@Composable
fun PortfolioToolContent(state: AppState, tool: PortfolioTool, onOpen: (String) -> Unit, merk: String? = null) =
    ProvideHiddenAmounts(state) { PortfolioToolContentBody(state, tool, onOpen, merk) }

@Composable
private fun PortfolioToolContentBody(state: AppState, tool: PortfolioTool, onOpen: (String) -> Unit, merk: String? = null) {
    val fremd = LocalFremdesDepot.current != null
    val buendel = bundleOf(tool)
    val seiten = buendel?.tools.orEmpty().filter { !fremd || it in PERSONEN_ERLAUBT }.ifEmpty { listOf(tool) }
    if (buendel != null && seiten.size > 1) { BundlePages(state, buendel, seiten, onOpen, seiten.indexOf(tool).coerceAtLeast(0)); return }
    // Long list: own LazyColumn with title and subtitle as the first entry
    if (tool == PortfolioTool.STUFEN) { RatingChangesPage(state, onOpen); return }
    if (tool == PortfolioTool.WEISHEITEN) { WisdomPage(state); return }
    // Always full screen height, so that the sheet does not stop at half height while loading
    // With merk the scroll position stays when the sheet comes back after an opened page
    val scroll = if (merk != null) rememberSheetScrollState(merk, "scroll") else rememberScrollState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 32.dp)) {
        Text(S.ptTitle(tool.name), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
        Text(S.ptSubtitle(tool.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(4.dp))
        ToolBody(state, tool, onOpen)
    }
}

// Content of a tool below title and subtitle. gehe switches to the page of another tool within the bundle.
@Composable
private fun ToolBody(state: AppState, tool: PortfolioTool, onOpen: (String) -> Unit, gehe: (PortfolioTool) -> Unit = {}) {
    when (tool) {
        PortfolioTool.CHECK -> PortfolioCheckTool(state, onOpen) { ziel -> gehe(ziel) }
        PortfolioTool.DIVERSIFICATION -> DiversificationTool(state, onOpen) { gehe(PortfolioTool.REBALANCE) }
        PortfolioTool.REBALANCE -> RebalanceTool(state, onOpen)
        PortfolioTool.CRASH -> CrashTool(state, onOpen)
        PortfolioTool.SCENARIO -> ScenarioTool(state, onOpen) {
            // The currency shock is collapsed at the bottom of the crash test
            aufklappWunsch = CRASH_WAEHRUNG
            gehe(PortfolioTool.CRASH)
        }
        PortfolioTool.PERFORMANCE -> PerformanceTool(state, onOpen)
        PortfolioTool.WEALTH -> WealthTool(state)
        PortfolioTool.SPARPLAN -> SavingsPlanningTool(state)
        PortfolioTool.WITHDRAWAL -> WithdrawalPlanTool(state)
        PortfolioTool.DIVIDENDS -> DividendsTool(state, onOpen)
        PortfolioTool.OPTIONS -> OptionsCalculatorTool(state, onDerivat = { onOpen(DERIVAT_ROUTE + it) })
        PortfolioTool.STILLHALTER -> OptionWriterTool(state, onOpen)
        PortfolioTool.AUFFAELLIG -> UnusualBetsTool(state, onOpen)
        PortfolioTool.HAEUSER -> BrokerRankingTool(state)
        PortfolioTool.MARKT -> BeatTheMarketTool(onOpen)
        PortfolioTool.HEBEL -> LeverageTool(state)
        PortfolioTool.GRENZE -> FrontierTool(state)
        PortfolioTool.BACKTEST -> BacktestTool(state, onOpen)
        PortfolioTool.LANGSICHT -> LongViewTool()
        PortfolioTool.ROTATION -> RotationTool(state, onOpen)
        PortfolioTool.FAKTOREN -> FactorTool(state)
        PortfolioTool.FINDER, PortfolioTool.STUFEN, PortfolioTool.WEISHEITEN -> {}
    }
}

// Sheet of a bundle: pill row with the tools as swipeable pages (portfolio check, return and distributions ...).
// The last selected page per bundle is remembered (letzteBuendelSeite), so that it comes back after an opened security.
@Composable
private fun BundlePages(state: AppState, buendel: WerkzeugBuendel, seiten: List<PortfolioTool>, onOpen: (String) -> Unit, start: Int) {
    val pager = rememberPagerState(initialPage = (letzteBuendelSeite[buendel.schluessel] ?: start).coerceIn(0, seiten.size - 1)) { seiten.size }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { letzteBuendelSeite[buendel.schluessel] = it } }
    val scope = rememberCoroutineScope()
    val gehe: (PortfolioTool) -> Unit = { ziel ->
        val i = seiten.indexOf(ziel)
        if (i >= 0) scope.launch { pager.animateScrollToPage(i) }
    }
    Column(Modifier.fillMaxSize()) {
        Text(buendel.titleOf(seiten), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
        val wm = rememberTabWidgetMenu(state) { i -> app.tryfolio.data.WidgetVorgabe.toolDefault(seiten[i].name) }
        TrackingTabs(
            anzahl = seiten.size,
            pager = pager,
            langDruecken = wm.langDruecken,
            menue = { i -> wm.openTabMenu(i) },
            titel = { i -> toolPageTitle(seiten[i]) },
            modifier = Modifier.padding(vertical = 12.dp),
        ) { i -> scope.launch { pager.animateScrollToPage(i) } }
        // The analyst ratings load from the network on setup, so only compose the visible page
        HorizontalPager(
            state = pager, modifier = Modifier.fillMaxSize().mouseSwipe(pager),
            beyondViewportPageCount = if (PortfolioTool.STUFEN in seiten) 0 else 1,
        ) { seite ->
            val tool = seiten[seite]
            if (tool == PortfolioTool.STUFEN) {
                // Own list with header, no column with a scroll area around it
                RatingChangesPage(state, onOpen, mitTitel = false)
            } else if (tool == PortfolioTool.WEISHEITEN) {
                WisdomPage(state, mitTitel = false)
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                Text(if (tool == PortfolioTool.CHECK) S.ptCheckRulesSub else S.ptSubtitle(tool.name), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(4.dp))
                ToolBody(state, tool, onOpen, gehe)
            }
        }
    }
}

// Helpers

private const val DAY_MS = 86_400_000L
private const val YEAR_MS = 365.25 * 86_400_000.0

// Inflation for today's purchasing power: the ECB target.
private const val INFLATION = 2.0

// Round target amounts without ,0, e.g. 100 Tsd. EUR or EUR100k.
private fun roundAmount(v: Double): String = Fmt.compactEuro(v).replace(Regex("""[,.]0(?=\D|$)"""), "")

// What rounds to zero gets no sign (no "−0,0 %") and the color of zero
private fun roundsDownToZero(v: Double, digits: Int = 1): Boolean = Math.round(abs(v) * Math.pow(10.0, digits.toDouble())) == 0L

private fun signedPct(v: Double, digits: Int = 1): String = (if (roundsDownToZero(v, digits)) "" else if (v > 0) "+" else "−") + Fmt.pct(abs(v), digits)

// Gap to the benchmark in percentage points with sign, without it if the gap is very small.
internal fun signedPointsGap(gap: Double): String = (if (gap > 0.05) "+" else if (gap < -0.05) "−" else "") + Fmt.num(abs(gap), 1)

// Round up to 1, 2 or 5 times a power of ten.
private fun niceCeil(v: Double): Double {
    if (v <= 0) return 1.0
    val p = 10.0.pow(kotlin.math.floor(log10(v)))
    val m = v / p
    return p * when { m <= 1.0 -> 1.0; m <= 2.0 -> 2.0; m <= 5.0 -> 5.0; else -> 10.0 }
}

private fun roundTo(v: Double, step: Double): Double = if (step <= 0) v else Math.round(v / step) * step

// A position keeps its color even when the order by value changes (color by key, not by rank).
@Composable
internal fun positionColor(schluessel: String): Color = AnteilsFarben.sequenceOf((schluessel.hashCode() % 7 + 7) % 7)

// Monthly total of all running savings plans.
private fun monthlyFromPlans(plans: List<SavingsPlan>): Double = plans.filter { !it.paused }.sumOf { p ->
    p.amount * when (p.interval) {
        PlanInterval.WEEKLY -> 52.0 / 12.0
        PlanInterval.BIWEEKLY -> 2.0
        PlanInterval.MONTHLY -> 1.0
        PlanInterval.QUARTERLY -> 1.0 / 3.0
    }
}

// Label, value of the portfolio, value of the benchmark, the column headers above.
@Composable
private fun CompareRows(bench: String, rows: List<Triple<String, String, String>>) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp)) {
        Spacer(Modifier.weight(1.2f))
        Beschriftung(S.ptYourDepot, style = MaterialTheme.typography.bodySmall, color = grey, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Beschriftung(bench, style = MaterialTheme.typography.bodySmall, color = grey, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    rows.forEach { (label, a, b) ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Beschriftung(label, style = MaterialTheme.typography.bodyMedium, color = grey, modifier = Modifier.weight(1.2f))
            // Values of the comparison columns stay on one line
            Text(a, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            Text(b, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun Headline(label: String, value: String, sub: String? = null, valueColor: Color? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineMedium, color = valueColor ?: MaterialTheme.colorScheme.onSurface)
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Comparison with the market

// Accumulating ETFs on Xetra (dividends are in the price), gold, Bitcoin, overnight deposit without symbol.
private data class Bench(val key: String, val symbol: String?)

// The indices are the same as in the curve of the portfolio history (Portfolioverlauf.MASSSTAEBE), plus gold, Bitcoin, overnight deposit.
private val BENCHES = app.tryfolio.market.Portfolioverlauf.MASSSTAEBE.map { Bench(it.schluessel, it.symbol) } +
    listOf(Bench("GOLD", "4GLD.DE"), Bench("BITCOIN", "BTC-EUR"), Bench("CASH", null))

// Result with the same money for the whole portfolio and per security. firstPrice is the start of the price series.
private class MoneyResult(val total: PortfolioTools.Replay?, val perKey: Map<String, PortfolioTools.Replay>, val firstPrice: Long?)

private suspend fun loadMoney(state: AppState, bench: Bench, flows: List<PortfolioTools.Flow>, ratePct: Double): MoneyResult {
    val now = System.currentTimeMillis()
    if (bench.symbol == null) {
        val per = flows.groupBy { it.key }.mapNotNull { (k, f) -> PortfolioTools.replayCash(f, ratePct, now)?.let { k to it } }.toMap()
        return MoneyResult(PortfolioTools.replayCash(flows, ratePct, now), per, null)
    }
    // A young portfolio (up to 35 days) replays with the fine prices of the curve: with daily closing prices a purchase from
    // today hit today's price (result exactly zero) or yesterday's, depending on index and trading hours
    val erster = flows.firstOrNull()?.t ?: now
    val fein = if (now - erster <= 35L * 86_400_000L) {
        state.benchmarkSeries(bench.symbol, app.tryfolio.data.Range.MAX).map { app.tryfolio.engine.Runde9bLogik.candleAsPricePoint(it) }
    } else emptyList()
    val daily = if (fein.size >= 2) fein else state.dailyCloses(bench.symbol)
    if (daily.isEmpty()) return MoneyResult(null, emptyMap(), null)
    val quote = state.quotes.value[bench.symbol] ?: runCatching { state.market.refreshOne(bench.symbol) }.getOrNull()
    val price = quote?.price?.takeIf { it > 0 && it.isFinite() } ?: daily.last().close
    val per = flows.groupBy { it.key }.mapNotNull { (k, f) -> PortfolioTools.replay(f, daily, price)?.let { k to it } }.toMap()
    return MoneyResult(PortfolioTools.replay(flows, daily, price), per, daily.first().t)
}

// Part of the portfolio history: completed sales and the same money in the index, whole portfolio and per security.
@Composable
internal fun MarketComparisonParts(state: AppState, onOpen: (String) -> Unit) {
    val account = portfolioAccount(state)
    val valuation = portfolioValuation(state)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    // The index choice stays when the sheet comes back after an opened page
    var benchKey by rememberSheetValue("analytics-verlauf", "index", "MSCI_WORLD")
    val flows = remember(account.transactions) { PortfolioTools.flows(account) }
    if (flows.none { it.amount > 0 }) return

    // Completed sales: hit rate, profit factor, average gain and loss
    // Counting rule as in the investor profile and in the trade calendar (Verkaufsbilanz)
    val verkaeufe = remember(account.transactions.size, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { app.tryfolio.engine.Verkaufsbilanz.evaluate(account.transactions) }
    verkaeufe?.let { v ->
        SectionHeader(S.ptClosedSales)
        val sig = LocalSignal.current
        // Hit rate as a bar, average gain and loss as two bars at the same scale
        ShareBar(S.slTreffer, Fmt.pct(v.trefferquote * 100, 0), v.trefferquote, sig.up)
        v.gewinnfaktor?.let { InfoValueRow(S.slGewinnfaktor, Fmt.num(it, 2), S.slGewinnfaktor, S.st("vk.faktor.info")) }
        val groesse = maxOf(v.mittelGewinn ?: 0.0, abs(v.mittelVerlust ?: 0.0), 0.01)
        v.mittelGewinn?.let { ShareBar(S.st("vk.gewinn"), maskedEuro(it), it / groesse, sig.up) }
        v.mittelVerlust?.let { ShareBar(S.st("vk.verlust"), maskedEuro(it), abs(it) / groesse, sig.down) }
        KeyValueRow(S.st("vk.je"), maskedEuro(v.erwartung), valueColor = sig.forChange(v.erwartung))
        // Gain to loss on average, best and worst trade (0.81)
        app.tryfolio.engine.Geschaeftsextreme.winLossRatio(v)?.let { InfoValueRow(analysisText("ges.verhaeltnis"), Fmt.num(it, 2), analysisText("ges.verhaeltnis"), analysisText("ges.verhaeltnis.info")) }
        val extreme = remember(account.transactions.size, account.orders.size, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) {
            app.tryfolio.engine.Geschaeftsauswertung.evaluate(account.transactions, account.orders)?.let { app.tryfolio.engine.Geschaeftsextreme.evaluate(it.geschaefte) }
        }
        extreme?.let { x ->
            fun namesOf(n: String) = nameAbbreviations(n).sortedByDescending { it.length }.ifEmpty { listOf(n) }
            NamesValueRow(analysisText("ges.bestes"), namesOf(x.bestes.name), maskedSignedEuro(x.bestes.euro), sig.up)
            NamesValueRow(analysisText("ges.schlechtestes"), namesOf(x.schlechtestes.name), maskedSignedEuro(x.schlechtestes.euro), sig.down)
        }
        // Without a loss there is neither a profit factor nor a worst trade
        if (v.gewinnfaktor == null) Text(
            app.tryfolio.i18n.Runde9bTexte.t("vk.ohneVerlust"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        NoteInfo(S.st("vk.hint", listOf(v.gewinne.toString(), v.anzahl.toString())) + "\n" + S.st("vk.steuer"))
        TradesAnalysis(account)
    }
    // Below five sales one sentence says from when the section appears
    if (verkaeufe == null) {
        val bisher = app.tryfolio.engine.Verkaufsbilanz.resultsOf(account.transactions).size
        if (bisher > 0) {
            SectionHeader(S.ptClosedSales)
            Text(
                app.tryfolio.i18n.Runde9bTexte.t("vk.ab", app.tryfolio.engine.Verkaufsbilanz.MIN_VERKAEUFE.toString(), bisher.toString()),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
    }

    // Every purchase and sale replayed on the same day with an index, the indices swipeable by page
    SectionHeader(S.ptIndexTitle)
    val pager = rememberPagerState(initialPage = BENCHES.indexOfFirst { it.key == benchKey }.coerceAtLeast(0)) { BENCHES.size }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { benchKey = BENCHES[it.coerceIn(0, BENCHES.size - 1)].key } }
    val scope = rememberCoroutineScope()
    TrackingTabs(BENCHES.size, pager, { i -> S.ptBenchName(BENCHES[i].key) }, Modifier.padding(top = 8.dp, bottom = 4.dp)) { i ->
        scope.launch { pager.animateScrollToPage(i) }
    }
    // Results cached per benchmark so that nothing reloads on switching and the height stays stable
    val cache = remember(account.transactions.size, settings.interestPct) { mutableStateMapOf<String, MoneyResult>() }
    var letzteHoehe by remember { mutableIntStateOf(0) }
    LaunchedEffect(cache, pager.settledPage) {
        val mitte = pager.settledPage
        for (i in listOf(mitte, mitte - 1, mitte + 1)) {
            val b = BENCHES.getOrNull(i) ?: continue
            if (cache[b.key] == null) {
                cache[b.key] = runCatching { loadMoney(state, b, flows, settings.interestPct) }.getOrNull() ?: MoneyResult(null, emptyMap(), null)
            }
        }
    }
    val dichte = androidx.compose.ui.platform.LocalDensity.current
    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().mouseSwipe(pager), verticalAlignment = Alignment.Top) { seite ->
        val b = BENCHES[seite]
        val geladen = cache[b.key] != null
        Column(
            Modifier.fillMaxWidth()
                .heightIn(min = if (geladen) 0.dp else with(dichte) { letzteHoehe.toDp() })
                .onSizeChanged { if (geladen) letzteHoehe = it.height },
        ) { IndexComparison(state, b, flows, onOpen, cache[b.key]) }
    }
}

// One page of the index comparison: the same money in the selected benchmark, whole portfolio and per security.
@Composable
private fun IndexComparison(state: AppState, bench: Bench, flows: List<PortfolioTools.Flow>, onOpen: (String) -> Unit, money: MoneyResult?) {
    val account = portfolioAccount(state)
    val valuation = portfolioValuation(state)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val name = S.ptBenchName(bench.key)

    // With the same money: every booking of the portfolio replayed in the benchmark (result comes cached from outside)
    val m = money
    if (m == null) { ToolNote(S.toolLoading); return }
    val invested = flows.filter { it.amount > 0 }.sumOf { it.amount }
    val proceeds = -flows.filter { it.amount < 0 }.sumOf { it.amount }
    val dividends = PortfolioTools.dividendsGross(account)
    val depotTotal = valuation.securities + proceeds + dividends
    val r = m.total
    if (r == null) {
        ToolNote(m.firstPrice?.let { S.ptNoPricesBefore(name, Fmt.date(it)) } ?: S.toolNoData)
        return
    }
    KeyValueRow(S.ptInvested, maskedEuro(invested))
    // Portfolio and benchmark as two bars at the same scale, the portfolio in the color of its lead or lag
    val diff = depotTotal - r.total
    val groesster = maxOf(depotTotal, r.total, 1.0)
    ShareBar(S.ptDepotToday, maskedEuro(depotTotal), depotTotal / groesster, signal.forChange(diff))
    ShareBar(S.ptWith(name), maskedEuro(r.total), r.total / groesster, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
    KeyValueRow(S.ptDifference, maskedSignedEuro(diff), valueColor = signal.forChange(diff))
    val now = System.currentTimeMillis()
    // Internal rate of return of all payments at their times: purchases in, sale proceeds and dividends out, at the end
    // only today's holdings. The benchmark investment with its actually achieved sale amounts.
    val divFlows = account.transactions.filter { it.type == app.tryfolio.data.TxType.DIVIDEND }
        .map { PortfolioTools.Flow(it.ts, -(it.amount + it.tax), it.posKey) }
    val depotFlows = (flows + divFlows).sortedBy { it.t }
    val start = flows.first { it.amount > 0 }.t
    val proJahr = now - start >= PortfolioTools.JAHR_MS
    val periode = if (proJahr) PortfolioTools.JAHR_MS.toDouble() else (now - start).toDouble()
    // Below one year the result counts against the money invested (like the rows per security below and the
    // dollar values above); the internal rate over the time since the first purchase extrapolated later deposits over the whole time
    // and showed about three times as much
    val a = if (proJahr) PortfolioTools.moneyWeighted(depotFlows, valuation.securities, now, periode)?.let { it * 100 }
        else app.tryfolio.engine.Runde9bLogik.resultPercent(depotTotal, invested)
    val bb = if (proJahr) PortfolioTools.moneyWeighted(r.flows.ifEmpty { flows }, r.value, now, periode)?.let { it * 100 }
        else app.tryfolio.engine.Runde9bLogik.resultPercent(r.total, invested)
    if (a != null && bb != null) CompareRows(name, listOf(Triple(if (proJahr) S.dp("dv.geldgewichtet") else S.result, signedPct(a), signedPct(bb))))
    // Method and terms behind the info icon, before it the key line historical and hypothetical
    NoteInfo(
        S.ptSameMoneyNote + (if (bench.symbol == null) " " + S.ptCashNote(Fmt.pct(settings.interestPct)) else "") +
            "\n\n" + S.ptDepotToday + ": " + S.ptDepotTodayHint,
        kurz = infoNoteText("hist"),
    )

    // Each single security against the same money in the benchmark
    val rows = valuation.positions.filter { !it.position.isDerivative }.mapNotNull { vp ->
        val f = flows.filter { it.key == vp.key }
        val inv = f.filter { it.amount > 0 }.sumOf { it.amount }
        val rep = m.perKey[vp.key] ?: return@mapNotNull null
        if (inv <= 0) return@mapNotNull null
        val own = vp.value - f.filter { it.amount < 0 }.sumOf { it.amount } + account.transactions
            .filter { it.type == TxType.DIVIDEND && it.posKey == vp.key }.sumOf { it.amount + it.tax }
        Triple(vp, (own / inv - 1) * 100, (rep.total / inv - 1) * 100)
    }.sortedByDescending { it.second - it.third }
    if (rows.isEmpty()) return
    SectionHeader(S.ptSingleTitle(name))
    rows.forEachIndexed { zeile, (vp, own, ref) ->
        val gap = own - ref
        val points = signedPointsGap(gap)
        if (zeile > 0) SeparatorLine()
        Row(
            Modifier.fillMaxWidth().clickable { onOpen(vp.position.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentLogo(vp.position.symbol, vp.position.name, size = 36)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                NameText(vp.position.name, style = MaterialTheme.typography.titleSmall)
                Text("$name ${signedPct(ref)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // A gap of 0,0 points is neither ahead of nor behind the index
                if (app.tryfolio.engine.Runde9bLogik.isTie(gap)) Text(
                    app.tryfolio.i18n.Runde9bTexte.t("gap.gleich"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                ) else Text(if (gap >= 0) S.ptGapBeats(points) else S.ptGapTrails(points), style = MaterialTheme.typography.bodySmall,
                    color = signal.forChange(gap))
            }
            Spacer(Modifier.width(10.dp))
            ChangeValue(if (roundsDownToZero(own)) 0.0 else own, signedPct(own), style = MaterialTheme.typography.titleSmall)
        }
    }
}

// Wealth building

@Composable
private fun WealthTool(state: AppState) {
    val valuation = portfolioValuation(state)
    val account = portfolioAccount(state)
    val signal = LocalSignal.current
    val plans = remember(account.plans) { monthlyFromPlans(account.plans) }
    var startMode by rememberSaveable { mutableIntStateOf(0) }
    // Money slider in the display currency: 100 $ instead of 110 $ for a savings rate of 100 euros
    var monthly by rememberSaveable { mutableFloatStateOf(if (plans > 0) moneySliderFromEuro(plans, 25.0, 3000.0) else moneySliderStart(500.0)) }
    var years by rememberSaveable { mutableFloatStateOf(20f) }
    var ret by rememberSaveable { mutableFloatStateOf(6f) }
    var vol by rememberSaveable { mutableFloatStateOf(15f) }
    var raise by rememberSaveable { mutableFloatStateOf(0f) }
    var real by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableDoubleStateOf(Fmt.eurosFromInput(1_000_000.0)) }
    var scrub by remember { mutableStateOf<Int?>(null) }
    // [0.78] Historical assumptions: 0 own sliders, 1 World, 2 country of the settings
    val hist = rememberHistBases(state)
    var annahme by rememberSaveable { mutableIntStateOf(0) }
    var folgen by rememberSaveable { mutableStateOf(false) }
    // [0.86] Own history: monthly returns of today's holdings, drawn with replacement; 0 assumption, 1 own history
    var herkunft by rememberSaveable { mutableIntStateOf(0) }
    val eigenSchluessel = valuation.positions.joinToString("|") { it.position.symbol }
    val eigen by produceState<EigeneHistorie?>(null, eigenSchluessel) {
        value = null
        value = runCatching { withContext(Dispatchers.Default) { eigeneHistorieLader(state, valuation.positions) } }.getOrNull() ?: EigeneHistorie.Fehlt
    }
    val eigenDa = eigen as? EigeneHistorie.Da
    val eigenAn = herkunft == 1 && eigenDa != null
    val basis = if (eigenAn) null else hist?.basisOf(annahme)
    val kenn = remember(basis) { basis?.let { HistorieRechner.metricsFor(it) } }
    val retEff = if (eigenAn) eigenDa!!.renditeProzent else kenn?.let { HistorieRechner.nominalPercent(it.rendite, INFLATION) } ?: ret.toDouble()
    val volEff = if (eigenAn) eigenDa!!.schwankungProzent else kenn?.schwankung ?: vol.toDouble()
    val folgenAn = remember(basis, folgen, years) {
        basis != null && folgen && HistorieRechner.starts(basis, years.roundToInt()).size >= HistorieRechner.MIN_FAELLE
    }
    // Own starting value, prefilled with the value of the securities
    var eigenerStart by rememberSaveable { mutableFloatStateOf(moneySliderFromEuro(valuation.securities, 1_000.0, 2_000_000.0)) }
    val start = when (startMode) { 0 -> valuation.securities; 1 -> valuation.total; 3 -> eigenerStart.toDouble(); else -> 0.0 }
    val startKey = (start / 100.0).roundToLong()

    // Result is on top, the settings below
    val einstellungen: @Composable () -> Unit = {
        // Fixed fields in two columns, the amount is on its own line per field and never wraps
        val wp = maskedCompactEuro(valuation.securities)
        val ges = maskedCompactEuro(valuation.total)
        ToolGrid(S.ptStartValue, listOf(
            S.ptStartSecurities(wp).replace(wp, "\n$wp").trim() to 0,
            S.ptStartTotal(ges).replace(ges, "\n$ges").trim() to 1,
            S.ptStartZero to 2,
            S.ptStartEigen to 3,
        ), startMode, spalten = 2) { startMode = it; scrub = null }
        if (startMode == 3) {
            MoneySliderRow(S.ptStartValue, eigenerStart, 0f..2_000_000f, 1_000f) { eigenerStart = it; scrub = null }
        }
        MoneySliderRow(S.ptMonthlySaving, monthly, 0f..3000f, 25f) { monthly = it; scrub = null }
        SliderRow(S.ptHorizon, S.toolYears(years.roundToInt()), years, 1f..50f, 1f) { years = it; scrub = null }
        when (val e = eigen) {
            is EigeneHistorie.Da -> ToolChoice(null, listOf(Historie0112Texte.t("mc.annahme") to 0, Historie0112Texte.t("mc.historie") to 1), herkunft) { herkunft = it; scrub = null }
            is EigeneHistorie.Kurz -> LbNote(Historie0112Texte.t("mc.kurz", e.monate.toString()))
            EigeneHistorie.Fehlt -> LbNote(Historie0112Texte.t("mc.fehlt"))
            null -> {}
        }
        if (!eigenAn) HistAssumptionChoice(hist, annahme) { annahme = it; scrub = null }
        if (eigenAn) {
            val d = eigenDa!!
            KeyValueRow(Historie0112Texte.t("mc.rendite"), Fmt.signedPct(d.renditeProzent, 1),
                hint = Historie0112Texte.t("mc.zeitraum", d.monate.toString(), yearOfMonthIndex(d.von), yearOfMonthIndex(d.bis)))
            KeyValueRow(Historie0112Texte.t("mc.schwankung"), Fmt.pct(d.schwankungProzent, 0))
        } else if (hist != null && basis != null) HistAssumptionRows(hist, basis, years.roundToInt(), folgen) { folgen = it; scrub = null }
        else {
            SliderRow(S.ptPerYear, Fmt.pct(ret.toDouble(), 1), ret, 0f..12f, 0.5f) { ret = it }
            SliderRow(S.toolVolatility, Fmt.pct(vol.toDouble(), 0), vol, 0f..40f, 1f) { vol = it }
        }
        ToolChoice(S.ptRaise, listOf(0f, 1f, 2f, 3f, 5f).map { Fmt.pct(it.toDouble(), 0) to it }, raise) { raise = it }
        // Historical returns are real: the amounts are then always in today's purchasing power
        if (basis == null) ToggleRow(S.ptRealTerms(Fmt.pct(INFLATION, 0)), real) { real = it }
        ToolChoice(S.ptTarget, listOf(100_000.0, 250_000.0, 500_000.0, 1_000_000.0, 2_000_000.0, 5_000_000.0).map { Fmt.eurosFromInput(it).let { e -> roundAmount(e) to e } }, target) { target = it }
    }

    var result by remember { mutableStateOf<PortfolioTools.Projection?>(null) }
    var aufbau by remember { mutableStateOf<HistorieRechner.Aufbau?>(null) }
    LaunchedEffect(startKey, monthly, years, retEff, volEff, raise, real, target, basis, folgenAn, eigenAn) {
        val a = if (folgenAn && basis != null) withContext(Dispatchers.Default) {
            HistorieRechner.buildUpPhase(basis, startKey * 100.0, monthly.toDouble(), years.roundToInt(), raise.toDouble(), INFLATION, target)
        } else null
        val r = a?.projektion ?: (if (eigenAn) withContext(Dispatchers.Default) {
            PortfolioTools.projectHistorical(
                start = startKey * 100.0, monthly = monthly.toDouble(), years = years.roundToInt(), renditen = eigenDa!!.renditen,
                raisePct = raise.toDouble(), inflationPct = if (real) INFLATION else 0.0, target = target, check = { ensureActive() },
            )
        } else null) ?: withContext(Dispatchers.Default) {
            PortfolioTools.project(
                start = startKey * 100.0, monthly = monthly.toDouble(), years = years.roundToInt(), returnPct = retEff,
                volPct = volEff, raisePct = raise.toDouble(), inflationPct = if (real || basis != null) INFLATION else 0.0, target = target,
                check = { ensureActive() },
            )
        }
        aufbau = a
        result = r
    }
    val r = result ?: run { einstellungen(); ToolNote(S.toolLoading); return }
    val end = r.years
    val i = scrub?.coerceIn(0, end) ?: end
    Headline(S.ptInYears(i), maskedEuro(r.p50[i], 0))
    KeyValueRow(S.ptWeak, maskedEuro(r.p10[i], 0))
    KeyValueRow(S.ptStrong, maskedEuro(r.p90[i], 0))
    einstellungen()
    val color = MaterialTheme.colorScheme.onSurface
    FanChart(
        median = r.p50, outer = r.p10 to r.p90, inner = r.p25 to r.p75, reference = r.invested, color = color,
        startLabel = S.today, endLabel = S.ptInYears(end),
        modifier = Modifier.fillMaxWidth().height(210.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        selected = scrub, onScrub = { scrub = it },
    )
    ChartLegend(listOf(S.ptMedian to color, S.ptBandLabel to color.copy(alpha = 0.35f), S.ptPaidIn to MaterialTheme.colorScheme.onSurfaceVariant))
    KeyValueRow(S.ptPaidIn, maskedEuro(r.invested[end], 0))
    KeyValueRow(S.ptGrowth, maskedEuro(r.p50[end] - r.invested[end], 0))
    val a = aufbau
    KeyValueRow(
        S.ptTargetReached(roundAmount(target)),
        if (a != null) S.hrOf(a.erreicht, a.faelle) else S.ptTargetChance(Fmt.pct(r.targetProbability * 100.0, 0)),
    )
    KeyValueRow(S.ptTargetMedian, r.targetYears?.let { S.ptTargetWhen(ceil(it).toInt().coerceAtLeast(1)) } ?: S.ptTargetNever)
    if (a != null) {
        KeyValueRow(S.hrStartjahre, Fmt.num(a.faelle.toDouble(), 0), hint = S.histPeriod(a.ersterStart, a.letzterStart))
        KeyValueRow(S.hrWorstStart(a.schlechtStart), maskedEuro(a.schlechtEnde, 0))
        KeyValueRow(S.hrBestStart(a.bestStart), maskedEuro(a.bestEnde, 0))
    }
    if (hist != null && basis != null) {
        NoteInfo(histNote(hist, basis, a?.let { HistFolgen(it.ersterStart, it.letzterStart, end) }, S.hrRateByInflation(Fmt.pct(INFLATION, 0))), kurz = S.hrNoteEnde)
    } else if (eigenAn) NoteInfo(Historie0112Texte.t("mc.note"), kurz = infoNoteText("annahmen"))
    else NoteInfo(S.ptWealthNote, kurz = infoNoteText("annahmen"))

    // [0.72] Volatility risk of today's value after one year, from the same monthly-step calculation as above.
    // The volatility comes from the history of the real portfolio (daily returns of the last three years, without
    // deposits and withdrawals) as long as the history is sufficient; otherwise the slider applies.
    // [0.75] A foreign portfolio (person) has no history of its own: there the prices of its current holdings count
    // (the 20 largest securities, weekly returns of the last three years).
    val fremd = LocalFremdesDepot.current
    val bestandSchluessel = valuation.positions.joinToString("|") { it.position.symbol }
    val depotVol by produceState<Double?>(null, account.transactions.size, account.positions.size, bestandSchluessel) {
        value = null
        value = runCatching {
            val jetzt = System.currentTimeMillis()
            val seit = jetzt - 3 * 365L * DAY_MS
            if (fremd != null) {
                val gruppen = valuation.positions.filter { !it.position.isDerivative && it.value > 0 }.groupBy { it.position.symbol }
                    .map { (s, l) -> s to l.sumOf { it.value } }.sortedByDescending { it.second }.take(20)
                val reihen = coroutineScope { gruppen.map { g -> async { state.positionTotalReturn(g.first) } }.awaitAll() }
                val mit = gruppen.indices.filter { i -> reihen[i].count { it.t >= seit } >= 120 }
                withContext(Dispatchers.Default) { PortfolioTools.holdingsVolatility(mit.map { gruppen[it].second }, mit.map { reihen[it] }, seit) }
            } else {
                val parts = state.portfolioParts(Range.MAX)
                var werte = parts?.raw?.candles?.map { it.t to it.close }.orEmpty()
                if (valuation.positions.isNotEmpty() && (werte.lastOrNull()?.first ?: 0L) < jetzt - 60_000L) werte = werte + (jetzt to valuation.securities)
                val mk = takeoverPrices(state, account.transactions)
                withContext(Dispatchers.Default) {
                    // The portfolio's volatility counts only from 20 days of history; before that the slider applies (after 40 minutes
                    // of portfolio 3,9 % was shown there, and the slider had no effect)
                    app.tryfolio.engine.Performanceanalyse.calculate(werte, account.transactions, account.cash, seit, jetzt, marktkurs = mk)
                        ?.takeIf { app.tryfolio.engine.Runde9bLogik.hasEnoughDays(it.von, it.bis) && it.risikoZahlenSichtbar }?.volatilitaet
                }
            }?.takeIf { it > 0.0 && it.isFinite() }?.times(100.0)?.coerceIn(1.0, 80.0)
        }.getOrNull()
    }
    var varEs by remember { mutableStateOf<PortfolioTools.VarEs?>(null) }
    LaunchedEffect(startKey, retEff, volEff, depotVol) {
        varEs = withContext(Dispatchers.Default) {
            PortfolioTools.varEs(startKey * 100.0, retEff, depotVol ?: volEff, 1, check = { ensureActive() })
        }
    }
    varEs?.let { v ->
        SectionHeader(S.ptVarTitle)
        val basis = startKey * 100.0
        // One value per row (euros), the range as a bar below
        InfoValueRow(
            S.ptVar(Fmt.pct(95.0, 0)), maskedSignedEuro(-v.varAnteil * basis),
            S.ptVar(Fmt.pct(95.0, 0)), S.ptVarHint, LocalSignal.current.down,
        )
        ChangeBar(S.dp("wl.prozentStart"), -v.varAnteil, signedPct(-v.varAnteil * 100.0), LocalSignal.current.down, full = 0.6)
        InfoValueRow(
            S.ptEs(Fmt.pct(95.0, 0)), maskedSignedEuro(-v.esAnteil * basis),
            S.ptEs(Fmt.pct(95.0, 0)), S.ptEsHint, LocalSignal.current.down,
        )
        ChangeBar(S.dp("wl.prozentStart"), -v.esAnteil, signedPct(-v.esAnteil * 100.0), LocalSignal.current.down, full = 0.6)
        KeyValueRow(S.ptMedian, maskedSignedEuro(v.medianAnteil * basis), valueColor = LocalSignal.current.forChange(v.medianAnteil))
        val dv = depotVol
        NoteInfo(
            if (fremd != null && dv != null) S.ptVarNoteHoldings(v.paths, Fmt.pct(dv, 0)) else S.ptVarNote(v.paths, dv?.let { Fmt.pct(it, 0) }),
            kurz = infoNoteText("annahmen"),
        )
    }
    if (basis != null) SourcesAppendix(listOf(histSource()))
}

// Year of a time in ms as text (period of the own history)
private fun yearOfMonthIndex(ms: Long): String = app.tryfolio.engine.PortfolioBacktest.dateOf(ms.floorDiv(app.tryfolio.engine.PortfolioBacktest.TAG)).first.toString()

// Crash test

internal const val REFERENCE = "^GSPC"

// Daily and weekly series per underlying and for the S&P 500, plus the betas.
internal class CrashData(
    val refDaily: List<Candle>,
    val refLong: List<Candle>,
    val daily: Map<String, List<Candle>>,
    val long: Map<String, List<Candle>>,
    val beta: Map<String, Double>,
    // [0912] Sector ETF as a substitute per security that was not yet listed in a crisis (series are in daily and long)
    val etf: Map<String, String> = emptyMap(),
)

// Benchmark in the crash test: the S&P 500 as total return (Total Return Index), without its series the price index
internal const val REFERENCE_TR = "^SP500TR"

// Prices for the crash test and its widget card: the securities as total return (dividends reinvested), plus the S&P 500 as
// Total Return Index. The beta of the securities is computed against the same series. Earlier and current history per security are read
// separately, only the comparison is stitched together (PortfolioTools.zusammengesetzt), so both parts come from the same index.
internal suspend fun loadCrashData(state: AppState, symbols: List<String>, jetzt: Long = System.currentTimeMillis()): CrashData = coroutineScope {
    val d = symbols.map { s -> s to async { state.positionTotalReturn(s) } }
    val l = symbols.map { s -> s to async { state.positionTotalReturnHistory(s) } }
    val tr = state.dailyCloses(REFERENCE_TR).takeIf { it.size >= 2 }
    val refDaily = tr ?: state.dailyCloses(REFERENCE)
    val refLong = (if (tr != null) state.longHistory(REFERENCE_TR) else emptyList()).ifEmpty { state.longHistory(REFERENCE) }
    val daily0 = d.associate { (s, a) -> s to a.await() }
    val long0 = l.associate { (s, a) -> s to a.await() }
    val since = jetzt - 3L * 365L * DAY_MS
    val beta = symbols.mapNotNull { s -> PortfolioTools.beta(daily0[s].orEmpty(), refDaily, since)?.let { s to it } }.toMap()
    // [0912] Securities that were not yet listed in a crisis get the sector ETF of their sector as a substitute
    val etfJe = symbols.filter { Symbols.typeOf(it) == AssetType.STOCK && KrisenErsatz.hasHistoryGap(it, daily0, long0) }
        .map { s -> s to async { etfForSector(state, s) } }.mapNotNull { (s, a) -> a.await()?.let { s to it } }.toMap()
    val neu = etfJe.values.distinct().filter { it !in daily0 }
    val nd = neu.map { p -> p to async { state.positionTotalReturn(p) } }
    val nl = neu.map { p -> p to async { state.positionTotalReturnHistory(p) } }
    val daily = daily0 + nd.associate { (p, a) -> p to a.await() }
    val long = long0 + nl.associate { (p, a) -> p to a.await() }
    CrashData(refDaily, refLong, daily, long, beta, etfJe)
}

// Sector ETF for a security's sector: profile (Yahoo), otherwise the sector from the catalog; null without an assignment
private suspend fun etfForSector(state: AppState, symbol: String): String? {
    val sektor = runCatching { state.profileFor(symbol)?.sector }.getOrNull()?.takeIf { it.isNotBlank() } ?: Symbols.find(symbol)?.sector
    return KrisenErsatz.sectorEtfFor(sektor)
}

internal fun defaultBeta(symbol: String): Double = when (Symbols.typeOf(symbol)) {
    AssetType.CRYPTO -> 1.5
    AssetType.COMMODITY -> 0.3
    AssetType.BOND -> 0.1
    else -> 1.0
}

// Real if there are prices, otherwise estimated via beta.
// [0912] With a substitute via the sector if the security was not yet listed then; true means: not its own price
internal fun moveIn(symbol: String, crash: PortfolioTools.Crash, data: CrashData, refMove: Double): Pair<Double, Boolean> =
    moveInArt(symbol, crash, data, refMove).let { it.bewegung to (it.art != KrisenErsatz.Art.EIGEN) }

internal fun moveInArt(symbol: String, crash: PortfolioTools.Crash, data: CrashData, refMove: Double): KrisenErsatz.Bewegung =
    KrisenErsatz.reviewMove(symbol, crash, data.daily, data.long, data.etf[symbol], refMove, data.beta[symbol] ?: defaultBeta(symbol))

// Value of a position when its underlying changes by move. Derivatives are revalued.
internal fun shocked(state: AppState, vp: ValuedPosition, move: Double, now: Long): Double {
    val d = vp.position.derivative ?: return vp.value * (1.0 + move)
    if (d.isKnockedOut) return vp.value
    val q = state.quotes.value[vp.position.symbol] ?: return (vp.value * (1.0 + move)).coerceAtLeast(0.0)
    val price = Pricing.price(d, q.price * (1.0 + move), now, q.fx, state.riskFree)
    return if (price.isFinite()) vp.qty * price else vp.value
}

// Crash test with a choice between the real portfolio and an own test portfolio. For foreign portfolios there is no choice.
@Composable
private fun CrashTool(state: AppState, onOpen: (String) -> Unit) {
    if (LocalFremdesDepot.current != null) { CrashCalculation(state, onOpen); return }
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val eigenes by state.valuation.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var test by rememberSaveable { mutableStateOf(false) }
    ToolChoice(null, listOf(S.ptCrashMein to false, S.ptCrashTest to true), test) { test = it }
    if (!test) { CrashCalculation(state, onOpen); return }
    val eintraege = remember(settings.crashTestdepot) { Testdepot.loadFrom(settings.crashTestdepot) }
    val aendern: (List<Testdepot.Eintrag>) -> Unit = { neu ->
        scope.launch { state.settings.update { it.copy(crashTestdepot = Testdepot.persist(neu)) } }
    }
    TestPortfolioEditor(state, eintraege, eigenes.positions, aendern)
    if (eintraege.isEmpty()) { ToolNote(S.ptTestLeer); return }
    val bewertung = Testdepot.valuationOf(eintraege)
    val fremd = FremdesDepot(S.ptCrashTest, bewertung, Account(positions = bewertung.positions.map { it.position }), heim = app.tryfolio.engine.Regionen.homeCurrency())
    CompositionLocalProvider(LocalFremdesDepot provides fremd) { CrashCalculation(state, onOpen, S.ptCrashTest) }
}

@Composable
private fun CrashCalculation(state: AppState, onOpen: (String) -> Unit, titel: String = S.ptYourDepot) {
    val valuation = portfolioValuation(state)
    val signal = LocalSignal.current
    val items = valuation.positions.filter { it.value > 0 }
    if (items.isEmpty()) { ToolNote(S.ptNoPositions); return }
    val symbols = remember(items.map { it.position.symbol }.distinct().sorted().joinToString("|")) { items.map { it.position.symbol }.distinct() }
    var data by remember { mutableStateOf<CrashData?>(null) }
    var versuch by remember { mutableIntStateOf(0) }
    LaunchedEffect(symbols, versuch) {
        data = null
        data = loadCrashData(state, symbols)
    }
    val cd = data ?: run { ToolNote(S.toolLoading); return }
    val now = System.currentTimeMillis()
    val total = items.sumOf { it.value }
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    // [0.75] Without S&P 500 prices the crises are missing; without a connection this is shown, with a button to retry
    if (cd.refDaily.isEmpty() && cd.refLong.isEmpty() && state.market.isOffline()) { EmptyHint(S.ohneVerbindung, S.erneutVersuchen to { versuch++ }); return }
    // Recovery via the early series and the daily series together, so that it also counts after the end of the early series
    val refGesamt = remember(cd) { PortfolioTools.splicedCandles(cd.refLong, cd.refDaily) }
    for (crash in PortfolioTools.CRASHES.asReversed()) {
        val refMove = PortfolioTools.windowReturn(cd.refDaily, crash.from, crash.to) ?: PortfolioTools.windowReturn(cd.refLong, crash.from, crash.to) ?: continue
        var after = 0.0
        var estimated = 0
        var nBranche = 0
        val jePosition = ArrayList<Triple<ValuedPosition, Double, KrisenErsatz.Bewegung>>()
        var worst: Pair<ValuedPosition, Double>? = null
        for (vp in items) {
            val bw = moveInArt(vp.position.symbol, crash, cd, refMove)
            val move = bw.bewegung
            if (bw.art != KrisenErsatz.Art.EIGEN) estimated++
            if (bw.art == KrisenErsatz.Art.BRANCHE) nBranche++
            val v = shocked(state, vp, move, now)
            after += v
            val change = if (vp.value > 0) v / vp.value - 1.0 else 0.0
            jePosition += Triple(vp, change, bw)
            if (worst == null || change < worst.second) worst = vp to change
        }
        val depotMove = if (total > 0) after / total - 1.0 else 0.0
        Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
            var schaetzInfo by remember(crash.key) { mutableStateOf(false) }
            // Tapping the heading explains how many securities are estimated
            Row(
                Modifier.fillMaxWidth().then(if (estimated > 0) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { schaetzInfo = true } else Modifier).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.ptCrashName(crash.key), style = MaterialTheme.typography.titleMedium)
            }
            if (schaetzInfo) MarketInfoSheet(S.ptCrashName(crash.key), app.tryfolio.i18n.Krisen0912Texte.fallbackInfo(nBranche, estimated - nBranche, items.size)) { schaetzInfo = false }
            Text(S.ptFromTo(Fmt.date(crash.from), Fmt.date(crash.to)), style = MaterialTheme.typography.bodySmall, color = grey,
                modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(6.dp))
            ChangeBar(titel, depotMove, signedPct(depotMove * 100), signal.forChange(depotMove))
            ChangeBar(S.ptReference, refMove, signedPct(refMove * 100), grey)
            KeyValueRow(S.ptCrashVerlust, maskedSignedMoney(after - total), valueColor = signal.forChange(after - total))
            worst?.takeIf { items.size > 1 }?.let { (vp, ch) ->
                NamesValueRow(S.ptCrashAmStaerksten, if (vp.position.isDerivative) listOf(vp.position.name) + positionCandidates(vp.position.symbol, vp.position.name) else positionCandidates(vp.position.symbol, vp.position.name), signedPct(ch * 100), wertFarbe = signal.forChange(ch))
            }
            val rec = PortfolioTools.recoveryDays(refGesamt, crash.from, crash.to)
            KeyValueRow(S.ptCrashErholung, rec?.let { S.ptDurationShort(it) } ?: S.ptCrashErholungOffen)
            // [0912] Per position in this crisis; substitute via the sector and estimates are shown on the row
            if (items.size > 1) {
                val kt = app.tryfolio.i18n.Krisen0912Texte
                var jeAuf by remember(crash.key) { mutableStateOf(false) }
                ListArrow(jeAuf, label = kt.t("je.positionN", items.size.toString())) { jeAuf = !jeAuf }
                if (jeAuf) jePosition.sortedBy { it.second }.forEachIndexed { zeile, (vp, ch, bw) ->
                    if (zeile > 0) SeparatorLine()
                    val hint = when (bw.art) {
                        KrisenErsatz.Art.EIGEN -> null
                        KrisenErsatz.Art.BRANCHE -> kt.t("art.branche", bw.ersatz.orEmpty())
                        KrisenErsatz.Art.BETA -> kt.t("art.beta", Fmt.num((cd.beta[vp.position.symbol] ?: defaultBeta(vp.position.symbol)).coerceIn(0.0, 3.0), 2))
                    }
                    NameRow(vp.position.name, signedPct(ch * 100), hint = hint, valueColor = signal.forChange(ch), onClick = { onOpen(vp.position.symbol) })
                }
            }
        }
    }

    // Own scenario: the S&P 500 falls by x %, each security follows with its beta
    SectionHeader(S.ptCustomScenario)
    var drop by rememberSaveable { mutableFloatStateOf(20f) }
    SliderRow(S.ptMarketFalls, Fmt.pct(drop.toDouble(), 0), drop, 0f..60f, 5f) { drop = it }
    val lines = items.map { vp ->
        val b = (cd.beta[vp.position.symbol] ?: defaultBeta(vp.position.symbol)).coerceIn(0.0, 3.0)
        val move = exp(b * ln(1.0 - drop / 100.0)) - 1.0
        Triple(vp, b, shocked(state, vp, move, now))
    }
    val after = lines.sumOf { it.third }
    val move = if (total > 0) after / total - 1.0 else 0.0
    ChangeBar(S.ptEstimatedDepot, move, signedPct(move * 100), signal.forChange(move), full = 0.6)
    // The same word as in the crises above, not „Unterschied“ (difference)
    KeyValueRow(S.ptCrashVerlust, maskedSignedMoney(after - total), valueColor = signal.forChange(move))
    // Sold options (negative value) are in no row: the sentence says so, as in rebalancing and What if
    val verkauftAnteil = valuation.positions.filter { it.value < 0 }.sumOf { abs(it.value) }.let { v -> val alle = valuation.positions.sumOf { abs(it.value) }; if (alle > 0) v / alle else 0.0 }
    if (verkauftAnteil > 0.0005) ToolNote(app.tryfolio.i18n.Runde9bTexte.t("crash.ohneOption", Fmt.pct(verkauftAnteil * 100, 0)))
    // [0.75] Securities without a measured beta (price series too short or no connection) follow a reference value; this is stated
    val crashSymbole = items.map { it.position.symbol }.distinct()
    val ohneBeta = crashSymbole.count { cd.beta[it] == null }
    if (ohneBeta > 0) ToolNote(S.ptBetaEstimate(ohneBeta, crashSymbole.size))
    var alleCrash by remember { mutableStateOf(false) }
    val crashSortiert = lines.sortedBy { it.third - it.first.value }
    (if (alleCrash) crashSortiert else crashSortiert.take(10)).forEachIndexed { zeile, (vp, b, v) ->
        val ch = if (vp.value > 0) v / vp.value - 1.0 else 0.0
        if (zeile > 0) SeparatorLine()
        NameRow(vp.position.name, signedPct(ch * 100), hint = "Beta ${Fmt.num(b, 2)}", valueColor = signal.forChange(ch),
            onClick = { onOpen(vp.position.symbol) })
    }
    if (crashSortiert.size > 10) ListArrow(alleCrash, label = if (alleCrash) S.less else "${S.more} (${crashSortiert.size - 10})") { alleCrash = !alleCrash }
    // [0.73] Home currency rises or falls: only the conversion of the positions in foreign currency
    ExpandableSection(CRASH_WAEHRUNG, S.ptFxTitel, S.ptFxInfo) { CurrencyShockContent(state, items, onOpen) }
    ExpandableExplanation(S.ptCrashInfo, Modifier.padding(top = 8.dp), titel = S.ptCrashInfoTitel)
    NoteInfo(S.ptCrashNote, kurz = infoNoteText("modell"))
}

// Key of the currency shock section in the crash test; „Was waere, wenn“ (what if) leads there for the dollar.
internal const val CRASH_WAEHRUNG = "crash-waehrung"

// Shock from „Was waere, wenn“ for the currency shock: rises (home currency) and percent; applied once
internal var waehrungWunsch by mutableStateOf<Pair<Boolean, Float>?>(null)

@Composable
private fun CurrencyShockContent(state: AppState, items: List<ValuedPosition>, onOpen: (String) -> Unit) {
    val signal = LocalSignal.current
    val quotes by state.quotes.collectAsStateWithLifecycle()
    // Home currency of the portfolio: for your own that of the selected country, for foreign portfolios their currency (as in the portfolio check)
    val heim = Waehrungsschock.code(LocalFremdesDepot.current?.heim ?: app.tryfolio.engine.Regionen.homeCurrency())
    var steigt by rememberSaveable { mutableStateOf(true) }
    var prozent by rememberSaveable { mutableFloatStateOf(10f) }
    LaunchedEffect(waehrungWunsch) { waehrungWunsch?.let { (s, p) -> steigt = s; prozent = p; waehrungWunsch = null } }
    val schluessel = items.joinToString("|") { it.position.symbol }
    // Countries of the ETFs from the shown portfolio (for a person from their holdings)
    val etf by produceState<Map<String, Map<String, Double>>?>(null, schluessel) {
        value = app.tryfolio.market.rethrowCancellation { state.etfCountries(items) }.getOrNull()?.first ?: emptyMap()
    }
    val name = S.currencyDisplayName(heim)
    ToolChoice(null, listOf(S.ptFxRises(name) to true, S.ptFxFalls(name) to false), steigt) { steigt = it }
    SliderRow(S.ptFxUm, Fmt.pct(prozent.toDouble(), 0), prozent, 5f..30f, 5f) { prozent = it }
    val verteilung = etf ?: run { ToolNote(S.toolLoading); return }
    val total = items.sumOf { it.value }
    val schock = (if (steigt) 1 else -1) * prozent / 100.0
    val verteilungen = items.map { vp ->
        val s = vp.position.symbol
        // A currency pair counts as foreign currency as in the portfolio check (the side that is not the home one)
        app.tryfolio.engine.Runde9bLogik.currencyDistribution(s, quotes[s]?.nativeCurrency?.takeIf { it.isNotBlank() } ?: Symbols.find(s)?.currency ?: "EUR", heim) { k -> verteilung[k] }
    }
    val e = Waehrungsschock.calculateIt(items.map { it.value }, verteilungen, heim, schock)
    if (e.fremdanteil < 0.0005) { ToolNote(S.ptFxNone(name)); return }
    val now = System.currentTimeMillis()
    val nachher = items.mapIndexed { i, vp -> shocked(state, vp, e.bewegung[i], now) }
    val move = if (total > 0) nachher.sum() / total - 1.0 else 0.0
    ChangeBar(S.ptEstimatedDepot, move, signedPct(move * 100), signal.forChange(move), full = 0.3)
    KeyValueRow(S.ptDifference, maskedSignedMoney(nachher.sum() - total), valueColor = signal.forChange(move))
    ShareBar(S.ptFxFremd, Fmt.pct(e.fremdanteil * 100, 0), e.fremdanteil, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
    var alleFx by remember { mutableStateOf(false) }
    val fxSortiert = items.indices.sortedBy { nachher[it] - items[it].value }
    var fxZeile = 0
    (if (alleFx) fxSortiert else fxSortiert.take(10)).forEach { i ->
        val vp = items[i]
        val ch = if (vp.value > 0) nachher[i] / vp.value - 1.0 else 0.0
        if (abs(ch) < 0.00005) return@forEach
        if (fxZeile++ > 0) SeparatorLine()
        NameRow(vp.position.name, signedPct(ch * 100), hint = S.ptFxLine(Fmt.pct(Waehrungsschock.foreignShare(verteilungen[i], heim) * 100, 0)),
            valueColor = signal.forChange(ch), onClick = { onOpen(vp.position.symbol) })
    }
    if (fxSortiert.size > 10) ListArrow(alleFx, label = if (alleFx) S.less else "${S.more} (${fxSortiert.size - 10})") { alleFx = !alleFx }
}

// Dividend calendar

private fun monthLabel(ym: YearMonth): String =
    ym.format(DateTimeFormatter.ofPattern("MMM", app.tryfolio.i18n.I18n.locale)).replace(".", "").take(3)

@Composable
private fun DividendsTool(state: AppState, onOpen: (String) -> Unit) {
    val valuation = portfolioValuation(state)
    val account = portfolioAccount(state)
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val holdings = valuation.positions.filter {
        !it.position.isDerivative && Symbols.typeOf(it.position.symbol).let { t -> t == AssetType.STOCK || t == AssetType.ETF }
    }
    val received = account.transactions.filter { it.type == TxType.DIVIDEND }.sumOf { app.tryfolio.engine.VerkaufTagKurs.amountFor(it, it.amount) }
    // [0.81] If the portfolio has only securities without dividends (FX, crypto), "keine Positionen" (no positions) is not right
    if (holdings.isEmpty()) { ToolNote(if (valuation.positions.any { !it.position.isDerivative }) app.tryfolio.i18n.Runde4Texte.t("dv.keineZahler") else S.ptNoPositions); return }
    val key = holdings.joinToString("|") { "${it.key}:${it.qty}" }
    var expected by remember { mutableStateOf<List<PortfolioTools.ExpectedDividend>?>(null) }
    var divVersuch by remember { mutableIntStateOf(0) }
    // Network back: fetch the expectation again
    val divNetz by state.market.netzZaehler.collectAsStateWithLifecycle()
    LaunchedEffect(key, divVersuch, divNetz) {
        expected = null
        val now = System.currentTimeMillis()
        val sources = coroutineScope {
            holdings.map { vp -> async { dividendSource(state, vp.key, vp.position.name, vp.position.symbol, vp.qty) } }.awaitAll()
        }
        expected = PortfolioTools.expectedDividends(sources, now)
    }
    val list = expected ?: run { ToolNote(S.toolLoading); return }
    val gross = list.sumOf { it.amount }
    // Without a network no statement "keine Dividenden" (no dividends): hint with retry
    if (gross < 0.01 && state.market.isOffline()) { EmptyHint(S.ohneVerbindung, S.erneutVersuchen to { divVersuch++ }); return }
    if (gross < 0.01) {
        ToolNote(S.ptDivNone)
        if (received > 0) KeyValueRow(S.ptDivReceived, maskedEuro(received))
        NoteInfo(dividendTaxNote())
        return
    }
    // Status of the current tax year (in January last year's allowance no longer counts); ETF income after
    // partial exemption, loss pot of other income offset.
    // [0.75] A foreign portfolio (person in the USA) pays no German tax and does not have the saver's allowance of
    // your own account: gross there, labeled as such.
    // [0.78] Pay date and after-tax amount per payment as in the trade calendar (Dividendenerwartung)
    val fremd = LocalFremdesDepot.current != null
    val zahlungenAlle = remember(list, fremd, account.tax, settings.allowance) {
        if (fremd) app.tryfolio.engine.Dividendenerwartung.expectedPayments(list, null)
        else app.tryfolio.engine.Dividendenerwartung.forAccount(list, account.tax, settings.allowance, System.currentTimeMillis())
    }
    // [7b] Sum, monthly bars, list and yield count the same payments: those of the twelve months shown
    // (a payment after the twelfth month used to be in the sum but in no bar)
    val zone = ZoneId.systemDefault()
    val first = YearMonth.now()
    val months = (0 until 12).map { first.plusMonths(it.toLong()) }
    val zahlungen = zahlungenAlle.filter { YearMonth.from(Instant.ofEpochMilli(it.zahltag).atZone(zone)) in months }
    val net = zahlungen.sumOf { it.netto }
    val brutto12 = zahlungen.sumOf { it.brutto }
    Headline(S.ptDivExpected, maskedEuro(net), if (fremd) S.ptDivBrutto else S.dp("div.vorSteuern", listOf(maskedEuro(brutto12))))
    // Reinvestment applies only to your own practice portfolio (since 5.92)
    if (LocalFremdesDepot.current == null && isReinvestmentPossible(state)) {
        val scope = rememberCoroutineScope()
        ToggleRow(S.wlGlobal, settings.divWiederanlage, S.wlGlobalHinweis) { v -> scope.launch { state.settings.update { it.copy(divWiederanlage = v) } } }
    }
    val sums = months.map { ym -> zahlungen.filter { YearMonth.from(Instant.ofEpochMilli(it.zahltag).atZone(zone)) == ym }.sumOf { it.netto } }
    // A tap on a month shows only its payments below
    var monat by rememberSaveable { mutableStateOf<Int?>(null) }
    DividendMonths(sums, months.map { monthLabel(it) }, signal.up, Modifier.fillMaxWidth().padding(horizontal = 20.dp), gewaehlt = monat, onWahl = { monat = it })
    KeyValueRow(if (fremd) S.ptDivPerMonthBrutto else S.ptDivPerMonth, maskedEuro(net / 12.0))
    // The yields use the amounts before tax, the sum at the top is after tax: the row says so
    val vorSteuern = if (fremd) null else app.tryfolio.i18n.Runde9bTexte.t("div.rendite.vor")
    if (valuation.securities > 0) KeyValueRow(S.ptDivYield, Fmt.pct(brutto12 / valuation.securities * 100.0), hint = vorSteuern)
    val invested = valuation.positions.filter { !it.position.isDerivative }.sumOf { it.invested }
    if (invested > 0) KeyValueRow(S.ptDivYieldOnCost, Fmt.pct(brutto12 / invested * 100.0), hint = vorSteuern)
    DividendSnowballRow(state, holdings, zahlungen, net, brutto12, invested, !fremd && settings.divWiederanlage)
    if (received > 0) KeyValueRow(S.ptDivReceived, maskedEuro(received))

    SectionHeader(if (monat != null) app.tryfolio.i18n.Runde9bTexte.t("div.imMonat", monthLabel(months[monat!!.coerceIn(0, 11)])) else S.ptDivNext)
    var alleZahlungen by remember { mutableStateOf(false) }
    val imMonat = monat?.let { m -> zahlungen.filter { YearMonth.from(Instant.ofEpochMilli(it.zahltag).atZone(zone)) == months[m.coerceIn(0, 11)] } } ?: zahlungen
    (if (alleZahlungen || monat != null) imMonat else imMonat.take(6)).forEachIndexed { zeile, e ->
        if (zeile > 0) SeparatorLine()
        NameRow(e.name, maskedEuro(e.netto), hint = Fmt.dayMonth(e.zahltag))
    }
    if (monat == null && zahlungen.size > 6) ListArrow(alleZahlungen, label = if (alleZahlungen) S.less else "${S.more} (${zahlungen.size - 6})") { alleZahlungen = !alleZahlungen }

    SectionHeader(S.ptDivTop)
    val byKey = zahlungen.groupBy { it.key }.map { (k, v) -> Triple(k, v.first().name, v) }.sortedByDescending { t -> t.third.sumOf { it.netto } }
    byKey.forEach { (k, n, v) ->
        val sum = v.sumOf { it.netto }
        val symbol = holdings.firstOrNull { it.key == k }?.position?.symbol ?: k
        ShareBar(n, maskedEuro(sum), if (net > 0) sum / net else 0.0, positionColor(k), onClick = { onOpen(symbol) }, zusatz = S.ptDivTimes(v.size))
    }
    // Dividend dates of all securities are listed with the market movements
    if (!fremd) NavRow(S.nkDivTitel, S.dp("div.termineUnter")) { onOpen(SEITEN_PRAEFIX + "discover/dividends") }
    NoteInfo(if (fremd) S.ptDivNoteBrutto else dividendTaxNote(), kurz = infoNoteText("annahmen"))
}

// [0.88] Dividends in 5, 10 and 20 years: projection of the expected annual dividend per security with its dividend growth
// (assumptions and capping are in the tap text), with and without reinvestment; the switch setting determines the order.
@Composable
private fun DividendSnowballRow(
    state: AppState, holdings: List<ValuedPosition>, zahlungen: List<app.tryfolio.engine.Dividendenerwartung.Zahlung>,
    net: Double, brutto12: Double, invested: Double, wiederanlage: Boolean,
) {
    val z = app.tryfolio.i18n.Zusatz0912Texte
    var offen by rememberSaveable { mutableStateOf(false) }
    var jahre by rememberSaveable { mutableIntStateOf(10) }
    ExpandRow(z.t("sb.titel"), z.t("sb.unter"), offen) { offen = !offen }
    if (!offen) return
    val schluessel = holdings.joinToString("|") { it.key }
    var daten by remember(schluessel) { mutableStateOf<List<app.tryfolio.engine.DividendenSchneeball.Wert>?>(null) }
    LaunchedEffect(schluessel, offen) {
        if (daten != null) return@LaunchedEffect
        daten = coroutineScope {
            holdings.mapNotNull { vp ->
                val d0 = zahlungen.filter { it.key == vp.key }.sumOf { it.brutto }
                if (d0 <= 0.0) null else async {
                    val sym = vp.position.symbol
                    val ev = app.tryfolio.market.rethrowCancellation { state.dividendPastPayments(sym) }.getOrNull().orEmpty()
                    val p = app.tryfolio.market.rethrowCancellation { state.profileFor(sym) }.getOrNull()
                    val w = app.tryfolio.engine.DividendenUeberblick.valuesOf(ev, p?.dividendYield ?: 0.0, p?.payoutRatio ?: 0.0, 0L, 0L, vp.price)
                    app.tryfolio.engine.DividendenSchneeball.Wert(
                        d0, vp.value, w?.wachstum5 ?: w?.wachstum, w?.quote ?: p?.payoutRatio?.takeIf { it > 0.0 },
                        p?.earningsGrowth?.takeIf { it != 0.0 },
                    )
                }
            }.awaitAll()
        }
    }
    val liste = daten
    if (liste == null) { ToolNote(S.toolLoading); return }
    val anteil = if (brutto12 > 0.0) (net / brutto12).coerceIn(0.0, 1.0) else 1.0
    val ergebnis = remember(liste, anteil) { app.tryfolio.engine.DividendenSchneeball.calculateIt(liste, listOf(5, 10, 20), anteil) }
    if (ergebnis == null) { ToolNote(S.ptDivNone); return }
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(5, 10, 20).forEach { n -> Chip(z.t("sb.jahre", n.toString()), jahre == n) { jahre = n } }
    }
    val punkt = ergebnis.punkte.first { it.jahre == jahre }
    val info = z.t("sb.info") + if (ergebnis.begrenzt > 0) "\n" + z.t("sb.begrenzt", ergebnis.begrenzt.toString(), ergebnis.werte.toString()) else ""
    val zeilen = listOf("sb.mit" to punkt.mitWiederanlage, "sb.ohne" to punkt.ohneWiederanlage).let { if (wiederanlage) it else it.reversed() }
    zeilen.forEach { (schl, wert) ->
        InfoValueRow(z.t(schl), maskedEuro(wert, 0), z.t("sb.info.titel"), info)
        app.tryfolio.engine.DividendenSchneeball.yieldOnCost(wert, invested)?.let { KeyValueRow(S.ptDivYieldOnCost, Fmt.pct(it)) }
    }
}

// Diversification

@Composable
private fun DiversificationTool(state: AppState, onOpen: (String) -> Unit, onUmschichten: () -> Unit = {}) {
    val catalog = remember { Catalog.get() }
    val valuation = portfolioValuation(state)
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val items = valuation.positions.filter { it.value > 0 }
    if (items.isEmpty()) { ToolNote(S.ptNoPositions); return }
    // [0.85] Toggle between portfolio diversification and true overall look-through (X-Ray with full ETF holdings)
    var xrayAktiv by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(label = S.ptTitle(PortfolioTool.DIVERSIFICATION.name), active = !xrayAktiv) { xrayAktiv = false }
        Chip(label = app.tryfolio.i18n.Ausbau085Texte.t("xray.titel"), active = xrayAktiv) { xrayAktiv = true }
    }
    if (xrayAktiv) {
        PortfolioLookThroughView(state = state, onOpen = onOpen)
        return
    }
    val total = items.sumOf { it.value }
    val c = PortfolioTools.concentration(items.map { it.value }) ?: return
    val largest = items.maxBy { it.value }
    Spacer(Modifier.height(8.dp))
    NamesValueRow(S.largestPosition, positionCandidates(largest.position.symbol, largest.position.name), Fmt.pct(c.largest * 100.0, 1))
    // Share of the largest positions as bars
    if (items.size > 3) ShareBar(S.ptTop3, Fmt.pct(c.top3 * 100.0, 1), c.top3, AnteilsFarben.sequenceOf(0))
    KeyValueRow(S.ptEffective, S.ptEffectiveValue(Fmt.num(c.effective, 1)))
    // [0.72] Concentration risk: share of the ten largest positions and Herfindahl index
    if (items.size > 10) ShareBar(S.ptTop10, Fmt.pct(c.top10 * 100.0, 1), c.top10, AnteilsFarben.sequenceOf(0))
    InfoValueRow(S.ptHhi, Fmt.num(c.hhi, 0), S.ptHhi, S.ptHhiHint, AnteilsFarben.herfindahlColor(c.hhi))

    fun industryOf(vp: ValuedPosition): String = industryOfPosition(vp)

    // Shares per group as bars; after the first groups comes „Andere“ (other), the arrow expands the whole list
    @Composable
    fun groups(title: String, label: (ValuedPosition) -> String, color: Color, limit: Int = 8) {
        SectionHeader(title)
        var alle by remember(title) { mutableStateOf(false) }
        val g = items.groupBy(label).map { (k, v) -> k to v.sumOf { it.value } }.sortedByDescending { it.second }
        val gekuerzt = g.size > limit + 1
        val shown = if (gekuerzt && !alle) g.take(limit) + (S.ptOthers to g.drop(limit).sumOf { it.second }) else g
        shown.forEachIndexed { i, (k, v) -> ShareBar(k, Fmt.pct(v / total * 100.0, 1), v / total, if (k == S.ptOthers && !alle) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f) else AnteilsFarben.sequenceOf(i)) }
        if (gekuerzt) ListArrow(alle, label = if (alle) S.less else "${S.more} (${g.size - limit})") { alle = !alle }
    }

    // Regions as in the „Mein Depot“ (my portfolio) globe (0.78): stocks by country of activity including own country choice, ETFs by the
    // countries of their index. Shares of the assigned part of the portfolio.
    val fremdesDepot = LocalFremdesDepot.current != null
    val laenderSchluessel = items.sortedByDescending { it.value }.joinToString("|") { "${it.position.symbol}:${it.value.toLong()}" }
    var laender by remember { mutableStateOf<LaenderBilanz?>(null) }
    val herkunftWahl = state.account.collectAsStateWithLifecycle().value.herkunftWahl
    LaunchedEffect(laenderSchluessel, herkunftWahl) {
        laender = null
        val herkunft = app.tryfolio.market.rethrowCancellation { state.portfolioOrigin(items) }.getOrNull() ?: emptyMap()
        val etf = app.tryfolio.market.rethrowCancellation { state.etfCountries(items) }.getOrNull()
        val imf = app.tryfolio.market.rethrowCancellation { state.imfData() }.getOrNull()
        val karte = app.tryfolio.market.rethrowCancellation { state.globeMap() }.getOrNull()
        laender = withContext(Dispatchers.Default) {
            val sitz = catalogCountries(catalog)
            val anteile = app.tryfolio.engine.DepotStreuung.sharesOf(
                items.map { Triple(it.position.symbol, it.value, etf?.first?.containsKey(it.position.symbol) == true || Symbols.typeOf(it.position.symbol) == AssetType.ETF) },
                { s -> herkunft[s]?.land ?: sitz[s] },
                if (etf != null) { s -> etf.first[s] } else null,
            )
            val bilanz = app.tryfolio.engine.DepotStreuung.balanceOf(anteile, etf?.second.orEmpty(), app.tryfolio.engine.Regionen.aktuell)
            val jahr = java.time.LocalDate.now().year
            val deutsch = app.tryfolio.i18n.I18n.locale.language == "de"
            // Share of world GDP in current dollars: GDP of the country divided by the sum of all countries of the IMF dataset
            val bipAnteil = imf?.let { app.tryfolio.engine.DepotStreuung.gdpShares(it, jahr) }.orEmpty()
            // Portfolio share and GDP share per country; a2 from the diversification, a3 for the IMF series. Countries without an IMF value
            // are collected in the remainder row.
            var ohneBip = 0.0
            val zeilen = anteile.nachLand.entries.mapNotNull { (a2, anteil) ->
                val land = karte?.landByA2(a2)
                val bip = land?.let { bipAnteil[it.a3] }
                if (land == null || bip == null) { ohneBip += anteil; return@mapNotNull null }
                LandZeile(land.name(deutsch), anteil, bip)
            }.sortedByDescending { it.depot }
            LaenderBilanz(
                zeilen, anteile.unzuordenbar, ohneBip,
                bilanz?.regionen?.entries?.sortedByDescending { it.value }?.map { it.key to it.value }.orEmpty(),
            )
        }
    }
    val lb = laender
    SectionHeader(S.regions)
    if (lb == null) ToolNote(S.toolLoading)
    else if (lb.regionen.isEmpty()) ToolNote(S.toolNoData)
    else {
        lb.regionen.forEach { (r, a) -> ShareBar(S.globusBalanceRegion(r), Fmt.pct(a * 100.0, 1), a, AnteilsFarben.region(r)) }
        if (lb.ohneLand > 0.005) ToolNote(S.globusBalanceAssigned(Fmt.pct((1 - lb.ohneLand) * 100, 0)))
    }
    groups(S.industries, { industryOf(it) }, MaterialTheme.colorScheme.onSurface)
    // Currencies: funds with a country breakdown resolved by the currency of their countries, otherwise trading currency
    val depotSchluessel = items.joinToString("|") { "${it.position.symbol}:${it.value.toLong()}" }
    val etfVerteilung by produceState<Map<String, Map<String, Double>>?>(null, depotSchluessel) {
        value = app.tryfolio.market.rethrowCancellation { state.etfCountries(items) }.getOrNull()?.first
    }
    SectionHeader(S.ptCurrencies)
    val heimW = LocalFremdesDepot.current?.heim ?: app.tryfolio.engine.Regionen.homeCurrency()
    val waehrungen = remember(depotSchluessel, etfVerteilung, quotes, heimW) {
        app.tryfolio.engine.DepotStreuung.currencyShares(
            items.map { vp ->
                Triple(vp.position.symbol, vp.value, (quotes[vp.position.symbol]?.nativeCurrency?.takeIf { it.isNotBlank() } ?: Symbols.find(vp.position.symbol)?.currency ?: "EUR").let { app.tryfolio.engine.ExchangeRates.baseCurrencyOf(it) ?: "EUR" }
                    // A currency pair counts as the side outside the home currency, as in the foreign-currency rule of thumb
                    .let { h -> app.tryfolio.engine.DepotStreuung.itemCurrency(vp.position.symbol, h, heimW) })
            },
        ) { s -> etfVerteilung?.get(s) }.entries.sortedByDescending { it.value }
    }
    var alleWaehrungen by remember { mutableStateOf(false) }
    val wGekuerzt = waehrungen.size > 9
    val wGezeigt = if (wGekuerzt && !alleWaehrungen) waehrungen.take(8).map { it.key to it.value } + (S.ptOthers to waehrungen.drop(8).sumOf { it.value }) else waehrungen.map { it.key to it.value }
    wGezeigt.forEachIndexed { i, (k, v) -> ShareBar(k, Fmt.pct(v / total * 100.0, 1), v / total, if (k == S.ptOthers && !alleWaehrungen) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f) else AnteilsFarben.sequenceOf(i)) }
    if (wGekuerzt) ListArrow(alleWaehrungen, label = if (alleWaehrungen) S.less else "${S.more} (${waehrungen.size - 8})") { alleWaehrungen = !alleWaehrungen }

    // [0.72] Countries of the portfolio (with ETF view, like the globe) against the share of world GDP per IMF figures,
    // collapsed; the corresponding map is in the globe
    ExpandableSection("streuung-laender-bip", S.ptCountriesBip, S.ptCountriesBipNote) {
        if (lb == null) {
            ToolNote(S.toolLoading)
        } else if (lb.zeilen.isEmpty()) {
            ToolNote(S.toolNoData)
        } else {
            // Shares on a scale of 0 to 100 %, not relative to the largest country
            val skala = 1.0
            var alleLaender by remember { mutableStateOf(false) }
            (if (alleLaender) lb.zeilen else lb.zeilen.take(12)).forEach { z -> CountryVersusGdp(z, skala) }
            val weitere = lb.zeilen.drop(12).sumOf { it.depot }
            if (!alleLaender && weitere > 0.005) KeyValueRow(S.ptOthers, Fmt.pct(weitere * 100.0, 1))
            if (lb.zeilen.size > 12) ListArrow(alleLaender, label = if (alleLaender) S.less else "${S.more} (${lb.zeilen.size - 12})") { alleLaender = !alleLaender }
            if (lb.ohneBip > 0.005) KeyValueRow(S.ptOhneBip, Fmt.pct(lb.ohneBip * 100.0, 1))
            if (lb.ohneLand > 0.005) KeyValueRow(S.ptOhneLand, Fmt.pct(lb.ohneLand * 100.0, 1))
        }
    }
    if (!fremdesDepot) NavRow(S.dp("st.globus"), S.dp("st.globusUnter")) { onOpen(SEITEN_PRAEFIX + "globus/depot") }

    // Ongoing ETF costs from the same source and calculation as the rule of thumb in the portfolio check (0.78)
    val etfPosten = items.filter { !it.position.isDerivative && Symbols.typeOf(it.position.symbol) == AssetType.ETF }
    val etfSymbole = etfPosten.map { it.position.symbol }.distinct()
    val ter by produceState(emptyMap<String, Double>(), etfSymbole) { value = etfCosts(state, etfSymbole) }
    app.tryfolio.engine.DepotCheck.fundCosts(etfPosten.mapNotNull { vp -> ter[vp.position.symbol]?.let { vp.value to it } })?.let { f ->
        KeyValueRow(S.ptEtfCosts, Fmt.pct(f.ter, 2))
        KeyValueRow(S.dp("st.etfEuro"), maskedEuro(f.kosten, 0))
    }

    // Co-movement of the largest positions without derivatives
    val top = items.filter { !it.position.isDerivative }.sortedByDescending { it.value }.distinctBy { it.position.symbol }.take(8)
    if (top.size >= 2) {
        SectionHeader(S.ptCorrelation)
        var matrix by remember { mutableStateOf<Array<Array<Double?>>?>(null) }
        LaunchedEffect(top.joinToString("|") { it.position.symbol }) {
            matrix = null
            val series = coroutineScope { top.map { vp -> async { state.positionTotalReturn(vp.position.symbol) } }.awaitAll() }
            val since = System.currentTimeMillis() - 365L * DAY_MS
            matrix = withContext(Dispatchers.Default) {
                Array(top.size) { i -> Array(top.size) { j -> if (i == j) 1.0 else PortfolioTools.correlation(series[i], series[j], since) } }
            }
        }
        val mx = matrix
        if (mx == null) ToolNote(S.toolLoading) else {
            val labels = top.map { it.position.symbol.substringBefore('.').substringBefore('-').removePrefix("^") }
            CorrelationGrid(labels, { i, j -> mx[i][j] },
                Modifier.fillMaxWidth().height((22 + 40 * top.size).dp.coerceAtMost(380.dp)).padding(horizontal = 20.dp, vertical = 8.dp))
            LegendBar(
                listOf(
                    LegendeEintrag(app.tryfolio.i18n.DiagrammTexte.t("kor.gleich"), Kategorie.ocker),
                    LegendeEintrag(app.tryfolio.i18n.DiagrammTexte.t("kor.gegen"), Kategorie.blau),
                ),
            )
            val pairs = (0 until top.size).flatMap { i -> (i + 1 until top.size).mapNotNull { j -> mx[i][j] } }
            if (pairs.isNotEmpty()) KeyValueRow(S.ptAverage, Fmt.num(pairs.average(), 2))
            NoteInfo(S.ptCorrelationNote, kurz = infoNoteText("gleichlauf"))
        }
    }
    // [0.73] Return and volatility of the positions in the scatter plot
    ReturnRiskScatter(state, items)
    // Share of each position in the portfolio's volatility (since 5.91)
    RiskContributionPart(state, items, onUmschichten)
    NoteInfo(S.ptDiversificationNote)
}

// Sector of a position for diversification and diversifying.
private fun industryOfPosition(vp: ValuedPosition): String {
    val s = vp.position.symbol
    val type = Symbols.typeOf(s)
    return when {
        vp.position.isDerivative -> S.ptGroup("DERIVATIVES")
        type == AssetType.CRYPTO -> S.ptGroup("CRYPTO")
        type == AssetType.BOND -> S.ptGroup("BONDS")
        else -> Catalog.industryOf(s)?.let { S.industryName(it) }
            ?: Symbols.find(s)?.sector?.takeIf { it.isNotBlank() && type == AssetType.STOCK }?.let { S.sectorName(it) }
            ?: if (type == AssetType.ETF) S.ptGroup("ETFS") else S.ptGroup("OTHER")
    }
}

// Selection when diversifying in rebalancing.
private enum class DivArt { GLEICH, RISIKO, LAENDER, BRANCHEN, MAX5, MAX10, MAX20 }

private fun diversificationName(a: DivArt): String = when (a) {
    DivArt.GLEICH -> S.divGleich
    DivArt.RISIKO -> S.divRisiko
    DivArt.LAENDER -> S.divLaenderBip
    DivArt.BRANCHEN -> S.divBranchen
    DivArt.MAX5 -> S.divAtMost(5)
    DivArt.MAX10 -> S.divAtMost(10)
    DivArt.MAX20 -> S.divAtMost(20)
}

// Country breakdown per position key (alpha-2 to share) as in the diversification: stocks by origin or catalog,
// funds by their country breakdown.
private suspend fun diversificationCountries(state: AppState, items: List<ValuedPosition>): Map<String, Map<String, Double>> {
    val catalog = Catalog.get()
    val herkunft = app.tryfolio.market.rethrowCancellation { state.portfolioOrigin(items) }.getOrNull() ?: emptyMap()
    val etf = app.tryfolio.market.rethrowCancellation { state.etfCountries(items) }.getOrNull()
    return items.associate { vp ->
        val sym = vp.position.symbol
        val verteilung = etf?.first?.get(sym)
        vp.key to when {
            verteilung != null -> verteilung
            Symbols.typeOf(sym) == AssetType.ETF -> emptyMap()
            else -> (herkunft[sym]?.land ?: catalog.aktien.firstOrNull { it.s == sym }?.c?.takeIf { c -> c.isNotBlank() })
                ?.let { mapOf(it to 1.0) } ?: emptyMap()
        }
    }
}

// World GDP share per country (alpha-2) for the given countries; countries without an IMF value are missing.
private suspend fun diversificationGdp(state: AppState, laender: Set<String>): Map<String, Double> {
    val imf = app.tryfolio.market.rethrowCancellation { state.imfData() }.getOrNull() ?: return emptyMap()
    val karte = app.tryfolio.market.rethrowCancellation { state.globeMap() }.getOrNull() ?: return emptyMap()
    val anteil = app.tryfolio.engine.DepotStreuung.gdpShares(imf, java.time.LocalDate.now().year)
    return laender.mapNotNull { a2 -> karte.landByA2(a2)?.let { l -> anteil[l.a3]?.let { a2 to it } } }.toMap()
}

// Rebalancing

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RebalanceTool(state: AppState, onOpen: (String) -> Unit) {
    val valuation = portfolioValuation(state)
    val signal = LocalSignal.current
    val items = valuation.positions.filter { !it.position.isDerivative && it.value > 0 }.sortedByDescending { it.value }
    if (items.size < 2) { ToolNote(S.ptNeedTwo); return }
    DerivativesOmitted(valuation.positions)
    // [0.75] Target weights per position key, remembered for the set of positions: if only the
    // order by value changes (prices keep moving), the set weights stay.
    val keys = PortfolioTools.positionSetKey(items.map { it.key })
    val total = items.sumOf { it.value }
    // [0.76] Stored target weights and categories
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val gebundenesGuthaben = state.account.collectAsStateWithLifecycle().value.gebunden
    val kstand = remember(settings.kategorien) { Kategorien.readFrom(settings.kategorien) }
    val weightMap = remember(keys, kstand.positionsziele.isNotEmpty()) {
        mutableStateMapOf<String, Float>().apply {
            Kategorien.initialWeights(kstand, items.map { it.key to it.value }).forEach { (k, v) -> put(k, v.toFloat()) }
        }
    }
    val weights = items.map { weightMap[it.key] ?: 0f }
    // Targets count as set once they are stored or were changed here; before that they are at today's state
    var eigeneZiele by rememberSaveable { mutableStateOf(false) }
    val zieleGesetzt = eigeneZiele || kstand.positionsziele.isNotEmpty()
    // Apply the proposal with equal risk share from the diversification once
    LaunchedEffect(keys, risikoVorschlag) {
        val v = risikoVorschlag ?: return@LaunchedEffect
        items.forEach { vp -> v[vp.key]?.let { weightMap[vp.key] = (it * 100.0).toFloat() } }
        eigeneZiele = true
        risikoVorschlag = null
    }
    var sell by rememberSaveable { mutableStateOf(true) }
    // Selection in round numbers of the display currency; money is the euro equivalent
    var money by rememberSaveable { mutableDoubleStateOf(Fmt.eurosFromInput(1_000.0)) }
    var eigenerBetrag by rememberSaveable { mutableStateOf("") }
    // Cash and tax exist only in your own portfolio; a foreign one (person) has neither balance nor cost basis here
    val fremd = LocalFremdesDepot.current != null
    val cash = if (fremd) 0.0 else state.withdrawable()

    var jeKat by rememberSaveable { mutableStateOf(false) }
    ToolGrid(null, listOf(S.katJeWert to false, S.katJeKategorie to true), jeKat, spalten = 2) { jeKat = it }
    ToolGrid(null, listOf(S.ptModeRebalance to true, S.ptModeBuyOnly to false), sell, spalten = 2) { sell = it }
    // Threshold: rebalance only when a building block is further from the target (rebalancing threshold)
    var schwelle by rememberSaveable { mutableStateOf(false) }
    if (sell) ToolGrid(null, listOf(S.umJede to false, S.umAbSchwelle to true), schwelle, spalten = 2) { schwelle = it }
    val mitSchwelle = sell && schwelle
    if (!sell) {
        val options = listOf(500.0, 1_000.0, 2_500.0, 5_000.0, 10_000.0).map { Fmt.rounded(it, 0) to Fmt.eurosFromInput(it) } +
            // With reserved funds (sold option) „Frei“ (free) is shown: the balance on the home page is larger
            (if (cash >= 1.0) listOf(
                (if (!fremd && gebundenesGuthaben > 0.005) app.tryfolio.i18n.Runde9bTexte.t("cash.frei", maskedCompactEuro(cash)) else S.ptCash(maskedCompactEuro(cash))) to roundTo(cash, 0.01),
            ) else emptyList())
        ToolChoice(S.ptNewMoney, options, money) { eigenerBetrag = ""; money = it }
        // The freely typed amount only applies after 300 ms of rest: the rows below do not rebuild on every digit
        LaunchedEffect(eigenerBetrag) {
            val v = eigenerBetrag.toDoubleOrNull()?.takeIf { it > 0.0 } ?: return@LaunchedEffect
            kotlinx.coroutines.delay(300)
            money = Fmt.eurosFromInput(v)
        }
        // [0.88] Freely typed amount next to the fixed steps (in the display currency, whole amounts)
        OutlinedTextField(
            value = eigenerBetrag,
            onValueChange = { v -> eigenerBetrag = v.filter { it.isDigit() }.take(9) },
            singleLine = true, label = { Text(app.tryfolio.i18n.Zusatz0912Texte.t("um.betrag")) }, suffix = { Text(Fmt.eingabeSymbol) },
            visualTransformation = remember { TausenderTransformation(thousandsSeparator()) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp),
        )
    }
    if (jeKat) { RebalanceCategories(state, items, kstand, sell, if (sell) 0.0 else money, fremd, mitSchwelle, onOpen); return }
    val bausteine = if (mitSchwelle) Umschichtschwelle.sharesOf(items.map { it.value }, weights.map { it.toDouble() }) else emptyList()
    val rahmen = Umschichtschwelle.isWithinBand(bausteine)
    val noetig = Umschichtschwelle.isNeeded(bausteine)
    var blatt by remember { mutableStateOf<String?>(null) }
    if (zieleGesetzt && mitSchwelle) ThresholdSummary(noetig)
    val scope = rememberCoroutineScope()
    var divOffen by remember { mutableStateOf(false) }
    var divStatus by remember { mutableStateOf<String?>(null) }
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(S.ptEqualWeights, false) { divStatus = null; eigeneZiele = true; items.forEach { weightMap[it.key] = (100.0 / items.size).toFloat() } }
        Chip(S.ptCurrentWeights, false) { divStatus = null; eigeneZiele = true; items.forEach { vp -> weightMap[vp.key] = (vp.value / total * 100.0).toFloat() } }
        Chip(S.divTitel, false) { divOffen = true }
        Chip(S.ptSaveTargets, false) {
            divStatus = null
            eigeneZiele = true
            val ziele = items.associate { it.key to (weightMap[it.key] ?: 0f).toDouble() }
            scope.launch { state.settings.update { it.copy(kategorien = Kategorien.writeOut(Kategorien.saveTargets(Kategorien.readFrom(it.kategorien), ziele))) } }
            // Feedback on saving
            divStatus = app.tryfolio.i18n.Runde9bTexte.t("ziele.gespeichert")
        }
        if (kstand.positionsziele.isNotEmpty()) Chip(S.ptSavedTargets, false) {
            divStatus = null
            eigeneZiele = true
            Kategorien.initialWeights(kstand, items.map { it.key to it.value }).forEach { (k, v) -> weightMap[k] = v.toFloat() }
        }
        // Stored targets can be deleted
        if (kstand.positionsziele.isNotEmpty()) Chip(app.tryfolio.i18n.Runde9bTexte.t("ziele.loeschen"), false) {
            scope.launch { state.settings.update { it.copy(kategorien = Kategorien.writeOut(Kategorien.saveTargets(Kategorien.readFrom(it.kategorien), emptyMap()))) } }
            divStatus = app.tryfolio.i18n.Runde9bTexte.t("ziele.geloescht")
        }
    }
    divStatus?.let { ToolNote(it) }
    if (divOffen) AlertDialog(
        onDismissRequest = { divOffen = false },
        title = { Text(S.divTitel) },
        text = {
            Column {
                DivArt.entries.forEach { art ->
                    Text(
                        diversificationName(art), style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable {
                            divOffen = false
                            scope.launch {
                                divStatus = S.divLaedt
                                val werte = items.map { Diversifizieren.Wert(it.key, it.value, branche = industryOfPosition(it)) }
                                val ziel: Map<String, Double>? = when (art) {
                                    DivArt.GLEICH -> Diversifizieren.isSameAs(werte)
                                    DivArt.BRANCHEN -> Diversifizieren.sectorsOf(werte)
                                    DivArt.MAX5 -> Diversifizieren.cappedWeights(werte, 0.05)
                                    DivArt.MAX10 -> Diversifizieren.cappedWeights(werte, 0.10)
                                    DivArt.MAX20 -> Diversifizieren.cappedWeights(werte, 0.20)
                                    DivArt.RISIKO -> app.tryfolio.market.rethrowCancellation { riskParityWeights(state, items) }.getOrNull()
                                    DivArt.LAENDER -> {
                                        val land = diversificationCountries(state, items)
                                        val bip = diversificationGdp(state, land.values.flatMap { it.keys }.toSet())
                                        withContext(Dispatchers.Default) {
                                            Diversifizieren.countryGdpWeights(items.map { Diversifizieren.Wert(it.key, it.value, land[it.key].orEmpty()) }, bip)
                                        }
                                    }
                                }
                                if (ziel == null || ziel.isEmpty()) divStatus = S.divKeineDaten
                                else {
                                    items.forEach { weightMap[it.key] = ((ziel[it.key] ?: 0.0) * 100.0).toFloat() }
                                    eigeneZiele = true
                                    // One sentence says by which principle the targets were set
                                    divStatus = app.tryfolio.i18n.Runde9bTexte.t("div." + art.name)
                                }
                            }
                        }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { divOffen = false }) { Text(S.cancel) } },
    )
    val newMoney = if (sell) 0.0 else money
    val trades = PortfolioTools.rebalance(items.map { it.key to it.value }, weights.map { it.toDouble() }, newMoney, sell)
        .let { if (mitSchwelle) Umschichtschwelle.orders(it, noetig) else it }
    // When rebalancing, remainders below 0.1 % of the portfolio (at least 1 EUR) count as fitting: the weights date from
    // opening, the prices keep moving. When only buying, only the new money is distributed, there every euro counts.
    val klein = if (sell) max(1.0, total * 0.001) else 1.0
    val sumW = weights.sum().takeIf { it > 0f } ?: 1f
    SectionHeader(S.ptTargetWeights)
    items.forEachIndexed { i, vp ->
        val t = trades[i]
        val now = vp.value / total * 100.0
        val goal = weights[i] / sumW * 100.0
        // Within the threshold: muted, with a note
        val imRahmen = mitSchwelle && rahmen.getOrNull(i) == true
        val auftrag = abs(t.amount) >= klein
        // When only buying more, a security above its target is not sold: that is shown instead of "passt" (fits)
        val ueber = !sell && zieleGesetzt && !auftrag && t.value - t.target >= max(klein, total * 0.001)
        val gedaempft = MaterialTheme.colorScheme.onSurfaceVariant
        val (text, color) = when {
            // Without targets „kein Ziel“ (no target) is only below the bar, not again at the top right
            !zieleGesetzt -> "" to gedaempft
            t.amount >= klein -> S.ptBuyAmount(maskedEuro(t.amount, 0)) to if (imRahmen) gedaempft else signal.up
            t.amount <= -klein -> S.ptSellAmount(maskedEuro(-t.amount, 0)) to if (imRahmen) gedaempft else signal.down
            imRahmen -> S.umRahmen to gedaempft
            ueber -> app.tryfolio.i18n.Leistung0912Texte.t("um.uebergew") to signal.warn
            else -> S.ptOnTarget to gedaempft
        }
        if (i > 0) SeparatorLine()
        TargetRow(
            kopf = { m -> Column(m) {
                NameText(vp.position.name, style = MaterialTheme.typography.titleSmall)
                // If any building block is outside the threshold, the whole portfolio is rebalanced: the value within the band moves along
                if (zieleGesetzt && imRahmen && auftrag) Text(app.tryfolio.i18n.Runde9bTexte.t("um.rahmenMit"), style = MaterialTheme.typography.bodySmall, color = gedaempft)
                if (ueber) Text(app.tryfolio.i18n.Leistung0912Texte.t("um.uebergew.hint"), style = MaterialTheme.typography.bodySmall, color = gedaempft)
            } },
            logo = { InstrumentLogo(vp.position.symbol, vp.position.name, size = 32) },
            rechts = text, rechtsFarbe = color, ist = now, ziel = if (zieleGesetzt) goal else null,
            balkenFarbe = positionColor(vp.key), onClick = { blatt = vp.key },
        )
    }
    if (zieleGesetzt) {
        val summe = weights.sumOf { it.toDouble() }
        KeyValueRow(S.katSumme, Fmt.pct(summe, 1), valueColor = if (abs(summe - 100.0) < 0.15) signal.up else signal.warn)
    }
    blatt?.let { k ->
        val vp = items.first { it.key == k }
        val a = vp.value / total * 100.0
        TargetSheet(
            vp.position.name, a, if (zieleGesetzt) weights[items.indexOf(vp)] / sumW * 100.0 else null,
            onSet = { v ->
                val neu = Kategorien.distributeByDay(items.associate { it.key to (weightMap[it.key] ?: 0f) / sumW * 100.0 }, k, v)
                neu.forEach { (key, z) -> weightMap[key] = z.toFloat() }
                eigeneZiele = true
            },
            onDismiss = { blatt = null },
        )
    }
    if (zieleGesetzt) {
        RebalanceTotal(state, items, trades, klein, weights.map { it.toDouble() }, fremd, nurZukauf = !sell)
        BillOfMaterialsRebalance(items, trades, klein, onOpen)
    }
}

// Key line on the threshold: whether a building block is outside.
@Composable
private fun ThresholdSummary(noetig: Boolean) {
    val signal = LocalSignal.current
    Text(
        if (noetig) S.umNoetig else S.umAllesImRahmen, style = MaterialTheme.typography.titleMedium, color = if (noetig) signal.warn else signal.up,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 4.dp),
    )
}

// [0.76] Rebalancing by category: actual and target per category, orders per position, below that editing.
@Composable
private fun RebalanceCategories(state: AppState, items: List<ValuedPosition>, gespeichert: KategorienStand, sell: Boolean, neuesGeld: Double, fremd: Boolean, mitSchwelle: Boolean, onOpen: (String) -> Unit) {
    val signal = LocalSignal.current
    val scope = rememberCoroutineScope()
    val total = items.sumOf { it.value }
    // Without a stored state the starting proposal by asset class applies and is stored on first opening.
    val vorschlag = remember(items.map { it.key }) { Kategorien.suggestionFor(items.map { Kategorien.Wert(it.key, it.value, S.assetClass(classOf(it))) }) }
    val stand = if (gespeichert.vorgeschlagen) gespeichert else vorschlag
    LaunchedEffect(gespeichert.vorgeschlagen) {
        if (!gespeichert.vorgeschlagen) state.settings.update { s ->
            val alt = Kategorien.readFrom(s.kategorien)
            if (alt.vorgeschlagen) s else s.copy(kategorien = Kategorien.writeOut(vorschlag.copy(positionsziele = alt.positionsziele)))
        }
    }
    var bearbeiten by rememberSaveable { mutableStateOf(false) }
    val aendern: ((KategorienStand) -> KategorienStand) -> Unit = { f ->
        scope.launch {
            state.settings.update { s ->
                val alt = Kategorien.readFrom(s.kategorien)
                s.copy(kategorien = Kategorien.writeOut(f(if (alt.vorgeschlagen) alt else vorschlag.copy(positionsziele = alt.positionsziele))))
            }
        }
    }
    val plan = Kategorien.planOf(stand, items.map { it.key to it.value }, neuesGeld, sell, S.katOhne)
    // Threshold: building blocks are the categories with a target
    val noetig = !mitSchwelle || Umschichtschwelle.isNeeded(plan.zeilen.filter { it.id != null }.map { it.ist to it.ziel })
    val trades = if (mitSchwelle) Umschichtschwelle.orders(plan.orders, noetig) else plan.orders
    val klein = if (sell) max(1.0, total * 0.001) else 1.0
    val zieleGesetzt = stand.zieleGesetzt
    var blatt by remember { mutableStateOf<String?>(null) }
    // Without targets no separate hint: the targets are directly in the rows and under target weights
    if (zieleGesetzt && mitSchwelle) ThresholdSummary(noetig)
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        Chip(S.katBearbeiten, bearbeiten) { bearbeiten = !bearbeiten }
    }
    SectionHeader(S.katTitel)
    plan.zeilen.forEachIndexed { zi, z ->
        // Signs in trade direction as for the orders: too much = minus (sell, red), too little = plus (buy, green)
        val euro = -z.abweichungEuro
        val imRahmen = mitSchwelle && z.id != null && Umschichtschwelle.isWithinBand(z.ist, z.ziel)
        val farbe = when {
            z.id == null || imRahmen || abs(euro) < klein -> MaterialTheme.colorScheme.onSurfaceVariant
            euro > 0 -> signal.up
            else -> signal.down
        }
        val rechts = when {
            !zieleGesetzt || z.id == null -> ""
            imRahmen -> S.umRahmen
            // Gap to target in euros in trade direction, with the same words as for the positions below (round 9b, 1506);
            // the share is below the bar as actual and target
            euro >= 1 -> S.ptBuyAmount(maskedEuro(euro, 0))
            euro <= -1 -> S.ptSellAmount(maskedEuro(-euro, 0))
            else -> S.ptOnTarget
        }
        if (zi > 0) SeparatorLine()
        TargetRow(
            kopf = { m -> Text(z.name.ifBlank { "–" }, style = MaterialTheme.typography.titleSmall, modifier = m) },
            logo = null, rechts = rechts, rechtsFarbe = if (zieleGesetzt) farbe else MaterialTheme.colorScheme.onSurfaceVariant,
            ist = z.ist * 100.0, ziel = if (zieleGesetzt && z.id != null) z.ziel * 100.0 else null,
            balkenFarbe = AnteilsFarben.sequenceOf(zi), onClick = { if (z.id != null) blatt = z.id },
        )
    }
    if (zieleGesetzt) {
        // Sum of purchases and sales also for the categories (consistent with the positions below)
        val katKauf = plan.zeilen.filter { it.id != null }.sumOf { (-it.abweichungEuro).takeIf { e -> e >= klein } ?: 0.0 }
        val katVerkauf = plan.zeilen.filter { it.id != null }.sumOf { (it.abweichungEuro).takeIf { e -> e >= klein } ?: 0.0 }
        KeyValueRow(S.ptBuys, maskedEuro(katKauf, 0))
        KeyValueRow(S.ptSells, maskedEuro(katVerkauf, 0))
    }
    if (zieleGesetzt) KeyValueRow(S.katSumme, Fmt.pct(Kategorien.targetSum(stand), 1), valueColor = if (abs(Kategorien.targetSum(stand) - 100.0) < 0.15) signal.up else signal.warn)
    blatt?.let { id ->
        plan.zeilen.firstOrNull { it.id == id }?.let { z ->
            TargetSheet(
                z.name.ifBlank { "–" }, z.ist * 100.0, if (zieleGesetzt) stand.kategorien.firstOrNull { it.id == id }?.ziel else null,
                onSet = { v -> aendern { s -> Kategorien.distributeTarget(s, id, v) } },
                onDismiss = { blatt = null },
            )
        }
    }
    SectionHeader(S.katPositionen)
    items.forEachIndexed { i, vp ->
        val t = trades[i]
        val (text, color) = when {
            !zieleGesetzt -> S.umKeinZiel to MaterialTheme.colorScheme.onSurfaceVariant
            t.amount >= klein -> S.ptBuyAmount(maskedEuro(t.amount, 0)) to signal.up
            t.amount <= -klein -> S.ptSellAmount(maskedEuro(-t.amount, 0)) to signal.down
            else -> S.ptOnTarget to MaterialTheme.colorScheme.onSurfaceVariant
        }
        if (i > 0) SeparatorLine()
        Row(
            Modifier.fillMaxWidth().clickable { onOpen(vp.position.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InstrumentLogo(vp.position.symbol, vp.position.name, size = 32)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                NameText(vp.position.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    stand.kategorien.firstOrNull { it.id == stand.zuordnung[vp.key] }?.name?.ifBlank { null } ?: S.katOhne,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, color = color, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        }
    }
    if (zieleGesetzt) {
        RebalanceTotal(state, items, trades, klein, trades.map { it.target }, fremd)
        BillOfMaterialsRebalance(items, trades, klein, onOpen)
    }
    if (bearbeiten) CategoryEditor(stand, items, aendern)
}

// Create, rename, change target, delete categories and assign positions.
@Composable
private fun CategoryEditor(stand: KategorienStand, items: List<ValuedPosition>, aendern: ((KategorienStand) -> KategorienStand) -> Unit) {
    SectionHeader(S.katBearbeiten)
    stand.kategorien.forEach { k ->
        var name by remember(k.id) { mutableStateOf(k.name) }
        var ziel by remember(k.id) { mutableStateOf(csvNumber(k.ziel)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = name, onValueChange = { v -> name = v.take(40); aendern { s -> Kategorien.renameEntry(s, k.id, name) } },
                singleLine = true, label = { Text(S.katName) }, shape = RoundedCornerShape(Radius.field), modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = ziel,
                onValueChange = { v ->
                    ziel = v.filter { it.isDigit() || it == ',' || it == '.' }.take(6)
                    val z = ziel.replace(',', '.').toDoubleOrNull() ?: 0.0
                    aendern { s -> Kategorien.setCategoryTarget(s, k.id, z) }
                },
                singleLine = true, label = { Text(S.katZiel) }, shape = RoundedCornerShape(Radius.field), modifier = Modifier.width(110.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Filled.Close, S.delete, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.textClick(12.dp) { aendern { s -> Kategorien.deleteItem(s, k.id) } }.padding(horizontal = 12.dp, vertical = 8.dp).size(24.dp),
            )
        }
    }
    KeyValueRow(S.katSumme, Fmt.pct(Kategorien.targetSum(stand), 1))
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
        Chip(S.katNeu, false) { aendern { s -> Kategorien.createNew(s, S.katEine + " " + (s.kategorien.size + 1), 0.0) } }
    }
    SectionHeader(S.katPositionen)
    items.forEach { vp ->
        var offen by remember { mutableStateOf(false) }
        val aktuell = stand.kategorien.firstOrNull { it.id == stand.zuordnung[vp.key] }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            NameText(vp.position.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.widthIn(max = 160.dp)) {
                Text(
                    aktuell?.name?.ifBlank { null } ?: S.katOhne, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End,
                    modifier = Modifier.textClick(0.dp) { offen = true }.padding(vertical = 4.dp),
                )
                DropdownMenu(expanded = offen, onDismissRequest = { offen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    stand.kategorien.forEach { k ->
                        DropdownMenuItem(text = { Text(k.name.ifBlank { "–" }) }, onClick = { offen = false; aendern { s -> Kategorien.assignSymbols(s, vp.key, k.id) } })
                    }
                    DropdownMenuItem(text = { Text(S.katOhne) }, onClick = { offen = false; aendern { s -> Kategorien.assignSymbols(s, vp.key, null) } })
                }
            }
        }
    }
}

// Rounded to one decimal: 6,6000000000000005 and 26,65236051502146 appeared in the target field
private fun csvNumber(z: Double): String = app.tryfolio.engine.Runde9bLogik.numberAsInput(z, Fmt.decimalSep)

// Sums below the orders: purchases, sales, orders with fees, tax, deviation before and after.
@Composable
private fun RebalanceTotal(state: AppState, items: List<ValuedPosition>, trades: List<PortfolioTools.Trade>, klein: Double, zielGewichte: List<Double>, fremd: Boolean, nurZukauf: Boolean = false) {
    val buys = trades.filter { it.amount >= klein }.sumOf { it.amount }
    val sells = -trades.filter { it.amount <= -klein }.sumOf { it.amount }
    val orders = trades.count { abs(it.amount) >= klein }
    val nachSchluessel = if (fremd) emptyMap() else items.associateBy { it.key }
    val tax = if (fremd) 0.0 else trades.filter { it.amount <= -klein }.sumOf { t ->
        val vp = nachSchluessel.getValue(t.key)
        val qty = if (vp.price > 0) min(vp.qty, -t.amount / vp.price) else 0.0
        if (qty > 0) state.previewSell(t.key, qty)?.tax ?: 0.0 else 0.0
    }
    val before = PortfolioTools.deviation(items.map { it.value }, zielGewichte)
    val afterValues = items.mapIndexed { i, vp -> vp.value + (trades[i].amount.takeIf { abs(it) >= klein } ?: 0.0) }
    val after = PortfolioTools.deviation(afterValues, zielGewichte)
    Spacer(Modifier.height(8.dp))
    KeyValueRow(S.ptBuys, maskedEuro(buys, 0))
    KeyValueRow(S.ptSells, maskedEuro(sells, 0))
    KeyValueRow(S.ptOrdersFees(orders, maskedEuro(orders * Trading.FEE, 0)), "")
    if (tax > 0) KeyValueRow(S.ptTaxEstimate, maskedEuro(tax))
    KeyValueRow(S.ptDeviation, S.st("an.wechsel", listOf(Fmt.pct(before * 100.0, 1), Fmt.pct(after * 100.0, 1))))
    // [0.88] When buying more: which security is then furthest from its target
    if (nurZukauf) {
        val z = app.tryfolio.i18n.Zusatz0912Texte
        val rest = PortfolioTools.remainingDeviation(items.map { it.key to it.value }, zielGewichte, trades.map { if (abs(it.amount) >= klein) it else it.copy(amount = 0.0) })
        if (rest != null) {
            val name = items.firstOrNull { it.key == rest.key }?.position?.name.orEmpty()
            val wert = when {
                abs(rest.punkte) < 0.05 -> z.t("um.rest.ok")
                rest.punkte < 0 -> z.t("um.rest.tief", Fmt.num(abs(rest.punkte), 1))
                else -> z.t("um.rest.hoch", Fmt.num(abs(rest.punkte), 1))
            }
            KeyValueRow(z.t("um.rest"), wert, hint = name.takeIf { abs(rest.punkte) >= 0.05 })
        }
    }
}

// [0.72] Countries of the portfolio against their share of world GDP
private class LandZeile(val name: String, val depot: Double, val bip: Double)

// regionen: shares of the assigned part of the portfolio, largest first
private class LaenderBilanz(
    val zeilen: List<LandZeile>, val ohneLand: Double, val ohneBip: Double,
    val regionen: List<Pair<app.tryfolio.engine.DepotStreuung.Region, Double>> = emptyList(),
)

// Country of domicile per ticker from the catalog, the same lists as for the „Mein Depot“ globe.
internal fun catalogCountries(k: Catalog.Data): Map<String, String> {
    val aus = HashMap<String, String>()
    k.aktien.forEach { if (it.c.isNotBlank()) aus[it.s] = it.c }
    k.basiswerte.forEach { if (it.c.isNotBlank()) aus.putIfAbsent(it.s, it.c) }
    k.ipos.abgeschlossen.forEach { if (it.c.isNotBlank()) aus.putIfAbsent(it.s, it.c) }
    return aus
}

// Ongoing costs (TER in percent per year) per ETF: from the look-through, otherwise from the catalog. One source for the
// rule of thumb in the portfolio check and the row on the diversification page.
internal suspend fun etfCosts(state: AppState, symbole: List<String>): Map<String, Double> {
    val katalog = withContext(Dispatchers.IO) { Catalog.get() }
    return symbole.mapNotNull { s ->
        val ter = app.tryfolio.market.rethrowCancellation { state.etfHoldings(s) }.getOrNull()?.ter ?: katalog.etfs.firstOrNull { it.s == s }?.ter
        ter?.let { s to it }
    }.toMap()
}

// Row with a name that may wrap and a value that never wraps; hint is small below the name.
@Composable
private fun NameRow(name: String, wert: String, hint: String? = null, valueColor: Color? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (hint != null) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Text(wert, style = MaterialTheme.typography.bodyMedium, color = valueColor ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
    }
}

// One row: country, bar for the portfolio share, tick at the GDP share, on the right the gap in percentage points.
@Composable
private fun CountryVersusGdp(z: LandZeile, skala: Double) {
    val signal = LocalSignal.current
    val bahn = MaterialTheme.colorScheme.surfaceContainerHigh
    val strich = MaterialTheme.colorScheme.onSurface
    // Name left and gap right in one line (the name may wrap, the value never), the bar below
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(z.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(signedPointsGap((z.depot - z.bip) * 100.0), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false,
                color = if (z.depot >= z.bip) signal.up else signal.down, textAlign = TextAlign.End)
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(14.dp)) {
            val hoehe = 8.dp.toPx()
            val r = CornerRadius(hoehe / 2)
            drawRoundRect(bahn, Offset(0f, 2.dp.toPx()), Size(size.width, hoehe), r)
            val w = size.width * (z.depot / skala).toFloat().coerceIn(0f, 1f)
            if (w > 0f) drawRoundRect(signal.up.copy(alpha = 0.8f), Offset(0f, 2.dp.toPx()), Size(w, hoehe), r)
            val x = (size.width * (z.bip / skala)).toFloat().coerceIn(0f, size.width)
            drawLine(strich, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

// [0.72] Savings plan look back: what the same monthly rate would have yielded in an investment since a year ago.
// The same investments as in the comparison of the portfolio history (also MSCI ACWI, Nasdaq 100, emerging markets), without overnight deposit
private val SPARPLAN_ANLAGEN = BENCHES.filter { it.symbol != null }

@Composable
private fun SavingsPlanningTool(state: AppState) {
    val signal = LocalSignal.current
    var anlageKey by rememberSaveable { mutableStateOf("MSCI_WORLD") }
    var rate by rememberSaveable { mutableFloatStateOf(moneySliderStart(200.0)) }
    val heutesJahr = remember { java.time.LocalDate.now().year }
    val jahre = remember(heutesJahr) { listOf(heutesJahr - 10, heutesJahr - 8, heutesJahr - 5, heutesJahr - 3, heutesJahr - 1).distinct() }
    var abJahr by rememberSaveable { mutableIntStateOf(jahre.first()) }

    // Result is on top, the settings below
    val einstellungen: @Composable () -> Unit = {
        ToolChoice(S.ptSparAnlage, SPARPLAN_ANLAGEN.map { S.ptBenchName(it.key) to it.key }, anlageKey) { anlageKey = it }
        ToolChoice(S.ptSparSeit, jahre.map { "$it" to it }, abJahr) { abJahr = it }
        MoneySliderRow(S.ptMonthlySaving, rate, 25f..2000f, 25f) { rate = it }
    }

    var ergebnis by remember { mutableStateOf<Analysis.PlanMitErtraegen?>(null) }
    var leer by remember { mutableStateOf(false) }
    // Prices and distributions of the investment for the sections on entry
    var reihe by remember { mutableStateOf<Pair<List<Candle>, List<app.tryfolio.market.MarketApi.DividendEvent>>?>(null) }
    val einstieg = rememberEntryChoice()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val anlage = SPARPLAN_ANLAGEN.first { it.key == anlageKey }
    LaunchedEffect(anlageKey, abJahr, rate) {
        ergebnis = null; leer = false; reihe = null
        val symbol = anlage.symbol ?: return@LaunchedEffect
        // Daily prices and distributions as in the per-security comparison
        val (daily, divs) = coroutineScope {
            val k = async { state.dailyCloses(symbol) }
            val d = async { app.tryfolio.market.rethrowCancellation { state.market.dividendHistory(symbol) }.getOrNull() ?: emptyList() }
            k.await() to d.await()
        }
        if (daily.isEmpty()) { leer = true; return@LaunchedEffect }
        reihe = daily to divs
        val price = state.quotes.value[symbol]?.price?.takeIf { it > 0 && it.isFinite() }
        val ab = java.time.LocalDate.of(abJahr, 1, 1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        ergebnis = withContext(Dispatchers.Default) { Analysis.savingsPlanWithIncome(daily, divs, rate.toDouble(), ab, price) }
        if (ergebnis == null) leer = true
    }
    val e = ergebnis ?: run { einstellungen(); ToolNote(if (leer) S.ptSparKeineDaten else S.toolLoading); return }
    val r = e.plan
    val name = S.ptBenchName(anlageKey)
    // If the price series starts later than selected, the actual start is shown here
    val beginn = YearMonth.from(Instant.ofEpochMilli(e.beginn).atZone(java.time.ZoneId.systemDefault()))
    Headline(S.ptSparValue, maskedEuro(r.value, 0), S.ptSparMonths(r.executions, name, Fmt.monthYear(beginn)))
    einstellungen()
    KeyValueRow(S.ptInvested, maskedEuro(r.invested, 0))
    KeyValueRow(S.ptGrowth, maskedSignedEuro(r.gain, 0), valueColor = signal.forChange(r.gain))
    // Money-weighted return of all monthly installments until today, from one year on
    r.perYear?.let { KeyValueRow(S.ptSparIrr, signedPct(it)) }
    KeyValueRow(S.ptSparLump, maskedEuro(e.einmal, 0), hint = S.ptSparLumpHint)
    if (e.einmal > 0 && r.value > 0) Text(
        if (r.value >= e.einmal) S.ptSavingsVsLumpPlan(maskedSignedEuro(r.value - e.einmal, 0)) else S.ptSavingsVsLumpOnce(maskedSignedEuro(e.einmal - r.value, 0)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
    )
    ComparisonChart(
        linien = listOf(
            Linie(S.ptInvested, r.investedPath, MaterialTheme.colorScheme.onSurfaceVariant),
            Linie(name, r.path, MaterialTheme.colorScheme.primary),
        ),
        format = maskedEuroFormatter(0),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        datumKopf = false,
    )
    NoteInfo(S.ptSparNote, kurz = infoNoteText("hist"))
    reihe?.let { (daily, divs) -> EntrySections(name, daily, divs, rate.toDouble(), settings.spreadStockBps.toDouble(), einstieg) }
}

// Actual (filled) and target (mark) as a bar: the mark is at the target share, without a target only the actual bar remains.
@Composable
private fun TargetBar(ist: Double, ziel: Double?, farbe: Color, modifier: Modifier = Modifier) {
    val spur = MaterialTheme.colorScheme.surfaceVariant
    val marke = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        val h = 6.dp.toPx()
        val y = (size.height - h) / 2f
        val r = CornerRadius(h / 2f, h / 2f)
        drawRoundRect(spur, topLeft = Offset(0f, y), size = Size(size.width, h), cornerRadius = r)
        val w = (size.width * (ist / 100.0).coerceIn(0.0, 1.0)).toFloat()
        if (w > 0f) drawRoundRect(farbe, topLeft = Offset(0f, y), size = Size(w.coerceAtLeast(h), h), cornerRadius = r)
        if (ziel != null) {
            val x = (size.width * (ziel / 100.0).coerceIn(0.0, 1.0)).toFloat().coerceIn(1.5.dp.toPx(), size.width - 1.5.dp.toPx())
            drawLine(marke, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.5.dp.toPx())
        }
    }
}

// Row of the target list: name (optionally with logo) and statement on the right, below it the actual bar with target mark, below that
// the actual share on the left and on the right the target or "kein Ziel". A tap opens the input sheet for the target.
@Composable
private fun TargetRow(
    kopf: @Composable (Modifier) -> Unit, logo: (@Composable () -> Unit)?, rechts: String, rechtsFarbe: Color,
    ist: Double, ziel: Double?, balkenFarbe: Color, onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (logo != null) { logo(); Spacer(Modifier.width(12.dp)) }
            kopf(Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            if (rechts.isNotEmpty()) Text(rechts, style = MaterialTheme.typography.titleSmall, color = rechtsFarbe, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
        }
        TargetBar(ist, ziel, balkenFarbe, Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(Fmt.pct(ist, 1), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            Text(
                if (ziel == null) S.umKeinZiel else S.umZiel + " " + Fmt.pct(ziel, 1),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false,
            )
        }
    }
}

// Input sheet for a target in percent: slider and number; every change applies immediately.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TargetSheet(titel: String, ist: Double, ziel: Double?, onSet: (Double) -> Unit, onDismiss: () -> Unit) {
    var wert by remember { mutableDoubleStateOf((ziel ?: ist).coerceIn(0.0, 100.0)) }
    var text by remember { mutableStateOf(csvNumber(roundTo(wert, 0.1))) }
    fun takeOver(v: Double) { wert = v.coerceIn(0.0, 100.0); onSet(roundTo(wert, 0.1)) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text(titel, style = MaterialTheme.typography.titleLarge)
            Text(S.umJetzt + " " + Fmt.pct(ist, 1), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ToolSlider(wert.toFloat(), { v -> takeOver(v.toDouble()); text = csvNumber(roundTo(wert, 0.1)) }, 0f..100f, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v.filter { it.isDigit() || it == ',' || it == '.' }.take(5)
                        text.replace(',', '.').toDoubleOrNull()?.let { takeOver(it) }
                    },
                    singleLine = true, label = { Text(S.umZiel + " %") }, shape = RoundedCornerShape(Radius.field),
                    modifier = Modifier.width(110.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(S.ok) }
            }
        }
    }
}
