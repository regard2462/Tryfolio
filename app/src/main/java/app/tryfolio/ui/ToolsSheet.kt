package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import app.tryfolio.plattform.horizontalMouseScroll
import app.tryfolio.plattform.mouseSwipe
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.engine.Analysis
import app.tryfolio.engine.Risikoregeln
import app.tryfolio.engine.ReverseDcf
import app.tryfolio.i18n.Korrektur081Texte
import app.tryfolio.engine.RueckblickZeitraum
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Tax
import app.tryfolio.engine.Zeitraum
import app.tryfolio.engine.Vergleichsrechnung
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Portfolioverlauf
import app.tryfolio.market.Symbols
import kotlin.math.abs
import kotlinx.coroutines.launch

// Tools at the end of the security page. They compute with the security's real daily closing prices
// (up to ten years, in euros) and its metrics.
enum class StockTool { LUMP_SUM, POSITION_SIZE, SELL_TAX, HEBEL }

// Since 5.92: lump sum and savings plan in retrospect in one sheet (LUMP_SUM with switch), the fair value is
// with the valuation, volatility and drawdowns under „Wie tief kann es fallen“. Whoever holds the security sees the
// sale with tax first. Since 0.77 the review expands below the chart (button „Rückblick“) and is no longer here.
@Suppress("UNUSED_PARAMETER")
fun toolsFor(type: AssetType, holds: Boolean, profile: MarketApi.Profile?): List<StockTool> = buildList {
    if (holds) add(StockTool.SELL_TAX)
    if (type.directlyTradable) add(StockTool.POSITION_SIZE)
    // Leverage simulator (0.78): for every security with daily prices
    add(StockTool.HEBEL)
}

@Composable
fun StockToolsSection(tools: List<StockTool>, onOpen: (StockTool) -> Unit) {
    SectionHeader(S.toolsTitle)
    tools.forEach { t ->
        if (t == StockTool.LUMP_SUM) NavRow(S.wzRueckblick, S.wzRueckblickUnter) { onOpen(t) }
        else NavRow(S.toolTitle(t.name), S.toolSubtitle(t.name)) { onOpen(t) }
    }
}

private const val WORLD_ETF = "EUNL.DE"
private const val YEAR_MS = 365L * 86_400_000L

// Blue for the security, the comparison targets get the further colors of the category palette.
private val FARBE_AKTIE = Kategorie.blau

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockToolSheet(
    state: AppState, tool: StockTool, symbol: String, name: String, profile: MarketApi.Profile?, onDismiss: () -> Unit,
    onSteuer: (() -> Unit)? = null,
    // Position size: open the buy form with share count and stop price
    onOrder: ((stueck: Double, stopp: Double, ziel: Double) -> Unit)? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().loadingSheetHeight().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            // The review draws its heading itself, with an info icon
            if (tool != StockTool.LUMP_SUM) {
                Text(S.toolTitle(tool.name), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
                Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(8.dp))
            }
            when (tool) {
                StockTool.LUMP_SUM -> ReviewTab(state, symbol, name)
                StockTool.POSITION_SIZE -> PositionSizeTool(state, symbol, onOrder)
                StockTool.SELL_TAX -> SellTaxTool(state, symbol, onSteuer)
                StockTool.HEBEL -> LeverageTool(state, symbol)
            }
        }
    }
}

// Building blocks

// Daily prices of a security: kerzen null while still loading. [0.75] ohneNetz if the series stayed empty because the
// fetch got no answer (then "Keine Verbindung" instead of "keine Daten"); neuLaden requests again.
private class Tageskurse(val kerzen: List<Candle>?, val ohneNetz: Boolean, val neuLaden: () -> Unit)

@Composable
private fun rememberDaily(state: AppState, symbol: String, gesamtrendite: Boolean = false): Tageskurse {
    var daily by remember(symbol, gesamtrendite) { mutableStateOf<List<Candle>?>(null) }
    var ohneNetz by remember(symbol) { mutableStateOf(false) }
    var versuch by remember(symbol) { mutableIntStateOf(0) }
    LaunchedEffect(symbol, versuch, gesamtrendite) {
        daily = null
        // gesamtrendite: price with reinvested dividends (an index from the first price on), for volatility and drawdowns
        val d = runCatching { if (gesamtrendite) state.market.dailyTotalReturn(symbol) else state.market.daily(symbol) }.getOrDefault(emptyList())
        ohneNetz = d.isEmpty() && state.market.isOffline()
        daily = d
    }
    return Tageskurse(daily, ohneNetz) { versuch++ }
}

// [0.75] Empty series because of a missing connection: note with a button for a new attempt; true if it is shown.
@Composable
private fun showsOffline(t: Tageskurse): Boolean {
    if (t.kerzen?.isEmpty() != true || !t.ohneNetz) return false
    EmptyHint(S.ohneVerbindung, S.erneutVersuchen to t.neuLaden)
    return true
}

// Dividends of the security (EUR per unit); null while still loading.
@Composable
private fun rememberDividends(state: AppState, symbol: String): List<MarketApi.DividendEvent>? {
    var ev by remember(symbol) { mutableStateOf<List<MarketApi.DividendEvent>?>(null) }
    LaunchedEffect(symbol) { ev = runCatching { state.market.dividendHistory(symbol) }.getOrDefault(emptyList()) }
    return ev
}

