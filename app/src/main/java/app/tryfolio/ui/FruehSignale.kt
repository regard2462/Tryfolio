package app.tryfolio.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Fruehindikatoren.Signal
import app.tryfolio.engine.Tendenz
import app.tryfolio.i18n.S
import kotlin.math.abs

// Inventories and economic data from public sources: as a section in the "Ausblick" (Outlook) tab of the markets
// and as a small card on the security page of affected securities (oil, gas, grain, airlines, oil and
// gas companies). Each entry uses the full width: name with value, sentence, tendency, if needed bar with legend.
// The limits of such data are in the info sheet, not as a wall of text on the page. Below each signal is
// "Im Preis?" (Priced in?) (ui/ImPreis.kt): the estimate from history or the move since the filing.

// Name on the left, value right-aligned on the same line; if both do not fit side by side, the name wraps and the
// value stays on the right (ZeilenLayout). The value never wraps and stays at full font size.
@Composable
internal fun NameUndWert(name: String, wert: String, modifier: Modifier = Modifier, wertFarbe: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified) {
    val stil = MaterialTheme.typography.titleSmall
    if (wert.isEmpty()) {
        Text(name, modifier, style = stil)
        return
    }
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val breite = maxWidth
        val art = remember(name, wert, breite, stil) {
            val n = messer.measure(name, stil, softWrap = false, maxLines = 1).size.width
            val w = messer.measure(wert, stil, softWrap = false, maxLines = 1).size.width
            app.tryfolio.engine.ZeilenLayout.art(n, w, with(dichte) { breite.roundToPx() }, with(dichte) { 12.dp.roundToPx() })
        }
        if (art != app.tryfolio.engine.ZeilenLayout.Art.WERT_DARUNTER) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = if (art == app.tryfolio.engine.ZeilenLayout.Art.NEBEN) Alignment.CenterVertically else Alignment.Top) {
                Text(name, Modifier.weight(1f), style = stil)
                Spacer(Modifier.width(12.dp))
                Text(wert, style = stil, color = wertFarbe, maxLines = 1, softWrap = false)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Text(name, style = stil)
                Text(wert, style = stil, color = wertFarbe, maxLines = 1, softWrap = false)
            }
        }
    }
}

// Section in the "Ausblick" tab: per signal an entry with name, value, sentence and tendency; a tap shows bar,
// explanation and source. The EU gas storage appears only with the user's own free access, otherwise as a note about it.
@Composable
internal fun FruehSignaleAbschnitt(state: AppState, oeffnen: (String) -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var signale by remember { mutableStateOf<Map<String, Signal>?>(null) }
    LaunchedEffect(settings.keyAgsi) {
        signale = runCatching { state.fruehSignale(Fruehindikatoren.AUSBLICK) }.getOrNull().orEmpty()
    }
    // Priced in? only after the signals, so that the inventories are already loaded
    var preis by remember { mutableStateOf<Map<String, Fruehindikatoren.ImPreis>>(emptyMap()) }
    var preisGeladen by remember { mutableStateOf(false) }
    LaunchedEffect(settings.keyAgsi, signale != null) {
        if (signale != null) {
            preis = runCatching { state.fruehImPreis(Fruehindikatoren.AUSBLICK) }.getOrNull().orEmpty()
            preisGeladen = true
        }
    }
    val s = signale
    Column(Modifier.fillMaxWidth()) {
        MarktInfoKopf(S.fiTitel, S.fiInfo)
        // Recession probability from the yield curve (New York Fed), immediately from the data bundle, ui/RezessionsSignal.kt
        NyFedZeile(state)
        // Running estimate of US growth (Atlanta Fed GDPNow), ui/GdpNowZeile.kt
        GdpNowZeile(state)
        // El Niño and La Niña with typical effect on commodity prices, ui/EnsoAusblick.kt
        EnsoZeile(state, oeffnen)
        when {
            s == null -> EmptyHint(S.trLaedt)
            s.isEmpty() -> EmptyHint(S.heatmapLeer)
            else -> {
                var offen by remember { mutableStateOf<String?>(null) }
                for (k in Fruehindikatoren.AUSBLICK) {
                    val x = s[k]
                    when {
                        x != null -> {
                            FruehZeile(state, x, offen == k, mitBalken = false) { offen = if (offen == k) null else k }
                            val ip = preis[k]
                            if (ip != null) ImPreisZeile(ip, x.lage, state = state, oeffnen = oeffnen)
                            else if (preisGeladen) SeitMeldungZeile(state, x, getreide = null)
                        }
                        k == Fruehindikatoren.GAS_EU && settings.keyAgsi.isBlank() -> FruehOhneZugang { oeffnen("zugaenge") }
                    }
                }
                // Inventories of the metal exchanges: LME with stocks, COMEX in the browser
                MetallLagerLinks(state)
            }
        }
    }
}

