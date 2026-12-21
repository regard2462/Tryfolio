package app.tryfolio.plattform

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.tryfolio.engine.ParquetQuelle
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

// Asks for the destination with the suggested name and writes inhalt there. A cancel reports nothing.
// mime is the file type for storage, so that the name keeps its extension.
@Composable
fun rememberTextSaver(inhalt: () -> String, mime: String = "application/json", fertig: (text: String, ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val context = LocalContext.current
    val text by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // A few kilobytes: write directly, so that nothing depends on a cancelled coroutine.
        val t = text()
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(t.toByteArray(Charsets.UTF_8)); it.flush() } != null
        }.onFailure { app.tryfolio.engine.Fehlerprotokoll.logException("export", "write failed", it) }.getOrDefault(false)
        if (!ok) app.tryfolio.engine.Fehlerprotokoll.reportIt("export", "write failed")
        ende(t, ok)
    }
    return { name -> launcher.launch(name) }
}

// UTF-8, otherwise Windows-1252 (CSV exports of German banks).
internal fun textFromBytes(b: ByteArray): String =
    b.toString(Charsets.UTF_8).takeIf { '\uFFFD' !in it } ?: b.toString(charset("windows-1252"))

// fertig receives null if the file was not readable. A cancel reports nothing.
@Composable
fun rememberTextOpener(fertig: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        ende(runCatching { context.contentResolver.openInputStream(uri)?.use { textFromBytes(it.readBytes()) } }
            .onFailure { app.tryfolio.engine.Fehlerprotokoll.logException("import", "read failed", it) }.getOrNull())
    }
    return { launcher.launch(arrayOf("application/json", "text/plain", "*/*")) }
}

// Read a file as bytes (PDF, spreadsheets, CSV for the import of register data, since 5.9): fertig receives the
// file name and the bytes, or null if the file was not readable. A cancel reports nothing.
@Composable
fun rememberRawFileOpener(fertig: (name: String, daten: ByteArray?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = documentName(context, uri)
        ende(name, runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull())
    }
    return { launcher.launch(arrayOf("*/*")) }
}

// Choose several PDFs at once (broker statements): fertig receives name and bytes per file (null if not readable).
// A cancel reports nothing.
@Composable
fun rememberMultiFileOpener(fertig: (dateien: List<Pair<String, ByteArray?>>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        ende(uris.map { uri ->
            documentName(context, uri) to runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        })
    }
    return { launcher.launch(arrayOf("application/pdf")) }
}

// Display name of the file (the path of the Downloads view is often only a number without an extension)
private fun documentName(context: Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()

// Source with random-access reading via the file channel of the document, without a copy (files over 2 GB)
private class DokumentQuelle(override val name: String, private val pfd: ParcelFileDescriptor) : ParquetQuelle {
    private val eingang = FileInputStream(pfd.fileDescriptor)
    private val kanal = eingang.channel
    override val laenge: Long = pfd.statSize
    @Synchronized override fun readFrom(pos: Long, n: Int): ByteArray {
        val b = ByteArray(n)
        val puffer = ByteBuffer.wrap(b)
        var p = pos
        while (puffer.hasRemaining()) {
            val r = kanal.read(puffer, p)
            if (r < 0) throw IOException("Dateiende")
            p += r
        }
        return b
    }
    override fun closeIt() {
        runCatching { eingang.close() }
        runCatching { pfd.close() }
    }
}

// Choose a large file without reading it in: fertig receives the name and a source, or null if the file could not be opened.
// A cancel reports nothing. Whoever receives the source closes it.
@Composable
fun rememberSourceOpener(fertig: (name: String, quelle: ParquetQuelle?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = documentName(context, uri)
        val quelle = runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@runCatching null
            if (pfd.statSize < 0) { pfd.close(); null } else DokumentQuelle(name, pfd)
        }.getOrNull()
        ende(name, quelle)
    }
    return { launcher.launch(arrayOf("*/*")) }
}
