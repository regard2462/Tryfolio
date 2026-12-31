package app.tryfolio.ui

import kotlinx.coroutines.launch
import app.tryfolio.plattform.mouseSwipe
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Range
import app.tryfolio.engine.Monatsraster
import app.tryfolio.engine.Performanceanalyse
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

private val PERF_ALLE = listOf("YTD", "Y1", "Y3", "Y5", "MAX")

// Time ranges covered by the portfolio: years only if it has existed at least that long, „Seit 1.1.“ only if it existed before 1.1.; total always.
internal fun availablePerfPeriods(start: Long?, jetzt: Long, zone: ZoneId): List<String> {
    if (start == null) return listOf("MAX")
    return PERF_ALLE.filter { k ->
        when (k) {
            "MAX" -> true
            "YTD" -> start < perfStartFor("YTD", jetzt, zone)
            else -> start <= perfStartFor(k, jetzt, zone)
        }
    }
}

internal fun perfStartFor(key: String, jetzt: Long, zone: ZoneId): Long = when (key) {
    "YTD" -> LocalDate.now(zone).withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()
    "Y1" -> jetzt - app.tryfolio.engine.PortfolioTools.JAHR_MS
    "Y3" -> jetzt - 3 * app.tryfolio.engine.PortfolioTools.JAHR_MS
    "Y5" -> jetzt - 5 * app.tryfolio.engine.PortfolioTools.JAHR_MS
    else -> 0L
}

private fun signOf(anteil: Double, stellen: Int = 2): String {
    val v = anteil * 100
    return (if (v > 0.000_5) "+" else if (v < -0.000_5) "−" else "") + Fmt.pct(abs(v), stellen)
}