// Total return of the security: dividends reinvested (not for the world index, which accumulates itself).
private fun withDistributions(d: List<Candle>, divs: List<MarketApi.DividendEvent>?, symbol: String): List<Candle> =
    if (symbol == WORLD_ETF) d else Analysis.accumulating(d, divs ?: emptyList())

// Total return series from the purchase day: dividends before the purchase do not count, the purchase price stays the real closing price.
// The whole series (from the start of the price history) would have raised it by all dividends paid out earlier.
private fun distributionsSincePurchase(d: List<Candle>, divs: List<MarketApi.DividendEvent>?, symbol: String, von: Long, ganz: List<Candle>): List<Candle> {
    if (symbol == WORLD_ETF) return ganz
    val start = Analysis.closeFrom(d, von)?.t ?: return ganz
    return withDistributions(d.filter { it.t >= start }, divs, symbol)
}

// Number of units today: value divided by the real price (live price, otherwise last closing price up to the end of the period)
private fun sharesAtEnd(wert: Double, roh: List<Candle>, live: Double?, bis: Long, jetzt: Long): Double {
    val kurs = if (bis >= jetzt) live?.takeIf { it > 0 && it.isFinite() } ?: roh.lastOrNull()?.close else roh.lastOrNull { it.t <= bis }?.close
    return if (kurs != null && kurs > 0) wert / kurs else 0.0
}

// Current price like the adjusted series: the factor of the last candle also applies to the live price.
private fun priceWithDistributions(roh: List<Candle>, ang: List<Candle>, live: Double?): Double? {
    val l = live?.takeIf { it > 0 && it.isFinite() } ?: return null
    val f = if (roh.isNotEmpty() && roh.last().close > 0) ang.last().close / roh.last().close else 1.0
    return l * f
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) =
    ToolChoice(label, options, selected, onSelect)

@Composable
private fun Note(text: String) {
    ExpandableText(text, Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
}

// Explanations and assumptions: core line, the rest behind the info icon instead of as a text block below the result.
@Composable
private fun Erklaerung(text: String) {
    NoteInfo(text)
}

@Composable
private fun showsNoData(daily: List<Candle>?): Boolean {
    if (daily == null) { Note(S.toolLoading); return true }
    if (daily.isEmpty()) { Note(S.toolNoData); return true }
    return false
}

private fun years(daily: List<Candle>): Double = if (daily.isEmpty()) 0.0 else (System.currentTimeMillis() - daily.first().t) / YEAR_MS.toDouble()

// 1, 3, 5, 10 years, as far as prices exist, otherwise max.
private fun periodOptions(daily: List<Candle>): List<Pair<String, Int>> {
    val have = years(daily)
    val base = listOf(1, 3, 5, 10).filter { it <= have + 0.05 }.map { S.toolYearsShort(it) to it }
    return if (base.isEmpty() || have < 9.9) base + (S.toolMax to 0) else base
}

private fun startFor(daily: List<Candle>, yearsBack: Int): Long =
    if (yearsBack <= 0) daily.firstOrNull()?.t ?: 0L else System.currentTimeMillis() - yearsBack * YEAR_MS

private fun signed(v: Double): String = (if (v >= 0) "+" else "−") + Fmt.pct(abs(v))

// Period of the review per page: fixed length in days (0 = max) or custom period as days since 1970.
private class RbZeit(
    val tage: MutableIntState, val eigen: MutableState<Boolean>, val von: MutableLongState, val bis: MutableLongState,
) {
    fun startOf(d: List<Candle>, jetzt: Long): Long =
        RueckblickZeitraum.startOf(d.firstOrNull()?.t ?: 0L, jetzt, tage.intValue, if (eigen.value) von.longValue else null)
    fun endOf(jetzt: Long): Long = RueckblickZeitraum.endOf(jetzt, if (eigen.value) bis.longValue else null)
}

@Composable
private fun rememberRbPeriod(): RbZeit {
    val tage = rememberSaveable { mutableIntStateOf(1826) }
    val eigen = rememberSaveable { mutableStateOf(false) }
    val von = rememberSaveable { mutableLongStateOf(0L) }
    val bis = rememberSaveable { mutableLongStateOf(0L) }
    return remember(tage, eigen, von, bis) { RbZeit(tage, eigen, von, bis) }
}

// Timeline as with the price chart: lengths according to the available history, max always, on the right the custom period.
@Composable
private fun ReviewPeriodPicker(d: List<Candle>, zeit: RbZeit) {
    val geschichte = (System.currentTimeMillis() - d.first().t) / Zeitraum.TAG
    val angebot = RueckblickZeitraum.offerOf(geschichte)
    val gewaehlt = if (zeit.tage.intValue in angebot) zeit.tage.intValue else 0
    var dialog by remember { mutableStateOf(false) }
    Text(S.widgetZeitraum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp))
    TimeBar(
        angebot.map { S.pvRange(it) }, selected = if (zeit.eigen.value) -1 else angebot.indexOf(gewaehlt),
        onSelect = { zeit.tage.intValue = angebot[it]; zeit.eigen.value = false },
        modifier = Modifier.padding(horizontal = 12.dp),
        trailing = { PeriodButton(zeit.eigen.value) { dialog = true } },
    )
    if (dialog) DateRangeDialog(zeit.von.longValue, zeit.bis.longValue, onDismiss = { dialog = false }) { v, b ->
        zeit.von.longValue = minOf(v, b); zeit.bis.longValue = maxOf(v, b); zeit.eigen.value = true; dialog = false
    }
}

