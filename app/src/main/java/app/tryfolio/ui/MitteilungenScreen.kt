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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.impactHoldings
import app.tryfolio.disableFinderAlert
import app.tryfolio.readFinderAlerts
import app.tryfolio.data.MITTEILUNG_ALLE
import app.tryfolio.data.MITTEILUNG_EIGENE
import app.tryfolio.data.MITTEILUNG_EIGENE_WICHTIGE
import app.tryfolio.data.MITTEILUNG_QUELLEN
import app.tryfolio.data.MITTEILUNG_WICHTIGE
import app.tryfolio.engine.Mitteilungsarten
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

const val MITTEILUNGEN = "mitteilungen"

// Notifications by kind, one switch per kind; a tap on the name shows explanation and sub-items.
@Composable
fun NotificationsScreen(state: AppState, onBack: () -> Unit, zuGlocken: Boolean = false, oeffnen: (String) -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val dismiss = rememberSwipeDownDismiss(onBack)
    val liste = rememberLazyListState()
    val account by state.account.collectAsStateWithLifecycle()
    val keinStand = remember { kotlinx.coroutines.flow.MutableStateFlow(app.tryfolio.market.CopyRepository.Stand()) }
    val stand by (state.copy?.stand ?: keinStand).collectAsStateWithLifecycle()
    val personen = remember(settings.copyGlocke) { state.bellKeys(settings).sorted() }
    var wertBlatt by remember { mutableStateOf<Pair<String, String>?>(null) }
    // Alerts of the stock finder (template and market), can be switched off along in the „Glocken“ (bells) list
    var finder by remember { mutableStateOf<List<app.tryfolio.FinderAlarm>>(emptyList()) }
    LaunchedEffect(Unit) { finder = state.readFinderAlerts().filter { canShowFinderAlert(it) } }
    val arten = remember { Mitteilungsarten.kindsOf(Plattform.aktualisierbar) }
    // Position of the „Glocken“ heading: header, main switch, the kinds, the row of prices in the bar
    val glockenStelle = Mitteilungsarten.bellSlot(arten.size) + 1
    LaunchedEffect(zuGlocken) { if (zuGlocken) liste.scrollToItem(glockenStelle) }

    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
        item { ScreenHeader(S.notifications, null, onBack) }
        item {
            ToggleRow(S.mtAlle, settings.notifications) { v -> scope.launch { state.settings.update { it.copy(notifications = v) } } }
            if (!settings.notifications) Text(
                S.mtAlleAus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        arten.forEach { art ->
            item(key = "art-${art.name}") { NotificationKindRow(state, art, oeffnen, scope, personen.size) { scope.launch { liste.animateScrollToItem(glockenStelle) } } }
        }
        // Prices in the notification bar (0.88, Android only)
        item(key = "kursleiste", contentType = "kursleiste") { PriceBarSection(state, settings, scope) }
        bellList(
            state, account.alerts, personen, stand, oeffnen, finder,
            finderAus = { a -> scope.launch { finder = state.disableFinderAlert(a.universum, a.vorlage).filter { canShowFinderAlert(it) } } },
        ) { symbol, name -> wertBlatt = symbol to name }
        item { Spacer(Modifier.height(40.dp)) }
    }
    wertBlatt?.let { (symbol, name) -> AlertsSheet(state, symbol, name, onDismiss = { wertBlatt = null }) }
}

// One kind: name with arrow (tap expands) and switch; below it explanation and sub-items.
@Composable
private fun NotificationKindRow(state: AppState, art: Mitteilungsarten.Art, oeffnen: (String) -> Unit, scope: CoroutineScope, personen: Int, zuGlocken: () -> Unit) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    var offen by rememberSaveable(art.name) { mutableStateOf(false) }
    val an = Mitteilungsarten.an(settings, art)
    val titel = when (art) {
        Mitteilungsarten.Art.DEPOT -> S.mtDepot
        Mitteilungsarten.Art.ALARME -> S.mtAlarme
        Mitteilungsarten.Art.RUECKBLICK -> S.rbTitel
        Mitteilungsarten.Art.NEWS -> S.news
        Mitteilungsarten.Art.COPY -> S.mtCopy
        Mitteilungsarten.Art.WELT -> S.mtWelt
        Mitteilungsarten.Art.UPDATES -> S.channelUpdates
    }
    val abstand = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ohneInhalt = art == Mitteilungsarten.Art.UPDATES
        Row(
            Modifier.weight(1f).then(if (ohneInhalt) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = if (offen) S.less else S.more) { offen = !offen }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!ohneInhalt) { ExpandArrow(offen); Spacer(Modifier.width(10.dp)) }
            Text(titel, style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = an,
            modifier = Modifier.tradeDescription(titel),
            onCheckedChange = { v -> scope.launch { state.settings.update { Mitteilungsarten.setTo(it, art, v) } } },
            // Colours like ToggleRow
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
    if (!offen) return
    Column(Modifier.fillMaxWidth()) {
        when (art) {
            Mitteilungsarten.Art.UPDATES -> Unit
            Mitteilungsarten.Art.DEPOT -> ExpandableText(S.mtDepotHinweis, abstand)
            Mitteilungsarten.Art.ALARME -> { ExpandableText(S.mtAlarmeHinweis, abstand); AlertExtrasSection(state) }
            Mitteilungsarten.Art.RUECKBLICK -> {
                val rueckblicke by state.rueckblicke.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { state.loadDailyReviews() }
                ExpandableText(S.rbMitteilungHinweis, abstand)
                // Switch and time are on the review page
                NavRow(S.rbTitel, reviewProfileLine(rueckblicke?.tage?.size ?: 0, settings)) { oeffnen("rueckblick") }
            }
            Mitteilungsarten.Art.NEWS -> {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    listOf(MITTEILUNG_WICHTIGE, MITTEILUNG_EIGENE_WICHTIGE, MITTEILUNG_EIGENE, MITTEILUNG_ALLE, MITTEILUNG_QUELLEN).forEach { stufe ->
                        val neu = stufe == MITTEILUNG_EIGENE || stufe == MITTEILUNG_EIGENE_WICHTIGE || stufe == MITTEILUNG_QUELLEN
                        OptionRow(
                            if (neu) S.feedNotifyOption(stufe) else S.newsNotifyOption(stufe),
                            if (neu) S.feedNotifyOptionHint(stufe) else S.newsNotifyOptionHint(stufe),
                            settings.newsMitteilung == stufe,
                        ) { state.setNewsNotification(stufe) }
                    }
                }
                NewsNotifySelection(state, settings)
            }
            // The bells for persons and insiders are in the „Glocken“ list further down
            Mitteilungsarten.Art.COPY -> {
                ExpandableText(app.tryfolio.i18n.Runde8aTexte.t("mt.copy"), abstand)
                NavRow(S.glockeListe, S.copyBellsSubtitle(personen)) { zuGlocken() }
            }
            Mitteilungsarten.Art.WELT -> {
                ExpandableText(S.mtWeltHinweis, abstand)
                // [0.75] Securities in the portfolio for which only expired classifications exist: no more notification, this is stated here
                var alt by remember { mutableStateOf<Pair<Int, Long>?>(null) }
                LaunchedEffect(Unit) {
                    alt = try {
                        val depot = state.impactHoldings().first
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            app.tryfolio.engine.WeltMeldung.isHiddenByAge(
                                app.tryfolio.engine.Einflussverzeichnis.geladen, depot, java.time.LocalDate.now().toEpochDay(),
                            )
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
                }
                alt?.let { (n, bis) -> WorldRow(S.abhAbgelaufen, n.toString(), listOf(S.abhExpiredNote(Fmt.date(bis * 86_400_000L)))) }
            }
        }
    }
}
