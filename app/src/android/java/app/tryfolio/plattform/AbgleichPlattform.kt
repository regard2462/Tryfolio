package app.tryfolio.plattform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import app.tryfolio.engine.AbgleichOrdner
import java.io.IOException

// Folder for the sync between devices (0.88). The reference is the address of the document tree the user has chosen
// (Storage Access Framework with persistent permission). Counterparts on the desktop (directory) and iOS under the same name.
object AbgleichPlattform {
    val verfuegbar: Boolean = true

    fun openResource(verweis: String): AbgleichOrdner? = runCatching { DokumentOrdner(Plattform.kontext, Uri.parse(verweis)) }.getOrNull()
}

// Choose folder: fertig receives the reference and a label; a cancel reports nothing.
@Composable
fun rememberSyncFolderPicker(fertig: (verweis: String, anzeige: String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Read and write persistently, also after a restart of the app
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val anzeige = runCatching { Uri.decode(DocumentsContract.getTreeDocumentId(uri)).replace(Regex("^primary:"), "") }.getOrDefault(uri.toString())
        ende(uri.toString(), anzeige.ifBlank { "/" })
    }
    return { launcher.launch(null) }
}

// The folder via DocumentsContract, without another library. Writing goes first into a file with the extension .neu and then it is
// renamed, so that another device never reads half a file (the sync only reads names with the extension .tfsync).
private class DokumentOrdner(private val context: Context, private val baum: Uri) : AbgleichOrdner {
    private val aufl = context.contentResolver
    private val wurzelId: String = DocumentsContract.getTreeDocumentId(baum)
    private val wurzel: Uri = DocumentsContract.buildDocumentUriUsingTree(baum, wurzelId)

    private class Eintrag(val id: String, val name: String, val geaendert: Long, val ordner: Boolean)

    private fun listEntries(): List<Eintrag> {
        val kinder = DocumentsContract.buildChildDocumentsUriUsingTree(baum, wurzelId)
        val spalten = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val c = aufl.query(kinder, spalten, null, null, null) ?: throw IOException("folder not readable")
        val aus = ArrayList<Eintrag>()
        c.use {
            while (it.moveToNext()) {
                aus += Eintrag(it.getString(0), it.getString(1).orEmpty(), if (it.isNull(2)) 0L else it.getLong(2), it.getString(3) == DocumentsContract.Document.MIME_TYPE_DIR)
            }
        }
        return aus
    }

    private fun uri(e: Eintrag): Uri = DocumentsContract.buildDocumentUriUsingTree(baum, e.id)

    override fun listedFiles(): List<AbgleichOrdner.Datei> = listEntries().filter { !it.ordner }.map { AbgleichOrdner.Datei(it.name, it.geaendert) }

    override fun readFrom(name: String): ByteArray? {
        val e = listEntries().firstOrNull { !it.ordner && it.name == name } ?: return null
        return aufl.openInputStream(uri(e))?.use { it.readBytes() } ?: throw IOException("read failed")
    }

    override fun writeOut(name: String, bytes: ByteArray) {
        val neuName = "$name.neu"
        val altName = "$name.alt"
        val alle = listEntries()
        // Remove leftovers of an aborted write (the backup .alt only if the own file is back)
        alle.filter { it.name == neuName }.forEach { runCatching { DocumentsContract.deleteDocument(aufl, uri(it)) } }
        if (alle.any { it.name == name && !it.ordner }) alle.filter { it.name == altName }.forEach { runCatching { DocumentsContract.deleteDocument(aufl, uri(it)) } }
        else alle.firstOrNull { it.name == altName }?.let { runCatching { DocumentsContract.renameDocument(aufl, uri(it), name) } }
        val temp = DocumentsContract.createDocument(aufl, wurzel, "application/octet-stream", neuName) ?: throw IOException("create failed")
        try {
            (aufl.openOutputStream(temp, "wt") ?: throw IOException("write failed")).use { it.write(bytes); it.flush() }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(aufl, temp) }
            throw e
        }
        // The new file is finished. The previous one is first set aside (.alt) and only deleted once the new one is under the
        // name; if that fails, the previous one comes back. This way the own file is never lost.
        val bisher = alle.firstOrNull { it.name == name && !it.ordner }
        var beiseite: Uri? = null
        if (bisher != null) {
            beiseite = runCatching { DocumentsContract.renameDocument(aufl, uri(bisher), altName) }.getOrNull()
            if (beiseite == null) {
                // The provider cannot rename: overwrite the previous file in place, the new one is still available as a backup
                (aufl.openOutputStream(uri(bisher), "wt") ?: throw IOException("write failed")).use { it.write(bytes); it.flush() }
                runCatching { DocumentsContract.deleteDocument(aufl, temp) }
                return
            }
        }
        val umbenannt = runCatching { DocumentsContract.renameDocument(aufl, temp, name) }.getOrNull()
        if (umbenannt == null) {
            // The provider cannot rename: create directly under the name
            val direkt = runCatching {
                DocumentsContract.createDocument(aufl, wurzel, "application/octet-stream", name)?.also { d ->
                    try {
                        (aufl.openOutputStream(d, "wt") ?: throw IOException("write failed")).use { it.write(bytes); it.flush() }
                    } catch (e: Exception) {
                        runCatching { DocumentsContract.deleteDocument(aufl, d) }
                        throw e
                    }
                }
            }.getOrNull()
            if (direkt == null) {
                // Nothing achieved: restore the previous file, the new one (.neu) stays for the next run
                if (beiseite != null) runCatching { DocumentsContract.renameDocument(aufl, beiseite, name) }
                throw IOException("create failed")
            }
            runCatching { DocumentsContract.deleteDocument(aufl, temp) }
        }
        beiseite?.let { runCatching { DocumentsContract.deleteDocument(aufl, it) } }
    }
}
