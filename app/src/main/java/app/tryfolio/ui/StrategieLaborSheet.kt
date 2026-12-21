package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.engine.Handelsstil
import app.tryfolio.engine.StrategieLabor
import app.tryfolio.engine.Taktik
import app.tryfolio.engine.Zeitraum
import app.tryfolio.i18n.S
import app.tryfolio.engine.Rhythmus16
import app.tryfolio.market.Symbols
import app.tryfolio.plattform.mausWischen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val JAHR_MS = 365L * 86_400_000L

// Name of a rule or variant.
internal fun regelName(r: StrategieLabor.Regel): String = S.slRegel(r.art.name, r.a, r.b, r.n)

// Short name of a rule for the list; the full name is in the single view and in the menu (0.68).
internal fun regelKurzName(r: StrategieLabor.Regel): String = S.slRegelKurz(r.art.name, r.a, r.b, r.n)

// Annual return with sign, a dash without a value.
private fun proJahr(v: Double?): String = v?.let { Fmt.signedPct(it * 100, 1) } ?: "–"

// Fixed color per rule from the category palette; holding is gray (last entry). The additional rules take the
// lighter shades so that no color repeats; a variant (trend filter, month end) carries the color of its rule.
@Composable
internal fun regelFarbe(r: StrategieLabor.Regel): Color {
    if (r.art == StrategieLabor.Art.HALTEN) return Kategorie.farben.last()
    val i = StrategieLabor.REGELN.indexOf(r.copy(trend = 0, monatlich = false))
    return when {
        i < 1 -> MaterialTheme.colorScheme.onSurface
        i >= ERSTE_ZUSATZREGEL -> Kategorie.froh[ZUSATZFARBEN[(i - ERSTE_ZUSATZREGEL) % ZUSATZFARBEN.size]]
        else -> Kategorie.farbe(i - 1)
    }
}

private val ERSTE_ZUSATZREGEL = StrategieLabor.REGELN.size - StrategieLabor.ZUSATZ.size

// Indigo, orange, turquoise, pink, gold from the lighter shades
private val ZUSATZFARBEN = listOf(6, 1, 3, 4, 5)

// Name of an exit.
private fun ausstiegName(a: StrategieLabor.Ausstieg): String = S.slAusstiegName(a.art.name, a.wert, StrategieLabor.ZIEL_STOPP)

// Choice in the single view that persists when swiping between periods: exit, trend filter, month end.
// reihen: price series of the other securities, loaded at most once per security while the sheet is open.
private class LaborWahl(val state: AppState, val symbol: String) {
    var ausstieg by mutableStateOf(StrategieLabor.REGELAUSSTIEG)
    var trendfilter by mutableStateOf(false)
    var monatsende by mutableStateOf(false)
    var sparplan by mutableStateOf(false)
    val reihen = HashMap<String, List<Candle>>()
}

// Price series of the test: daily candles in euros, with reinvested dividends, as far as retrievable. [0.75] ohneNetz: empty
// because the fetch got no answer (then "Keine Verbindung" instead of "zu wenige Kurse").
// fruehBis: first day (since 1970) from the ordinary price path when early Bitcoin prices are prepended (BtcFrueh).
// taktik: signal security and fallback security on the same trading days as kerzen, kennung: their tickers (for cache).
private class Reihe(
    val kerzen: List<Candle>, val mitDividenden: Boolean, val ohneNetz: Boolean = false, val fruehBis: Long? = null,
    val taktik: Taktik.Reihen? = null, val kennung: String = "",
)

// Early Bitcoin prices from the bundled file, read once
private val btcFrueh by lazy {
    runCatching { app.tryfolio.engine.BtcFrueh.lesen(app.tryfolio.market.Daten.text(app.tryfolio.engine.BtcFrueh.DATEI)) }.getOrNull()
}

// Data of one computation; each computation has its own, because the indicator caches are not suitable for multiple threads.
internal fun laborDaten(k: List<Candle>, taktik: Taktik.Reihen?): StrategieLabor.Daten = taktik?.daten(k.size) ?: StrategieLabor.Daten(k)

// Price series of a security as in the strategy test, for the rotation: candles and whether the fetch got no answer.
internal suspend fun ladeTestKerzen(state: AppState, symbol: String): Pair<List<Candle>, Boolean> = ladeReihe(state, symbol).let { it.kerzen to it.ohneNetz }

// Series of the traded security, with signal security or fallback security all on common trading days.
private suspend fun ladeMitTaktik(state: AppState, symbol: String, signal: String?, ausweich: String?): Reihe {
    val haupt = ladeReihe(state, symbol)
    if ((signal == null && ausweich == null) || haupt.kerzen.size < 300) return haupt
    val s = signal?.let { ladeReihe(state, it) }
    val a = ausweich?.let { ladeReihe(state, it) }
    if (s?.ohneNetz == true || a?.ohneNetz == true) return Reihe(emptyList(), false, ohneNetz = true)
    val t = withContext(Dispatchers.Default) { Taktik.reihen(haupt.kerzen, s?.kerzen, a?.kerzen) }
    return Reihe(t.handel, haupt.mitDividenden, fruehBis = haupt.fruehBis, taktik = t, kennung = "$signal|$ausweich")
}

