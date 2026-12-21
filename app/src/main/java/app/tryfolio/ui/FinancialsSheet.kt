package app.tryfolio.ui

import app.tryfolio.plattform.mouseSwipe
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.DividendenUeberblick
import app.tryfolio.engine.FinanzTabelle
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.launch
import kotlin.math.abs

// Financials: revenue and earnings per year or quarter as bars, below it profit and loss, margins, balance sheet,
// cash flow and the quarterly EPS. Annual and Quarter are two pages to swipe; the pills follow.
// With seite the amounts are in the currency in which the security page currently shows prices (5.92).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinancialsSheet(
    name: String, p: MarketApi.Profile, seite: SeitenWaehrung? = null, guv: app.tryfolio.engine.Sankey.Guv? = null,
    jahre: List<app.tryfolio.engine.Qualitaet.Jahr> = emptyList(),
    dividende: app.tryfolio.engine.DividendenUeberblick.Werte? = null, stueck: Double? = null,
    zusatz: (@Composable () -> Unit)? = null, state: app.tryfolio.AppState? = null, kapital: app.tryfolio.engine.Kapitalverwendung.Ergebnis? = null,
    symbol: String? = null, boersenwert: Double? = null, onDismiss: () -> Unit,
) {
    val ccy = p.financialCurrency.ifBlank { "" }
    val umrSeite = seite ?: SeitenWaehrung(ccy, emptyMap())
    // A tap on the currency below the title switches the sheet's amounts through the currencies the app can convert into (3711)
    val moegliche = remember(umrSeite, ccy) {
        listOf(umrSeite.ziel, ccy, "EUR", "USD").filter { it.isNotBlank() }.distinct().filter { umrSeite.nach(it).convertAmount(1.0, ccy).second == it }
    }
    var wahl by rememberSaveable { mutableStateOf<String?>(null) }
    val umr = wahl?.takeIf { it in moegliche }?.let { umrSeite.nach(it) } ?: umrSeite
    val gezeigt = umr.convertAmount(1.0, ccy).second
    val pager = rememberPagerState(initialPage = 0) { 2 }
    val scope = rememberCoroutineScope()
    // Earnings and revenue per year from the annual statements where the source's chart differs (as on the security page)
    val pAbgeglichen = remember(p, jahre) { app.tryfolio.market.ProfilPlausibel.reconcileFiscalYears(p, jahre) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(S.financials, style = MaterialTheme.typography.headlineLarge)
                DotSeparatedText(
                    name + if (gezeigt.isNotBlank()) "  " + S.reportingCurrency(gezeigt) else "", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (moegliche.size > 1) Modifier.clickable {
                        val i = moegliche.indexOf(gezeigt)
                        wahl = moegliche[(i + 1) % moegliche.size]
                    } else Modifier,
                )
            }
            TrackingTabs(2, pager, titel = { if (it == 0) S.yearly else S.quarterly }, modifier = Modifier.padding(vertical = 14.dp)) {
                scope.launch { pager.animateScrollToPage(it) }
            }
            // [0.77] Explain assistant: explains the page currently shown (years or quarters)
            if (state != null) ExplainButton(state, { app.tryfolio.engine.Erklaerer.financialsContext(name, p, pager.currentPage == 1) }, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
            HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.fillMaxWidth().weight(1f, fill = false).mouseSwipe(pager)) { page ->
                SubcategoryContent {
                    FinancialsPage(pAbgeglichen, quarterly = page == 1, ccy = ccy, umr = umr, guv = if (page == 0) guv else null, jahre = if (page == 0) jahre else emptyList(), cfJahre = jahre,
                        dividende = if (page == 0) dividende else null, stueck = if (page == 0) stueck else null,
                        zusatz = if (page == 0) zusatz else null, kapital = if (page == 0) kapital else null, boersenwert = boersenwert,
                        state = state, symbol = symbol, name = name)
                }
            }
        }
    }
}

// Explanation for a label, if there is a text (0.68).
private fun explanationOf(label: String): String? = S.metricExplanation(label) ?: S.finExplanation(label)