// Return of the whole portfolio, with securities and cash, after fees and taxes.
// The time ranges are swipeable pages; all are computed at once in the background.
// Curve against an index as well as purchases and income per month are shown by other tools, the hint below names them.
@Composable
internal fun PerformanceTool(state: AppState, onOpen: (String) -> Unit = {}) {
    val account = portfolioAccount(state)
    val valuation = portfolioValuation(state)
    var zeitraum by rememberSaveable { mutableStateOf("MAX") }
    var eigenAn by rememberSaveable { mutableStateOf(false) }
    var eigenVon by rememberSaveable { mutableLongStateOf(0L) }
    var eigenBis by rememberSaveable { mutableLongStateOf(0L) }
    var dialog by remember { mutableStateOf(false) }
    var eigenErgebnis by remember { mutableStateOf<Performanceanalyse.Ergebnis?>(null) }
    var reihe by remember { mutableStateOf<List<Pair<Long, Double>>?>(null) }
    var laedt by remember { mutableStateOf(true) }
    var ergebnisse by remember { mutableStateOf<Map<String, Performanceanalyse.Ergebnis?>?>(null) }
    // Values per day for the per-security section; only in your own portfolio, a foreign one has no bookings
    val eigenes = LocalFremdesDepot.current == null
    var zerlegung by remember { mutableStateOf<AppState.Zerlegung?>(null) }
    LaunchedEffect(account.transactions.size, account.positions.size, eigenes) {
        if (eigenes) zerlegung = runCatching { state.portfolioBreakdown() }.getOrNull()
    }
    LaunchedEffect(account.transactions.size, account.positions.size) {
        laedt = true
        reihe = runCatching { portfolioValueSeries(state, valuation) }.getOrNull()
        laedt = false
    }
    // [0.90] Display currency and price history as keys: balance, counting and Sankey use the rates of the days (VerkaufTagKurs)
    LaunchedEffect(reihe, account.transactions.size, account.cash, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) {
        val r = reihe ?: return@LaunchedEffect
        val jetzt = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val mk = takeoverPrices(state, account.transactions)
        ergebnisse = withContext(Dispatchers.Default) {
            PERF_ALLE.associateWith { Performanceanalyse.calculate(r, account.transactions, account.cash, perfStartFor(it, jetzt, zone), jetzt, zone, mk) }
        }
    }

    LaunchedEffect(reihe, account.transactions.size, account.cash, eigenAn, eigenVon, eigenBis, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) {
        val r = reihe
        if (!eigenAn || r == null) { eigenErgebnis = null; return@LaunchedEffect }
        val jetzt = System.currentTimeMillis()
        val mk = takeoverPrices(state, account.transactions)
        eigenErgebnis = withContext(Dispatchers.Default) {
            Performanceanalyse.computeDays(r, account.transactions, account.cash, eigenVon, eigenBis, jetzt, ZoneId.systemDefault(), mk)
        }
    }

    val startTs = remember(account.transactions.size, reihe) {
        val t = account.transactions.minOfOrNull { it.ts }
        val r = reihe?.firstOrNull()?.first
        if (t != null && r != null) minOf(t, r) else t ?: r
    }
    val zeitraeume = remember(startTs) { availablePerfPeriods(startTs, System.currentTimeMillis(), ZoneId.systemDefault()) }
    // A remembered choice that no longer exists falls back to total
    val pager = rememberPagerState(initialPage = zeitraeume.indexOf(zeitraum).let { if (it < 0) zeitraeume.lastIndex else it }) { zeitraeume.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager, zeitraeume) {
        if (zeitraum !in zeitraeume) { zeitraum = "MAX"; pager.scrollToPage(zeitraeume.lastIndex) }
        else if (pager.currentPage != zeitraeume.indexOf(zeitraum)) pager.scrollToPage(zeitraeume.indexOf(zeitraum))
        snapshotFlow { pager.currentPage }.collect { zeitraum = zeitraeume.getOrElse(it) { "MAX" } }
    }
    Text(S.widgetZeitraum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp))
    PerfBar(pager, zeitraeume, eigenAn, onEigen = { dialog = true }) { i -> eigenAn = false; scope.launch { pager.animateScrollToPage(i) } }
    val alle = ergebnisse
    if (eigenAn) {
        Column(Modifier.fillMaxWidth()) {
            val e = eigenErgebnis
            if (e == null) ToolNote(if (laedt || reihe == null) S.toolLoading else S.ptNoPurchases)
            else PerformancePage(e, account.transactions, zerlegung, onOpen, state.riskFree, state)
        }
    } else HorizontalPager(
        state = pager, modifier = Modifier.fillMaxWidth().mouseSwipe(pager),
        beyondViewportPageCount = 1, verticalAlignment = Alignment.Top, key = { zeitraeume.getOrElse(it) { "MAX" } },
    ) { i ->
        Column(Modifier.fillMaxWidth()) {
            val e = alle?.get(zeitraeume.getOrElse(i) { "MAX" })
            if (e == null) ToolNote(if (laedt || reihe == null || alle == null) S.toolLoading else S.ptNoPurchases)
            else PerformancePage(e, account.transactions, zerlegung, onOpen, state.riskFree, state)
        }
    }
    // Costs per year and reinvestment of dividends (0.81), over the whole time; only in your own portfolio, a foreign one has no bookings
    if (eigenes) {
        YearlyCostSection(state, account.transactions)
        ReinvestmentSection(state, account.transactions)
    }
    NoteInfo(S.ppfHinweis)
    if (dialog) DateRangeDialog(eigenVon, eigenBis, onDismiss = { dialog = false }) { v, b ->
        eigenVon = minOf(v, b); eigenBis = maxOf(v, b); eigenAn = true; dialog = false
    }
}

// Value of the securities in the portfolio over the whole time, the last point as close to now as possible.
// Market price (euros per unit) on the transfer day of positions taken over without money, for the time-weighted chain:
// a transfer counts there at market value instead of cost basis. null without transfers; if a price is missing, the cost basis applies.
internal suspend fun takeoverPrices(state: AppState, txs: List<app.tryfolio.data.Transaction>): ((app.tryfolio.data.Transaction) -> Double?)? {
    val ue = txs.filter { Performanceanalyse.isTransferredHolding(it) && it.symbol.isNotBlank() && (it.key.isBlank() || it.key == it.symbol) }
    if (ue.isEmpty()) return null
    val reihen = ue.map { it.symbol }.distinct().associateWith { runCatching { state.positionPrices(it) }.getOrDefault(emptyList()) }
    return { t -> reihen[t.symbol]?.takeIf { it.isNotEmpty() }?.let { k -> app.tryfolio.engine.PortfolioTools.closeAt(k, t.ts) ?: k.first().close } }
}

