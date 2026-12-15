package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Backup
import app.tryfolio.data.Lang
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.rememberOeffnen
import app.tryfolio.plattform.rememberSpeichern
import kotlinx.coroutines.launch

// Profil: Kopf mit Profilkreis und Vermoegen, darunter alle Bereiche als Zeilen.
// Unterseiten kommen als Blatt von unten. avatarShown meldet, ob die Startseite das Profil ganz
// erreicht hat; bis dahin zeigt sie den wandernden Profilkreis selbst (siehe HomePage).
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: AppState,
    onOpen: (String) -> Unit,
    onNavigate: (String) -> Unit = {},
    onTransfer: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    avatarShown: () -> Boolean = { true },
) {
    val account by state.account.collectAsStateWithLifecycle()
    val valuation by state.valuation.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val signal = LocalSignal.current
    val scope = rememberCoroutineScope()

    var showReset by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(false) }
    val hide = settings.hideBalances

    var exportDone by remember { mutableStateOf<String?>(null) }
    var abgleichOffen by remember { mutableStateOf(false) }
    // Sichern und Einlesen ueber den Dateidialog der Plattform (Android: Dokumentauswahl, Desktop: Datei-Dialog)
    val exportieren = rememberExportMitWahl(state) { text, ok ->
        exportDone = if (ok) state.exportMeldung(text.length / 1024 + 1) else S.exportFailed
    }
    val importieren = rememberPortfolioImport(state)

    // Das Profil ist die dritte Seite der Startseite (siehe HomeScreen). Ein Wisch von links nach rechts oder die
    // Zurueck-Geste (Desktop: Escape) fuehren dorthin zurueck, woher man kam.
    LazyColumn(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), state = listState) {
        item {
            Row(
                Modifier.padding(start = HomePage.AVATAR_START, end = 20.dp, top = HomePage.AVATAR_TOP_LARGE),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileAvatar(
                    initial = settings.ownerName.take(1).ifBlank { "T" }.uppercase(),
                    modifier = Modifier.graphicsLayer { alpha = if (avatarShown()) 1f else 0f },
                ) { editName = true }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).clickable { editName = true }) {
                    Text(settings.ownerName.ifBlank { S.yourProfile }, style = MaterialTheme.typography.headlineSmall)
                    Text(S.practiceSince(Fmt.date(account.createdAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(Radius.card))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
            ) {
                Column {
                    Text(S.totalWealth, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (hide) "•••••• " + Fmt.symbol else Fmt.money(valuation.total), style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.waehrungWechsel(state))
                    Spacer(Modifier.height(10.dp))
                    // Drei Spalten; bei grosser Systemschrift weniger Spalten, damit kein Wert und kein Wort umbricht
                    AdaptivRaster(spalten = 3, abstandX = 0.dp, abstandY = 8.dp) {
                        Column {
                            Text(S.securities, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (hide) "•••• " + Fmt.symbol else Fmt.money(valuation.securities).ohneUmbruch(), style = MaterialTheme.typography.titleSmall)
                        }
                        Column {
                            Text(S.cash, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (hide) "•••• " + Fmt.symbol else Fmt.money(valuation.cash).ohneUmbruch(), style = MaterialTheme.typography.titleSmall)
                        }
                        Column {
                            Text(S.result, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (hide) "••••" else Fmt.signedPct(valuation.profitPct).ohneUmbruch(),
                                style = MaterialTheme.typography.titleSmall,
                                color = if (hide) MaterialTheme.colorScheme.onSurface else signal.forChange(valuation.profit),
                            )
                        }
                    }
                    // Offene Wetten zaehlen zum Gesamtvermoegen: sie stehen als eigener Teil, damit die Summe aufgeht
                    if (valuation.wetten > 0.005) {
                        Spacer(Modifier.height(10.dp))
                        Text(S.pmOpenBets, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (hide) "•••• " + Fmt.symbol else Fmt.money(valuation.wetten), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }

        // Suche und Datenquellen direkt unter der Wertuebersicht
        item(key = "suche") { EinstellungenSuche(onNavigate) }
        item(key = "datenquellen") {
            val gesundheit by app.tryfolio.market.Quellen.gesundheit.collectAsStateWithLifecycle()
            val aus by app.tryfolio.engine.Quellenwahl.ausFlow.collectAsStateWithLifecycle()
            val (an, gesamt) = quellenAktivZahl(settings, aus, gesundheit, System.currentTimeMillis())
            NavRow(S.dqTitel, app.tryfolio.i18n.QuellenGruppenTexte.t("anzahl", an.toString(), gesamt.toString())) { onNavigate(DATENQUELLEN) }
        }

        // Sprache und Darstellung gleich unter der Wertuebersicht, nicht erst nach den Einstellungen
        item {
            SectionHeader(S.language)
            SegmentRow(
                listOf(S.languageSystem, S.languageGerman, S.languageEnglish),
                selected = if (settings.languageAuto) 0 else if (settings.language == Lang.DE) 1 else 2,
            ) { i ->
                when (i) {
                    0 -> state.setLanguage(Lang.system(), auto = true)
                    1 -> state.setLanguage(Lang.DE)
                    else -> state.setLanguage(Lang.EN)
                }
            }
            NavRow(S.appearance, S.esUntertitel(designName(settings.appearance), settings.logosFarbig, settings.logoRund)) { onNavigate(ERSCHEINUNGSBILD) }
        }

        // Nur, was es auf der Startseite nicht schon gibt: Orders, Sparplaene, Analytics, Copytrading und Importieren
        // sind Kacheln, Aktivitaet, Statistik und Ueberweisen stehen im Cash-Reiter (seit 5.92).
        item {
            SectionHeader(S.portfolio)
            NavRow(S.documents) { onNavigate("documents") }
            val stRegel = steuerRegel(settings.land, settings.steuerSatz)
            NavRow(
                S.taxOverview,
                if (!stRegel.istDe) steuerKurztext(stRegel)
                else if (settings.allowance > 0) S.allowanceSet(Fmt.euroFest(settings.allowance, 0)) else S.allowanceNotSet,
            ) { onNavigate("tax") }
            // Zinsen auf Cash stellt man unter Erweitert ein; hier steht der geltende Satz
            NavRow(S.interestOnCash, "${Fmt.pct(settings.interestPct)} ${S.perAnnum}") { onNavigate(PROFIL_ERWEITERT_ZINS) }
            if (wiederanlageMoeglich(state)) {
                ToggleRow(S.wlGlobal, settings.divWiederanlage, S.wlGlobalHinweis) { v -> scope.launch { state.settings.update { it.copy(divWiederanlage = v) } } }
            }
            val geld = { v: Double -> if (hide) "•••• " + Fmt.symbol else Fmt.euro(v) }
            // Die App bucht in Euro: in anderer Anzeigewaehrung wandert die Zahl mit dem Kurs, der Euro-Betrag nicht
            // [0.90] In einer Fremdwaehrung mit dem Kurs des Buchungstags (VerkaufTagKurs), nicht mit dem von heute
            Fmt.kaufkursStand
            val zahlen = app.tryfolio.engine.VerkaufTagKurs.zahlungen(account)
            val gebuchtHinweis = if (Fmt.anzeigeWaehrung != "EUR" && !hide) app.tryfolio.i18n.Runde6Texte.t("gebucht", Fmt.euroFest(account.deposited)) else null
            KeyValueRow(S.deposited, geld(zahlen.eingezahlt), hint = gebuchtHinweis)
            if (account.transferredIn > 0) KeyValueRow(S.transferredIn, geld(zahlen.uebernommen))
            KeyValueRow(S.withdrawn, geld(zahlen.ausgezahlt))
        }

        // Alltagseinstellungen zuerst: Mitteilungen, Sprache, Darstellung, Land und Waehrung. Fachliches wie
        // Spannen und Kursabruf steht auf der Unterseite Erweitert, Schluessel unter Daten. Stufe der
        // News-Mitteilungen und alle Glocken stehen auf der Seite Mitteilungen.
        item {
            SectionHeader(S.profilEinstellungen)
            // Mitteilungen nach Arten auf eigener Seite (0.68)
            if (Plattform.mitteilungen) NavRow(
                S.notifications,
                S.mtProfil(settings.notifications, app.tryfolio.engine.Mitteilungsarten.aktiv(settings, Plattform.aktualisierbar), app.tryfolio.engine.Mitteilungsarten.arten(Plattform.aktualisierbar).size),
            ) { onNavigate(MITTEILUNGEN) }
            // Tages- und Wochenrueckblick
            val rueckblicke by state.rueckblicke.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { state.rueckblickeLaden() }
            NavRow(S.rbTitel, rueckblickZeile(rueckblicke?.tage?.size ?: 0, settings)) { onNavigate("rueckblick") }
        }

        // Land, Waehrung und Handelszeiten; welche Waehrung gerade angezeigt wird
        item { RegionAbschnitt(state) }

        item {
            SectionHeader(S.profilSicherheit)
            val sperrArt by state.sperrArt.collectAsStateWithLifecycle()
            NavRow(S.sperreTitel, S.sperreStatus(sperrArt)) { onNavigate("sperre") }
            ToggleRow(S.svAusEinstellung, !settings.suchverlaufAus) { v -> state.suchverlaufAusSetzen(!v) }
            ToggleRow(S.hideBalances, settings.hideBalances) { v -> scope.launch { state.settings.update { it.copy(hideBalances = v) } } }
            // Schuetteln braucht den Bewegungssensor des Telefons
            if (Plattform.schuetteln) ToggleRow(S.shakeToHide, settings.shakeToHide) { v -> scope.launch { state.settings.update { it.copy(shakeToHide = v) } } }
            if (app.tryfolio.plattform.bildschutzMoeglich) NavRow(S.screenshotsTitel, S.screenshotsOption(settings.screenshots)) { onNavigate("screenshots") }
        }

        item {
            SectionHeader(S.profilDaten)
            NavRow(S.exportPortfolio, S.exportNotizen) { exportieren() }
            NavRow(S.importPortfolio) { importieren() }
            // [0.88] Abgleich der Geraete ueber einen Ordner (ui/AbgleichOrdner.kt)
            if (app.tryfolio.plattform.AbgleichPlattform.verfuegbar) {
                val abStand by state.abgleich.stand.collectAsStateWithLifecycle()
                NavRow(app.tryfolio.i18n.Abgleich0912Texte.t("ab.zeile"), abgleichZeilenText(abStand)) { abgleichOffen = true }
            }
            if (Plattform.kursabruf) NavRow(S.zgTitle, S.zgProfileSubtitle(listOf(settings.keyGuardian, settings.keyFinnhub, settings.keyAlphaVantage, settings.keyEodhd, settings.keyMassive, settings.keyTiingo, settings.keyTwelveData, settings.keyDart, settings.keyDeepl, settings.keyRedditId, settings.keyFec, settings.keyUspto, settings.keyDol, settings.keyAgsi, settings.keyEntsoe, settings.keyMetaculus, settings.polyAdresse, settings.keyCourtListener, settings.bskyAppPasswort, settings.keyFinraId, settings.keyErklaerer, settings.flexToken).count { it.isNotBlank() })) {
                onNavigate("zugaenge")
            }
            if (app.tryfolio.plattform.Widgets.verfuegbar) NavRow(S.widgetsTitel) { onNavigate("widgets") }
            // Spannen, Kursabruf, eigener Zinssatz, Registerdaten und Export fuer Portfolio Performance
            NavRow(S.profilErweitert, S.erwUntertitel) { onNavigate(PROFIL_ERWEITERT) }
        }

        item {
            SectionHeader(S.aboutTitle)
            AufklappText(S.aboutText, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            NavRow(S.guideTitle) { onNavigate("guide") }
            NavRow(S.lizenzenTitel) { onNavigate(LIZENZEN) }
            NavRow(app.tryfolio.i18n.DatenschutzTexte.text(app.tryfolio.i18n.I18n.lang == Lang.DE, "titel")) { onNavigate(DATENSCHUTZ) }
            KeyValueRow(S.version, app.tryfolio.market.Aktualisierung.FASSUNG)
            KaffeeZeile()
            val neu = settings.updateFassung
            if (Plattform.aktualisierbar && settings.updateLink.isNotBlank() &&
                app.tryfolio.market.Aktualisierung.neuer(neu, app.tryfolio.market.Aktualisierung.FASSUNG)
            ) {
                val uri = appLinks()
                NavRow(S.updRowTitle(neu)) { runCatching { uri.openUri(settings.updateLink) } }
            } else {
                // Alte Fassung: auch ohne Antwort von GitHub und auf iOS
                val monate = app.tryfolio.market.Aktualisierung.alterMonate(app.tryfolio.engine.Uhr.jetzt())
                if (app.tryfolio.market.Aktualisierung.alterStufe(monate) > 0) {
                    val uri = appLinks()
                    NavRow(S.altZeile(monate)) { runCatching { uri.openUri(app.tryfolio.market.Quellen.link("releases", "https://github.com/regard2462/Tryfolio/releases")) } }
                }
            }
            // Fehlerbericht: unscheinbare letzte Zeile des Bereichs Ueber, auch ueber die Einstellungssuche erreichbar
            FehlerberichtZeile { onNavigate(FEHLERBERICHT) }
            // Zuruecksetzen steht mit Abstand in einer eigenen Gruppe; der Dialog fragt vor dem Loeschen
            Spacer(Modifier.height(28.dp))
            SectionHeader(S.reset)
            ActionLineWide(S.resetDepot, danger = true) { showReset = true }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.resetTitle) },
            text = { Text(S.resetText(Fmt.euro(Trading.startkapital(account), 0))) },
            confirmButton = { TextButton(onClick = { state.reset(Trading.startkapital(account)); showReset = false }) { Text(S.reset) } },
            dismissButton = { TextButton(onClick = { showReset = false }) { Text(S.cancel) } },
        )
    }

    if (editName) {
        var text by remember { mutableStateOf(settings.ownerName) }
        AlertDialog(
            onDismissRequest = { editName = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.personalData) },
            text = { OutlinedTextField(value = text, onValueChange = { text = it.take(40) }, label = { Text(S.firstName) }, singleLine = true, shape = RoundedCornerShape(Radius.field)) },
            confirmButton = { TextButton(onClick = { scope.launch { state.settings.update { it.copy(ownerName = text.trim()) } }; editName = false }) { Text(S.save) } },
            dismissButton = { TextButton(onClick = { editName = false }) { Text(S.cancel) } },
        )
    }


    if (abgleichOffen) AbgleichDialog(state) { abgleichOffen = false }
    exportDone?.let { msg ->
        AlertDialog(
            onDismissRequest = { exportDone = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.exportTitle) },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { exportDone = null }) { Text(S.ok) } },
        )
    }

}

