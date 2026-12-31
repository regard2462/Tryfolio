package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import app.tryfolio.data.Candle
import app.tryfolio.engine.PortfolioTools
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.ZoneOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Achsen
import app.tryfolio.engine.ExchangeRates
import app.tryfolio.engine.HebelSimulator
import app.tryfolio.i18n.HebelGrenzeTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ln

// „Hebel-Simulator“ (Leverage simulator) tool (0.78): daily reset leverage on the daily prices of a security. Computation in
// engine/HebelSimulator.kt. Located with the tools of the security page (fixed security) and under Analytics (choice via
// the search).

internal fun leverageText(key: String, vararg w: String): String = HebelGrenzeTexte.text(I18n.lang == Lang.DE, key, w.toList())

// Amount at which the end values are shown
// [0.81] Round amount in the display currency (1.000 $ instead of 1.099 $ from 1.000 EUR)
private val HEBEL_BETRAG: Double get() = Fmt.eurosFromInput(1_000.0)
private const val HEBEL_JAHR_MS = 365L * 86_400_000L
// At most this many points per line in the history
private const val HEBEL_PUNKTE = 600

// Security last chosen under Analytics (symbol, name)
internal var hebelZuletzt: Pair<String, String>? = null

// Leverage without decimals where it is whole, with true minus sign
internal fun leverageNumberText(h: Double): String {
    val ganz = abs(h - Math.round(h)) < 1e-9
    val zehntel = abs(h * 10 - Math.round(h * 10)) < 1e-9
    return (if (h < 0) "−" else "") + Fmt.num(abs(h), if (ganz) 0 else if (zehntel) 1 else 2)
}

// Slider: range -3 to 5 in steps of 0.25, without the range between -1 and 1 (0 is not a leverage).
internal const val HEBEL_MIN = -3.0
internal const val HEBEL_MAX = 5.0
internal const val HEBEL_SCHRITT = 0.25
// Track: -3 to -1 on 0 to 2, then 1 to 5 on 2.25 to 6.25
internal const val HEBEL_POS_MAX = 6.25
internal const val HEBEL_POS_SCHRITTE = 25

// Nearest allowed leverage: rounded to the grid, within range, and instead of values between -1 and 1, -1 or 1 applies
internal fun snapLeverage(h: Double): Double {
    if (!h.isFinite()) return HebelSimulator.HEBEL_STANDARD
    val r = (Math.round(h / HEBEL_SCHRITT) * HEBEL_SCHRITT).coerceIn(HEBEL_MIN, HEBEL_MAX)
    return if (abs(r) < 1.0) (if (h < 0) -1.0 else 1.0) else r
}

internal fun leveragePosition(h: Double): Double {
    val r = snapLeverage(h)
    return if (r < 0) r - HEBEL_MIN else r + 1.25
}

internal fun leverageAtPosition(u: Double): Double {
    val r = (Math.round(u / HEBEL_SCHRITT) * HEBEL_SCHRITT).coerceIn(0.0, HEBEL_POS_MAX)
    return if (r <= 2.0) r + HEBEL_MIN else r - 1.25
}

// Start value without a choice: the positions by value (one per symbol, no derivatives), then a broad index
internal val HEBEL_START_INDEX = "EUNL.DE" to "MSCI World"

internal fun leverageStartCandidates(positionen: List<Triple<String, String, Double>>): List<Pair<String, String>> =
    positionen.filter { it.third > 0 && it.third.isFinite() }.groupBy { it.first }
        .map { (s, l) -> Triple(s, l.first().second.ifBlank { s }, l.sumOf { it.third }) }
        .sortedByDescending { it.third }.map { it.first to it.second } + HEBEL_START_INDEX