// Prefers the whole price history (in euros at today's rate); if it is missing, the last ten years apply.
private suspend fun ladeReihe(state: AppState, symbol: String): Reihe {
    val lang = runCatching { state.market.gesamtHistorieEuro(symbol) }.getOrDefault(emptyList())
    if (lang.size >= 300) {
        // Bitcoin: days before the first own price from the bundled file, at the same fixed rate into euros
        if (symbol == app.tryfolio.engine.BtcFrueh.SYMBOL) {
            val faktor = app.tryfolio.engine.BtcFrueh.faktor(runCatching { state.market.gesamtHistorie(symbol) }.getOrDefault(emptyList()), lang)
            val r = faktor?.let { app.tryfolio.engine.BtcFrueh.verlaengern(symbol, lang, btcFrueh, it) }
            if (r?.uebernahme != null) return Reihe(r.kerzen, false, fruehBis = r.uebernahme)
        }
        val divs = runCatching { state.market.gesamtDividenden(symbol) }.getOrDefault(emptyList())
        return Reihe(StrategieLabor.ertragsreihe(lang, divs), divs.isNotEmpty())
    }
    val kurz = state.dailyCloses(symbol)
    if (kurz.isEmpty() && lang.isEmpty() && state.market.ohneVerbindung()) return Reihe(emptyList(), false, ohneNetz = true)
    val divs = runCatching { state.market.dividendHistory(symbol) }.getOrDefault(emptyList())
    return Reihe(StrategieLabor.ertragsreihe(kurz, divs), divs.isNotEmpty())
}

// Strategy lab (since 5.91): signal rules on daily candles of the last years against buy and hold, with spread from
// the settings and 1 euro per order. Below it the backtest lottery: many variants in the training period, the best
// in the test period and the Deflated Sharpe Ratio. Since 5.93 periods as a timeline, coupled to a swipeable
// pager (1, 3, 5, 10 years, max, custom period) and fixed colors per rule.
// Every line of the overview can be hidden and shown via its dot (5.96).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
// startRegel: rule selected on opening (reference from "Wirkt das?"); without it the page's default.
fun StrategieLaborSheet(state: AppState, symbol: String, name: String, onDismiss: () -> Unit, startRegel: StrategieLabor.Regel? = null) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var reihe by remember(symbol) { mutableStateOf<Reihe?>(null) }
    var versuch by remember(symbol) { mutableStateOf(0) }
    // Signal security and fallback security (0.78); without a choice the test computes as before
    var signalWert by remember(symbol) { mutableStateOf<String?>(null) }
    var ausweichWert by remember(symbol) { mutableStateOf<String?>(null) }
    var rotation by rememberBlattOffen("StrategieLaborSheet:rotation#1")
    LaunchedEffect(symbol, versuch, signalWert, ausweichWert) { reihe = null; reihe = ladeMitTaktik(state, symbol, signalWert, ausweichWert) }
    val offen = remember { mutableStateMapOf<String, Boolean>() }
    var gewaehlt by remember { mutableStateOf(startRegel ?: StrategieLabor.REGELN[1]) }
    var familie by remember { mutableStateOf(StrategieLabor.Familie.ALLE) }
    // The additional rules are hidden at first so that chart and list stay as they were
    var aus by remember { mutableStateOf(StrategieLabor.ZUSATZ - setOfNotNull(startRegel)) }
    val wahl = remember(symbol) { LaborWahl(state, symbol) }
    val kosten = StrategieLabor.Kosten(settings.spreadStockBps.toDouble())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().ladeBlatt().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text(S.slTitel, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            HinweisInfo(S.slErklaerung, kurz = hinweisText("hist"))
            TaktikEinstellung(state, symbol, signalWert, ausweichWert, offen, { signalWert = it }, { ausweichWert = it })
            val r = reihe
            when {
                r == null -> ToolNote(S.toolLoading)
                r.ohneNetz -> EmptyHint(S.ohneVerbindung, S.erneutVersuchen to { versuch++ })
                r.kerzen.size < 300 -> ToolNote(
                    if (signalWert == null && ausweichWert == null) S.slZuWenig
                    else taktikText("tk.zuwenig", listOfNotNull(signalWert, ausweichWert).joinToString(", ") { wertName(it) }),
                )
                // The bell applies to the security on which the signal arises
                else -> androidx.compose.runtime.CompositionLocalProvider(
                    LocalRegelGlocke provides RegelGlockeZiel(state, signalWert ?: symbol, signalWert?.let { wertName(it) } ?: name),
                ) {
                    LaborInhalt(symbol, r, gewaehlt, { gewaehlt = it }, familie, { familie = it }, aus, { aus = StrategieLabor.umschalten(aus, it) }, kosten, offen, wahl)
                }
            }
            Trennlinie()
            NavRow(S.ptTitle(PortfolioTool.ROTATION.name), S.ptSubtitle(PortfolioTool.ROTATION.name)) { rotation = true }
        }
    }
    if (rotation) RotationBlatt(state) { rotation = false }
}

