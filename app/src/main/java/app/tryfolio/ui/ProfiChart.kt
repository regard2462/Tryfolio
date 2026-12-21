package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.zIndex
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import app.tryfolio.market.StandRegel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Candle
import app.tryfolio.data.Range
import app.tryfolio.data.Series
import app.tryfolio.engine.ChartIndikatoren
import app.tryfolio.engine.ChartLayout
import app.tryfolio.engine.ChartSprung
import app.tryfolio.engine.ChartEreignisse
import app.tryfolio.i18n.ChartEreignisTexte
import app.tryfolio.engine.ChartVergleich
import app.tryfolio.engine.ChartZeichnungen
import app.tryfolio.i18n.Runde7Texte
import app.tryfolio.i18n.Runde7bTexte
import androidx.compose.ui.focus.focusRequester
import app.tryfolio.engine.EigeneMarken
import app.tryfolio.engine.Indikatoren
import app.tryfolio.engine.KopfKurs
import app.tryfolio.engine.LivePunkt
import app.tryfolio.engine.MarketHours
import app.tryfolio.engine.ZeichenGeometrie
import app.tryfolio.engine.ElliottWellen
import app.tryfolio.engine.Gewinnlinie
import app.tryfolio.engine.ZeichenPunkt
import app.tryfolio.engine.Zeichnung
import app.tryfolio.i18n.ChartZusatzTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import app.tryfolio.plattform.horizontalMouseScroll
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

// Colors of the indicator lines (slot as in ChartIndikatoren.Linie.farbe), at least 3:1 in both designs.
// Slots 9 and 10 are up and down lines (+DI/-DI, Aroon) and use the signal colors.
private val LINIEN_GRUND = listOf(
    Color(0xFFB7791F), Color(0xFF2F7DE1), Color(0xFF9F57E8), Color(0xFF0E8A8A), Color(0xFFD9468F), Color(0xFF0891B2),
    Color(0xFF7C8A00), Color(0xFFD97706), Color(0xFF6B7280),
)

// Color of an event marker by its type (extended chart and small chart of the security page)
internal fun eventColor(art: ChartEreignisse.Art, signal: Signal, zahlen: Color, achsen: Color): Color = when (art) {
    ChartEreignisse.Art.ZAHLEN -> zahlen
    ChartEreignisse.Art.WARNZEICHEN, ChartEreignisse.Art.UEBERNAHME -> signal.warn
    ChartEreignisse.Art.ANALYST_HOCH, ChartEreignisse.Art.INSIDER_KAUF -> signal.up
    ChartEreignisse.Art.ANALYST_RUNTER, ChartEreignisse.Art.INSIDER_VERKAUF -> signal.down
    ChartEreignisse.Art.GROSSHALTER -> LINIEN_GRUND[3]
    ChartEreignisse.Art.DIVIDENDE, ChartEreignisse.Art.SPLIT, ChartEreignisse.Art.TERMIN -> achsen
    ChartEreignisse.Art.NEWS -> LINIEN_GRUND[1]
    ChartEreignisse.Art.TRUMP -> LINIEN_GRUND[4]
}

private fun indicatorLineColor(i: Int, signal: Signal): Color = when (i) {
    9 -> signal.up
    10 -> signal.down
    else -> LINIEN_GRUND.getOrElse(i) { LINIEN_GRUND[0] }
}

// Colors of the comparison securities after your own, which is in the color of the price line.
private val VERGLEICH_FARBEN = Kategorie.farben

// Marks that can be placed on the chart (drawn, the same on every device). Stored drawings from earlier
// versions still carry a character and are assigned to a mark.
private val MARKEN = listOf("hoch", "runter", "stern", "flagge", "ring")
private val MARKEN_ALT = mapOf(
    "\uD83D\uDE80" to "hoch", "\uD83D\uDCC8" to "hoch", "\uD83D\uDC02" to "hoch", "\u2705" to "hoch", "\uD83C\uDFAF" to "hoch",
    "\uD83D\uDCC9" to "runter", "\uD83D\uDC3B" to "runter", "\u274C" to "runter",
    "\u2B50" to "stern", "\uD83D\uDC8E" to "stern", "\uD83D\uDCB0" to "stern", "\uD83D\uDD25" to "stern",
    "\uD83D\uDCCC" to "flagge", "\uD83D\uDC40" to "ring", "\uD83E\uDD14" to "ring",
)
private fun markerFrom(text: String): String = if (text in MARKEN) text else MARKEN_ALT[text] ?: "ring"

private fun markerColor(id: String, signal: Signal, gelb: Color): Color = when (id) {
    "hoch" -> signal.up
    "runter" -> signal.down
    "flagge" -> Kategorie.farben[0]
    else -> gelb
}