@Composable
internal fun LeverageTool(state: AppState, festSymbol: String? = null) {
    var wahl by remember { mutableStateOf(hebelZuletzt) }
    if (festSymbol == null) {
        val kandidaten = leverageStartCandidates(
            portfolioValuation(state).positions.filter { !it.position.isDerivative }.map { Triple(it.position.symbol, it.position.name, it.value) },
        )
        // Without an own choice the largest position with a price series is shown, otherwise the MSCI World
        LaunchedEffect(wahl == null) {
            if (wahl != null) return@LaunchedEffect
            wahl = kandidaten.firstOrNull { (s, _) -> s == HEBEL_START_INDEX.first || app.tryfolio.market.rethrowCancellation { state.dailyCloses(s) }.getOrNull().orEmpty().isNotEmpty() }
        }
        LeverageSearch(state, wahl) { wahl = it; hebelZuletzt = it }
    }
    val symbol = festSymbol ?: wahl?.first ?: return
    LeverageContent(state, symbol)
}

// Search field as in the test portfolio: catalog immediately, the search on the net shortly after. Below it the chosen security.
@Composable
private fun LeverageSearch(state: AppState, wahl: Pair<String, String>?, onWahl: (Pair<String, String>) -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var suche by rememberSaveable { mutableStateOf("") }
    val fokus = LocalFocusManager.current
    val tastatur = LocalSoftwareKeyboardController.current
    var treffer by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var coin by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(suche) {
        val q = suche.trim()
        val lokal = if (q.length >= 2) Symbols.search(q).map { it.symbol to it.name.ifBlank { it.symbol } } else emptyList()
        treffer = lokal.take(8)
        if (q.length < 2) return@LaunchedEffect
        try {
            delay(350)
            val bekannt = lokal.map { it.first }.toSet()
            val arten = setOf("EQUITY", "ETF", "CRYPTOCURRENCY", "INDEX", "MUTUALFUND")
            val ferne = state.market.search(q).filter { it.type in arten && it.symbol !in bekannt }
            coin = app.tryfolio.market.SecRueckfall.coinSymbols(ferne)
            val fern = ferne.map { it.symbol to it.name.ifBlank { it.symbol } }
            treffer = (lokal + fern).distinctBy { it.first }.take(10)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }
    OutlinedTextField(
        value = suche, onValueChange = { suche = it.take(40) }, singleLine = true, placeholder = { Text(S.ptTestSuche) },
        shape = RoundedCornerShape(Radius.field), modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
    if (suche.trim().length >= 2) {
        treffer.forEachIndexed { zi, (symbol, name) ->
            WithDivider(zi > 0) {
                Column(Modifier.fillMaxWidth().clickable { onWahl(symbol to name); suche = ""; fokus.clearFocus(); tastatur?.hide() }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(name, style = MaterialTheme.typography.bodyMedium)
                    Text(symbol, style = MaterialTheme.typography.bodySmall, color = grau)
                }
            }
        }
        if (app.tryfolio.market.SecRueckfall.showsCoinGecko(treffer.map { it.first }, coin)) CoinGeckoAttribution()
    } else if (wahl != null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp)) {
            Text(wahl.second, style = MaterialTheme.typography.titleMedium)
            if (wahl.second != wahl.first) Text(wahl.first, style = MaterialTheme.typography.bodySmall, color = grau)
        }
    }
}

// Total return (prices with dividends) in trading currency, trading currency, interest series and conversion into the display currency of a security
private class HebelDaten(
    val kurse: List<Pair<Long, Double>>, val waehrung: String, val zins: List<Pair<Long, Double>>, val quellen: List<HebelSimulator.Zinsquelle>,
    val ohneNetz: Boolean, val fx: List<Pair<Long, Double>> = emptyList(), val fxQuellen: List<HebelSimulator.Zinsquelle> = emptyList(),
    val fxFehlt: Boolean = false,
)