@Composable
private fun LaborInhalt(
    symbol: String,
    reihe: Reihe,
    gewaehlt: StrategieLabor.Regel, onRegel: (StrategieLabor.Regel) -> Unit,
    familie: StrategieLabor.Familie, onFamilie: (StrategieLabor.Familie) -> Unit,
    aus: Set<StrategieLabor.Regel>, onUmschalten: (StrategieLabor.Regel) -> Unit,
    kosten: StrategieLabor.Kosten,
    offen: SnapshotStateMap<String, Boolean>,
    wahl: LaborWahl,
) {
    val k = reihe.kerzen
    // Values above 0 are years, 0 is max, -1 is custom
    val vorhanden = (k.last().t - k.first().t) / JAHR_MS.toDouble()
    val zeiten = remember(k) {
        val feste = listOf(1, 3, 5, 10, 20).filter { it <= vorhanden + 0.05 }
        feste + (if (vorhanden > (feste.lastOrNull() ?: 0) + 0.5) listOf(0) else emptyList()) + (-1)
    }
    val pager = rememberPagerState(initialPage = zeiten.indexOf(10).takeIf { it >= 0 } ?: (zeiten.size - 2).coerceAtLeast(0)) { zeiten.size }
    val scope = rememberCoroutineScope()
    // Default the last two years so that the page shows results immediately; without them it was so short that the
    // sheet jumped to half height (5.94). Days since 1970 as in the period dialog.
    var eigenVon by remember(k) { mutableStateOf(maxOf(k.first().t, k.last().t - 2 * JAHR_MS) / Zeitraum.TAG) }
    var eigenBis by remember(k) { mutableStateOf(k.last().t / Zeitraum.TAG) }
    var dialog by remember { mutableStateOf(false) }

    Text(S.widgetZeitraum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 12.dp))
    ZeitLeiste(
        zeiten.map { z -> when (z) { -1 -> S.slEigen; 0 -> S.toolMax; else -> S.toolYearsKurz(z) } },
        selected = pager.currentPage.coerceIn(0, (zeiten.size - 1).coerceAtLeast(0)),
        onSelect = { scope.launch { pager.animateScrollToPage(it) } },
        modifier = Modifier.padding(horizontal = 12.dp),
    )
    Text(
        S.slKosten(Fmt.pct(kosten.spreadBps / 200.0, 2), reihe.mitDividenden, Fmt.euro(10_000.0, 0), Fmt.euro(1.0, 0)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp),
    )
    reihe.fruehBis?.let { tag -> HinweisInfo(forschungText("btc.hinweis", Fmt.date(tag * 86_400_000L + 43_200_000L))) }
    HorizontalPager(state = pager, verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().mausWischen(pager)) { seite ->
        val jahre = zeiten[seite]
        if (jahre == -1) {
            Column {
                Row(Modifier.padding(horizontal = 20.dp).padding(top = 8.dp)) {
                    Chip(if (eigenVon > 0) zeitraumText(eigenVon, eigenBis) else S.zeitraumTitel, true) { dialog = true }
                }
                if (eigenVon == 0L) {
                    ToolNote(S.slEigenHinweis)
                } else {
                    val (vonMs, bisMs) = Zeitraum.grenzen(eigenVon, eigenBis, System.currentTimeMillis())
                    val teil = remember(k, eigenVon, eigenBis) { StrategieLabor.ausschnitt(k, vonMs, bisMs) }
                    if (teil == null) ToolNote(S.slZuWenig) else Column { ZeitErgebnis(teil.first, teil.second, reihe.taktik, gewaehlt, onRegel, familie, onFamilie, aus, onUmschalten, kosten, offen, wahl) }
                }
            }
        } else {
            val ab = if (jahre == 0) 0 else StrategieLabor.abIndex(k, k.last().t - jahre * JAHR_MS)
            // The pager's page stacks like a box: without a column all parts would lie on top of each other
            Column { ZeitErgebnis(k, ab, reihe.taktik, gewaehlt, onRegel, familie, onFamilie, aus, onUmschalten, kosten, offen, wahl) }
        }
    }
    PruefAbschnitt(S.slWf, S.slWfText, offen, "walkforward", taktikText("pa.wf")) {
        WalkForwardInhalt(symbol, k, kosten, reihe.mitDividenden, reihe.taktik, reihe.kennung)
    }
    if (reihe.fruehBis != null) {
        QuellenAnhang(listOf(QuelleLink(app.tryfolio.engine.BtcFrueh.QUELLE_NAME, app.tryfolio.engine.BtcFrueh.QUELLE_ADRESSE)))
    }
    StrategieQuellen()
    if (dialog) ZeitraumDialog(eigenVon, eigenBis, onDismiss = { dialog = false }) { von, bis ->
        eigenVon = minOf(von, bis)
        eigenBis = maxOf(von, bis)
        dialog = false
    }
}

// [0.78] Addition to the 16-week rhythm rule: position in the cycle today, next weeks 13 to 15 and the rank of these
// weeks among all three-week windows, within the period and in both of its halves (from about ten years).
@Composable
private fun RhythmusZusatz(k: List<Candle>, ab: Int) {
    val heute = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toEpochDay()
    val stelle = Rhythmus16.woche(heute)
    val beginn = Rhythmus16.beginnGuteWochen(heute)
    // Noon, so that the day is the same in every time zone
    fun tag(t: Long) = Fmt.date(t * 86_400_000L + 43_200_000L)
    KeyValueRow(S.ml("rk.heute"), S.ml("rk.von", listOf(stelle.toString())))
    if (stelle in Rhythmus16.INVESTIERT) KeyValueRow(S.ml("rk.ende"), tag(beginn + 20)) else KeyValueRow(S.ml("rk.beginn"), tag(beginn))
    val p = remember(k, ab) { Rhythmus16.pruefen(k.drop(ab).map { Math.floorDiv(it.t, 86_400_000L) to it.close }, heute) } ?: return
    KeyValueRow(S.ml("rk.rang"), S.ml("rk.von", listOf(p.rang.toString())))
    p.rangFrueh?.let { KeyValueRow(S.ml("rk.rang.frueh"), S.ml("rk.von", listOf(it.toString()))) }
    p.rangSpaet?.let { KeyValueRow(S.ml("rk.rang.spaet"), S.ml("rk.von", listOf(it.toString()))) }
    Text(S.ml("rh.achse"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp))
    WochenBalken(p.gesamt.jeWoche)
    HinweisInfo(S.ml("rk.regel"))
}