// Draws a mark around the center c with half size r.
private fun DrawScope.drawMarker(id: String, c: Offset, r: Float, farbe: Color) {
    when (id) {
        "hoch", "runter" -> {
            val breite = r * 2.2f
            drawDirectionTriangle(c.x - breite / 2f, c.y - breite * 0.7778f / 2f, breite, id == "hoch", farbe)
        }
        "stern" -> drawPath(Path().apply {
            for (i in 0 until 10) {
                val w = kotlin.math.PI / 5 * i - kotlin.math.PI / 2
                val rr = if (i % 2 == 0) r * 1.15f else r * 0.5f
                val x = c.x + (kotlin.math.cos(w) * rr).toFloat(); val y = c.y + (kotlin.math.sin(w) * rr).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }, farbe)
        "flagge" -> {
            val x = c.x - r * 0.55f
            drawLine(farbe, Offset(x, c.y + r), Offset(x, c.y - r), strokeWidth = r * 0.22f)
            drawPath(Path().apply { moveTo(x, c.y - r); lineTo(c.x + r, c.y - r * 0.45f); lineTo(x, c.y + r * 0.1f); close() }, farbe)
        }
        else -> {
            drawCircle(farbe, r, c, style = Stroke(width = r * 0.3f))
            drawCircle(farbe, r * 0.28f, c)
        }
    }
}

// Width of the axis column to the right of price and indicator panels, so that all panels have the same time axis.
private val ACHSENSPALTE = 60.dp

// At most this many securities in the comparison, your own included.
private const val VERGLEICH_MAX = 8

private enum class Werkzeug(val key: String) { KEINES(""), LINIE(ChartZeichnungen.LINIE), WAAGERECHT(ChartZeichnungen.WAAGERECHT), NOTIZ(ChartZeichnungen.NOTIZ), EMOJI(ChartZeichnungen.EMOJI), FIBONACCI(ChartZeichnungen.FIBONACCI), ELLIOTT(ChartZeichnungen.ELLIOTT) }

// Color of the earnings line (slot in the color table of the lines)
private const val GEWINN_FARBE = 7

// Extended chart: line, candles or Heikin-Ashi on every trading venue Yahoo knows for the security.
// Comparison in percent since the start of the range, drawings are remembered per security.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProChartScreen(state: AppState, symbol: String, onBack: () -> Unit, sprung: ChartSprung.Muster? = null) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val account by state.account.collectAsStateWithLifecycle()
    val fxKurse by state.market.fxKurse.collectAsStateWithLifecycle()
    val markenAn by state.chartEigeneMarken.collectAsStateWithLifecycle()
    // Events in the chart: switch, off by default and stored
    val ereignisseAn = settings.chartEreignisse
    val scope = rememberCoroutineScope()
    val signal = LocalSignal.current
    val name = abbreviatedName(symbol, quotes[symbol]?.name.orEmpty())

    var range by rememberSaveable { mutableStateOf(Range.M3) }
    // With a candle pattern (jump from the indicator view) the chart starts on its range in candles
    var eigenVon by rememberSaveable { mutableLongStateOf(sprung?.let { ChartSprung.periodFor(it).first } ?: 0L) }
    var eigenBis by rememberSaveable { mutableLongStateOf(sprung?.let { ChartSprung.periodFor(it).second } ?: 0L) }
    var kerzenSprung by rememberSaveable { mutableStateOf(sprung != null) }
    var zeitraumWahl by remember { mutableStateOf(false) }
    val eigen = eigenVon > 0
    // Trading venue: the symbol of the selected listing; comparison: further symbols, separated by comma
    var platz by rememberSaveable(symbol) { mutableStateOf(symbol) }
    var platzName by rememberSaveable(symbol) { mutableStateOf("") }
    // The comparison is remembered like the indicators (per security), even after leaving the page
    val vergleich = remember(settings.chartVergleich, symbol) { ChartVergleich.readFrom(settings.chartVergleich, symbol) }
    val vergleichText = vergleich.joinToString(",")
    fun setComparisons(neu: List<String>) {
        val text = ChartVergleich.writeOut(settings.chartVergleich, symbol, neu)
        scope.launch { state.settings.update { it.copy(chartVergleich = text) } }
    }
    val art = if (kerzenSprung) "kerzen" else ChartLayout.kindFor(settings.chartArtWahl)
    val aktiv = settings.chartIndikatoren.split(',').mapNotNull { ChartIndikatoren.Indikator.von(it.trim()) }.toSet()
    val gewinnModus = Gewinnlinie.earningsLineMode(settings.chartIndikatoren.split(',').map { it.trim() })

    var werkzeug by remember { mutableStateOf(Werkzeug.KEINES) }
    var linienStart by remember { mutableStateOf<Pair<Long, Double>?>(null) }
    // Wave count: the points placed so far and the slot of the stored drawing in the list
    var ewPunkte by remember { mutableStateOf<List<ZeichenPunkt>>(emptyList()) }
    var ewIndex by remember { mutableStateOf<Int?>(null) }
    // Tapped drawing (index in the list) while no tool is active
    var gewaehlt by remember(platz) { mutableStateOf<Int?>(null) }
    var emoji by remember { mutableStateOf(MARKEN.first()) }
    var notizOrt by remember { mutableStateOf<Pair<Long, Double>?>(null) }
    var allesLoeschen by remember { mutableStateOf(false) }
    var blatt by remember { mutableStateOf("") }   // "", "indikatoren", "platz", "vergleich", "emoji"
    var scrub by remember { mutableStateOf<Int?>(null) }

    var reihe by remember(platz) { mutableStateOf<Series?>(null) }
    // First the stored state (with time if it is older than the deadline), then the fetch; „Keine
    // Kursdaten“ (no price data) only after a fetch without data
    var reiheStand by remember(platz) { mutableStateOf<Long?>(null) }
    LaunchedEffect(platz, range, eigenVon, eigenBis) {
        reihe = null; scrub = null; reiheStand = null
        val gespeichert = if (eigenVon > 0) null else state.market.storedSeries(platz, range)
        // A stored daily chart is shown only if venue and day match the expected answer (ChartStart.zeigbar), otherwise the placeholder
        val verborgen = range == Range.D1 && gespeichert != null &&
            !app.tryfolio.engine.ChartStart.isDisplayable(gespeichert.wert, gespeichert.frisch, state.market.expectedExchange(platz, range), true, System.currentTimeMillis(), MarketHours.zone)
        StandRegel.loadFrom(gespeichert, { System.currentTimeMillis() }, {
            (if (eigenVon > 0) state.periodFor(platz, eigenVon, eigenBis) else state.series(platz, range)).takeIf { it.candles.isNotEmpty() }
        }) { a ->
            if (verborgen && a.laedt) { reiheStand = null; return@loadFrom }
            if (a.wert != null) reihe = a.wert else if (!a.laedt) reihe = Series(emptyList())
            reiheStand = if (a.alt) a.abgerufen else null
        }
    }
    // Daily and weekly charts update as on the security page (60 s or 5 min, only in the foreground and while
    // the venue is trading); in between, the venue's price continues the last candle
    val platzKurs = quotes[platz]
    val reiheLaeuft by rememberUpdatedState(state.marketOpen(platz, null) || System.currentTimeMillis() - (platzKurs?.marketTime ?: 0L) < 20 * 60_000L)
    LaunchedEffect(platz, range, eigenVon) {
        if (eigenVon > 0 || !range.intraday) return@LaunchedEffect
        while (true) {
            delay(if (range == Range.D1) 60_000L else 5 * 60_000L)
            if (!reiheLaeuft || !state.imVordergrund) continue
            runCatching { state.series(platz, range) }.getOrNull()?.takeIf { it.candles.isNotEmpty() }?.let { reihe = it; reiheStand = null }
        }
    }
    var vergleichsReihen by remember { mutableStateOf<Map<String, Series>>(emptyMap()) }
    LaunchedEffect(vergleichText, range, eigenVon, eigenBis) {
        vergleichsReihen = coroutineScope {
            vergleich.map { s ->
                async { s to runCatching { if (eigenVon > 0) state.periodFor(s, eigenVon, eigenBis) else state.series(s, range) }.getOrDefault(Series(emptyList())) }
            }.awaitAll().toMap()
        }
    }

    val alleZeichnungen = remember(settings.chartZeichnungen) { ChartZeichnungen.readFrom(settings.chartZeichnungen) }
    // Drawings belong to the exact ticker of the listing (price axis and currency of the trading venue)
    val zeichnungen = alleZeichnungen[platz].orEmpty()
    fun setDrawings(neu: List<Zeichnung>) {
        gewaehlt = null
        val text = ChartZeichnungen.writeOut(ChartZeichnungen.setTo(alleZeichnungen, platz, neu))
        scope.launch { state.settings.update { it.copy(chartZeichnungen = text) } }
    }
    // End the wave count: placed points remain as a drawing, the tool is then off
    fun endElliottMode() {
        ewPunkte = emptyList(); ewIndex = null
        if (werkzeug == Werkzeug.ELLIOTT) werkzeug = Werkzeug.KEINES
    }
    // From two points on the count is in the list as a drawing and grows with every point; after the ninth point (C) it ends
    fun setElliottPoints(neu: List<ZeichenPunkt>) {
        ewPunkte = neu
        if (neu.size >= 2) {
            val z = ElliottWellen.buildFrom(neu)
            val idx = ewIndex
            if (idx != null && idx in zeichnungen.indices) setDrawings(zeichnungen.toMutableList().also { it[idx] = z })
            else { ewIndex = zeichnungen.size; setDrawings(zeichnungen + z) }
        }
        if (neu.size >= ElliottWellen.PUNKTE_MAX) endElliottMode()
    }
    fun flipIndicator(i: ChartIndikatoren.Indikator) {
        val neu = if (i in aktiv) aktiv - i else aktiv + i
        val text = Gewinnlinie.withLineMode(ChartIndikatoren.Indikator.entries.filter { it in neu }.joinToString(",") { it.key }, gewinnModus)
        scope.launch { state.settings.update { it.copy(chartIndikatoren = text) } }
    }
    fun setEarningsMode(modus: Gewinnlinie.Modus?) {
        val text = Gewinnlinie.withLineMode(settings.chartIndikatoren, modus)
        scope.launch { state.settings.update { it.copy(chartIndikatoren = text) } }
    }

    // Candles need space (5.93): in ranges with minute candles, more than one candle per 5 dp of width is merged into
    // wider candles, otherwise only hairline strokes remain. Daily candles stay, so that long
    // indicators like the 200-day average are correct. The line still shows every price.
    var chartBreitePx by remember { mutableStateOf(0) }
    val chartBreiteDp = with(LocalDensity.current) { chartBreitePx.toDp().value }.takeIf { it > 0f } ?: 360f
    val kerzenMax = ((chartBreiteDp - 60f) / 5f).toInt().coerceAtLeast(40)
    // [0.81] The current price is appended as the last point also for 5 days and one month as on the security page, only while the market is open
    val platzOffen = state.marketOpen(platz, null)
    val kerzen = remember(reihe, platzKurs, art, kerzenMax, range, eigen, platzOffen) {
        val roh = reihe?.let { r -> if (range.intraday && !eigen) LivePunkt.flushSentence(r, platzKurs, System.currentTimeMillis(), offen = platzOffen, mehrtaegig = range != Range.D1) else r.candles }.orEmpty()
        if (art == "linie" || !range.intraday || eigen) roh else bundleCandles(roh, kerzenMax)
    }
    // The current price is only appended at the end: the crosshair stays as long as it hits a candle
    LaunchedEffect(art, kerzenMax) { scrub = null }
    LaunchedEffect(kerzen.size) { if ((scrub ?: -1) >= kerzen.size) scrub = null }
    val anzeige = remember(kerzen, art) { if (art == "heikin") Indikatoren.heikinAshi(kerzen) else kerzen }
    val tagVon = remember { { t: Long -> java.time.Instant.ofEpochMilli(t).atZone(MarketHours.zone).toLocalDate().toEpochDay() } }
    // Own trades as marks, cost basis, orders, alerts and KO thresholds as lines (since 5.91); the lines only at the
    // home venue of the security, other venues have other prices
    val eigene = remember(account, symbol, fxKurse) { EigeneMarken.forItem(account, symbol, fxKurse, tagVon) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val eigeneLinien = if (!markenAn || platz != symbol) emptyList() else eigene.linien.map { l ->
        val farbe = when (l.art) {
            EigeneMarken.LinienArt.EINSTAND -> grau
            EigeneMarken.LinienArt.LIMIT -> Kategorie.colorFor(2)
            EigeneMarken.LinienArt.ALARM -> signal.warn
            EigeneMarken.LinienArt.STOPP, EigeneMarken.LinienArt.KO -> signal.down
        }
        KursLinie(l.preis, (if (l.ziel) app.tryfolio.i18n.Runde8aTexte.t("ch.ziel") else S.kcLine(l.art.name)) + " " + priceWithSymbol(l.preis), farbe, S.kcLine(l.art.name))
    }
    val eigeneMarken = if (!markenAn) emptyList() else eigene.marken.map { m ->
        when (m.art) {
            EigeneMarken.Art.KAUF -> KursMarke(m.t, signal.up, 1, m.kurs)
            EigeneMarken.Art.VERKAUF -> KursMarke(m.t, signal.down, -1, m.kurs)
            EigeneMarken.Art.DIVIDENDE -> KursMarke(m.t, grau, 0)
        }
    }
    // Events in the chart (switch, off by default): without the switch nothing is loaded and nothing computed
    val ereignisListe = rememberChartEvents(state, symbol, quotes[symbol]?.nativeCurrency, ereignisseAn)
    val kerzenTage = remember(kerzen, ereignisseAn) { if (!ereignisseAn) LongArray(0) else LongArray(kerzen.size) { tagVon(kerzen[it].t) } }
    val ereignisIndex = remember(ereignisListe, kerzenTage, ereignisseAn) { if (!ereignisseAn) null else ChartEreignisse.groupByIndex(ereignisListe, kerzenTage) }
    // Jump explainer: days with an unusual move and the trigger from the events of the same day plus minus one trading day
    val anlaesse = remember(ereignisListe, kerzenTage, kerzen, ereignisseAn) {
        if (!ereignisseAn || kerzen.size < 2) emptyMap() else ChartEreignisse.jumpTriggers(kerzenTage, DoubleArray(kerzen.size) { kerzen[it].close }, ereignisListe)
    }
    var ereignisBlatt by remember { mutableStateOf<EreignisAuswahl?>(null) }
    val ergebnisse = remember(kerzen, aktiv) { aktiv.associateWith { ChartIndikatoren.calculateIt(it, kerzen, tagVon) } }
    // Golden and death cross as a diamond on the price as soon as both averages are shown
    val kreuzMarken = remember(kerzen, ergebnisse) {
        val a = ergebnisse[ChartIndikatoren.Indikator.SMA50]?.linien?.firstOrNull()?.werte
        val b = ergebnisse[ChartIndikatoren.Indikator.SMA200]?.linien?.firstOrNull()?.werte
        if (a == null || b == null) emptyList() else Indikatoren.allCrossings(a, b).mapNotNull { (i, auf) ->
            kerzen.getOrNull(i)?.let { KursMarke(it.t, if (auf) signal.up else signal.down, KursMarke.KREUZ) }
        }
    }
    // Frame around the candles of the pattern from the jump, only at the home venue of the security
    val musterRahmen = if (sprung == null || platz != symbol) null else MusterRahmen(S.kzName(sprung.name), sprung.vonTag, sprung.bisTag)
    val vergleichAn = vergleich.isNotEmpty()
    val prozent = remember(kerzen, vergleichsReihen, vergleichText) {
        if (!vergleichAn || kerzen.isEmpty()) null else {
            val basis = kerzen.first().close
            listOf(kerzen.map { if (basis > 0) (it.close / basis - 1) * 100 else null }) + vergleich.map { s -> percentAligned(kerzen, vergleichsReihen[s]) }
        }
    }

    // Load earnings data only if the line is on or the indicator sheet is open
    val gewinnBraucht = gewinnModus != null || blatt == "indikatoren"
    var gewinnDaten by remember(symbol) { mutableStateOf<Gewinnlinie.Daten?>(null) }
    LaunchedEffect(symbol, gewinnBraucht, settings.secKontakt) {
        if (gewinnBraucht && gewinnDaten == null) {
            gewinnDaten = runCatching { loadEarningsLineData(state, symbol, settings.secKontakt) }.getOrNull() ?: Gewinnlinie.emptyOne(Gewinnlinie.Grund.KEINE_DATEN)
        }
    }
    // The line applies at the home venue in euros like the candles, in the comparison (percent axis) it is dropped
    val gewinn = remember(gewinnDaten, gewinnModus, kerzen, platz, vergleichAn) {
        val d = gewinnDaten
        if (d == null || gewinnModus == null || platz != symbol || vergleichAn) null else Gewinnlinie.lineFor(d, gewinnModus, kerzen.map { it.t })
    }

    val liste = rememberScrollState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .sheetDismiss(dismiss) { liste.value == 0 && ChartVergleich.canPageClose(werkzeug != Werkzeug.KEINES, linienStart != null || ewPunkte.isNotEmpty(), notizOrt != null) }
            .verticalScroll(liste),
    ) {
        var bildOffen by remember { mutableStateOf(false) }
        ScreenHeader(name, listOfNotNull(S.chartProfi, platzName.ifBlank { null }).joinToString("  "), onBack, trailing = {
            // Chart as an image: visible chart with indicators and drawings, preview before saving
            ImageExportButton(app.tryfolio.i18n.BildVorschauTexte.t("chart.knopf"), aktiv = kerzen.size >= 2) { bildOffen = true }
        })
        if (bildOffen) ImageExportDialog(
            schluessel = null, onZu = { bildOffen = false }, onFehler = { state.showToast(S.exportFailed) },
            createExport = {
                // The source that delivered the history: remembered level of the chain, otherwise that of the price (see security page)
                val quelle = app.tryfolio.engine.Runde9bLogik.chartSourceLabel(
                    app.tryfolio.engine.Runde9bLogik.historySource(platz, range.intraday && !eigen),
                    quotes[platz]?.exchange, platz, app.tryfolio.market.EigeneKurse.hasEntry(platz), app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE,
                )
                chartExportPage(name, platz, if (eigen) dateRangeText(eigenVon, eigenBis) else S.rangeCaption(range), anzeige, art == "linie", ergebnisse, zeichnungen, range.intraday && !eigen, quelle)
            },
        )

        // Price at the crosshair or the latest: open, high, low, close and change in the range
        val gezeigt = scrub?.let { anzeige.getOrNull(it) } ?: anzeige.lastOrNull()
        // Day view at the home venue: change from the previous close as on the security page, otherwise from the first candle
        val vortag = if (range == Range.D1 && !eigen && platz == symbol) quotes[symbol]?.prevClose?.takeIf { it > 0 } else null
        val erste = vortag ?: kerzen.firstOrNull()?.close ?: 0.0
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (gezeigt != null) {
                val roh = scrub?.let { kerzen.getOrNull(it) } ?: kerzen.last()
                // Without a crosshair the same price as on the security page is at the top (latest price of the venue, also after the
                // close or from the German secondary listing); the last daily candle is the close of the home venue and may differ
                val kopfKurs = if (scrub == null && !eigen) KopfKurs.chooseValue(platzKurs, roh.t, roh.close) else null
                val kopfPreis = kopfKurs?.preis ?: roh.close
                val kopfZeit = if (kopfKurs != null && !range.intraday) kopfKurs.zeit else roh.t
                Column(Modifier.weight(1f)) {
                    Text(Fmt.priceEuro(kopfPreis), style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false)
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (erste > 0) Text(
                        Fmt.signedPct((kopfPreis / erste - 1) * 100), style = MaterialTheme.typography.titleSmall,
                        color = if (kopfPreis >= erste) signal.up else signal.down,
                    )
                    Text(
                        if (eigen && scrub == null) dateRangeText(eigenVon, eigenBis) else if (range.intraday || eigen) Fmt.dateTime(kopfZeit) else Fmt.date(kopfZeit),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
            }
        }

        // Start, high, low, end in four equally wide columns, nothing wraps; in the comparison (percent lines) there is no candle.
        // When sliding over a day with a trigger, its line lies over this header area without taking space: the chart does not jump
        Box(Modifier.fillMaxWidth()) {
        if (gezeigt != null && prozent == null) {
            val roh = scrub?.let { kerzen.getOrNull(it) } ?: kerzen.last()
            // Without a crosshair the four values apply to the whole shown range (start, highest, lowest, end), like the
            // change above; otherwise next to -48 % the candle of the last day would be shown (round 8b, 967)
            val zeitraum = if (scrub == null) highLowFromCandles(kerzen) else null
            val ende = (if (scrub == null && !eigen) KopfKurs.chooseValue(platzKurs, roh.t, roh.close)?.preis else null) ?: roh.close
            val vier = if (zeitraum != null) listOf(erste.takeIf { it > 0 } ?: kerzen.first().open, maxOf(zeitraum.hoch, ende), minOf(zeitraum.tief, ende), ende)
                else listOf(roh.open, roh.high, roh.low, roh.close)
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                S.pcOhlc.zip(vier).forEach { (k, v) ->
                    Column(Modifier.weight(1f)) {
                        Text(k, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                        Text(priceWithSymbol(v), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
                    }
                }
            }
        }
        val anlassZeile = if (ereignisseAn) scrub?.let { anlaesse[it] }?.let { occasionText(it.second, 1) } else null
        if (anlassZeile != null) OccasionOverlay(anlassZeile, Modifier.matchParentSize())
        }
        // Own trades of the day and the lines with their names while sliding lie over the time range bar and take
        // no space: without a finger on the chart nothing is there, with a finger they cover the bar. The chart never jumps.
        val tagMarken = scrub?.takeIf { markenAn && kerzen.size >= 2 }?.let { i ->
            val luecke = kerzen[1].t - kerzen[0].t
            eigene.marken.filter { m -> m.t >= kerzen.first().t - luecke && m.t <= kerzen.last().t + luecke && nearestIndex(kerzen, m.t) == i }
        }.orEmpty()
        val linienNamen = if (scrub != null && eigeneLinien.isNotEmpty()) eigene.linien.zip(eigeneLinien).map { (l, kl) -> S.kcLine(l.art.name) to kl.farbe } else emptyList()

        Box(Modifier.fillMaxWidth().zIndex(1f)) {
            RangeSelector(
                ranges = Range.entries, selected = if (eigen) null else range,
                onSelect = { range = it; eigenVon = 0L; eigenBis = 0L },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                trailing = { PeriodButton(aktiv = eigen) { zeitraumWahl = true } },
            )
            if (tagMarken.isNotEmpty() || linienNamen.isNotEmpty()) {
                Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.background))
                // Height by content, with many rows it extends beyond the bar (lies over the chart), the bar itself sets the height
                Column(Modifier.matchParentSize().wrapContentHeight(Alignment.Top, unbounded = true).background(MaterialTheme.colorScheme.background).padding(vertical = 4.dp)) {
                    // Each trade on its own line, so that nothing wraps or gets truncated
                    tagMarken.forEach {
                        // Number and unit stay together, wrapping only between the words
                        Text(
                            S.kcMarker(it.art.name, Fmt.qty(it.stueck).replace(' ', '\u00A0'), Fmt.priceEuro(it.betrag).replace(' ', '\u00A0'), Fmt.priceEuro(it.kurs).replace(' ', '\u00A0')),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                    if (linienNamen.isNotEmpty()) LineNames(linienNamen)
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(340.dp).padding(start = 8.dp).onSizeChanged { chartBreitePx = it.width }, contentAlignment = Alignment.Center) {
            when {
                reihe == null -> CircularProgressIndicator()
                kerzen.size < 2 -> Text(S.chartKeineDaten, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> PriceArea(
                    kerzen = kerzen, anzeige = anzeige, art = art,
                    ueberlagerung = ergebnisse.filterKeys { it.ort == ChartIndikatoren.Ort.KURS }.values.flatMap { it.linien },
                    prozent = prozent, eigeneFarbe = signal.line,
                    zeichnungen = zeichnungen, prozentBasis = kerzen.firstOrNull()?.close ?: 0.0, entwurf = linienStart ?: ewPunkte.singleOrNull()?.let { it.t to it.p },
                    gewinnLinie = gewinn?.werte,
                    eigeneLinien = eigeneLinien, eigeneMarken = eigeneMarken + kreuzMarken, musterRahmen = musterRahmen,
                    ereignisse = ereignisIndex, sprungTage = anlaesse.keys,
                    onEreignisTipp = { idx -> ereignisBlatt = selectEvents(idx, kerzen.map { it.t }, ereignisIndex.orEmpty(), anlaesse) },
                    scrub = scrub, onScrub = { scrub = it },
                    onTipp = { t, pAchse ->
                        // In the comparison the axis is in percent: the tapped value is converted back to the price, drawings remain prices
                        val p = if (vergleichAn) ChartVergleich.priceFromPercent(pAchse, kerzen.firstOrNull()?.close ?: 0.0) else pAchse
                        when (werkzeug) {
                            Werkzeug.KEINES -> scrub = null
                            Werkzeug.LINIE, Werkzeug.FIBONACCI -> {
                                val start = linienStart
                                if (start == null) linienStart = t to p else {
                                    setDrawings(zeichnungen + Zeichnung(werkzeug.key, start.first, start.second, t, p))
                                    linienStart = null; werkzeug = Werkzeug.KEINES
                                }
                            }
                            Werkzeug.WAAGERECHT -> { setDrawings(zeichnungen + Zeichnung(ChartZeichnungen.WAAGERECHT, t, p)); werkzeug = Werkzeug.KEINES }
                            Werkzeug.NOTIZ -> notizOrt = t to p
                            Werkzeug.EMOJI -> { setDrawings(zeichnungen + Zeichnung(ChartZeichnungen.EMOJI, t, p, text = emoji)); werkzeug = Werkzeug.KEINES }
                            Werkzeug.ELLIOTT -> {
                                // The point snaps to the high or low of the candle, for the line and in the comparison to the close
                                val c = anzeige.getOrNull(nearestIndex(kerzen, t).coerceAtLeast(0))
                                if (c != null) {
                                    val kurs = ElliottWellen.snapPrice(c.high, c.low, c.close, p, art == "linie" || vergleichAn)
                                    setElliottPoints(ewPunkte + ZeichenPunkt(c.t, kurs))
                                }
                            }
                        }
                    },
                    onLang = { i -> endElliottMode(); setDrawings(zeichnungen.filterIndexed { k, _ -> k != i }) },
                    gewaehlt = gewaehlt?.takeIf { it in zeichnungen.indices }, onAuswahl = { gewaehlt = it },
                    zeichnen = werkzeug != Werkzeug.KEINES,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            reiheStand?.let {
                Text(dataStateText(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 20.dp))
            }
            // What to do next is shown at the chart (drawing is done by tapping, not by dragging), not below the buttons
            if (werkzeug != Werkzeug.KEINES && kerzen.size >= 2) Text(
                if (werkzeug == Werkzeug.ELLIOTT) ChartZusatzTexte.t(if (ewPunkte.size >= ElliottWellen.IMPULS_PUNKTE) "ew.punktOpt" else "ew.punkt", ElliottWellen.markOf(ewPunkte.size))
                else app.tryfolio.i18n.Runde10aTexte.t(
                    when {
                        werkzeug == Werkzeug.LINIE || werkzeug == Werkzeug.FIBONACCI -> if (linienStart == null) "zeichnen.zwei" else "zeichnen.zweiter"
                        else -> "zeichnen.eins"
                    },
                ),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp) // above the date axis
                    .clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)).padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        // Legend of the lines on the price chart: each enabled overlay with its color (Ichimoku with its four lines individually)
        if (kerzen.size >= 2) {
            val ueber = ChartIndikatoren.Indikator.entries.filter { it.ort == ChartIndikatoren.Ort.KURS && it in aktiv }.flatMap { i ->
                val e = ergebnisse[i] ?: return@flatMap emptyList<Pair<String, Color>>()
                val teile = app.tryfolio.engine.Runde10a.priceRowNames(i.key)
                if (teile != null) teile.mapNotNull { (k, t) -> e.linien.getOrNull(k)?.let { app.tryfolio.i18n.Runde10aTexte.t(t) to indicatorLineColor(it.farbe, signal) } }
                else e.linien.firstOrNull()?.let { listOf(S.chartIndicatorName(i.key) to indicatorLineColor(it.farbe, signal)) }.orEmpty()
            }
            // Earnings line with the P/E it uses
            val gewinnName = gewinn?.let { g ->
                ChartZusatzTexte.t(if (gewinnModus == Gewinnlinie.Modus.MEDIAN) "gl.legendeMedian" else "gl.legende", Fmt.num(g.kgv, if (g.kgv % 1.0 == 0.0) 0 else 1)) to indicatorLineColor(GEWINN_FARBE, signal)
            }
            val alleUeber = ueber + listOfNotNull(gewinnName)
            if (alleUeber.isNotEmpty()) Box(Modifier.padding(top = 4.dp)) { LineNames(alleUeber) }
        }
        if (prozent == null && ChartIndikatoren.Indikator.TREND in aktiv) TrendRow(kerzen)
        // Violations of the wave count: the selected one, otherwise the one being counted, otherwise the last
        ElliottRuleText(
            listOfNotNull(gewaehlt?.let { zeichnungen.getOrNull(it) }, ewIndex?.let { zeichnungen.getOrNull(it) }, zeichnungen.lastOrNull { it.art == ChartZeichnungen.ELLIOTT })
                .firstOrNull { it.art == ChartZeichnungen.ELLIOTT },
        )

        // Comparison: legend with the change of each security
        if (prozent != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
                (listOf(platz) + vergleich).forEachIndexed { i, s ->
                    val farbe = if (i == 0) signal.line else VERGLEICH_FARBEN[(i - 1) % VERGLEICH_FARBEN.size]
                    val letzter = prozent.getOrNull(i)?.lastOrNull { it != null }
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(farbe))
                        Spacer(Modifier.width(8.dp))
                        NameText(abbreviatedName(s, quotes[s]?.name.orEmpty()), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(letzter?.let { Fmt.signedPct(it) } ?: "–", style = MaterialTheme.typography.bodyMedium)
                        if (i > 0) Box(
                            Modifier.padding(start = 4.dp).size(32.dp).clip(CircleShape).clickable { setComparisons(vergleich - s) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val grau = MaterialTheme.colorScheme.onSurfaceVariant
                            Canvas(Modifier.size(12.dp)) {
                                val st = 1.8.dp.toPx()
                                drawLine(grau, Offset(0f, 0f), Offset(this.size.width, this.size.height), st, androidx.compose.ui.graphics.StrokeCap.Round)
                                drawLine(grau, Offset(this.size.width, 0f), Offset(0f, this.size.height), st, androidx.compose.ui.graphics.StrokeCap.Round)
                            }
                        }
                    }
                }
            }
        }

        if (kerzen.size >= 2) {
            ChartIndikatoren.Indikator.entries.filter { it.ort == ChartIndikatoren.Ort.UNTEN && it in aktiv }.forEach { i ->
                val e = ergebnisse[i] ?: return@forEach
                IndicatorSubPanel(S.chartIndicatorName(i.key), i.key, e, kerzen, scrub, Modifier.fillMaxWidth().height(114.dp).padding(start = 8.dp, top = 10.dp))
            }
        }

        // The buttons in three labeled groups: display, show, draw (5.92)
        IntermediateHeading(S.pcDarstellung, Modifier.padding(top = 6.dp))
        ChipFlow {
            // In the comparison the chart shows lines (percent since start): the Linie (line) pill is selected, the others explain it
            listOf("kerzen", "linie", "heikin").forEach { a ->
                FilterPill(S.chartArt(a), active = (if (vergleichAn) "linie" else art) == a) {
                    if (vergleichAn) { if (a != "linie") state.showToast(Runde7bTexte.t("b.chart.vergleichLinie")) }
                    else { kerzenSprung = false; scope.launch { state.settings.update { it.copy(chartArtWahl = a) } } }
                }
            }
        }
        IntermediateHeading(S.pcEinblenden)
        ChipFlow {
            FilterPill(S.indButton, trailing = aktiv.size.takeIf { it > 0 }?.toString(), chevron = true) { blatt = "indikatoren" }
            FilterPill(S.venue, trailing = platzName.ifBlank { null }, chevron = true) { blatt = "platz" }
            FilterPill(S.chartVergleich, trailing = vergleich.size.takeIf { it > 0 }?.let { (it + 1).toString() }, chevron = true) { blatt = "vergleich" }
            // Turn own purchases, sales, cost basis and orders on and off
            if (eigene.marken.isNotEmpty() || eigene.linien.isNotEmpty()) FilterPill(app.tryfolio.i18n.Runde10aTexte.t("ch.eigene"), active = markenAn) { state.chartEigeneMarken.value = !markenAn }
            // Events in the chart: quarterly figures, 8-K, insiders, 13D/13G, analysts, dividend and split as markers (state stored)
            FilterPill(ChartEreignisTexte.t("pille"), active = ereignisseAn) { scope.launch { state.settings.update { it.copy(chartEreignisse = !ereignisseAn) } } }
        }

        run {
            IntermediateHeading(S.pcZeichnen)
            DrawingToolbar(
                aktiv = werkzeug.key,
                hatZeichnungen = zeichnungen.isNotEmpty(),
                hatAuswahl = gewaehlt?.let { it in zeichnungen.indices } == true,
                onWerkzeug = { key ->
                    // A selected, unfinished count resumes the tool, otherwise a new one starts
                    val fortsetzen = gewaehlt?.takeIf { key == ChartZeichnungen.ELLIOTT && werkzeug != Werkzeug.ELLIOTT }
                        ?.let { i -> zeichnungen.getOrNull(i)?.takeIf { it.art == ChartZeichnungen.ELLIOTT && ElliottWellen.pointsOf(it).size < ElliottWellen.PUNKTE_MAX }?.let { i to it } }
                    gewaehlt = null
                    if (key == ChartZeichnungen.EMOJI) blatt = "emoji" else {
                        val w = Werkzeug.entries.first { it.key == key }
                        werkzeug = if (werkzeug == w) Werkzeug.KEINES else w; linienStart = null
                        ewPunkte = if (werkzeug == Werkzeug.ELLIOTT && fortsetzen != null) ElliottWellen.pointsOf(fortsetzen.second) else emptyList()
                        ewIndex = if (werkzeug == Werkzeug.ELLIOTT) fortsetzen?.first else null
                    }
                },
                onZurueck = {
                    val letzte = zeichnungen.lastOrNull()
                    val idx = ewIndex
                    if (werkzeug == Werkzeug.ELLIOTT && ewPunkte.isNotEmpty()) {
                        // In the middle of the count, undo takes back the last point
                        val rest = ewPunkte.dropLast(1)
                        ewPunkte = rest
                        if (idx != null && idx in zeichnungen.indices) {
                            if (rest.size >= 2) setDrawings(zeichnungen.toMutableList().also { it[idx] = ElliottWellen.buildFrom(rest) })
                            else { ewIndex = null; setDrawings(zeichnungen.filterIndexed { k, _ -> k != idx }) }
                        }
                    } else if (letzte != null && letzte.art == ChartZeichnungen.ELLIOTT) {
                        setDrawings(zeichnungen.dropLast(1) + listOfNotNull(ElliottWellen.withoutLastPoint(letzte)))
                    } else setDrawings(zeichnungen.dropLast(1))
                },
                onAuswahlLoeschen = { gewaehlt?.let { i -> endElliottMode(); setDrawings(zeichnungen.filterIndexed { k, _ -> k != i }) } },
                onAlleLoeschen = { allesLoeschen = true },
            )
            if (werkzeug == Werkzeug.ELLIOTT || zeichnungen.any { it.art == ChartZeichnungen.ELLIOTT }) ElliottNote()
        }
        Spacer(Modifier.height(40.dp))
    }

    ereignisBlatt?.let { EventSheet(it) { ereignisBlatt = null } }
    if (zeitraumWahl) DateRangeDialog(eigenVon, eigenBis, onDismiss = { zeitraumWahl = false }) { von, bis ->
        eigenVon = minOf(von, bis); eigenBis = maxOf(von, bis); zeitraumWahl = false
    }
    notizOrt?.let { (t, p) ->
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { notizOrt = null },
            title = { Text(S.notiz) },
            text = {
                val fokus = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) { fokus.requestFocus() }
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(80) }, singleLine = true,
                    placeholder = { Text(Runde7Texte.t("nt.hinweis")) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), shape = RoundedCornerShape(Radius.field),
                    modifier = Modifier.focusRequester(fokus),
                )
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    setDrawings(zeichnungen + Zeichnung(ChartZeichnungen.NOTIZ, t, p, text = text.trim()))
                    notizOrt = null; werkzeug = Werkzeug.KEINES
                }) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { notizOrt = null }) { Text(S.cancel) } },
        )
    }
    if (allesLoeschen) AlertDialog(
        onDismissRequest = { allesLoeschen = false },
        text = { Text(S.chartDeleteAll(name)) },
        confirmButton = { TextButton(onClick = { endElliottMode(); setDrawings(emptyList()); allesLoeschen = false }) { Text(S.delete) } },
        dismissButton = { TextButton(onClick = { allesLoeschen = false }) { Text(S.cancel) } },
    )
    if (blatt.isNotEmpty()) ModalBottomSheet(
        onDismissRequest = { blatt = "" },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        when (blatt) {
            "indikatoren" -> IndicatorPicker(aktiv, ::flipIndicator) { EarningsLineRow(gewinnModus, gewinnDaten, ::setEarningsMode) }
            "platz" -> TradingVenuePicker(state, symbol, platz) { p -> platz = p.symbol; platzName = if (p.symbol == symbol) "" else p.boerse; blatt = "" }
            "vergleich" -> ComparisonChoice(state, listOf(platz) + vergleich) { s ->
                if (s !in vergleich && s != platz) {
                    if (vergleich.size + 1 >= VERGLEICH_MAX) state.showToast(S.chartVergleichVoll) else setComparisons(vergleich + s)
                }
                blatt = ""
            }
            else -> EmojiPicker { e -> emoji = e; werkzeug = Werkzeug.EMOJI; linienStart = null; ewPunkte = emptyList(); ewIndex = null; blatt = "" }
        }
    }
}

