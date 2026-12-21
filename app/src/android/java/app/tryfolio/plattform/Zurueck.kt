package app.tryfolio.plattform

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Back gesture with preview; onBack receives the progress of the gesture (0 to 1). The collect on the
// progress is at the caller (AppNav); lint does not see it because of the pass-through.
@Suppress("NoCollectCallFound")
@Composable
fun ZurueckGeste(enabled: Boolean, onBack: suspend (Flow<Float>) -> Unit) {
    PredictiveBackHandler(enabled = enabled) { fortschritt -> onBack(fortschritt.map { it.progress }) }
}

// Back without preview (button or gesture).
@Composable
fun ZurueckTaste(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

// Triggers back like the system button, for an arrow on pages without their own way back (profile).
@Composable
fun rememberZurueckAusloesen(): () -> Unit {
    val besitzer = LocalOnBackPressedDispatcherOwner.current
    return remember(besitzer) { { besitzer?.onBackPressedDispatcher?.onBackPressed() } }
}