// Expanded explanatory text below a line.
@Composable
private fun ExplainableText(text: String, modifier: Modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp)) {
    BulletText(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

// Metric line that shows its explanation on tap (0.68).
@Composable
private fun ExplainableRow(label: String, value: String, erklaert: String = label) {
    var offen by rememberSaveable(label) { mutableStateOf(false) }
    val text = explanationOf(erklaert)
    Column {
        KeyValueRow(label, value, onClick = if (text != null) ({ offen = !offen }) else null)
        if (offen && text != null) ExplainableText(text)
    }
}

// Year-over-year change (YoY) with drawn direction triangle and signal color; a missing value shows „–“.
@Composable
private fun ExplainableYoyRow(label: String, yoy: Double?, leer: String, erklaert: String = label) {
    if (yoy == null) {
        ExplainableRow(label, leer, erklaert)
        return
    }
    var offen by rememberSaveable("yoy-$label") { mutableStateOf(false) }
    val text = explanationOf(erklaert)
    Column {
        Row(
            Modifier.fillMaxWidth().then(if (text != null) Modifier.clickable { offen = !offen } else Modifier).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            MetricValue(yoy, Fmt.pct(abs(yoy), 1), style = MaterialTheme.typography.bodyMedium)
        }
        if (offen && text != null) ExplainableText(text)
    }
}

// Growth line with drawn triangle; a tap shows the explanation.
@Composable
private fun ExplainableGrowth(label: String, wachstum: Double) {
    var offen by rememberSaveable(label) { mutableStateOf(false) }
    val text = explanationOf(label)
    Column {
        Row(
            Modifier.fillMaxWidth().then(if (text != null) Modifier.clickable { offen = !offen } else Modifier).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The source reports the growth of the last quarter versus the prior-year quarter: the reference is stated below
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(app.tryfolio.i18n.Runde19Texte.t("bezug.vjq"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            MetricValue(wachstum, Fmt.pct(abs(wachstum), 1), style = MaterialTheme.typography.bodyMedium)
        }
        if (offen && text != null) ExplainableText(text)
    }
}

// Metric with share bar (anteil from 0 to 1); a tap shows the explanation.
@Composable
private fun ExplainableBar(label: String, wert: String, anteil: Double, farbe: Color) {
    var offen by rememberSaveable(label) { mutableStateOf(false) }
    val text = explanationOf(label)
    Column {
        ShareBar(label, wert, anteil, farbe, onClick = if (text != null) ({ offen = !offen }) else null)
        if (offen && text != null) ExplainableText(text)
    }
}

// One page of the financials: bars and metrics for years or quarters.
@Composable
private fun FinancialsPage(
    p: MarketApi.Profile, quarterly: Boolean, ccy: String, umr: SeitenWaehrung, guv: app.tryfolio.engine.Sankey.Guv? = null,
    jahre: List<app.tryfolio.engine.Qualitaet.Jahr> = emptyList(),
    cfJahre: List<app.tryfolio.engine.Qualitaet.Jahr> = jahre,
    dividende: app.tryfolio.engine.DividendenUeberblick.Werte? = null, stueck: Double? = null,
    zusatz: (@Composable () -> Unit)? = null, kapital: app.tryfolio.engine.Kapitalverwendung.Ergebnis? = null,
    state: app.tryfolio.AppState? = null, symbol: String? = null, name: String = "", boersenwert: Double? = null,
) {
    val signal = LocalSignal.current
    val periods = if (quarterly) p.quarterly else p.yearly
    val latest = periods.lastOrNull()
    // [0.88] If the import with the user's own key (FMP, EODHD) differs from the SEC value: mark on the line. Without import, key or
    // SEC contact the list stays empty and nothing is fetched.
    val marken by androidx.compose.runtime.produceState<app.tryfolio.AbweichungsMarken?>(null, symbol, state) {
        value = if (state != null && symbol != null) runCatching { abweichungLader(state, symbol) }.getOrNull() else null
    }
    fun markOf(feld: String, wert: Double): app.tryfolio.engine.QuellenAbweichung.Abweichung? = latest?.let { l ->
        marken?.liste?.let { app.tryfolio.engine.QuellenAbweichung.rowsForDisplay(it, feld, !quarterly, Math.floorDiv(l.endDate, 86_400_000L), wert) }
    }
    val cikMarke = marken?.cik.orEmpty()
    val prev = periods.dropLast(1).lastOrNull()
    val vergleich = app.tryfolio.engine.FinanzAnalyse084.previousYearPeriod(periods, quarterly)
    var modus by rememberSaveable("fin084-modus-$quarterly") { mutableStateOf(app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.ABSOLUT) }
    val leerText = app.tryfolio.i18n.Finanz084Texte.t("modus.leer")
    fun pctText(v: Double?): String = v?.let { Fmt.pct(it, 1).replace('-', '−') } ?: leerText
    fun g(a: Double?, b: Double?): Double? = Bewertungsblick.changeBetween(a, b)
    // Revenue blue, earnings ochre, a loss red
    val revenueColor = Kategorie.blau
    val earningsColor = Kategorie.ocker
    val dupontJahre = remember(jahre, p, quarterly) {
        if (quarterly) emptyList()
        else app.tryfolio.engine.FinanzAnalyse084.dupontYears(jahre).ifEmpty { app.tryfolio.engine.FinanzAnalyse084.dupontFromProfile(p) }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            if (periods.isEmpty()) {
                EmptyHint(S.noFinancials)
            } else {
                BarChart(
                    values = periods.map { umr.convertAmount(it.revenue, ccy).first },
                    secondary = periods.map { umr.convertAmount(it.earnings, ccy).first },
                    labels = periods.map { shortLabel(it.label) },
                    color = revenueColor, secondaryColor = earningsColor, negativeColor = signal.down,
                    modifier = Modifier.fillMaxWidth().height(200.dp).padding(horizontal = 20.dp),
                )
                // Numbers per period, the header with the color dots is also the legend (0.68)
                FinTable(
                    kopf = listOf(
                        Kopf(if (quarterly) S.finQuartal else S.finJahr),
                        Kopf(S.revenue, revenueColor, explanationOf(S.revenue)),
                        Kopf(S.netIncome, earningsColor, explanationOf(S.netIncome)),
                    ),
                    zeilen = periods.reversed().map {
                        (if (quarterly) FinanzTabelle.periodLabel(it.label) else it.label.take(4)) to listOf(Zelle(umr.compacted(it.revenue, ccy)), Zelle(umr.compacted(it.earnings, ccy)))
                    },
                )
                if (periods.any { it.revenue < 0 || it.earnings < 0 }) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { Legend(signal.down, S.finVerlust) }
                }
            }
        }
        // From revenue to earnings as a Sankey diagram (5.94), latest fiscal year
        guv?.let { g ->
            val d = app.tryfolio.engine.Sankey.incomeStatementFlow(g)
            // If the chart's revenue (annual statement) differs by more than 5 % from the revenue in the table, the sources do not
            // agree (e.g. for insurers with investment income in total revenue): then no chart with a different number
            val umsatzPasst = latest == null || latest.revenue <= 0.0 || g.umsatz == null || (g.waehrung.isNotBlank() && g.waehrung != ccy) || kotlin.math.abs(g.umsatz - latest.revenue) / latest.revenue <= 0.05
            if (!d.leer && umsatzPasst) item {
                SectionHeader(S.skIncomeTitle(g.ende.take(4)))
                val w = g.waehrung.ifBlank { ccy }
                SankeyChart(d, name = { S.skNode(it.id) }, betrag = { umr.compacted(it, w) })
            }
        }
        if (latest != null || p.totalAssets != 0.0 || p.totalCash != 0.0 || p.totalDebt != 0.0 || p.operatingCashflow != 0.0 || p.freeCashflow != 0.0) {
            item(key = "modus084") {
                FinanceModeBar(modus) { modus = it }
            }
        }
        if (latest != null) {
            item {
                SectionHeader(S.income)
                when (modus) {
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.ABSOLUT -> {
                        GrowthRow(S.revenue, latest.revenue, g(latest.revenue, prev?.revenue), ccy, umr, explanationOf(S.revenue), prev?.revenue, bezug = comparisonBaseText(quarterly), abweichung = markOf("umsatz", latest.revenue), cik = cikMarke)
                        if (latest.grossProfit != 0.0) GrowthRow(S.grossProfit, latest.grossProfit, g(latest.grossProfit, prev?.grossProfit), ccy, umr, explanationOf(S.grossProfit), prev?.grossProfit, bezug = comparisonBaseText(quarterly), abweichung = markOf("brutto", latest.grossProfit), cik = cikMarke)
                        if (latest.operatingIncome != 0.0) GrowthRow(S.operatingIncome, latest.operatingIncome, g(latest.operatingIncome, prev?.operatingIncome), ccy, umr, explanationOf(S.operatingIncome), prev?.operatingIncome, bezug = comparisonBaseText(quarterly), abweichung = markOf("betrieb", latest.operatingIncome), cik = cikMarke)
                        if (p.ebitda != 0.0 && !quarterly && !app.tryfolio.engine.Runde20.isEbitdaWrong(p.ebitda, latest.revenue, p.grossMargin, latest.grossProfit)) GrowthRow(S.ebitda, p.ebitda, null, ccy, umr, explanationOf(S.ebitda))
                        // A missing earnings figure arrives as 0: no line with „-100 %“
                        if (Widerspruch.positiveAnnualValue(latest.earnings) != null) GrowthRow(S.netIncome, latest.earnings, g(latest.earnings, Widerspruch.positiveAnnualValue(prev?.earnings)), ccy, umr, explanationOf(S.netIncome), prev?.earnings, bezug = comparisonBaseText(quarterly), abweichung = markOf("gewinn", latest.earnings), cik = cikMarke)
                    }
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.COMMON_SIZE -> {
                        val u = latest.revenue.takeIf { it > 0.0 }
                        ExplainableRow(S.revenue, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(latest.revenue, u)))
                        if (latest.grossProfit != 0.0) ExplainableRow(S.grossProfit, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(latest.grossProfit, u)))
                        if (latest.operatingIncome != 0.0) ExplainableRow(S.operatingIncome, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(latest.operatingIncome, u)))
                        if (p.ebitda != 0.0 && !quarterly && !app.tryfolio.engine.Runde20.isEbitdaWrong(p.ebitda, latest.revenue, p.grossMargin, latest.grossProfit)) {
                            ExplainableRow(S.ebitda, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(p.ebitda, u)))
                        }
                        if (Widerspruch.positiveAnnualValue(latest.earnings) != null) ExplainableRow(S.netIncome, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(latest.earnings, u)))
                    }
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.YOY -> {
                        ExplainableYoyRow(S.revenue, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(latest.revenue, vergleich?.revenue), leerText)
                        if (latest.grossProfit != 0.0) ExplainableYoyRow(S.grossProfit, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(latest.grossProfit, vergleich?.grossProfit?.takeIf { it != 0.0 }), leerText)
                        if (latest.operatingIncome != 0.0) ExplainableYoyRow(S.operatingIncome, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(latest.operatingIncome, vergleich?.operatingIncome?.takeIf { it != 0.0 }), leerText)
                        if (Widerspruch.positiveAnnualValue(latest.earnings) != null) ExplainableYoyRow(S.netIncome, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(latest.earnings, Widerspruch.positiveAnnualValue(vergleich?.earnings)), leerText)
                    }
                }
                // EPS times share count must fit the net income next to it (35 %): otherwise the period is stated or the line is dropped
                if (p.eps != 0.0) {
                    val zwoelf = app.tryfolio.market.ProfilPlausibel.lastFourQuarters(p)?.sumOf { it.earnings }
                    val angezeigt = if (quarterly) zwoelf else latest.earnings.takeIf { Widerspruch.positiveAnnualValue(it) != null }
                    when (app.tryfolio.engine.Runde20.epsLine(p.eps, p.mehr.aktien, angezeigt, zwoelf, quarterly)) {
                        app.tryfolio.engine.Runde20.EpsZeile.NORMAL -> ExplainableRow(if (quarterly) S.epsZwoelf else S.eps, umr.priceFor(p.eps, ccy), erklaert = S.eps)
                        app.tryfolio.engine.Runde20.EpsZeile.ZWOELF_MONATE -> ExplainableRow(S.epsZwoelf, umr.priceFor(p.eps, ccy), erklaert = S.eps)
                        app.tryfolio.engine.Runde20.EpsZeile.WEG -> {}
                    }
                }
                // Revenue estimate for the next quarter versus the same quarter of the previous year (5.94)
                if (quarterly && p.mehr.umsatzErwartet > 0) {
                    val naechstes = nextQuarter(latest.label)
                    val vorjahr = naechstes?.let { (q, j) -> periods.firstOrNull { it.label == "${q}Q${j - 1}" } }
                    GrowthRow(
                        naechstes?.let { (q, j) -> S.revenueEstimateText("Q$q ${j.toString().takeLast(2)}") } ?: S.revenueEstimateText(""),
                        p.mehr.umsatzErwartet, g(p.mehr.umsatzErwartet, vorjahr?.revenue), ccy, umr, S.finUmsatzSchaetzungErklaerung, vorjahr?.revenue, bezug = app.tryfolio.i18n.Runde19Texte.t("bezug.vjq"),
                    )
                }
            }
        }
        // Growth belongs to the income, return on equity with the margins under „Rentabilitaet“ (Profitability)
        if (p.revenueGrowth != 0.0 || p.earningsGrowth != 0.0) {
            item {
                if (latest == null) SectionHeader(S.income)
                if (p.revenueGrowth != 0.0) ExplainableGrowth(S.revenueGrowth, p.revenueGrowth)
                if (p.earningsGrowth != 0.0) ExplainableGrowth(S.earningsGrowth, p.earningsGrowth)
            }
        }
        // A margin that contradicts the computation from the amounts above (net margin 63,7 % at 120,07 to 215,94 Mrd.) is omitted
        val bezugPeriode = if (quarterly) periods.takeLast(4).takeIf { it.size == 4 } else latest?.let { listOf(it) }
        val bezUmsatz = bezugPeriode?.sumOf { it.revenue }
        val margeNetto = p.profitMargin.takeIf { it != 0.0 && app.tryfolio.engine.Runde18.isMarginPlausible(it, bezugPeriode?.sumOf { x -> x.earnings }, bezUmsatz) } ?: 0.0
        val margeBrutto = p.grossMargin.takeIf { it != 0.0 && app.tryfolio.engine.Runde18.isMarginPlausible(it, bezugPeriode?.sumOf { x -> x.grossProfit }?.takeIf { v -> v != 0.0 }, bezUmsatz) } ?: 0.0
        val margeBetrieb = p.operatingMargin.takeIf { it != 0.0 && app.tryfolio.engine.Runde18.isMarginPlausible(it, bezugPeriode?.sumOf { x -> x.operatingIncome }?.takeIf { v -> v != 0.0 }, bezUmsatz) } ?: 0.0
        if (margeBrutto != 0.0 || margeBetrieb != 0.0 || margeNetto != 0.0 || p.returnOnEquity != 0.0) {
            item {
                SectionHeader(S.bkGroup("RENTABILITAET"))
                if (p.returnOnEquity != 0.0) ExplainableRow(S.returnOnEquity, Fmt.pct(p.returnOnEquity, 1))
                // Margins as share of revenue on the scale 0 to 100 %
                if (margeBrutto != 0.0) ExplainableBar(S.grossMargin, Fmt.pct(margeBrutto, 1), margeBrutto / 100.0, if (margeBrutto < 0) signal.down else AnteilsFarben.sequenceOf(0))
                if (margeBetrieb != 0.0) ExplainableBar(S.operatingMargin, Fmt.pct(margeBetrieb, 1), margeBetrieb / 100.0, if (margeBetrieb < 0) signal.down else AnteilsFarben.sequenceOf(1))
                if (margeNetto != 0.0) ExplainableBar(S.profitMargin, Fmt.pct(margeNetto, 1), margeNetto / 100.0, if (margeNetto < 0) signal.down else AnteilsFarben.sequenceOf(2))
            }
        }
        // [0.84] DuPont decomposition of return on equity (ROE) per fiscal year
        if (dupontJahre.isNotEmpty()) {
            item(key = "dupont084") { DupontSection(dupontJahre) }
        }
        if (p.totalAssets != 0.0 || p.totalCash != 0.0 || p.totalDebt != 0.0) {
            item {
                SectionHeader(S.balance)
                val jAkt = cfJahre.lastOrNull()
                val jVor = cfJahre.dropLast(1).lastOrNull()
                when (modus) {
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.ABSOLUT -> {
                        if (p.totalAssets != 0.0) ExplainableRow(S.totalAssets, umr.compacted(p.totalAssets, ccy))
                        // Debt and equity as share of total assets
                        if (p.totalLiabilities != 0.0) {
                            if (p.totalAssets > 0) ExplainableBar(S.totalLiabilities, umr.compacted(p.totalLiabilities, ccy), p.totalLiabilities / p.totalAssets, AnteilsFarben.sequenceOf(1))
                            else ExplainableRow(S.totalLiabilities, umr.compacted(p.totalLiabilities, ccy))
                        }
                        if (p.equity != 0.0) {
                            if (p.totalAssets > 0) ExplainableBar(S.equity, umr.compacted(p.equity, ccy), p.equity / p.totalAssets, AnteilsFarben.sequenceOf(0))
                            else ExplainableRow(S.equity, umr.compacted(p.equity, ccy))
                        }
                        if (p.totalCash != 0.0) ExplainableRow(S.totalCash, umr.compacted(p.totalCash, ccy))
                        if (p.totalDebt != 0.0) ExplainableRow(S.totalDebt, umr.compacted(p.totalDebt, ccy))
                    }
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.COMMON_SIZE -> {
                        val basis = p.totalAssets.takeIf { it > 0.0 } ?: jAkt?.bilanzsumme
                        if (p.totalAssets != 0.0) ExplainableRow(S.totalAssets, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(p.totalAssets, basis)))
                        if (p.totalLiabilities != 0.0) ExplainableRow(S.totalLiabilities, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(p.totalLiabilities, basis)))
                        if (p.equity != 0.0) ExplainableRow(S.equity, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(p.equity, basis)))
                        if (p.totalCash != 0.0) ExplainableRow(S.totalCash, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(p.totalCash, basis)))
                        if (p.totalDebt != 0.0) ExplainableRow(S.totalDebt, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(p.totalDebt, basis)))
                    }
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.YOY -> {
                        val ekAkt = jAkt?.let { j -> j.bilanzsumme?.let { b -> j.verbindlichkeiten?.let { b - it } } } ?: p.equity.takeIf { it != 0.0 }
                        val ekVor = jVor?.let { j -> j.bilanzsumme?.let { b -> j.verbindlichkeiten?.let { b - it } } }
                        if (p.totalAssets != 0.0) ExplainableYoyRow(S.totalAssets, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(jAkt?.bilanzsumme ?: p.totalAssets, jVor?.bilanzsumme), leerText)
                        if (p.totalLiabilities != 0.0) ExplainableYoyRow(S.totalLiabilities, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(jAkt?.verbindlichkeiten ?: p.totalLiabilities, jVor?.verbindlichkeiten), leerText)
                        if (p.equity != 0.0) ExplainableYoyRow(S.equity, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(ekAkt, ekVor), leerText)
                        if (p.totalCash != 0.0) ExplainableYoyRow(S.totalCash, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(jAkt?.kasse ?: p.totalCash, jVor?.kasse), leerText)
                        if (p.totalDebt != 0.0) ExplainableYoyRow(S.totalDebt, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(jAkt?.gesamtschulden ?: p.totalDebt, jVor?.gesamtschulden), leerText)
                    }
                }
                if (p.priceToBook != 0.0) ExplainableRow(S.priceToBook, Fmt.num(p.priceToBook) + "×")
            }
        }
        // [0.83] Capital allocation and debt maturities (SEC, only US companies in dollars)
        val kap = if (kapital == null || (ccy.isNotBlank() && ccy != kapital.waehrung)) null
        else app.tryfolio.engine.Kapitalverwendung.displayOf(kapital, app.tryfolio.engine.Qualitaet.isExcludedByTemplate(p.sector, p.industry)) { ende ->
            cfJahre.firstOrNull { app.tryfolio.engine.Kapitalverwendung.isSameFiscalYear(it.ende, ende) }
                ?.let { app.tryfolio.engine.Runde18.unleveredCashFlow(it.freierCashflow, it.cashflow, it.capex) }
        }
        kap?.let { kk -> kk.faelligkeit }?.let { f -> item(key = "faellig083") { DebtMaturity(f, umr, mitKopf = !(p.totalAssets != 0.0 || p.totalCash != 0.0 || p.totalDebt != 0.0), waehrung = kap?.waehrung ?: "USD", cik = kap?.cik.orEmpty(), standard = kap?.standard ?: app.tryfolio.engine.Rechnungslegung.Standard.US_GAAP) } }
        // The block names the latest year of the annual table below (same computation), only without statements the source's values
        val jahrCf = cfJahre.lastOrNull()
        val vorCf = cfJahre.dropLast(1).lastOrNull()
        val blockOperativ = jahrCf?.cashflow?.takeIf { it != 0.0 } ?: p.operatingCashflow
        val blockFrei = app.tryfolio.engine.Runde18.unleveredCashFlow(jahrCf?.freierCashflow, jahrCf?.cashflow, jahrCf?.capex)?.takeIf { it != 0.0 } ?: p.freeCashflow
        if (blockOperativ != 0.0 || blockFrei != 0.0) {
            item {
                // The year is in the header if the values come from the latest statement (not from the source's figures)
                SectionHeader(S.cashflow + (jahrCf?.takeIf { j -> j.cashflow?.takeIf { c -> c != 0.0 } != null }?.ende?.take(4)?.takeIf { y -> y.length == 4 }?.let { y -> " $y" } ?: ""))
                when (modus) {
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.ABSOLUT -> {
                        if (blockOperativ != 0.0) ExplainableRow(S.operatingCashflow, umr.compacted(blockOperativ, ccy))
                        if (blockFrei != 0.0 && !app.tryfolio.engine.Qualitaet.isExcludedByTemplate(p.sector, p.industry)) ExplainableRow(S.freeCashflow, umr.compacted(blockFrei, ccy))
                    }
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.COMMON_SIZE -> {
                        val cfUmsatz = jahrCf?.umsatz?.takeIf { it > 0.0 } ?: latest?.revenue?.takeIf { it > 0.0 } ?: p.revenue.takeIf { it > 0.0 }
                        if (blockOperativ != 0.0) ExplainableRow(S.operatingCashflow, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(blockOperativ, cfUmsatz)))
                        if (blockFrei != 0.0 && !app.tryfolio.engine.Qualitaet.isExcludedByTemplate(p.sector, p.industry)) {
                            ExplainableRow(S.freeCashflow, pctText(app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(blockFrei, cfUmsatz)))
                        }
                    }
                    app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.YOY -> {
                        val vorFrei = app.tryfolio.engine.Runde18.unleveredCashFlow(vorCf?.freierCashflow, vorCf?.cashflow, vorCf?.capex)
                        if (blockOperativ != 0.0) ExplainableYoyRow(S.operatingCashflow, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(blockOperativ, vorCf?.cashflow), leerText)
                        if (blockFrei != 0.0 && !app.tryfolio.engine.Qualitaet.isExcludedByTemplate(p.sector, p.industry)) {
                            ExplainableYoyRow(S.freeCashflow, app.tryfolio.engine.FinanzAnalyse084.yoyPercent(blockFrei, vorFrei), leerText)
                        }
                    }
                }
            }
        }
        kap?.takeIf { it.jahre.isNotEmpty() }?.let { k -> item(key = "kapital083") { CapitalUseSection(k, umr, boersenwert = boersenwert, dividendenRendite = dividende?.rendite ?: p.dividendYield) } }
        // Compact dividend (5.97): yield, dates and annual totals per share
        dividende?.let { d ->
            // [0.83] Coverage of the distribution by free cash flow (not for banks and insurers, there cash flow says nothing)
            val deckung = if (app.tryfolio.engine.Qualitaet.isExcludedByTemplate(p.sector, p.industry)) null else app.tryfolio.engine.SegmentQualitaet.cashCoverage(cfJahre)
            item {
                SectionHeader(S.finDivTitel)
                CompactDividends(d, umr, stueck)
                if (deckung != null) CoverageRow(deckung, umr, cfJahre.lastOrNull()?.waehrung?.ifBlank { null } ?: ccy, "fin")
            }
        }
        // Balance sheet and cash flow over the years (5.94): per metric the years in an even grid (0.68), incl. mode 0.84
        val rasterCcy = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: ccy
        val reihen = yearlySeriesText(jahre, modus, umr, rasterCcy, leerText)
        if (reihen.isNotEmpty()) item {
            SectionHeader(S.finJahreTitel)
            YearGrid(reihen)
        }
        // [0.84] Historical valuation bands (P/E, P/S, P/CF, EV/EBITDA, P/B): since 0.86 the card of valuation against own history
        if (!quarterly && state != null && jahre.isNotEmpty()) {
            item(key = "baender084") {
                ValuationRangeSection(state, symbol, name, p, jahre)
            }
        }
        // EPS per quarter: scatter chart and table, newest quarter at the top (0.68)
        val eps = p.epsHistory.filter { it.estimate != 0.0 || it.actual != 0.0 }.takeLast(8)
        if (eps.isNotEmpty()) {
            item {
                SectionHeader(S.epsHistory)
                if (eps.size >= 2) {
                    EpsDots(eps.map { it.actual }, eps.map { it.estimate }, eps.map { shortQuarterLabel(it.label) })
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        EpsLegend(gefuellt = true, S.actual); EpsLegend(gefuellt = false, S.estimate)
                    }
                }
                FinTable(
                    kopf = listOf(
                        Kopf(S.finQuartal), Kopf(S.actual, erklaerung = explanationOf(S.actual)),
                        Kopf(S.estimate, erklaerung = explanationOf(S.estimate)), Kopf(S.finAbweichung, erklaerung = explanationOf(S.finAbweichung)),
                    ),
                    zeilen = eps.reversed().map { e ->
                        val u = Bewertungsblick.surpriseOf(e.actual, e.estimate)
                        FinanzTabelle.periodLabel(e.label) to listOf(
                            Zelle(umr.priceFor(e.actual, ccy)), Zelle(umr.priceFor(e.estimate, ccy)),
                            if (u != null) Zelle(if (u.prozentSinnvoll) Fmt.pct(abs(u.abweichung), 1) else umr.priceFor(abs(e.actual - e.estimate), ccy), u.abweichung, u.ampel != Bewertungsblick.Ampel.GELB) else Zelle(""),
                        )
                    },
                )
                if (p.earningsDate > System.currentTimeMillis() - 86_400_000L) {
                    Text(
                        S.nextClose(Fmt.date(p.earningsDate)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (zusatz != null) item { zusatz() }
        item { Spacer(Modifier.height(40.dp)) }
    }
}

// Cell of a table; with richtung the triangle is before the value.
internal class Zelle(val text: String, val richtung: Double? = null, val farbig: Boolean = false)

// Header of a column, optionally with color dot and explanation.
internal class Kopf(val text: String, val punkt: Color? = null, val erklaerung: String? = null)

@Composable
private fun CellText(z: Zelle) {
    if (z.richtung != null) ChangeValue(change = z.richtung, text = z.text, style = MaterialTheme.typography.titleSmall, colored = z.farbig)
    else Text(z.text, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
}

@Composable
private fun HeaderDot(farbe: Color) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(farbe))
    Spacer(Modifier.width(6.dp))
}

// Table with fixed value width per column. If not everything fits side by side, per row the period is at the top and
// below it one line per value with header text on the left and value on the right (0.68).
@Composable
internal fun FinTable(kopf: List<Kopf>, zeilen: List<Pair<String, List<Zelle>>>) {
    val messer = rememberTextMeasurer()
    val typo = MaterialTheme.typography
    val dichte = LocalDensity.current
    var offen by rememberSaveable { mutableStateOf<Int?>(null) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val (abstand, punktB, dreieckB, rand) = with(dichte) { listOf(16.dp.roundToPx(), 16.dp.roundToPx(), (9f + 9f * 0.6f + 2f).dp.roundToPx(), 40.dp.roundToPx()) }
        val infoB = with(dichte) { 20.dp.roundToPx() }
        fun w(t: String, stil: androidx.compose.ui.text.TextStyle) = messer.measure(t, stil, maxLines = 1, softWrap = false).size.width
        val breiten = kopf.indices.map { i ->
            val k = kopf[i]
            val kopfB = w(k.text, typo.bodySmall) + (if (k.punkt != null) punktB else 0) + (if (k.erklaerung != null) infoB else 0)
            val zellenB = zeilen.maxOfOrNull { z ->
                if (i == 0) w(z.first, typo.bodyMedium)
                else z.second[i - 1].let { c -> w(c.text, typo.titleSmall) + if (c.richtung != null) dreieckB else 0 }
            } ?: 0
            maxOf(kopfB, zellenB)
        }
        if (FinanzTabelle.columnsFit(breiten, abstand, constraints.maxWidth - rand)) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    kopf.forEachIndexed { i, k ->
                        val tippen = if (k.erklaerung != null) Modifier.clickable { offen = if (offen == i) null else i } else Modifier
                        val zelle = @Composable {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (k.punkt != null) HeaderDot(k.punkt)
                                Text(k.text, style = typo.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                            }
                        }
                        if (i == 0) Box(Modifier.weight(1f).then(tippen)) { zelle() }
                        else Box(Modifier.widthIn(min = with(dichte) { breiten[i].toDp() }).then(tippen), contentAlignment = Alignment.CenterEnd) { zelle() }
                    }
                }
                offen?.let { i -> kopf.getOrNull(i)?.erklaerung?.let { ExplainableText(it, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp)) } }
                zeilen.forEach { (periode, zellen) ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(periode, style = typo.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                        zellen.forEachIndexed { j, z ->
                            Box(Modifier.widthIn(min = with(dichte) { breiten[j + 1].toDp() }), contentAlignment = Alignment.CenterEnd) { CellText(z) }
                        }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                zeilen.forEachIndexed { r, (periode, zellen) ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(periode, style = typo.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        zellen.forEachIndexed { j, z ->
                            val k = kopf[j + 1]
                            val schluessel = r * kopf.size + j + 1
                            val tippen = if (k.erklaerung != null) Modifier.clickable { offen = if (offen == schluessel) null else schluessel } else Modifier
                            Row(Modifier.fillMaxWidth().then(tippen).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    if (k.punkt != null) HeaderDot(k.punkt)
                                    Text(k.text, style = typo.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.width(12.dp))
                                CellText(z)
                            }
                            if (offen == schluessel) k.erklaerung?.let { ExplainableText(it, Modifier.padding(top = 4.dp)) }
                        }
                    }
                }
            }
        }
    }
}