// Values of another series placed on the times of kerzen, in percent since its first value in the range.
// Names of own lines with color dot; each name moves as a whole into the next line.
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun LineNames(namen: List<Pair<String, Color>>) {
    androidx.compose.foundation.layout.FlowRow(
        Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        namen.forEach { (n, f) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(f))
                Spacer(Modifier.width(6.dp))
                Text(n, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
        }
    }
}

private fun percentAligned(kerzen: List<Candle>, andere: Series?): List<Double?> {
    val k = andere?.candles.orEmpty()
    if (k.isEmpty()) return kerzen.map { null }
    val nachZeit = TreeMap<Long, Double>().apply { k.forEach { put(it.t, it.close) } }
    val werte = kerzen.map { c -> nachZeit.floorEntry(c.t)?.value }
    val basis = werte.firstOrNull { it != null && it > 0 } ?: return kerzen.map { null }
    return werte.map { v -> v?.let { (it / basis - 1) * 100 } }
}

// Price for the axis and the header: more digits for small prices.
// The candles are in euros (app prices), the display in the selected currency: axis, lines and crosshair show the same number as the header.
private fun amfPriceText(v: Double): String {
    val a = Fmt.displayOf(v)
    return Fmt.num(a, when { abs(a) >= 1000 -> 0; abs(a) >= 1 -> 2; else -> 4 })
}

