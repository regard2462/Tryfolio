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

// Fragt mit dem vorgeschlagenen Namen nach dem Ziel und schreibt inhalt dorthin. Ein Abbruch meldet nichts.
// mime ist die Dateiart fuer die Ablage, damit der Name seine Endung behaelt.
@Composable
fun rememberSpeichern(inhalt: () -> String, mime: String = "application/json", fertig: (text: String, ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val context = LocalContext.current
    val text by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Wenige Kilobyte: direkt schreiben, damit nichts an einer abgebrochenen Coroutine haengt.
        val t = text()
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(t.toByteArray(Charsets.UTF_8)); it.flush() } != null
        }.onFailure { app.tryfolio.engine.Fehlerprotokoll.ausnahme("export", "write failed", it) }.getOrDefault(false)
        if (!ok) app.tryfolio.engine.Fehlerprotokoll.melden("export", "write failed")
        ende(t, ok)
    }
    return { name -> launcher.launch(name) }
}

// UTF-8, sonst Windows-1252 (CSV-Exporte deutscher Banken).
internal fun textAus(b: ByteArray): String =
    b.toString(Charsets.UTF_8).takeIf { '\uFFFD' !in it } ?: b.toString(charset("windows-1252"))

// fertig bekommt null, wenn die Datei nicht lesbar war. Ein Abbruch meldet nichts.
@Composable
fun rememberOeffnen(fertig: (String?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        ende(runCatching { context.contentResolver.openInputStream(uri)?.use { textAus(it.readBytes()) } }
            .onFailure { app.tryfolio.engine.Fehlerprotokoll.ausnahme("import", "read failed", it) }.getOrNull())
    }
    return { launcher.launch(arrayOf("application/json", "text/plain", "*/*")) }
}

// Datei als Bytes einlesen (PDF, Tabellen, CSV fuer den Import von Registerdaten, seit 5.9): fertig bekommt den
// Dateinamen und die Bytes oder null, wenn die Datei nicht lesbar war. Ein Abbruch meldet nichts.
@Composable
fun rememberOeffnenRoh(fertig: (name: String, daten: ByteArray?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = dokumentName(context, uri)
        ende(name, runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull())
    }
    return { launcher.launch(arrayOf("*/*")) }
}

// Mehrere PDFs auf einmal waehlen (Broker-Abrechnungen): fertig bekommt je Datei Name und Bytes (null, wenn nicht lesbar).
// Ein Abbruch meldet nichts.
@Composable
fun rememberOeffnenMehrere(fertig: (dateien: List<Pair<String, ByteArray?>>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        ende(uris.map { uri ->
            dokumentName(context, uri) to runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        })
    }
    return { launcher.launch(arrayOf("application/pdf")) }
}

// Anzeigename der Datei (der Pfad der Downloads-Ansicht ist oft nur eine Nummer ohne Endung)
private fun dokumentName(context: Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()

// Quelle mit wahlfreiem Lesen ueber den Dateikanal des Dokuments, ohne Kopie (Dateien ueber 2 GB)
private class DokumentQuelle(override val name: String, private val pfd: ParcelFileDescriptor) : ParquetQuelle {
    private val eingang = FileInputStream(pfd.fileDescriptor)
    private val kanal = eingang.channel
    override val laenge: Long = pfd.statSize
    @Synchronized override fun lesen(pos: Long, n: Int): ByteArray {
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
    override fun schliessen() {
        runCatching { eingang.close() }
        runCatching { pfd.close() }
    }
}

// Grosse Datei waehlen, ohne sie einzulesen: fertig bekommt den Namen und eine Quelle oder null, wenn die Datei nicht zu oeffnen war.
// Ein Abbruch meldet nichts. Wer die Quelle bekommt, schliesst sie.
@Composable
fun rememberOeffnenQuelle(fertig: (name: String, quelle: ParquetQuelle?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = dokumentName(context, uri)
        val quelle = runCatching {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@runCatching null
            if (pfd.statSize < 0) { pfd.close(); null } else DokumentQuelle(name, pfd)
        }.getOrNull()
        ende(name, quelle)
    }
    return { launcher.launch(arrayOf("*/*")) }
}
