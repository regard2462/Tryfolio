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

// Storage for the image preview (ui/BildVorschau.kt): speichern saves via the system file dialog, weiter shares the same file via
// the Android share dialog. A copy of the saved bytes in the subfolder "geteilt" of the cache is shared through the
// app's FileProvider (authority applicationId + ".bilder") with read permission; old copies are deleted first. There is no
// permission window. fertig receives file name and location, on failure location null; a cancel in the file dialog reports nothing.
@Composable
fun rememberImageStorage(bytes: () -> ByteArray?, mime: String, fertig: (dateiname: String, ort: String?) -> Unit): BildAblage {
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
            ende(name, BildVorschauLogik.locationFromDocumentId(id))
        } else ende(name, null)
    }
    // Send bytes via the Android share dialog (copy in the cache folder "geteilt", read permission via the FileProvider)
    fun sendOut(b: ByteArray, dateiname: String) {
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
                // Copies of the last export expire with the next one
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
            teilen = { n -> daten()?.let { sendOut(it, n) } },
        )
    }
}
