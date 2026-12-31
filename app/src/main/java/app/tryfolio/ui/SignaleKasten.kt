package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.storeWidgetSignals
import app.tryfolio.AppState
import app.tryfolio.analystData
import app.tryfolio.data.Quote
import app.tryfolio.engine.InsiderTrend
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.Signale
import app.tryfolio.engine.Trendverlauf
import app.tryfolio.i18n.S
import app.tryfolio.market.Bafin
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider

// Signals row below the chart (0.77, before that a box above the chart since 0.76): insiders 90 days, Congress 90 days,
// upgrades and downgrades 30 days, unusual options. Rows without data are omitted, without any row the whole
// row is omitted. No rating: the triangle only shows which side has the larger number (without a side a gray dot).
// The button sits between „Indikatoren“ and „Erweiterter Chart“, expanded the rows follow below.
private enum class Feld { INSIDER, KONGRESS, STUFEN, OPTIONEN }

// Trends briefly (0.77): rank in the Reddit list and mentions this week versus the previous week. Only in the
// expanded row, loaded only on expanding; not in the balance (short-term).
private class TrendKurz(val rang: Int, val aenderung: Double?)

private suspend fun shortTrend(state: AppState, symbol: String, name: String, krypto: Boolean): TrendKurz? {
    val quelle = if (krypto) "all-crypto" else "all-stocks"
    val liste = state.redditTrends(quelle)
    val archiv = state.trendArchive()
    val namen = archiv.namen + liste.associate { Trendverlauf.normal(it.ticker) to it.name }
    val kuerzel = Trendverlauf.tickerForName(symbol, name, namen) ?: return null
    val live = liste.firstOrNull { Trendverlauf.normal(it.ticker) == kuerzel } ?: return null
    val heute = Trendverlauf.dayOf(System.currentTimeMillis())
    val reihe = Trendverlauf.seriesOf(archiv, quelle, kuerzel, REDDIT_ZEITEN.last(), heute)
    val seit = Trendverlauf.seit(archiv, quelle)
    val woche = reihe.takeLast(7).sum()
    val vorwoche = reihe.takeLast(14).take(7).sum()
    // The previous week only counts if the app has already recorded it
    val aenderung = if (seit != null && heute - seit >= 13 && vorwoche > 0) (woche.toDouble() / vorwoche - 1) * 100 else null
    return TrendKurz(live.rang, aenderung)
}

// Window of the Insider and Congress rows: the 90 days up to today. How far the data reaches within it is stated by the row about its data date.
internal fun currentSignalWindow(): app.tryfolio.engine.Konvergenz.Fenster =
    Signale.windowOf(null, app.tryfolio.engine.Uhr.heute())

// Insider trend of the row from the states on the device. Box, balance and widget compute with this function; the
// cards in the sheet behind it take the same transactions and the same window.
internal fun insiderSignal(
    sec: SecInsider.Datei?, bafin: Bafin.Datei?, eu: Map<String, app.tryfolio.market.EuInsider.Datei>,
    welt: Map<String, Pair<String, List<app.tryfolio.market.EuInsider.Geschaeft>>>, symbol: String, isin: String,
): InsiderTrend.Ergebnis? = Signale.insider(
    sec?.geschaefte?.filter { it.k.equals(symbol, true) },
    bafin?.eigengeschaefte?.filter { (isin.isNotBlank() && it.isin == isin) || it.k == symbol },
    welt[symbol]?.second ?: eu.values.map { d -> d.geschaefte.filter { isin.isNotBlank() && it.isin == isin } }.maxByOrNull { it.size },
    null, app.tryfolio.engine.Uhr.heute(),
)

