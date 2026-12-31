package app.tryfolio.ui

import androidx.compose.foundation.clickable
import app.tryfolio.engine.Dividendenlage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.sbcMode
import app.tryfolio.data.Quote
import app.tryfolio.engine.Analysis
import app.tryfolio.engine.Bewertungsblick
import app.tryfolio.engine.Bewertungsmodelle
import app.tryfolio.engine.FinderRaster
import app.tryfolio.engine.GewinnSchnitt
import app.tryfolio.engine.Bewertungsblick.Ampel
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.Kapitalkennzahlen
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Runde18
import app.tryfolio.engine.Widerspruch
import app.tryfolio.i18n.Widerspruch081Texte
import app.tryfolio.i18n.Runde7bTexte
import app.tryfolio.engine.ReverseDcf
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import kotlin.math.abs
import kotlin.math.roundToInt

// Valuation and metrics on the security page (5.92): six core values, below them for stocks three traffic light rows
// (valuation, balance sheet, growth) in everyday language, each tappable for the details. All metrics are in
// the sheet, the comparison with similar stocks on its own page.

// Amounts from the reporting currency in the currency in which the page currently shows prices. Without an exchange rate an
// amount stays in its currency.
class SeitenWaehrung(val ziel: String, private val fx: Map<String, Double>) {

    // [0.81] Equal is whatever converts equally: the page rebuilds the object on every composition; calculations that carry it as a key
    // (valuation models) would otherwise run again on every composition
    override fun equals(other: Any?): Boolean = other is SeitenWaehrung && other.ziel == ziel && other.fx == fx

    override fun hashCode(): Int = ziel.hashCode() * 31 + fx.size

    fun convertAmount(wert: Double, waehrung: String): Pair<Double, String> {
        if (waehrung.isBlank() || ziel.isBlank() || waehrung == ziel) return wert to waehrung.ifBlank { ziel }
        val von = ExchangeRates.rate(waehrung, fx) ?: return wert to waehrung
        val nach = ExchangeRates.rate(ziel, fx) ?: return wert to waehrung
        return wert / von * nach to ziel
    }

    fun compacted(wert: Double, waehrung: String): String {
        val (v, w) = convertAmount(wert, waehrung)
        return (if (v < 0) "−" else "") + Fmt.textWithSymbol(Fmt.compact(abs(v)), Derivatives.currencySymbol(w))
    }

    fun priceFor(wert: Double, waehrung: String): String {
        val (v, w) = convertAmount(wert, waehrung)
        return Fmt.price(v, Derivatives.currencySymbol(w))
    }

    // [0.90] Per-share amount (dividend, model value): from ten cents two decimals like all other amounts (0,76 $ instead of 0,7600 $); below that like preis
    fun amountFor(wert: Double, waehrung: String): String {
        val (v, w) = convertAmount(wert, waehrung)
        return if (abs(v) >= 0.1 && abs(v) < 1.0) Fmt.textWithSymbol(Fmt.num(v, 2), Derivatives.currencySymbol(w)) else Fmt.price(v, Derivatives.currencySymbol(w))
    }

    // The same exchange rates with a different target currency.
    fun nach(waehrung: String): SeitenWaehrung = SeitenWaehrung(waehrung, fx)
}

@Composable
internal fun trafficLightColor(a: Ampel?): Color = when (a) {
    Ampel.GRUEN -> LocalSignal.current.up
    Ampel.GELB -> LocalSignal.current.warn
    Ampel.ROT -> LocalSignal.current.down
    null -> MaterialTheme.colorScheme.onSurfaceVariant
}

internal fun trafficLightSymbol(a: Ampel?): String = when (a) {
    Ampel.GRUEN -> AmpelZeichen.GUT
    Ampel.GELB -> AmpelZeichen.ACHTUNG
    Ampel.ROT -> AmpelZeichen.KRITISCH
    null -> AmpelZeichen.HINWEIS
}

// Title of a row made of title, main statement and secondary details: white, semibold, never grey.
@Composable
internal fun RowTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        KlammerUmbruch.rowsForDisplay(text), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface, modifier = modifier,
    )
}

// Row with traffic light, title and a sentence; a tap opens the details.
@Composable
internal fun TrafficLightRow(titel: String, ampel: Ampel?, satz: String?, unter: String? = null, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrafficLightDot(trafficLightSymbol(ampel), trafficLightColor(ampel), Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            // [R26] Title white and semibold, main statement white, secondary detail grey and at most two lines
            RowTitle(titel)
            if (!satz.isNullOrBlank()) Text(KlammerUmbruch.rowsForDisplay(satz), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (!unter.isNullOrBlank()) DotSeparatedText(unter, maxZeilen = 2)
        }
        if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            ChevronRight()
        }
    }
}

// Sheet for details: title, name of the security, below it the content to scroll.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ValuationDetailSheet(titel: String, name: String, onDismiss: () -> Unit, inhalt: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().scrollWithSavedPosition().padding(bottom = 32.dp)) {
            Text(titel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            NameText(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            SubcategoryContent { WithSourcesAppendix { inhalt() } }
        }
    }
}

// What the valuation row needs: today's P/E, target P/E (industry or 15), priced-in, past and
// expected growth.
internal data class Bewertungslage(
    val kgv: Double, val zielKgv: Double, val noetig: ReverseDcf.Ergebnis, val bisher: Double?, val erwartet: Double?,
    val bewertung: Bewertungsblick.Bewertung,
    // Fiscal years from which the past growth is calculated (first and last year of the earnings series)
    val von: String? = null, val bis: String? = null,
    // [0.90] Year whose earnings were far below the others (LynchTyp.basiseffekt): the past growth then measures the recovery from it
    val basisJahr: String? = null,
)