@Composable
private fun ZeitErgebnis(
    k: List<Candle>,
    ab: Int,
    taktik: Taktik.Reihen?,
    gewaehlt: StrategieLabor.Regel, onRegel: (StrategieLabor.Regel) -> Unit,
    familie: StrategieLabor.Familie, onFamilie: (StrategieLabor.Familie) -> Unit,
    aus: Set<StrategieLabor.Regel>, onUmschalten: (StrategieLabor.Regel) -> Unit,
    kosten: StrategieLabor.Kosten,
    offen: SnapshotStateMap<String, Boolean>,
    wahl: LaborWahl,
) {
    val signal = LocalSignal.current
    val berichte by produceState<List<StrategieLabor.Bericht>?>(null, k, ab, kosten, taktik) {
        value = null
        value = withContext(Dispatchers.Default) { StrategieLabor.pruefen(laborDaten(k, taktik), ab, kosten) }
    }
    val liste = berichte ?: run { ToolNote(S.toolLoading); return }
    if (liste.isEmpty()) { ToolNote(S.slZuWenig); return }
    val halten = liste.first { it.regel.art == StrategieLabor.Art.HALTEN }

    // Overview: per rule short name, final value and annual return in fixed columns; a tap on the row hides or shows its line.
    // Which rule is detailed below is chosen by the menu at its heading; it stays stored here.
    SectionHeader(S.slRegeln)
    val sichtbar = StrategieLabor.sichtbare(liste, aus)
    if (sichtbar.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(160.dp).padding(horizontal = 20.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(S.slKeineLinie, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    } else LinesChart(
        sichtbar.map { StrategieLabor.ausduennen(it.gesamt.verlauf.map { p -> p.second }) to regelFarbe(it.regel) },
        Modifier.fillMaxWidth().height(176.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        baseline = StrategieLabor.START, scrubben = false,
        startLabel = Fmt.date(sichtbar.first().gesamt.verlauf.first().first), endLabel = Fmt.date(sichtbar.first().gesamt.verlauf.last().first),
        wertText = { Fmt.compactEuro(it) },
    )
    val grau = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    // Measure the column widths of final value and return once each, so that all rows end flush (0.68).
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val stilWert = MaterialTheme.typography.titleSmall
    val stilProzent = MaterialTheme.typography.bodySmall
    val (breiteWert, breiteProzent) = remember(liste, stilWert, stilProzent, dichte) {
        var wert = 0
        var prozent = 0
        liste.forEach { b ->
            wert = maxOf(wert, messer.measure(Fmt.euro(b.gesamt.endwert, 0), stilWert, maxLines = 1, softWrap = false).size.width)
            prozent = maxOf(prozent, messer.measure(proJahr(b.gesamt.renditeJahr), stilProzent, maxLines = 1, softWrap = false).size.width)
        }
        with(dichte) { wert.toDp() to prozent.toDp() }
    }
    // The additional rules sit collapsed in one row; what has a line or is selected below stays visible
    val mehrOffen = offen["mehrRegeln"] == true
    val zusatz = liste.count { it.regel in StrategieLabor.ZUSATZ }
    liste.filter { mehrOffen || it.regel !in StrategieLabor.ZUSATZ || it.regel !in aus || it.regel == gewaehlt }.forEach { b ->
        val aktiv = b.regel == gewaehlt
        val zeigen = b.regel !in aus
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(Radius.chip))
                .background(if (aktiv) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.background)
                .toggleable(value = zeigen, role = Role.Checkbox, onValueChange = { onUmschalten(b.regel) })
                .semantics { contentDescription = S.slLinieSchalter(regelName(b.regel)) }
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(width = 30.dp, height = 40.dp), contentAlignment = Alignment.Center) {
                if (zeigen) Box(Modifier.size(10.dp).clip(CircleShape).background(regelFarbe(b.regel)))
                else Box(Modifier.size(10.dp).border(1.5.dp, regelFarbe(b.regel), CircleShape))
            }
            Text(regelKurzName(b.regel), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 10.dp), color = if (zeigen) Color.Unspecified else grau)
            Spacer(Modifier.width(10.dp))
            Text(Fmt.euro(b.gesamt.endwert, 0), style = MaterialTheme.typography.titleSmall, color = if (zeigen) Color.Unspecified else grau, textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(breiteWert))
            Spacer(Modifier.width(10.dp))
            Text(
                proJahr(b.gesamt.renditeJahr), style = MaterialTheme.typography.bodySmall,
                color = if (zeigen) (b.gesamt.renditeJahr?.let { signal.forChange(it) } ?: MaterialTheme.colorScheme.onSurfaceVariant) else grau,
                textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(breiteProzent),
            )
        }
    }

    if (zusatz > 0) Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (mehrOffen) S.less else S.more) { offen["mehrRegeln"] = !mehrOffen }
            .padding(start = 20.dp, end = 20.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(S.slMehrRegeln(zusatz), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        AufklappPfeil(mehrOffen)
    }

    // The selected rule in detail, compared with buy and hold. With trend filter, month end or own
    // exit it is recomputed; until the result is there, the rule from the overview is shown.
    val basis = liste.firstOrNull { it.regel == gewaehlt } ?: liste[1.coerceAtMost(liste.size - 1)]
    val istHalten = basis.regel.art == StrategieLabor.Art.HALTEN
    val regel = StrategieLabor.variante(basis.regel, wahl.trendfilter, wahl.monatsende)
    // Without a sell signal (buy and hold, target volatility) there is neither an own exit nor anything to shift
    val ohneSignal = StrategieLabor.ohneSignal(basis.regel)
    val ausstieg = if (ohneSignal) StrategieLabor.REGELAUSSTIEG else wahl.ausstieg
    val eigen = regel != basis.regel || ausstieg != StrategieLabor.REGELAUSSTIEG
    val gerechnet by produceState<StrategieLabor.Bericht?>(null, k, ab, kosten, regel, ausstieg, taktik) {
        value = null
        if (eigen) value = withContext(Dispatchers.Default) { StrategieLabor.pruefen(laborDaten(k, taktik), ab, kosten, listOf(regel), ausstieg).firstOrNull() }
    }
    val b = if (eigen) gerechnet ?: basis else basis
    var regelMenue by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { regelMenue = true }
                .semantics { contentDescription = S.slRegelWaehlen }
                .padding(horizontal = 20.dp).padding(top = 28.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(regelName(b.regel), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(8.dp))
            ChevronDown(width = 12.dp)
            RegelGlockeKnopf(b.regel)
        }
        androidx.compose.material3.DropdownMenu(
            expanded = regelMenue, onDismissRequest = { regelMenue = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            // Ordered by trading style, per group a header row with style and usual holding period
            remember(liste) { Handelsstil.gruppen(liste) { it.regel.art } }.forEach { (stil, regeln) ->
                Text(
                    S.st("hs.gruppe", listOf(S.st("hs." + stil.name), S.st("hs.dauer." + stil.name))),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(top = 10.dp, bottom = 2.dp),
                )
                regeln.forEach { r ->
                    DropdownMenuItem(
                        text = { Text(regelName(r.regel)) },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(regelFarbe(r.regel))) },
                        trailingIcon = if (r.regel == basis.regel) { { CheckMark(size = 15.dp) } } else null,
                        onClick = { onRegel(r.regel); regelMenue = false },
                    )
                }
            }
        }
    }
    when (basis.regel.art) {
        StrategieLabor.Art.RSI, StrategieLabor.Art.BOLLINGER -> SchalterZeile(S.slTrendfilter, wahl.trendfilter) { wahl.trendfilter = it }
        StrategieLabor.Art.SMA -> SchalterZeile(S.slMonatsende, wahl.monatsende) { wahl.monatsende = it }
        else -> Unit
    }
    if (!ohneSignal) {
        var ausstiegMenue by remember { mutableStateOf(false) }
        Box {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { ausstiegMenue = true }.padding(horizontal = 20.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(S.slAusstieg, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(ausstiegName(ausstieg), style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(8.dp))
                ChevronDown(width = 12.dp)
            }
            androidx.compose.material3.DropdownMenu(
                expanded = ausstiegMenue, onDismissRequest = { ausstiegMenue = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                StrategieLabor.AUSSTIEGE.forEach { a ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(ausstiegName(a)) },
                        trailingIcon = if (a == ausstieg) { { CheckMark(size = 15.dp) } } else null,
                        onClick = { wahl.ausstieg = a; ausstiegMenue = false },
                    )
                }
            }
        }
    }
    // Savings plan (0.78): monthly instalment instead of a lump sum, own chart and metrics instead of the following ones
    SchalterZeile(S.st("sp.schalter"), wahl.sparplan) { wahl.sparplan = it }
    if (wahl.sparplan) SparplanBlock(k, ab, kosten, regel, taktik) else {
    val farbeRegel = regelFarbe(b.regel)
    val farbeHalten = regelFarbe(halten.regel)
    LinesChart(
        listOfNotNull(
            StrategieLabor.ausduennen(b.gesamt.verlauf.map { it.second }) to farbeRegel,
            if (istHalten) null else StrategieLabor.ausduennen(halten.gesamt.verlauf.map { it.second }) to farbeHalten,
        ),
        Modifier.fillMaxWidth().height(176.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        baseline = StrategieLabor.START, scrubben = false,
        startLabel = Fmt.date(b.gesamt.verlauf.first().first), endLabel = Fmt.date(b.gesamt.verlauf.last().first),
        wertText = { Fmt.compactEuro(it) },
    )
    val g = b.gesamt
    val hg = halten.gesamt
    // Metrics per trade, same terms and calculation as for one's own sales; a tap explains them
    val kz = remember(g) { StrategieLabor.kennzahlen(g.geschaefte) }
    val kh = remember(hg) { StrategieLabor.kennzahlen(hg.geschaefte) }
    var kennzahlenInfo by rememberBlattOffen("StrategieLaborSheet:kennzahlenInfo#1")
    var trefferInfo by rememberBlattOffen("StrategieLaborSheet:trefferInfo#1")
    val zeigen = { kennzahlenInfo = true }
    fun zahl(v: Double?) = v?.let { Fmt.num(it, 2) } ?: "–"
    val grenze = b.pruef.verlauf.first().first
    val sig = LocalSignal.current
    // Comparison table: columns with a color dot as in the chart, one row per metric
    val spalten = listOfNotNull(if (istHalten) null else VergleichSpalte(S.slDieRegel, farbeRegel), VergleichSpalte(S.slHalten, farbeHalten))
    // vz: returns of the two columns that are colored by sign (the same in all return rows)
    @Composable
    fun zeile(label: String, regelW: String, h: String, onClick: (() -> Unit)? = null, hint: String? = null, vz: Pair<Double?, Double?>? = null): VergleichZeile {
        val f = vz?.let { renditeFarben(it.first, it.second) } ?: emptyList()
        return VergleichZeile(label, if (istHalten) listOf(h) else listOf(regelW, h), if (istHalten) f.drop(1) else f, hint, onClick)
    }
    VergleichTabelle(
        spalten,
        listOf(
            zeile(S.slEndwert, Fmt.euro(g.endwert, 0), Fmt.euro(hg.endwert, 0)),
            zeile(S.ptPerYear, proJahr(g.renditeJahr), proJahr(hg.renditeJahr), vz = g.renditeJahr to hg.renditeJahr),
            zeile(S.copyMaxDrawdown, "−" + Fmt.pct(g.maxRueckgang * 100, 1), "−" + Fmt.pct(hg.maxRueckgang * 100, 1)),
            zeile(S.calTrades, g.trades.toString(), hg.trades.toString()),
            zeile(S.slTreffer, g.treffer?.let { Fmt.pct(it * 100, 0) } ?: "–", hg.treffer?.let { Fmt.pct(it * 100, 0) } ?: "–", { trefferInfo = true }),
            zeile(S.slGv, zahl(kz?.verhaeltnis), zahl(kh?.verhaeltnis), zeigen),
            zeile(S.slErwartung, kz?.let { Fmt.signedPct(it.bilanz.erwartung * 100, 1) } ?: "–", kh?.let { Fmt.signedPct(it.bilanz.erwartung * 100, 1) } ?: "–", zeigen),
            zeile(S.slGewinnfaktor, zahl(kz?.bilanz?.gewinnfaktor), zahl(kh?.bilanz?.gewinnfaktor), zeigen),
            zeile(S.slHaltedauer, kz?.let { Fmt.num(it.haltedauer, 0) } ?: "–", kh?.let { Fmt.num(it.haltedauer, 0) } ?: "–", zeigen),
            zeile(S.slVerlustserie, kz?.verlustserie?.toString() ?: "–", kh?.verlustserie?.toString() ?: "–", zeigen),
            zeile(S.slImMarkt, Fmt.pct(g.imMarkt * 100, 0), Fmt.pct(hg.imMarkt * 100, 0)),
            // Training and test period separate, the date as a small subline
            zeile(taktikText("vt.lern"), proJahr(b.lern.renditeJahr), proJahr(halten.lern.renditeJahr), hint = taktikText("vt.lern.hint", Fmt.date(grenze)), vz = b.lern.renditeJahr to halten.lern.renditeJahr),
            zeile(
                taktikText("vt.pruef"), proJahr(b.pruef.renditeJahr), proJahr(halten.pruef.renditeJahr), hint = taktikText("vt.pruef.hint", Fmt.date(grenze)),
                vz = b.pruef.renditeJahr to halten.pruef.renditeJahr,
            ),
        ),
        info = lernZeitText(S.slLernText), infoTitel = taktikText("vt.info.titel"),
    )
    if (kennzahlenInfo) MarktInfoBlatt(S.slKennzahlen, S.slKennzahlenText) { kennzahlenInfo = false }
    if (trefferInfo) MarktInfoBlatt(S.slTreffer, taktikText("vt.treffer")) { trefferInfo = false }
    // Trading style of the rule by its average holding period in the test, below it the usual holding period of the style
    val handelsstil = remember(b.regel.art, g) { Handelsstil.von(b.regel.art, g) }
    KeyValueRow(S.st("hs.zeile"), S.st("hs." + handelsstil.name), hint = S.st("hs.dauer." + handelsstil.name))
    if (!istHalten) {
        AussageZeile(taktikText("vt.aussage.gesamt"), b.gesamt)
        AussageZeile(S.slAussagePruef, b.pruef)
        MindestlaufzeitZeile(b.gesamt)
    }
    }
    if (b.regel.art == StrategieLabor.Art.RHYTHMUS) RhythmusZusatz(taktik?.signal?.subList(0, k.size) ?: k, ab)
    HinweisInfo(S.st("hs.erklaerung"))
    S.slRegelInfo(b.regel.art.name).takeIf { it.isNotEmpty() }?.let { ToolNote(it) }
    if (ausstieg != StrategieLabor.REGELAUSSTIEG) HinweisInfo(S.slAusstiegHinweis(ausstieg.art.name, ausstieg.wert, StrategieLabor.ZIEL_STOPP))

    // The checks below are collapsed, their explanation is the first line in the section when expanded.
    // Random test: the families as swipeable pages with tabs that follow along (5.94). Each page keeps its result,
    // and during the computation the space stays reserved so that the screen does not jump on switching.
    val speicher = remember(k, ab, kosten, taktik) { LotterieSpeicher(k, ab, kosten, taktik) }
    PruefAbschnitt(S.slAndere, S.slAndereText, offen, "anderewerte", taktikText("pa.anderewerte")) {
        if (istHalten) ToolNote(S.slZufallRegelWaehlen) else if (taktik != null) ToolNote(taktikText("tk.andere")) else AndereWerte(wahl, regel, ausstieg, k[ab].t, k.last().t, kosten)
    }
    PruefAbschnitt(S.slLotterie, S.slLotterieText + "\n\n" + S.slDsrText, offen, "lotterie", taktikText("pa.lotterie")) {
        val familien = StrategieLabor.Familie.entries
        val lpager = rememberPagerState(initialPage = familien.indexOf(familie).coerceAtLeast(0)) { familien.size }
        val lscope = rememberCoroutineScope()
        LaunchedEffect(lpager.currentPage) { onFamilie(familien[lpager.currentPage]) }
        // The parameter landscape below shares the family choice
        LaunchedEffect(familie) { familien.indexOf(familie).let { if (it >= 0 && lpager.currentPage != it) lpager.scrollToPage(it) } }
        MitlaufendeReiter(familien.size, lpager, { S.slFamilie(familien[it].name) }) { lscope.launch { lpager.animateScrollToPage(it) } }
        HorizontalPager(state = lpager, verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().nestedScroll(WischenBehalten).mausWischen(lpager)) { i ->
            Column(Modifier.fillMaxWidth().heightIn(min = 340.dp)) { LotterieSeite(speicher, familien[i]) }
        }
    }
    PruefAbschnitt(S.slZufall, zufallInfo(), offen, "zufall", taktikText("pa.zufall")) {
        if (ohneSignal) ToolNote(S.slZufallRegelWaehlen) else { ZufallspfadeBlock(k, ab, kosten, regel, ausstieg, offen, taktik); ZufallBlock(k, ab, kosten, regel, taktik) }
    }
    PruefAbschnitt(S.st("sf.titel"), S.st("sf.text"), offen, "startfenster", taktikText("pa.startfenster")) { StartfensterBlock(k, kosten, regel, ausstieg, wahl.sparplan, taktik) }
    PruefAbschnitt(S.slParam, S.slParamText, offen, "parameter", taktikText("pa.parameter")) {
        var pruefzeitraum by remember { mutableStateOf(false) }
        ToolChoice(null, StrategieLabor.Familie.entries.map { S.slFamilie(it.name) to it }, familie) { onFamilie(it) }
        ToolChoice(null, listOf(S.slParamLern to false, S.slParamPruef to true), pruefzeitraum) { pruefzeitraum = it }
        if (familie == StrategieLabor.Familie.ALLE) {
            Unit
        } else {
            LaunchedEffect(speicher, familie) {
                if (speicher.ergebnisse.containsKey(familie)) return@LaunchedEffect
                delay(300)
                speicher.holen(familie)
            }
            val liste2 = speicher.ergebnisse[familie]
            when {
                liste2 == null -> ToolNote(S.slLotterieLaeuft)
                liste2.isEmpty() -> ToolNote(S.slZuWenig)
                else -> ParameterKarte(liste2.first(), familie, pruefzeitraum)
            }
        }
    }
}

