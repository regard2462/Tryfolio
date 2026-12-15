package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.market.Politik
import app.tryfolio.market.TranskriptPaket
import app.tryfolio.plattform.rememberOeffnenQuelle

// Karte zu den Transkripten mit einer Einstellung fuer die ganze App: Anleitung und Blatt eines Quartals zeigen dieselbe Karte und
// denselben Zustand (TranskriptPaket.zustand). Die App holt nichts selbst: Der Link oeffnet die Dateiseite bei Hugging Face im Browser, die
// heruntergeladene Datei wird mit "Datei importieren" gewaehlt. Fehlend: Link und Import. Liest: Fortschritt und Abbrechen. Da: Stand und
// Loeschen. Fehler: Text, Link und Import zum erneuten Versuch.
@Composable
internal fun TranskriptPaketKarte(state: AppState, modifier: Modifier = Modifier) {
    val zustand by TranskriptPaket.zustand.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    val wahl = rememberOeffnenQuelle { _, quelle ->
        if (quelle == null) state.showToast(S.transkriptFehlerPaket)
        else state.transkriptDateiImport(quelle) { q -> q.schliessen(); state.showToast(S.transkriptFalscheDatei) }
    }
    val aktionen: @Composable () -> Unit = {
        FloatingPill(S.transkriptLink, modifier = Modifier.fillMaxWidth(), filled = false) { runCatching { uri.openUri(TranskriptPaket.DATEISEITE) } }
        Spacer(Modifier.height(8.dp))
        FloatingPill(S.transkriptImportieren, modifier = Modifier.fillMaxWidth()) { wahl() }
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
    ) {
        Text(S.transkriptKopf, style = MaterialTheme.typography.titleSmall)
        Text(
            S.transkriptText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        when (val z = zustand) {
            is TranskriptPaket.Zustand.Fehlt -> aktionen()
            is TranskriptPaket.Zustand.Laedt -> {
                Text(S.transkriptLaedt(megabyte(z.gelesen), megabyte(z.gesamt)), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(
                    progress = { if (z.gesamt > 0) (z.gelesen.toFloat() / z.gesamt).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                TextButton(onClick = { state.transkriptImportAbbrechen() }) { Text(S.transkriptAbbrechen) }
            }
            is TranskriptPaket.Zustand.Da -> Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(S.transkriptDa(standText(z.stand), megabyte(z.bytes)), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { state.transkriptPaketLoeschen() }) { Text(S.transkriptLoeschen) }
                }
                Text(S.transkriptDateiLoeschbar, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is TranskriptPaket.Zustand.Misslungen -> {
                Text(
                    when (z.art) {
                        TranskriptPaket.Fehler.DATEI -> S.transkriptFehlerPaket
                        TranskriptPaket.Fehler.KOMPRESSION -> S.transkriptFehlerKompression
                        TranskriptPaket.Fehler.SPEICHER -> S.transkriptFehlerSpeicher
                    },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                aktionen()
            }
        }
    }
}

internal fun megabyte(bytes: Long): String = Fmt.num(bytes / 1_000_000.0, 1) + " MB"

private fun standText(stand: String): String = Politik.tag(stand).takeIf { it > 0 }?.let { Fmt.date(it) } ?: stand
