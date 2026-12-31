package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Marktkurven
import app.tryfolio.engine.VxKurve
import app.tryfolio.i18n.S

// Market curves (since 5.91): yield curve of the USA and the euro area, below it the VIX curve. Per curve a line for
// today, a month ago and a year ago; short maturities above the ten-year rate carry a red mark.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YieldCurvesSheet(state: AppState, onDismiss: () -> Unit) {
    // null: still loading
    var zins by remember { mutableStateOf<Marktkurven.Zinskurven?>(null) }
    var vix by remember { mutableStateOf<Pair<Marktkurven.Kurve, Marktkurven.Kurve?>?>(null) }
    var vixGeladen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { zins = runCatching { state.yieldCurves() }.getOrNull() ?: Marktkurven.Zinskurven() }
    // 0.88: Sweden (Riksbank) and Brazil (Tesouro Nacional), each with its own fetch; without a response the block is missing
    var schweden by remember { mutableStateOf<Marktkurven.Vergleich?>(null) }
    var brasilien by remember { mutableStateOf<Marktkurven.Vergleich?>(null) }
    LaunchedEffect(Unit) { schweden = runCatching { state.extraYieldCurve(app.tryfolio.market.ZusatzKurvenApi.SCHWEDEN) }.getOrNull() }
    LaunchedEffect(Unit) { brasilien = runCatching { state.extraYieldCurve(app.tryfolio.market.ZusatzKurvenApi.BRASILIEN) }.getOrNull() }
    LaunchedEffect(Unit) { vix = runCatching { state.vixCurves() }.getOrNull(); vixGeladen = true }
    // 5.95: VIX futures curve from the settlement prices of the Cboe Futures Exchange
    var vxTermin by remember { mutableStateOf<VxKurve.Stand?>(null) }
    var vxTerminGeladen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vxTermin = state.vxCurve(); vxTerminGeladen = true }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(S.mkTitel, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(horizontal = 20.dp))
            SectionHeader(S.mkZins)
            val z = zins
            val ch = z?.laender?.get("CH")
            val deutsch = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE
            when {
                z == null -> EmptyHint(S.trLaedt)
                z.usa == null && z.euro == null && z.deutschland == null && ch == null -> EmptyHint(S.mkKeineDaten)
                else -> {
                    z.usa?.let { RateBlock(S.mkUsa, it) }
                    z.euro?.let { RateBlock(S.mkEuro, it) }
                    z.deutschland?.let { RateBlock(S.mkDeutschland, it) }
                        ?: z.laender["DE"]?.heute?.valueFor(Marktkurven.ZEHN_JAHRE)?.let { KeyValueRow(app.tryfolio.i18n.AnleihenTexte.text(deutsch, "kurveTitel.DEMONAT"), Fmt.pct(it, 2)) }
                    ch?.let { RateBlock(app.tryfolio.i18n.AnleihenTexte.text(deutsch, "kurveTitel.CH"), it) }
                }
            }
            schweden?.let { RateBlock(app.tryfolio.i18n.Ideen0712Texte.t("mk.schweden"), it) }
            brasilien?.let {
                RateBlock(app.tryfolio.i18n.Ideen0712Texte.t("mk.brasilien"), it)
                Text(
                    app.tryfolio.i18n.Ideen0712Texte.t("mk.brasilienHinweis"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp),
                )
            }
            NoteInfo(S.mkZinsMehr)

            SectionHeader(S.mkVix)
            val v = vix
            when {
                v == null && !vixGeladen -> EmptyHint(S.trLaedt)
                v == null -> EmptyHint(S.mkKeineDaten)
                else -> {
                    Marktkurven.vixForm(v.first)?.let { f ->
                        Text(
                            S.mkVixForm(f.name), style = MaterialTheme.typography.titleSmall,
                            color = if (f == Marktkurven.VixForm.BACKWARDATION) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                    CurveChart(listOfNotNull(v.first, v.second), { Fmt.num(it, 1) }, emptyList())
                    SourceLine(S.quelleVixYahoo)
                }
            }
            NoteInfo(S.mkVixMehr)

            // 5.95: VIX futures curve; the ratio of the first two monthly contracts says contango or fear
            SectionHeader(S.q5VxTitel)
            val vxT = vxTermin
            when {
                vxT == null && !vxTerminGeladen -> EmptyHint(S.trLaedt)
                vxT == null -> EmptyHint(S.mkKeineDaten)
                else -> {
                    val form = VxKurve.ratioOf(vxT)?.let { VxKurve.displayForm(it) }
                    if (form != null) Text(
                        S.mkVixForm(form.name), style = MaterialTheme.typography.titleSmall,
                        color = if (form == Marktkurven.VixForm.BACKWARDATION) LocalSignal.current.warn else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    VxKurve.ratioOf(vxT)?.let { q ->
                        Text(S.q5VxRatio(Fmt.num(q, 2)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp))
                    }
                    CurveChart(listOf(VxKurve.curveFor(vxT)), { Fmt.num(it, 2) }, emptyList())
                }
            }
            NoteInfo(S.q5VxMehr)
            SourcesAppendix(
                listOfNotNull(
                    QuelleLink(S.ecbAbbrev, "https://www.ecb.europa.eu/stats/financial_markets_and_interest_rates/euro_area_yield_curves/html/index.en.html").takeIf { zins?.euro != null },
                    QuelleLink("Deutsche Bundesbank", "https://www.bundesbank.de/de/statistiken/geld-und-kapitalmaerkte/zinssaetze-und-renditen").takeIf { zins?.deutschland != null },
                    QuelleLink(
                        if (deutsch) app.tryfolio.market.SnbZinskurveApi.QUELLE_DE else app.tryfolio.market.SnbZinskurveApi.QUELLE_EN,
                        app.tryfolio.market.SnbZinskurveApi.SEITE,
                    ).takeIf { ch != null },
                    QuelleLink(app.tryfolio.i18n.Ideen0712Texte.t("mk.quelleRiksbank"), app.tryfolio.engine.ZusatzKurven.RIKSBANK_SEITE).takeIf { schweden != null },
                    QuelleLink(app.tryfolio.i18n.Ideen0712Texte.t("mk.quelleTesouro"), app.tryfolio.engine.ZusatzKurven.TESOURO_SEITE).takeIf { brasilien != null },
                    QuelleLink(S.quelleCboe, VxKurve.SEITE).takeIf { vix != null || vxTermin != null },
                ),
            )
        }
    }
}