// Growth priced into the price for the valuation row: at an earnings peak with the P/E on the average earnings. Second value: true if
// the average applies. Page and report call the same function so that both state the same number.
internal fun requiredGrowthFor(lage: Bewertungslage, p: MarketApi.Profile, schnitt: GewinnSchnitt.Ergebnis?): Pair<ReverseDcf.Ergebnis, Boolean> {
    val spitze = GewinnSchnitt.peakEarningsPe(schnitt, app.tryfolio.engine.BullBear.isCyclical(p.sector, p.industry)) != null
    val schnittNoetig = if (spitze && schnitt != null && schnitt.kgv > 0) {
        ReverseDcf.growthOf(schnitt.kgv, Bewertungsblick.RENDITE, lage.zielKgv, Bewertungsblick.JAHRE, p.dividendYield)
    } else null
    return (schnittNoetig ?: lage.noetig) to (schnittNoetig != null)
}

// [0.90] The one P/E of the page: price in the trading currency divided by the profile's EPS (statement, diluted), as long as both mean the same
// currency; otherwise the source's P/E (profile before price fetch). Metrics sheet, valuation card, reverse DCF, bands and models all calculate with it so that
// the P/E and EPS do not jump with the fetch (Apple 37,72 vs. 37,05, earnings 8,82 vs. 8,98 $).
internal fun pagePeRatio(p: MarketApi.Profile?, quote: Quote?): Double? {
    if (p != null && !p.jeAktieGesperrt && p.eps > 0.0) {
        val handel = quote?.nativeCurrency.orEmpty()
        val np = quote?.nativePrice ?: 0.0
        if (np > 0.0 && (p.financialCurrency.isBlank() || handel.isBlank() || p.financialCurrency == handel)) {
            (np / p.eps).takeIf { it.isFinite() && it > 0.0 }?.let { return it }
        }
    }
    return Bewertungsblick.priceEarningsOrNull(p?.trailingPe, quote?.peRatio)
}

internal fun assessValuation(p: MarketApi.Profile, quote: Quote?, branche: Double?): Bewertungslage? {
    val kgv = pagePeRatio(p, quote) ?: return null
    if (p.eps < 0 || p.jeAktieGesperrt) return null
    val zielKgv = Bewertungsblick.targetPe(branche)
    val noetig = ReverseDcf.growthOf(kgv, Bewertungsblick.RENDITE, zielKgv, Bewertungsblick.JAHRE, p.dividendYield) ?: return null
    val bisher = ReverseDcf.pastGrowth(p.yearly.map { it.earnings })
    val erwartet = p.forwardPe.takeIf { it > 0 }?.let { (kgv / it - 1.0) * 100.0 }
        ?: p.mehr.gewinnWachstumFolgejahr.takeIf { it != 0.0 }
    val jahre = p.yearly.map { it.label.take(4) }.filter { j -> j.length == 4 && j.all { it.isDigit() } }
    val mitZeitraum = bisher != null && jahre.size == p.yearly.size && jahre.size >= 2
    return Bewertungslage(
        kgv, zielKgv, noetig, bisher, erwartet, Bewertungsblick.valuationOf(noetig.wachstum, bisher, erwartet),
        von = jahre.firstOrNull().takeIf { mitZeitraum }, bis = jahre.lastOrNull().takeIf { mitZeitraum },
        basisJahr = jahre.firstOrNull().takeIf { bisher != null && jahre.size == p.yearly.size && app.tryfolio.engine.LynchTyp.isStartYearWeak(p.yearly.map { it.earnings }) },
    )
}

// Market capitalization in the reporting currency; quote.marketCap is in euros. null if no conversion is possible.
internal fun marketCapInReportCurrency(waehrung: String, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): Double? = run {
    val r = ExchangeRates.rate(waehrung, fx) ?: return@run null
    quote?.marketCap?.takeIf { it > 0 }?.let { it * r }
        ?: p.marketCap.takeIf { it > 0 }?.let { mc -> ExchangeRates.majorRate(quote?.nativeCurrency.orEmpty(), fx)?.let { mc / it * r } }
}

// Measurements of the balance sheet row with names: Piotroski measures the development against the prior year, Altman the current state. The same levels as in
// the „Bilanzqualitaet“ card (Qualitaet.stufe, Zone), also for the quality check of the models.
internal fun balanceSheetChecks(f: Qualitaet.Piotroski?, z: Qualitaet.Altman?, schuldenKritisch: Boolean): List<String> {
    val t = Widerspruch081Texte
    return listOfNotNull(
        f?.takeIf { it.geprueft > 0 }?.let { p ->
            val stufe = Qualitaet.levelOf(p)
            if (stufe == null) t.t("b.pio.ohne", p.score.toString(), p.geprueft.toString())
            else t.t("b.pio", p.score.toString(), p.geprueft.toString(), t.t("b.stufe." + stufe.name))
        },
        z?.let { t.t("b.alt", t.t("b.zone." + it.zone.name)) },
        if (schuldenKritisch) t.t("b.schulden") else null,
    )
}