// Are there stored insider filings for the security, from any period (same source order as insiderSignal)?
internal fun hasInsiderSignalData(
    sec: SecInsider.Datei?, bafin: Bafin.Datei?, eu: Map<String, app.tryfolio.market.EuInsider.Datei>,
    welt: Map<String, Pair<String, List<app.tryfolio.market.EuInsider.Geschaeft>>>, symbol: String, isin: String,
): Boolean =
    sec?.geschaefte?.any { it.k.equals(symbol, true) } == true ||
        bafin?.eigengeschaefte?.any { (isin.isNotBlank() && it.isin == isin) || it.k == symbol } == true ||
        welt[symbol]?.second?.isNotEmpty() == true ||
        eu.values.any { d -> d.geschaefte.any { isin.isNotBlank() && it.isin == isin } }

// Day up to which the security's insider data reaches, if it is clearly before today; otherwise null (source order as insiderSignal).
internal fun signalDataUntil(
    sec: SecInsider.Datei?, bafin: Bafin.Datei?, eu: Map<String, app.tryfolio.market.EuInsider.Datei>, symbol: String, isin: String,
): String? {
    val stand = when {
        sec != null && sec.geschaefte.any { it.k.equals(symbol, true) } -> sec.spanFor(symbol).first
        bafin != null && bafin.eigengeschaefte.any { (isin.isNotBlank() && it.isin == isin) || it.k == symbol } -> bafin.stand
        else -> eu.values.filter { d -> d.geschaefte.any { isin.isNotBlank() && it.isin == isin } }.maxOfOrNull { it.stand }
    }
    return Signale.outdatedAsOf(stand, app.tryfolio.engine.Uhr.heute())
}

// Congress row: transactions of House and Senate reported within the window.
internal suspend fun congressSignal(state: AppState, symbol: String): Signale.Kongress? =
    Signale.congressOf(HandelndeLader.loadFrom(state, symbol).eintraege, currentSignalWindow())

// State of the four signals; the balance under „Chancen und Risiken“ takes insiders, Congress and rating changes from the same computation.
internal class SignaleStand(
    val insider: InsiderTrend.Ergebnis?, val kongress: Signale.Kongress?, val stufen: Signale.Stufen?, val optionen: Signale.Optionen?,
    // Insider filings exist, but none in the last 90 days: the row states that and opens the twelve months
    val insiderAelter: Boolean = false,
    // Day up to which the insider data reaches, if it is clearly before today
    val datenBis: String? = null,
) {
    // Direction per signal in row order: > 0 left (green), < 0 right (red), 0 no side
    val richtungen: List<Double>
        get() = listOfNotNull(
            insider?.let { it.kaufBetrag - it.verkaufBetrag },
            kongress?.let { (it.kaeufe - it.verkaeufe).toDouble() },
            stufen?.let { (it.hoch - it.ab).toDouble() },
            optionen?.let { 0.0 },
        )
}

