package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.engine.BildAblage
import app.tryfolio.engine.BildWeiter
import app.tryfolio.ios.Dateien
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController

// Storage for the image preview (ui/BildVorschau.kt). iOS puts the file in the app's temporary folder; sharing shows the
// system's share menu (there also "In Dateien sichern", save to Files). Images are currently not generated on iOS (exportBildMoeglich).
@Composable
fun rememberImageStorage(bytes: () -> ByteArray?, mime: String, fertig: (dateiname: String, ort: String?) -> Unit): BildAblage {
    val daten by rememberUpdatedState(bytes)
    val ende by rememberUpdatedState(fertig)
    val letzter = remember { arrayOfNulls<String>(1) }
    return remember {
        BildAblage(
            speichern = { name ->
                var sauber = name
                for (z in listOf("\\", "/", ":", "*", "?", "\"", "<", ">", "|")) sauber = sauber.replace(z, "_")
                sauber = sauber.ifBlank { "export" }
                val pfad = NSTemporaryDirectory().trimEnd('/') + "/" + sauber
                val b = daten()
                if (b != null && Dateien.writeOut(pfad, b)) { letzter[0] = pfad; ende(sauber, "") } else ende(sauber, null)
            },
            weiter = {
                val pfad = letzter[0]
                val vc = topViewController()
                if (pfad != null && vc != null) {
                    val menue = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(pfad)), applicationActivities = null)
                    menue.popoverPresentationController?.sourceView = vc.view
                    vc.presentViewController(menue, animated = true, completion = null)
                }
            },
            art = BildWeiter.TEILEN,
        )
    }
}