// Seite zum Unterstuetzen der App bei Buy Me a Coffee.
const val KAFFEE_LINK = "https://buymeacoffee.com/regard2462"

// Zeile mit einer gezeichneten Kaffeetasse auf gelbem Grund; oeffnet die Seite im Browser.
@Composable
private fun KaffeeZeile() {
    val uri = appLinks()
    Row(
        Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(KAFFEE_LINK) } }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(36.dp)) {
            val dunkel = androidx.compose.ui.graphics.Color(0xFF1A1A1A)
            drawCircle(androidx.compose.ui.graphics.Color(0xFFFFDD00))
            val w = size.width
            val strich = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            // Tasse
            drawRoundRect(dunkel, topLeft = androidx.compose.ui.geometry.Offset(w * 0.26f, w * 0.42f),
                size = androidx.compose.ui.geometry.Size(w * 0.38f, w * 0.32f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.08f))
            // Henkel
            drawArc(dunkel, startAngle = -90f, sweepAngle = 180f, useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(w * 0.56f, w * 0.47f), size = androidx.compose.ui.geometry.Size(w * 0.18f, w * 0.18f), style = strich)
            // Dampf
            drawLine(dunkel, androidx.compose.ui.geometry.Offset(w * 0.38f, w * 0.24f), androidx.compose.ui.geometry.Offset(w * 0.38f, w * 0.34f), strokeWidth = w * 0.06f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(dunkel, androidx.compose.ui.geometry.Offset(w * 0.50f, w * 0.22f), androidx.compose.ui.geometry.Offset(w * 0.50f, w * 0.34f), strokeWidth = w * 0.06f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(S.kaffeeTitel, style = MaterialTheme.typography.titleSmall)
        }
    }
}
