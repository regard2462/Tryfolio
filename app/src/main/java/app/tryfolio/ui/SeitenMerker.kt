package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// State of the cards of a security page that survives scrolling out (0.68). The page is a LazyColumn:
// if a card leaves the screen, Compose discards its remember state. Without the cache it starts empty when scrolling
// back, reloads and then jumps to its full height. The page keeps one cache per security.
@Stable
internal class SeitenMerker {
    private val zustaende = HashMap<String, MutableState<*>>()

    @Suppress("UNCHECKED_CAST")
    fun <T> zustand(schluessel: String, start: () -> T): MutableState<T> =
        zustaende.getOrPut(schluessel) { mutableStateOf(start()) } as MutableState<T>

    // Loading state of a card (Boolean, "geladen" (loaded) if true). If the state does not exist because the card is not composed,
    // it counts as done. Reads the state along (observable in snapshotFlow and in composition).
    fun isLoadedOrMissing(schluessel: String): Boolean = (zustaende[schluessel]?.value as? Boolean) ?: true

    // Scope of the whole page: fetches in it continue when the loading card scrolls off screen
    var bereich: CoroutineScope? = null
    private val laeufe = HashMap<String, Job>()

    // Starts a fetch once per key in the scope of the page. A running or finished fetch does not start again,
    // a cancelled one does.
    fun startOnce(schluessel: String, block: suspend () -> Unit) {
        val b = bereich ?: return
        val alt = laeufe[schluessel]
        if (alt != null && (alt.isActive || (alt.isCompleted && !alt.isCancelled))) return
        laeufe[schluessel] = b.launch { block() }
    }

    private val ergebnisse = HashMap<String, Pair<List<Any?>, Any?>>()

    // Computed result that survives scrolling out: it is only recomputed when the inputs change
    // (like remember(eingaben), but without the loss when an entry of the LazyColumn is discarded).
    @Suppress("UNCHECKED_CAST")
    fun <T> computed(schluessel: String, eingaben: List<Any?>, rechne: () -> T): T {
        val alt = ergebnisse[schluessel]
        if (alt != null && alt.first == eingaben) return alt.second as T
        val neu = rechne()
        ergebnisse[schluessel] = eingaben to neu
        return neu
    }
}

// State from the page's cache; without a cache it behaves like remember(schluessel), only while the card is on screen.
@Composable
internal fun <T> remembered(merker: SeitenMerker?, schluessel: String, start: () -> T): MutableState<T> =
    remember(merker, schluessel) { merker?.zustand(schluessel, start) ?: mutableStateOf(start()) }

// Key that only accepts the same instance: for large lists as input of SeitenMerker.gerechnet, so that not
// every check compares all elements.
internal class Ident(private val objekt: Any?) {
    override fun equals(other: Any?): Boolean = other is Ident && other.objekt === objekt
    // Comparison is only with equals (list of inputs); a fixed value keeps the contract and runs on every platform.
    override fun hashCode(): Int = 0
}
