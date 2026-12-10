package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.data.Quote
import app.tryfolio.engine.FuturesLeiste
import app.tryfolio.i18n.Funktionen0812Texte
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.delay

// Futures-Leiste (0.88) oben im Reiter Bewegungen der Maerkte: S&P 500, Nasdaq 100, Russell 2000 und Dow als Terminkontrakte
// (Yahoo ES=F, NQ=F, RTY=F, YM=F) mit der Aenderung gegen den Vortag. Vor der Eroeffnung der US-Boerse (Vorboerse) liegt ein
// Rahmen hinter der Leiste und das Wort Vorboerse steht dabei, sonst steht sie schlicht da. Jeder Eintrag bricht als Ganzes um,
// ein Tipp oeffnet den Wert. Ohne Kurse fehlt die Leiste.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FuturesLeisteBlock(state: AppState, onOpen: (String) -> Unit) {
    var kurse by remember { mutableStateOf(emptyMap<String, Quote>()) }
    var jetzt by remember { mutableStateOf(System.currentTimeMillis()) }
    // [0812] Letzter Erfolg und verzoegerte Fehleranzeige: erst nach mehreren verpassten Abrufen steht der Hinweis da
    var stand by remember { mutableStateOf(0L) }
    val verzoegerung = remember { app.tryfolio.engine.AnzeigeZustand.Verzoegerung(start = System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            val neu = runCatching { state.market.snapshot(FuturesLeiste.SYMBOLE, 90_000L) }.getOrDefault(emptyMap())
            jetzt = System.currentTimeMillis()
            if (neu.isNotEmpty()) { kurse = neu; stand = jetzt; verzoegerung.erfolg(jetzt) }
            // Ohne Kurse (Sammelabfrage lieferte nichts, Einzelabrufe laufen im Hintergrund) bald noch einmal fragen
            delay(if (kurse.isEmpty()) 6_000L else 60_000L)
        }
    }
    val zeilen = FuturesLeiste.WERTE.mapNotNull { w -> kurse[w.symbol]?.takeIf { it.prevClose > 0 && it.price > 0 }?.let { w to it } }
    // Mindesthoehe, damit die Liste den leeren Eintrag nicht aus dem Bild schiebt, bevor die Kurse da sind (sonst laedt er nie)
    if (zeilen.isEmpty()) { Spacer(Modifier.height(1.dp)); return }
    val vor = FuturesLeiste.vorboerse(jetzt)
    val akzent = MaterialTheme.colorScheme.primary
    val rahmen = if (vor) Modifier.clip(RoundedCornerShape(Radius.tile)).background(akzent.copy(alpha = 0.10f)) else Modifier
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        androidx.compose.foundation.layout.Column(rahmen.fillMaxWidth().padding(horizontal = if (vor) 12.dp else 0.dp, vertical = if (vor) 8.dp else 0.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Funktionen0812Texte.t("fut.titel"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                if (vor) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Funktionen0812Texte.t("fut.vor"), style = MaterialTheme.typography.labelSmall, color = akzent,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(akzent.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                zeilen.forEach { (w, q) ->
                    Row(
                        Modifier.clickable(role = Role.Button) { onOpen(w.symbol) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(w.kurz, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        MetricValue(q.changePct, Fmt.signedPct(q.changePct), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (stand > 0L && verzoegerung.sichtbar(jetzt)) Text(
                app.tryfolio.i18n.MarktDaten0812Texte.t("rel.zwischen", relativText(jetzt - stand)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