@Composable
internal fun rememberSignals(
    state: AppState, symbol: String, isin: String, profile: MarketApi.Profile?, usWert: Boolean, aktiv: Boolean,
    // [0.90] false as long as the insiders' network data is still pending: the insider row then stays empty (placeholder) instead of jumping with the interim state
    insiderBereit: Boolean = true,
): SignaleStand? {
    // Only the states on the device, without a fetch, as in opportunities and risks
    LaunchedEffect(symbol, isin, aktiv) {
        if (!aktiv) return@LaunchedEffect
        runCatching { state.secWithoutNetwork() }
        runCatching { state.loadBafin(netz = false) }
        if (isin.length == 12) {
            app.tryfolio.market.EuInsider.countryForIsin(isin)?.let { runCatching { state.loadEuInsiders(it, netz = false) } }
        }
    }
    val sec by state.sec.collectAsStateWithLifecycle()
    val bafin by state.bafin.collectAsStateWithLifecycle()
    val eu by state.euInsider.collectAsStateWithLifecycle()
    val welt by state.weltInsider.collectAsStateWithLifecycle()
    val jetzt = remember { System.currentTimeMillis() }
    val insider: InsiderTrend.Ergebnis? = remember(sec, bafin, eu, welt, symbol, isin, insiderBereit) { if (insiderBereit) insiderSignal(sec, bafin, eu, welt, symbol, isin) else null }
    // The window always reaches up to today; the data date is stated in the row if it lags behind today
    val datenBis = remember(sec, bafin, eu, symbol, isin, insiderBereit) { if (insiderBereit) signalDataUntil(sec, bafin, eu, symbol, isin) else null }
    val insiderAelter = remember(sec, bafin, eu, welt, symbol, isin, insiderBereit) { insiderBereit && hasInsiderSignalData(sec, bafin, eu, welt, symbol, isin) }
    // Freshly read House of Representatives filings (also in the sheet „Wer handelt den Wert“) count in the row immediately, so that row,
    // balance and list show the same set. While reading many filings, the computation waits until nothing new has arrived for one second.
    val gelesenFluss = remember(state) { state.copy?.gelesen ?: kotlinx.coroutines.flow.MutableStateFlow(0) }
    val frischGelesen by gelesenFluss.collectAsStateWithLifecycle()
    // The number only appears once the filing index is loaded and the security's equivalent listings are known
    val verzeichnisFluss = remember(state) { state.copy?.stand ?: kotlinx.coroutines.flow.MutableStateFlow(app.tryfolio.market.CopyRepository.Stand()) }
    val verzeichnis by verzeichnisFluss.collectAsStateWithLifecycle()
    val familien by app.tryfolio.market.Gleichwerte.familien.collectAsStateWithLifecycle()
    val familie = familien[symbol]
    val kongress by produceState<Signale.Kongress?>(null, symbol, usWert, aktiv, verzeichnis.laedt, verzeichnis.geladenAm, familie, frischGelesen) {
        if (frischGelesen > 0) kotlinx.coroutines.delay(1_000L)
        value = if (!aktiv || !usWert || verzeichnis.laedt) null else runCatching { congressSignal(state, symbol) }.getOrNull()
    }
    val stufen by produceState<Signale.Stufen?>(null, symbol, profile?.country, aktiv) {
        value = if (!aktiv) null else runCatching { state.analystData(symbol, profile?.country) }.getOrNull()?.let { Signale.recentRatingChanges(it.verlauf.urteile, jetzt) }
    }
    val optionen by produceState<Signale.Optionen?>(null, symbol, usWert, aktiv) {
        value = if (!aktiv || !usWert) null else runCatching { state.market.optionChain(symbol) }.getOrNull()
            ?.let { Signale.optionsOf(Optionsanalyse.evaluate(it.first, it.second)) }
    }
    val ins = insider?.takeIf { it.kaeufer + it.verkaeufer > 0 }
    // A signals widget for this security shows the same state as the page
    LaunchedEffect(symbol, aktiv, ins, kongress, stufen, optionen) {
        if (aktiv) runCatching { state.storeWidgetSignals(symbol, app.tryfolio.widgetSignalRows(ins, kongress, stufen, optionen)) }
    }
    return remember(aktiv, ins, kongress, stufen, optionen, insiderAelter, datenBis) {
        if (!aktiv || (ins == null && kongress == null && stufen == null && optionen == null && !insiderAelter)) null
        else SignaleStand(ins, kongress, stufen, optionen, insiderAelter = ins == null && insiderAelter, datenBis = datenBis)
    }
}