@Composable
private fun LeverageContent(state: AppState, symbol: String) {
    val signal = LocalSignal.current
    var daten by remember(symbol) { mutableStateOf<HebelDaten?>(null) }
    var versuch by remember(symbol) { mutableIntStateOf(0) }
    val anzeige = Fmt.anzeigeWaehrung
    LaunchedEffect(symbol, versuch, anzeige) {
        daten = null
        // Total return in trading currency; the product computes there, its value is converted into the display currency at the rate of the respective day
        val d = state.leveragePrices(symbol)
        val w = ExchangeRates.majorCurrency(state.market.tradingCurrency(symbol).orEmpty().ifEmpty { "EUR" })
        val zins = if (d.isEmpty()) null else state.financingRate(w)
        val um = if (d.isEmpty()) null else state.leverageFxConversion(w, anzeige)
        daten = HebelDaten(
            d.map { it.t to it.close }, w, zins?.reihe.orEmpty(), zins?.quellen.orEmpty(), d.isEmpty() && state.market.isOffline(),
            um?.reihe.orEmpty(), um?.quellen.orEmpty(), um?.fehlt ?: false,
        )
    }
    var hebel by rememberSaveable { mutableDoubleStateOf(HebelSimulator.HEBEL_STANDARD) }
    // A remembered value always lies on the grid and never at 0
    val hebelRaster = snapLeverage(hebel)
    if (hebelRaster != hebel) hebel = hebelRaster
    var jahre by rememberSaveable { mutableIntStateOf(5) }
    var aufschlag by rememberSaveable { mutableFloatStateOf(HebelSimulator.AUFSCHLAG_STANDARD.toFloat()) }
    var kosten by rememberSaveable { mutableFloatStateOf(HebelSimulator.KOSTEN_STANDARD.toFloat()) }
    var annahmenOffen by rememberSaveable { mutableStateOf(false) }

    val d = daten ?: run { ToolNote(S.toolLoading); return }
    if (d.kurse.isEmpty()) {
        if (d.ohneNetz) EmptyHint(S.ohneVerbindung, S.erneutVersuchen to { versuch++ }) else ToolNote(S.toolNoData)
        return
    }
    LeverageSlider(leverageText("h.hebel"), hebel) { hebel = it }
    val jetzt = remember(d) { System.currentTimeMillis() }
    // The series reaches back to the listing (for the crises); the periods go up to ten years, securities listed longer without Max
    val vorhanden = minOf((jetzt - d.kurse.first().first) / HEBEL_JAHR_MS.toDouble(), 10.0)
    val zeiten = remember(d) {
        val feste = listOf(1, 3, 5, 10).filter { it <= vorhanden + 0.05 }.map { S.toolYearsShort(it) to it }
        if (feste.isEmpty() || vorhanden < 9.9) feste + (S.toolMax to 0) else feste
    }
    val zeit = if (zeiten.any { it.second == jahre }) jahre else zeiten.last().second
    ToolPeriodChoice(S.widgetZeitraum, zeiten, zeit) { jahre = it }

    val reihe = remember(d, zeit) { if (zeit <= 0) d.kurse else d.kurse.filter { it.first >= jetzt - zeit * HEBEL_JAHR_MS } }
    val annahmen = remember(d, aufschlag, kosten) { HebelSimulator.Annahmen(aufschlag.toDouble(), kosten.toDouble(), d.zins, umrechnung = d.fx) }
    val e = remember(reihe, hebel, annahmen) { HebelSimulator.calculateIt(reihe, hebel, annahmen) } ?: run { ToolNote(leverageText("h.zuKurz")); return }
    val kurve = remember(reihe, annahmen) { HebelSimulator.curveFor(reihe, annahmen) }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val farbeMit = Kategorie.blau
    val hebelText = leverageNumberText(hebel)

    // Key message: end value with leverage versus without
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp)) {
        Text(
            if (hebel < 0) leverageText("h.kern.titelShort", Fmt.parseEuroAmount(HEBEL_BETRAG, 0), hebelText) else leverageText("h.kern.titel", Fmt.parseEuroAmount(HEBEL_BETRAG, 0), hebelText),
            style = MaterialTheme.typography.bodySmall, color = grau,
        )
        Text(
            Fmt.parseEuroAmount(HEBEL_BETRAG * e.endMit, 0), style = MaterialTheme.typography.headlineMedium,
            color = signal.forChange(e.endMit - 1.0), maxLines = 1, softWrap = false,
        )
        Text(
            leverageText(
                if (e.proJahr) "h.kern.ohne" else "h.kern.ohneZeitraum", Fmt.parseEuroAmount(HEBEL_BETRAG * e.endOhne, 0),
                Fmt.signedPct(e.renditeMit * 100, 1), Fmt.signedPct(e.renditeOhne * 100, 1),
            ),
            style = MaterialTheme.typography.bodySmall, color = grau,
        )
        e.totalverlustAm?.let { Text(leverageText("h.total", Fmt.date(it)), style = MaterialTheme.typography.titleSmall, color = signal.down, modifier = Modifier.padding(top = 4.dp)) }
    }
    LeverageHistory(e, leverageText("h.mal", hebelText), leverageText("h.mal", leverageNumberText(1.0)), farbeMit, MaterialTheme.colorScheme.onSurface)

    KeyValueRow(leverageText("h.rueckgang.mit"), "−" + Fmt.pct(e.rueckgangMit * 100, 1), valueColor = signal.down)
    KeyValueRow(leverageText("h.rueckgang.ohne"), "−" + Fmt.pct(e.rueckgangOhne * 100, 1))
    HebelSimulator.totalLossThreshold(hebel)?.let { s ->
        val art = if (hebel > 0) "long" else "short"
        KeyValueRow(leverageText("h.schwelle.$art"), Fmt.pct(s * 100, 1), hint = leverageText("h.schwelle.hint.$art", Fmt.pct(e.schlimmsterTag * 100, 1)))
    }

    var krisenQuellen by remember(symbol) { mutableStateOf(emptyList<HebelSimulator.Zinsquelle>()) }
    LeverageCrises(state, symbol, d.waehrung, anzeige, hebel, annahmen, farbeMit, MaterialTheme.colorScheme.onSurface) { krisenQuellen = it }

    // Leverage times return versus the result: three bars for what lies in between
    SectionHeader(leverageText("h.zerlegung"))
    val z = e.zerlegung
    KeyValueRow(leverageText("h.z.naiv"), Fmt.signedPct(z.naiv * 100, 1))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        val groesster = maxOf(abs(z.pfad), abs(z.finanzierung), abs(z.kosten), 1e-9)
        listOf(
            (if (z.pfad >= 0) "h.z.pfad" else "h.z.pfadGewinn") to z.pfad,
            (if (z.finanzierung >= 0) "h.z.fin" else "h.z.finErtrag") to z.finanzierung,
            "h.z.kosten" to z.kosten,
        ).forEach { (k, v) ->
            SituationBarRow(leverageText(k), Fmt.signedPoints(-v * 100, 1), abs(v) / groesster, if (v > 0) signal.down else signal.up, null)
        }
    }
    KeyValueRow(leverageText("h.z.ist"), Fmt.signedPct(z.tatsaechlich * 100, 1), valueColor = signal.forChange(z.tatsaechlich))
    InfoRow(leverageText("h.z.kurz"), leverageText("h.z.infoTitel"), leverageText("h.z.info"))

    // Return per leverage with the leverage that yielded the most in the look back
    val bester = HebelSimulator.bestOf(kurve)
    if (bester != null) {
        SectionHeader(leverageText(if (e.proJahr) "h.kurve.titel" else "h.kurve.titelZeitraum"))
        Text(
            leverageText("h.kurve.satz", leverageNumberText(bester.first), Fmt.signedPct(bester.second * 100, 1)), style = MaterialTheme.typography.bodySmall, color = grau,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        LeverageCurve(kurve, bester, hebel, leverageText("h.mal", leverageNumberText(bester.first)), leverageText("h.mal", leverageNumberText(hebel)), farbeMit, Kategorie.ocker) { hebel = it }
    }

    val zinsText = Fmt.pct(e.zinsMittel, 2)
    // The construction of the calculation in one line; the values are below it
    val konstruktion = if (d.fxFehlt) leverageText("h.konstruktion.ohneFx") else if (d.fx.isEmpty()) leverageText("h.konstruktion") else leverageText("h.konstruktion.fx", Fmt.symbol)
    ExpandRow(leverageText("h.annahmen"), konstruktion, annahmenOffen) { annahmenOffen = !annahmenOffen }
    if (annahmenOffen) {
        KeyValueRow(if (d.zins.isEmpty()) leverageText("h.zins.fest") else leverageText("h.zins.reihe", d.waehrung), zinsText)
        SliderRow(leverageText("h.aufschlag"), Fmt.pct(aufschlag.toDouble(), 2), aufschlag, 0f..3f, 0.25f) { aufschlag = it }
        SliderRow(leverageText("h.kosten"), Fmt.pct(kosten.toDouble(), 2), kosten, 0f..2f, 0.05f) { kosten = it }
    }
    NoteInfo(leverageText("h.hinweis"), kurz = infoNoteText("modell"))
    // Plus the ECB rates and, where a crisis falls back on the index, its interest rate and conversion
    SourcesAppendix((d.quellen + d.fxQuellen + krisenQuellen).distinctBy { it.schluessel }.map { q ->
        // FRED requires its own citation of the series
        val reihe = if (q.fred) app.tryfolio.engine.FredRegeln.seriesIdFromUrl(q.seite) else null
        if (reihe != null) fredSourceLink(reihe) else QuelleLink(leverageText(q.text), q.seite)
    })
}