// Price with the symbol of the display currency (cost basis line, horizontal line, Fibonacci levels, start to end in the header)
private fun priceWithSymbol(v: Double): String = Fmt.displayOf(v).let { a -> if (abs(a) >= 1000) Fmt.moneyIn(a, Fmt.symbol, 0) else Fmt.price(v) }

// Round step size for about anzahl grid lines between lo and hi.
private fun stepThrough(lo: Double, hi: Double, anzahl: Int = 4): Double {
    val roh = (hi - lo) / anzahl
    if (!(roh > 0)) return 1.0
    val zehner = 10.0.pow(floor(log10(roh)))
    val f = roh / zehner
    return zehner * when { f < 1.5 -> 1.0; f < 2.25 -> 2.0; f < 3.5 -> 2.5; f < 7.5 -> 5.0; else -> 10.0 }
}

// Every g consecutive candles become one: open of the first, close of the last, high and low of all, volume
// summed, time of the first. g such that at most max candles remain.
internal fun bundleCandles(kerzen: List<Candle>, max: Int): List<Candle> {
    if (max < 1 || kerzen.size <= max) return kerzen
    val g = (kerzen.size + max - 1) / max
    return kerzen.chunked(g) { b ->
        Candle(b.first().t, b.first().open, b.maxOf { it.high }, b.minOf { it.low }, b.last().close, b.sumOf { it.volume })
    }
}

