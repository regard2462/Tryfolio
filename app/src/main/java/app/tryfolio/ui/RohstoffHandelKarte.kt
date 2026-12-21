package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Eingepreist
import app.tryfolio.engine.RohstoffHandel
import app.tryfolio.engine.Rohstoffe
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.futuresCurve

// Term structure and options trading for commodities (0.78). The term structure shows the next traded contracts with price
// and distance from the page's price. The options trading relies on the ETF that tracks the commodity
// (engine/RohstoffHandel.kt); without an ETF with options or without data the section is dropped.
@Composable
internal fun CommodityTradingCard(state: AppState, symbol: String, name: String, kurs: Double, waehrung: String, merker: SeitenMerker) {
    val termin = remember(symbol) { RohstoffHandel.dateOfEvent(symbol) }
    val etf = remember(symbol) { RohstoffHandel.etf(symbol) }
    if (termin == null && etf == null) return
    Column(Modifier.fillMaxWidth()) {
        if (termin != null) FuturesCurve(state, symbol, termin, kurs, waehrung, merker)
        if (etf != null) OptionsViaEtf(state, symbol, name, etf, merker)
    }
}

@Composable
private fun FuturesCurve(state: AppState, symbol: String, termin: RohstoffHandel.Termin, kurs: Double, waehrung: String, merker: SeitenMerker) {
    var kurve by remembered<List<Pair<Eingepreist.Kontrakt, Double>>?>(merker, "rohhandel/kurve") { null }
    LaunchedEffect(symbol) { if (kurve == null) kurve = runCatching { state.futuresCurve(termin, 6) }.getOrNull() }
    val zeilen = remember(kurve, kurs) { RohstoffHandel.linesFor(kurve.orEmpty(), kurs) }
    if (zeilen.size < 2) return
    // Core: direction of the curve at the last contract, annualized
    val ende = zeilen.last()
    val art = ende.aufsJahr?.let { if (it >= 1.0) 0 else if (it <= -1.0) 1 else 2 } ?: 2
    KeySection(
        S.rawForm("t.titel"),
        KernZeile(listOf(KernTeil(S.rawForm("t.kern.$art"))), ende.aufsJahr?.let { KernTeil(Fmt.signedPct(it, 1) + " " + S.rawForm("t.jahr")) }),
        merker, "rohhandel/kurve",
    ) {
        val grau = MaterialTheme.colorScheme.onSurfaceVariant
        @Composable
        fun Reihe(a: String, b: String, c: String, kopf: Boolean) {
            val stil = if (kopf) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodyMedium
            val farbe = if (kopf) grau else MaterialTheme.colorScheme.onSurface
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (kopf) 2.dp else 6.dp)) {
                Text(a, Modifier.weight(1.2f), style = stil, color = farbe, maxLines = 1, softWrap = false)
                Text(b, Modifier.weight(1f), style = stil, color = farbe, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
                Text(c, Modifier.weight(1f), style = stil, color = farbe, maxLines = 1, softWrap = false, textAlign = TextAlign.End)
            }
        }
        // The curve of the contracts with the page's price as a dashed line: if it rises, later delivery is more expensive
        FuturesLine(zeilen.map { it.preis }, kurs, Fmt.monthShortYear(java.time.YearMonth.of(zeilen.first().jahr, zeilen.first().monat)),
            Fmt.monthShortYear(java.time.YearMonth.of(ende.jahr, ende.monat)), Kategorie.blau)
        Reihe(S.rawForm("t.lieferung"), S.rawForm("t.preis"), S.rawForm("t.abstand"), true)
        zeilen.forEach { z ->
            Reihe(Fmt.monthShortYear(java.time.YearMonth.of(z.jahr, z.monat)), Fmt.price(z.preis, waehrung), Fmt.signedPct(z.abstand, 1), false)
        }
        NoteInfo(S.rawForm("t.info"))
    }
}

