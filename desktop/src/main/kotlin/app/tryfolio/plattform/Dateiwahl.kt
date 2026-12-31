package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.i18n.S
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.RandomAccessFile
import app.tryfolio.engine.ParquetQuelle

// The app's window to which the file dialogs are attached (Main.kt sets it).
var hauptfenster: Frame? = null

// Save a file with the system's file dialog. fertig receives the text and whether writing succeeded;
// a cancel reports nothing.
@Composable
fun rememberTextSaver(inhalt: () -> String, mime: String = "application/json", fertig: (text: String, ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val text by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    return { name ->
        val dialog = FileDialog(hauptfenster, S.exportPortfolio, FileDialog.SAVE).apply { file = name }
        dialog.isVisible = true
        val datei = dialog.file?.let { File(dialog.directory, it) }
        if (datei != null) {
            val t = text()
            ende(t, runCatching { datei.writeText(t, Charsets.UTF_8) }.onFailure { app.tryfolio.engine.Fehlerprotokoll.logException("export", "write failed", it) }.isSuccess)
        }
    }
}

// Read a file: fertig receives the text or null if the file was not readable; a cancel reports nothing.
@Composable
fun rememberTextOpener(fertig: (String?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, S.importPortfolio, FileDialog.LOAD)
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it) }?.let { datei ->
            ende(runCatching { datei.readBytes().let { b -> b.toString(Charsets.UTF_8).takeIf { '\uFFFD' !in it } ?: b.toString(charset("windows-1252")) } }
                .onFailure { app.tryfolio.engine.Fehlerprotokoll.logException("import", "read failed", it) }.getOrNull())
        }
    }
}

// Read a file as bytes (PDF, spreadsheets, CSV for the import of register data, since 5.9): fertig receives the
// file name and the bytes or null if the file was not readable; a cancel reports nothing.
@Composable
fun rememberRawFileOpener(fertig: (name: String, daten: ByteArray?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, app.tryfolio.i18n.ImportTexte.t("dialog.datei"), FileDialog.LOAD)
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it) }?.let { datei -> ende(datei.name, runCatching { datei.readBytes() }.getOrNull()) }
    }
}

// Choose several files at once (broker PDFs): fertig receives name and bytes per file (null if not readable);
// a cancel reports nothing.
@Composable
fun rememberMultiFileOpener(fertig: (dateien: List<Pair<String, ByteArray?>>) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, app.tryfolio.i18n.ImportTexte.t("dialog.pdfs"), FileDialog.LOAD).apply { isMultipleMode = true; file = "*.pdf" }
        dialog.isVisible = true
        val dateien = dialog.files.orEmpty()
        if (dateien.isNotEmpty()) ende(dateien.map { it.name to runCatching { it.readBytes() }.getOrNull() })
    }
}

// Source with random-access reading via RandomAccessFile for files over 2 GB (import of the transcripts)
class DateiQuelle(private val datei: File) : ParquetQuelle {
    private val zugriff = RandomAccessFile(datei, "r")
    override val name: String get() = datei.name
    override val laenge: Long = zugriff.length()
    @Synchronized override fun readFrom(pos: Long, n: Int): ByteArray {
        val b = ByteArray(n)
        zugriff.seek(pos)
        zugriff.readFully(b)
        return b
    }
    override fun closeIt() { runCatching { zugriff.close() } }
}

// Choose a large file without reading it in: fertig receives the name and a source or null if the file could not be opened;
// a cancel reports nothing. Whoever receives the source closes it.
@Composable
fun rememberSourceOpener(fertig: (name: String, quelle: ParquetQuelle?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, app.tryfolio.i18n.ImportTexte.t("dialog.datei"), FileDialog.LOAD)
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it) }?.let { datei -> ende(datei.name, runCatching { DateiQuelle(datei) }.getOrNull()) }
    }
}
