package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.engine.Damodaran
import app.tryfolio.engine.Historie078
import app.tryfolio.engine.Historie078.Art
import app.tryfolio.engine.Historie078.Punkt
import app.tryfolio.engine.Historie078.Spanne
import app.tryfolio.engine.MitarbeiterAnsicht
import app.tryfolio.engine.MitarbeiterReihe
import app.tryfolio.engine.Qualitaet
import app.tryfolio.i18n.Finanz084Texte
import app.tryfolio.i18n.Quelle086Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Historie078Abruf
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.rememberTextSaver
import java.time.LocalDate
import java.time.ZoneId

// Cards (0.76): valuation against own history, short interest history with fail-to-deliver and
// Reg SHO list, histories of revenue and market value, CSV export of financials and prices. Computation in engine/Historie078.kt.

private fun yearFor(tag: Long): String = LocalDate.ofEpochDay(tag).year.toString()

/// ------------------------------------------------------------ Valuation against own history

// One line of the view: the multiple with its range and everything the expanded history and the source need.
// kurs: today's price in the reporting currency; sec: the SEC series if they provide the basis (otherwise Yahoo); seiteGenommen:
// today's P/E is the value of the metrics page instead of the own computation.
// herkunft: where the numbers come from (Yahoo quarters, SEC reports, the app's annual statements); waehrung: reporting currency if the prices
// were converted at the currency's daily rate (depositary receipts, secondary listings), otherwise null.
internal enum class Herkunft { YAHOO, SEC, JAHRE }

internal class SpannenQuelle(
    val art: Art, val spanne: Spanne, val basen: List<Historie078.Basis>, val kurse: List<Candle>, val faktor: Double, val kurs: Double,
    val heute: Double, val sec: Historie078Abruf.SecReihen?, val seiteGenommen: Boolean, val herkunft: Herkunft, val waehrung: String?,
    // [0.90] The SEC reports were not reachable (network or server error, block), the numbers therefore come from Yahoo; the source line says so
    val secAus: Boolean = false,
)

private class Rohquelle(val basen: List<Historie078.Basis>, val sec: Historie078Abruf.SecReihen?, val herkunft: Herkunft)

// Loading path of the card; the image tests set a substitute without network
internal var spannenLader: suspend (AppState, String, Quote, MarketApi.Profile, String, List<Qualitaet.Jahr>) -> List<SpannenQuelle> =
    { s, sym, q, p, k, j -> loadRanges(s, sym, q, p, k, j) }

// Securities for which the last call of loadRanges failed at a source without response or only succeeded with a weaker source.
// An empty list alone does not say this: young companies have no history.
internal object SpannenAusfall {
    private val werte = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun reportIt(symbol: String, ausgefallen: Boolean) { if (ausgefallen) werte += symbol else werte -= symbol }
    fun wasRangeLoaded(symbol: String): Boolean = symbol in werte
}

