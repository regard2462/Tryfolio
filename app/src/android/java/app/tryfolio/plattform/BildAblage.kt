package app.tryfolio.plattform

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import app.tryfolio.engine.BildAblage
import app.tryfolio.engine.BildVorschauLogik
import app.tryfolio.engine.BildWeiter
import java.io.File

// Ablage fuer die Bildvorschau (ui/BildVorschau.kt): speichern ueber den Dateidialog des Systems, weiter teilt dieselbe Datei ueber
// den Teilen-Dialog von Android. Geteilt wird eine Kopie der gespeicherten Bytes im Unterordner "geteilt" des Caches ueber den
// FileProvider der App (Authority applicationId + ".bilder") mit Leserecht; alte Kopien werden vorher geloescht. Es gibt kein
// Berechtigungsfenster. fertig bekommt Dateiname und Ort, bei Misserfolg ort null; ein Abbruch im Dateidialog meldet nichts.
@Composable
fun rememberBildAblage(bytes: () -> ByteArray?, mime: String, fertig: (dateiname: String, ort: String?) -> Unit): BildAblage {
    val context = LocalContext.current
    val daten by rememberUpdatedState(bytes)
    val ende by rememberUpdatedState(fertig)
    var gespeichert by remember { mutableStateOf<ByteArray?>(null) }
    var name by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val b = daten()
        val ok = b != null && runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(b); it.flush() } != null
        }.getOrDefault(false)
        if (ok) {
            gespeichert = b
            val id = runCatching { if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else null }.getOrNull()
            ende(name, BildVorschauLogik.ortAusDokumentId(id))
        } else ende(name, null)
    }
    // Bytes ueber den Teilen-Dialog von Android senden (Kopie im Cache-Ordner "geteilt", Leserecht ueber den FileProvider)
    fun senden(b: ByteArray, dateiname: String) {
        runCatching {
            val ordner = File(context.cacheDir, "geteilt")
            ordner.listFiles()?.forEach { it.delete() }
            ordner.mkdirs()
            val datei = File(ordner, dateiname.replace(Regex("[\\/:*?\"<>|]"), "_").ifBlank { "export" })
            datei.writeBytes(b)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".bilder", datei)
            val senden = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(dateiname, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val wahl = Intent.createChooser(senden, null)
            if (context !is Activity) wahl.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(wahl)
        }
    }
    return remember(context, mime) {
        BildAblage(
            speichern = { n ->
                // Kopien des letzten Exports verfallen mit dem naechsten
                runCatching { File(context.cacheDir, "geteilt").listFiles()?.forEach { it.delete() } }
                name = n
                launcher.launch(n)
            },
            weiter = {
                val b = gespeichert
                if (b != null) runCatching {
                    val ordner = File(context.cacheDir, "geteilt")
                    ordner.listFiles()?.forEach { it.delete() }
                    ordner.mkdirs()
                    val datei = File(ordner, name.replace(Regex("[\\/:*?\"<>|]"), "_").ifBlank { "export" })
                    datei.writeBytes(b)
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".bilder", datei)
                    val senden = Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(name, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val wahl = Intent.createChooser(senden, null)
                    if (context !is Activity) wahl.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(wahl)
                }
            },
            art = BildWeiter.TEILEN,
            teilen = { n -> daten()?.let { senden(it, n) } },
        )
    }
}