// Scatter chart: one slot per quarter, Expected as a hollow ring, Actual as a filled dot on the same center (0.68).
@Composable
private fun EpsDots(ist: List<Double>, erwartet: List<Double>, labels: List<String>) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val kraeftig = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelSmall.copy(color = grau)
    Canvas(Modifier.fillMaxWidth().height(140.dp).padding(horizontal = 20.dp)) {
        val n = ist.size
        if (n == 0) return@Canvas
        val alle = ist + erwartet
        val maxV = alle.max()
        val minV = alle.min()
        val span = (maxV - minV).takeIf { it > 0 } ?: 1.0
        val labelH = 18.dp.toPx()
        val rand = 10.dp.toPx()
        val oben = rand
        val h = size.height - labelH - 2 * rand
        fun y(v: Double) = oben + (h * ((maxV - v) / span)).toFloat()
        val slot = size.width / n
        val gemessen = labels.map { messer.measure(it, stil) }
        val jedes = if (gemessen.any { it.size.width > slot - 4.dp.toPx() }) 2 else 1
        if (minV < 0 && maxV > 0) drawLine(grau.copy(alpha = 0.5f), Offset(0f, y(0.0)), Offset(size.width, y(0.0)), strokeWidth = 1.dp.toPx())
        for (i in 0 until n) {
            val x = slot * i + slot / 2
            val yi = y(ist[i])
            val ye = y(erwartet.getOrElse(i) { 0.0 })
            drawLine(grau.copy(alpha = 0.5f), Offset(x, ye), Offset(x, yi), strokeWidth = 1.5.dp.toPx())
            drawCircle(grau, radius = 6.dp.toPx(), center = Offset(x, ye), style = Stroke(2.dp.toPx()))
            drawCircle(kraeftig, radius = 4.5.dp.toPx(), center = Offset(x, yi))
            val m = gemessen.getOrNull(i) ?: continue
            if ((n - 1 - i) % jedes == 0) drawText(m, topLeft = Offset(x - m.size.width / 2f, size.height - labelH + 2.dp.toPx()))
        }
    }
}

