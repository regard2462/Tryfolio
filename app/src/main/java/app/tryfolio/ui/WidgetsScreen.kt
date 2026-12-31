package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Widgets
import kotlinx.coroutines.launch

// Home screen widgets: explanation of the widgets and the watchlist selection of the „Werte“ widget.
@Composable
fun WidgetsScreen(state: AppState, onBack: () -> Unit) {
    val account by state.account.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val quotes by state.quotes.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val liste = rememberScrollState()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val gewaehlt = settings.widgetWerte.split(',').map { it.trim() }.filter { it.isNotEmpty() && it in account.watchlist }

    fun toggleIt(s: String) {
        val neu = if (s in gewaehlt) gewaehlt - s else gewaehlt + s
        scope.launch { state.settings.update { it.copy(widgetWerte = neu.joinToString(",")) } }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { liste.value == 0 }.verticalScroll(liste)) {
        ScreenHeader(S.widgetsTitel, null, onBack)
        if (Widgets.verfuegbar) NoteInfo(S.widgetsText)
        else ExpandableText(S.widgetsNurAndroid, Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        if (Widgets.verfuegbar) {
            // All categories to add; a tap asks the home screen, without support the way to do it is stated in the message
            SectionHeader(S.widgetsHinzufuegen)
            app.tryfolio.data.WidgetKarten.ANLEGBAR.forEach { art ->
                NavRow(app.tryfolio.data.WidgetKarten.titleOf(art), "") { state.pinAsCategoryWidget(art) }
            }
            SectionHeader(S.widgetsAuswahl)
            if (account.watchlist.isEmpty()) Text(S.widgetLeer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            account.watchlist.forEach { s ->
                Row(Modifier.fillMaxWidth().clickable { toggleIt(s) }.padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = s in gewaehlt, onCheckedChange = { toggleIt(s) }, modifier = Modifier.tradeDescription(abbreviatedName(s, quotes[s]?.name.orEmpty())))
                    NameText(abbreviatedName(s, quotes[s]?.name.orEmpty()), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
            }
            // Note on battery optimization with a jump to the system's app settings
            NoteInfo(S.widgetsAkku)
            Text(
                S.widgetsAkkuOeffnen, style = MaterialTheme.typography.labelMedium, color = LocalSignal.current.link,
                modifier = Modifier.textClick(20.dp) { app.tryfolio.plattform.Plattform.openAppSettings() }.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(40.dp))
    }
}