// Review and comparison below the chart of the security page (0.77): the same content as in the sheet, without the name.
@Composable
internal fun EmbeddedReview(state: AppState, symbol: String, name: String) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) { ReviewTab(state, symbol, name, eingebettet = true) }
}

// Lump sum and savings plan as two swipeable pages with a pill. The tab loads prices and dividends
// once and keeps the selection and selection sheet of the comparison targets for both pages (5.96).
@Composable
private fun ReviewTab(state: AppState, symbol: String, name: String, eingebettet: Boolean = false) {
    val pager = rememberPagerState(initialPage = 0) { 2 }
    val scope = rememberCoroutineScope()
    val titel = listOf(S.wzEinmal, S.copyMonthly)
    var zieleText by rememberSaveable(symbol) { mutableStateOf(VergleichZiele.start(symbol).joinToString("\n")) }
    val ziele = zieleText.lines().filter { it.isNotBlank() }
    // The explanations are shown as the core line „historisch und hypothetisch“ with info icon below the result of each page
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp)) {
        Text(S.wzRueckblick, style = if (eingebettet) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
        if (!eingebettet) Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(8.dp))
    val tageskurse = rememberDaily(state, symbol)
    if (showsOffline(tageskurse)) return
    val daily = tageskurse.kerzen
    val divs = rememberDividends(state, symbol)
    fun setTo(neu: List<String>) {
        zieleText = neu.joinToString("\n")
        VergleichZiele.zuletzt = neu
    }
    // Total return candles as the basis for the rules of the strategy lab; the world index ETF accumulates itself
    val basis = remember(daily, divs) { if (daily != null && (divs != null || symbol == WORLD_ETF)) withDistributions(daily, divs, symbol) else null }
    val daten = rememberComparisonData(state, ziele, basis)
    var blatt by rememberSheetOpen("ToolsSheet:blatt#1")
    TrackingTabs(2, pager, { titel[it] }) { scope.launch { pager.animateScrollToPage(it) } }
    // Pages load lazily as with the sheet's other pagers; the selection stays stored per page
    HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().mouseSwipe(pager), verticalAlignment = Alignment.Top) { page ->
        Column(Modifier.fillMaxWidth()) {
            if (page == 0) LumpSumTool(state, symbol, daily, divs, ziele, daten, { setTo(ziele - it) }, { blatt = true })
            else SavingsPlanTool(state, symbol, daily, divs, ziele, daten, { setTo(ziele - it) }, { blatt = true })
        }
    }
    if (blatt) ComparisonTargetSheet(
        state, ziele,
        // the stock itself and benchmarks with the same security are not a comparison target
        setOf("a:$symbol") + Portfolioverlauf.MASSSTAEBE.filter { it.symbol == symbol }.map { "m:" + it.id },
        max = Vergleichsrechnung.MAX_ZIELE, laborSymbol = symbol,
        onDismiss = { blatt = false },
        onToggle = { k -> setTo(if (k in ziele) ziele - k else if (ziele.size >= Vergleichsrechnung.MAX_ZIELE) ziele else ziele + k) },
    )
}

// Lump sum in retrospect

