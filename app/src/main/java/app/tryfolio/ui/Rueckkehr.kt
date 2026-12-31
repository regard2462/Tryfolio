package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

// [0.86 Rueckkehr] The last open card (sheet) comes back when the app is reopened from the background.
//
// 1. If the Activity only survives a recreation (process ended by the system, configuration change), Android restores the
//    saved state. The page stack (Seitenstapel.kt) already does that, the cards did not: their
//    "offen" (open) flag was in remember. rememberSheetOpen keeps it in rememberSaveable.
// 2. If the saved state is missing (process ended, app opened from the recent apps overview), there is a small
//    marker on disk: pages of the stack and keys of the open cards. It applies only when opening from the recent
//    apps overview (FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) and only up to 30 minutes after leaving. A start from the
//    launcher icon, after a longer absence or from a widget begins normally.
// 3. With app lock the card comes only after unlocking.
object RueckkehrMemo {
    // This long after leaving the app the card still comes back
    const val FRIST_MS = 30L * 60_000L

    // Time of the last state, pages of the stack (bottom first) and keys of the open cards
    class Stand(val zeit: Long, val routen: List<String>, val karten: Set<String>) {
        fun emptyOne(): Boolean = routen.isEmpty() && karten.isEmpty()
    }

    // Pure decision: is the remembered state restored?
    // hatGespeichertenZustand: Android has restored the state of the Activity itself, then the marker is unnecessary.
    // ausWidget: start through a widget or a jump that have their own target.
    fun restoreState(stand: Stand?, jetzt: Long, ausUebersicht: Boolean, hatGespeichertenZustand: Boolean, ausWidget: Boolean = false): Boolean {
        if (stand == null || stand.emptyOne()) return false
        if (hatGespeichertenZustand || ausWidget || !ausUebersicht) return false
        val alter = jetzt - stand.zeit
        return alter in 0..FRIST_MS
    }

    fun encodeText(s: Stand): String = buildString {
        append(s.zeit).append('\n')
        append(s.routen.joinToString("\t")).append('\n')
        append(s.karten.joinToString("\t"))
    }

    fun decodeText(text: String?): Stand? {
        if (text.isNullOrBlank()) return null
        val z = text.split('\n')
        val zeit = z.getOrNull(0)?.trim()?.toLongOrNull() ?: return null
        fun listOfItems(i: Int) = z.getOrNull(i).orEmpty().split('\t').filter { it.isNotBlank() }
        return Stand(zeit, listOfItems(1), listOfItems(2).toSet())
    }

    // Writes the marker (Android: SharedPreferences). On desktop and iOS there is none.
    var speicher: ((String) -> Unit)? = null

    // Cards still to be opened after the start, and pages the stack still has to build
    private var offeneKarten = LinkedHashSet<String>()
    private var wartendeKarten = LinkedHashSet<String>()
    var wartendeRouten: List<String> = emptyList()
        private set
    private var routen: List<String> = emptyList()
    private var zeit = 0L

    // false while the app is locked (AppNav sets it): cards come only after unlocking
    var frei by mutableStateOf(false)

    // At start: take over the state if the decision allows it
    fun loadFrom(stand: Stand?, jetzt: Long, ausUebersicht: Boolean, hatGespeichertenZustand: Boolean, ausWidget: Boolean = false) {
        wartendeKarten.clear()
        wartendeRouten = emptyList()
        if (!restoreState(stand, jetzt, ausUebersicht, hatGespeichertenZustand, ausWidget) || stand == null) return
        wartendeKarten.addAll(stand.karten)
        wartendeRouten = stand.routen
    }

    // Pick up the waiting pages once (the stack builds them)
    fun takePendingRoutes(): List<String> = wartendeRouten.also { wartendeRouten = emptyList() }

    // Is a card with this key still waiting? Then it should be opened now (once).
    fun takePendingCard(schluessel: String): Boolean = wartendeKarten.remove(schluessel)

    fun reportCardOpen(schluessel: String, offen: Boolean) {
        val geaendert = if (offen) offeneKarten.add(schluessel) else offeneKarten.remove(schluessel)
        if (geaendert) backUp(System.currentTimeMillis())
    }

    fun reportRoutes(neu: List<String>) {
        if (neu == routen) return
        routen = neu
        backUp(System.currentTimeMillis())
    }

    // Refresh the time when leaving the app, so that the deadline counts from leaving
    fun saveOnLeave(jetzt: Long) = backUp(jetzt)

    private fun backUp(jetzt: Long) {
        zeit = jetzt
        // Cards still waiting for their page stay in the marker, otherwise the state would be lost on the first composition
        speicher?.invoke(encodeText(Stand(zeit, routen.ifEmpty { wartendeRouten }, LinkedHashSet(offeneKarten).also { it.addAll(wartendeKarten) })))
    }

    // Only for tests
    internal fun resetState() {
        offeneKarten = LinkedHashSet(); wartendeKarten = LinkedHashSet(); wartendeRouten = emptyList(); routen = emptyList(); zeit = 0L
        speicher = null; frei = false
    }
}

// Marker "card open" instead of remember { mutableStateOf(false) }: survives recreation of the Activity and
// comes back after unlocking from the marker on disk. schluessel names the card, e.g. "BlasenKarte:rueckblick".
@Composable
fun rememberSheetOpen(schluessel: String): MutableState<Boolean> {
    val offen = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(schluessel) {
        snapshotFlow { RueckkehrMemo.frei }.first { it }
        if (RueckkehrMemo.takePendingCard(schluessel)) offen.value = true
    }
    LaunchedEffect(offen, schluessel) {
        snapshotFlow { offen.value }.collect { RueckkehrMemo.reportCardOpen(schluessel, it) }
    }
    return offen
}
