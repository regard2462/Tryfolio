package app.tryfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.Lang
import app.tryfolio.engine.NewsBranchen
import app.tryfolio.engine.NewsBranchenListe
import app.tryfolio.engine.Themenkoerbe
import app.tryfolio.engine.TrendListe
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.NewsBranchenTexte
import app.tryfolio.i18n.S
import app.tryfolio.market.Rss
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

// News by industry or theme (0.86): a pill in the news pill row with a selection sheet, the assignment
// of the headlines in the background (engine/NewsBranchen) and the count per theme for the "Nachrichten" (news) row in the trends.

private fun inGerman() = I18n.lang == Lang.DE

// Name as in the trends and the industry phase: row of the trends, otherwise the name of the industry
internal fun peerIndustryName(id: String, deutsch: Boolean): String {
    val t = NewsBranchen.topicOf(id) ?: return id
    val e = t.trend?.let { TrendListe.entryFor(it) } ?: return if (deutsch) t.de else t.en
    return TrendListe.name(e, deutsch)
        ?: Themenkoerbe.KOERBE.indexOfFirst { it.schluessel == e.korb }.takeIf { it >= 0 }?.let { S.basketName(it) } ?: e.id
}

// Key for sorting by name: umlauts like their base letter
private fun sortKey(s: String): String =
    s.lowercase().replace('ä', 'a').replace('ö', 'o').replace('ü', 'u').replace("ß", "ss")

// Assignment of the headlines to the themes, computed in the background. fuer: the list it applies to.
internal class BrancheZuordnung(val je: Map<String, Set<String>>, val fuer: List<Rss.Eintrag>?) {
    fun finishedState(liste: List<Rss.Eintrag>) = fuer === liste
}

@Composable
internal fun rememberIndustryMapping(aktiv: Boolean, liste: List<Rss.Eintrag>): BrancheZuordnung {
    var aus by remember { mutableStateOf(BrancheZuordnung(emptyMap(), null)) }
    LaunchedEffect(aktiv, liste) {
        if (!aktiv) return@LaunchedEffect
        val m = withContext(Dispatchers.Default) {
            val aus = HashMap<String, Set<String>>()
            // Pauses between the items, so the UI stays smooth
            for ((i, e) in liste.withIndex()) { aus[e.id] = NewsBranchenListe.topicsOf(e); if (i % 20 == 0) yield() }
            aus
        }
        aus = BrancheZuordnung(m, liste)
    }
    return aus
}

// Only headlines with the theme; null = all. Headlines without an assignment are dropped.
internal fun newsIndustryFilter(liste: List<Rss.Eintrag>, id: String?, z: BrancheZuordnung): List<Rss.Eintrag> =
    if (id == null) liste else liste.filter { id in z.je[it.id].orEmpty() }

// Number of headlines per theme from the loaded news ("Nachrichten" row in the trends); null as long as there is nothing
@Composable
internal fun rememberNewsIndustryCounts(state: AppState): Map<String, Int>? {
    val stand by state.news.stand.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (stand.eintraege.isEmpty()) runCatching { state.loadNews() } }
    var zahlen by remember { mutableStateOf<Map<String, Int>?>(null) }
    // Recomputed only on new items (count or latest timestamp), not on every fetch with the same content
    val stand0 = remember(stand.eintraege) { NewsBranchenListe.newsStateKey(stand.eintraege) }
    LaunchedEffect(stand0) {
        if (stand.eintraege.isEmpty()) return@LaunchedEffect
        zahlen = withContext(Dispatchers.Default) { countWithPauses(stand.eintraege) }
    }
    return zahlen
}

// Count with pauses between the items (assignment is compute-intensive, the UI should stay smooth)
private suspend fun countWithPauses(liste: List<Rss.Eintrag>): Map<String, Int> {
    // Once per news state: without a new item the result comes from memory
    val schluessel = NewsBranchenListe.newsStateKey(liste)
    NewsBranchenListe.cachedCount(schluessel)?.let { return it }
    val paare = ArrayList<Pair<Rss.Eintrag, Set<String>>>()
    for ((i, e) in NewsBranchenListe.countableEntries(liste).withIndex()) { paare += e to NewsBranchenListe.topicsOf(e); if (i % 20 == 0) yield() }
    return NewsBranchenListe.countByTopic(paare).also { NewsBranchenListe.cacheCount(schluessel, it) }
}

// Pill of the pill row: "Branche" (industry), after the choice the name of the theme. A tap opens the selection sheet.
@Composable
internal fun NewsIndustryPill(wahl: String?, eintraege: List<Rss.Eintrag>, onWahl: (String?) -> Unit, rollen: androidx.compose.foundation.ScrollState? = null) {
    var offen by rememberSheetOpen("NewsBranchenUi:offen#1")
    val de = inGerman()
    // The selected pill scrolls fully into the visible part of the pill row, also on opening with a selected theme. Only its own
    // row scrolls (not bringIntoView: that would also move the tab pager).
    var links by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    val rand = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.roundToPx() }
    LaunchedEffect(wahl, links) { if (wahl != null && links >= 0 && rollen != null) rollen.scrollTo((links - rand).coerceAtLeast(0)) }
    Box(Modifier.onGloballyPositioned { links = it.positionInParent().x.toInt() }) {
        Chip(wahl?.let { peerIndustryName(it, de) } ?: NewsBranchenTexte.t(de, "bn.pille"), active = wahl != null) { offen = true }
    }
    if (offen) NewsIndustrySheet(wahl, eintraege, onWahl) { offen = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewsIndustrySheet(wahl: String?, eintraege: List<Rss.Eintrag>, onWahl: (String?) -> Unit, onDismiss: () -> Unit) {
    var zahlen by remember { mutableStateOf<Map<String, Int>?>(null) }
    val stand1 = remember(eintraege) { NewsBranchenListe.newsStateKey(eintraege) }
    LaunchedEffect(stand1) { zahlen = withContext(Dispatchers.Default) { countWithPauses(eintraege) } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = localSheetState(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        NewsIndustryContent(wahl, zahlen, onWahl, onDismiss)
    }
}

// Content of the selection sheet (also for the image tests): all industries and themes by name, on the right the number of headlines
@Composable
internal fun NewsIndustryContent(wahl: String?, zahlen: Map<String, Int>?, onWahl: (String?) -> Unit, onDismiss: () -> Unit) {
    val de = inGerman()
    val namen = remember(de) { NewsBranchen.THEMEN.map { it.id to peerIndustryName(it.id, de) }.sortedBy { sortKey(it.second) } }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        Text(NewsBranchenTexte.t(de, "bn.titel"), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        BrancheZeile(NewsBranchenTexte.t(de, "bn.alle"), null, wahl == null) { onWahl(null); onDismiss() }
        namen.forEach { (id, name) ->
            BrancheZeile(name, zahlen?.get(id)?.takeIf { it > 0 }?.toString(), wahl == id) { onWahl(id); onDismiss() }
        }
    }
}

@Composable
private fun BrancheZeile(titel: String, zahl: String?, an: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = an, onClick = null)
        Spacer(Modifier.width(8.dp))
        Text(titel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
        if (zahl != null) {
            Spacer(Modifier.width(12.dp))
            Text(zahl, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
        }
    }
}