@Composable
private fun LumpSumTool(
    state: AppState, symbol: String, daily: List<Candle>?, divs: List<MarketApi.DividendEvent>?,
    ziele: List<String>, daten: Map<String, VergleichZiele.Daten>, onZiele: (String) -> Unit, onVergleichen: () -> Unit,
) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    var amount by rememberSaveable { mutableDoubleStateOf(1_000.0) }
    val zeit = rememberRbPeriod()
    if (showsNoData(daily)) return
    // Wait for dividends, otherwise the curve briefly shows the undistorted price return
    if (symbol != WORLD_ETF && divs == null) { Note(S.toolLoading); return }
    val d = daily!!
    // The selection is in round numbers of the display currency; computation uses the euro equivalent
    ChoiceRow(S.amount, listOf(500.0, 1_000.0, 5_000.0, 10_000.0).map { Fmt.rounded(it, 0) to it }, amount) { amount = it }
    val betrag = Fmt.eurosFromInput(amount)
    ReviewPeriodPicker(d, zeit)
    val dg = withDistributions(d, divs, symbol)
    val jetzt = System.currentTimeMillis()
    val gewuenscht = zeit.startOf(d, jetzt)
    val bisMax = zeit.endOf(jetzt)
    val ok = loadedTargets(ziele, daten)
    val reihen = listOf(dg.map { it.t to it.close }) + ok.mapNotNull { daten[it]?.reihe }
    // Without a common period of at least MIN_TAGE only the stock is computed; the targets show „zu kurzer Verlauf“
    val gemeinsam = Vergleichsrechnung.sharedPart(reihen, gewuenscht, bisMax)
    val sp = gemeinsam ?: Vergleichsrechnung.Spanne(gewuenscht, bisMax)
    // Reinvestment of dividends starts on the purchase day: purchase price and number of units are the real ones, not ones
    // scaled up by dividends paid out earlier
    val dgAb = distributionsSincePurchase(d, divs, symbol, sp.von, dg)
    val r = Analysis.lumpSum(
        dgAb.filter { it.t <= sp.bis }, betrag, sp.von,
        if (sp.bis >= jetzt) priceWithDistributions(d, dgAb, quotes[symbol]?.price) else null, sp.bis,
    ) ?: run { Note(S.toolNoData); return }
    val stueckHeute = sharesAtEnd(r.value, d, quotes[symbol]?.price, sp.bis, jetzt)
    // each target buys on the same day as the stock
    val e = if (gemeinsam == null) emptyList() else ok.mapNotNull { k ->
        val reihe = daten[k]?.reihe ?: return@mapNotNull null
        Vergleichsrechnung.lumpSumResult(reihe, betrag, Vergleichsrechnung.Spanne(r.start.t, sp.bis))?.let { k to it }
    }
    val signal = LocalSignal.current
    Spacer(Modifier.height(8.dp))
    ComparisonChart(
        linien = listOf(Linie(Symbols.name(symbol), r.path, FARBE_AKTIE)) +
            e.map { (k, x) -> Linie(VergleichZiele.name(state, k), x.path, Kategorie.colorFor(ziele.indexOf(k) + 1)) },
        format = { Fmt.parseEuroAmount(it, 0) },
        hoehe = 190.dp,
        nullLinie = betrag,
        wertText = { Fmt.parseEuroAmount(it) },
        zusatz = { _, _, v -> signed((v / betrag - 1) * 100) to signal.forChange(v - betrag) },
    )
    TargetChips(state, ziele, daten, onZiele, onVergleichen)
    KeyValueRow(S.toolBoughtOn(Fmt.date(r.start.t), Fmt.priceEuro(r.start.close)), "${Fmt.qty(r.units)} ${S.pieces}")
    KeyValueRow(S.importValueToday, Fmt.parseEuroAmount(r.value), hint = app.tryfolio.engine.Runde8bLogik.hasDividendEffect(d.lastOrNull()?.close, dgAb.lastOrNull()?.close).takeIf { it }?.let { app.tryfolio.i18n.Runde8bTexte.t("rb.mitDiv", Fmt.qty(stueckHeute)) })
    KeyValueRow(S.result, "${Fmt.signedEuro(r.gain)}  ${signed(r.pct)}", valueColor = signal.forChange(r.gain))
    r.perYear?.let { KeyValueRow(S.toolPerYear, signed(it)) }
    KeyValueRow(S.maxDrawdown, Fmt.signedPct(-abs(r.maxDrawdown)))
    if (ziele.isNotEmpty()) TargetRows(
        state, ziele, daten,
        { k -> e.firstOrNull { it.first == k }?.second?.let { p -> Triple(p.value, p.pct, p.gain) } },
        S.vgPeriod(Fmt.date(r.start.t), if (sp.bis >= jetzt) S.vgHeute else Fmt.date(sp.bis)),
        if (gemeinsam == null) null else limitingSeriesText(state, symbol, ok, reihen, gewuenscht, sp.von),
    )
    NoteInfo(noteFor(S.toolNoCosts, ziele), kurz = infoNoteText("hist"))
}

// Savings plan in retrospect

@Composable
private fun SavingsPlanTool(
    state: AppState, symbol: String, daily: List<Candle>?, divs: List<MarketApi.DividendEvent>?,
    ziele: List<String>, daten: Map<String, VergleichZiele.Daten>, onZiele: (String) -> Unit, onVergleichen: () -> Unit,
) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    var monthly by rememberSaveable { mutableDoubleStateOf(100.0) }
    val zeit = rememberRbPeriod()
    if (showsNoData(daily)) return
    // Wait for dividends, otherwise the curve briefly shows the undistorted price return
    if (symbol != WORLD_ETF && divs == null) { Note(S.toolLoading); return }
    val d = daily!!
    ChoiceRow(S.toolMonthly, listOf(25.0, 50.0, 100.0, 250.0, 500.0).map { Fmt.rounded(it, 0) to it }, monthly) { monthly = it }
    val rate = Fmt.eurosFromInput(monthly)
    ReviewPeriodPicker(d, zeit)
    val dg = withDistributions(d, divs, symbol)
    val jetzt = System.currentTimeMillis()
    val gewuenscht = zeit.startOf(d, jetzt)
    val bisMax = zeit.endOf(jetzt)
    // common period so that every line gets the same months and instalments
    val ok = loadedTargets(ziele, daten)
    val reihen = listOf(dg.map { it.t to it.close }) + ok.mapNotNull { daten[it]?.reihe }
    // Without a common period of at least MIN_TAGE only the stock is computed; the targets show „zu kurzer Verlauf“
    val gemeinsam = Vergleichsrechnung.sharedPart(reihen, gewuenscht, bisMax)
    val sp = gemeinsam ?: Vergleichsrechnung.Spanne(gewuenscht, bisMax)
    // Reinvestment from the first purchase so that purchase prices and numbers of units are the real ones
    val dgAb = distributionsSincePurchase(d, divs, symbol, sp.von, dg)
    val r = Analysis.savingsPlan(
        dgAb.filter { it.t <= sp.bis }, rate, sp.von,
        if (sp.bis >= jetzt) priceWithDistributions(d, dgAb, quotes[symbol]?.price) else null, sp.bis,
        roh = d,
    ) ?: run { Note(S.toolNoData); return }
    val stueckHeute = sharesAtEnd(r.value, d, quotes[symbol]?.price, sp.bis, jetzt)
    val e = if (gemeinsam == null) emptyList() else ok.mapNotNull { k ->
        val reihe = daten[k]?.reihe ?: return@mapNotNull null
        Vergleichsrechnung.savingsPlanResult(reihe, rate, sp)?.let { k to it }
    }
    val signal = LocalSignal.current
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Spacer(Modifier.height(8.dp))
    ComparisonChart(
        linien = listOf(Linie(Symbols.name(symbol), r.path, FARBE_AKTIE)) +
            e.map { (k, x) -> Linie(VergleichZiele.name(state, k), x.path, Kategorie.colorFor(ziele.indexOf(k) + 1)) } +
            listOf(Linie(S.toolInvested, r.investedPath, grey)),
        format = { Fmt.parseEuroAmount(it, 0) },
        hoehe = 190.dp,
        wertText = { Fmt.parseEuroAmount(it) },
        // Change relative to the amount paid in up to then; the deposit line has none
        zusatz = { l, t, v ->
            val eingezahlt = priceAtDay(r.investedPath, t)
            if (l.farbe == grey || eingezahlt == null || eingezahlt <= 0) null
            else signed((v / eingezahlt - 1) * 100) to signal.forChange(v - eingezahlt)
        },
    )
    TargetChips(state, ziele, daten, onZiele, onVergleichen)
    KeyValueRow(S.toolInvested, Fmt.parseEuroAmount(r.invested))
    KeyValueRow(S.toolExecutions, r.executions.toString())
    KeyValueRow(S.importValueToday, Fmt.parseEuroAmount(r.value), hint = app.tryfolio.engine.Runde8bLogik.hasDividendEffect(d.lastOrNull()?.close, dgAb.lastOrNull()?.close).takeIf { it }?.let { app.tryfolio.i18n.Runde8bTexte.t("rb.mitDiv", Fmt.qty(stueckHeute)) })
    KeyValueRow(S.result, "${Fmt.signedEuro(r.gain)}  ${signed(r.pct)}", valueColor = signal.forChange(r.gain))
    r.perYear?.let { KeyValueRow(S.toolPerYearMoneyWeighted, signed(it)) }
    KeyValueRow(S.toolAverageCost, Fmt.priceEuro(r.averageCost))
    if (ziele.isNotEmpty()) TargetRows(
        state, ziele, daten,
        { k -> e.firstOrNull { it.first == k }?.second?.let { p -> Triple(p.value, p.pct, p.gain) } },
        S.vgPeriod(Fmt.date(sp.von), if (sp.bis >= jetzt) S.vgHeute else Fmt.date(sp.bis)),
        if (gemeinsam == null) null else limitingSeriesText(state, symbol, ok, reihen, gewuenscht, sp.von),
    )
    NoteInfo(noteFor(if (ziele.isEmpty()) S.vgPlanNote else S.vgPlanNote + "\n" + S.vgGleicheRaten, ziele), kurz = infoNoteText("hist"))
}

