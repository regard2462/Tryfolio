package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Wertpapierbilanz
import app.tryfolio.i18n.S

// A number with a label above; the value stays on one line.
private class WbZelle(val label: String, val wert: String, val farbe: Color? = null)

// Gains and return per security in the selected period, sorted by sum, at the end the sum as in the capital balance.
// Per security the name is at the top with the sum, below it the numbers in columns (four with wide space, otherwise three).
@Composable
internal fun SecurityBalanceSection(e: Wertpapierbilanz.Ergebnis, onOpen: (String) -> Unit) {
    if (e.zeilen.isEmpty() && e.sonstiges.leer) return
    val signal = LocalSignal.current
    fun vz(v: Double) = signal.forChange(if (kotlin.math.abs(v) < 0.005) 0.0 else v)
    MarketInfoHeader(S.wbTitel, S.wbInfo)
    e.zeilen.forEachIndexed { zi, z ->
        val zellen = listOf(
            WbZelle(S.calRealized, Fmt.signedEuro(z.realisiert), vz(z.realisiert)),
            WbZelle(S.wbUnrealisiert, Fmt.signedEuro(z.unrealisiert), vz(z.unrealisiert)),
            WbZelle(S.widgetDividenden, Fmt.parseEuroAmount(z.dividenden)),
            WbZelle(S.calFees, Fmt.signedEuro(-z.gebuehren)),
            WbZelle(S.taxes, Fmt.signedEuro(-z.steuern)),
        )
        // Returns are below the name so that the euro numbers form a full grid of two rows
        val rendite = listOf(
            (S.wbTtwror + " " + (z.ttwror?.let { Fmt.signedPct(it * 100) } ?: "–")) to z.ttwror?.let { vz(it) },
            (S.wbIzf + " " + (z.izf?.let { Fmt.signedPct(it * 100) } ?: "–")) to z.izf?.let { vz(it) },
        )
        WithDivider(zi > 0) {
            SecurityBalanceRow(
                name = z.name, zusatz = if (z.imDepot) null else S.copySold, rendite = rendite, summe = z.summe, zellen = zellen,
                onClick = z.symbol.takeIf { it.isNotBlank() }?.let { s -> { onOpen(s) } },
            )
        }
    }
    if (!e.sonstiges.leer) {
        val s = e.sonstiges
        WithDivider(e.zeilen.isNotEmpty()) {
            SecurityBalanceRow(
                name = S.wbOhneWertpapier, zusatz = null, summe = s.summe,
                zellen = listOf(
                    WbZelle(S.interest, Fmt.parseEuroAmount(s.zinsen)),
                    WbZelle(S.calFees, Fmt.signedEuro(-s.gebuehren)),
                    WbZelle(S.taxes, Fmt.signedEuro(-s.steuern)),
                ),
                onClick = null,
            )
        }
    }
    WithDivider(e.zeilen.isNotEmpty() || !e.sonstiges.leer) {
        SecurityBalanceRow(
            name = S.total, zusatz = null, summe = e.summe, kopf = true,
            zellen = listOf(
                WbZelle(S.calRealized, Fmt.signedEuro(e.realisiert), vz(e.realisiert)),
                WbZelle(S.wbUnrealisiert, Fmt.signedEuro(e.unrealisiert), vz(e.unrealisiert)),
                WbZelle(S.widgetDividenden, Fmt.parseEuroAmount(e.dividenden)),
                WbZelle(S.interest, Fmt.parseEuroAmount(e.sonstiges.zinsen)),
                WbZelle(S.calFees, Fmt.signedEuro(-e.gebuehren)),
                WbZelle(S.taxes, Fmt.signedEuro(-e.steuern)),
            ),
            onClick = null,
        )
    }
}

@Composable
private fun SecurityBalanceRow(name: String, zusatz: String?, summe: Double, rendite: List<Pair<String, Color?>>? = null, zellen: List<WbZelle>, onClick: (() -> Unit)?, kopf: Boolean = false) {
    val signal = LocalSignal.current
    val sv = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                if (kopf) Text(name, style = MaterialTheme.typography.titleSmall)
                else NameText(name, style = MaterialTheme.typography.bodyMedium)
                zusatz?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = sv) }
                // Two returns side by side, each in its color
                rendite?.let { liste ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        liste.forEach { (t, f) -> Text(t, style = MaterialTheme.typography.bodySmall, color = f ?: sv, maxLines = 1, softWrap = false) }
                    }
                }
            }
            Text(
                Fmt.signedEuro(summe), style = if (kopf) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                color = signal.forChange(if (kotlin.math.abs(summe) < 0.005) 0.0 else summe), maxLines = 1, softWrap = false,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val spalten = if (maxWidth >= 440.dp) 4 else 3
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                zellen.chunked(spalten).forEach { reihe ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        reihe.forEach { z ->
                            Column(Modifier.weight(1f)) {
                                Text(z.label, style = MaterialTheme.typography.labelSmall, color = sv, maxLines = 1, softWrap = false)
                                Text(z.wert, style = MaterialTheme.typography.bodySmall, color = z.farbe ?: MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
                            }
                        }
                        repeat(spalten - reihe.size) { Column(Modifier.weight(1f)) {} }
                    }
                }
            }
        }
    }
}
