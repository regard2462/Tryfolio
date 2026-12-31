package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import app.tryfolio.engine.AbgleichOrdner

// Sync through a folder (0.88): not yet available on iOS, because there is no encryption here (see Krypto) and
// no access to a freely chosen folder. The UI hides the row when verfuegbar is false.
object AbgleichPlattform {
    val verfuegbar: Boolean = false

    fun openResource(verweis: String): AbgleichOrdner? = null
}

@Composable
fun rememberSyncFolderPicker(fertig: (verweis: String, anzeige: String) -> Unit): () -> Unit = {}