// Slider for the leverage: on the left the label, on the right the value large and on one line. The track leaves out the range
// between -1 and 1, 0 is therefore not selectable and -1 and 1 are one step apart.
@Composable
private fun LeverageSlider(label: String, hebel: Double, onWahl: (Double) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp)) {
        var info by rememberSheetOpen("HebelTool:info#1")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(vertical = 14.dp),
            )
            Spacer(Modifier.weight(1f))
            // Negative leverage is a short
            Text(
                leverageText(if (hebel < 0) "h.malShort" else "h.mal", leverageNumberText(hebel)), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false,
            )
        }
        ToolSlider(
            value = leveragePosition(hebel).toFloat(),
            onChange = { v -> val h = leverageAtPosition(v.toDouble()); if (h != hebel) onWahl(h) },
            range = 0f..HEBEL_POS_MAX.toFloat(),
            steps = HEBEL_POS_SCHRITTE - 1,
        )
        // Ranges of the track: -3 to -1 lie on the first 2.25 of 6.25 parts
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            Text(leverageText("h.short"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(2.25f))
            Text(leverageText("h.long"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(4f))
        }
        if (info) MarketInfoSheet(leverageText("h.info.titel"), leverageText("h.info")) { info = false }
    }
}

// Both histories from the same start on a logarithmic scale; the label is on the right at the end of each line,
// below it start and end of the period.
@Composable
private fun LeverageHistory(e: HebelSimulator.Ergebnis, nameMit: String, nameOhne: String, farbeMit: Color, farbeOhne: Color) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelMedium
    val textMit = remember(nameMit, stil) { messer.measure(nameMit, stil.copy(color = farbeMit)) }
    val textOhne = remember(nameOhne, stil) { messer.measure(nameOhne, stil.copy(color = farbeOhne)) }
    val rechts = maxOf(textMit.size.width, textOhne.size.width) + with(LocalDensity.current) { 8.dp.toPx() }
    // Lower limit of the scale: the smallest positive value; a total loss runs to the bottom edge
    val grenzen = remember(e) {
        val positiv = (e.mit.asSequence() + e.ohne.asSequence()).filter { it > 0.0 }
        val lo = minOf(positiv.minOrNull() ?: 1.0, 1.0)
        val hi = maxOf(positiv.maxOrNull() ?: 1.0, 1.0)
        val lnLo = ln(lo)
        val lnHi = ln(hi)
        if (lnHi - lnLo < 1e-6) (lnLo - 0.05) to (lnHi + 0.05) else lnLo to lnHi
    }
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp).height(180.dp)) {
        val rand = 6.dp.toPx()
        val breite = size.width - rechts
        val hoehe = size.height - 2 * rand
        val n = e.mit.size
        val (lnLo, lnHi) = grenzen
        fun x(i: Int) = breite * i / (n - 1).toFloat()
        fun y(v: Double) = rand + hoehe * (1f - ((ln(maxOf(v, 1e-300)).coerceIn(lnLo, lnHi) - lnLo) / (lnHi - lnLo)).toFloat())
        // Start value as reference line
        drawLine(grau.copy(alpha = 0.4f), Offset(0f, y(1.0)), Offset(breite, y(1.0)), strokeWidth = 1.dp.toPx())
        val schritt = maxOf(1, n / HEBEL_PUNKTE)
        fun pathFor(w: DoubleArray) = Path().apply {
            var i = 0
            while (i < n) {
                if (i == 0) moveTo(x(i), y(w[i])) else lineTo(x(i), y(w[i]))
                // The last point is always included
                i = if (i < n - 1 && i + schritt > n - 1) n - 1 else i + schritt
            }
        }
        val strich = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(pathFor(e.ohne), farbeOhne, style = strich)
        drawPath(pathFor(e.mit), farbeMit, style = strich)
        // Labels to the right of the end points, moved apart when close
        val h = textMit.size.height.toFloat()
        var yMit = y(e.endMit) - h / 2
        var yOhne = y(e.endOhne) - h / 2
        if (abs(yMit - yOhne) < h) {
            val mitte = (yMit + yOhne) / 2
            if (yMit <= yOhne) { yMit = mitte - h / 2; yOhne = mitte + h / 2 } else { yOhne = mitte - h / 2; yMit = mitte + h / 2 }
        }
        val oben = 0f
        val unten = size.height - h
        if (unten - oben >= h) {
            // Keep both in the image without overlapping them again
            val obere = minOf(yMit, yOhne).coerceIn(oben, unten - h)
            val untere = maxOf(yMit, yOhne).coerceIn(obere + h, unten)
            if (yMit <= yOhne) { yMit = obere; yOhne = untere } else { yOhne = obere; yMit = untere }
        }
        drawText(textMit, topLeft = Offset(breite + 6.dp.toPx(), yMit))
        drawText(textOhne, topLeft = Offset(breite + 6.dp.toPx(), yOhne))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(Fmt.date(e.zeiten.first()), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
        Text(Fmt.date(e.zeiten.last()), style = MaterialTheme.typography.labelSmall, color = grau, maxLines = 1, softWrap = false)
    }
}

