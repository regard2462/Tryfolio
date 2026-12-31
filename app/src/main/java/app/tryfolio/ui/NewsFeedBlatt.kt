package app.tryfolio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.engine.Runde10a
import app.tryfolio.AppState
import app.tryfolio.engine.EigenerFeed
import app.tryfolio.i18n.Nachrichten0812Texte
import app.tryfolio.i18n.S
import app.tryfolio.market.Rss
import kotlinx.coroutines.launch

// Row with a checkmark to select and deselect a source (5.96): title and note below each other, the whole row toggles.
@Composable
internal fun CheckboxRow(titel: String, hint: String?, an: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = an, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = an, onCheckedChange = null)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(titel, style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// Create or edit your own feed (5.96): name, chosen app sources and own RSS feeds. A fixed
// app address is taken over as a chosen source, an own feed only after a successful fetch.
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun NewsFeedSheet(state: AppState, feed: EigenerFeed.Feed?, onGespeichert: (String) -> Unit, onDismiss: () -> Unit, alsBlatt: Boolean = true) {
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val deutsch = settings.sprache == app.tryfolio.data.Lang.DE
    val quellen = remember(settings) { state.activeNewsSources(settings) }
    val feeds = remember(settings.newsFeedKategorien) { state.customNewsFeeds(settings) }
    val scope = rememberCoroutineScope()

    // State of the sheet: name, chosen sources, feeds, notify flag and the check of an address.
    var name by remember(feed?.kennung) { mutableStateOf(feed?.name ?: "") }
    val gewaehlt = remember(feed?.kennung) { mutableStateListOf<String>().apply { feed?.quellen?.let { addAll(it) } } }
    val zugaenge = remember(feed?.kennung) { mutableStateListOf<EigenerFeed.Zugang>().apply { feed?.zugaenge?.let { addAll(it) } } }
    var melden by remember(feed?.kennung) { mutableStateOf(feed?.melden ?: true) }
    var eingabe by remember(feed?.kennung) { mutableStateOf("https://") }
    var meldung by remember(feed?.kennung) { mutableStateOf<Pair<String, Boolean>?>(null) }
    var prueft by remember(feed?.kennung) { mutableStateOf(false) }
    var loeschenFrage by remember(feed?.kennung) { mutableStateOf(false) }
    var umbenennen by remember(feed?.kennung) { mutableStateOf<EigenerFeed.Zugang?>(null) }
    var neuerName by remember(feed?.kennung) { mutableStateOf("") }

    // App sources to choose from; switched-off chosen sources are added from the fixed stock.
    val app = quellen.filterNot { EigenerFeed.isCustomAccess(it) }
    val appSchluessel = app.mapTo(HashSet()) { it.schluessel }
    val gruppen = (app + gewaehlt.filter { it !in appSchluessel }
        .mapNotNull { s -> Rss.builtInSources(deutsch).firstOrNull { it.schluessel == s } })
        .groupBy { it.anbieter }

    // Check input: take over a fixed app source or add an own feed after fetching.
    fun verify() {
        val a = EigenerFeed.addressFrom(eingabe)
        val fehler = a.fehler
        if (fehler != null) {
            meldung = S.feedError(fehler) to true
            return
        }
        val adr = a.adresse ?: return
        // Hidden sources of other languages do not count as fixed sources: the address becomes an own feed
        val fest = EigenerFeed.builtInFor(adr, Rss.onlyEnglishSources(Rss.builtInSources(deutsch), settings.nurEnglischeQuellen) + app)
        if (fest != null) {
            if (fest.schluessel !in gewaehlt) gewaehlt.add(fest.schluessel)
            meldung = S.feedAlreadyInApp(fest.name) to false
            eingabe = "https://"
        } else if (zugaenge.any { it.adresse == adr }) {
            meldung = S.feedSchonDrin to true
        } else {
            prueft = true
            meldung = S.newsFeedChecking to false
            scope.launch {
                val p = state.checkNewsAccess(adr)
                prueft = false
                when {
                    !p.erreichbar -> meldung = S.feedNichtErreichbar to true
                    !p.feed -> meldung = (if (EigenerFeed.isAccessDenied(p.status)) Nachrichten0812Texte.t("feed.abgewiesen") else S.feedKeinFeed) to true
                    else -> {
                        // If the app only found the feed on the page, its address applies (checked again, not twice)
                        val gefunden = p.adresse?.let { EigenerFeed.addressFrom(it).adresse }
                        val ziel = gefunden ?: adr
                        val titel = p.titel.ifBlank { Rss.domain(ziel) }
                        val feste = if (gefunden != null) EigenerFeed.builtInFor(ziel, Rss.onlyEnglishSources(Rss.builtInSources(deutsch), settings.nurEnglischeQuellen) + app) else null
                        if (feste != null) {
                            if (feste.schluessel !in gewaehlt) gewaehlt.add(feste.schluessel)
                            meldung = S.feedAlreadyInApp(feste.name) to false
                        } else if (zugaenge.any { it.adresse == ziel }) {
                            meldung = S.feedSchonDrin to true
                        } else {
                            zugaenge.add(EigenerFeed.Zugang(titel, ziel))
                            meldung = (if (gefunden != null) Nachrichten0812Texte.t("feed.gefunden", Rss.domain(ziel), p.anzahl.toString()) else S.feedAccessOk(titel, p.anzahl)) to false
                        }
                        eingabe = "https://"
                    }
                }
            }
        }
    }

    FeedSheetShell(alsBlatt, onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (feed == null) S.feedErstellen else S.feedBearbeiten, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(
                    enabled = EigenerFeed.validated(EigenerFeed.Feed(feed?.kennung ?: "", name, gewaehlt, zugaenge, melden)) &&
                        !prueft && (feed != null || feeds.size < EigenerFeed.MAX_FEEDS),
                    onClick = {
                        val k = feed?.kennung ?: EigenerFeed.newDeviceId(feeds, System.currentTimeMillis())
                        state.saveNewsFeed(EigenerFeed.Feed(k, name.trim(), gewaehlt.toList(), zugaenge.toList(), melden))
                        onGespeichert(k)
                        onDismiss()
                    },
                ) { Text(S.save) }
            }
            if (feed == null && feeds.size >= EigenerFeed.MAX_FEEDS) {
                Text(S.feedTooMany(EigenerFeed.MAX_FEEDS), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp))
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(EigenerFeed.MAX_NAME) },
                label = { Text(S.feedName) },
                singleLine = true,
                shape = RoundedCornerShape(Radius.field),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
            if (gewaehlt.isEmpty() && zugaenge.isEmpty()) {
                Text(S.feedOhneQuelle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
            }
            ToggleRow(S.feedMelden, melden) { melden = it }
            SectionHeader(S.feedZugaenge)
            zugaenge.forEach { z ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(z.titel.ifBlank { Rss.domain(z.adresse) }, style = MaterialTheme.typography.titleSmall)
                    Text(z.adresse, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // If both buttons do not fit side by side (large type), the second goes below instead of wrapping
                    androidx.compose.foundation.layout.FlowRow(verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
                        TextButton(onClick = { umbenennen = z; neuerName = z.titel.ifBlank { Rss.domain(z.adresse) } }) { Text(S.feedUmbenennen) }
                        TextButton(onClick = { zugaenge.remove(z) }) { Text(S.newsRemove, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            OutlinedTextField(
                value = eingabe,
                onValueChange = { eingabe = it.take(EigenerFeed.MAX_ADRESSE + 20); meldung = null },
                label = { Text(S.newsFeedUrl) },
                singleLine = true,
                shape = RoundedCornerShape(Radius.field),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            )
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !prueft && zugaenge.size < EigenerFeed.MAX_ZUGAENGE, onClick = { verify() }) { Text(S.feedPruefen) }
                if (prueft) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            meldung?.let { (text, fehler) ->
                Text(
                    text, style = MaterialTheme.typography.bodySmall,
                    color = if (fehler) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            SectionHeader(S.feedQuellenApp, unten = TITEL_VOR_ZWISCHENKOPF)
            gruppen.entries.forEachIndexed { i, (anbieter, liste) ->
                IntermediateHeading(S.newsProvider(anbieter), oben = if (i == 0) 0.dp else 12.dp)
                liste.forEach { q ->
                    CheckboxRow(
                        Runde10a.withoutProviderName(q.name, S.newsProvider(anbieter)),
                        if (q.schluessel !in appSchluessel) S.feedQuelleAus
                        else if (q.anbieter == Rss.Anbieter.EIGENE) Rss.domain(q.adresse)
                        else S.newsCategory(q.kategorie),
                        q.schluessel in gewaehlt,
                    ) { an -> if (an) { if (q.schluessel !in gewaehlt) gewaehlt.add(q.schluessel) } else gewaehlt.remove(q.schluessel) }
                }
            }
            if (feed != null) {
                Spacer(Modifier.height(12.dp))
                ActionLineWide(S.feedLoeschen, danger = true) { loeschenFrage = true }
            }
        }
    }
    // Rename a feed source: the new name applies when the feed is saved.
    umbenennen?.let { z ->
        AlertDialog(
            onDismissRequest = { umbenennen = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.feedUmbenennen) },
            text = {
                OutlinedTextField(
                    value = neuerName,
                    onValueChange = { neuerName = it.take(EigenerFeed.MAX_ZUGANG_NAME) },
                    label = { Text(S.feedZugangName) },
                    singleLine = true,
                    shape = RoundedCornerShape(Radius.field),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val i = zugaenge.indexOfFirst { it.adresse == z.adresse }
                    if (i >= 0) zugaenge[i] = EigenerFeed.renamedAccess(zugaenge[i], neuerName)
                    umbenennen = null
                }) { Text(S.save) }
            },
            dismissButton = { TextButton(onClick = { umbenennen = null }) { Text(S.cancel) } },
        )
    }
    // Delete only after confirmation.
    if (loeschenFrage && feed != null) {
        AlertDialog(
            onDismissRequest = { loeschenFrage = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(Radius.card),
            title = { Text(S.feedDeleteQuestion(feed.name)) },
            text = { Text(S.feedLoeschenText) },
            confirmButton = {
                TextButton(onClick = { loeschenFrage = false; state.deleteNewsFeed(feed.kennung); onDismiss() }) {
                    Text(S.delete, color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { loeschenFrage = false }) { Text(S.cancel) } },
        )
    }
}

// Wrapper of the feed sheet: the sheet itself or, for the image tests, its form without its own window.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedSheetShell(alsBlatt: Boolean, onDismiss: () -> Unit, inhalt: @Composable ColumnScope.() -> Unit) {
    if (alsBlatt) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.background,
            shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
            content = inhalt,
        )
    } else {
        SheetSnapshotFrame(inhalt)
    }
}

// Header of an own feed tab (5.96): source names, switched-off ones in the warning colour and the pencil to edit.
@Composable
internal fun FeedHeader(feed: EigenerFeed.Feed, quellen: List<Rss.Quelle>, deutsch: Boolean, onBearbeiten: () -> Unit) {
    val (namen, fehlendNamen) = remember(feed, quellen) {
        val fest = Rss.builtInSources(deutsch)
        val namen = feed.quellen.map { s ->
            quellen.firstOrNull { it.schluessel == s }?.name ?: fest.firstOrNull { it.schluessel == s }?.name ?: s
        }.distinct() + feed.zugaenge.map { it.titel.ifBlank { Rss.domain(it.adresse) } }
        val fehlendNamen = EigenerFeed.missingSources(feed, quellen).map { s -> fest.firstOrNull { it.schluessel == s }?.name ?: s }
        namen to fehlendNamen
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            DotSeparatedText(namen.joinToString(PUNKT))
            if (fehlendNamen.isNotEmpty()) {
                Text(
                    S.feedDisabled(fehlendNamen.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalSignal.current.warn,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        IconButton(onClick = onBearbeiten) { Icon(Icons.Filled.Edit, S.feedBearbeiten, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