internal suspend fun loadRanges(
    state: AppState, symbol: String, quote: Quote, p: MarketApi.Profile, kontakt: String, jahre: List<Qualitaet.Jahr>,
): List<SpannenQuelle> {
    // Until the sources have answered, the fetch counts as failed
    SpannenAusfall.reportIt(symbol, true)
    val handel = quote.nativeCurrency
    val bericht = p.financialCurrency.ifBlank { jahre.lastOrNull()?.waehrung.orEmpty() }
    var faktor = Historie078.currencyFactor(handel, bericht)
    var kurse = state.totalReturnHistory(symbol)
    if (kurse.isEmpty()) return emptyList()
    var kurs = quote.nativePrice.takeIf { it > 0 } ?: return emptyList()
    var umgerechnet: String? = null
    if (faktor == null) {
        // Trading and reporting currency differ: prices per day converted at the exchange rate of the same day into the reporting currency
        var gefunden: Pair<Historie078.FxPaar, List<Candle>>? = null
        for (paar in Historie078.fxPairs(handel, bericht)) {
            val fx = state.totalReturnHistory(paar.symbol)
            if (fx.size > 20) { gefunden = paar to fx; break }
        }
        val (paar, fx) = gefunden ?: return emptyList()
        kurs *= Historie078.currentFx(fx, paar) ?: return emptyList()
        kurse = Historie078.inReportingCurrency(kurse, fx, paar)
        if (kurse.isEmpty()) return emptyList()
        faktor = 1.0
        umgerechnet = bericht
    }
    val f = faktor ?: return emptyList()
    val kursB = kurs * f
    val splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
    val quellen = ArrayList<Rohquelle>()
    Historie078Abruf.basesFromYahoo(symbol)?.let { quellen += Rohquelle(it, null, Herkunft.YAHOO) }
    // Companies with reports at the SEC (US-GAAP or IFRS, also in euros or another reporting currency): the XBRL series reach further back
    val kennung = SecInsider.identifierOf(kontakt)
    if (kennung != null && handel == "USD" && !symbol.contains('.')) {
        Historie078Abruf.secSeries(symbol, kennung, splits, bericht.ifBlank { "USD" })?.let { quellen += Rohquelle(it.basen, it, Herkunft.SEC) }
    }
    SpannenAusfall.reportIt(symbol, quellen.isEmpty() || Historie078Abruf.hasSecFailed(symbol))
    // Annual statements of the app (up to ten years), if they are in the reporting currency
    if (jahre.isNotEmpty() && jahre.maxBy { it.ende }.waehrung.let { it.isBlank() || it == bericht || bericht.isBlank() }) {
        val b = Historie078.basesFromYears(jahre, splits, p.mehr.aktien.takeIf { it > 0.0 })
        if (b.isNotEmpty()) quellen += Rohquelle(b, null, Herkunft.JAHRE)
    }
    // A source whose P/E deviates from the page's P/E by the ratio of depositary receipt to ordinary share is no good for any multiple
    val kgvSeite = pagePeRatio(p, quote)
    // [0.90] The SEC series often lags the page by one or two quarters (Exxon: numbers up to 31.03., the page computes with earnings up to 30.09.
    // and stands at 1.6 times
    // its own P/E); strongly increased earnings made it fail the ratio 0.6 to 1.67, and the card took the four years from Yahoo ("seit 2023", since 2023).
    // If the series' share
    // count matches the page's share count, price and EPS are in the same unit (no depositary receipt), then the series counts despite the distance in P/E.
    val aktienSeite = p.mehr.aktien.takeIf { it > 0.0 }
    val taugliche = quellen.filter { q ->
        Historie078.isSourceUsable(
            q.basen.lastOrNull { Historie078.valuationMultiple(Art.KGV, it, kursB) != null }?.let { Historie078.valuationMultiple(Art.KGV, it, kursB) }, kgvSeite, q.basen, aktienSeite,
            q.herkunft == Herkunft.SEC,
        )
    }
    val aus = ArrayList<SpannenQuelle>()
    for (art in Art.entries) {
        var beste: Triple<List<Punkt>, Historie078.Basis, Rohquelle>? = null
        for (q0 in taugliche) {
            // [0.90] Yahoo's debt includes leasing, under US-GAAP before 2019 (ASC 842) not yet: for EV/EBITDA only reference dates from 2019
            // count from annual statements and Yahoo quarters. The app's SEC terms (LongTermDebt, Borrowings) contain no leasing,
            // there every year applies.
            val q = if (art == Art.EV_EBITDA && q0.herkunft != Herkunft.SEC) Rohquelle(q0.basen.filter { it.tag >= app.tryfolio.engine.Bewertungsmodelle090.LEASING_AB }, q0.sec, q0.herkunft) else q0
            val reihe = Historie078.seriesOf(art, q.basen, kurse, f)
            val letzte = q.basen.lastOrNull { Historie078.valuationMultiple(art, it, kursB) != null } ?: continue
            if (beste == null || reihe.size > beste.first.size) beste = Triple(reihe, letzte, q)
        }
        val (reihe, letzte, quelle) = beste ?: continue
        val gerechnet = Historie078.valuationMultiple(art, letzte, kursB)
        // The same P/E as on the metrics page: if the own computation differs only within the rounding of the source,
        // the page's value counts (one number for one metric)
        val heute = if (art == Art.KGV) Historie078.pagePe(gerechnet, kgvSeite) else gerechnet
        // Range from the weekly series (closing price against the TTM figures valid at the time); without enough weeks from the reference dates
        val spanne = Historie078.historyOf(art, quelle.basen, kurse, f, kursB, heute)?.spanne ?: Historie078.spreadOf(reihe, heute) ?: continue
        aus += SpannenQuelle(
            art, spanne, quelle.basen, kurse, f, kursB, heute ?: spanne.heute, quelle.sec, heute != null && heute != gerechnet, quelle.herkunft, umgerechnet,
            secAus = quelle.herkunft != Herkunft.SEC && kennung != null && handel == "USD" && !symbol.contains('.') && Historie078Abruf.hasSecFailed(symbol),
        )
    }
    return aus
}

// Bar with the whole range so far, the middle 80 percent, the median as a stroke and today's value as a dot.
@Composable
private fun ValuationRangeBar(s: Spanne) {
    val spur = MaterialTheme.colorScheme.outlineVariant
    val band = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    val strich = MaterialTheme.colorScheme.onSurface
    val punkt = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(22.dp).padding(vertical = 4.dp)) {
        val lo = minOf(s.min, s.heute)
        val hi = maxOf(s.max, s.heute).let { if (it - lo < 1e-9) lo + 1.0 else it }
        val rand = 7.dp.toPx()
        fun x(v: Double) = rand + ((v - lo) / (hi - lo)).toFloat() * (size.width - 2 * rand)
        val mitte = size.height / 2f
        drawLine(spur, Offset(x(lo), mitte), Offset(x(hi), mitte), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        drawRoundRect(band, Offset(x(s.unten), mitte - 5.dp.toPx()), Size(x(s.oben) - x(s.unten), 10.dp.toPx()), CornerRadius(5.dp.toPx(), 5.dp.toPx()))
        drawLine(strich, Offset(x(s.median), mitte - 7.dp.toPx()), Offset(x(s.median), mitte + 7.dp.toPx()), strokeWidth = 2.dp.toPx())
        drawCircle(punkt, 6.dp.toPx(), Offset(x(s.heute), mitte))
    }
}

// Year as decimal number for the chart's time axis (days since 1970)
private fun yearFractionX(tag: Long): Double = 1970.0 + tag / 365.2425