// Targets with sufficient history for the common period.
private fun loadedTargets(ziele: List<String>, daten: Map<String, VergleichZiele.Daten>): List<String> =
    ziele.filter { k -> daten[k]?.let { d -> Vergleichsrechnung.status(d.reihe, d.geschaefte) == Vergleichsrechnung.Status.OK } == true }

// Note on the series that pushes the common period back (index 0 is the stock).
private fun limitingSeriesText(state: AppState, symbol: String, ok: List<String>, reihen: List<List<Pair<Long, Double>>>, gewuenscht: Long, von: Long): String? {
    val b = Vergleichsrechnung.limitingSeries(reihen, gewuenscht) ?: return null
    return S.vgShorter(if (b == 0) Symbols.name(symbol) else VergleichZiele.name(state, ok[b - 1]), Fmt.date(von))
}

// Closing note: world note with MSCI, currency note for portfolio, person and investor histories,
// lab note for rules from the strategy lab.
private fun noteFor(grund: String, ziele: List<String>): String {
    val teile = grund.split("\n").toMutableList()
    if ("m:msci" in ziele) teile += S.toolWorldNote
    if (ziele.any { it.startsWith("d:") || it.startsWith("i:") || it.startsWith("k:") || it.startsWith("n:") || it.startsWith("r:") }) teile += S.vgWaehrungHinweis
    if (ziele.any { it.startsWith("l:") }) teile += S.vgLaborHinweis
    return teile.joinToString("\n") { "• $it" }
}

// Selected targets as chips to remove, followed by the button for selection.
@Composable
internal fun TargetChips(state: AppState, ziele: List<String>, daten: Map<String, VergleichZiele.Daten>, onZiele: (String) -> Unit, onVergleichen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalMouseScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        ziele.forEachIndexed { i, k ->
            TargetChip(Kategorie.colorFor(i + 1), VergleichZiele.name(state, k) + (if (k !in daten) " …" else "")) { onZiele(k) }
        }
        Chip("+ " + S.pvCompare, active = false) { onVergleichen() }
    }
}

// Period of the comparisons and one row per target: value and percent as for the stock, otherwise the reason.
@Composable
private fun TargetRows(
    state: AppState, ziele: List<String>, daten: Map<String, VergleichZiele.Daten>,
    wert: (String) -> Triple<Double, Double, Double>?, zeitraum: String, kuerzer: String?,
) {
    val signal = LocalSignal.current
    Text(
        zeitraum + (kuerzer?.let { " " + it } ?: ""),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
    )
    ziele.forEachIndexed { i, k ->
        val dat = daten[k]
        var text = S.vgLaedt
        var farbe: Color? = null
        if (dat != null) when (Vergleichsrechnung.status(dat.reihe, dat.geschaefte)) {
            Vergleichsrechnung.Status.OK -> {
                val w = wert(k)
                if (w == null) text = S.vgZuKurz
                else { text = "${Fmt.parseEuroAmount(w.first)}  ${signed(w.second)}"; farbe = signal.forChange(w.third) }
            }
            Vergleichsrechnung.Status.KEINE_DATEN -> text = S.vgKeineDaten
            Vergleichsrechnung.Status.ZU_KURZ -> text = S.vgZuKurz
            Vergleichsrechnung.Status.ZU_WENIG_GESCHAEFTE -> text = S.vgTrades(dat.geschaefte ?: 0)
        }
        TargetRow(Kategorie.colorFor(i + 1), VergleichZiele.name(state, k), text, farbe)
    }
}

