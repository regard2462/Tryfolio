package app.tryfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.engine.Fehlerbericht
import app.tryfolio.engine.Fehlerprotokoll
import app.tryfolio.engine.Uhr
import app.tryfolio.i18n.FehlerberichtTexte as T
import app.tryfolio.i18n.S
import app.tryfolio.plattform.Plattform
import app.tryfolio.plattform.rememberBerichtTeilen
import app.tryfolio.plattform.rememberSpeichern
import app.tryfolio.ui.umbruch.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val FEHLERBERICHT = "fehlerbericht"

// Fehlerbericht (Profil, Über, ganz unten, und ueber die Suche der Einstellungen): der ganze Berichtstext zum Durchsehen, darunter
// Teilen (Android) oder Speichern (Desktop und iOS), Kopieren und Protokoll leeren. Der Bericht entsteht beim Oeffnen auf dem
// Geraet, nichts wird gesendet. bericht: nur fuer Bildtests, ein fester Text statt des echten Berichts.
@Composable
fun FehlerberichtScreen(state: AppState, onBack: () -> Unit, bericht: String? = null) {
    val dismiss = rememberSwipeDownDismiss(onBack)
    val einstellungen by state.settingsFlow.collectAsStateWithLifecycle()
    val dichte = LocalDensity.current
    val zwischenablage = LocalClipboardManager.current
    var stand by remember { mutableIntStateOf(0) }
    val liste = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val anzeige = "${maxWidth.value.toInt()} x ${maxHeight.value.toInt()} dp, density ${(dichte.density * 100).toInt() / 100.0}, font scale ${(dichte.fontScale * 100).toInt() / 100.0}"
        val jetzt = remember { Uhr.jetzt() }
        val text by produceState(bericht ?: "", einstellungen, anzeige, stand) {
            if (bericht != null) return@produceState
            val namen = state.store.depotVerzeichnis.value.eintraege.map { it.name }
            value = withContext(Dispatchers.Default) { Fehlerbericht.aktuell(einstellungen, anzeige, namen, jetzt) }
        }
        val name = remember(jetzt) { Fehlerbericht.dateiname(jetzt) }
        val zeilen = remember(text) { text.lines().dropLastWhile { it.isEmpty() } }
        val gespeichert: (Boolean) -> Unit = { ok -> state.showToast(if (ok) T.t("gespeichert") else S.exportFailed) }
        val weitergeben = rememberBerichtTeilen(gespeichert)
        // iOS ohne eigenen Dialog: Speichern ueber den Dateidialog der Plattform
        val speichern = rememberSpeichern(inhalt = { text }, mime = "text/plain") { _, ok -> gespeichert(ok) }
        val teilenBeschriftung = if (weitergeben != null && !Plattform.desktop) T.t("teilen") else T.t("speichern")
        LazyColumn(Modifier.fillMaxSize().sheetDismiss(dismiss) { !liste.canScrollBackward }, state = liste) {
            item(key = "kopf", contentType = "kopf") { ScreenHeader(T.t("titel"), null, onBack) }
            item(key = "hinweis", contentType = "hinweis") {
                Text(
                    T.t("hinweis"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(zeilen.size, key = { "z$it" }, contentType = { "zeile" }) { i ->
                val z = zeilen[i]
                // Die erste Zeile und jede Zeile nach einer Leerzeile ist eine Ueberschrift
                val kopfzeile = i == 0 || (zeilen[i - 1].isEmpty() && !z.contains(": "))
                if (z.isEmpty()) Spacer(Modifier.height(12.dp))
                else Text(
                    umbruchbar(z),
                    style = if (kopfzeile) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall,
                    color = if (kopfzeile) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 1.dp),
                )
            }
            item(key = "aktionen", contentType = "aktionen") {
                Spacer(Modifier.height(16.dp))
                ActionLineWide(teilenBeschriftung) { if (weitergeben != null) weitergeben(name, text) else speichern(name) }
                ActionLineWide(T.t("kopieren")) { zwischenablage.setText(AnnotatedString(text)); state.showToast(T.t("kopiert")) }
                ActionLineWide(T.t("leeren"), danger = true) { Fehlerprotokoll.leeren(); stand++; state.showToast(T.t("geleert")) }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

// Zeilen des Berichts duerfen nur an Punkten und Klammern umbrechen (Aufrufketten haben keine Leerzeichen): unsichtbare
// Umbruchstellen, die der kopierte Text nicht enthaelt
private val UMBRUCHSTELLE = 8203.toChar().toString()

private fun umbruchbar(z: String): String = z.replace(".", "." + UMBRUCHSTELLE).replace("(", UMBRUCHSTELLE + "(").replace("/", "/" + UMBRUCHSTELLE)

// Die letzte Zeile ganz unten auf Über: kleine, dezente Textzeile wie die Versionszeile, ohne Symbol und ohne eigenen Abschnitt.
// Tippflaeche mindestens 48 dp hoch.
@Composable
fun FehlerberichtZeile(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(onClick = onClick).padding(horizontal = 20.dp), contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
        Text(T.t("titel"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
