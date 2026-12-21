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

// Export of a stock (engine/ExportBericht.kt). On iOS there is the PDF; an image of the page is not drawn here, the
// menu then does not show the entry. Counterparts: app/src/android/java and desktop/src/main/kotlin under the same name.

val exportBildMoeglich: Boolean = false

@Suppress("UNUSED_PARAMETER")
fun seiteAlsPng(seite: ExportSeite, breitePx: Int): ByteArray? = null

// Store a file named dateiname in the app's temporary folder and show the share menu (there also „In Dateien sichern“). inhalt
// is read only on tapping; fertig receives whether the file was written and the menu shown.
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
