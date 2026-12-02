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

// Fehlerbericht am Desktop (Gegenstueck im Android-Quellsatz): Protokoll im Datenordner starten, Abstuerze mitschreiben (danach
// laeuft der vorherige Handler weiter) und die festen Angaben zum System setzen. Genannt werden nur Betriebssystem, Version,
// Architektur und Java, nie Benutzername, Rechnername oder Ordner.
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

// Bericht weitergeben: der Desktop hat keinen Teilen-Dialog, hier fragt der Datei-Dialog nach dem Ziel und schreibt die
// .txt-Datei. fertig bekommt, ob das Schreiben geklappt hat. Ein Abbruch im Dialog meldet nichts.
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