// Legend symbol as in the chart: filled dot or hollow ring.
@Composable
private fun EpsLegend(gefuellt: Boolean, label: String) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val kraeftig = MaterialTheme.colorScheme.onSurface
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(12.dp)) {
            if (gefuellt) drawCircle(kraeftig, radius = 4.5.dp.toPx())
            else drawCircle(grau, radius = 5.dp.toPx(), style = Stroke(2.dp.toPx()))
        }
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Following quarter for a label like „3Q2026“ as quarter and year; null for another form.
private fun nextQuarter(label: String): Pair<Int, Int>? {
    val m = Regex("(\\d)Q(\\d{4})").matchEntire(label) ?: return null
    val q = m.groupValues[1].toInt()
    val j = m.groupValues[2].toInt()
    return if (q >= 4) 1 to j + 1 else q + 1 to j
}

private data class JahresWert(val text: String, val yoy: Double? = null)

// Metrics of the annual statements as series (title, year to formatted value) for absolute, common size (%) and YoY.
private fun yearlySeriesText(
    jahre: List<app.tryfolio.engine.Qualitaet.Jahr>,
    modus: app.tryfolio.engine.FinanzAnalyse084.AnsichtModus,
    umr: SeitenWaehrung,
    ccy: String,
    leer: String,
): List<Pair<String, List<Pair<String, JahresWert>>>> {
    val sortiert = jahre.sortedBy { it.ende }
    val fenster = sortiert.takeLast(4)
    val startIdx = (sortiert.size - fenster.size).coerceAtLeast(0)
    fun seriesOf(
        titel: String,
        istBilanz: Boolean,
        f: (app.tryfolio.engine.Qualitaet.Jahr) -> Double?,
    ): Pair<String, List<Pair<String, JahresWert>>> {
        val paare = fenster.mapIndexedNotNull { offset, j ->
            val v = f(j)?.takeIf { it.isFinite() } ?: return@mapIndexedNotNull null
            val wert = when (modus) {
                app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.ABSOLUT -> JahresWert(umr.compacted(v, ccy))
                app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.COMMON_SIZE -> {
                    val bezug = if (istBilanz) j.bilanzsumme else j.umsatz
                    val t = app.tryfolio.engine.FinanzAnalyse084.commonSizePercent(v, bezug)?.let { Fmt.pct(it, 1).replace('-', '−') } ?: leer
                    JahresWert(t)
                }
                app.tryfolio.engine.FinanzAnalyse084.AnsichtModus.YOY -> {
                    val vorher = sortiert.getOrNull(startIdx + offset - 1)?.let(f)
                    val diff = app.tryfolio.engine.FinanzAnalyse084.yoyPercent(v, vorher)
                    if (diff != null) JahresWert(Fmt.pct(abs(diff), 1), diff) else JahresWert(leer)
                }
            }
            j.ende.take(4) to wert
        }
        return titel to paare
    }
    return listOf(
        seriesOf(S.totalAssets, true) { it.bilanzsumme },
        seriesOf(S.totalLiabilities, true) { it.verbindlichkeiten },
        seriesOf(S.equity, true) { j -> j.bilanzsumme?.let { b -> j.verbindlichkeiten?.let { b - it } } },
        seriesOf(S.finKurzSchulden, true) { it.kurzfristFinanzschulden },
        seriesOf(S.finLangfristSchulden, true) { it.langfristSchulden },
        seriesOf(S.finZinsaufwand, false) { it.zinsaufwand?.let { z -> kotlin.math.abs(z) } },
        seriesOf(S.operatingCashflow, false) { it.cashflow },
        seriesOf(S.finInvestitionen, false) { it.capex },
        seriesOf(S.finForschung, false) { it.forschung },
        seriesOf(S.finRueckkauf, false) { it.rueckkauf },
        seriesOf(S.freeCashflow, false) { app.tryfolio.engine.Runde18.unleveredCashFlow(it.freierCashflow, it.cashflow, it.capex) },
    ).filter { it.second.isNotEmpty() }
}

