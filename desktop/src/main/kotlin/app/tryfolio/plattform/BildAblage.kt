package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.engine.BildAblage
import app.tryfolio.engine.BildWeiter
import app.tryfolio.i18n.ExportTexte
import java.awt.Desktop
import java.awt.FileDialog
import java.io.File

// Ablage fuer die Bildvorschau (ui/BildVorschau.kt): speichern ueber den Datei-Dialog des Systems, weiter zeigt die Datei im
// Ordner (statt Teilen). fertig bekommt Dateiname und vollen Pfad, bei Misserfolg ort null; ein Abbruch meldet nichts.
@Composable
fun rememberBildAblage(bytes: () -> ByteArray?, mime: String, fertig: (dateiname: String, ort: String?) -> Unit): BildAblage {
    val daten by rememberUpdatedState(bytes)
    val ende by rememberUpdatedState(fertig)
    val letzte = remember { arrayOfNulls<File>(1) }
    return remember {
        BildAblage(
            speichern = { name ->
                val dialog = FileDialog(hauptfenster, ExportTexte.t("symbol"), FileDialog.SAVE).apply { file = name }
                dialog.isVisible = true
                val datei = dialog.file?.let { File(dialog.directory, it) }
                if (datei != null) {
                    val b = daten()
                    val ok = b != null && runCatching { datei.writeBytes(b) }.isSuccess
                    if (ok) letzte[0] = datei
                    ende(datei.name, if (ok) datei.absolutePath else null)
                }
            },
            weiter = {
                val datei = letzte[0]
                if (datei != null) runCatching { imOrdnerZeigen(datei) }
            },
            art = BildWeiter.IM_ORDNER,
        )
    }
}

// Datei im Dateimanager markiert zeigen, sonst den Ordner oeffnen
private fun imOrdnerZeigen(datei: File) {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    when {
        os.contains("win") -> ProcessBuilder("explorer.exe", "/select,", datei.absolutePath).start()
        os.contains("mac") -> ProcessBuilder("open", "-R", datei.absolutePath).start()
        else -> if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(datei.parentFile)
    }
}
