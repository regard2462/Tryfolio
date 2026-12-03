package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.engine.ExportSeite
import app.tryfolio.ios.Dateien
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController

// Export einer Aktie (engine/ExportBericht.kt). Auf iOS gibt es das PDF; ein Bild der Seite wird hier nicht gezeichnet, das
// Menue zeigt den Eintrag dann nicht. Gegenstuecke: app/src/android/java und desktop/src/main/kotlin unter demselben Namen.

val exportBildMoeglich: Boolean = false

@Suppress("UNUSED_PARAMETER")
fun seiteAlsPng(seite: ExportSeite, breitePx: Int): ByteArray? = null

// Datei mit dateiname im Zwischenordner der App ablegen und das Teilen-Menue zeigen (dort auch „In Dateien sichern“). inhalt
// wird erst beim Antippen gelesen; fertig bekommt, ob die Datei geschrieben und das Menue gezeigt wurde.
@Composable
fun rememberSpeichernBytes(inhalt: () -> ByteArray?, mime: String, fertig: (ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val daten by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    return { name ->
        val bytes = daten()
        var sauber = name
        for (z in listOf("\\", "/", ":", "*", "?", "\"", "<", ">", "|")) sauber = sauber.replace(z, "_")
        val pfad = NSTemporaryDirectory().trimEnd('/') + "/" + sauber.ifBlank { "export" }
        if (bytes == null || !Dateien.schreiben(pfad, bytes)) ende(false)
        else {
            val vc = obersterBildschirm()
            if (vc == null) ende(false)
            else {
                val menue = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(pfad)), applicationActivities = null)
                menue.completionWithItemsHandler = { _, ok, _, _ -> if (!ok) ende(false) }
                menue.popoverPresentationController?.sourceView = vc.view
                vc.presentViewController(menue, animated = true, completion = null)
            }
        }
    }
}