internal suspend fun portfolioValueSeries(state: AppState, valuation: app.tryfolio.data.Valuation): List<Pair<Long, Double>> {
    val parts = state.portfolioParts(Range.MAX)
    val jetzt = System.currentTimeMillis()
    var werte = parts?.raw?.candles?.map { it.t to it.close }.orEmpty()
    if (valuation.positions.isNotEmpty() && (werte.lastOrNull()?.first ?: 0L) < jetzt - 60_000L) werte = werte + (jetzt to valuation.securities)
    return werte
}

// Timeline above the pages; reads the page itself, so that only it is redrawn when swiping.
@Composable
private fun PerfBar(pager: PagerState, zeitraeume: List<String>, eigenAn: Boolean, onEigen: () -> Unit, onSelect: (Int) -> Unit) {
    TimeBar(
        zeitraeume.map { S.ppfPeriod(it) }, selected = if (eigenAn) -1 else pager.currentPage, onSelect = onSelect,
        modifier = Modifier.padding(horizontal = 12.dp), trailing = { PeriodButton(eigenAn, onEigen) },
    )
}

// A time range: metrics, curve, capital balance, months and years.
@Composable
private fun PerformancePage(
    e: Performanceanalyse.Ergebnis, txs: List<app.tryfolio.data.Transaction>, zerlegung: AppState.Zerlegung?, onOpen: (String) -> Unit,
    zins: Double = 0.0, state: AppState? = null,
) {
    val signal = LocalSignal.current
    val b = e.bilanz
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp)) {
        Text(S.ppfTtwror, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(signOf(e.ttwror), style = MaterialTheme.typography.headlineMedium, color = signal.forChange(e.ttwror))
        Text(if (e.kettenStart != null) S.ppfReturnFrom(Fmt.date(e.kettenStart)) else S.ppfFromTo(Fmt.date(e.von), Fmt.date(e.bis)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!e.risikoZahlenSichtbar) {
            Text(S.ppfKetteWarnung, style = MaterialTheme.typography.bodyMedium, color = signal.down, modifier = Modifier.padding(top = 6.dp))
            Text(S.ppfKetteHinweis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (e.kurve.size >= 3) {
        // Small ranges need decimal places, otherwise both axis ends show "0 %"
        val spanne = (e.kurve.maxOf { it.second } - e.kurve.minOf { it.second }).let { if (it.isFinite()) it else 0.0 }
        val stellen = when { spanne < 0.1 -> 2; spanne < 5.0 -> 1; else -> 0 }
        LinesChart(
            listOf(e.kurve.map { it.second } to MaterialTheme.colorScheme.primary), Modifier.fillMaxWidth().height(156.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            startLabel = Fmt.date(e.von), endLabel = Fmt.date(e.bis), wertText = { Fmt.num(it, stellen) + " %" },
        )
    }
    InfoValueRow(S.ppfTtwrorJahr, e.ttwrorJahr?.let { signOf(it) } ?: S.ppfUnterJahr, S.ppfTtwrorJahr, S.pvMetricExplain("jahr"), e.ttwrorJahr?.let { signal.forChange(it) })
    KeyValueRow(if (e.izfProJahr) S.ppfIzf else S.ppfIzfZeitraum, e.izf?.let { signOf(it) } ?: "–", valueColor = e.izf?.let { signal.forChange(if (abs(it * 100) < 0.000_5) 0.0 else it) }, hint = S.ppfIzfHinweis) // 0,00 % not red
    KeyValueRow(S.ppfAbsolut, Fmt.signedEuro(b.absolut), valueColor = signal.forChange(b.absolut))
    e.letzterTag?.let { KeyValueRow(S.ppfLetzterTag, signOf(it), valueColor = signal.forChange(if (abs(it * 100) < 0.000_5) 0.0 else it)) }
    e.nurWertpapiere?.let { KeyValueRow(S.ppfNurWertpapiere, signOf(it), valueColor = signal.forChange(it), hint = S.ppfNurWertpapiereHinweis) }

    SectionHeader(S.ppfRisiko)
    InfoValueRow(S.ppfMaxRueckgang, if (e.maxRueckgang > 0.000_05) "−" + Fmt.pct(e.maxRueckgang * 100, 1) else Fmt.pct(0.0, 1), S.ppfMaxRueckgang, S.pvMetricExplain("rueckgang"))
    KeyValueRow(S.ppfRueckgangDauer, S.ppfDays(e.rueckgangTage), hint = S.ppfRueckgangDauerHinweis)
    val index = remember(e) { e.kurve.map { it.first to 1.0 + it.second / 100.0 } }
    // Only from a full day on: on the purchase day „100 %“ would otherwise stand next to „0 Tage“ (0 days)
    remember(index) { if (index.size >= 2 && index.last().first - index.first().first >= 86_400_000L) Performanceanalyse.drawdowns(index) else null }?.let { r ->
        KeyValueRow(S.ppfZeitUnterHoch, Fmt.pct(r.anteilUnterHoch * 100, 0))
        KeyValueRow(S.ppfMittlererRueckgang, if (r.mittlerer > 0.000_05) "−" + Fmt.pct(r.mittlerer * 100, 1) else Fmt.pct(0.0, 1), hint = S.ppfMittlererRueckgangHinweis)
    }
    // Volatility and risk metrics only from as many days as in the portfolio history, before that „ab 20 Tagen“ (from 20 days) is shown (after 40 minutes
    // of portfolio, 3,9 % volatility per year was shown here, while the Risiko tile and the portfolio history said: history too short)
    val genugTage = app.tryfolio.engine.Runde9bLogik.hasEnoughDays(e.von, e.bis)
    val abTagen = app.tryfolio.i18n.Runde2Texte.t("kz.abTagen", app.tryfolio.engine.Runde2Logik.MIN_TAGE_KENNZAHL.toString())
    InfoValueRow(S.toolVolatility, if (!genugTage) abTagen else e.volatilitaet?.let { Fmt.pct(it * 100, 1) } ?: "–", S.toolVolatility, S.pvMetricExplain("schwankung"))
    if (e.risikoZahlenSichtbar) KeyValueRow(S.ppfSemivolatilitaet, if (!genugTage) abTagen else e.semivolatilitaet?.let { Fmt.pct(it * 100, 1) } ?: "–", hint = S.ppfSemivolatilitaetHinweis)
    // Sharpe and Sortino from the same calculation as in the table of the portfolio history (Risiko.kennzahlen)
    remember(index, zins) { app.tryfolio.engine.Risiko.metricsFor(index, zins) }?.takeIf { genugTage && e.risikoZahlenSichtbar }?.let { k ->
        k.sharpe?.let { InfoValueRow(S.pvMetric("sharpe"), Fmt.num(it, 2), S.pvMetric("sharpe"), S.pvMetricExplain("sharpe"), steckbrief = "sharpe_sortino") }
        k.sortino?.let { InfoValueRow(S.pvMetric("sortino"), Fmt.num(it, 2), S.pvMetric("sortino"), S.pvMetricExplain("sortino"), steckbrief = "sharpe_sortino") }
    }
    if (e.risikoZahlenSichtbar) KeyValueRow(S.ppfHoch, signOf(e.hoch.second / 100), hint = Fmt.date(e.hoch.first))
    // Best and worst month (0.81), time-weighted
    remember(e) { app.tryfolio.engine.Monatsextreme.evaluate(e.monate) }?.let { m ->
        KeyValueRow(analysisText("mon.bester"), signOf(m.bester.second), valueColor = signal.forChange(m.bester.second), hint = Fmt.monthYear(m.bester.first))
        KeyValueRow(analysisText("mon.schlechtester"), signOf(m.schlechtester.second), valueColor = signal.forChange(m.schlechtester.second), hint = Fmt.monthYear(m.schlechtester.first))
    }
    // [0.73] Index of the time-weighted curve (start 1), from it drawdown, distribution and rolling values
    RiskSections("depot", index, monatsraster = false)
    if (state != null) ReturnExtras(state, index)

    SectionHeader(S.ppfBilanz)
    KeyValueRow(S.ppfValueOn(Fmt.date(e.von)), Fmt.parseEuroAmount(b.anfang))
    KeyValueRow(S.ppfEinlagen, cashFlowEuroText(b.einlagen, "+"))
    KeyValueRow(S.ppfEntnahmen, cashFlowEuroText(b.entnahmen, "−"))
    KeyValueRow(S.ppfKursgewinne, Fmt.signedEuro(b.kursgewinne), valueColor = signal.forChange(b.kursgewinne), hint = S.ppfRealized(Fmt.signedEuro(b.realisiert)))
    KeyValueRow(S.ppfDividenden, cashFlowEuroText(b.dividenden, "+"))
    KeyValueRow(S.ppfZinsen, cashFlowEuroText(b.zinsen, "+"))
    KeyValueRow(S.calFees, cashFlowEuroText(b.gebuehren, "−"))
    KeyValueRow(S.taxes, cashFlowEuroText(b.steuern, "−"))
    KeyValueRow(S.ppfValueOn(Fmt.date(e.bis)), Fmt.parseEuroAmount(b.ende))

    // Cash flow and result of sales as Sankey diagrams (5.94)
    val fluss = remember(b) { app.tryfolio.engine.Sankey.portfolioOf(b) }
    if (!fluss.leer) {
        SectionHeader(S.skGeldfluss)
        SankeyChart(fluss, name = { S.skNode(it.id) }, betrag = { Fmt.parseEuroAmount(it) })
    }
    val verkauf = remember(txs, e.von, e.bis, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) { app.tryfolio.engine.Sankey.salesOf(txs, e.von, e.bis) }
    if (!verkauf.leer) {
        SectionHeader(S.skVerkaeufe)
        SankeyChart(verkauf, name = { S.skNode(it.id) }, betrag = { Fmt.parseEuroAmount(it) })
    }

    // Gains and return per security, computed in the background
    val je by produceState<app.tryfolio.engine.Wertpapierbilanz.Ergebnis?>(null, e, zerlegung, txs, Fmt.anzeigeWaehrung, Fmt.anzeigeJeEuro, Fmt.kaufkursStand) {
        value = zerlegung?.let { z ->
            withContext(Dispatchers.Default) {
                app.tryfolio.engine.Wertpapierbilanz.calculate(z.tage, txs, z.namen, z.symbole, z.imDepot, e.von, e.bis, e.izfProJahr)
            }
        }
    }
    je?.let { SecurityBalanceSection(it, onOpen) }

    // Grid year by month from the time-weighted monthly values, the annual return on the right
    val raster = remember(e) { Monatsraster.gridFromMonths(e.monate.mapKeys { it.key.year to it.key.monthValue }, e.jahre) }
    if (raster != null) {
        SectionHeader(S.ppfMonate)
        GridTable(raster)
    }
}

// Amount with the sign of its direction (deposit +, fee −); a negative value (refund, correction)
// flips the sign, zero has no sign.
private fun cashFlowEuroText(v: Double, zeichen: String): String = when {
    abs(v) < 0.005 -> Fmt.parseEuroAmount(0.0)
    v < 0 -> (if (zeichen == "−") "+" else "−") + Fmt.parseEuroAmount(-v)
    else -> zeichen + Fmt.parseEuroAmount(v)
}
