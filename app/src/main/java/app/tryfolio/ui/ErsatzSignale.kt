package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Ersatzquellen
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import java.time.LocalDate
import kotlin.math.abs

// Fallback sources in the UI (since 5.92): a separate section in the „Ausblick“ (Outlook) tab with supply chains, freight,
// rail and semiconductors and the texts of the measures in the bubble detector. The layout follows the early signals in
// ui/FruehSignale.kt.

@Composable
// onEngpass: tap on a bottleneck of the overview (id); without effect for now, the caller connects the bottleneck sheet.
internal fun FallbackSignalsSection(state: AppState, oeffnen: (String) -> Unit = {}, onEngpass: (String) -> Unit = {}) {
    var signale by remember { mutableStateOf<Map<String, Ersatzquellen.Signal>?>(null) }
    LaunchedEffect(Unit) { signale = state.fallbackSignals() }
    // Container freight, US railroads and semiconductor revenues from the further sources (5.92, ui/WeitereQuellen.kt)
    var weitere by remember { mutableStateOf<AppState.WeitereSignale?>(null) }
    LaunchedEffect(Unit) { weitere = runCatching { state.moreSignals() }.getOrNull() }
    // Priced in? (5.94) only after the signals, the estimate loads long series
    var preis by remember { mutableStateOf<Map<String, app.tryfolio.engine.Fruehindikatoren.ImPreis>>(emptyMap()) }
    LaunchedEffect(signale != null) {
        if (signale != null) preis = runCatching { state.earlyPricedIn(app.tryfolio.engine.Fruehindikatoren.ERSATZ_MARKT.keys) }.getOrNull().orEmpty()
    }
    val s = signale.orEmpty()
    val w = weitere?.takeIf { it.wci != null || it.bahn != null || it.halbleiter != null }
    // Without data the section is omitted, the early signals above already show „wird geladen“ (loading)
    if (s.isEmpty() && w == null) return
    Column(Modifier.fillMaxWidth()) {
        MarketInfoHeader(S.ersTitel, S.ersInfo)
        var offen by remember { mutableStateOf<String?>(null) }
        for (k in Ersatzquellen.SIGNALE) {
            val x = s[k] ?: continue
            FallbackSignalRow(x, offen == k) { offen = if (offen == k) null else k }
            preis[k]?.let { PricedInRow(it, null, state = state) }
        }
        if (w != null) MoreSignalRows(w)
        BottleneckOverview(state, oeffnen, onEngpass)
        FreightBrowserLinks()
    }
}

// One line: traffic light, name with value in the title line (GSCPI or change versus the same month last year), sentence. Expanded:
// as-of date, previous month and explanation.
@Composable
private fun FallbackSignalRow(x: Ersatzquellen.Signal, auf: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val gscpi = x.schluessel == Ersatzquellen.LIEFERKETTEN
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            TrafficLightDot(earlyWarningLightSymbol(x.ampel), earlyWarningLightColor(x.ampel))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                NameAndValue(S.ersName(x.schluessel), if (gscpi) fallbackSignedNumber(x.wert, 2) else x.jahr?.let { Fmt.signedPct(it, 1) } ?: "")
                Text(S.ersSentence(x.schluessel, x.ampel.ordinal), style = MaterialTheme.typography.bodySmall, color = grau)
                TendencyRow(app.tryfolio.engine.Tendenz.fallbackFor(x.schluessel, x.ampel), Modifier.padding(top = 2.dp), outlookStrength(x.schluessel))
            }
        }
        if (auf) {
            val zeile = listOfNotNull(
                if (gscpi) x.jahr?.let { S.ersPriorYear(fallbackSignedNumber(it, 2)) } else null,
                S.ersAsOf(fallbackMonthText(x.stand)),
            )
            DotSeparatedText(zeile.joinToString("  "), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 28.dp, top = 6.dp), color = androidx.compose.ui.graphics.Color.Unspecified)
            BulletText(S.ersExplanation(x.schluessel), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(start = 28.dp, top = 4.dp))
        }
    }
}

