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

// Nachrichten nach Branche oder Thema (0.86): eine Pille in der Pillenzeile der Nachrichten mit Auswahlblatt, die Zuordnung
// der Schlagzeilen im Hintergrund (engine/NewsBranchen) und die Zahl je Thema fuer die Zeile "Nachrichten" in den Trends.

private fun deutsch() = I18n.lang == Lang.DE

// Name wie in den Trends und der Branchenphase: Zeile der Trends, sonst der Name der Branche
internal fun brancheName(id: String, deutsch: Boolean): String {
    val t = NewsBranchen.thema(id) ?: return id
    val e = t.trend?.let { TrendListe.eintrag(it) } ?: return if (deutsch) t.de else t.en
    return TrendListe.name(e, deutsch)
        ?: Themenkoerbe.KOERBE.indexOfFirst { it.schluessel == e.korb }.takeIf { it >= 0 }?.let { S.korbName(it) } ?: e.id
}

// Schluessel fuer die Sortierung nach dem Namen: Umlaute wie ihr Grundbuchstabe
private fun sortSchluessel(s: String): String =
    s.lowercase().replace('ä', 'a').replace('ö', 'o').replace('ü', 'u').replace("ß", "ss")

// Zuordnung der Schlagzeilen zu den Themen, im Hintergrund gerechnet. fuer: die Liste, fuer die sie gilt.
internal class BrancheZuordnung(val je: Map<String, Set<String>>, val fuer: List<Rss.Eintrag>?) {
    fun fertig(liste: List<Rss.Eintrag>) = fuer === liste
}

@Composable
internal fun rememberBrancheZuordnung(aktiv: Boolean, liste: List<Rss.Eintrag>): BrancheZuordnung {
    var aus by remember { mutableStateOf(BrancheZuordnung(emptyMap(), null)) }
    LaunchedEffect(aktiv, liste) {
        if (!aktiv) return@LaunchedEffect
        val m = withContext(Dispatchers.Default) {
            val aus = HashMap<String, Set<String>>()
            // Pausen zwischen den Meldungen, damit die Oberflaeche fluessig bleibt
            for ((i, e) in liste.withIndex()) { aus[e.id] = NewsBranchenListe.themen(e); if (i % 20 == 0) yield() }
            aus
        }
        aus = BrancheZuordnung(m, liste)
    }
    return aus
}

// Nur Schlagzeilen mit dem Thema; null = alle. Schlagzeilen ohne Zuordnung fallen weg.
internal fun newsBrancheFilter(liste: List<Rss.Eintrag>, id: String?, z: BrancheZuordnung): List<Rss.Eintrag> =
    if (id == null) liste else liste.filter { id in z.je[it.id].orEmpty() }

// Zahl der Schlagzeilen je Thema aus den geladenen Nachrichten (Zeile "Nachrichten" in den Trends); null, solange nichts da ist
@Composable
internal fun rememberNewsBranchenZahlen(state: AppState): Map<String, Int>? {
    val stand by state.news.stand.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { if (stand.eintraege.isEmpty()) runCatching { state.newsLaden() } }
    var zahlen by remember { mutableStateOf<Map<String, Int>?>(null) }
    // Neu gerechnet wird nur bei neuen Meldungen (Anzahl oder neuester Zeitstempel), nicht bei jedem Abruf mit gleichem Inhalt
    val stand0 = remember(stand.eintraege) { NewsBranchenListe.standSchluessel(stand.eintraege) }
    LaunchedEffect(stand0) {
        if (stand.eintraege.isEmpty()) return@LaunchedEffect
        zahlen = withContext(Dispatchers.Default) { zaehlenMitPausen(stand.eintraege) }
    }
    return zahlen
}

// Zaehlung mit Pausen zwischen den Meldungen (Zuordnung ist rechenintensiv, die Oberflaeche soll fluessig bleiben)
private suspend fun zaehlenMitPausen(liste: List<Rss.Eintrag>): Map<String, Int> {
    // Je Nachrichtenstand einmal: ohne neue Meldung kommt das Ergebnis aus dem Speicher
    val schluessel = NewsBranchenListe.standSchluessel(liste)
    NewsBranchenListe.gemerkteZaehlung(schluessel)?.let { return it }
    val paare = ArrayList<Pair<Rss.Eintrag, Set<String>>>()
    for ((i, e) in NewsBranchenListe.zuZaehlen(liste).withIndex()) { paare += e to NewsBranchenListe.themen(e); if (i % 20 == 0) yield() }
    return NewsBranchenListe.zaehlenAus(paare).also { NewsBranchenListe.zaehlungMerken(schluessel, it) }
}

// Pille der Pillenzeile: "Branche", nach der Wahl der Name des Themas. Ein Tipp oeffnet das Auswahlblatt.
@Composable
internal fun NewsBranchenPille(wahl: String?, eintraege: List<Rss.Eintrag>, onWahl: (String?) -> Unit, rollen: androidx.compose.foundation.ScrollState? = null) {
    var offen by rememberBlattOffen("NewsBranchenUi:offen#1")
    val de = deutsch()
    // Die gewaehlte Pille rollt ganz in den sichtbaren Teil der Pillenzeile, auch beim Oeffnen mit gewaehltem Thema. Nur die eigene
    // Zeile rollt (nicht bringIntoView: das wuerde auch den Pager der Reiter verschieben).
    var links by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    val rand = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.roundToPx() }
    LaunchedEffect(wahl, links) { if (wahl != null && links >= 0 && rollen != null) rollen.scrollTo((links - rand).coerceAtLeast(0)) }
    Box(Modifier.onGloballyPositioned { links = it.positionInParent().x.toInt() }) {
        Chip(wahl?.let { brancheName(it, de) } ?: NewsBranchenTexte.t(de, "bn.pille"), active = wahl != null) { offen = true }
    }
    if (offen) NewsBranchenBlatt(wahl, eintraege, onWahl) { offen = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewsBranchenBlatt(wahl: String?, eintraege: List<Rss.Eintrag>, onWahl: (String?) -> Unit, onDismiss: () -> Unit) {
    var zahlen by remember { mutableStateOf<Map<String, Int>?>(null) }
    val stand1 = remember(eintraege) { NewsBranchenListe.standSchluessel(eintraege) }
    LaunchedEffect(stand1) { zahlen = withContext(Dispatchers.Default) { zaehlenMitPausen(eintraege) } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = blattZustandHier(),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) {
        NewsBranchenInhalt(wahl, zahlen, onWahl, onDismiss)
    }
}

// Inhalt des Auswahlblatts (auch fuer die Bildtests): alle Branchen und Themen nach Namen, rechts die Zahl der Schlagzeilen
@Composable
internal fun NewsBranchenInhalt(wahl: String?, zahlen: Map<String, Int>?, onWahl: (String?) -> Unit, onDismiss: () -> Unit) {
    val de = deutsch()
    val namen = remember(de) { NewsBranchen.THEMEN.map { it.id to brancheName(it.id, de) }.sortedBy { sortSchluessel(it.second) } }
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