// The same rule with the same exit and period on the other securities from portfolio and watchlist, each security separately:
// at the top, for how many it beats buy and hold, below it the lead per security in percentage points per year. The
// prices arrive one after another and only when the section is open.
@Composable
private fun AndereWerte(wahl: LaborWahl, regel: StrategieLabor.Regel, ausstieg: StrategieLabor.Ausstieg, vonMs: Long, bisMs: Long, kosten: StrategieLabor.Kosten) {
    val signal = LocalSignal.current
    val konto by wahl.state.account.collectAsStateWithLifecycle()
    val symbole = remember(konto.positions, konto.watchlist, wahl.symbol) {
        StrategieLabor.andereWerte(konto.positions.filter { !it.isDerivative }.map { it.symbol }, konto.watchlist, wahl.symbol)
    }
    if (symbole.isEmpty()) { ToolNote(S.slAndereKeine); return }
    val zeilen = remember(symbole, regel, ausstieg, vonMs, bisMs, kosten) { mutableStateListOf<Pair<String, Double>>() }
    var fertig by remember(symbole, regel, ausstieg, vonMs, bisMs, kosten) { mutableStateOf(false) }
    LaunchedEffect(symbole, regel, ausstieg, vonMs, bisMs, kosten) {
        // Wait briefly: quick switching does not start any fetches
        delay(300)
        for (s in symbole) {
            val kerzen = wahl.reihen[s] ?: ladeReihe(wahl.state, s).kerzen.also { if (it.size >= 300) wahl.reihen[s] = it }
            val v = withContext(Dispatchers.Default) { StrategieLabor.vorsprung(kerzen, vonMs, bisMs, regel, ausstieg, kosten) }
            if (v != null) zeilen += s to v
        }
        fertig = true
    }
    when {
        !fertig -> ToolNote(S.toolLoading)
        zeilen.isEmpty() -> { ToolNote(S.slAndereKeine); return }
        else -> Text(
            S.slAndereKern(StrategieLabor.schlaegtHalten(zeilen.map { it.second }), zeilen.size), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 4.dp),
        )
    }
    if (zeilen.isNotEmpty()) Text(
        S.slAndereSpalte, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 6.dp),
    )
    // Lead per security as a centered bar (right ahead of buy and hold, left behind it), value right in a fixed column
    val skala = (zeilen.maxOfOrNull { kotlin.math.abs(it.second) } ?: 0.0).times(100).coerceAtLeast(1.0)
    zeilen.forEach { (s, v) ->
        AbweichungsZeile(Symbols.name(s), null, v * 100, skala, Fmt.signedPunkte(v * 100, 1), signal.forChange(v))
    }
}

