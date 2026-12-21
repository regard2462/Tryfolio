package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Aktienkennzahlen
import app.tryfolio.engine.Eingepreist
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Fruehindikatoren.ImPreis
import app.tryfolio.engine.Fruehwarnung
import app.tryfolio.engine.SeitMeldung
import app.tryfolio.engine.Tendenz
import app.tryfolio.engine.TendenzRueckblick
import app.tryfolio.i18n.S
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

// Building block „Im Preis?“ (Priced in?) (5.92): a line with traffic light and sentence, whether a signal is already in the price; a tap shows
// today versus usual, the futures curve, the strength of the relationship and the period, the info icon the limits.
// For early signals (estimate from history, engine/Eingepreist.kt) and for dated signals such as
// insider purchases, upgrades and downgrades or purchases by representatives (run since the signal versus the home index).
// Without an estimate SinceReportRow shows the market's move since the filing.

// State of the signal for the sentence: -1 scarce, 0 usual, 1 plentiful (for drought: much drought).
private fun situationNumber(l: Fruehindikatoren.Lage?): Int = when (l) {
    Fruehindikatoren.Lage.DARUNTER, Fruehindikatoren.Lage.KNAPP -> -1
    Fruehindikatoren.Lage.REICHLICH, Fruehindikatoren.Lage.DARUEBER -> 1
    else -> 0
}

private fun verdictNumber(u: Eingepreist.Urteil): Int = when (u) {
    Eingepreist.Urteil.PASST -> 0
    Eingepreist.Urteil.HOEHER -> 1
    else -> 2
}

// Tendency (computation in engine/Eingepreist.kt, there also for the backtest): +1 rather long, -1 rather short, 0 no
// clear direction; for interest rates relative to bonds.
internal fun tendencyOf(e: Eingepreist.Einordnung, mass: Fruehindikatoren.Mass? = null): Int =
    Eingepreist.tendencyOf(e, umgekehrt = mass == Fruehindikatoren.Mass.ZINS)

// For dated signals: direction of the signal while only part of it has run.
internal fun tendencyOf(g: Eingepreist.Gelaufen): Int = Eingepreist.tendencyOf(g)

// What the tendency refers to, if it is not clear from the page.
private fun tendencySubject(ip: ImPreis): String? = when (ip.mass) {
    Fruehindikatoren.Mass.ZINS -> S.epWasAnleihen
    Fruehindikatoren.Mass.AIRLINES -> S.epWasAirlines
    Fruehindikatoren.Mass.PREIS -> S.epGrainName(ip.markt)
    // The futures curve says something different from the inventory level next to it; the line therefore names its basis (round 8b, 990)
    Fruehindikatoren.Mass.KURVE -> app.tryfolio.i18n.Runde8bTexte.t("ip.kurve")
    Fruehindikatoren.Mass.BRANCHE -> S.epSectorName(ip.markt)
}

// blass: the tendency brought no proven advantage in the past, the direction is only shown in grey (5.92 look back).
@Composable
internal fun TendencyText(richtung: Int, was: String?, modifier: Modifier = Modifier, blass: Boolean = false) {
    val sig = LocalSignal.current
    Text(
        S.epTendency(richtung, was), style = MaterialTheme.typography.labelMedium,
        color = when { blass -> MaterialTheme.colorScheme.onSurfaceVariant; richtung > 0 -> sig.up; richtung < 0 -> sig.down; else -> MaterialTheme.colorScheme.onSurfaceVariant },
        modifier = modifier.padding(top = 2.dp),
    )
}

// ------------------------------------------------------------ Look back (5.92)

// Bundled record of the tendency (engine/TendenzRueckblick.kt, built with :desktop:tendenzRueckblick), read once.
internal val RUECKBLICK: TendenzRueckblick.Datei? by lazy {
    runCatching { TendenzRueckblick.readFrom(app.tryfolio.plattform.Plattform.asset("indikatoren/tendenz_rueckblick.json").decodeToString()) }.getOrNull()
}

internal fun lookBack(schluessel: String, ampel: Fruehwarnung.Ampel? = null): TendenzRueckblick.Bilanz? =
    TendenzRueckblick.balanceOf(RUECKBLICK?.signale?.get(schluessel), ampel)

