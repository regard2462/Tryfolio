package app.tryfolio.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

// Zustand eines Blatts, das sich beim Oeffnen einer Seite schliesst und danach neu aufgebaut wird (Wiederkehr):
// Sortierung, aufgeklappte Zeilen und Scrollstand. Ein Blatt hat einen Namen; wird es geschlossen (Wischen, Zurueck), zaehlt
// vergessen(name) die Generation hoch, und der alte Stand gilt nicht mehr. Der Stand liegt nur im Speicher.
internal object BlattMerker {
    private class Eintrag(val generation: Int, val wert: Any?)

    private val werte = HashMap<String, Eintrag>()
    private val generationen = HashMap<String, Int>()

    fun generation(blatt: String): Int = generationen[blatt] ?: 0

    fun vergessen(blatt: String) { generationen[blatt] = generation(blatt) + 1 }

    fun setze(blatt: String, schluessel: String, generation: Int, wert: Any?) { werte["$blatt/$schluessel"] = Eintrag(generation, wert) }

    // Der gemerkte Wert, solange das Blatt nicht geschlossen wurde; sonst null
    fun hole(blatt: String, schluessel: String): Any? =
        werte["$blatt/$schluessel"]?.takeIf { it.generation == generation(blatt) }?.wert
}

// Wie remember, aber der Wert bleibt gemerkt, wenn das Blatt zwischendurch neu aufgebaut wird.
@Composable
internal fun <T : Any> rememberMerk(blatt: String, schluessel: String, anfang: T): MutableState<T> {
    val gen = remember { BlattMerker.generation(blatt) }
    @Suppress("UNCHECKED_CAST")
    val s = remember { mutableStateOf((BlattMerker.hole(blatt, schluessel) as? T) ?: anfang) }
    LaunchedEffect(s) { snapshotFlow { s.value }.collect { BlattMerker.setze(blatt, schluessel, gen, it) } }
    return s
}

// Liste mit gemerktem Scrollstand. bereit: erst wenn die Eintraege da sind, kann die gemerkte Stelle angesprungen werden.
@Composable
internal fun rememberMerkListe(blatt: String, schluessel: String, bereit: Boolean = true): LazyListState {
    val gen = remember { BlattMerker.generation(blatt) }
    val gemerkt = remember { BlattMerker.hole(blatt, schluessel) as? IntArray }
    val state = rememberLazyListState(gemerkt?.getOrNull(0) ?: 0, gemerkt?.getOrNull(1) ?: 0)
    var erledigt by remember { mutableStateOf(gemerkt == null || bereit) }
    LaunchedEffect(bereit) {
        if (!erledigt && bereit) {
            runCatching { state.scrollToItem(gemerkt?.getOrNull(0) ?: 0, gemerkt?.getOrNull(1) ?: 0) }
            erledigt = true
        }
    }
    LaunchedEffect(state, erledigt) {
        if (!erledigt) return@LaunchedEffect
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (i, o) -> BlattMerker.setze(blatt, schluessel, gen, intArrayOf(i, o)) }
    }
    return state
}

// Wie rememberLazyListState fuer ein Blatt mit verticalScroll.
@Composable
internal fun rememberMerkScroll(blatt: String, schluessel: String): ScrollState {
    val gen = remember { BlattMerker.generation(blatt) }
    val state = remember { ScrollState((BlattMerker.hole(blatt, schluessel) as? Int) ?: 0) }
    LaunchedEffect(state) { snapshotFlow { state.value }.collect { BlattMerker.setze(blatt, schluessel, gen, it) } }
    DisposableEffect(state) { onDispose { BlattMerker.setze(blatt, schluessel, gen, state.value) } }
    return state
}