// Card on the security page: only if there is a signal for the security. For oil all inventories are open with bar,
// below them the government reserve as a sentence.
@Composable
internal fun FruehSignalKarte(state: AppState, symbol: String, branche: String, onOpenRoute: (String) -> Unit) {
    val schluessel = remember(symbol, branche) { Fruehindikatoren.zuWert(app.tryfolio.engine.Rohstoffe.schluessel(symbol), branche, symbol) }
    if (schluessel.isEmpty()) return
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val oel = schluessel == Fruehindikatoren.OEL
    var signale by remember(schluessel) { mutableStateOf<Map<String, Signal>?>(null) }
    LaunchedEffect(schluessel, settings.keyAgsi) {
        signale = runCatching { state.fruehSignale(if (oel) schluessel + Fruehindikatoren.SPR else schluessel) }.getOrNull().orEmpty()
    }
    var preis by remember(schluessel) { mutableStateOf<Map<String, Fruehindikatoren.ImPreis>>(emptyMap()) }
    var preisGeladen by remember(schluessel) { mutableStateOf(false) }
    LaunchedEffect(schluessel, settings.keyAgsi, signale != null) {
        if (signale != null) {
            preis = runCatching { state.fruehImPreis(schluessel, getreide = symbol) }.getOrNull().orEmpty()
            preisGeladen = true
        }
    }
    val s = signale ?: return
    val ohneZugang = Fruehindikatoren.GAS_EU in schluessel && settings.keyAgsi.isBlank()
    if (schluessel.none { it in s } && !ohneZugang) return
    if (Fruehindikatoren.GAS_EU in s) QuellenMelden(NennQuellen.GIE)
    if (Fruehindikatoren.DUERRE in s) QuellenMelden(NennQuellen.DROUGHT)
    Column(Modifier.fillMaxWidth()) {
        // For commodities the inventories themselves, for stocks a signal for their sector
        MarktInfoKopf(if (app.tryfolio.engine.Rohstoffe.schluessel(symbol) != null) S.fiTitel else S.fiBrancheTitel, S.fiInfo)
        var offen by remember { mutableStateOf<String?>(null) }
        for (k in schluessel) {
            val x = s[k]
            when {
                x != null -> {
                    FruehZeile(state, x, offen == k, mitBalken = true) { offen = if (offen == k) null else k }
                    val ip = preis[k]
                    if (ip != null) ImPreisZeile(ip, x.lage, state = state, oeffnen = onOpenRoute)
                    else if (preisGeladen) SeitMeldungZeile(state, x, getreide = symbol)
                }
                k == Fruehindikatoren.GAS_EU && ohneZugang -> FruehOhneZugang { onOpenRoute("zugaenge") }
            }
        }
        if (oel) s[Fruehindikatoren.SPR]?.let { r ->
            Text(
                S.fiSpr(fiWert(r), r.aenderung?.let { fiAenderung(r.schluessel, it) }), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            Text(S.fiDeutung(Fruehindikatoren.SPR), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp))
        }
    }
}