// Lines below the finance row: period, reason for the traffic light (every light except green states its own) and for an
// outlier year both readings of the growth (without and with the year).
internal fun financialsSubtitle(
    zeitraum: String?, urteil: Widerspruch.Urteil?, umsatzPct: Double?, gewinnPct: Double?,
    lesarten: Widerspruch.Lesarten?, sonder: Widerspruch.Sonder?,
    verlustLage: Widerspruch.VerlustLage = Widerspruch.VerlustLage.KEINE, betrag: (Double) -> String,
): String? {
    val t = Widerspruch081Texte
    val zeilen = ArrayList<String>()
    zeitraum?.let { zeilen.add(it) }
    val gruende = urteil?.gruende.orEmpty()
    val normal = gruende.filter { it != Widerspruch.Grund.AUSREISSER }.map {
        when (it) {
            Widerspruch.Grund.UMSATZ_FAELLT -> t.t("g.umsatz.faellt", Fmt.pct(abs(umsatzPct ?: 0.0), 0))
            Widerspruch.Grund.UMSATZ_FLACH -> t.t("g.umsatz.flach", Fmt.signedPct(umsatzPct ?: 0.0, 0))
            Widerspruch.Grund.VERLUST -> t.t("g.verlust")
            Widerspruch.Grund.GEWINN_FAELLT ->
                if (verlustLage == Widerspruch.VerlustLage.GROESSER) Runde7bTexte.t("a.verlust.groesser", Fmt.pct(abs(gewinnPct ?: 0.0), 0))
                else t.t("g.gewinn.faellt", Fmt.pct(abs(gewinnPct ?: 0.0), 0))
            Widerspruch.Grund.VERLUST_BLEIBT -> app.tryfolio.i18n.Rest081Texte.t("fin.verlust")
            else ->
                if (verlustLage == Widerspruch.VerlustLage.GROESSER) Runde7bTexte.t("a.verlust.groesser", Fmt.pct(abs(gewinnPct ?: 0.0), 0))
                // „leicht“ (slightly) only down to minus 5 percent, beyond that simply declining (from minus 15 percent „fällt um“)
                else t.t(if ((gewinnPct ?: 0.0) > -5.0) "g.gewinn.minus" else "g.gewinn.minus2", Fmt.signedPct(gewinnPct ?: 0.0, 0))
        }
    }
    if (normal.isNotEmpty()) zeilen.add(t.t("g.grund", normal.joinToString(", ")))
    return zeilen.joinToString("\n").ifEmpty { null }
}

// Sentence on the outlier year: only in the finance sheet, not in the row.
internal fun financialsOutliers(
    urteil: Widerspruch.Urteil?, lesarten: Widerspruch.Lesarten?, sonder: Widerspruch.Sonder?, betrag: (Double) -> String,
): String? {
    val t = Widerspruch081Texte
    val ausreisser = Widerspruch.Grund.AUSREISSER in urteil?.gruende.orEmpty()
    val satz = when {
        // Outlier year between start and end: both series have the same growth, one number says it more honestly than two identical ones
        lesarten != null && lesarten.gleich -> Runde7bTexte.t(
            "a.ausreisser.mitte", lesarten.jahr.toString(), lesarten.mit?.let { Fmt.signedPct(it, 1) }.orEmpty(), betrag(lesarten.medianOhne),
        )
        lesarten != null -> t.t(
            "g.ausreisser", lesarten.jahr.toString(), lesarten.ohne?.let { Fmt.signedPct(it, 1) } ?: t.t("g.na"),
            lesarten.mit?.let { Fmt.signedPct(it, 1) } ?: t.t("g.na"), betrag(lesarten.medianOhne),
        )
        ausreisser && sonder != null -> t.t("g.ausreisser.median", sonder.jahr.toString(), betrag(sonder.median))
        else -> null
    }
    return satz?.let { if (ausreisser) t.t("g.grund", it) else it }
}

// Piotroski and Altman from the annual statements; the market capitalization for Altman in the reporting currency.
internal fun qualityFrom(jahre: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): Pair<Qualitaet.Piotroski?, Qualitaet.Altman?> {
    val f = Qualitaet.piotroski(jahre)
    val letztes = jahre.lastOrNull()
    val waehrung = letztes?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    // [0.90] Manufacturer with a finance arm: no Altman Z (customer loans would count as industrial debt)
    val z = letztes?.takeIf { !Qualitaet.isFinancialSegment(p.industry, jahre) }?.let { l -> Qualitaet.modelVariant(p.sector, p.industry)?.let { Qualitaet.altman(l, marketCapInReportCurrency(waehrung, p, quote, fx), it) } }
    return f to z
}

// Price/cash flow, interest coverage, ROIC and owner earnings from the last fiscal year; banks and insurers excluded as with
// Piotroski and Altman.
internal fun capitalMetricsFrom(jahre: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>, sbcModus: Int = app.tryfolio.engine.Aktienverguetung.AUTO): Kapitalkennzahlen.Ergebnis? {
    if (Qualitaet.isExcludedByTemplate(p.sector, p.industry)) return null
    val waehrung = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    return Kapitalkennzahlen.computeFrom(jahre, marketCapInReportCurrency(waehrung, p, quote, fx), sbcModus)
}

// Earnings yield and return on capital of the magic formula; banks, insurers and utilities excluded as in the finder template.
internal fun magicFormulaFrom(jahre: List<Qualitaet.Jahr>, p: MarketApi.Profile, quote: Quote?, fx: Map<String, Double>): Pair<Double, Double>? {
    if (Qualitaet.isExcludedByTemplate(p.sector, p.industry) || p.sector.lowercase().contains("utilit")) return null
    val waehrung = jahre.lastOrNull()?.waehrung?.ifBlank { null } ?: p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    return FinderRaster.magicFormula(jahre, marketCapInReportCurrency(waehrung, p, quote, fx))
}

