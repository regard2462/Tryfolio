package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.engine.AbgleichOrdner
import app.tryfolio.engine.DateiOrdner
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager

// Ordner fuer den Abgleich zwischen Geraeten (0.88). Der Verweis ist der Pfad des Verzeichnisses.
// Gegenstueck auf Android (Dokumentbaum) und iOS (noch nicht verfuegbar) unter demselben Namen.
object AbgleichPlattform {
    val verfuegbar: Boolean = true

    fun oeffnen(verweis: String): AbgleichOrdner? = File(verweis).takeIf { it.isDirectory }?.let { DateiOrdner(it) }
}

// Verzeichnis waehlen: fertig bekommt den Verweis und eine Anzeige; ein Abbruch meldet nichts.
@Composable
fun rememberAbgleichOrdnerWahl(fertig: (verweis: String, anzeige: String) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        // Der Systemstil statt des Swing-Standards; die App selbst nutzt kein Swing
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