// Button in the row below the chart: only the word „Signale“, a tap expands the list.
@Composable
internal fun SignalsButton(state: AppState, symbol: String, stand: SignaleStand, offen: Boolean, aufZu: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    WidgetLongPress(state, app.tryfolio.data.WidgetVorgabe.signalsOf(symbol)) {
        Row(
            Modifier.textClick(4.dp, onClick = aufZu).heightIn(min = 48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Plain text button like „Indikatoren“ and „Erweiterter Chart“: without direction marks and without an arrow
            Text(
                S.sigTitel, style = MaterialTheme.typography.labelSmall, color = if (offen) MaterialTheme.colorScheme.onSurface else grau,
                fontWeight = if (offen) androidx.compose.ui.text.font.FontWeight.SemiBold else null, maxLines = 1, softWrap = false,
            )
        }
    }
}

// Expanded rows with details on tap
@Composable
internal fun SignalsList(
    state: AppState, symbol: String, isin: String, name: String, quote: Quote?, profile: MarketApi.Profile?, stand: SignaleStand,
    usWert: Boolean, euInsider: Boolean, seite: SeitenWaehrung, krypto: Boolean = false, onTrends: (() -> Unit)? = null, onOpenRoute: (String) -> Unit,
) {
    var offen by remember(symbol) { mutableStateOf<Feld?>(null) }
    val trend by produceState<TrendKurz?>(null, symbol) { value = runCatching { shortTrend(state, symbol, name, krypto) }.getOrNull() }
    // Rare insider purchase (US filings only): a small line on the insider row, the details are in the sheet
    val sec by state.sec.collectAsStateWithLifecycle()
    val selten by produceState<String?>(null, symbol, sec, usWert) {
        val d = sec
        value = if (!usWert || d == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            runCatching { rareTradesForSecurity(d, d.geschaefte.filter { it.k.equals(symbol, true) }).firstOrNull()?.let { rarityText(it) } }.getOrNull()
        }
    }
    // Dollar amounts in the display currency like the options premium, so that dollars do not stand next to euros
    val geld: (Double) -> String = { Fmt.compactDollar(it) }
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        if (usWert) ConvergenceSummary(state, symbol) { onOpenRoute(CopyRouten.KONVERGENZ) }
        // Data date if it is clearly before today: says how far the 90 days are actually filled
        val datenStand = stand.datenBis?.let { S.insAsOf(Fmt.date(app.tryfolio.market.Politik.dayOf(it))) }
        stand.insider?.let { i ->
            val netto = i.kaufBetrag - i.verkaufBetrag
            SignalRow(
                S.sgInsider, S.sgInsiderValue(i.kaeufer, i.verkaeufer), if (usWert && netto != 0.0) S.sgNet((if (netto > 0) "+" else "−") + geld(kotlin.math.abs(netto))) else null,
                netto, i.kaufBetrag.toFloat(), i.verkaufBetrag.toFloat(), unter2 = listOfNotNull(selten, datenStand).joinToString("  ").ifBlank { null }, faerben = true,
            ) { offen = Feld.INSIDER }
        }
        // Filings exist, but none in the last 90 days: the row says so, the sheet shows the twelve months
        if (stand.insider == null && stand.insiderAelter) {
            SignalRow(S.sgInsider, app.tryfolio.i18n.Marker0212Texte.t("insider.keine"), datenStand, 0.0, 0f, 0f) { offen = Feld.INSIDER }
        }
        stand.kongress?.let { k ->
            SignalRow(
                S.sgKongress, S.sgBuysSales(k.kaeufe, k.verkaeufe), null,
                (k.kaeufe - k.verkaeufe).toDouble(), k.kaeufe.toFloat(), k.verkaeufe.toFloat(), faerben = true,
            ) { offen = Feld.KONGRESS }
        }
        stand.stufen?.let { s ->
            SignalRow(
                S.sgStufungenKurz, S.sgHighsLowsShort(s.hoch, s.ab), null,
                (s.hoch - s.ab).toDouble(), s.hoch.toFloat(), s.ab.toFloat(), faerben = true,
            ) { offen = Feld.STUFEN }
        }
        stand.optionen?.let { o ->
            SignalRow(
                S.sgOptionen, S.sgOptionsValue(o.anzahl, o.calls, o.puts), S.sgPremium(Fmt.compactDollar(o.praemie)),
                0.0, o.calls.toFloat(), o.puts.toFloat(), faerben = true,
            ) { offen = Feld.OPTIONEN }
        }
        trend?.let { t ->
            SignalRow(
                S.sgTrends, S.sgTrendValue(t.rang, t.aenderung?.let { Fmt.signedPct(it, 0) }), null,
                t.aenderung ?: 0.0, 0f, 0f,
            ) { onTrends?.invoke() ?: onOpenRoute("maerkte/trends") }
        }
        // [0.88 wave 3] Review of the signals: how often the price moved in their direction after earlier signals, collapsed
        SignalReview(state, symbol, usWert)
    }

    val schliessen = { offen = null }
    // If a sheet opens a subpage, it waits and after going back is at the same position again
    if (offen != null) ReturnableSheet("signale-detail") { w -> when (offen) {
        Feld.INSIDER -> InsiderSheet(state, symbol, isin, name, usWert, euInsider, oeffnen = { w.leave(); onOpenRoute(it) }, onDismiss = schliessen)
        Feld.KONGRESS -> CongressSheet(state, symbol, name, usWert, stand.kongress, oeffnen = { w.leave(); onOpenRoute(it) }, onDismiss = schliessen)
        Feld.STUFEN -> AnalystSheet(state, symbol, name, profile, seite, oeffnen = { w.leave(); onOpenRoute(it) }) { offen = null }
        Feld.OPTIONEN -> ValuationDetailSheet(S.opTitel, name, schliessen) {
            val hv by produceState<Double?>(null, symbol) { value = runCatching { state.measuredVolatility(symbol) }.getOrNull() }
            OptionsCard(state, symbol, quote?.nativeCurrency?.ifBlank { null } ?: "USD", hv, kopf = false, onDerivat = { w.leave(); onOpenRoute("derivative/$it") }, onListe = { r -> w.leave(); onOpenRoute(r) })
        }
        null -> {}
    } }
}