// Volatility and drawdowns

// In the card „Rendite und Risiko“ (5.91); volatility is in the metrics.
@Composable
internal fun RiskTool(state: AppState, symbol: String, kompakt: Boolean = false) {
    // Volatility, drawdown and days with a gain on the total return (with dividends), like the rows above in the card
    val tageskurse = rememberDaily(state, symbol, gesamtrendite = true)
    val daily = tageskurse.kerzen
    val world = rememberDaily(state, WORLD_ETF, gesamtrendite = true).kerzen
    // -1 = nothing selected yet: the longest period, matching the rows above, which compute over all prices
    var period by remember { mutableIntStateOf(-1) }
    if (showsOffline(tageskurse)) return
    if (showsNoData(daily)) return
    val d = daily!!
    val options = periodOptions(d)
    val chosen = if (options.any { it.second == period }) period else options.lastOrNull()?.second ?: 0
    ToolPeriodChoice(S.widgetZeitraum, options, chosen) { period = it }
    val tradingDays = if (Symbols.typeOf(symbol) == AssetType.CRYPTO) 365 else 252
    val from = startFor(d, chosen)
    val r = Analysis.risk(d, from, tradingDays) ?: run { Note(S.toolNoData); return }
    val w = world?.takeIf { symbol != WORLD_ETF && it.isNotEmpty() }?.let { Analysis.risk(it, from, 252) }
    val signal = LocalSignal.current
    Spacer(Modifier.height(8.dp))
    HistoryDiagram(r.drawdownPath, signal.down, { Fmt.signedPct(it, 1) }, Modifier.padding(horizontal = 20.dp), fuellen = true)
    // In the card „Rendite und Risiko“ drawdown and recovery are already above
    if (!kompakt) {
        KeyValueRow(S.maxDrawdown, Fmt.signedPct(-abs(r.maxDrawdown)))
        w?.let { KeyValueRow(S.toolWorldEtfShort, Fmt.signedPct(-abs(it.maxDrawdown))) }
        KeyValueRow(S.toolDrawdownPeriod, S.toolDrawdownRange(Fmt.date(r.peakAt), Fmt.date(r.troughAt)))
        KeyValueRow(S.toolRecovered, r.recoveredAt?.let { Fmt.date(it) } ?: S.toolNotRecovered)
    }
    r.worstDay?.let { KeyValueRow(S.toolWorstDay, signed(it.second), valueColor = signal.down, hint = Fmt.date(it.first)) }
    r.bestDay?.let { KeyValueRow(S.toolBestDay, signed(it.second), valueColor = signal.up, hint = Fmt.date(it.first)) }
    KeyValueRow(S.toolUpDays, Fmt.pct(r.upDays, 0))
    if (!kompakt) Erklaerung(S.toolRiskNote)
}

// Fair value