// A yield curve with shape, spread of ten years to three months, inverted maturities and chart.
@Composable
private fun RateBlock(titel: String, v: Marktkurven.Vergleich) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Text(titel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp))
        val form = Marktkurven.displayForm(v.heute)
        if (form != null) Text(
            S.mkForm(form.name), style = MaterialTheme.typography.titleSmall,
            color = if (form == Marktkurven.Form.INVERS) signal.warn else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        Marktkurven.gapOf(v.heute)?.let { (kurz, wert) ->
            Text(S.mkGap(S.mkTerm(kurz), (if (wert >= 0) "+" else "−") + Fmt.num(kotlin.math.abs(wert), 2)),
                style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp))
        }
        val zehn = v.heute.valueFor(Marktkurven.ZEHN_JAHRE)
        val invertiert = Marktkurven.invertedPoints(v.heute)
        val texte = if (zehn == null) emptyList() else invertiert.map { p -> S.mkInverted(S.mkTerm(p.tage), Fmt.pct(p.wert, 2), Fmt.pct(zehn, 2)) }
        if (texte.isNotEmpty()) Text(
            texte.joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = signal.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
        )
        Spacer(Modifier.height(6.dp))
        CurveChart(listOfNotNull(v.heute, v.monat, v.jahr), { Fmt.pct(it, 2) }, invertiert.map { it.tage }, texte)
    }
}

// Curves on one axis of maturities at equal spacing (otherwise short maturities would be crowded at the edge).
// The first curve is the current one; markiert carries at these maturities a red mark with text for the crosshair.
@Composable
private fun CurveChart(kurven: List<Marktkurven.Kurve>, format: (Double) -> String, markiert: List<Int>, markenTexte: List<String> = emptyList()) {
    if (kurven.isEmpty()) return
    val achse = remember(kurven) { kurven.flatMap { k -> k.punkte.map { it.tage } }.distinct().sorted() }
    val farben = listOf(MaterialTheme.colorScheme.onSurface, VERGLEICHS_FARBEN[0], VERGLEICHS_FARBEN[1])
    val linien = kurven.mapIndexed { i, k ->
        Linie(
            S.mkReferenceDate(i, Fmt.date(k.tag * 86_400_000L)),
            k.punkte.map { p -> achse.indexOf(p.tage).toLong() to p.wert },
            farben.getOrElse(i) { Kategorie.colorFor(i) },
        )
    }
    val marken = markiert.mapIndexed { i, tage -> Marke(achse.indexOf(tage).toLong(), markenTexte.getOrElse(i) { "" }, kauf = false) }
    ComparisonChart(
        linien = linien,
        format = format,
        hoehe = 190.dp,
        marken = marken,
        zeit = { t -> achse.getOrNull(t.toInt().coerceIn(0, achse.size - 1))?.let { S.mkTerm(it) } ?: "" },
    )
}