// Candles at equal spacing, gaps like night and weekend are dropped, the time in between glides.
private class Achse(val kerzen: List<Candle>, val breite: Float) {
    val n = kerzen.size
    val schritt = if (n > 0) breite / n else breite
    fun x(i: Int): Float = (i + 0.5f) * schritt
    fun index(x: Float): Int = (x / schritt).toInt().coerceIn(0, (n - 1).coerceAtLeast(0))
    fun xAtTime(t: Long): Float = if (n == 0) 0f else ((ZeichenGeometrie.position(n, { kerzen[it].t }, t) + 0.5) * schritt).toFloat()
}

private class Skala(val lo: Double, val hi: Double, val oben: Float, val hoehe: Float) {
    fun y(v: Double): Float = oben + ((hi - v) / (hi - lo)).toFloat() * hoehe
    fun valueFor(y: Float): Double = hi - (y - oben) / hoehe * (hi - lo)
}

// Range of all values with some room at the top and bottom.
private fun spreadOf(werte: Sequence<Double>, luft: Double = 0.06): Pair<Double, Double> {
    var lo = Double.MAX_VALUE
    var hi = -Double.MAX_VALUE
    for (v in werte) if (v.isFinite()) { if (v < lo) lo = v; if (v > hi) hi = v }
    if (lo > hi) return 0.0 to 1.0
    if (hi - lo < 1e-9) { val m = abs(hi).coerceAtLeast(1.0) * 0.01; return lo - m to hi + m }
    val d = (hi - lo) * luft
    return lo - d to hi + d
}

private fun DrawScope.lineFor(werte: List<Double?>, achse: Achse, skala: Skala, farbe: Color, breite: Float) {
    val pfad = Path()
    var offen = false
    werte.forEachIndexed { i, v ->
        if (v == null || !v.isFinite()) { offen = false; return@forEachIndexed }
        val x = achse.x(i); val y = skala.y(v)
        if (offen) pfad.lineTo(x, y) else { pfad.moveTo(x, y); offen = true }
    }
    drawPath(pfad, farbe, style = Stroke(width = breite))
}

// Grid lines with axis numbers on the right. A number gives way if a mark (ausweichY, height ausweichH) touches its
// line, and stays within the total width.
private fun DrawScope.guideLines(skala: Skala, breite: Float, messer: TextMeasurer, farbe: Color, ausweichY: List<Float>, ausweichH: Float, text: (Double) -> String) {
    val st = stepThrough(skala.lo, skala.hi)
    var v = kotlin.math.ceil(skala.lo / st) * st
    val stil = TextStyle(fontSize = 10.sp)
    val werte = ArrayList<Double>()
    while (v <= skala.hi) { werte += v; v += st }
    val texte = werte.map { messer.measure(text(it), stil) }
    val hoehe = texte.maxOfOrNull { it.size.height }?.toFloat() ?: 0f
    val sichtbar = ChartLayout.visibleAxisLabels(werte.map { skala.y(it) }, hoehe, ausweichY, ausweichH)
    werte.forEachIndexed { k, wert ->
        val y = skala.y(wert)
        drawLine(farbe.copy(alpha = 0.18f), Offset(0f, y), Offset(breite, y), strokeWidth = 1f)
        if (!sichtbar[k]) return@forEachIndexed
        val t = texte[k]
        drawText(t, color = farbe, topLeft = Offset(ChartLayout.axisTextX(breite, size.width, t.size.width.toFloat(), 4 * density, 2 * density), y - t.size.height / 2f))
    }
}

// Mark in the axis column level with a horizontal line: value (and name, if it fits beside it) on a surface color.
// pfeil: 1 = line is above the scale, -1 = below, 0 = in view.
private class AchsenMarke(val y: Float, val wert: String, val name: String, val farbe: Color, val pfeil: Int)