@Composable
internal fun FairValueTool(state: AppState, symbol: String, profile: MarketApi.Profile?, kgvSchnitt: Double? = null) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val fxKurse by state.market.fxKurse.collectAsStateWithLifecycle()
    val q = quotes[symbol]
    // Defaults like the page's valuation row: previous (otherwise expected) earnings growth, ten years, P/E of the
    // industry or 15, 8 % return. They apply as long as nothing is selected.
    var branche by remember(symbol) { mutableStateOf<Double?>(null) }
    LaunchedEffect(symbol) { branche = sectorPe(state, symbol) }
    var growthWahl by remember(symbol) { mutableStateOf<Float?>(null) }
    var years by remember { mutableIntStateOf(Bewertungsblick.JAHRE) }
    var exitWahl by remember(symbol) { mutableStateOf<Float?>(null) }
    var required by remember { mutableDoubleStateOf(Bewertungsblick.RENDITE) }
    if (q == null || profile == null || q.price <= 0) { Note(S.toolNoData); return }
    // Price in the trading currency; EPS from price and P/E as in the valuation row, so that it is in
    // the same currency as the price. Display in the app's currency.
    val handel = q.nativePrice > 0
    val nativePrice = if (handel) q.nativePrice else q.price
    val waehrung = if (handel) q.nativeCurrency else "EUR"
    // With an earnings spike the valuation row also computes with the P/E on the average earnings (kgvSchnitt)
    val kgvBasis = kgvSchnitt?.takeIf { it > 0 } ?: Bewertungsblick.priceEarningsOrNull(profile.trailingPe, q.peRatio)
    val eps = kgvBasis?.let { nativePrice / it } ?: profile.eps
    if (eps <= 0) { Note(S.toolNoData); return }
    val ziel = Fmt.anzeigeWaehrung
    val seite = remember(ziel, fxKurse) { SeitenWaehrung(ziel, fxKurse) }
    val lage = remember(profile, q.peRatio, branche) { assessValuation(profile, q, branche) }
    // Start value is the growth of the valuation row priced into the price: the fair value is then at the price and the
    // calculator does not start with a buy signal. Without this result the previous or expected growth.
    val startWachstum = kgvBasis?.let { ReverseDcf.exactImpliedGrowth(it, Bewertungsblick.targetPe(branche), dividendenrendite = profile.dividendYield) }
    val growth = growthWahl ?: (startWachstum?.toDouble() ?: lage?.let { Bewertungsblick.growthAssumption(it.bisher ?: it.erwartet) } ?: 10.0).toFloat()
    val exitPe = exitWahl ?: Bewertungsblick.targetPe(branche).toFloat()
    SliderRow(S.toolGrowth, Fmt.pct(growth.toDouble(), 0), growth, 0f..25f, 1f) { growthWahl = it }
    ChoiceRow(S.widgetZeitraum, listOf(5, 10).map { S.toolYearsShort(it) to it }, years) { years = it }
    SliderRow(S.toolExitPe, Fmt.num(exitPe.toDouble(), 0) + "×", exitPe, 8f..35f, 1f) { exitWahl = it }
    ChoiceRow(S.toolRequired, listOf(6.0, 8.0, 10.0, 12.0).map { Fmt.pct(it, 0) to it }, required) { required = it }
    val r = Analysis.fairValue(eps, nativePrice, growth.toDouble(), years, exitPe.toDouble(), required, profile.dividendYield) ?: run { Note(S.toolNoData); return }
    Spacer(Modifier.height(10.dp))
    KeyValueRow(S.toolEpsNow, seite.priceFor(eps, waehrung))
    KeyValueRow(S.toolPeNow, Fmt.num(r.peNow, 1))
    KeyValueRow(S.toolEpsIn(years), seite.priceFor(r.epsFuture, waehrung))
    KeyValueRow(S.toolPriceIn(years), seite.priceFor(r.priceFuture, waehrung))
    // Fair value against current price as two bars on the same scale
    val skala = maxOf(r.fair, nativePrice).takeIf { it > 0 } ?: 1.0
    ShareBar(S.toolFairToday, seite.priceFor(r.fair, waehrung), r.fair / skala, AnteilsFarben.sequenceOf(0))
    ShareBar(
        S.toolCurrentPrice,
        seite.priceFor(nativePrice, waehrung) + "  " + if (r.premium >= 0) S.toolAbove(Fmt.pct(r.premium, 0)) else S.toolBelow(Fmt.pct(abs(r.premium), 0)),
        nativePrice / skala, LocalSignal.current.forChange(-r.premium),
    )
    KeyValueRow(S.toolImpliedReturn, signed(r.impliedReturn))
    if (r.dividenden > 0) KeyValueRow(app.tryfolio.i18n.Runde8bTexte.t("fv.dividenden", years.toString()), seite.priceFor(r.dividenden, waehrung))
    Erklaerung(S.toolFairNote)
    ToolNote(Korrektur081Texte.t("keine"))
}

// Position size

@Composable
private fun PositionSizeTool(state: AppState, symbol: String, onOrder: ((stueck: Double, stopp: Double, ziel: Double) -> Unit)? = null) {
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val account by state.account.collectAsStateWithLifecycle()
    // [0.78] Own rules as default: maximum loss per trade and highest share of a position
    val regeln = account.depotRegeln
    val risiken = listOf(0.5, 1.0, 2.0, 3.0)
    val anteile = listOf(0.0, 10.0, 20.0, 30.0, 50.0)
    var risk by remember { mutableDoubleStateOf(regeln.maxVerlustGeschaeft.takeIf { it in risiken } ?: 1.0) }
    var stop by remember { mutableDoubleStateOf(8.0) }
    var maxAnteil by remember { mutableDoubleStateOf(regeln.maxPosition.takeIf { it in anteile } ?: 0.0) }
    var zielMal by remember { mutableDoubleStateOf(0.0) }
    val price = quotes[symbol]?.price ?: 0.0
    if (price <= 0 || valuation.total <= 0) { Note(S.toolNoData); return }
    ChoiceRow(S.toolRiskPerTrade, risiken.map { Fmt.pct(it, if (it % 1.0 == 0.0) 0 else 1) to it }, risk) { risk = it }
    ChoiceRow(S.toolStopDistance, listOf(3.0, 5.0, 8.0, 10.0, 15.0, 20.0).map { Fmt.pct(it, 0) to it }, stop) { stop = it }
    ChoiceRow(S.ri("anteil"), anteile.map { (if (it == 0.0) S.thAus else Fmt.pct(it, 0)) to it }, maxAnteil) { maxAnteil = it }
    ChoiceRow(S.ri("ziel"), listOf(0.0, 1.0, 1.5, 2.0, 3.0).map { (if (it == 0.0) S.thAus else S.ri("zielMal", listOf(Fmt.num(it, if (it % 1.0 == 0.0) 0 else 1)))) to it }, zielMal) { zielMal = it }
    val whole = Symbols.typeOf(symbol) != AssetType.CRYPTO
    // Smallest value out of maximum loss, share of the portfolio and balance after the buffer of one's own rule
    val bisher = valuation.positions.filter { it.key == symbol }.sumOf { it.value }
    val r = Risikoregeln.sizeFor(valuation.total, price, risk, stop, maxAnteil, bisher, account.frei, regeln.minBargeld, whole) ?: run { Note(S.toolNoData); return }
    Spacer(Modifier.height(10.dp))
    KeyValueRow(S.toolDepotValue, Fmt.parseEuroAmount(valuation.total))
    KeyValueRow(S.toolStopPrice, Fmt.priceEuro(r.stoppKurs))
    TrendStop(state, symbol, price) { stop = it }
    AtrStop(state, symbol, price) { stop = it }
    KeyValueRow(S.toolLossPerUnit, Fmt.priceEuro(r.verlustJeStueck))
    KeyValueRow(S.toolMaxLoss, Fmt.parseEuroAmount(r.hoechstverlust))
    KeyValueRow(
        S.piecesLabel, Fmt.qty(r.stueck),
        hint = if (r.grenze == Risikoregeln.Grenze.BARGELD && regeln.minBargeld > 0) S.ri("grenze.PUFFER", listOf(Fmt.pct(regeln.minBargeld, 0))) else S.ri("grenze." + r.grenze.name),
    )
    // [0.75] A single unit already risks more than allowed: that is shown, with the risk of one unit
    if (r.einStueckZuViel) Note(
        if (r.grenze == Risikoregeln.Grenze.RISIKO) S.toolOneShareTooMany(Fmt.priceEuro(r.verlustJeStueck), Fmt.parseEuroAmount(r.hoechstverlust)) else S.ri("zuViel." + r.grenze.name),
    )
    KeyValueRow(S.toolCapital, Fmt.parseEuroAmount(r.kapital))
    ShareBar(S.toolDepotShare, Fmt.pct(r.anteil, 0), r.anteil / 100.0, AnteilsFarben.sequenceOf(0))
    // [0.78] Target as a multiple of the risk, with the hit rate needed to break even
    val ziel = if (zielMal > 0) Risikoregeln.targetOf(price, r.stoppKurs, zielMal) else null
    if (ziel != null) {
        KeyValueRow(S.ri("ziel"), Fmt.priceEuro(ziel), hint = Risikoregeln.breakEvenHitRate(zielMal)?.let { S.ri("crvZeile", listOf(Fmt.num(zielMal, 1), Fmt.pct(it * 100.0, 0))) })
        Erklaerung(S.ri("quoteHinweis"))
    }
    Erklaerung(S.toolPositionNote)
    if (onOrder != null && r.stueck > 0) NavRow(S.st("op.vorbereiten")) { onOrder(r.stueck, r.stoppKurs, ziel ?: 0.0) }
}