private fun parseDaySet(text: String): Set<Long> = text.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

// History of the multiple on a weekly grid: reported or rolling, with median and, for P/E, the P/E of the US sector. Conspicuous
// reference dates can be hidden (dashed mark in the image, line below names the number).
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryBlock(
    q: SpannenQuelle, v: Historie078.Verlauf, ausgeblendet: Set<Long>, onToggle: (Long) -> Unit, industry: String,
    fenster: Int, angebot: List<Int>, onFenster: (Int) -> Unit, peerMedian: Double? = null, onAlleAusreisser: (Boolean) -> Unit = {},
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var rollend by rememberSaveable("hq-roll-" + q.art.name) { mutableStateOf(false) }
    val reihe = if (rollend) v.rollend else v.raster
    if (reihe.size < 3) return
    FlowRow(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChipPill(Quelle086Texte.t("v.berichtet"), !rollend, dropdown = false) { rollend = false }
        FilterChipPill(Quelle086Texte.t("v.rollend"), rollend, dropdown = false) { rollend = true }
    }
    if (rollend) Text(Quelle086Texte.t("v.geglaettet"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    // Period: only what is shorter than the whole series, plus "alle" (all)
    if (angebot.isNotEmpty()) FlowRow(
        Modifier.padding(horizontal = 20.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        angebot.forEach { j -> FilterChipPill(S.toolYearsShort(j), fenster == j, dropdown = false) { onFenster(j) } }
        FilterChipPill(Quelle086Texte.t("v.alle"), fenster == 0, dropdown = false) { onFenster(0) }
    }
    val damodaran = LangeLageDaten.damodaran.rememberFileData()
    val punkte = remember(reihe) { reihe.map { yearFractionX(it.tag) to it.wert } }
    val von = punkte.first().first
    val bis = punkte.last().first
    val branche = if (q.art != Art.KGV) null else remember(damodaran, industry, von, bis) {
        damodaran?.let { d ->
            Damodaran.sectorOf(d, industry)?.let { b -> d.jahre.mapIndexedNotNull { i, j -> b.werte[i]?.let { w -> (j + 1.0) to w } } }
        }?.filter { it.first in (von - 0.5)..bis }?.takeIf { it.size >= 3 }
    }
    val linien = listOfNotNull(
        HistLinie(S.hqKind(q.art.ordinal), punkte, MaterialTheme.colorScheme.primary),
        v.spanne?.let { HistLinie(Quelle086Texte.t("v.median"), listOf(von to it.median, bis to it.median), grau) },
        v.spanne?.let { HistLinie(Quelle086Texte.t("v.p90"), listOf(von to it.oben, bis to it.oben), grau.copy(alpha = 0.55f)) },
        v.spanne?.let { HistLinie(Quelle086Texte.t("v.p10"), listOf(von to it.unten, bis to it.unten), grau.copy(alpha = 0.55f)) },
        branche?.let { HistLinie(Quelle086Texte.t("v.branche"), it, Kategorie.ocker) },
        // For P/E the line of the sector by Damodaran already shows one sector: then not two lines with two values
        (if (branche == null) peerMedian else null)?.let { HistLinie(app.tryfolio.i18n.BranchenPeerTexte.t("peer.linie"), listOf(von to it, bis to it), MaterialTheme.colorScheme.tertiary) },
    )
    val marken = ausgeblendet.mapNotNull { s -> q.basen.firstOrNull { it.tag == s }?.let { yearFractionX(Historie078.validFrom(it)) } }
    HistChart(
        linien, von, bis, log = false, marken = marken, achsenText = { Fmt.num(it, 0) }, endeText = { Fmt.num(it, 1) + "×" },
        beschreibung = Quelle086Texte.t("v.verlauf", yearFor(reihe.first().tag)), hoehe = 160.dp,
    )
    Text(Quelle086Texte.t("v.raster"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    if (branche != null) Text(Quelle086Texte.t("v.brancheQuelle"), style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
    // Conspicuous reference dates: a tap hides the reference date or shows it again
    val kandidaten = v.auffaellig.map { it.tag to it.wert } + ausgeblendet.filter { s -> v.auffaellig.none { it.tag == s } }.mapNotNull { s ->
        Historie078.seriesOf(q.art, q.basen.filter { it.tag == s }, q.kurse, q.faktor).firstOrNull()?.let { s to it.wert }
    }
    if (v.auffaellig.isNotEmpty()) OutlierToggle(v.auffaellig.size, Historie078.areOutliersHidden(v.auffaellig, ausgeblendet), onAlleAusreisser)
    if (kandidaten.isNotEmpty()) {
        Text(Quelle086Texte.t("v.auffaellig"), style = MaterialTheme.typography.labelMedium, color = grau, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
        FlowRow(
            Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            kandidaten.sortedBy { it.first }.forEach { (tag, wert) ->
                FilterChipPill(Fmt.date(tag * 86_400_000L) + PUNKT + Fmt.num(wert, 1) + "×", tag in ausgeblendet, dropdown = false) { onToggle(tag) }
            }
        }
    }
    if (ausgeblendet.isNotEmpty()) Text(
        if (ausgeblendet.size == 1) Quelle086Texte.t("v.ausgeblendet.1") else Quelle086Texte.t("v.ausgeblendet.n", ausgeblendet.size.toString()),
        style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
    )
}

// Source and kind of the numbers behind the multiple: for SEC series form, period, filing with link, for Yahoo the naming of the source.
@Composable
private fun SourceBlock(q: SpannenQuelle) {
    val sec = q.sec
    val zusatz = ArrayList<String>()
    if (q.seiteGenommen) zusatz += Quelle086Texte.t("q.kgvSeite")
    q.waehrung?.let { zusatz += Quelle086Texte.t("q.fx", it) }
    if (sec == null) {
        zusatz += Quelle086Texte.t(if (q.herkunft == Herkunft.JAHRE) "q.jahre" else if (q.secAus) "q.yahooSecAus" else "q.yahoo")
        FactSourcesBlock(emptyList(), "", app.tryfolio.engine.Rechnungslegung.Standard.UNBEKANNT, null, zusatz = zusatz)
        return
    }
    val rolle = when (q.art) { Art.KGV -> "eps"; Art.KUV -> "umsatz"; Art.KCV -> "cashflow"; Art.EV_EBITDA -> "ebit"; Art.KBV -> "eigenkapital" }
    val e = sec.quellen[rolle]?.let { listOf(QuellEintrag(rolle, if (q.art == Art.KGV) "verwaessert" else null, it)) }.orEmpty()
    FactSourcesBlock(e, sec.cik, sec.standard, Historie078.FASSUNG, zusatz = zusatz)
}

@Composable
private fun RangeRow(symbol: String, q: SpannenQuelle, kennzahlenSeite: Double = 0.0, industry: String = "", peer: app.tryfolio.engine.BranchenPeer.Ergebnis? = null) {
    val art = q.art
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var aus by rememberSaveable("hq-aus-$symbol-${art.name}") { mutableStateOf("") }
    var offen by rememberSaveable("hq-offen-$symbol-${art.name}") { mutableStateOf(false) }
    var fenster by rememberSaveable("hq-fenster-$symbol-${art.name}") { mutableStateOf(0) }
    var erkl by rememberSaveable("hq-erkl-$symbol-${art.name}") { mutableStateOf("") }
    val ausgeblendet = remember(aus) { parseDaySet(aus) }
    // Weekly series and range without the hidden reference dates
    // The same computation is in the report: period 3, 5 or 10 years if the series is longer; otherwise everything
    val ansicht = remember(q, ausgeblendet, fenster) { Historie078.bandView(art, q.basen, q.kurse, q.faktor, q.kurs, q.heute, q.spanne, ausgeblendet, fenster) }
    val angebot = ansicht.angebot
    val wahl = ansicht.jahre
    val verlauf = ansicht.verlauf
    val s = ansicht.spanne
    val veraltet = verlauf?.veraltet == true
    // P/E with two digits as on the metrics page, the other multiples with one
    fun multiplyBy(v: Double) = Fmt.num(v, if (art == Art.KGV) 2 else 1) + "×"
    // Above the plausibility limit (tiny denominator): no value, no comparison, instead the reason
    if (!veraltet && !Historie078.isMeaningfulRatio(art, s.heute)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(S.hqKind(art.ordinal), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Text("–", style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            Text(
                app.tryfolio.i18n.Rest2Texte.t("hq.unp.${art.ordinal}", Fmt.num(Historie078.upperCap(art), 0)),
                style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp),
            )
        }
        return
    }
    // Tapping the label explains the line
    val titelWahl = { erkl = if (erkl == "heute") "" else "heute" }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = titelWahl), verticalAlignment = Alignment.CenterVertically) {
            Text(S.hqKind(art.ordinal), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(if (veraltet) "–" else multiplyBy(s.heute), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        }
        if (erkl == "heute") BulletText(Quelle086Texte.t("v.erkl.heute"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 4.dp))
        if (veraltet) {
            // Today without a value (loss or above the limit): the past range remains, sentence and bar are missing
            Text(Finanz084Texte.t("band.aktuellKeine"), style = MaterialTheme.typography.bodyMedium)
            Text(Quelle086Texte.t("v.median") + PUNKT + multiplyBy(s.median), style = MaterialTheme.typography.bodySmall, color = grau)
        } else {
            // Key message directly below the label, below it the bar; the median appears only once in the sentence
            Text(
                S.hqSentence(S.hqKind(art.ordinal), multiplyBy(s.heute), multiplyBy(s.median), Fmt.pct(kotlin.math.abs(s.abstand), 0), s.abstand >= 0),
                style = MaterialTheme.typography.bodyMedium,
            )
            // The same metric is also on the metrics page, from the source's data (Yahoo) instead of from the statements: if it
            // differs markedly, both values are shown and the difference is named
            if (kennzahlenSeite > 0 && kotlin.math.abs(s.heute / kennzahlenSeite - 1.0) > 0.25) Text(
                app.tryfolio.i18n.Runde3Texte.t("hq.andere", multiplyBy(kennzahlenSeite)), style = MaterialTheme.typography.bodySmall, color = grau,
            )
            ValuationRangeBar(s)
        }
        Text(
            S.hqBand(multiplyBy(s.unten), multiplyBy(s.oben)), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.clickable { erkl = if (erkl == "band") "" else "band" },
        )
        if (erkl == "band") BulletText(Quelle086Texte.t("v.erkl.band"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 4.dp))
        Text(S.hqArea(yearFor(s.von), s.n), style = MaterialTheme.typography.labelSmall, color = grau)
        // A median from few reports is a weak yardstick: the note is next to it
        if (s.n < 8) Text(app.tryfolio.i18n.Bewertung086Texte.t("d3.duenn"), style = MaterialTheme.typography.labelSmall, color = grau)
        // [0.90] Leasing in the debt: Yahoo includes it (reference dates from 2019), the app's SEC terms do not
        if (art == Art.EV_EBITDA) Text(app.tryfolio.i18n.Bewertung090Texte.t(if (q.herkunft == Herkunft.SEC) "hq.leasing.0" else "hq.leasing.1"), style = MaterialTheme.typography.labelSmall, color = grau)
    }
    // Rank: in what percent of the weeks the multiple was more expensive or equally expensive (only with today's value); from half up
    // "teurer als" (more expensive than), below that "guenstiger als" (cheaper than) with the share of weeks in which it was more expensive
    val rang = ansicht.rang
    if (rang != null) {
        val aussage = Historie078.rankStatement(rang)
        KeyValueRow(
            Finanz084Texte.t(if (aussage.teurer) "band.rang.teurer" else "band.rang.guenstiger"), Finanz084Texte.t("band.rang.wert", Fmt.pct(aussage.anteil, 0)),
            onClick = { erkl = if (erkl == "rang") "" else "rang" },
        )
        if (erkl == "rang") BulletText(
            Quelle086Texte.t("v.erkl.rang"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
    }
    // [0.90] Percentile of today among the reference dates, only from eight reference dates (SEC series), otherwise the line does not exist
    ansicht.perzentil?.let { pz ->
        KeyValueRow(
            app.tryfolio.i18n.Bewertung090Texte.t("pz.titel"), app.tryfolio.i18n.Bewertung090Texte.t("pz.wert", Fmt.num(pz.wert, 0)),
            hint = app.tryfolio.i18n.Bewertung090Texte.t("pz.hint", pz.n.toString()),
            onClick = { erkl = if (erkl == "perzentil") "" else "perzentil" },
        )
        if (erkl == "perzentil") BulletText(
            app.tryfolio.i18n.Bewertung090Texte.t("pz.info"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
    }
    // Sector comparison (SEC frames, only US companies): median and band of the SIC sector for the same multiple
    val peerKz = app.tryfolio.engine.BranchenPeer.metricFor(art)
    val peerVerteilung = if (peer != null && peerKz != null && !veraltet) peer.verteilungen[peerKz] else null
    if (peer != null && peerVerteilung != null) PeerSection(peer, peerVerteilung, app.tryfolio.engine.BranchenPeer.ownValue(s.heute, peerKz?.let { peer.eigene[it] }), ::multiplyBy)
    // History and source: expanded the weekly image with switch and the origin of the numbers
    if (verlauf != null) {
        Row(
            Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(Quelle086Texte.t("v.verlauf", yearFor(s.von)), style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link, modifier = Modifier.weight(1f))
            ExpandArrow(offen)
        }
        if (offen) {
            HistoryBlock(
                q, verlauf, ausgeblendet, { tag -> aus = (if (tag in ausgeblendet) ausgeblendet - tag else ausgeblendet + tag).joinToString(",") }, industry,
                wahl, angebot, { fenster = it }, peerVerteilung?.median,
                { an -> aus = Historie078.toggleOutliers(verlauf.auffaellig, ausgeblendet, an).joinToString(",") },
            )
            SourceBlock(q)
        }
    }
}

internal val SPANNE_PLATZ = 220.dp
internal const val SPANNE_PLATZ_TAG = "hq-platzhalter"

// P/E, P/S, P/CF, EV/EBITDA and P/B against the reference dates of the last years (per quarter as TTM, otherwise per fiscal year). Appears only
// if enough reference dates exist. kopf: with its own section heading; jahre: annual statements, if the call site already has them.
@Composable
internal fun ValuationRangeCard(
    state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?, kopf: Boolean = true, jahre: List<Qualitaet.Jahr>? = null,
    // true: until the response is there, an empty area of fixed height is shown (card at the end of a sheet, nothing above it moves)
    platzhalter: Boolean = false,
) {
    val p = profile ?: return
    val q = quote ?: return
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var erg by remember(symbol) { mutableStateOf<List<SpannenQuelle>?>(null) }
    val peers = rememberPeers(state, symbol, quote, profile, settings.secKontakt)
    LaunchedEffect(symbol, settings.secKontakt) {
        val abschluesse = jahre ?: runCatching { state.annualStatements(symbol) }.getOrNull().orEmpty()
        erg = runCatching { spannenLader(state, symbol, q, p, settings.secKontakt, abschluesse) }.getOrNull()
    }
    if (erg == null && platzhalter) {
        Spacer(Modifier.fillMaxWidth().height(SPANNE_PLATZ).testTag(SPANNE_PLATZ_TAG))
        return
    }
    val e = erg?.takeIf { it.isNotEmpty() } ?: return
    if (kopf) SectionHeader(S.hqTitel)
    e.forEach { z ->
        val seite = when (z.art) { Art.KGV -> p.trailingPe; Art.KUV -> p.priceToSales; Art.EV_EBITDA -> p.evToEbitda; Art.KCV -> 0.0; Art.KBV -> p.priceToBook }
        RangeRow(symbol, z, seite, p.industry, peers)
    }
    // Rank within the sector: lines in the same sheet, only with sector comparison
    if (peers != null) IndustryRankRows(symbol, peers) { k, w ->
        if (k.art == null) Fmt.pct(w, 1) else Fmt.num(w, if (k == app.tryfolio.engine.BranchenPeer.Kennzahl.KGV) 2 else 1) + "×"
    }
}

// Call site in the financials sheet: expandable, the card loads only on opening. It resolves the security from ticker or name.
@Composable
internal fun ValuationRangeSection(state: AppState?, symbol: String?, name: String, p: MarketApi.Profile, jahre: List<Qualitaet.Jahr>) {
    if (state == null || jahre.isEmpty()) return
    val sym = remember(state, symbol, name, p.shortName, p.longName) { resolveSymbol(state, symbol, name, p) } ?: return
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val quote = quotes[sym] ?: return
    var offen by rememberSaveable("band084-offen-$sym") { mutableStateOf(false) }
    Spacer(Modifier.height(12.dp))
    ExpandRow(Finanz084Texte.t("band.titel"), Finanz084Texte.t("band.untertitel"), offen) { offen = !offen }
    if (offen) ValuationRangeCard(state, sym, quote, p, kopf = false, jahre = jahre)
}

private fun resolveSymbol(state: AppState, symbol: String?, name: String, p: MarketApi.Profile): String? {
    if (!symbol.isNullOrBlank()) return symbol
    val treffer = state.quotes.value.entries.firstOrNull { (k, q) ->
        k.equals(name, true) ||
            q.name.equals(name, true) ||
            (p.shortName.isNotBlank() && q.name.equals(p.shortName, true)) ||
            (p.longName.isNotBlank() && q.name.equals(p.longName, true))
    }?.key
    if (treffer != null) return treffer
    return app.tryfolio.market.Symbols.all.firstOrNull {
        it.symbol.equals(name, true) ||
            it.name.equals(name, true) ||
            (p.shortName.isNotBlank() && it.name.equals(p.shortName, true))
    }?.symbol
}

// ------------------------------------------------------------ Employees

// Number of employees over the years (Wikidata) as bars, supplemented by the value of the line "Mitarbeitende" (Employees) from the
// last annual report. Without a series of at least two years no card.
@Composable
internal fun EmployeesCard(symbol: String, profile: MarketApi.Profile?, name: String) {
    var reihe by remember(symbol) { mutableStateOf<List<MitarbeiterReihe.Punkt>?>(null) }
    LaunchedEffect(symbol) {
        reihe = runCatching { Historie078Abruf.employeeSeries(listOf(profile?.longName.orEmpty(), name, profile?.shortName.orEmpty()), symbol) }.getOrNull()
    }
    val jahrBericht = profile?.yearly?.lastOrNull()?.let { y ->
        y.endDate.takeIf { it > 0 }?.let { LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L)).year } ?: y.label.take(4).toIntOrNull()
    }
    val r = remember(reihe, profile?.employees, jahrBericht) {
        reihe?.takeIf { it.size >= 2 }?.let { MitarbeiterAnsicht.lastOne(MitarbeiterAnsicht.withCurrent(it, (profile?.employees ?: 0).toLong(), jahrBericht)) }?.takeIf { it.size >= 2 }
    } ?: return
    val veraenderung = remember(r) { MitarbeiterAnsicht.changeBetween(r) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(S.hqEmployees(r.first().jahr), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (veraenderung != null) ChangeValue(veraenderung, Fmt.signedPct(veraenderung, 0))
        }
        EmployeeBars(r)
    }
}

// ------------------------------------------------------------ Short interest history, fail-to-deliver, Reg SHO

private fun thinOut(l: List<Pair<Long, Double>>, hoechstens: Int = 160): List<Pair<Long, Double>> {
    if (l.size <= hoechstens) return l
    val schritt = l.size.toDouble() / hoechstens
    return (0 until hoechstens).map { l[(it * schritt).toInt()] } + l.last()
}

// Two lines on a shared time axis, each with its own scale: the price on top, the short sales below.
@Composable
private fun ShortPriceChart(leer: List<Pair<Long, Double>>, kurs: List<Pair<Long, Double>>, leerName: String) {
    if (leer.size < 3 || kurs.size < 3) return
    val farbeLeer = MaterialTheme.colorScheme.primary
    val farbeKurs = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.outlineVariant
    val t0 = leer.first().first
    val t1 = leer.last().first.coerceAtLeast(t0 + 1L)
    val k = remember(kurs, t0, t1) { thinOut(kurs.filter { it.first in t0..t1 }) }
    if (k.size < 3) return
    // Label in the color of the respective line, above the chart instead of a legend
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(leerName, style = MaterialTheme.typography.labelMedium, color = farbeLeer, modifier = Modifier.weight(1f))
        Text(S.hqKurs, style = MaterialTheme.typography.labelMedium, color = farbeKurs, maxLines = 1, softWrap = false)
    }
    Canvas(Modifier.fillMaxWidth().height(96.dp).padding(vertical = 4.dp)) {
        fun x(t: Long) = (t - t0).toFloat() / (t1 - t0) * size.width
        fun drawAll(l: List<Pair<Long, Double>>, farbe: Color, breite: Float) {
            val lo = l.minOf { it.second }
            val hi = l.maxOf { it.second }.let { if (it - lo < 1e-9) lo + 1.0 else it }
            val p = Path()
            l.forEachIndexed { i, (t, v) ->
                val y = size.height * (1f - ((v - lo) / (hi - lo)).toFloat() * 0.9f - 0.05f)
                if (i == 0) p.moveTo(x(t), y) else p.lineTo(x(t), y)
            }
            drawPath(p, farbe, style = Stroke(width = breite, cap = StrokeCap.Round))
        }
        drawLine(linie, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
        drawAll(k, farbeKurs, 1.5.dp.toPx())
        drawAll(leer, farbeLeer, 2.dp.toPx())
    }
    // Time edge: first and last date of the series
    EdgeLabelRow(Fmt.date(t0), Fmt.date(t1))
}

private fun dayMillis(tag: Long) = tag * 86_400_000L

// Nasdaq short interest over time against the price with days to cover (only securities listed on Nasdaq), plus
// the Nasdaq Reg SHO list and the SEC's fail-to-deliver (all US securities, only with contact id like the other SEC fetches).
@Composable
internal fun ShortHistoryCard(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile?) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val nasdaq = Historie078.isNasdaqExchange(quote?.exchange.orEmpty())
    var leer by remember(symbol) { mutableStateOf<List<Historie078.Leer>?>(null) }
    var kurse by remember(symbol) { mutableStateOf<List<Candle>>(emptyList()) }
    var liste by remember(symbol) { mutableStateOf<Set<String>?>(null) }
    var ftd by remember(symbol) { mutableStateOf<List<Historie078.Ftd>?>(null) }
    LaunchedEffect(symbol, nasdaq) {
        if (!nasdaq) return@LaunchedEffect
        leer = runCatching { Historie078Abruf.shortSaleData(symbol) }.getOrNull()
        kurse = runCatching { state.totalReturnHistory(symbol) }.getOrDefault(emptyList())
        liste = runCatching { Historie078Abruf.regShoList(LocalDate.now(ZoneId.of("America/New_York"))) }.getOrNull()
    }
    LaunchedEffect(symbol, settings.secKontakt) {
        val kennung = SecInsider.identifierOf(settings.secKontakt) ?: return@LaunchedEffect
        ftd = runCatching { Historie078Abruf.failsToDeliver(symbol, kennung, LocalDate.now(ZoneId.of("America/New_York"))) }.getOrNull()
    }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val zeilen = leer.orEmpty()
    val regSho = liste?.let { symbol.uppercase().replace('-', '.') in it }
    val f = ftd
    if (zeilen.isEmpty() && regSho == null && f == null) return
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        if (zeilen.isNotEmpty()) {
            Text(S.hqLeerTitel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            val z = zeilen.last()
            val streu = profile?.mehr?.let { Historie078.freeFloatShares(it.leerAktien, it.leerQuote) }
            val anteil = streu?.let { z.aktien / it * 100.0 }
            Text(
                S.hqShortAsOf(Fmt.date(dayMillis(z.tag)), Fmt.num(z.aktien / 1e6, 1) + " Mio.", anteil?.let { Fmt.pct(it, 1) }),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            val reihe = remember(zeilen, streu) { zeilen.map { dayMillis(it.tag) to (if (streu != null) it.aktien / streu * 100.0 else it.aktien / 1e6) } }
            val kursPunkte = remember(kurse) { kurse.map { it.t to it.close } }
            Column(Modifier.padding(horizontal = 20.dp)) {
                ShortPriceChart(reihe, kursPunkte, if (streu != null) S.hqLeerAnteil else S.hqLeerAktien)
                val tage = remember(zeilen) { zeilen.mapNotNull { r -> r.deckung?.let { dayMillis(r.tag) to it } } }
                z.deckung?.let { d ->
                    // Title on the left, current value with previous value on the right, below it the series
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(S.hqLeerTageReihe, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        Text(
                            S.hqShortDays(Fmt.num(d, 1), zeilen.getOrNull(zeilen.size - 2)?.deckung?.let { Fmt.num(it, 1) }),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
                if (tage.size >= 3) {
                    SinceLevelRow(tage)
                    FreeHistoryChart(tage, 0.0)
                }
            }
        }
        if (regSho != null) {
            Text(S.hqRegSho(regSho), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
        if (f != null) {
            Text(S.hqFtdTitel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            if (f.isEmpty()) {
                Text(S.hqFtdKeine, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            } else {
                val letzte = f.last()
                val hoch = f.maxBy { it.menge }
                Text(
                    S.hqFtdAsOf(Fmt.date(dayMillis(letzte.tag)), Fmt.num(letzte.menge, 0)),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                Text(
                    S.hqFtdHigh(Fmt.num(hoch.menge, 0), Fmt.date(dayMillis(hoch.tag))),
                    style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp),
                )
                val punkte = remember(f) { f.map { dayMillis(it.tag) to it.menge } }
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(S.hqFtdReihe, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 4.dp))
                    FreeHistoryChart(punkte, 0.0, wertText = { Fmt.compact(it) })
                }
            }
        }
    }
}

// ------------------------------------------------------------ Histories, export

private suspend fun loadHistories(state: AppState, symbol: String, quote: Quote?, p: MarketApi.Profile, kontakt: String): Pair<List<Punkt>, List<Punkt>> {
    val kennung = SecInsider.identifierOf(kontakt)
    val kurse = runCatching { state.totalReturnHistory(symbol) }.getOrDefault(emptyList())
    val yahoo = Historie078Abruf.basesFromYahoo(symbol).orEmpty()
    var umsatz = yahoo.mapNotNull { b -> b.umsatz?.let { Punkt(b.tag, it) } }
    var basen = yahoo
    if (kennung != null && quote?.nativeCurrency == "USD" && p.financialCurrency.let { it.isBlank() || it == "USD" } && !symbol.contains('.')) {
        val splits = runCatching { state.market.splits(symbol) }.getOrNull().orEmpty()
        Historie078Abruf.secSeries(symbol, kennung, splits)?.let { sec ->
            if (sec.umsatz.size > umsatz.size) umsatz = sec.umsatz
            if (sec.basen.size > basen.size) basen = sec.basen
        }
    }
    val markt = if (kurse.isEmpty()) emptyList() else Historie078.marketValues(basen, kurse)
    return umsatz to markt
}

// Revenue (twelve months) and market value across the reference dates; amounts in the page's currency.
@Composable
internal fun HistoriesCard(state: AppState, symbol: String, quote: Quote?, profile: MarketApi.Profile, seite: SeitenWaehrung) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var erg by remember(symbol) { mutableStateOf<Pair<List<Punkt>, List<Punkt>>?>(null) }
    LaunchedEffect(symbol, settings.secKontakt) { erg = runCatching { loadHistories(state, symbol, quote, profile, settings.secKontakt) }.getOrNull() }
    val (umsatz, markt) = erg ?: return
    if (umsatz.size < 3 && markt.size < 3) return
    val bericht = profile.financialCurrency.ifBlank { quote?.nativeCurrency.orEmpty() }
    val handel = quote?.nativeCurrency.orEmpty()
    SectionHeader(S.hqVerlaeufe)
    @Composable
    fun seriesOf(titel: String, l: List<Punkt>, waehrung: String) {
        if (l.size < 3) return
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(titel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(seite.compacted(l.last().wert, waehrung), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
            }
            val punkte = remember(l) { l.map { dayMillis(it.tag) to it.wert } }
            SinceLevelRow(punkte)
            FreeHistoryChart(punkte, 0.0, wertText = { seite.compacted(it, waehrung) }, zeitText = { Fmt.date(it) })
        }
    }
    seriesOf(S.hqUmsatzTtm, umsatz, bericht)
    seriesOf(S.hqMarktwert, markt, handel)
}

// CSV export of financials and prices (OHLCV, all days). The person chooses file name and location.
@Composable
internal fun ExportRows(state: AppState, symbol: String, profile: MarketApi.Profile, jahre: List<app.tryfolio.engine.Qualitaet.Jahr> = emptyList()) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val deutsch = settings.sprache == Lang.DE
    val bericht = profile.financialCurrency
    val finanzen = remember(profile, jahre) {
        // A value 0 in the profile means "not stated"
        fun zeile(art: String, p: MarketApi.FinPeriod) = Historie078.FinZeile(
            art,
            p.endDate.takeIf { e -> e > 0 }?.let { e -> LocalDate.ofEpochDay(Math.floorDiv(e, 86_400_000L)).toString() }
                ?: app.tryfolio.engine.FinanzTabelle.periodLabel(p.label),
            p.revenue.takeIf { it != 0.0 }, p.grossProfit.takeIf { it != 0.0 }, p.operatingIncome.takeIf { it != 0.0 }, p.earnings.takeIf { it != 0.0 },
        )
        Historie078.financialRows(jahre, profile.yearly.map { zeile("Y", it) }, profile.quarterly.map { zeile("Q", it) })
    }
    val finanzenSichern = rememberTextSaver(
        inhalt = { Historie078.financialsCsv(finanzen, bericht, deutsch) },
        mime = "text/csv",
    ) { _, ok -> state.showToast(if (ok) S.hqExportDone(finanzen.size) else S.exportFailed) }
    var kerzen by remember(symbol) { mutableStateOf<List<Candle>>(emptyList()) }
    LaunchedEffect(symbol) { kerzen = runCatching { state.totalReturnHistory(symbol) }.getOrDefault(emptyList()) }
    val kurseSichern = rememberTextSaver(
        inhalt = { Historie078.ohlcvCsv(kerzen, deutsch) },
        mime = "text/csv",
    ) { _, ok -> state.showToast(if (ok) S.hqExportDone(kerzen.size) else S.exportFailed) }
    val name = symbol.replace(Regex("[^A-Za-z0-9._-]"), "_")
    if (finanzen.isNotEmpty()) ActionLineWide(S.hqExportFinanzen) { finanzenSichern("tryfolio-$name-finanzen.csv") }
    if (kerzen.isNotEmpty()) ActionLineWide(S.hqExportKurse) { kurseSichern("tryfolio-$name-kurse.csv") }
}