private fun averageText(v: Double, einheit: String): String =
    if (einheit == TendenzRueckblick.PUNKTE) S.trPointsText((if (v > 0) "+" else "") + Fmt.num(v, 2).replace('-', '−')) else Fmt.signedPct(v * 100, 1)

// Short record below the tendency: proven with hit rate, period, return and cases, otherwise „ohne Vorteil“ (no advantage).
@Composable
internal fun ReviewRow(b: TendenzRueckblick.Bilanz?) {
    b ?: return
    val z = b.zeitraum
    Text(
        when {
            !b.geprueft -> S.trNotChecked(b.signal.status == TendenzRueckblick.ZU_KURZ)
            z != null -> S.trEarlier(b.gruppe == "rot", Fmt.pct(z.treffer * 100, 0), Fmt.pct(z.grund * 100, 0), z.wochen, averageText(z.mittel, b.signal.einheit), z.unabhaengig)
            else -> S.trOhneVorteil
        },
        style = MaterialTheme.typography.labelSmall,
        color = if (z != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// Expanded: per period hit rate, rate without signal, return in the direction of the tendency and independent cases.
@Composable
private fun ReviewParticulars(b: TendenzRueckblick.Bilanz?) {
    if (b == null || !b.geprueft || b.liste.isEmpty()) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Text(S.trDetailTitel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
    b.liste.forEach { z ->
        Text(
            S.trDetailLine(z.wochen, Fmt.pct(z.treffer * 100, 0), Fmt.pct(z.grund * 100, 0), averageText(z.mittel, b.signal.einheit), z.unabhaengig, z.belegt),
            style = MaterialTheme.typography.labelSmall, color = if (z.belegt) MaterialTheme.colorScheme.onSurface else grau,
        )
    }
    if (b.signal.von.isNotBlank()) Text(S.trChecked(b.signal.von.take(4), b.signal.bis.take(4)), style = MaterialTheme.typography.labelSmall, color = grau)
}

// Practice suggestion for a proven tendency: the app's warrant (call for long, put for short), strike at the money,
// term about 1.5 times the proven period. A tap issues the warrant and opens its page.
@Composable
internal fun BetSuggestion(state: AppState, symbol: String, richtung: Int, wochen: Int, oeffnen: (String) -> Unit) {
    var w by remember(symbol, richtung, wochen) { mutableStateOf<TendenzRueckblick.Wette?>(null) }
    LaunchedEffect(symbol, richtung, wochen) {
        w = runCatching {
            val spot = state.dailyCloses(symbol).lastOrNull()?.close
            if (spot == null) null else TendenzRueckblick.betOf(symbol, richtung, wochen, spot, state.volatilityFor(symbol))
        }.getOrNull()
    }
    val x = w ?: return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val scope = rememberCoroutineScope()
    Column(
        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { scope.launch { state.derivativeForOption(x.symbol, x.call, x.strike, x.verfallTag)?.let { oeffnen("derivative/$it") } } }
            .padding(10.dp),
    ) {
        Text(S.trIdeaTitle(x.call, S.trUnderlyingName(symbol)), style = MaterialTheme.typography.labelLarge, color = LocalSignal.current.link)
        Text(
            S.trIdeaData(Fmt.num(x.strike, if (x.strike % 1.0 == 0.0) 0 else 2), Fmt.date(x.verfall), Fmt.num(x.hebel, 1)),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(S.trIdeaRisk(Fmt.pct(x.zeitwertWoche * 100, 1)), style = MaterialTheme.typography.bodySmall, color = grau)
        Text(S.trIdeeHinweis, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(top = 2.dp))
    }
}

// Suggestions for an early signal, only with a proven tendency and with a direction.
@Composable
private fun Suggestions(state: AppState?, oeffnen: ((String) -> Unit)?, schluessel: String, b: TendenzRueckblick.Bilanz?, richtung: Int) {
    val z = b?.zeitraum ?: return
    if (state == null || oeffnen == null || richtung == 0) return
    TendenzRueckblick.signalUnderlyings(schluessel).forEach { (symbol, faktor) -> BetSuggestion(state, symbol, richtung * faktor, z.wochen, oeffnen) }
}

// Sentence of classification in the UI language.
internal fun pricedInSentence(ip: ImPreis, lage: Fruehindikatoren.Lage?): String {
    val e = ip.einordnung
    if (e.urteil == Eingepreist.Urteil.UNKLAR) return S.epKeine
    val u = verdictNumber(e.urteil)
    return when (ip.schluessel) {
        Fruehindikatoren.DUERRE -> S.epDroughtSentence(u, situationNumber(lage) == 1)
        Fruehindikatoren.FLUGGAESTE -> S.epFlightSentence(u)
        Fruehindikatoren.ERSTANTRAEGE -> S.epClaimsSentence(u)
        in Fruehindikatoren.ERSATZ_MARKT -> S.epFallbackSentence(ip.schluessel, ip.markt, u)
        else -> S.epInventorySentence(u, situationNumber(lage), gas = ip.schluessel == Fruehindikatoren.GAS_US || ip.schluessel == Fruehindikatoren.GAS_EU, kurve = ip.mass == Fruehindikatoren.Mass.KURVE)
    }
}

// State of the market in words (today or usual).
private fun pricedInMeasureText(ip: ImPreis, y: Double): String = when (ip.mass) {
    Fruehindikatoren.Mass.KURVE -> S.epCurve(Fmt.num(abs(y), 1) + " %", y >= 0)
    Fruehindikatoren.Mass.PREIS -> S.epPrice(Fmt.pct(abs(y), 1), y >= 0, S.epGrain(ip.markt))
    Fruehindikatoren.Mass.AIRLINES -> S.epAirlines(Fmt.pct(abs(y), 1), y >= 0)
    Fruehindikatoren.Mass.ZINS -> S.epRate(Fmt.num(abs(y), 2))
    Fruehindikatoren.Mass.BRANCHE -> S.epSector(ip.markt, Fmt.pct(abs(y), 1), y >= 0)
}

@Composable
private fun PricedInSignal(a: Fruehwarnung.Ampel?) {
    if (a != null) TrafficLightDot(earlyWarningLightSymbol(a), earlyWarningLightColor(a))
    else TrafficLightDot(AmpelZeichen.HINWEIS, MaterialTheme.colorScheme.surfaceContainerHighest)
}

// Line below an early signal: traffic light, „Im Preis?“ and sentence, tendency with look back and for a proven tendency a
// practice suggestion (state and oeffnen for that); expanded the details.
@Composable
internal fun PricedInRow(
    ip: ImPreis, lage: Fruehindikatoren.Lage?, modifier: Modifier = Modifier, state: AppState? = null, oeffnen: ((String) -> Unit)? = null,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var auf by remember(ip.schluessel) { mutableStateOf(false) }
    var info by rememberSheetOpen("ImPreis:info#1")
    val e = ip.einordnung
    val richtung = tendencyOf(e, ip.mass)
    val schluessel = TendenzRueckblick.keyOf(ip.schluessel, ip.markt)
    val bilanz = remember(schluessel, e.ampel) { lookBack(schluessel, e.ampel) }
    Column(modifier.fillMaxWidth().clickable { auf = !auf }.animateContentSize().padding(start = 48.dp, end = 20.dp, top = 2.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            PricedInSignal(e.ampel)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(S.epTitel, style = MaterialTheme.typography.labelMedium)
                Text(pricedInSentence(ip, lage), style = MaterialTheme.typography.bodySmall, color = grau)
                TendencyText(richtung, tendencySubject(ip), blass = bilanz != null && !bilanz.belegt)
                if (richtung != 0) ReviewRow(bilanz)
                if (e.schaetzung.staerke == Eingepreist.Staerke.SCHWACH) Text(S.epUnsicher, style = MaterialTheme.typography.labelSmall, color = grau)
                Suggestions(state, oeffnen, schluessel, bilanz, richtung)
            }
        }
        if (!auf) return@Column
        Column(Modifier.padding(start = 22.dp, top = 6.dp)) {
            Text(S.epToday(pricedInMeasureText(ip, e.y)), style = MaterialTheme.typography.bodySmall)
            if (e.urteil != Eingepreist.Urteil.UNKLAR) {
                Text(S.epUsual(pricedInMeasureText(ip, e.erwartet)), style = MaterialTheme.typography.bodySmall)
                if (e.urteil != Eingepreist.Urteil.PASST) {
                    val hoeher = e.urteil == Eingepreist.Urteil.HOEHER
                    Text(S.epRare(Fmt.pct(if (hoeher) 100 - e.perzentil else e.perzentil, 0), hoeher), style = MaterialTheme.typography.bodySmall, color = grau)
                }
            }
            if (ip.kurve.size >= 2) {
                Text(S.epKurveTitel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                ContractCurveLine(ip.kurve)
            }
            ip.zusatz?.let { z ->
                Text(S.epZusatzTitel, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 2.dp)) {
                    PricedInSignal(z.ampel)
                    Spacer(Modifier.width(6.dp))
                    Column {
                        val zr = tendencyOf(z)
                        val zb = remember(z.ampel) { lookBack(TendenzRueckblick.ZYKLISCH, z.ampel) }
                        Text(if (z.urteil == Eingepreist.Urteil.UNKLAR) S.epKeine else S.epCyclicalSentence(verdictNumber(z.urteil)), style = MaterialTheme.typography.bodySmall, color = grau)
                        TendencyText(zr, S.epWasZyklisch, blass = zb != null && !zb.belegt)
                        if (zr != 0) ReviewRow(zb)
                        Suggestions(state, oeffnen, TendenzRueckblick.ZYKLISCH, zb, zr)
                        Text(S.epToday(S.epCyclical(Fmt.pct(abs(z.y), 1), z.y >= 0)), style = MaterialTheme.typography.labelSmall, color = grau)
                        Text(S.epStrength(z.schaetzung.staerke.ordinal, Fmt.pct(z.schaetzung.r2 * 100, 0)), style = MaterialTheme.typography.labelSmall, color = grau)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(top = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(S.epStrength(e.schaetzung.staerke.ordinal, Fmt.pct(e.schaetzung.r2 * 100, 0)), style = MaterialTheme.typography.labelSmall, color = grau)
                    Text(S.epPeriod(e.schaetzung.n, yearMonthLabel(e.schaetzung.von), yearMonthLabel(e.schaetzung.bis)), style = MaterialTheme.typography.labelSmall, color = grau)
                    ReviewParticulars(bilanz)
                }
            }
        }
    }
    if (info) MarketInfoSheet(S.epTitel, S.epInfo + "\n\n" + S.trInfo + "\n\n" + S.epRisks(ip.mass.name)) { info = false }
}

// Without an estimate from history (0.68): move of the matching market price since the filing and whether it ran in the direction
// of the filing (engine/SeitMeldung.kt); without a matching market or without prices a short sentence about it.
@Composable
internal fun SinceReportRow(state: AppState, x: Fruehindikatoren.Signal, getreide: String? = null, modifier: Modifier = Modifier) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val markt = remember(x.schluessel, getreide) { SeitMeldung.marketOf(x.schluessel, getreide) }
    val richtung = when (Tendenz.earlySignalStance(x).richtung) {
        Tendenz.Richtung.BULLISH -> 1
        Tendenz.Richtung.BEARISH -> -1
        else -> 0
    }
    val ab = SeitMeldung.filingDay(x.schluessel, x.stand)
    var geladen by remember(markt, ab, richtung) { mutableStateOf(false) }
    var ergebnis by remember(markt, ab, richtung) { mutableStateOf<SeitMeldung.Ergebnis?>(null) }
    LaunchedEffect(markt, ab, richtung) {
        if (markt == null) return@LaunchedEffect
        ergebnis = runCatching {
            val kurse = state.dailyCloses(markt)
            val index = SeitMeldung.comparisonOf(x.schluessel)?.let { state.dailyCloses(it) }
            withContext(Dispatchers.Default) { SeitMeldung.calculate(markt, kurse, index, ab, richtung) }
        }.getOrNull()
        geladen = true
    }
    if (markt != null && !geladen) return
    val datum = Fmt.date(ab * TAG_MS + TAG_MS / 2)
    val e = ergebnis
    val lauf = e?.lauf
    val bewegung = e?.bewegung
    Column(modifier.fillMaxWidth().padding(start = 48.dp, end = 20.dp, top = 2.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            PricedInSignal(null)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(S.epTitel, style = MaterialTheme.typography.labelMedium)
                if (markt == null) {
                    Text(S.smNichtMessbar, style = MaterialTheme.typography.bodySmall, color = grau)
                } else if (e == null) {
                    Text(S.smKeineKurse, style = MaterialTheme.typography.bodySmall, color = grau)
                } else if (lauf == null || bewegung == null) {
                    Text(S.smNotYet(datum), style = MaterialTheme.typography.bodySmall, color = grau)
                } else {
                    Text(S.smSince(datum, S.smMarket(markt), Fmt.signedPct(bewegung * 100, 1)), style = MaterialTheme.typography.bodySmall)
                    Text(S.smRun(lauf.ordinal), style = MaterialTheme.typography.bodySmall, color = grau)
                }
            }
        }
    }
}

private fun yearMonthLabel(tag: Long): String = Fmt.monthShortYear(YearMonth.from(LocalDate.ofEpochDay(tag)))

// The four next contracts as a small line, below it delivery month and price.
@Composable
private fun ContractCurveLine(kurve: List<Pair<Eingepreist.Kontrakt, Double>>) {
    val farbe = MaterialTheme.colorScheme.onSurface
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val linie = MaterialTheme.colorScheme.outlineVariant
    val preise = kurve.map { it.second }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val lo = preise.min()
            val hi = preise.max()
            val spanne = (hi - lo).takeIf { it > 0 } ?: (abs(hi) * 0.02 + 1e-9)
            val rand = 6.dp.toPx()
            val breite = size.width / kurve.size
            fun pointOf(i: Int) = Offset(breite * (i + 0.5f), (rand + (size.height - 2 * rand) * (1 - (preise[i] - lo) / spanne)).toFloat())
            drawLine(linie, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 1.dp.toPx())
            val p = Path()
            preise.indices.forEach { i -> val o = pointOf(i); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
            drawPath(p, farbe, style = Stroke(2.dp.toPx()))
            preise.indices.forEach { i -> drawCircle(farbe, 3.dp.toPx(), pointOf(i)) }
        }
        Row(Modifier.fillMaxWidth()) {
            kurve.forEach { (k, v) ->
                Text(
                    Fmt.monthShortYear(YearMonth.of(k.jahr, k.monat)) + "\n" + Fmt.num(v, if (v < 20) 3 else 2),
                    style = MaterialTheme.typography.labelSmall, color = grau, textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// ------------------------------------------------------------ Dated signals

// Return since the signal versus the home index with classification. art: INSIDER, HOCH, AB, MELDUNG or HINWEIS.
// frueherZeiten: earlier signals of the same kind for this security (ms), for the comparison after six months.
// titel: heading above the line, null for none. oeffnen: routes for the practice suggestion, without it none.
@Composable
internal fun PricedInSinceRow(
    state: AppState, symbol: String, zeit: Long, richtung: Int, art: String, land: String? = null,
    frueherZeiten: List<Long> = emptyList(), titel: String? = null, modifier: Modifier = Modifier, oeffnen: ((String) -> Unit)? = null,
) {
    var ergebnis by remember(symbol, zeit) { mutableStateOf<Pair<Eingepreist.Gelaufen, String?>?>(null) }
    LaunchedEffect(symbol, zeit, richtung) {
        ergebnis = runCatching { pricedInSince(state, symbol, zeit, richtung, land, frueherZeiten) }.getOrNull()
    }
    val (g, indexName) = ergebnis ?: return
    AlreadyMovedRow(g, indexName, art, titel, modifier, symbol, state, oeffnen)
}

// Load prices and index and classify; null without prices.
internal suspend fun pricedInSince(
    state: AppState, symbol: String, zeit: Long, richtung: Int, land: String?, frueherZeiten: List<Long>,
): Pair<Eingepreist.Gelaufen, String?>? {
    val kurse = state.dailyCloses(symbol).takeIf { it.size > 5 } ?: return null
    val idx = Aktienkennzahlen.index(symbol, land)
    val index = idx?.let { state.dailyCloses(it.first).takeIf { k -> k.size > 5 } }
    return withContext(Dispatchers.Default) {
        val frueher = Eingepreist.previousMoves(kurse, index, frueherZeiten)
        Eingepreist.priorRun(kurse, index, zeit, richtung, frueher)?.let { it to idx?.second?.takeIf { index != null } }
    }
}

// Title with addition: the first line is the title, a second one is small below it
@Composable
private fun TitleWithSuffix(text: String, stil: TextStyle, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(text.substringBefore('\n'), style = stil)
        val zusatz = text.substringAfter('\n', "")
        if (zusatz.isNotEmpty()) Text(zusatz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// With symbol, state and oeffnen a practice suggestion on the security itself appears for a proven tendency.
@Composable
internal fun AlreadyMovedRow(
    g: Eingepreist.Gelaufen, indexName: String?, art: String, titel: String?, modifier: Modifier = Modifier,
    symbol: String? = null, state: AppState? = null, oeffnen: ((String) -> Unit)? = null,
) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var auf by remember { mutableStateOf(false) }
    var info by rememberSheetOpen("ImPreis:info#2")
    val richtung = tendencyOf(g)
    val bilanz = remember(art) { lookBack(art) }
    Column(modifier.fillMaxWidth().clickable { auf = !auf }.animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        titel?.let { TitleWithSuffix(it, MaterialTheme.typography.titleSmall, Modifier.padding(bottom = 4.dp)) }
        Row(verticalAlignment = Alignment.Top) {
            PricedInSignal(g.ampel)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(S.epSince(art, Fmt.signedPct(g.mehr * 100, 1), indexName), style = MaterialTheme.typography.bodyMedium)
                Text(S.epRun(g.lauf.ordinal), style = MaterialTheme.typography.bodySmall, color = grau)
                TendencyText(richtung, null, blass = bilanz != null && !bilanz.belegt)
                if (richtung != 0) ReviewRow(bilanz)
                val z = bilanz?.zeitraum
                if (z != null && richtung != 0 && symbol != null && state != null && oeffnen != null) BetSuggestion(state, symbol, richtung, z.wochen, oeffnen)
            }
        }
        if (!auf) return@Column
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(start = 26.dp, top = 4.dp)) {
            Column(Modifier.weight(1f)) {
                val s = g.schnitt
                Text(
                    if (s != null) S.epEarlier(Fmt.signedPct(s * g.richtung * 100, 1), g.n) else S.epBenchmarkValue(Fmt.pct(Eingepreist.RICHTWERT * 100, 0)),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(S.epTradingDays(g.tage), style = MaterialTheme.typography.labelSmall, color = grau)
                ReviewParticulars(bilanz)
            }
        }
    }
    if (info) MarketInfoSheet(S.epTitel, S.epSeitInfo + "\n\n" + S.trInfo + "\n\n" + S.epRisks("SEIT")) { info = false }
}

// Most recent insider purchase of a security from the filings on the device (SEC, BaFin, Europe, further countries), at most
// 180 days old; the earlier purchases serve as comparison after six months.
@Composable
internal fun InsiderPricedIn(state: AppState, symbol: String, isin: String, oeffnen: ((String) -> Unit)? = null) {
    val sec by state.sec.collectAsStateWithLifecycle()
    val bafin by state.bafin.collectAsStateWithLifecycle()
    val eu by state.euInsider.collectAsStateWithLifecycle()
    val welt by state.weltInsider.collectAsStateWithLifecycle()
    val tage = remember(sec, bafin, eu, welt, symbol, isin) {
        val l = ArrayList<String>()
        sec?.geschaefte?.filter { it.kauf && it.wert > 0 && it.k.equals(symbol, true) }?.forEach { l += it.d }
        if (isin.length == 12) {
            bafin?.eigengeschaefte?.filter { it.kauf && it.isin == isin }?.forEach { l += it.d }
            eu.values.forEach { d -> d.geschaefte.filter { it.kauf && it.isin == isin }.forEach { l += it.d } }
        }
        welt[symbol]?.second?.filter { it.kauf }?.forEach { l += it.d }
        l.mapNotNull { runCatching { LocalDate.parse(it.trim().take(10)).toEpochDay() }.getOrNull() }.distinct().sorted()
    }
    val letzter = tage.lastOrNull()?.takeIf { it >= LocalDate.now().toEpochDay() - 180 } ?: return
    PricedInSinceRow(
        state, symbol, letzter * TAG_MS + TAG_MS / 2, 1, "INSIDER",
        frueherZeiten = tage.dropLast(1).map { it * TAG_MS + TAG_MS / 2 }, titel = S.epInsiderTitel, oeffnen = oeffnen,
    )
}

private const val TAG_MS = 86_400_000L

// Most recent upgrade or downgrade of the last 180 days; earlier ratings in the same direction as comparison.
@Composable
internal fun AnalystsPricedIn(state: AppState, daten: app.tryfolio.AnalystenDaten, land: String?, oeffnen: ((String) -> Unit)? = null) {
    val urteile = daten.verlauf.urteile
    val (letztes, richtung) = remember(urteile) {
        urteile.mapNotNull { u -> app.tryfolio.engine.Analystenbilanz.directionOf(u)?.let { u to it } }.maxByOrNull { it.first.zeit }
    } ?: return
    if (System.currentTimeMillis() - letztes.zeit > 180 * TAG_MS) return
    val frueher = remember(urteile, letztes) {
        urteile.filter { it.zeit < letztes.zeit && app.tryfolio.engine.Analystenbilanz.directionOf(it) == richtung }.map { it.zeit }
    }
    PricedInSinceRow(state, daten.quelle, letztes.zeit, richtung, if (richtung > 0) "HOCH" else "AB", land, frueher, S.epAnalystenTitel, oeffnen = oeffnen)
}

// Purchases by a person from Congress or the government: per stock the most recent purchase of the last 120 days (at most
// five securities), run since the filing versus the S&P 500.
@Composable
internal fun PurchasesPricedIn(state: AppState, geschaefte: List<app.tryfolio.market.Kongress.Geschaeft>, onOpen: (String) -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val kaeufe = remember(geschaefte) {
        val ab = System.currentTimeMillis() - 120 * TAG_MS
        geschaefte.filter { it.kauf && !it.kuerzel.isNullOrBlank() && it.oeffentlich >= ab && (it.typ == "ST" || it.typ.isBlank()) }
            .sortedByDescending { it.oeffentlich }.distinctBy { it.kuerzel!!.uppercase() }.take(5)
    }
    if (kaeufe.isEmpty()) return
    var werte by remember(kaeufe) { mutableStateOf<List<Pair<app.tryfolio.market.Kongress.Geschaeft, Pair<Eingepreist.Gelaufen, String?>>>?>(null) }
    LaunchedEffect(kaeufe) {
        werte = kaeufe.mapNotNull { g ->
            val s = CopyRouten.symbolFor(g.kuerzel!!)
            runCatching { pricedInSince(state, s, g.oeffentlich, 1, "United States", emptyList()) }.getOrNull()?.let { g to it }
        }
    }
    val w = werte?.takeIf { it.isNotEmpty() } ?: return
    var info by rememberSheetOpen("ImPreis:info#3")
    val meldungBilanz = remember { lookBack(TendenzRueckblick.MELDUNG) }
    Row(
        Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { info = true }.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TitleWithSuffix(S.epKaeufeTitel, MaterialTheme.typography.titleMedium, Modifier.weight(1f))
    }
    w.forEachIndexed { zi, (g, e) ->
        val (lauf, index) = e
        WithDivider(zi > 0) { Row(Modifier.fillMaxWidth().clickable { onOpen(CopyRouten.symbolFor(g.kuerzel!!)) }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
            PricedInSignal(lauf.ampel)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(CopyRouten.name(g.kuerzel, g.beschreibung) + " (" + g.kuerzel + ")", style = MaterialTheme.typography.titleSmall)
                Text(S.epBuyLine(Fmt.date(g.oeffentlich), Fmt.signedPct(lauf.mehr * 100, 1), index ?: "S&P 500"), style = MaterialTheme.typography.bodySmall)
                Text(S.epRun(lauf.lauf.ordinal), style = MaterialTheme.typography.bodySmall, color = grau)
                val r = tendencyOf(lauf)
                TendencyText(r, null, blass = meldungBilanz != null && !meldungBilanz.belegt)
                if (r != 0) ReviewRow(meldungBilanz)
            }
        } }
    }
    Text(S.epKaeufeHinweis, style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    if (info) MarketInfoSheet(S.epTitel, S.epSeitInfo + "\n\n" + S.trInfo + "\n\n" + S.epRisks("SEIT")) { info = false }
}
