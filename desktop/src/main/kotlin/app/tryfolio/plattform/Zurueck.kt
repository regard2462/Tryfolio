package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

// Back on the desktop: the Escape key and the mouse's back button (Main.kt). As on Android, the
// most recently registered enabled receiver gets it first.
object ZurueckVerteiler {
    internal class Empfaenger(var enabled: Boolean, val aktion: () -> Unit)

    private val liste = mutableListOf<Empfaenger>()

    internal fun anmelden(e: Empfaenger) { liste += e }
    internal fun abmelden(e: Empfaenger) { liste -= e }

    // true if someone has taken the back action.
    fun zurueck(): Boolean {
        val e = liste.lastOrNull { it.enabled } ?: return false
        e.aktion()
        return true
    }
}

@Composable
private fun Anmeldung(enabled: Boolean, aktion: () -> Unit) {
    val a by rememberUpdatedState(aktion)
    val e = remember { ZurueckVerteiler.Empfaenger(enabled) { a() } }
    SideEffect { e.enabled = enabled }
    DisposableEffect(e) {
        ZurueckVerteiler.anmelden(e)
        onDispose { ZurueckVerteiler.abmelden(e) }
    }
}

// Back with preview; without a gesture there is no progress, the page leaves as with the arrow.
@Composable
fun ZurueckGeste(enabled: Boolean, onBack: suspend (Flow<Float>) -> Unit) {
    val scope = rememberCoroutineScope()
    val back by rememberUpdatedState(onBack)
    Anmeldung(enabled) { scope.launch { back(emptyFlow()) } }
}

// Back without preview.
@Composable
fun ZurueckTaste(enabled: Boolean = true, onBack: () -> Unit) {
    Anmeldung(enabled, onBack)
}

// Triggers back like the Escape key, for an arrow on pages without an own way back (profile).
@Composable
fun rememberZurueckAusloesen(): () -> Unit = remember<() -> Unit> { { ZurueckVerteiler.zurueck() } }