// Return per leverage as a curve: the maximum as a point with label, the chosen leverage as a vertical line with its own label at the top.
@Composable
private fun LeverageCurve(kurve: List<Pair<Double, Double>>, bester: Pair<Double, Double>, gewaehlt: Double, nameBester: String, nameGewaehlt: String, farbe: Color, farbeBester: Color, onWahl: (Double) -> Unit) {
    if (kurve.size < 2) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurface
    val messer = rememberTextMeasurer()
    val stil = MaterialTheme.typography.labelSmall.copy(color = grau)
    val xVon = kurve.first().first
    val xBis = kurve.last().first
    val yLo = minOf(0.0, kurve.minOf { it.second })
    val yHi = maxOf(0.0, kurve.maxOf { it.second }).let { if (it - yLo < 1e-6) yLo + 0.01 else it }
    val yTicks = remember(yLo, yHi) { listOf(yHi, 0.0, yLo).distinctBy { Math.round(it * 1000) } }
    val yTexte = remember(yTicks, stil) { yTicks.map { messer.measure(Fmt.signedPct(it * 100, 0), stil) } }
    val xTicks = remember(xVon, xBis) { (xVon.toInt()..xBis.toInt()).toList() }
    val xTexte = remember(xTicks, stil) { xTicks.map { messer.measure(leverageNumberText(it.toDouble()), stil) } }
    val marke = remember(nameBester, farbeBester) { messer.measure(nameBester, stil.copy(color = farbeBester)) }
    val wahlText = remember(nameGewaehlt, text) { messer.measure(nameGewaehlt, stil.copy(color = text)) }
    val dichte = LocalDensity.current
    val links = yTexte.maxOf { it.size.width } + with(dichte) { 8.dp.toPx() }
    val wahlJetzt by rememberUpdatedState(onWahl)
    // Tapping the curve or the point sets the slider to the leverage at that spot
    val tippen = Modifier.pointerInput(xVon, xBis, links) {
        detectTapGestures { o ->
            val bx = size.width - links - 6.dp.toPx()
            if (bx > 0f) wahlJetzt(snapLeverage(xVon + ((o.x - links) / bx).coerceIn(0f, 1f) * (xBis - xVon)))
        }
    }
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 6.dp).height(184.dp).then(tippen)) {
        // Two lines at the top: at the very top the label of the chosen leverage, below it that of the maximum
        val kopf = marke.size.height + wahlText.size.height + 14.dp.toPx()
        val fuss = xTexte.first().size.height + 6.dp.toPx()
        val boden = size.height - fuss
        val breite = size.width - links - 6.dp.toPx()
        fun x(h: Double) = links + (breite * (h - xVon) / (xBis - xVon)).toFloat()
        fun y(v: Double) = kopf + ((yHi - v) / (yHi - yLo)).toFloat() * (boden - kopf)
        // Labels that would touch are dropped; the zero line has priority
        val gezeigt = Achsen.withoutOverlap(
            yTicks.map { y(it) }, yTicks.indices.sortedBy { if (yTicks[it] == 0.0) 0 else 1 }, yTexte.maxOf { it.size.height }.toFloat(), 2.dp.toPx(),
        )
        yTicks.forEachIndexed { i, tk ->
            drawLine(grau.copy(alpha = if (tk == 0.0) 0.45f else 0.15f), Offset(links, y(tk)), Offset(size.width, y(tk)), strokeWidth = 1.dp.toPx())
            if (i !in gezeigt) return@forEachIndexed
            val t = yTexte[i]
            drawText(t, topLeft = Offset(links - 4.dp.toPx() - t.size.width, (y(tk) - t.size.height / 2f).coerceIn(0f, boden - t.size.height)))
        }
        xTicks.forEachIndexed { i, tk ->
            val t = xTexte[i]
            drawText(t, topLeft = Offset((x(tk.toDouble()) - t.size.width / 2f).coerceIn(links, size.width - t.size.width), boden + 4.dp.toPx()))
        }
        val c = Offset(x(bester.first), y(bester.second))
        val markeX = (c.x - marke.size.width / 2f).coerceIn(links, size.width - marke.size.width)
        if (gewaehlt in xVon..xBis) {
            val gx = x(gewaehlt)
            val wx = (gx - wahlText.size.width / 2f).coerceIn(links, size.width - wahlText.size.width)
            // The line starts below its own label; if it lies in the area of the maximum label, only below that
            val ueberMarke = gx > markeX - 2.dp.toPx() && gx < markeX + marke.size.width + 2.dp.toPx()
            drawLine(text.copy(alpha = 0.5f), Offset(gx, if (ueberMarke) kopf else wahlText.size.height + 2.dp.toPx()), Offset(gx, boden), strokeWidth = 1.dp.toPx())
            drawText(wahlText, topLeft = Offset(wx, 0f))
        }
        // A continuous line over the whole range, also between -1 and 1 (leverage 0 = interest only)
        val pfad = Path().apply { kurve.forEachIndexed { i, (h, v) -> if (i == 0) moveTo(x(h), y(v)) else lineTo(x(h), y(v)) } }
        drawPath(pfad, farbe, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(farbeBester, 4.5.dp.toPx(), c)
        // Label above the maximum: the curve is never there
        drawText(marke, topLeft = Offset(markeX, c.y - marke.size.height - 6.dp.toPx()))
    }
}