// Computes the lottery at most once per family; computations run one after another so that a phone does not have to handle
// several at the same time. An empty list means: too few prices.
private class LotterieSpeicher(val k: List<Candle>, val ab: Int, val kosten: StrategieLabor.Kosten, val taktik: Taktik.Reihen? = null) {
    val ergebnisse = mutableStateMapOf<StrategieLabor.Familie, List<StrategieLabor.Lotterie>>()
    private val sperre = Mutex()

    suspend fun holen(fam: StrategieLabor.Familie) {
        if (ergebnisse.containsKey(fam)) return
        sperre.withLock {
            if (ergebnisse.containsKey(fam)) return
            ergebnisse[fam] = withContext(Dispatchers.Default) { listOfNotNull(StrategieLabor.lotterie(laborDaten(k, taktik), ab, kosten, fam) { ensureActive() }) }
        }
    }
}

// Distribution of the rule shifted by random days and the position of the real rule within it.
@Composable
private fun ZufallBlock(k: List<Candle>, ab: Int, kosten: StrategieLabor.Kosten, regel: StrategieLabor.Regel, taktik: Taktik.Reihen?) {
    val ergebnis by produceState<List<StrategieLabor.Zufallsvergleich>?>(null, k, ab, kosten, regel, taktik) {
        value = null
        // Wait briefly: quick switching between rules does not start a computation
        delay(300)
        value = withContext(Dispatchers.Default) {
            val d = laborDaten(k, taktik)
            listOfNotNull(StrategieLabor.zufallsvergleich(d, StrategieLabor.ziel(d, regel), ab, k.size, kosten) { ensureActive() })
        }
    }
    val liste = ergebnis ?: run { ToolNote(S.slLotterieLaeuft); return }
    if (liste.isEmpty()) { ToolNote(S.slZuWenig); return }
    val z = liste.first()
    Text(
        regelName(regel), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
    )
    val marken = listOfNotNull(
        HistMarke(z.regelJahr, S.slDieRegel + " " + Fmt.signedPct(z.regelJahr * 100, 0), regelFarbe(regel)),
        z.haltenJahr?.let { HistMarke(it, S.slHaltenKurz + " " + Fmt.signedPct(it * 100, 0), regelFarbe(StrategieLabor.REGELN.first())) },
    )
    Histogramm(
        z.verteilung, marken, { Fmt.signedPct(it * 100, 0) }, S.slZufall,
        Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
    )
    Text(
        app.tryfolio.i18n.DiagrammTexte.t("hist.achse"), style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
    )
    KeyValueRow(S.slZufallAnteil, Fmt.pct(z.anteilBesser * 100, 0))
    Text(
        S.slZufallErgebnis(((1.0 - z.anteilBesser) * 100).roundToInt()),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
    )
}