@Composable
internal fun PriceArea(
    kerzen: List<Candle>,
    anzeige: List<Candle>,
    art: String,
    ueberlagerung: List<ChartIndikatoren.Linie>,
    prozent: List<List<Double?>>?,
    eigeneFarbe: Color,
    zeichnungen: List<Zeichnung>,
    entwurf: Pair<Long, Double>?,
    eigeneLinien: List<KursLinie>,
    eigeneMarken: List<KursMarke>,
    musterRahmen: MusterRahmen?,
    scrub: Int?,
    onScrub: (Int?) -> Unit,
    onTipp: (Long, Double) -> Unit,
    onLang: (Int) -> Unit,
    gewaehlt: Int?,
    onAuswahl: (Int?) -> Unit,
    zeichnen: Boolean,
    modifier: Modifier,
    prozentBasis: Double = 0.0,
    gewinnLinie: List<Double?>? = null,
    // Events per candle index; null = switch off (no track, everything as before). sprungTage: candles with a trigger (tap opens the sheet)
    ereignisse: Map<Int, List<ChartEreignisse.Ereignis>>? = null,
    sprungTage: Set<Int> = emptySet(),
    onEreignisTipp: (List<Int>) -> Unit = {},
) {
    val signal = LocalSignal.current
    val messer = rememberTextMeasurer()
    val achsenFarbe = MaterialTheme.colorScheme.onSurfaceVariant
    val notizGrund = MaterialTheme.colorScheme.surfaceContainerHighest
    val notizSchrift = MaterialTheme.colorScheme.onSurface
    val flaechenFarbe = MaterialTheme.colorScheme.background
    val dichte = LocalDensity.current
    val tipp by rememberUpdatedState(onTipp)
    val lang by rememberUpdatedState(onLang)
    val auswahl by rememberUpdatedState(onAuswahl)
    val wisch by rememberUpdatedState(onScrub)
    // In the comparison the axis is in percent since start: the drawings (price in euros) are converted to the same axis and remain visible
    val zz = remember(zeichnungen, prozent != null, prozentBasis) { ChartVergleich.drawingsToPercent(zeichnungen, if (prozent != null) prozentBasis else 0.0) }
    val aktuelleZeichnungen by rememberUpdatedState(zz)
    BoxWithConstraints(modifier) {
        val rechts = with(dichte) { ACHSENSPALTE.toPx() }
        val unten = with(dichte) { 18.dp.toPx() }
        val breite = (constraints.maxWidth - rechts).coerceAtLeast(1f)
        // Event track: own row between chart and date axis, so that no marker lies on the price
        val spur = if (ereignisse != null) with(dichte) { 14.dp.toPx() } else 0f
        val hoehe = (constraints.maxHeight - unten - spur).coerceAtLeast(1f)
        val achse = remember(kerzen, breite) { Achse(kerzen, breite) }
        val minAbstand = with(dichte) { 16.dp.toPx() }
        // Symbols of the track: close days merge into one symbol over long ranges
        val gruppen = remember(ereignisse, achse) { if (ereignisse == null) emptyList() else ChartEreignisse.bundle(ereignisse, achse::x, minAbstand) }
        val gruppenJetzt by rememberUpdatedState(gruppen)
        val sprungJetzt by rememberUpdatedState(sprungTage)
        val ereignisTipp by rememberUpdatedState(onEreignisTipp)
        val skala = remember(anzeige, ueberlagerung, prozent, zeichnungen, art, hoehe, eigeneLinien, gewinnLinie) {
            val werte = if (prozent != null) prozent.asSequence().flatten().filterNotNull()
            else (if (art == "linie") anzeige.asSequence().map { it.close } else anzeige.asSequence().flatMap { sequenceOf(it.high, it.low) }) +
                ueberlagerung.asSequence().flatMap { it.werte.asSequence() }.filterNotNull()
            val (lo, hi) = spreadOf(werte)
            // Own lines up to one price range outside pull the scale along, further ones are shown as a note at the edge
            val weite = hi - lo
            // The earnings line pulls the scale along only while it is not far from the price (otherwise the candles become flat)
            val nah = if (prozent != null) emptyList() else eigeneLinien.map { it.preis }.filter { it >= lo - weite && it <= hi + weite } +
                gewinnLinie.orEmpty().filterNotNull().filter { it >= lo - weite && it <= hi + weite }
            val (lo2, hi2) = if (nah.isEmpty()) lo to hi else spreadOf(sequenceOf(lo, hi) + nah.asSequence(), 0.03)
            Skala(lo2, hi2, 0f, hoehe)
        }
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(achse, skala, zeichnen) {
                    detectTapGestures(
                        onTap = { p ->
                            // Events: a tap on a symbol of the track or on a day with a trigger opens the sheet
                            val treffer = if (zeichnen || ereignisse == null || p.x > breite) null
                                else if (p.y > hoehe - 6 * density && p.y <= hoehe + spur + 8 * density)
                                    gruppenJetzt.minByOrNull { abs(it.x - p.x) }?.takeIf { abs(it.x - p.x) <= 20 * density }?.indizes
                                else if (p.y <= hoehe) achse.index(p.x).takeIf { it in sprungJetzt && abs(achse.x(it) - p.x) <= 14 * density }?.let { listOf(it) }
                                else null
                            if (treffer != null) { ereignisTipp(treffer); return@detectTapGestures }
                            if (p.x <= breite && p.y <= hoehe) {
                                // Without a tool a tap on a drawing selects it, otherwise nothing new
                                if (!zeichnen) auswahl(ZeichenGeometrie.matchFor(aktuelleZeichnungen, achse::xAtTime, skala::y, p.x, p.y, 22 * density).takeIf { it >= 0 })
                                tipp(kerzen[achse.index(p.x)].t, skala.valueFor(p.y))
                            }
                        },
                        onLongPress = { p ->
                            // Remove the nearest drawing within 28 dp
                            val beste = ZeichenGeometrie.matchFor(aktuelleZeichnungen, achse::xAtTime, skala::y, p.x, p.y, 28 * density)
                            if (beste >= 0) lang(beste)
                        },
                    )
                }
                .pointerInput(achse, zeichnen) {
                    if (zeichnen) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { wisch(achse.index(it.x)) },
                        onDragEnd = { wisch(null) },
                        onDragCancel = { wisch(null) },
                    ) { change, _ -> wisch(achse.index(change.position.x)) }
                },
        ) {
            val gelb = LINIEN_GRUND[0]
            val markenStil = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            val markenListe = ArrayList<AchsenMarke>()
            // Labels of lines and levels: price with the display currency symbol, in the comparison percent since start
            val wertText: (Double) -> String = { v -> if (prozent != null) Fmt.signedPct(v, 1) else priceWithSymbol(v) }
            if (prozent == null) {
                eigeneLinien.forEach { l ->
                    val pfeil = if (l.preis > skala.hi) 1 else if (l.preis < skala.lo) -1 else 0
                    markenListe += AchsenMarke(skala.y(l.preis).coerceIn(0f, hoehe), priceWithSymbol(l.preis), l.name, l.farbe, pfeil)
                }
            }
            zz.filter { it.art == ChartZeichnungen.WAAGERECHT }.forEach { z ->
                markenListe += AchsenMarke(skala.y(z.p1).coerceIn(0f, hoehe), wertText(z.p1), "", gelb, 0)
            }
            val markenTexte = markenListe.map { messer.measure(it.wert, markenStil) }
            val markenH = (markenTexte.maxOfOrNull { it.size.height } ?: 0) + 4 * density
            val markenY = ChartLayout.labelCenters(markenListe.map { it.y }, markenH, hoehe)
            guideLines(skala, breite, messer, achsenFarbe, markenY, markenH) { v -> if (prozent != null) Fmt.signedPct(v, if (abs(skala.hi - skala.lo) < 10) 1 else 0) else amfPriceText(v) }
            // Drawings (converted to the percent axis in the comparison); in the comparison Fibonacci levels and marks carry percent values
            fun paintDrawings() {
                    zz.forEach { z ->
                        when (z.art) {
                            ChartZeichnungen.LINIE -> {
                                val a = Offset(achse.xAtTime(z.t1), skala.y(z.p1)); val b = Offset(achse.xAtTime(z.t2), skala.y(z.p2))
                                drawLine(gelb, a, b, strokeWidth = 2f * density)
                                drawCircle(gelb, 3f * density, a); drawCircle(gelb, 3f * density, b)
                            }
                            ChartZeichnungen.WAAGERECHT -> {
                                val y = skala.y(z.p1)
                                drawLine(gelb, Offset(0f, y), Offset(breite, y), strokeWidth = 1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                            }
                            ChartZeichnungen.NOTIZ -> {
                                val p = Offset(achse.xAtTime(z.t1), skala.y(z.p1))
                                val t = messer.measure(z.text, TextStyle(fontSize = 11.sp), maxLines = 2, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (160 * density).toInt()))
                                val pad = 5 * density
                                val links = (p.x - t.size.width / 2f - pad).coerceIn(0f, (breite - t.size.width - 2 * pad).coerceAtLeast(0f))
                                val oben = (p.y - t.size.height - 2 * pad - 6 * density).coerceAtLeast(0f)
                                drawLine(gelb, p, Offset(p.x, oben + t.size.height + 2 * pad), strokeWidth = 1f * density)
                                drawCircle(gelb, 3f * density, p)
                                drawRoundRect(notizGrund, Offset(links, oben), Size(t.size.width + 2 * pad, t.size.height + 2 * pad), CornerRadius(6 * density))
                                drawText(t, color = notizSchrift, topLeft = Offset(links + pad, oben + pad))
                            }
                            ChartZeichnungen.FIBONACCI -> drawFibonacci(
                                z, achse.xAtTime(z.t1), achse.xAtTime(z.t2), skala::y, breite, hoehe, LINIEN_GRUND[3], flaechenFarbe, messer, wertText,
                            )
                            ChartZeichnungen.ELLIOTT -> drawElliott(
                                z, achse::xAtTime, skala::y, breite, hoehe, LINIEN_GRUND[2], flaechenFarbe, messer, wertText,
                            )
                            else -> {
                                val id = markerFrom(z.text)
                                drawMarker(id, Offset(achse.xAtTime(z.t1), skala.y(z.p1)), 9f * density, markerColor(id, signal, gelb))
                            }
                        }
                    }
                    gewaehlt?.let { zz.getOrNull(it) }?.let { highlightDrawing(it, achse::xAtTime, skala::y, breite, gelb) }
                    entwurf?.let { (t, p) -> drawCircle(gelb, 4f * density, Offset(achse.xAtTime(t), skala.y(if (prozent != null && prozentBasis > 0) (p / prozentBasis - 1) * 100 else p))) }
            }
            clipRect(0f, 0f, breite, hoehe) {
                if (prozent != null) {
                    if (skala.lo < 0 && skala.hi > 0) drawLine(achsenFarbe.copy(alpha = 0.5f), Offset(0f, skala.y(0.0)), Offset(breite, skala.y(0.0)), 1.5f)
                    prozent.forEachIndexed { i, werte ->
                        lineFor(werte, achse, skala, if (i == 0) eigeneFarbe else VERGLEICH_FARBEN[(i - 1) % VERGLEICH_FARBEN.size], (if (i == 0) 2.5f else 2f) * density)
                    }
                    paintDrawings()
                } else {
                    if (art == "linie") lineFor(anzeige.map { it.close }, achse, skala, eigeneFarbe, 2.5f * density)
                    else {
                        anzeige.forEachIndexed { i, c ->
                            val farbe = if (c.close >= c.open) signal.up else signal.down
                            val sp = ChartLayout.columnOf(achse.x(i), achse.schritt, density)
                            val o = skala.y(maxOf(c.open, c.close))
                            val u = o + ChartLayout.bodyHeight(o, skala.y(minOf(c.open, c.close)), density)
                            val docht = sp.dochtBreite
                            // Rising candles hollow as soon as the body is wide enough: direction even without color distinction
                            if (c.close > c.open && sp.breite >= 4f * density && u - o >= 2f * docht) {
                                drawRect(farbe, Offset(sp.dochtLinks, skala.y(c.high)), Size(docht, o - skala.y(c.high)))
                                drawRect(farbe, Offset(sp.dochtLinks, u), Size(docht, skala.y(c.low) - u))
                                drawRect(farbe, Offset(sp.links + docht / 2, o + docht / 2), Size(sp.breite - docht, u - o - docht), style = Stroke(docht))
                            } else {
                                drawRect(farbe, Offset(sp.dochtLinks, skala.y(c.high)), Size(docht, maxOf(skala.y(c.low) - skala.y(c.high), 1f)))
                                drawRect(farbe, Offset(sp.links, o), Size(sp.breite, u - o))
                            }
                        }
                    }
                    ueberlagerung.forEach { l ->
                        val farbe = indicatorLineColor(l.farbe, signal)
                        if (l.art == ChartIndikatoren.Art.PUNKTE) l.werte.forEachIndexed { i, v ->
                            if (v != null) drawCircle(farbe, 1.8f * density, Offset(achse.x(i), skala.y(v)))
                        } else lineFor(l.werte, achse, skala, farbe.copy(alpha = 0.9f), 1.5f * density)
                    }
                    gewinnLinie?.let { lineFor(it, achse, skala, indicatorLineColor(GEWINN_FARBE, signal), 2f * density) }
                    paintDrawings()
                    eigeneLinien.forEach { l ->
                        if (l.preis < skala.lo || l.preis > skala.hi) return@forEach
                        val y = skala.y(l.preis)
                        drawLine(l.farbe.copy(alpha = 0.8f), Offset(0f, y), Offset(breite, y), strokeWidth = 1f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * density, 4 * density)))
                    }
                    // Marks of own trades at the candle of their time: purchase below the low, sale above the high
                    if (kerzen.size >= 2) eigeneMarken.forEach { m ->
                        val luecke = kerzen[1].t - kerzen[0].t
                        if (m.t < kerzen.first().t - luecke || m.t > kerzen.last().t + luecke) return@forEach
                        val i = nearestIndex(kerzen, m.t).takeIf { it >= 0 } ?: return@forEach
                        val c = anzeige.getOrNull(i) ?: return@forEach
                        val x = achse.x(i)
                        val s = 4.5f * density
                        if (m.richtung == KursMarke.KREUZ) { val y = skala.y(c.close); val r = s * 1.3f; drawPath(Path().apply { moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close() }, m.farbe) }
                        else {
                            // Ring exactly on the booked price, within the range of the candle; dividends without a price on the close
                            val roh = kerzen[i]
                            val y = skala.y(ChartLayout.markerPrice(m.kurs, roh.low, roh.high, roh.close))
                            drawCircle(flaechenFarbe, radius = s, center = Offset(x, y))
                            drawCircle(m.farbe, radius = s * 0.8f, center = Offset(x, y), style = Stroke(width = 1.6f * density))
                        }
                    }
                    // Frame around the candles of the pattern with its name
                    musterRahmen?.let { r ->
                        val tag = { c: Candle -> Math.floorDiv(c.t, 86_400_000L) }
                        val i0 = kerzen.indexOfFirst { tag(it) >= r.vonTag }
                        val i1 = kerzen.indexOfLast { tag(it) <= r.bisTag }
                        if (i0 < 0 || i1 < i0) return@let
                        val hoch = (i0..i1).maxOf { anzeige[it].high }
                        val tief = (i0..i1).minOf { anzeige[it].low }
                        val x0 = achse.x(i0) - achse.schritt * 0.5f
                        val x1 = achse.x(i1) + achse.schritt * 0.5f
                        val oben = skala.y(hoch) - 5 * density
                        val unten = skala.y(tief) + 5 * density
                        drawRect(achsenFarbe.copy(alpha = 0.12f), Offset(x0, oben), Size(x1 - x0, unten - oben))
                        drawRect(achsenFarbe, Offset(x0, oben), Size(x1 - x0, unten - oben), style = Stroke(1.5f * density))
                        val t = messer.measure(r.name, TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold))
                        val tx = ((x0 + x1) / 2f - t.size.width / 2f).coerceIn(0f, (breite - t.size.width).coerceAtLeast(0f))
                        val ty = if (oben - t.size.height - 2 * density >= 0f) oben - t.size.height - 2 * density else unten + 2 * density
                        // Background below the name so that it stays readable over the candles
                        val rand = 4 * density
                        drawRoundRect(notizGrund.copy(alpha = 0.92f), Offset(tx - rand, ty - rand / 2), Size(t.size.width + 2 * rand, t.size.height + rand), androidx.compose.ui.geometry.CornerRadius(rand))
                        drawText(t, color = achsenFarbe, topLeft = Offset(tx, ty))
                    }
                }
                scrub?.let { i ->
                    val x = achse.x(i)
                    drawLine(achsenFarbe.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, hoehe), strokeWidth = 1f * density)
                    if (prozent == null) anzeige.getOrNull(i)?.let { c ->
                        val y = skala.y(c.close)
                        drawLine(achsenFarbe.copy(alpha = 0.5f), Offset(0f, y), Offset(breite, y), strokeWidth = 1f * density)
                    }
                }
            }
            // Marks of the horizontal lines in the axis column, never over the candles
            val rand = 3 * density
            val gesamt = size.width
            markenListe.forEachIndexed { k, m ->
                val wert = markenTexte[k]
                val pfeilBreite = if (m.pfeil != 0) 5 * density else 0f
                val name = if (m.name.isEmpty()) null else messer.measure(m.name, markenStil)
                val mitName = name != null && ChartLayout.labelFits(gesamt - breite, wert.size.width + 2 * rand + pfeilBreite, name.size.width.toFloat(), 4 * density)
                val boxB = wert.size.width + 2 * rand + pfeilBreite + (if (mitName) name!!.size.width + 4 * density else 0f)
                val links = ChartLayout.axisTextX(breite, gesamt, boxB, 1 * density, 1 * density)
                val oben = markenY[k] - markenH / 2f
                drawRoundRect(flaechenFarbe, Offset(links, oben), Size(boxB, markenH), CornerRadius(3 * density))
                drawRoundRect(m.farbe, Offset(links, oben), Size(boxB, markenH), CornerRadius(3 * density), style = Stroke(1f * density))
                var x = links + rand
                if (m.pfeil != 0) {
                    val cy = markenY[k]; val h = 2.5f * density; val w = 2.5f * density
                    drawPath(Path().apply {
                        if (m.pfeil > 0) { moveTo(x + w, cy - h); lineTo(x + 2 * w, cy + h); lineTo(x, cy + h) } else { moveTo(x, cy - h); lineTo(x + 2 * w, cy - h); lineTo(x + w, cy + h) }
                        close()
                    }, m.farbe)
                    x += pfeilBreite
                }
                if (mitName) { drawText(name!!, color = m.farbe, topLeft = Offset(x, markenY[k] - name.size.height / 2f)); x += name.size.width + 4 * density }
                drawText(wert, color = m.farbe, topLeft = Offset(x, markenY[k] - wert.size.height / 2f))
            }
            // Track of the events: small quiet dots on the date, a larger one with a halo if several coincide
            if (ereignisse != null) {
                val my = hoehe + spur / 2f
                gruppen.forEach { g ->
                    val farbe = eventColor(g.art, signal, eigeneFarbe, achsenFarbe)
                    val cx = g.x.coerceIn(4 * density, (breite - 4 * density).coerceAtLeast(4 * density))
                    if (g.mehrere) drawCircle(farbe.copy(alpha = 0.25f), 6.5f * density, Offset(cx, my))
                    drawCircle(farbe, 3.5f * density, Offset(cx, my))
                    if (scrub != null && scrub in g.indizes) drawCircle(farbe, 6.5f * density, Offset(cx, my), style = Stroke(1.2f * density))
                }
            }
            drawDateAxis(kerzen, achse, hoehe + spur, messer, achsenFarbe)
        }
    }
}