@Composable
internal fun ValuationAndMetrics(
    state: AppState,
    symbol: String,
    name: String,
    quote: Quote?,
    profile: MarketApi.Profile?,
    aktie: Boolean,
    kern: List<Pair<String, String>>,
    seite: SeitenWaehrung,
    onRowClick: (String) -> Unit,
    aktion: (String) -> Pair<String, () -> Unit>?,
    onAlle: () -> Unit,
    onFinanzen: (String?) -> Unit,
    onVergleich: () -> Unit,
    // On the security page loaded data stays in the memo: when scrolling back nothing is fetched again
    merker: SeitenMerker? = null,
    // The main source of the metrics is switched off: verdicts based on data from there do not exist
    luecke: Boolean = false,
    // Opens a route of the app (cycle row below the Lynch type)
    oeffnen: ((String) -> Unit)? = null,
) {
    var blatt by remember(symbol) { mutableStateOf<String?>(null) }
    SectionHeader(if (aktie) S.bkTitel else S.keyFigures)
    // Without metrics (crypto, ETF, index without network) the reason is shown, not just "Alle Kennzahlen" (3310)
    if (!aktie && kern.isEmpty()) Text(
        app.tryfolio.i18n.Runde12Texte.t(if (state.market.isOffline()) "leer.netz" else "kz.fehlen"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
    )
    val p = profile
    // Values that Yahoo left empty and that are calculated from the SEC statements: source in the page's appendix
    if (p != null && p.secFelder.isNotEmpty()) ReportSources(QuelleLink("SEC EDGAR", "https://www.sec.gov/edgar/sec-api-documentation"))
    if (p != null && p.esefFelder.isNotEmpty()) ReportSources(QuelleLink(app.tryfolio.market.EsefRueckfall.QUELLE_NAME, app.tryfolio.market.EsefRueckfall.QUELLE_SEITE))
    // P/E on average earnings: separate row below the forward P/E, the note on earnings peaks and
    // loss years is in the valuation
    var jahreSchnitt by remembered<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
    LaunchedEffect(symbol, aktie) { if (aktie && jahreSchnitt == null) jahreSchnitt = state.annualStatements(symbol) }
    val schnitt = if (aktie && p != null) rememberAverageEarnings(state, symbol, quote, p, seite, jahreSchnitt) else null
    val zeilen = remember(kern, schnitt) {
        val i = kern.indexOfFirst { it.first == S.forwardPe }
        if (schnitt == null || i < 0) kern else kern.take(i + 1) + (S.kgvSchnitt to "${Fmt.num(schnitt.kgv)}×") + kern.drop(i + 1)
    }
    StatPages(listOf(zeilen), onRowClick = onRowClick, aktion = aktion)
    if (aktie && p != null) {
        val fx by state.market.fxKurse.collectAsStateWithLifecycle()
        // Valuation: priced-in growth against the past one, plus the fair value at past growth
        var branche by remembered<Double?>(merker, "kz/branche") { null }
        var brancheGeholt by remembered(merker, "kz/brancheGeholt") { false }
        LaunchedEffect(symbol) {
            if (brancheGeholt) return@LaunchedEffect
            branche = sectorPe(state, symbol)
            brancheGeholt = true
        }
        val lage = remember(p, quote?.peRatio, branche) { assessValuation(p, quote, branche) }
        // Earnings peak: the last annual earnings are far above the average, and earnings fluctuate (cyclical industry
        // or a decline in the series). P/E and fair value from the peak earnings then look too cheap. Whoever earns more
        // every year keeps their valuation and only gets the note.
        val spitze = GewinnSchnitt.peakEarningsPe(schnitt, app.tryfolio.engine.BullBear.isCyclical(p.sector, p.industry)) != null
        val bank = Bewertungsblick.isBalanceSheetBusiness(p.industry)
        if (bank) {
            // Banks and insurers by book value and return on equity (5.94), the P/E says little for them
            // [0.90] The bank's cost of capital from the central rate (interest by trading currency, premium, beta, country premium), as in the models
            val umfeld = rememberCapitalEnvironment(state, quote?.nativeCurrency.orEmpty())
            val kosten = remember(p, umfeld, state.riskFree) {
                val z = umfeld?.zins ?: app.tryfolio.engine.Kapitalkosten.Zins(state.riskFree * 100.0, app.tryfolio.engine.Kapitalkosten.ZinsQuelle.EINSTELLUNG)
                app.tryfolio.engine.Kapitalkosten.sentenceOrRate(z.wert, z.quelle, p.beta.takeIf { it != 0.0 }, umfeld?.erp ?: app.tryfolio.engine.Kapitalkosten.ERP_FEST, countryPremiumFor(p.country)).eigenkapital
            }
            val b = remember(p, kosten) { Bewertungsblick.bankValuation(p.priceToBook, p.returnOnEquity, p.beta.takeIf { it != 0.0 }, kosten) }
            if (b != null) TrafficLightRow(
                S.bkBewertung, b.ampel,
                S.bkBankSentence(Fmt.num(b.kbv, 2), Fmt.pct(b.roe, 1), b.angemessen?.let { Fmt.num(it, 2) }),
                S.bkBankSubtitle(Fmt.pct(b.kapitalkosten, 1), Fmt.pct(Bewertungsblick.BANK_WACHSTUM, 0)),
                onClick = onAlle,
            )
        } else if (lage != null && luecke && (lage.erwartet == null || lage.bisher == null)) {
            // Without the data of the switched-off source the verdict turns out differently than with it: none instead of a skewed one
            TrafficLightRow(S.bkBewertung, null, app.tryfolio.i18n.Runde15Texte.t("kz.keinUrteil", app.tryfolio.i18n.Runde12Texte.sourceNameOf(app.tryfolio.engine.Quellenrang.Q.YAHOO)), null) { blatt = "bewertung" }
        } else if (lage != null) {
            // At an earnings peak the row calculates with the average earnings of recent years: the P/E from the peak earnings
            // would otherwise imply almost no growth and give a wrong picture
            val (e, istSchnitt) = requiredGrowthFor(lage, p, schnitt)
            val schnittNoetig = e.takeIf { istSchnitt }
            // Kind: 1 more than (upper bound), -1 less than (lower bound), 2 earnings may even shrink
            val art = when {
                e.ausserhalb -> if (e.wachstum > 0) 1 else -1
                e.wachstum < 0 -> 2
                else -> 0
            }
            // The row names the same two numbers as the sheet behind it: the growth priced in (reverse DCF) and the past
            // (otherwise the expected) growth. The traffic light compares exactly these two.
            fun wz(v: Double) = if (v >= 0) Fmt.pct(v, 1) else Fmt.signedPct(v, 1)
            val steckt = if (e.ausserhalb) app.tryfolio.i18n.Bewertung086Texte.t(if (e.wachstum > 0) "z.ueber" else "z.unter", Fmt.pct(abs(e.wachstum), 0)) else wz(e.wachstum)
            val vgl = lage.bisher ?: lage.erwartet
            val abstandText = app.tryfolio.i18n.Bewertung086Texte.t(
                when {
                    vgl == null -> "z.wachstum.nur"
                    lage.bisher != null && lage.von != null && lage.bis != null -> "z.wachstum.bisherJahre"
                    lage.bisher != null -> "z.wachstum.bisher"
                    else -> "z.wachstum.erwartet"
                },
                steckt, vgl?.let { wz(it) }.orEmpty(), lage.von.orEmpty(), lage.bis.orEmpty(),
            ) + (lage.basisJahr?.takeIf { lage.bisher != null }?.let { ". " + app.tryfolio.i18n.Fassung090Befunde2Texte.t("z.basisjahr", it) } ?: "")
            // [0912] One decision for the row and the dot of the balance (valuationSignalForPage)
            val ampel = valuationSignalForPage(lage, p, schnitt).first
            // Period in the title: the P/E calculates with the last twelve months, at an earnings peak with the average of the years
            TrafficLightRow(Widerspruch081Texte.t(if (schnittNoetig != null) "z.bewertung.schnitt" else "z.bewertung"), ampel, abstandText, null) { blatt = "bewertung" }
        } else if (p.eps < 0 || (quote?.peRatio ?: 0.0) < 0) {
            TrafficLightRow(S.bkBewertung, null, S.bkBewertungVerlust, null) { blatt = "bewertung" }
        }
        // Balance sheet of a bank: return on total assets and equity ratio (5.94)
        if (bank) {
            var jahre by remembered<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
            LaunchedEffect(symbol) { if (jahre == null) jahre = state.annualStatements(symbol) }
            val letztes = jahre?.lastOrNull()
            val bb = remember(p, letztes) {
                // [0.90] Insurers: the equity ratio thresholds (8 % and 5 %) are banking rules; an insurer is measured only on return on total assets
                Bewertungsblick.bankBalanceSheet(p.mehr.gesamtkapitalRendite, Bewertungsblick.equityRatio(letztes?.bilanzsumme, letztes?.verbindlichkeiten).takeIf { !p.industry.lowercase().contains("insurance") })
            }
            if (bb != null) TrafficLightRow(
                S.balance, bb.ampel, S.bkBankBalanceSentence(bb.roa?.let { Fmt.pct(it, 2) }, bb.ekQuote?.let { Fmt.pct(it, 1) }), S.bkBankBilanzUnter,
                onClick = onAlle,
            )
            // [0.84] US bank quality metrics and bank failures (FDIC BankFind Suite API, public domain)
            FdicBankCard(symbol, name, quote, p)
        }
        // Balance sheet: traffic light and one sentence, Piotroski and Altman only in the sheet
        if (!Qualitaet.isExcludedByTemplate(p.sector, p.industry)) {
            var jahre by remembered<List<Qualitaet.Jahr>?>(merker, "kz/jahre") { null }
            // An empty response (network, source pausing) does not stick: a second attempt after a short interval
            LaunchedEffect(symbol) {
                if (jahre.isNullOrEmpty()) jahre = state.annualStatements(symbol)
                if (jahre.isNullOrEmpty()) { kotlinx.coroutines.delay(4_000L); jahre = state.annualStatements(symbol) }
            }
            val j = jahre
            if (j == null) TrafficLightRow(S.balance, null, S.loading, null, null)
            else {
                // [0912] One decision for the row and the dot of the balance (balanceSignalForPage): Piotroski and Altman, a critical row under
                // „Stabilitaet“ in the sheet downgrades green to yellow
                // The row is always there, even without statements or without a traffic light (never lose access to the sheet): Beneish and
                // earnings quality in the sheet need neither Piotroski nor Altman. If the list is empty, row and sheet say so
                // with the same note (S.qsKeineDaten, in the sheet from the quality card).
                val sb = remember(j, p, quote?.marketCap, fx) { balanceSignalForPage(j, p, quote, fx) }
                run {
                    val jahr = j.lastOrNull()?.ende?.take(4).orEmpty()
                    TrafficLightRow(
                        if (jahr.isBlank()) S.balance else Widerspruch081Texte.t("b.titel", jahr), sb?.ampel,
                        null, if (j.isEmpty()) S.qsKeineDaten else null,
                    ) { blatt = "bilanz" }
                }
            }
        }
        // Growth: revenue and earnings of the last fiscal year in the page's currency
        // Earnings and revenue from the annual statements where the source's chart deviates: page and report state the same number
        val pj = remember(p, jahreSchnitt) { app.tryfolio.market.ProfilPlausibel.reconcileFiscalYears(p, jahreSchnitt) }
        val latest = pj.yearly.lastOrNull()
        val prev = pj.yearly.dropLast(1).lastOrNull()
        val umsatz = latest?.revenue?.takeIf { it > 0 } ?: p.revenue.takeIf { it > 0 }
        if (umsatz != null) {
            val fw = p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
            // Quarterly growth only without a fiscal year, otherwise it would not match the label
            val uw = Bewertungsblick.changeBetween(Widerspruch.positiveAnnualValue(latest?.revenue), Widerspruch.positiveAnnualValue(prev?.revenue)) ?: p.revenueGrowth.takeIf { it != 0.0 && latest == null }
            // Missing earnings arrive as 0 and say nothing: without a value no row, no change, no reason
            val gewinn = Widerspruch.positiveAnnualValue(latest?.earnings)
            val gewinnVor = Widerspruch.positiveAnnualValue(prev?.earnings)
            val gw = Bewertungsblick.changeBetween(gewinn, gewinnVor)
            val verlustLage = Widerspruch.lossSituation(gewinn, gewinnVor)
            // Two clear rows: revenue and earnings with the amount on the right and the change as a colored triangle with percent
            val wechsel = Bewertungsblick.changeOver(gewinn, gewinnVor)
            // Special situation and outlier year from the annual statements: no red cross just because of a one-off year, the
            // reason for every traffic light is below the row, for an outlier both readings of the growth
            val sonder = remember(jahreSchnitt) { jahreSchnitt?.let { Widerspruch.specialSituation(it) } }
            val lesarten = remember(jahreSchnitt) { jahreSchnitt?.let { Widerspruch.earningsReadings(it) } }
            val urteil = Widerspruch.verdictOf(uw, gw, gewinn, gewinnVor, sonder != null)
            val finUnter = financialsSubtitle(
                null, urteil, uw, gw, lesarten, sonder, verlustLage = verlustLage,
            ) { seite.compacted(it, fw) }
            val ausreisserSatz = financialsOutliers(urteil, lesarten, sonder) { seite.compacted(it, fw) }
            FinancialsRow(
                urteil?.ampel,
                seite.compacted(umsatz, fw), uw,
                gewinn?.let { seite.compacted(it, fw) }, gw, wechsel?.let { S.finChange(it.name) }, wechsel?.let { if (it == Bewertungsblick.Wechsel.VERLUST_ZU_GEWINN) 1.0 else -1.0 },
                // The period is in the title (fiscal year and prior year), not in a separate line below
                finUnter, latest?.label?.takeIf { it.isNotBlank() }?.let { Widerspruch081Texte.t("g.titelJahr", it.take(4)) } ?: Widerspruch081Texte.t("g.titel"),
                gewinnVerlust = gw?.let { g ->
                    when (verlustLage) {
                        Widerspruch.VerlustLage.KLEINER -> Runde7bTexte.t("a.verlust.kleiner", Fmt.pct(abs(g), 0))
                        Widerspruch.VerlustLage.GROESSER -> Runde7bTexte.t("a.verlust.groesser", Fmt.pct(abs(g), 0))
                        Widerspruch.VerlustLage.KEINE -> null
                    }
                },
            ) { onFinanzen(ausreisserSatz) }
        }
        // [0.78] Levermann score and Lynch type
        ValuationMethodRows(state, symbol, name, quote, p, jahreSchnitt, schnitt, merker, oeffnen)
    }
    ActionLineWide(S.bwAlleKennzahlen, onClick = onAlle)
    if (aktie) NavRow(S.kvEinstieg, onClick = onVergleich)
    // The company's industry: the most heavily weighted stocks of the sector, sub-industries, funds
    val sektor = profile?.sector.orEmpty()
    if (aktie && sektor.isNotBlank()) NavRow(app.tryfolio.i18n.Runde24Texte.t("br.zeile", S.sectorName(sektor)), onClick = { blatt = "branche" })

    when (blatt) {
        "bewertung" -> ValuationSheet(state, symbol, name, quote, profile, seite) { blatt = null }
        "bilanz" -> BalanceSheetSheet(state, symbol, name, quote, profile) { blatt = null }
        "branche" -> IndustrySheet(state, profile?.sector.orEmpty(), profile?.industry.orEmpty(), onRowClick) { blatt = null }
    }
}

// Valuation details: what is priced in (with selectable assumptions) and the fair value to calculate yourself.
@Composable
internal fun ValuationSheet(state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, seite: SeitenWaehrung, onDismiss: () -> Unit) {
    // Earnings peak: the same P/E on the average earnings as in the page's valuation row, so that row, sheet and
    // calculator state the same priced-in growth
    var jahre by remember(symbol) { mutableStateOf<List<Qualitaet.Jahr>?>(null) }
    LaunchedEffect(symbol) { if (jahre == null) jahre = runCatching { state.annualStatements(symbol) }.getOrNull() }
    val schnitt = if (profile != null) rememberAverageEarnings(state, symbol, quote, profile, seite, jahre) else null
    val spitzenKgv = profile?.let { GewinnSchnitt.peakEarningsPe(schnitt, app.tryfolio.engine.BullBear.isCyclical(it.sector, it.industry)) }
    ValuationDetailSheet(S.bkBewertung, name, onDismiss) {
        ValuationSheetContent(state, symbol, quote, profile, spitzenKgv)
    }
}

// Content of the valuation sheet in its final order. What is immediately available from the profile (what is priced in, fair values,
// self-calculator) comes first; the card „Bewertung gegen die eigene Geschichte“ loads prices and reports from the network and therefore
// is at the very bottom with a fixed placeholder. This way nothing visible moves down while loading (previously it was at the top, stayed
// empty until the response and then pushed everything away).
@Composable
internal fun ValuationSheetContent(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, spitzenKgv: Double?) {
    ReverseDcfCard(state, symbol, quote, profile, spitzenKgv)
    FairPeAndEarningsValue(state, symbol, quote, profile)
    if ((profile?.eps ?: 0.0) > 0) {
        SectionHeader(S.bkFairSelbst)
        FairValueTool(state, symbol, profile, spitzenKgv)
    } else ToolNote(S.bkBewertungVerlust)
    ValuationRangeCard(state, symbol, quote, profile, platzhalter = true)
}

// Balance sheet details: Piotroski F-score with all checks and Altman Z-score.
@Composable
internal fun BalanceSheetSheet(state: AppState, symbol: String, name: String, quote: Quote?, profile: MarketApi.Profile?, onDismiss: () -> Unit) {
    ValuationDetailSheet(S.balance, name, onDismiss) {
        QualityCard(state, symbol, quote, profile)
        profile?.let { StabilitySection(it, state, symbol) }
    }
}

// Further metrics of a stock for the sheet „Alle Kennzahlen“, in groups. Dividend growth and change in the
// share count come from dividends and annual statements that are only loaded in the sheet.
@Composable
internal fun additionalMetrics(
    state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, seite: SeitenWaehrung,
    // Rows of the page that belong at the front in „Bewertung“ and „Dividende“
    vorn: Pair<List<Pair<String, String>>, List<Pair<String, String>>>? = null,
): List<Pair<String, List<Pair<String, String>>>> {
    var dividendenWachstum by remember(symbol) { mutableStateOf<Double?>(null) }
    // Dividend of the last twelve months from the payments in euros, the same number as in the financial sheet
    var dividendeZwoelf by remember(symbol) { mutableStateOf<Double?>(null) }
    // Twelve-month price change from the daily prices, the same calculation as for the Levermann score
    var kurs12 by remember(symbol) { mutableStateOf<Double?>(null) }
    var aktienJahr by remember(symbol) { mutableStateOf<Double?>(null) }
    var abschluss by remember(symbol) { mutableStateOf<List<Qualitaet.Jahr>>(emptyList()) }
    LaunchedEffect(symbol) {
        // The long series: growth needs at least two full years
        val ev = runCatching { state.dividendPastPayments(symbol) }.getOrDefault(emptyList())
        if (ev.isNotEmpty()) {
            val d = Analysis.dividends(ev)
            dividendenWachstum = d.growth
            dividendeZwoelf = d.trailing.takeIf { it > 0 }
        }
        kurs12 = runCatching { app.tryfolio.engine.Levermann.priceReaction(state.earningsCandles(symbol), 12) }.getOrNull()
        val j = runCatching { state.annualStatements(symbol) }.getOrDefault(emptyList())
        abschluss = j
        val a = j.lastOrNull()?.aktien
        val b = j.dropLast(1).lastOrNull()?.aktien
        aktienJahr = Bewertungsblick.changeBetween(a, b)
    }
    val fx by state.market.fxKurse.collectAsStateWithLifecycle()
    val m = p.mehr
    val fw = p.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    val hw = quote?.nativeCurrency.orEmpty()
    fun multiplyBy(v: Double) = "${Fmt.num(v, 1)}×"
    fun pct(v: Double) = Fmt.pct(v, 1)
    // Market capitalization in the reporting currency for the free cash flow yield
    val boersenwert = p.marketCap.takeIf { it > 0 }?.let { mc -> seite.nach(fw).convertAmount(mc, ExchangeRates.majorCurrency(hw)).takeIf { it.second == fw }?.first }
    val kap = remember(abschluss, p, quote?.marketCap, fx) { capitalMetricsFrom(abschluss, p, quote, fx, state.sbcMode()) }
    val zauber = remember(abschluss, p, quote?.marketCap, fx) { magicFormulaFrom(abschluss, p, quote, fx) }
    val schnitt = rememberAverageEarnings(state, symbol, quote, p, seite, abschluss)
    // [0.81] One value for free cash flow in the row and in the yield: the last twelve months from the statements, otherwise Yahoo's value
    // from financialData (before, the row showed one and the yield the other, with 85 Mio. next to 5,3 % yield)
    // For banks and insurers free cash flow says nothing (deposits and loans run through operating cash flow): no row (round 8b, 987)
    val fcfWert = if (Qualitaet.isExcludedByTemplate(p.sector, p.industry)) null else abschluss.lastOrNull()?.freierCashflowLaufend ?: p.freeCashflow.takeIf { it != 0.0 }
    val bewertung = listOfNotNull(
        schnitt?.let { S.kgvSchnitt to "${Fmt.num(it.kgv)}×" },
        p.priceToSales.takeIf { it > 0 }?.let { S.bkKuv to multiplyBy(it) },
        p.priceToBook.takeIf { it > 0 }?.let { S.priceToBook to multiplyBy(it) },
        p.evToEbitda.takeIf { it > 0 }?.let { KennzahlHinweise.setRowSubtitle(S.bkEvEbitda, multiplyBy(it), app.tryfolio.i18n.Bewertung086Texte.t("kz.evEbitda.hint")); S.bkEvEbitda to multiplyBy(it) },
        kap?.kursCashflow?.let { S.bkKursCashflow to multiplyBy(it) },
        m.peg.takeIf { it > 0 }?.let { S.bkPeg to Fmt.num(it, 2) },
        // Free cash flow of the last twelve months from the statements, otherwise Yahoo's value from financialData
        fcfWert?.let { fcf ->
            if (boersenwert != null && boersenwert > 0) S.bkFcfRendite to Fmt.signedPct(fcf / boersenwert * 100, 1) else null
        },
        kap?.ownerRendite?.let { S.bkOwnerEarnings to Fmt.signedPct(it, 1) },
    )
    // Margin, EBITDA margin and share count of the source only if they fit the statements and the market capitalization
    val letzterAbschluss = abschluss.lastOrNull()
    fun isMarginUsable(v: Double, betrag: Double?) = Runde18.isMarginPlausible(v, betrag, letzterAbschluss?.umsatz)
    val ebitdaBetrag = m.ebitdaMarge.takeIf { it != 0.0 }?.let { mm -> letzterAbschluss?.umsatz?.let { u -> u * mm / 100.0 } }
    val rentabel = listOfNotNull(
        p.returnOnEquity.takeIf { it != 0.0 }?.let { S.returnOnEquity to pct(it) },
        m.gesamtkapitalRendite.takeIf { it != 0.0 }?.let { S.bkGesamtkapitalRendite to pct(it) },
        kap?.roic?.let { S.bkRoic to pct(it) },
        zauber?.let { S.bkZauberGewinn to pct(it.first) },
        zauber?.let { S.bkZauberKapital to pct(it.second) },
        // [0.90] Banks and insurers: the source's gross margin and current ratio say nothing for them (Allianz: current ratio 173), the rows are omitted
        p.grossMargin.takeIf { it != 0.0 && !Qualitaet.isExcludedByTemplate(p.sector, p.industry) && isMarginUsable(it, letzterAbschluss?.bruttogewinn) }?.let { S.grossMargin to pct(it) },
        p.operatingMargin.takeIf { it != 0.0 && isMarginUsable(it, letzterAbschluss?.ebit) }?.let { S.operatingMargin to pct(it) },
        m.ebitdaMarge.takeIf { it != 0.0 && !app.tryfolio.engine.Runde20.isEbitdaWrong(ebitdaBetrag ?: 0.0, letzterAbschluss?.umsatz, p.grossMargin, letzterAbschluss?.bruttogewinn) }?.let { S.bkEbitdaMarge to pct(it) },
        // [0.90] If the source's margin does not match the statement (Nestle: source 8,4 %, statement different), the margin of the last statement is shown instead of no row
        (p.profitMargin.takeIf { it != 0.0 && isMarginUsable(it, letzterAbschluss?.nettogewinn) }
            ?: letzterAbschluss?.let { j -> j.nettogewinn?.takeIf { it.isFinite() }?.let { n -> j.umsatz?.takeIf { it > 0.0 && it.isFinite() }?.let { u -> n / u * 100.0 } } }
                ?.takeIf { it.isFinite() && it != 0.0 && kotlin.math.abs(it) < 100.0 })?.let { S.profitMargin to pct(it) },
    )
    val kraft = listOfNotNull(
        p.debtToEquity.takeIf { it > 0 }?.let { S.bkVerschuldung to Fmt.num(it, 2) },
        kap?.zinsdeckung?.let { S.bkZinsdeckung to multiplyBy(it) },
        m.liquiditaet1.takeIf { it > 0 && !Qualitaet.isExcludedByTemplate(p.sector, p.industry) }?.let { S.bkLiquiditaet to Fmt.num(it, 2) },
        // [0.90] Banks and insurers: cash and debt of the source are balance sheet totals (Deutsche Bank 706 and 603 Mrd.), the rows are omitted
        p.totalCash.takeIf { it > 0 && !Qualitaet.isExcludedByTemplate(p.sector, p.industry) }?.let { S.totalCash to seite.compacted(it, fw) },
        p.totalDebt.takeIf { it > 0 && !Qualitaet.isExcludedByTemplate(p.sector, p.industry) }?.let { S.totalDebt to seite.compacted(it, fw) },
        fcfWert?.let { app.tryfolio.i18n.Finanz084Texte.t("fcf.zwoelf") to seite.compacted(it, fw) },
    )
    // A stock without a current dividend shows no values from the past (five-year average, growth): they would contradict
    // the dash at the dividend yield next to them
    val zahltDividende = Dividendenlage.paysDividend(p.dividendYield, p.dividendRate)
    val dividende = listOfNotNull(
        dividendeZwoelf?.let { S.dividendPerShare to seite.amountFor(it, "EUR") }
            ?: p.dividendRate.takeIf { it > 0 }?.let { S.dividendPerShare to seite.amountFor(it, hw) },
        p.payoutRatio.takeIf { it > 0 }?.let { S.payoutRatio to pct(it) },
        m.dividendeFuenfJahre.takeIf { it > 0 && zahltDividende }?.let { S.bkDividendeFuenf to Fmt.pct(it, 2) },
        dividendenWachstum?.takeIf { zahltDividende }?.let { S.bkDividendenWachstum to Fmt.signedPct(it, 1) },
    )
    // Check of the share count against market capitalization divided by price. Without the page's price (not yet loaded) the number counted as
    // usable unchecked and was shown wrong (Novo Nordisk: only B shares); then market capitalization and price of the profile count, both in
    // the trading currency.
    val kursDa = quote != null && quote.marketCap > 0 && quote.price > 0
    val bwPruefung = if (kursDa) quote?.marketCap else p.marketCap.takeIf { it > 0 }
    val kursPruefung = if (kursDa) quote?.price else p.currentPrice.takeIf { it > 0 }
    val aktionaere = listOfNotNull(
        m.leerQuote.takeIf { it > 0 }?.let { S.bkLeerQuote to Fmt.pct(it, 2) },
        m.leerTage.takeIf { it > 0 }?.let { KennzahlHinweise.setRowSubtitle(S.bkLeerTage, Fmt.num(it, 1), app.tryfolio.i18n.Bewertung086Texte.t("kz.leerTage.hint")); S.bkLeerTage to Fmt.num(it, 1) },
        m.insider.takeIf { it > 0 }?.let { S.bkInsider to Fmt.pct(it, 1) },
        m.institutionen.takeIf { it > 0 }?.let { S.bkInstitutionen to Fmt.pct(it, 1) },
        // With a note the number is shown even if it is below market capitalization divided by price: it then counts only one share class
        m.aktien.takeIf { it > 0 && (m.aktienNurGattung || Runde18.isShareCountPlausible(it, bwPruefung, kursPruefung)) }?.let {
            val wert = Fmt.compact(it)
            if (m.aktienNurGattung) KennzahlHinweise.setRowSubtitle(S.bkAktien, wert, app.tryfolio.i18n.Runde18Texte.t("aktienGattung"))
            S.bkAktien to wert
        },
        aktienJahr?.let { S.bkAktienVeraenderung to Fmt.signedPct(it, 1) },
    )
    val erwartung = listOfNotNull(
        if (p.targetLow > 0 && p.targetHigh > 0) S.bkZielSpanne to S.bkFromTo(seite.priceFor(p.targetLow, hw), seite.priceFor(p.targetHigh, hw)) else null,
        m.kurszielMedian.takeIf { it > 0 }?.let { S.bkZielMedian to seite.priceFor(it, hw) },
        m.gewinnErwartet.takeIf { it != 0.0 }?.let { S.bkGewinnErwartet to seite.priceFor(it, fw) },
        m.gewinnWachstumJahr.takeIf { it != 0.0 }?.let { S.bkGewinnWachstumJahr to Fmt.signedPct(it, 1) },
        m.gewinnWachstumFolgejahr.takeIf { it != 0.0 }?.let { S.bkGewinnWachstumFolge to Fmt.signedPct(it, 1) },
        m.umsatzWachstumFolgejahr.takeIf { it != 0.0 }?.let { S.bkUmsatzWachstumFolge to Fmt.signedPct(it, 1) },
        p.earningsDate.takeIf { it > System.currentTimeMillis() - 86_400_000L }?.let { S.bkNaechsteZahlen to Fmt.date(it) },
        (kurs12 ?: m.jahresVeraenderung.takeIf { it != 0.0 })?.let { S.bkJahresVeraenderung to Fmt.signedPct(it, 1) },
    )
    return listOf("BEWERTUNG" to vorn?.first.orEmpty() + bewertung, "RENTABILITAET" to rentabel, "FINANZKRAFT" to kraft,
        "DIVIDENDE" to vorn?.second.orEmpty() + dividende,
        "AKTIONAERE" to aktionaere, "ERWARTUNG" to erwartung).filter { it.second.isNotEmpty() }
}