// An entry across the full width: name with value, sentence and tendency. mitBalken: the bar with ends and legend
// is always open (security page), otherwise only after the tap. Expanded: reference date (without bar) and explanation.
@Composable
private fun FruehZeile(state: AppState, x: Signal, auf: Boolean, mitBalken: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    val k = x.schluessel
    val tendenz = Tendenz.fruehsignal(x)
    val signal = LocalSignal.current
    val punkt = when (tendenz.richtung) {
        Tendenz.Richtung.BULLISH -> signal.up
        Tendenz.Richtung.BEARISH -> signal.down
        Tendenz.Richtung.NEUTRAL -> MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).animateContentSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        NameUndWert(S.fiName(k), fiWert(x))
        Text(fiSatz(x), style = MaterialTheme.typography.bodySmall, color = grau)
        // [0912] Revision of the same period and snapshot from about a month ago from the local store
        val revision = versionsRevision(state, app.tryfolio.engine.Versionsstaende.makro("fi", k, x.stand.toString()), x.wert) { fiWert(x.copy(wert = it)) }
        val rueck = versionsRueck(state, "fi:$k", x.wert) { fiWert(x.copy(wert = it)) }
        // One line: the revision of the period takes precedence over the look back to the previous month
        if (revision != null) VersionsText(app.tryfolio.i18n.Versionen0912Texte.t("revidiert", revision.von, revision.auf), Modifier)
        else if (rueck != null) VersionsText(app.tryfolio.i18n.Versionen0912Texte.vor(rueck.tage, rueck.text), Modifier)
        TendenzZeile(tendenz, Modifier.padding(top = 2.dp), ausblickStaerke(k))
        if (k == Fruehindikatoren.ERSTANTRAEGE) WarnKurzzeile(app.tryfolio.engine.WarnRueckblick.ERSTANTRAEGE)
        val b = x.band
        if (b != null && (mitBalken || auf)) {
            val f = balkenFarben()
            BandBalken(x.wert, b, punkt, Modifier.padding(top = 8.dp).fillMaxWidth().height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(S.fiRichtung(k, false), style = MaterialTheme.typography.labelSmall, color = grau)
                Spacer(Modifier.weight(1f))
                Text(S.fiRichtung(k, true), style = MaterialTheme.typography.labelSmall, color = grau)
            }
            LegendeZeile(zeichen = {
                val h = 7.dp.toPx()
                drawRoundRect(f.bereich, Offset(0f, (size.height - h) / 2), Size(size.width, h), CornerRadius(h / 2))
            }) {
                Text(
                    S.fiBereich(fiZahl(k, b.min), fiZahl(k, b.max), b.jahre),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = grau,
                )
            }
            LegendeZeile(zeichen = {
                drawRect(f.strich, Offset(size.width / 2 - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
            }) {
                Text(
                    if (k in Fruehindikatoren.EIA) app.tryfolio.i18n.Basis0712Texte.t("lager.schnitt", fiZahl(k, b.schnitt))
                    else S.fiLegendeSchnitt(fiZahl(k, b.schnitt)),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = grau,
                )
            }
            LegendeZeile(zeichen = {
                val mitte = Offset(size.width / 2, size.height / 2)
                drawCircle(f.rand, 5.dp.toPx(), mitte)
                drawCircle(punkt, 3.dp.toPx(), mitte)
            }) {
                PunktText(
                    listOfNotNull(
                        if (k in Fruehindikatoren.EIA) app.tryfolio.i18n.Basis0712Texte.t("lager.stand", Fmt.date(x.stand * 86_400_000L + 43_200_000L), Fruehindikatoren.woche(x.stand).nummer.toString(), fiZahl(k, x.wert))
                        else S.fiLegendeStand(Fmt.date(x.stand * 86_400_000L + 43_200_000L), fiZahl(k, x.wert)),
                        x.aenderung?.let { S.fiWoche(fiAenderung(k, it)) },
                    ).joinToString("  "),
                    style = MaterialTheme.typography.labelSmall, color = grau, modifier = Modifier.weight(1f),
                )
            }
        }
        if (auf) {
            if (b == null) {
                val zeile = listOfNotNull(
                    x.aenderung?.let { S.fiWoche(fiAenderung(k, it)) },
                    S.fiStand(Fmt.date(x.stand * 86_400_000L + 43_200_000L)),
                )
                PunktText(zeile.joinToString("  "), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp), color = Color.Unspecified)
            }
            StichpunktText(S.fiErklaerung(k), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// A legend line: small drawn symbol on the left, text to the right of it.
@Composable
private fun LegendeZeile(zeichen: DrawScope.() -> Unit, inhalt: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp, 14.dp)) { zeichen() }
        Spacer(Modifier.width(6.dp))
        inhalt()
    }
}

// Note when free access is missing; a tap opens the accesses.
@Composable
private fun FruehOhneZugang(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(S.fiName(Fruehindikatoren.GAS_EU), style = MaterialTheme.typography.titleSmall)
            Text(S.fiOhneZugang, style = MaterialTheme.typography.bodySmall, color = LocalSignal.current.link)
        }
        ChevronRight()
    }
}

// Colors of bar and legend, so that both look the same.
private class BalkenFarben(val bahn: Color, val bereich: Color, val strich: Color, val rand: Color)

@Composable
private fun balkenFarben() = BalkenFarben(
    bahn = MaterialTheme.colorScheme.surfaceContainerHighest,
    bereich = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
    strich = MaterialTheme.colorScheme.onSurface,
    rand = MaterialTheme.colorScheme.surface,
)

