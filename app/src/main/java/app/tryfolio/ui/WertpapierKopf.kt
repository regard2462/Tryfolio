package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tryfolio.AppState
import app.tryfolio.engine.DerivateAnzeige
import app.tryfolio.engine.Kursspanne
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi

// Building blocks of the upper part of the security page (5.92): icons of the header row, small switches below the chart,
// the row on the expected price range, one's own note, the expandable description and the derivatives card (5.93).

// Round icon in the header row like the plus of the watchlist: 48 dp tap area, a circle within it.
@Composable
internal fun HeaderIcon(icon: ImageVector, beschreibung: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = beschreibung },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

// Small switch in gray text like „Indikatoren“; when switched on with a check mark in front.
@Composable
internal fun SmallToggle(text: String, an: Boolean, onClick: () -> Unit) {
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.textClick(6.dp, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (an) {
            CheckMark(size = 10.dp, color = grau, stroke = 1.5.dp)
            Spacer(Modifier.width(3.dp))
        }
        Text(text, style = MaterialTheme.typography.labelSmall, color = if (an) MaterialTheme.colorScheme.onSurface else grau, maxLines = 1)
    }
}

// Expected price range in 30 days as one line below the chart; a tap shows basis and explanation. Without
// data on volatility the line stays away.
@Composable
internal fun PriceRangeRow(spanne: Kursspanne.Spanne?, geladen: Boolean, kf: KursFormat) {
    if (spanne == null || !geladen) return
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    var offen by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { offen = !offen }.padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                S.p1Range(kf.priceFor(spanne.unten), kf.priceFor(spanne.oben), spanne.tage),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(6.dp))
            ExpandArrow(offen)
        }
        if (offen) {
            Text(
                S.kcRangeSource(spanne.quelle == Kursspanne.Quelle.IMPLIZIT, Fmt.pct(spanne.sigma * 100, 0)),
                style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp),
            )
            Text(S.p1SpanneMehr, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

// Own note on the security below the position; a tap opens it. Without a note there is nothing here, it is created
// via the icon in the header row.
@Composable
internal fun NoteRow(notiz: String, onClick: () -> Unit) {
    if (notiz.isBlank()) return
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(S.notiz, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ExpandableText(notiz, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

// Description text. With at most GANZ_BIS_ZEILEN lines it is shown in full, without an arrow and without a tap area (0.77).
// A longer one shows three lines when collapsed; at the end of the third is a small downward arrow that fades into
// the text, a tap expands and collapses again. The lines are measured before drawing.
@Composable
internal fun TruncatedText(text: String, offen: Boolean, immerAufklappbar: Boolean = false, onClick: () -> Unit) {
    val grund = areaOf()
    // Remove soft hyphens from the source so that no word is split
    val ohneTrennung = remember(text) { text.replace(Char(0x00AD).toString(), "") }
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val stil = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val breite = (constraints.maxWidth - with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.roundToPx() }).coerceAtLeast(0)
        val lang = remember(ohneTrennung, breite, stil) {
            messer.measure(ohneTrennung, stil, constraints = androidx.compose.ui.unit.Constraints(maxWidth = breite), maxLines = GANZ_BIS_ZEILEN + 1).lineCount > GANZ_BIS_ZEILEN
        }
        val tippbar = lang || immerAufklappbar
        Box(Modifier.fillMaxWidth().then(if (tippbar) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp)) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    ohneTrennung,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (offen || !lang) 200 else 3,
                    overflow = TextOverflow.Clip,
                    lineHeight = 24.sp,
                )
                // Short text with further content behind it (whole article): small arrow below the text, without covering the text
                if (!offen && !lang && immerAufklappbar) {
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp), horizontalArrangement = Arrangement.End) {
                        ChevronDown(width = 11.dp)
                    }
                }
            }
            if (!offen && lang) FadeOverlay(grund, Modifier.align(Alignment.BottomEnd), klein = false)
        }
    }
}

// Small, inconspicuous text button below a description text (translate, original).
@Composable
internal fun TranslateButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp).textButton(vertikal = 8.dp, onClick = onClick),
    )
}

// Derivatives: green and red long/short bar as in the options detail sheet, for foreign stocks
// via the US listing; without options data only the tappable row (5.96).
@Composable
internal fun LeverageCard(
    state: AppState, symbol: String, mitOptionen: Boolean, onLong: () -> Unit, onShort: () -> Unit,
    // Opens the sheet „Optionen“ (options) with the evaluation of the option chain; null if the page does not carry it
    onOptionen: (() -> Unit)? = null,
) {
    // State: geladen = result is available (even without data). Start from the cache so that nothing jumps.
    // The ISIN often arrives only after the master data; with it the query at Euronext runs again (0.76).
    val companies by state.companies.collectAsStateWithLifecycle()
    val isin = remember(symbol, companies) { state.isinFor(symbol) }
    val vorab = remember(symbol, mitOptionen, isin) { if (mitOptionen) state.market.optionVolumesCached(symbol, isin) else Pair(true, null) }
    var optionen by remember(symbol, mitOptionen, isin) { mutableStateOf<MarketApi.OptionVolumes?>(vorab?.second) }
    var geladen by remember(symbol, mitOptionen, isin) { mutableStateOf(vorab != null) }
    LaunchedEffect(symbol, mitOptionen, isin) {
        if (!mitOptionen) { optionen = null; geladen = true; return@LaunchedEffect }
        if (geladen) return@LaunchedEffect
        optionen = runCatching { state.market.optionVolumes(symbol, isin) }.getOrNull()
        geladen = true
    }
    val o = optionen?.takeIf { it.total > 0 }
    // Expectation: the security itself has a US options ticker, then options data is almost always available.
    val erwartet = remember(symbol, mitOptionen) { mitOptionen && state.market.hasDirectOptions(symbol) }
    val zeigen = DerivateAnzeige.showIt(geladen, o != null, erwartet)
    SectionHeader(
        S.derivatives, chevron = true, onClick = onLong,
        unten = if (zeigen == DerivateAnzeige.Zeigen.NUR_ZEILE) 0.dp else 12.dp,
    )
    when (zeigen) {
        DerivateAnzeige.Zeigen.PLATZHALTER -> LongShortPlaceholder(onLong)
        DerivateAnzeige.Zeigen.BALKEN -> {
            // Below the minimum volume the share says nothing: the same sentence as in the sentiment row, no bar next to it
            if (o != null && !app.tryfolio.engine.Optionsanalyse.hasEnoughTrading(o.total, o.offen)) {
                Text(app.tryfolio.i18n.Widerspruch081Texte.t("o.zuWenig"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 12.dp))
            } else {
                LongShortBars(o?.longPct, onLong, onShort, app.tryfolio.i18n.Verstaendnis081Texte.t("dv.calls"), app.tryfolio.i18n.Verstaendnis081Texte.t("dv.puts"))
            }
            if (o != null && onOptionen != null) NavRow(S.opTitel, onClick = onOptionen)
        }
        // Without options volume a short statement is shown below the heading (the heading still leads to the derivatives)
        DerivateAnzeige.Zeigen.NUR_ZEILE -> if (geladen) {
            Text(S.widgetVolaLeer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 12.dp))
        }
    }
}