// Four times below the chart: time of day for day charts, otherwise day and month or with year.
private fun DrawScope.drawDateAxis(kerzen: List<Candle>, achse: Achse, oben: Float, messer: TextMeasurer, farbe: Color) {
    if (kerzen.size < 2) return
    val dauer = kerzen.last().t - kerzen.first().t
    val stil = TextStyle(fontSize = 10.sp)
    for (k in 0..3) {
        val i = ((kerzen.size - 1) * (k + 0.5) / 4).toInt()
        val t = kerzen[i].t
        val text = when {
            dauer < 2 * 86_400_000L -> Fmt.time(t)
            dauer < 200 * 86_400_000L -> Fmt.dayMonth(t)
            else -> Fmt.shortDate(t)
        }
        val m = messer.measure(text, stil)
        drawText(m, color = farbe, topLeft = Offset(achse.x(i) - m.size.width / 2f, oben + 3 * density))
    }
}

// Frame around the candles of a pattern: name and first and last day (days since 1970).
internal class MusterRahmen(val name: String, val vonTag: Long, val bisTag: Long)

// Indicator in its own panel below the chart with name and the value at the crosshair or the last one.
@Composable
private fun IndicatorSubPanel(titel: String, key: String, e: ChartIndikatoren.Ergebnis, kerzen: List<Candle>, scrub: Int?, modifier: Modifier) {
    val signal = LocalSignal.current
    val messer = rememberTextMeasurer()
    val achsenFarbe = MaterialTheme.colorScheme.onSurfaceVariant
    val dichte = LocalDensity.current
    BoxWithConstraints(modifier) {
        val rechts = with(dichte) { ACHSENSPALTE.toPx() }
        val kopf = with(dichte) { 16.dp.toPx() }
        val breite = (constraints.maxWidth - rechts).coerceAtLeast(1f)
        val hoehe = (constraints.maxHeight - kopf).coerceAtLeast(1f)
        val achse = remember(kerzen, breite) { Achse(kerzen, breite) }
        val skala = remember(e, hoehe) {
            val (lo, hi) = spreadOf(e.linien.asSequence().flatMap { it.werte.asSequence() }.filterNotNull() + e.stufen.asSequence(), 0.08)
            Skala(e.min ?: lo, e.max ?: hi, kopf, hoehe)
        }
        Canvas(Modifier.fillMaxSize()) {
            val i = scrub ?: (kerzen.size - 1)
            val wert = e.linien.firstOrNull { it.art == ChartIndikatoren.Art.LINIE }?.werte?.getOrNull(i) ?: e.linien.firstOrNull()?.werte?.getOrNull(i)
            val kopfText = titel + (wert?.let { "  " + compacted(it) } ?: "")
            val kopfMass = messer.measure(kopfText, TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold))
            drawText(kopfMass, color = achsenFarbe, topLeft = Offset(0f, 0f))
            // Names of the lines in their color after the title (ADX with +DI and -DI, Aroon up and down, MACD and signal, stochastic)
            var namenX = kopfMass.size.width + 12 * density
            app.tryfolio.engine.Runde10a.bottomNames(key).orEmpty().forEach { (k, t) ->
                val l = e.linien.getOrNull(k) ?: return@forEach
                val f = indicatorLineColor(l.farbe, signal)
                val m = messer.measure(app.tryfolio.i18n.Runde10aTexte.t(t), TextStyle(fontSize = 10.sp))
                drawCircle(f, 3.5f * density, Offset(namenX + 3.5f * density, kopfMass.size.height / 2f))
                drawText(m, color = achsenFarbe, topLeft = Offset(namenX + 10 * density, (kopfMass.size.height - m.size.height) / 2f))
                namenX += 10 * density + m.size.width + 10 * density
            }
            e.stufen.forEach { s ->
                val y = skala.y(s)
                drawLine(achsenFarbe.copy(alpha = 0.35f), Offset(0f, y), Offset(breite, y), strokeWidth = 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                val t = messer.measure(compacted(s), TextStyle(fontSize = 9.sp))
                drawText(t, color = achsenFarbe, topLeft = Offset(ChartLayout.axisTextX(breite, size.width, t.size.width.toFloat(), 4 * density, 2 * density), y - t.size.height / 2f))
            }
            if (e.stufen.isEmpty()) {
                listOf(skala.hi, skala.lo).forEach { v ->
                    val t = messer.measure(compacted(v), TextStyle(fontSize = 9.sp))
                    drawText(t, color = achsenFarbe, topLeft = Offset(ChartLayout.axisTextX(breite, size.width, t.size.width.toFloat(), 4 * density, 2 * density), (skala.y(v) - t.size.height / 2f).coerceIn(kopf, kopf + hoehe - t.size.height)))
                }
            }
            clipRect(0f, kopf, breite, kopf + hoehe) {
                e.linien.forEach { l ->
                    if (l.art == ChartIndikatoren.Art.BALKEN) {
                        val null0 = skala.y(maxOf(skala.lo, minOf(0.0, skala.hi)))
                        l.werte.forEachIndexed { k, v ->
                            if (v == null) return@forEachIndexed
                            val farbe = when (l.farbe) {
                                ChartIndikatoren.FARBE_RICHTUNG -> kerzen.getOrNull(k)?.let { if (it.close >= it.open) signal.up else signal.down } ?: achsenFarbe
                                ChartIndikatoren.FARBE_VORZEICHEN -> if (v >= 0) signal.up else signal.down
                                else -> indicatorLineColor(l.farbe, signal)
                            }.copy(alpha = 0.75f)
                            val y = skala.y(v)
                            val sp = ChartLayout.columnOf(achse.x(k), achse.schritt, density)
                            drawRect(farbe, Offset(sp.links, minOf(y, null0)), Size(sp.breite, maxOf(abs(null0 - y), 1f)))
                        }
                    } else if (l.art == ChartIndikatoren.Art.PUNKTE) l.werte.forEachIndexed { k, v ->
                        if (v != null) drawCircle(indicatorLineColor(l.farbe, signal), 2f * density, Offset(achse.x(k), skala.y(v)))
                    } else lineFor(l.werte, achse, skala, indicatorLineColor(l.farbe, signal), 1.5f * density)
                }
                scrub?.let { k -> drawLine(achsenFarbe.copy(alpha = 0.7f), Offset(achse.x(k), kopf), Offset(achse.x(k), kopf + hoehe), strokeWidth = 1f * density) }
            }
        }
    }
}