// Five-year range as a track: light area from low to high of the previous years, stroke at the average, dot at the current level
// in the color of the tendency.
@Composable
private fun BandBalken(wert: Double, b: Fruehindikatoren.Band, farbe: Color, modifier: Modifier) {
    val f = balkenFarben()
    Canvas(modifier) {
        val spanne = (b.max - b.min).coerceAtLeast(abs(b.schnitt) * 0.02)
        val lo = minOf(b.min, wert) - spanne * 0.25
        val hi = maxOf(b.max, wert) + spanne * 0.25
        fun x(v: Double) = (size.width * ((v - lo) / (hi - lo))).toFloat()
        val h = size.height * 0.5f
        val oben = (size.height - h) / 2
        drawRoundRect(f.bahn, Offset(0f, oben), Size(size.width, h), CornerRadius(h / 2))
        drawRoundRect(f.bereich, Offset(x(b.min), oben), Size((x(b.max) - x(b.min)).coerceAtLeast(2f), h), CornerRadius(h / 2))
        drawRect(f.strich, Offset(x(b.schnitt) - 1.dp.toPx(), oben - 2.dp.toPx()), Size(2.dp.toPx(), h + 4.dp.toPx()))
        val r = size.height / 2
        drawCircle(f.rand, r, Offset(x(wert).coerceIn(r, size.width - r), size.height / 2))
        drawCircle(farbe, r - 2.dp.toPx(), Offset(x(wert).coerceIn(r, size.width - r), size.height / 2))
    }
}

// Sentence on the signal in the UI language.
private fun fiSatz(x: Signal): String {
    val a = x.abweichung ?: 0.0
    return when (x.schluessel) {
        Fruehindikatoren.ERSTANTRAEGE -> if (a < 2) S.fiAntraegeTief else S.fiAntraegeSatz(Fmt.num(a, 0) + " %", x.ampel.ordinal)
        Fruehindikatoren.FLUGGAESTE -> S.fiFlugSatz(Fmt.num(abs(a), 1) + " %", a >= 0)
        Fruehindikatoren.DUERRE -> S.fiDuerreSatz(Fmt.num(abs(a), 0), a >= 0, x.lage == Fruehindikatoren.Lage.DARUEBER, x.band?.jahre ?: 5)
        else -> {
            val betrag = if (x.schluessel == Fruehindikatoren.GAS_EU) Fmt.num(abs(a), 0) + " " + S.fiPunkte
            else Fmt.num(abs(a), if (abs(a) < 10) 1 else 0) + " %"
            S.fiLagerSatz(x.lage?.ordinal ?: 2, betrag, a < 0, x.band?.jahre ?: 5)
        }
    }
}

// Number in the unit of the signal (without unit for the range below the bar).
private fun fiZahl(k: String, v: Double): String = when (k) {
    Fruehindikatoren.GAS_US, Fruehindikatoren.ERSTANTRAEGE -> Fmt.num(v, 0)
    Fruehindikatoren.GAS_EU, Fruehindikatoren.DUERRE -> Fmt.num(v, 0) + " %"
    Fruehindikatoren.FLUGGAESTE -> Fmt.num(v / 1e6, 2)
    else -> Fmt.num(v / 1_000, 1)
}

// Level with unit.
internal fun fiWert(x: Signal): String = when (x.schluessel) {
    Fruehindikatoren.GAS_US -> S.fiMrdKubikfuss(Fmt.num(x.wert, 0))
    Fruehindikatoren.GAS_EU -> Fmt.num(x.wert, 1) + " %"
    Fruehindikatoren.DUERRE -> Fmt.num(x.wert, 0) + " %"
    Fruehindikatoren.ERSTANTRAEGE -> Fmt.num(x.wert, 0)
    Fruehindikatoren.FLUGGAESTE -> S.fiMioTag(Fmt.num(x.wert / 1e6, 2))
    else -> S.fiMioBarrel(Fmt.num(x.wert / 1_000, 1))
}

// Change versus the previous week with sign and unit.
private fun fiAenderung(k: String, d: Double): String {
    val z = if (d > 0) "+" else if (d < 0) "−" else "±"
    return z + when (k) {
        Fruehindikatoren.GAS_US -> S.fiMrdKubikfuss(Fmt.num(abs(d), 0))
        Fruehindikatoren.GAS_EU -> Fmt.num(abs(d), 1) + " " + S.fiPunkte
        Fruehindikatoren.DUERRE -> Fmt.num(abs(d), 1) + " " + S.fiPunkte
        Fruehindikatoren.ERSTANTRAEGE -> Fmt.num(abs(d), 0)
        else -> S.fiMioBarrel(Fmt.num(abs(d) / 1_000, 1))
    }
}
