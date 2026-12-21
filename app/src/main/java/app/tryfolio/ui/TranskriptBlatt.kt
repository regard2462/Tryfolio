package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.tryfolio.i18n.Runde24Texte
import app.tryfolio.market.Politik
import app.tryfolio.market.Transkripte

// [0.82] Row "Protokoll der Telefonkonferenz" in the earnings sheet: title white, below it source and date in gray
@Composable
internal fun TranskriptZeile(p: Transkripte.Protokoll, onClick: () -> Unit) {
    NavRow(Runde24Texte.t("tp.zeile"), transkriptQuelle(p) + PUNKT + transkriptDatum(p.datum), onClick)
}

private fun transkriptQuelle(p: Transkripte.Protokoll): String = Runde24Texte.t("tp.quelle." + p.quelle).ifEmpty { Runde24Texte.t("tp.quelle.sec") }

private fun transkriptDatum(datum: String): String =
    Politik.tag(datum).takeIf { it > 0 }?.let { Fmt.date(it) } ?: datum

// Sheet with the transcript in the English wording: one paragraph per speaker, up to 40 paragraphs, then "Mehr" as a row.
// No comment, no summary. Source at the end of the sheet.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TranskriptBlatt(p: Transkripte.Protokoll, state: app.tryfolio.AppState? = null, titel: String = "", symbol: String? = null, onDismiss: () -> Unit) {
    var bis by remember(p) { mutableIntStateOf(Transkripte.MAX_SICHTBAR) }
    val sichtbar = remember(p, bis) { Transkripte.sichtbar(p.absaetze, bis) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        LazyColumn(Modifier.fillMaxWidth()) {
            item(key = "kopf", contentType = "kopf") {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(Runde24Texte.t("tp.zeile"), style = MaterialTheme.typography.headlineSmall)
                    PunktText(transkriptQuelle(p) + PUNKT + transkriptDatum(p.datum), style = MaterialTheme.typography.bodyMedium)
                    if (titel.isNotBlank()) Text(titel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state != null) ErklaerKnopf(state, { app.tryfolio.engine.Erklaerer.kontextTranskript(titel.ifBlank { Runde24Texte.t("tp.zeile") }, p) }, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), symbol)
            }
            itemsIndexed(sichtbar, key = { i, _ -> "absatz-$i" }, contentType = { _, _ -> "absatz" }) { i, a ->
                Column(Modifier.fillMaxWidth()) {
                    // Section header at the first paragraph and on the change to the Q&A session
                    if (i == 0 || sichtbar[i - 1].teil != a.teil) {
                        Zwischenkopf(Runde24Texte.t(if (a.teil == Transkripte.Teil.FRAGEN) "tp.fragen" else "tp.vorbereitet"), oben = 16.dp)
                    }
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        if (a.sprecher.isNotEmpty()) {
                            Text(a.sprecher, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            if (a.rolle.isNotEmpty()) Text(a.rolle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(a.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            if (sichtbar.size < p.absaetze.size) item(key = "mehr", contentType = "mehr") {
                NavRow(Runde24Texte.t("tp.mehr")) { bis += Transkripte.MAX_SICHTBAR }
            }
            item(key = "quelle", contentType = "quelle") {
                QuellenZeile(Runde24Texte.t("tp.ende." + p.quelle, transkriptDatum(p.datum), transkriptDatum(app.tryfolio.market.TranskripteHf.stand())).ifEmpty { Runde24Texte.t("tp.ende.sec", transkriptDatum(p.datum)) })
            }
            item(key = "ende", contentType = "ende") { Spacer(Modifier.height(40.dp)) }
        }
    }
}
