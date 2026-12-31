package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.engine.AbgleichOrdner
import app.tryfolio.engine.DateiOrdner
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager

// Folder for syncing between devices (0.88). The reference is the directory path.
// Counterpart on Android (document tree) and iOS (not yet available) under the same name.
object AbgleichPlattform {
    val verfuegbar: Boolean = true

    fun openResource(verweis: String): AbgleichOrdner? = File(verweis).takeIf { it.isDirectory }?.let { DateiOrdner(it) }
}

// Choose a directory: fertig receives the reference and a display string; a cancel reports nothing.
@Composable
fun rememberSyncFolderPicker(fertig: (verweis: String, anzeige: String) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        // The system look and feel instead of the Swing default; the app itself uses no Swing
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        val wahl = JFileChooser().apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = app.tryfolio.i18n.Abgleich0912Texte.t("ab.ordnerTitel")
            isAcceptAllFileFilterUsed = false
        }
        if (wahl.showOpenDialog(hauptfenster) == JFileChooser.APPROVE_OPTION) {
            wahl.selectedFile?.takeIf { it.isDirectory }?.let { ende(it.absolutePath, it.absolutePath) }
        }
    }
}
