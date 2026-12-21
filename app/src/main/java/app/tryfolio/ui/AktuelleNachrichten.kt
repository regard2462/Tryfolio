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
import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import androidx.compose.foundation.clickable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.Role
import app.tryfolio.i18n.Krieg0912Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ohneAbbruch

// Current news per topic of the situation and per conflict in Maerkte (0.88). Same look as the „Neu“ rows of the breakthroughs
// (headline, below it publisher and age, tap opens the article), same query as there (Google News, stored for one
// hour, AppState.themaMeldungen). Loading only happens when the rows are on the screen, i.e. on expanding.
@Composable
internal fun AktuelleNachrichtenZeilen(state: AppState?, kennung: String, de: String, en: String, oeffnen: ((String) -> Unit)? = null) {
    // The headlines come from Google News. If the source is switched off or consent is missing, the fetch never arrives:
    // then the note with switch is shown instead of „Keine Schlagzeilen geladen“ (0.89)
    val ausWahl by Quellenwahl.ausFlow.collectAsState()
    ausWahl.size
    val quelleAus = app.tryfolio.engine.QuelleLeer.googleNewsAus()
    var meldungen by remember(kennung, de, en, quelleAus) { mutableStateOf<List<LaenderZusatz.Meldung>?>(null) }
    var artikel by remember { mutableStateOf<MarketApi.NewsItem?>(null) }
    LaunchedEffect(kennung, de, en, quelleAus) {
        meldungen = if (state == null || quelleAus) emptyList() else ohneAbbruch { state.themaMeldungen(kennung, de, en) }.getOrDefault(emptyList())
    }
    val liste = meldungen
    val jetzt = remember(liste) { System.currentTimeMillis() }
    val grau = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth()) {
        // Live blog (0.89) for conflicts with a continuous blog, before the headlines
        if (state != null) LiveblogZeile(kennung, mitSchlagzeilen = true)
        when {
            liste == null -> Text(S.trLaedt, style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 10.dp))
            liste.isEmpty() && quelleAus -> GoogleNewsAusHinweis(oeffnen)
            liste.isEmpty() -> Text(Krieg0912Texte.t("nachrichten.leer"), style = MaterialTheme.typography.bodySmall, color = grau, modifier = Modifier.padding(vertical = 10.dp))
            else -> liste.forEachIndexed { i, m ->
                if (i > 0) Fein()
                MeldungsZeile(
                    m.titel, m.quelle, m.zeit.takeIf { it > 0 }?.let { z -> Durchbrueche.alter(z, jetzt).let { S.dbAlter(it.wert, it.einheit) } }.orEmpty(),
                    { artikel = MarketApi.NewsItem(title = m.titel, link = m.link, published = m.zeit, source = m.quelle) },
                )
            }
        }
    }
    artikel?.let { NewsSheet(it, onDismiss = { artikel = null }) }
}

// Note „Google News ist abgeschaltet“ with switch (if consent is missing, the switch asks for it) and, where a way to the
// data sources page is known, the link there
@Composable
internal fun GoogleNewsAusHinweis(oeffnen: ((String) -> Unit)?, modifier: Modifier = Modifier.padding(vertical = 10.dp)) {
    val q = Quellenrang.quelle(Quellenrang.Q.GOOGLENEWS) ?: return
    val signal = LocalSignal.current
    // If the user changes a switch or gives consent, the spot is redrawn
    val ausWahl by Quellenwahl.ausFlow.collectAsState()
    ausWahl.size
    Column(modifier.fillMaxWidth()) {
        if (q.schaltbar && Quellenwahl.einschaltbar(q.schluessel)) ZustimmungsHinweisZeile(q)
        else Text(
            app.tryfolio.i18n.Runde11Texte.t("aus.eine", Quellenrang.name(q.schluessel, app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)),
            style = MaterialTheme.typography.bodySmall, color = signal.warn,
        )
        if (oeffnen != null) Text(
            app.tryfolio.i18n.Runde11Texte.t("aus.link"), style = MaterialTheme.typography.labelMedium, color = signal.link,
            modifier = Modifier.clickable(role = Role.Button) { oeffnen(DATENQUELLEN) }.padding(vertical = 4.dp),
        )
    }
}

// Sheet with the current news on a conflict without a sheet of its own (card „Weitere Konflikte“)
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