// Short number for indicator values: thousands, millions and billions abbreviated.
private fun compacted(v: Double): String = when {
    abs(v) >= 1e9 -> Fmt.num(v / 1e9, 1) + (if (inGerman()) " Mrd." else " bn")
    abs(v) >= 1e6 -> Fmt.num(v / 1e6, 1) + (if (inGerman()) " Mio." else " m")
    abs(v) >= 1e4 -> Fmt.num(v / 1e3, 0) + (if (inGerman()) " Tsd." else " k")
    abs(v) >= 100 -> Fmt.num(v, 0)
    abs(v) >= 1 -> Fmt.num(v, 1)
    abs(v) < 1e-9 -> "0"
    else -> Fmt.num(v, 3)
}

// Indicators that are easiest for beginners to start with (5.92): trend, volume, momentum.
private val EINSTIEG = setOf("sma200", "volumen", "rsi", "macd")

@Composable
private fun IndicatorPicker(aktiv: Set<ChartIndikatoren.Indikator>, umschalten: (ChartIndikatoren.Indikator) -> Unit, kursZusatz: @Composable () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        listOf(ChartIndikatoren.Ort.KURS to S.chartIndikatorenKurs, ChartIndikatoren.Ort.UNTEN to S.chartIndikatorenUnten).forEach { (ort, titel) ->
            SectionHeader(titel)
            ChartIndikatoren.Indikator.entries.filter { it.ort == ort }.forEach { i ->
                Row(
                    Modifier.fillMaxWidth().clickable { umschalten(i) }.padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = i in aktiv, onCheckedChange = { umschalten(i) }, modifier = Modifier.tradeDescription(S.chartIndicatorName(i.key)))
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(S.chartIndicatorName(i.key), style = MaterialTheme.typography.bodyMedium)
                        if (i.key in EINSTIEG) Text(S.pcEinstieg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(S.chartIndicatorInfo(i.key), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (ort == ChartIndikatoren.Ort.KURS) kursZusatz()
        }
    }
}

@Composable
private fun TradingVenuePicker(state: AppState, symbol: String, gewaehlt: String, onWahl: (MarketRepository.Handelsplatz) -> Unit) {
    var plaetze by remember(symbol) { mutableStateOf<List<MarketRepository.Handelsplatz>?>(null) }
    LaunchedEffect(symbol) { plaetze = state.market.tradingVenues(symbol) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        SectionHeader(S.venue)
        val liste = plaetze
        when {
            liste == null -> Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(S.chartHandelsplatzSuche, style = MaterialTheme.typography.bodyMedium)
            }
            else -> {
                val neuste = liste.maxOfOrNull { it.zeit } ?: 0L
                liste.forEach { p ->
                    OptionRow(
                        p.boerse.ifBlank { p.symbol },
                        listOfNotNull(
                            p.symbol, p.waehrung.takeIf { it.isNotBlank() }, Fmt.priceEuro(p.kurs), p.zeit.takeIf { it > 0 }?.let { Fmt.dateTime(it) },
                            app.tryfolio.i18n.Runde10aTexte.t("plz.veraltet").takeIf { app.tryfolio.engine.Runde10a.isOutdated(p.zeit, neuste) },
                        ).joinToString("  "),
                        selected = p.symbol == gewaehlt,
                    ) { onWahl(p) }
                }
                if (liste.size <= 1) Text(
                    S.chartHandelsplatzLeer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
    }
}

// Suggestions in the comparison: major indices and a world index ETF.
private val VERGLEICH_VORSCHLAEGE = listOf("^GDAXI" to "DAX", "^GSPC" to "S&P 500", "^IXIC" to "Nasdaq", "^STOXX50E" to "Euro Stoxx 50", "EUNL.DE" to "MSCI World", "BTC-EUR" to "Bitcoin")

@Composable
private fun ComparisonChoice(state: AppState, schon: List<String>, onWahl: (String) -> Unit) {
    var suche by remember { mutableStateOf("") }
    var treffer by remember { mutableStateOf<List<MarketApi.SearchHit>>(emptyList()) }
    LaunchedEffect(suche) {
        if (suche.isBlank()) { treffer = emptyList(); return@LaunchedEffect }
        delay(300)
        treffer = runCatching { state.market.searchYahoo(suche.trim()) }.getOrDefault(emptyList())
    }
    Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        SectionHeader(S.chartVergleichTitel)
        OutlinedTextField(
            value = suche, onValueChange = { suche = it.take(40) }, singleLine = true, label = { Text(S.chartVergleichSuche) },
            shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        if (suche.isBlank()) {
            ChipFlow(vertical = 10.dp) {
                VERGLEICH_VORSCHLAEGE.filter { it.first !in schon }.forEach { (s, n) -> FilterPill(n) { onWahl(s) } }
            }
        }
        treffer.filter { it.symbol !in schon }.forEach { h ->
            Row(
                Modifier.fillMaxWidth().clickable { onWahl(h.symbol) }.padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    NameText(h.name.ifBlank { h.symbol }, style = MaterialTheme.typography.bodyMedium)
                    Text(listOf(h.symbol, h.exchange).filter { it.isNotBlank() }.joinToString("  "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        if (app.tryfolio.market.SecRueckfall.isFromCoinGecko(treffer.filter { it.symbol !in schon })) CoinGeckoAttribution()
    }
}

@Composable
private fun EmojiPicker(onWahl: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        val signal = LocalSignal.current
        val gelb = LINIEN_GRUND[0]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MARKEN.forEach { e ->
                Column(Modifier.width(62.dp).clip(RoundedCornerShape(10.dp)).clickable { onWahl(e) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val farbe = markerColor(e, signal, gelb)
                    Canvas(Modifier.size(28.dp)) { drawMarker(e, center, size.minDimension * 0.4f, farbe) }
                    Text(app.tryfolio.i18n.Runde10aTexte.t("marke.$e"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

private fun inGerman(): Boolean = app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE


// Jump explainer: row with the likely trigger, covers the header area (start, high, low, end) of the day. The row measures
// its own height but reports at most the height of the header area (matchParentSize), so that nothing below shifts.
@Composable
private fun OccasionOverlay(text: String, modifier: Modifier) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.background(MaterialTheme.colorScheme.background).padding(horizontal = 20.dp, vertical = 4.dp)
            .layout { m, c ->
                val p = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                layout(p.width, minOf(p.height, c.maxHeight)) { p.place(0, 0) }
            },
    )
}