// Data for the crises: total return of the security since the start of listing and that of the S&P 500 (dollar), each with interest and conversion of its currency
private class KrisenDaten(
    val wert: List<Candle>, val index: List<Candle>, val zinsWert: List<Pair<Long, Double>>, val zinsIndex: List<Pair<Long, Double>>,
    val umWert: List<Pair<Long, Double>>, val umIndex: List<Pair<Long, Double>>, val quellenIndex: List<HebelSimulator.Zinsquelle>,
)

private val KRISEN_BETRAG: Double get() = Fmt.eurosFromInput(1_000.0)
private const val KRISEN_SPALTE = 98

// Same leverage in the major crises (high to low of the S&P 500): table with the columns without leverage and with leverage, per crisis the value of 1.000 EUR.
@Composable
private fun LeverageCrises(
    state: AppState, symbol: String, waehrung: String, anzeige: String, hebel: Double, a: HebelSimulator.Annahmen, farbeMit: Color, farbeOhne: Color,
    onIndexQuellen: (List<HebelSimulator.Zinsquelle>) -> Unit,
) {
    val daten by produceState<KrisenDaten?>(null, symbol, waehrung, anzeige) {
        value = null
        value = try {
            coroutineScope {
                val wert = async { state.leveragePrices(symbol) }
                // Total return of the S&P 500 (dollar, from 1988); without it the price index
                val index = async { state.leveragePrices("^SP500TR", mitDividenden = false).ifEmpty { state.leveragePrices(REFERENCE, mitDividenden = false) } }
                val dollar = ExchangeRates.majorCurrency(waehrung) == "USD"
                val zinsW = async { state.financingRate(waehrung, abJahr = 1999).reihe }
                val zinsI = async { if (dollar) null else state.financingRate("USD", abJahr = 1999).reihe }
                val umW = async { state.leverageFxConversion(waehrung, anzeige).reihe }
                val umI = async { state.leverageFxConversion("USD", anzeige) }
                val zw = zinsW.await()
                val ui = umI.await()
                KrisenDaten(wert.await(), index.await(), zw, zinsI.await() ?: zw, umW.await(), ui.reihe, ui.quellen)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }
    val k = daten ?: return
    // Interest and conversion per trading currency: that of the security, for the index that of the dollar; markup and costs from the assumptions
    val krisen = remember(k, hebel, a.aufschlag, a.kosten) {
        HebelSimulator.crisisPeriods(
            k.wert, k.index, hebel,
            HebelSimulator.Annahmen(a.aufschlag, a.kosten, k.zinsWert, umrechnung = k.umWert),
            HebelSimulator.Annahmen(a.aufschlag, a.kosten, k.zinsIndex, umrechnung = k.umIndex),
        )
    }
    val indexGenutzt = krisen.any { it.aus }
    // The appendix names interest and prices of the index only if a crisis falls back on it
    LaunchedEffect(k, indexGenutzt) {
        onIndexQuellen(if (indexGenutzt) (if (ExchangeRates.majorCurrency(waehrung) == "USD") emptyList() else listOf(HebelSimulator.DFF)) + k.quellenIndex else emptyList())
    }
    if (krisen.isEmpty()) return
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    SectionHeader(leverageText("h.krisen.titel"))
    // Column header with color dot like the lines in the history
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(1f))
        listOf(farbeOhne to leverageText("h.mal", leverageNumberText(1.0)), farbeMit to leverageText("h.mal", leverageNumberText(hebel))).forEach { (farbe, name) ->
            Row(Modifier.width(KRISEN_SPALTE.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(farbe))
                Spacer(Modifier.width(6.dp))
                Text(name, style = MaterialTheme.typography.labelMedium, color = grau, maxLines = 1, softWrap = false)
            }
        }
    }
    krisen.forEachIndexed { i, kr ->
        if (i > 0) SeparatorLine()
        val von = Instant.ofEpochMilli(kr.von).atZone(ZoneOffset.UTC).year
        val bis = Instant.ofEpochMilli(kr.bis).atZone(ZoneOffset.UTC).year
        val zeit = if (von == bis) "$von" else leverageText("h.krisen.zeit", "$von", "$bis")
        val e = kr.ergebnis
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(S.ptCrashName(kr.schluessel), style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (kr.aus) zeit + "  " + leverageText("h.krisen.index") else zeit, style = MaterialTheme.typography.labelSmall, color = grau,
                )
            }
            Text(
                Fmt.parseEuroAmount(KRISEN_BETRAG * e.endOhne, 0), style = MaterialTheme.typography.bodyMedium, color = signal.forChange(e.endOhne - 1.0),
                textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(KRISEN_SPALTE.dp),
            )
            Text(
                if (e.totalverlustAm != null) leverageText("h.krisen.total") else Fmt.parseEuroAmount(KRISEN_BETRAG * e.endMit, 0),
                style = MaterialTheme.typography.titleSmall, color = if (e.totalverlustAm != null) signal.down else signal.forChange(e.endMit - 1.0),
                textAlign = TextAlign.End, maxLines = 1, softWrap = false, modifier = Modifier.width(KRISEN_SPALTE.dp),
            )
        }
    }
    ToolNote(leverageText("h.krisen.note", Fmt.parseEuroAmount(KRISEN_BETRAG, 0), if (indexGenutzt) leverageText("h.krisen.noteIndex") else ""))
}