// Explanatory power row: the level as a value in its color, below it only the facts (trades and years); a tap shows the limits.
@Composable
internal fun AussageZeile(label: String, e: StrategieLabor.Ergebnis) {
    val signal = LocalSignal.current
    val stufe = StrategieLabor.aussage(e)
    val jahre = Fmt.num(e.jahre, 1)
    var info by rememberBlattOffen("StrategieLaborSheet:info#1")
    val farbe = when (stufe) {
        StrategieLabor.Aussage.ZU_WENIG -> signal.warn
        StrategieLabor.Aussage.BEGRENZT -> MaterialTheme.colorScheme.onSurfaceVariant
        StrategieLabor.Aussage.BRAUCHBAR -> signal.up
    }
    KeyValueRow(label, S.slAussageStufe(stufe.name), valueColor = farbe, onClick = { info = true }, hint = taktikText("vt.fakten", e.trades.toString(), jahre))
    if (info) MarktInfoBlatt(S.slAussage, S.slAussageText(e.trades, jahre)) { info = false }
}

// Expandable section of a check, compact like the other collapsed sections: title, below it a
// line with the key statement, the arrow on the right. The explanation is the first line in the section when expanded.
// The state lies outside so that it is kept when swiping between periods.
@Composable
internal fun PruefAbschnitt(titel: String, info: String, offen: SnapshotStateMap<String, Boolean>, schluessel: String, kurz: String = "", inhalt: @Composable () -> Unit) {
    val auf = offen[schluessel] == true
    EinklappKopf(titel, kurz, auf) { offen[schluessel] = !auf }
    if (auf) {
        if (info.isNotBlank()) ToolNote(info)
        inhalt()
    }
}