// Prices of the contracts as a line with dots, the page's price dashed; left and right the first and last month.
@Composable
private fun FuturesLine(preise: List<Double>, kurs: Double, von: String, bis: String, farbe: Color) {
    if (preise.size < 2) return
    val messer = rememberTextMeasurer()
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val stil = MaterialTheme.typography.labelSmall.copy(color = grau)
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).height(88.dp)) {
        val fuss = 16.dp.toPx()
        val rand = 5.dp.toPx()
        val alle = if (kurs > 0) preise + kurs else preise
        val lo = alle.min()
        val hi = alle.max().let { if (it - lo < 1e-9) lo + 1.0 else it }
        val h = size.height - fuss - 2 * rand
        fun x(i: Int) = rand + (size.width - 2 * rand) * i / (preise.size - 1)
        fun y(v: Double) = rand + h * (1f - ((v - lo) / (hi - lo)).toFloat())
        if (kurs > 0) drawLine(grau, Offset(0f, y(kurs)), Offset(size.width, y(kurs)), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
        val pfad = Path()
        preise.forEachIndexed { i, v -> if (i == 0) pfad.moveTo(x(i), y(v)) else pfad.lineTo(x(i), y(v)) }
        drawPath(pfad, farbe, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        preise.forEachIndexed { i, v -> drawCircle(farbe, 3.dp.toPx(), Offset(x(i), y(v))) }
        val a = messer.measure(von, stil)
        val b = messer.measure(bis, stil)
        drawText(a, topLeft = Offset(0f, size.height - a.size.height))
        drawText(b, topLeft = Offset(size.width - b.size.width, size.height - b.size.height))
    }
}

@Composable
private fun OptionsViaEtf(state: AppState, symbol: String, name: String, etf: RohstoffHandel.Etf, merker: SeitenMerker) {
    // Are there listed options for the ETF at all? One fetch per session; without dates no section.
    var termine by remembered<List<Long>?>(merker, "rohhandel/termine") { null }
    var umsatz by remembered<MarketApi.OptionVolumes?>(merker, "rohhandel/umsatz") { null }
    LaunchedEffect(etf.kuerzel) {
        if (termine == null) termine = runCatching { state.market.optionExpiries(etf.kuerzel) }.getOrNull().orEmpty()
        if (termine.orEmpty().isNotEmpty() && umsatz == null) umsatz = runCatching { state.market.optionVolumes(etf.kuerzel) }.getOrNull()
    }
    if (termine.orEmpty().isEmpty()) return
    var detail by remember(symbol) { mutableStateOf(false) }
    var rechner by remember(symbol) { mutableStateOf(false) }
    val rohstoff = S.rawForm("n." + (Rohstoffe.keyOf(symbol) ?: "KORB"))
    SectionHeader(S.rawForm("o.titel"))
    NoteInfo(S.rawForm("o.auf." + etf.art.name, listOf(etf.kuerzel, rohstoff)))
    umsatz?.takeIf { it.total > 0 && app.tryfolio.engine.Optionsanalyse.hasEnoughTrading(it.total, it.offen) }?.let { LongShortBars(it.longPct, onLong = { detail = true }, onShort = { detail = true }, wortLong = app.tryfolio.i18n.Verstaendnis081Texte.t("dv.calls"), wortShort = app.tryfolio.i18n.Verstaendnis081Texte.t("dv.puts")) }
    NavRow(S.opTitel, etf.kuerzel) { detail = true }
    NavRow(S.orKarte, etf.kuerzel) { rechner = true }
    if (detail) ValuationDetailSheet(S.opTitel, name + PUNKT + etf.kuerzel, { detail = false }) {
        val hv by produceState<Double?>(null, etf.kuerzel) { value = runCatching { state.measuredVolatility(etf.kuerzel) }.getOrNull() }
        OptionsCard(state, etf.kuerzel, "USD", hv, kopf = false)
    }
    if (rechner) OptionsCalculatorSheet(state, etf.kuerzel, onDismiss = { rechner = false })
}
