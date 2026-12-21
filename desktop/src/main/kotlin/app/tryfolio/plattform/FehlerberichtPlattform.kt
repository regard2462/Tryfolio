package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.tryfolio.data.Lang
import app.tryfolio.engine.Fehlerbericht
import app.tryfolio.engine.Fehlerprotokoll
import app.tryfolio.i18n.FehlerberichtTexte
import app.tryfolio.i18n.I18n
import java.awt.FileDialog
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Error report on the desktop (counterpart in the Android source set): start the log in the data folder, record crashes (afterwards
// the previous handler continues) and set the fixed system details. Only operating system, version,
// architecture and Java are named, never user name, computer name or folders.
private val installiert = AtomicBoolean(false)

fun fehlerprotokollInstallieren(ordner: File) {
    if (!installiert.compareAndSet(false, true)) return
    runCatching { Fehlerprotokoll.starten(ordner) }
    Fehlerbericht.umgebung = {
        listOf(
            "Version code" to "none",
            "Build type" to "desktop",
            "OS" to System.getProperty("os.name").orEmpty() + " " + System.getProperty("os.version").orEmpty() + " (" + System.getProperty("os.arch").orEmpty() + ")",
            "Java" to System.getProperty("java.version").orEmpty() + " " + System.getProperty("java.vendor").orEmpty(),
        )
    }
    val vorher = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, fehler ->
        runCatching { Fehlerprotokoll.absturz(thread.name, ursachen(fehler)) }
        vorher?.uncaughtException(thread, fehler)
    }
}

private fun ursachen(e: Throwable): List<Fehlerprotokoll.Ursache> {
    val liste = ArrayList<Fehlerprotokoll.Ursache>()
    var t: Throwable? = e
    while (t != null && liste.size < 4) {
        liste += Fehlerprotokoll.Ursache(
            t.javaClass.name.substringAfterLast('.'), t.message,
            t.stackTrace.map { it.className.removePrefix("app.tryfolio.") + "." + it.methodName + "(" + (it.fileName ?: "?") + (if (it.lineNumber > 0) ":" + it.lineNumber else "") + ")" },
        )
        t = t.cause?.takeIf { it !== t }
    }
    return liste
}

// Pass on the report: the desktop has no share dialog, here the file dialog asks for the destination and writes the
// .txt file. fertig receives whether writing succeeded. A cancel in the dialog reports nothing.
@Composable
fun rememberBerichtTeilen(fertig: (ok: Boolean) -> Unit): ((dateiname: String, text: String) -> Unit)? {
    val ende by rememberUpdatedState(fertig)
    return { name, text ->
        val dialog = FileDialog(hauptfenster, FehlerberichtTexte.text(I18n.lang == Lang.DE, "titel"), FileDialog.SAVE).apply { file = name }
        dialog.isVisible = true
        val datei = dialog.file?.let { File(dialog.directory, it) }
        if (datei != null) {
            ende(runCatching { datei.writeText(text, Charsets.UTF_8) }.onFailure { Fehlerprotokoll.ausnahme("export", "report write failed", it) }.isSuccess)
        }
    }
}
