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

// Ordner fuer den Abgleich zwischen Geraeten (0.88). Der Verweis ist die Adresse des Dokumentbaums, den die Person gewaehlt hat
// (Storage Access Framework mit dauerhafter Berechtigung). Gegenstueck auf dem Desktop (Verzeichnis) und iOS unter demselben Namen.
object AbgleichPlattform {
    val verfuegbar: Boolean = true

    fun oeffnen(verweis: String): AbgleichOrdner? = runCatching { DokumentOrdner(Plattform.kontext, Uri.parse(verweis)) }.getOrNull()
}

// Ordner waehlen: fertig bekommt den Verweis und eine Anzeige; ein Abbruch meldet nichts.
@Composable
fun rememberAbgleichOrdnerWahl(fertig: (verweis: String, anzeige: String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Dauerhaft lesen und schreiben, auch nach einem Neustart der App
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        val anzeige = runCatching { Uri.decode(DocumentsContract.getTreeDocumentId(uri)).replace(Regex("^primary:"), "") }.getOrDefault(uri.toString())
        ende(uri.toString(), anzeige.ifBlank { "/" })
    }
    return { launcher.launch(null) }
}

// Der Ordner ueber DocumentsContract, ohne weitere Bibliothek. Geschrieben wird erst in eine Datei mit der Endung .neu und dann
// umbenannt, damit ein anderes Geraet nie eine halbe Datei liest (der Abgleich liest nur Namen mit der Endung .tfsync).
private class DokumentOrdner(private val context: Context, private val baum: Uri) : AbgleichOrdner {
    private val aufl = context.contentResolver
    private val wurzelId: String = DocumentsContract.getTreeDocumentId(baum)
    private val wurzel: Uri = DocumentsContract.buildDocumentUriUsingTree(baum, wurzelId)

    private class Eintrag(val id: String, val name: String, val geaendert: Long, val ordner: Boolean)

    private fun eintraege(): List<Eintrag> {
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

    override fun dateien(): List<AbgleichOrdner.Datei> = eintraege().filter { !it.ordner }.map { AbgleichOrdner.Datei(it.name, it.geaendert) }

    override fun lesen(name: String): ByteArray? {
        val e = eintraege().firstOrNull { !it.ordner && it.name == name } ?: return null
        return aufl.openInputStream(uri(e))?.use { it.readBytes() } ?: throw IOException("read failed")
    }

    override fun schreiben(name: String, bytes: ByteArray) {
        val neuName = "$name.neu"
        val altName = "$name.alt"
        val alle = eintraege()
        // Reste eines abgebrochenen Schreibens entfernen (die Sicherung .alt nur, wenn die eigene Datei wieder da ist)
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
        // Die neue Datei ist fertig. Die bisherige wird erst zur Seite gelegt (.alt) und erst geloescht, wenn die neue unter dem
        // Namen steht; scheitert das, kommt die bisherige zurueck. Die eigene Datei geht so nie verloren.
        val bisher = alle.firstOrNull { it.name == name && !it.ordner }
        var beiseite: Uri? = null
        if (bisher != null) {
            beiseite = runCatching { DocumentsContract.renameDocument(aufl, uri(bisher), altName) }.getOrNull()
            if (beiseite == null) {
                // Der Anbieter kann nicht umbenennen: die bisherige Datei an Ort und Stelle ueberschreiben, die neue liegt noch als Sicherung bereit
                (aufl.openOutputStream(uri(bisher), "wt") ?: throw IOException("write failed")).use { it.write(bytes); it.flush() }
                runCatching { DocumentsContract.deleteDocument(aufl, temp) }
                return
            }
        }
        val umbenannt = runCatching { DocumentsContract.renameDocument(aufl, temp, name) }.getOrNull()
        if (umbenannt == null) {
            // Der Anbieter kann nicht umbenennen: direkt unter dem Namen anlegen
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
                // Nichts erreicht: die bisherige Datei zurueck, die neue (.neu) bleibt fuer den naechsten Lauf liegen
                if (beiseite != null) runCatching { DocumentsContract.renameDocument(aufl, beiseite, name) }
                throw IOException("create failed")
            }
            runCatching { DocumentsContract.deleteDocument(aufl, temp) }
        }
        beiseite?.let { runCatching { DocumentsContract.deleteDocument(aufl, it) } }
    }
}