// Sale with tax

@Composable
private fun SellTaxTool(state: AppState, symbol: String, onSteuer: (() -> Unit)?) {
    val account by state.account.collectAsStateWithLifecycle()
    val pos = account.positions.firstOrNull { it.key == symbol && it.derivative == null } ?: run { Note(S.toolNoData); return }
    var share by rememberSaveable { mutableDoubleStateOf(100.0) }
    ChoiceRow(S.toolSellShare, listOf(25.0, 50.0, 75.0, 100.0).map { Fmt.pct(it, 0) to it }, share) { share = it }
    val qty = if (share >= 100.0) pos.qty else pos.qty * share / 100.0
    val tx = state.previewSell(pos.key, qty) ?: run { Note(S.toolNoData); return }
    val signal = LocalSignal.current
    Spacer(Modifier.height(10.dp))
    KeyValueRow(S.piecesLabel, Fmt.qty(qty))
    KeyValueRow(S.toolSellPrice, Fmt.priceEuro(tx.price))
    // [0.90] In a foreign currency: purchase value at the rate of the purchase days (VerkaufTagKurs), proceeds at today's rate
    val verkaufSettings by state.settingsFlow.collectAsStateWithLifecycle()
    val fx = app.tryfolio.engine.VerkaufTagKurs.previewOf(pos, tx, verkaufSettings.kostenbasisMethode)
    val gewinnAnzeige = fx?.realisiert ?: tx.realized
    KeyValueRow(S.toolProceeds, Fmt.parseEuroAmount(fx?.erloes ?: (tx.qty * tx.price)))
    KeyValueRow(S.importCostBasis, Fmt.parseEuroAmount(fx?.kosten ?: (tx.qty * tx.price - tx.realized)))
    KeyValueRow(S.toolRealized, Fmt.signedEuro(gewinnAnzeige), valueColor = signal.forChange(gewinnAnzeige))
    val erloes = tx.qty * tx.price
    if (tx.tax > 0 && erloes > 0) ShareBar(S.taxSection, Fmt.parseEuroAmount(-tx.tax), tx.tax / erloes, signal.down)
    else if (tx.tax < 0) KeyValueRow(app.tryfolio.i18n.Runde10aTexte.t("tax.erstattung"), Fmt.signedEuro(-tx.tax), valueColor = signal.forChange(1.0), hint = app.tryfolio.i18n.Runde10aTexte.t("tax.erstattung.hint"))
    else KeyValueRow(S.taxSection, Fmt.parseEuroAmount(-tx.tax))
    KeyValueRow(S.feeLabel, Fmt.parseEuroAmount(-tx.fee))
    KeyValueRow(S.docCredit, Fmt.parseEuroAmount(tx.amount - tx.fee))
    // The calculation of the tax (holding period, loss pot, allowance) is also behind the info icon: gain times rate alone is not correct
    Erklaerung((if (tx.tax > 0 && tx.realized > 0) app.tryfolio.i18n.Runde10aTexte.t("tax.rechenweg") + "\n\n" else "") + saleTaxNote())
    if (onSteuer != null) NavRow(S.taxOverview, onClick = onSteuer)
}
