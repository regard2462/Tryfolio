package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.AppState
import app.tryfolio.engine.Durchbrueche
import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.i18n.Krieg0912Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ohneAbbruch

// Aktuelle Nachrichten je Thema der Lage und je Konflikt in Maerkte (0.88). Gleiche Optik wie die Zeilen „Neu“ der Durchbrueche
// (Schlagzeile, darunter Herausgeber und Alter, Tipp oeffnet den Artikel), gleiche Abfrage wie dort (Google News, eine Stunde
// gespeichert, AppState.themaMeldungen). Geladen wird erst, wenn die Zeilen auf dem Bildschirm stehen, also beim Aufklappen.
@Composable
internal fun AktuelleNachrichtenZeilen(state: AppState?, kennung: String, de: String, en: String) {
    var meldungen by remember(kennung, de, en) { mutableStateOf<List<LaenderZusatz.Meldung>?>(null) }
    var artikel by remember { mutableStateOf<MarketApi.NewsItem?>(null) }
    LaunchedEffect(kennung, de, en) {
        meldungen = if (state == null) emptyList() else ohneAbbruch { state.themaMeldungen(kennung, de, en) }.getOrDefault(emptyList())
    }
    val liste = meldungen
    val jetzt = remember(liste) { System.currentTimeMillis() }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        when {
            liste == null -> Text(S.trLaedt, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 10.dp))
            liste.isEmpty() -> Text(Krieg0912Texte.t("nachrichten.leer"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 10.dp))
            else -> liste.forEachIndexed { i, m ->
                if (i > 0) Fein()
                Column(
                    Modifier.fillMaxWidth()
                        .zeilenKlick { artikel = MarketApi.NewsItem(title = m.titel, link = m.link, published = m.zeit, source = m.quelle) }
                        .padding(vertical = 8.dp),
                ) {
                    Text(m.titel, style = MaterialTheme.typography.bodyMedium.schlagzeile())
                    PunktText(
                        listOfNotNull(m.quelle.takeIf { it.isNotBlank() }, m.zeit.takeIf { it > 0 }?.let { z -> Durchbrueche.alter(z, jetzt).let { S.dbAlter(it.wert, it.einheit) } }).joinToString("  "),
                        style = MaterialTheme.typography.bodySmall, color = grau,
                    )
                }
            }
        }
    }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}

// Blatt mit den aktuellen Nachrichten zu einem Konflikt ohne eigenes Blatt (Karte „Weitere Konflikte“)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NachrichtenBlatt(state: AppState?, kennung: String, titel: String, de: String, en: String, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(titel, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text(Krieg0912Texte.t("nachrichten"), style = MaterialTheme.typography.titleSmall)
            AktuelleNachrichtenZeilen(state, kennung, de, en)
        }
    }
}
