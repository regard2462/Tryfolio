package app.tryfolio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.portfolioLookThrough085
import app.tryfolio.engine.DepotDurchschau085
import app.tryfolio.isLargeFetchAllowed
import app.tryfolio.i18n.Ausbau085Texte
import kotlinx.coroutines.CancellationException

// Whole-portfolio look-through (X-ray) over all individual stocks and all ETFs with full holdings.
@Composable
internal fun PortfolioLookThroughView(
    state: AppState,
    onOpen: ((String) -> Unit)? = null,
) {
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val verdeckt = settings.hideBalances || settings.prozentModus
    val depotVerz by state.store.depotVerzeichnis.collectAsStateWithLifecycle()
    // Only symbol and share count: price ticks do not change the key and trigger no new calculation
    val posKey = remember(valuation.positions) {
        valuation.positions.joinToString("|") { "${it.position.symbol}:${it.position.qty}" }
    }
    // The old result stays until the new one is finished (only a portfolio switch clears it)
    var ergebnis by remember(depotVerz.aktiv) { mutableStateOf<DepotDurchschau085.Ergebnis?>(null) }
    var laedt by remember(depotVerz.aktiv) { mutableStateOf(true) }
    var fehler by remember(depotVerz.aktiv) { mutableStateOf(false) }
    var offenSchluessel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(posKey, settings.nurWlan, depotVerz.aktiv) {
        laedt = true
        try {
            ergebnis = state.portfolioLookThrough085(valuation.positions)
            fehler = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fehler = true
        }
        laedt = false
    }

    if (laedt && ergebnis == null) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.height(18.dp))
            Text(Ausbau085Texte.t("xray.lade"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val erg = ergebnis
    if (erg == null) {
        ToolNote(Ausbau085Texte.t(if (fehler) "xray.fehler" else "xray.leer"))
        return
    }
    if (erg.positionen.isEmpty()) {
        ToolNote(Ausbau085Texte.t("xray.leer"))
        return
    }

    val signal = LocalSignal.current
    val direktFarbe = AnteilsFarben.sequenceOf(0)
    val etfFarbe = AnteilsFarben.sequenceOf(1)
    val spur = MaterialTheme.colorScheme.surfaceContainerHigh

    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        if (!state.isLargeFetchAllowed() && erg.etfGesamt > erg.etfAufgeloest) {
            Text(
                Ausbau085Texte.t("speicher.wlanAktiv"),
                style = MaterialTheme.typography.bodySmall,
                color = signal.warn,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        // Metrics header
        Column(
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth()
                .clip(RoundedCornerShape(Radius.card))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(14.dp),
        ) {
            Text(Ausbau085Texte.t("xray.abdeckung"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                Ausbau085Texte.t("xray.abdeckungWert", Fmt.pct(erg.abdeckungPct, 0), erg.etfAufgeloest, erg.etfGesamt),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SmallMetric(Ausbau085Texte.t("xray.top5"), Fmt.pct(erg.top5Pct, 1))
                SmallMetric(Ausbau085Texte.t("xray.top10"), Fmt.pct(erg.top10Pct, 1))
                SmallMetric(Ausbau085Texte.t("xray.effektiv"), if (erg.effektiveTitelzahl > 0.0) Fmt.num(erg.effektiveTitelzahl, 1) else "–")
            }
        }

        // Concentration risk warning
        erg.klumpenWarnung?.let { w ->
            Text(
                Ausbau085Texte.t("xray.warnung", w.name, Fmt.pct(w.gesamtPct, 1)),
                style = MaterialTheme.typography.bodySmall,
                color = signal.warn,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }

        // Largest individual positions (direct + ETF combined)
        SectionHeader(Ausbau085Texte.t("xray.aktien"))
        val top = erg.positionen.take(15)
        val sonstigeText = Ausbau085Texte.t("xray.sonstige")
        val maxPct = (top.firstOrNull()?.gesamtPct ?: 1.0).coerceAtLeast(1.0)
        for (p in top) {
            val aufgeklappt = offenSchluessel == p.schluessel
            val anzeigeName = if (p.art == DepotDurchschau085.Art.REST) Ausbau085Texte.t("xray.rest", p.name) else p.name
            Column(
                Modifier.fillMaxWidth()
                    .clickable {
                        if (p.quellen.size >= 2) offenSchluessel = if (aufgeklappt) null else p.schluessel
                        else if (p.art != DepotDurchschau085.Art.REST && p.symbol != null && onOpen != null) onOpen(p.symbol)
                    }
                    .padding(horizontal = 20.dp, vertical = 7.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(anzeigeName, style = MaterialTheme.typography.bodyMedium)
                        if (p.ueberschneidung) {
                            Text(
                                Ausbau085Texte.t("xray.ueberschneidung", p.quellen.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.pct(p.gesamtPct, 1), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                        if (!verdeckt) {
                            Text(Fmt.money(p.betragEur, 0), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Canvas(Modifier.fillMaxWidth().height(5.dp)) {
                    val r = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(spur, cornerRadius = r)
                    val wDirekt = ((p.direktPct / maxPct).coerceIn(0.0, 1.0) * size.width).toFloat()
                    val wEtf = ((p.etfPct / maxPct).coerceIn(0.0, 1.0) * size.width).toFloat()
                    if (wDirekt > 0f) drawRoundRect(direktFarbe, size = Size(wDirekt, size.height), cornerRadius = r)
                    if (wEtf > 0f) drawRoundRect(etfFarbe, topLeft = Offset(wDirekt, 0f), size = Size(wEtf.coerceAtMost(size.width - wDirekt), size.height), cornerRadius = r)
                }
                if (aufgeklappt) {
                    Column(Modifier.padding(top = 6.dp, start = 8.dp)) {
                        for (q in p.quellen.take(6)) {
                            val etikett = if (q.direkt) Ausbau085Texte.t("xray.direkt") else "${Ausbau085Texte.t("xray.ueberEtf")}: ${q.quelleName}"
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Text(etikett, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                Text(Fmt.pct(q.anteilDepotPct, 2), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // Countries in total
        if (erg.laender.isNotEmpty()) {
            SectionHeader(Ausbau085Texte.t("xray.laender"))
            for (g in erg.laender.take(8)) {
                KeyValueRow(if (g.istSonstige) sonstigeText else g.name, Fmt.pct(g.anteilPct, 1))
            }
            erg.laender.drop(8).firstOrNull { it.istSonstige }?.let { KeyValueRow(sonstigeText, Fmt.pct(it.anteilPct, 1)) }
        }

        // Industries in total
        if (erg.branchen.isNotEmpty()) {
            SectionHeader(Ausbau085Texte.t("xray.branchen"))
            for (g in erg.branchen.take(8)) {
                KeyValueRow(if (g.istSonstige) sonstigeText else g.name, Fmt.pct(g.anteilPct, 1))
            }
            erg.branchen.drop(8).firstOrNull { it.istSonstige }?.let { KeyValueRow(sonstigeText, Fmt.pct(it.anteilPct, 1)) }
        }

        if (erg.nichtAufgeloesteEtfs.isNotEmpty()) {
            Text(
                Ausbau085Texte.t("xray.nichtAufgeloest", erg.nichtAufgeloesteEtfs.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        Text(
            Ausbau085Texte.t("xray.hinweis"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun SmallMetric(titel: String, wert: String) {
    Column {
        Text(titel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(wert, style = MaterialTheme.typography.titleSmall)
    }
}