// Signed number (true minus sign).
internal fun fallbackSignedNumber(v: Double, stellen: Int): String =
    (if (v > 0) "+" else if (v < 0) "−" else "±") + Fmt.num(abs(v), stellen)

// Month and year of a day since 1970, such as „September 2026“.
internal fun fallbackMonthText(tag: Long): String =
    LocalDate.ofEpochDay(tag).format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", I18n.locale))

// Texts of the measures in the bubble detector: CAPE and margin debt from ersBl*, the others from bl*.
internal fun bubbleNameAll(k: String): String = S.ersBlName(k) ?: S.blName(k)

internal fun bubbleSituationAll(k: String, ampel: Int): String = S.ersBlSituation(k, ampel) ?: S.blSituation(k, ampel)

// [Engpaesse] Small overview in the outlook: the disrupted bottlenecks of maritime trade (same rule as in the situation view) with the
// change in transits versus the previous year, each as a bar from the center outwards in the colors of the globe scale. If
// none is disrupted, that is stated in one line. A tap on a line reports the id to onEngpass. Without data (never
// loaded yet and no network) the section is missing.
@Composable
private fun BottleneckOverview(state: AppState, oeffnen: (String) -> Unit, onEngpass: (String) -> Unit) {
    var stand by remember { mutableStateOf<app.tryfolio.engine.Engpaesse.Uebersicht?>(null) }
    LaunchedEffect(Unit) {
        stand = state.storedChokepoints()
        stand = runCatching { state.chokepointOverview() }.getOrNull() ?: stand
    }
    val u = stand ?: return
    val liste = remember(u) { app.tryfolio.engine.Engpaesse.disruptedChokepoints(u) }
    val signal = LocalSignal.current
    Column(Modifier.fillMaxWidth()) {
        IntermediateHeading(S.engUebersichtTitel)
        Text(
            S.engOverviewSubtitle(Fmt.date(u.tag * 86_400_000L + 43_200_000L)), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (liste.isEmpty()) Text(
            S.ml("vw.eng.keiner"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        for ((s, lage) in liste) {
            val abw = lage.abw ?: continue
            Column(Modifier.fillMaxWidth().clickable { onEngpass(s.id) }.padding(horizontal = 20.dp, vertical = 8.dp)) {
                NameAndValue(S.engName(s.id), Fmt.signedPct(abw, 0))
                BottleneckBar(abw, androidx.compose.ui.graphics.Color(app.tryfolio.engine.GlobusFarbe.bottleneckColor(abw, signal.up.toArgb(), signal.down.toArgb())), Modifier.padding(top = 6.dp))
            }
        }
        Text(
            S.engAlleGlobus, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
            modifier = Modifier.fillMaxWidth().clickable { oeffnen("globus/engpaesse") }.padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

// Change as a bar from the center outwards, full at -100 % or +100 %, so that -54 % and -100 % have different lengths.
// Rounded only at the outer end, straight at the center.
@Composable
internal fun BottleneckBar(abw: Double, farbe: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    val bahn = MaterialTheme.colorScheme.surfaceContainerHighest
    val mitteStrich = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    androidx.compose.foundation.Canvas(modifier.fillMaxWidth().height(6.dp)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(bahn, cornerRadius = r)
        val halb = size.width / 2
        val anteil = (abw / 100.0).coerceIn(-1.0, 1.0).toFloat()
        val w = (halb * kotlin.math.abs(anteil)).coerceAtLeast(size.height)
        val links = if (anteil < 0) halb - w else halb
        drawRoundRect(farbe, androidx.compose.ui.geometry.Offset(links, 0f), androidx.compose.ui.geometry.Size(w, size.height), r)
        val ecke = size.height / 2
        drawRect(farbe, androidx.compose.ui.geometry.Offset(if (anteil < 0) halb - ecke else halb, 0f), androidx.compose.ui.geometry.Size(ecke, size.height))
        drawRect(mitteStrich, androidx.compose.ui.geometry.Offset(halb - 0.5.dp.toPx(), -2.dp.toPx()), androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height + 4.dp.toPx()))
    }
}