// One grid for all series: the widest cell determines whether one or two columns fit (0.68).
@Composable
private fun YearGrid(reihen: List<Pair<String, List<Pair<String, JahresWert>>>>) {
    val messer = rememberTextMeasurer()
    val typo = MaterialTheme.typography
    val dichte = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        fun w(t: String, stil: androidx.compose.ui.text.TextStyle) = messer.measure(t, stil, maxLines = 1, softWrap = false).size.width
        val dreieckB = with(dichte) { (9f + 9f * 0.6f + 2f).dp.roundToPx() }
        val zelle = reihen.maxOf { (_, werte) ->
            werte.maxOf { (j, v) -> w(j, typo.bodyMedium) + w(v.text, typo.titleSmall) + if (v.yoy != null) dreieckB else 0 }
        } + with(dichte) { 8.dp.roundToPx() }
        val spalten = FinanzTabelle.gridColumnCount(zelle, with(dichte) { 16.dp.roundToPx() }, constraints.maxWidth)
        Column(Modifier.fillMaxWidth()) {
            reihen.forEach { (titel, werte) -> YearRow(titel, werte, spalten) }
        }
    }
}

@Composable
private fun YearRow(titel: String, werte: List<Pair<String, JahresWert>>, spalten: Int) {
    var offen by rememberSaveable(titel) { mutableStateOf(false) }
    val text = explanationOf(titel)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().then(if (text != null) Modifier.clickable { offen = !offen } else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(titel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        }
        if (offen && text != null) ExplainableText(text, Modifier.padding(top = 4.dp))
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            werte.chunked(spalten).forEach { zeile ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    zeile.forEach { (jahr, v) ->
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(jahr, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                            Spacer(Modifier.weight(1f))
                            if (v.yoy != null) {
                                ChangeValue(change = v.yoy, text = v.text, style = MaterialTheme.typography.titleSmall, colored = true)
                            } else {
                                Text(v.text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    repeat(spalten - zeile.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

// Compact dividend (5.97): tiles for yield, amount and date, behind them the years and the holding's income
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompactDividends(w: DividendenUeberblick.Werte, umr: SeitenWaehrung, stueck: Double?) {
    // Last tapped tile, its explanation is below the tiles (0.68)
    var offen by rememberSaveable { mutableStateOf<String?>(null) }
    // A tile: label, below it the value, both without wrapping
    @Composable
    fun tileFor(titel: String, wert: String) {
        val tippen = if (explanationOf(titel) != null) Modifier.clickable { offen = if (offen == titel) null else titel } else Modifier
        Column(tippen) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(titel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
            Text(wert, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        }
    }

    // Fixed two columns of equal width, both columns flush
    val felder = buildList<Pair<String, String>> {
        w.rendite?.let { add(S.dividendYield to Fmt.pct(it, 2)) }
        w.jeAktieEuro?.let { add(S.finDivJeAktie to umr.amountFor(it, "EUR")) }
        if (w.jahreErhoeht > 0) add(S.finDivJahreErhoeht to w.jahreErhoeht.toString())
        (w.wachstum5?.let { S.finDiv5J to it } ?: w.wachstum?.let { S.toolDividendGrowth to it })
            ?.let { (titel, wert) -> add(titel to Fmt.signedPct(wert, 1)) }
        w.quote?.let { add(S.payoutRatio to Fmt.pct(it, 0)) }
        (w.naechsterExTag?.let { S.finDivExTag to Fmt.date(it) }
            ?: w.naechsteZahlung?.let { S.finDivZahltag to Fmt.date(it) }
            // Without a future date the last ex-date is shown (round 8b, 977)
            ?: w.letzterExTag?.let { app.tryfolio.i18n.Runde8bTexte.t("div.letzterEx") to Fmt.date(it) })
            ?.let { (titel, wert) -> add(titel to wert) }
        if (w.naechsterExTag != null) w.kauftag?.let { add(S.finDivKauftag to Fmt.date(it)) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        felder.chunked(2).forEach { paar ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                paar.forEach { (titel, wert) -> Box(Modifier.weight(1f)) { tileFor(titel, wert) } }
                if (paar.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    offen?.let { t -> explanationOf(t)?.let { ExplainableText(it, Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) } }
    // Annual totals per share as a narrow bar chart
    if (w.jahre.size >= 2) {
        DividendBars(
            werte = w.jahre.map { umr.convertAmount(it.second, "EUR").first },
            jahre = w.jahre.map { "'" + (it.first % 100).toString().padStart(2, '0') },
            // [0.90] The values are already in the display currency (umrechnen above): do not convert a second time as euros
            text = { umr.amountFor(it, umr.ziel) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
    // Annual income of the holding, before tax
    if (stueck != null && stueck > 0 && w.jeAktieEuro != null) {
        // Share count with at most two decimals, a whole number without
        val anzahl = if (kotlin.math.abs(stueck - Math.round(stueck)) < 1e-9) Math.round(stueck).toString() else Fmt.num(stueck, 2)
        KeyValueRow(S.finDivBestand, Fmt.parseEuroAmount(DividendenUeberblick.annualIncome(w.jeAktieEuro, stueck)), hint = anzahl + " " + S.pieces)
    }
}

// Annual totals as small bars in the app's dividend color, the amount per year small above the bar if it fits.
@Composable
private fun DividendBars(werte: List<Double>, jahre: List<String>, text: (Double) -> String, modifier: Modifier = Modifier) {
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelSmall
    val farbe = LocalSignal.current.warn.copy(alpha = 0.75f)
    val hoechst = (werte.maxOrNull() ?: 0.0).coerceAtLeast(1e-9)
    BoxWithConstraints(modifier) {
        val lang = remember(werte) { werte.map(text) }
        val breite = constraints.maxWidth / werte.size
        // If the amount with currency symbol does not fit for all bars, it is shown without symbol (3508: for Apple all values were missing)
        val kurz = remember(werte) { werte.map { Fmt.num(it, 2) } }
        fun allFit(l: List<String>) = l.all { messer.measure(it, stil, maxLines = 1, softWrap = false).size.width + 8 <= breite }
        val betraege = if (allFit(lang) || !allFit(kurz)) lang else kurz
        val passt = allFit(betraege)
        Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            werte.forEachIndexed { i, v ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (passt) Text(betraege[i], style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Box(Modifier.padding(top = 2.dp).fillMaxWidth(0.7f).height((44.0 * (v / hoechst).coerceIn(0.0, 1.0)).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(3.dp)).background(farbe))
                    Text(jahre[i], style = stil, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}

private val LABEL_JAHR = Regex("\\d{4}")
private val LABEL_QUARTAL = Regex("\\dQ\\d{4}")
private val LABEL_TAG = Regex("\\d{4}-\\d{2}-\\d{2}")

private fun shortLabel(label: String): String = when {
    label.matches(LABEL_JAHR) -> label
    label.matches(LABEL_QUARTAL) -> "Q${label[0]} ${label.takeLast(2)}"
    label.matches(LABEL_TAG) ->label.substring(5, 7) + "/" + label.substring(2, 4)
    else -> label.take(7)
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun comparisonBaseText(quartal: Boolean): String = app.tryfolio.i18n.Runde19Texte.t(if (quartal) "bezug.vq" else "bezug.vj")

@Composable
internal fun GrowthRow(
    label: String, value: Double, growth: Double?, ccy: String, umr: SeitenWaehrung, erklaerung: String?, vorher: Double? = null, bezug: String? = null,
    abweichung: app.tryfolio.engine.QuellenAbweichung.Abweichung? = null, cik: String = "",
) {
    val wechsel = Bewertungsblick.changeOver(value, vorher)
    var offen by rememberSaveable(label) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().then(if (erklaerung != null || abweichung != null) Modifier.clickable { offen = !offen } else Modifier).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (bezug != null && wechsel == null && growth != null && growth != 0.0) {
                    Text(bezug, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (abweichung != null) DeviationBadge()
            }
            Text(umr.compacted(value, ccy), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            if (wechsel == null && growth != null && growth != 0.0) {
                Spacer(Modifier.width(12.dp))
                MetricValue(growth, Fmt.pct(abs(growth), 1), style = MaterialTheme.typography.titleSmall)
            }
        }
        if (wechsel != null) {
            val signal = LocalSignal.current
            Text(
                S.finChange(wechsel.name),
                style = MaterialTheme.typography.bodySmall,
                color = if (wechsel == Bewertungsblick.Wechsel.VERLUST_ZU_GEWINN) signal.up else signal.down,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
            )
        }
        if (offen && abweichung != null) DeviationDetail(abweichung, cik, { umr.compacted(it, ccy) })
        if (offen && erklaerung != null) ExplainableText(erklaerung)
    }
}