@Composable
private fun LotterieSeite(speicher: LotterieSpeicher, fam: StrategieLabor.Familie) {
    val signal = LocalSignal.current
    LaunchedEffect(speicher, fam) {
        if (speicher.ergebnisse.containsKey(fam)) return@LaunchedEffect
        // Wait briefly: quick swiping over several pages does not start a computation
        delay(300)
        speicher.holen(fam)
    }
    val liste2 = speicher.ergebnisse[fam] ?: run { ToolNote(S.slLotterieLaeuft); return }
    if (liste2.isEmpty()) { ToolNote(S.slZuWenig); return }
    val l = liste2.first()
    Spacer(Modifier.height(6.dp))
    KeyValueRow(S.slVarianten, l.anzahl.toString())
    KeyValueRow(S.slBeste, regelName(l.beste))
    VergleichTabelle(
        listOf(VergleichSpalte(taktikText("vt.beste"), regelFarbe(l.beste)), VergleichSpalte(S.slHaltenKurz, regelFarbe(StrategieLabor.REGELN.first()))),
        listOf(
            VergleichZeile(
                taktikText("vt.lern"), listOf(proJahr(l.besteLern.renditeJahr), proJahr(l.haltenLern.renditeJahr)),
                renditeFarben(l.besteLern.renditeJahr, l.haltenLern.renditeJahr),
            ),
            VergleichZeile(
                taktikText("vt.pruef"), listOf(proJahr(l.bestePruef.renditeJahr), proJahr(l.haltenPruef.renditeJahr)),
                renditeFarben(l.bestePruef.renditeJahr, l.haltenPruef.renditeJahr),
            ),
        ),
    )
    KeyValueRow(S.slDsr, Fmt.pct(l.dsr * 100, 0))
    UeberanpassungZeilen(speicher.k, speicher.ab, speicher.kosten, fam)
    AussageZeile(S.slAussagePruef, l.bestePruef)
    Text(
        S.slLotterieErgebnis(l.bestePruef.endwert >= l.haltenPruef.endwert, l.dsr >= 0.95, l.anzahl, Fmt.pct(l.dsr * 100, 0)),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp),
    )
}