// A compact row: triangle for the larger side, label left, number right, optionally a small line
// below, plus a thin bar made of the left (green) and right side (red). richtung 0: no triangle.
@Composable
internal fun SignalRow(titel: String, wert: String, unter: String?, richtung: Double, links: Float, rechts: Float, unter2: String? = null, faerben: Boolean = false, onClick: (() -> Unit)? = null) {
    val signal = LocalSignal.current
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 4.dp)) {
        Row {
            Box(Modifier.width(14.dp).align(Alignment.CenterVertically)) { DirectionTriangle(richtung) }
            Text(titel, Modifier.weight(1f).alignByBaseline(), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(8.dp))
            // Green on the left, red on the right like the bar below (buyers and sellers, calls and puts)
            if (faerben) Text(sideColors(wert, signal.up, signal.down, grau), Modifier.alignByBaseline(), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            else Text(wert, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
        }
        unter?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(start = 14.dp)) }
        unter2?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(start = 14.dp)) }
        val summe = links + rechts
        if (summe > 0f) {
            val anteil = links / summe
            Row(Modifier.padding(start = 14.dp, top = 3.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))) {
                if (anteil > 0f) Box(Modifier.weight(anteil).fillMaxHeight().background(signal.up))
                if (anteil < 1f) Box(Modifier.weight(1f - anteil).fillMaxHeight().background(signal.down))
            }
        }
    }
}

// Value with two sides, separated by " · " ("3 Käufer · 1 Verkäufer", "5 · 3 Calls · 2 Puts"): the second-to-last item green,
// the last red, a preceding total and the separators in the text color.
internal fun sideColors(wert: String, hoch: androidx.compose.ui.graphics.Color, runter: androidx.compose.ui.graphics.Color, trenner: androidx.compose.ui.graphics.Color): androidx.compose.ui.text.AnnotatedString {
    val teile = wert.split("  ")
    if (teile.size < 2) return androidx.compose.ui.text.AnnotatedString(wert)
    return androidx.compose.ui.text.buildAnnotatedString {
        teile.forEachIndexed { i, t ->
            if (i > 0) withStyle(androidx.compose.ui.text.SpanStyle(color = trenner)) { append("  ") }
            when (i) {
                teile.size - 2 -> withStyle(androidx.compose.ui.text.SpanStyle(color = hoch)) { append(t) }
                teile.size - 1 -> withStyle(androidx.compose.ui.text.SpanStyle(color = runter)) { append(t) }
                else -> append(t)
            }
        }
    }
}
