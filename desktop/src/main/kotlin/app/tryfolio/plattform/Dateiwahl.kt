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

// Fenster der App, an dem die Datei-Dialoge haengen (Main.kt setzt es).
var hauptfenster: Frame? = null

// Datei sichern mit dem Datei-Dialog des Systems. fertig bekommt den Text und ob das Schreiben geklappt hat;
// ein Abbruch meldet nichts.
@Composable
fun rememberSpeichern(inhalt: () -> String, mime: String = "application/json", fertig: (text: String, ok: Boolean) -> Unit): (dateiname: String) -> Unit {
    val text by rememberUpdatedState(inhalt)
    val ende by rememberUpdatedState(fertig)
    return { name ->
        val dialog = FileDialog(hauptfenster, S.exportPortfolio, FileDialog.SAVE).apply { file = name }
        dialog.isVisible = true
        val datei = dialog.file?.let { File(dialog.directory, it) }
        if (datei != null) {
            val t = text()
            ende(t, runCatching { datei.writeText(t, Charsets.UTF_8) }.onFailure { app.tryfolio.engine.Fehlerprotokoll.ausnahme("export", "write failed", it) }.isSuccess)
        }
    }
}

// Datei einlesen: fertig bekommt den Text oder null, wenn die Datei nicht lesbar war; ein Abbruch meldet nichts.
@Composable
fun rememberOeffnen(fertig: (String?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, S.importPortfolio, FileDialog.LOAD)
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it) }?.let { datei ->
            ende(runCatching { datei.readBytes().let { b -> b.toString(Charsets.UTF_8).takeIf { '\uFFFD' !in it } ?: b.toString(charset("windows-1252")) } }
                .onFailure { app.tryfolio.engine.Fehlerprotokoll.ausnahme("import", "read failed", it) }.getOrNull())
        }
    }
}

// Datei als Bytes einlesen (PDF, Tabellen, CSV fuer den Import von Registerdaten, seit 5.9): fertig bekommt den
// Dateinamen und die Bytes oder null, wenn die Datei nicht lesbar war; ein Abbruch meldet nichts.
@Composable
fun rememberOeffnenRoh(fertig: (name: String, daten: ByteArray?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, app.tryfolio.i18n.ImportTexte.t("dialog.datei"), FileDialog.LOAD)
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it) }?.let { datei -> ende(datei.name, runCatching { datei.readBytes() }.getOrNull()) }
    }
}

// Mehrere Dateien auf einmal waehlen (PDFs der Broker): fertig bekommt je Datei Name und Bytes (null, wenn nicht lesbar);
// ein Abbruch meldet nichts.
@Composable
fun rememberOeffnenMehrere(fertig: (dateien: List<Pair<String, ByteArray?>>) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, app.tryfolio.i18n.ImportTexte.t("dialog.pdfs"), FileDialog.LOAD).apply { isMultipleMode = true; file = "*.pdf" }
        dialog.isVisible = true
        val dateien = dialog.files.orEmpty()
        if (dateien.isNotEmpty()) ende(dateien.map { it.name to runCatching { it.readBytes() }.getOrNull() })
    }
}

// Quelle mit wahlfreiem Lesen ueber RandomAccessFile fuer Dateien ueber 2 GB (Import der Transkripte)
class DateiQuelle(private val datei: File) : ParquetQuelle {
    private val zugriff = RandomAccessFile(datei, "r")
    override val name: String get() = datei.name
    override val laenge: Long = zugriff.length()
    @Synchronized override fun lesen(pos: Long, n: Int): ByteArray {
        val b = ByteArray(n)
        zugriff.seek(pos)
        zugriff.readFully(b)
        return b
    }
    override fun schliessen() { runCatching { zugriff.close() } }
}

// Grosse Datei waehlen, ohne sie einzulesen: fertig bekommt den Namen und eine Quelle oder null, wenn die Datei nicht zu oeffnen war;
// ein Abbruch meldet nichts. Wer die Quelle bekommt, schliesst sie.
@Composable
fun rememberOeffnenQuelle(fertig: (name: String, quelle: ParquetQuelle?) -> Unit): () -> Unit {
    val ende by rememberUpdatedState(fertig)
    return {
        val dialog = FileDialog(hauptfenster, app.tryfolio.i18n.ImportTexte.t("dialog.datei"), FileDialog.LOAD)
        dialog.isVisible = true
        dialog.file?.let { File(dialog.directory, it) }?.let { datei -> ende(datei.name, runCatching { DateiQuelle(datei) }.getOrNull()) }
    }
}
