package app.tryfolio.plattform

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import app.tryfolio.engine.Fehlerbericht
import app.tryfolio.engine.Fehlerprotokoll
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

// Fehlerbericht auf Android (Gegenstueck im Desktop-Quellsatz, im iOS-Quellsatz nur das Teilen als Leerstelle):
// Protokoll im Datenordner starten, Abstuerze mitschreiben (danach laeuft der vorherige Handler weiter, die App beendet sich wie
// zuvor) und die festen Angaben zum Geraet setzen. Es werden nur Modell und Systemversion genannt, nie ein Geraetename.
private val installiert = AtomicBoolean(false)

fun fehlerprotokollInstallieren(app: Application) {
    if (!installiert.compareAndSet(false, true)) return
    runCatching { Fehlerprotokoll.starten(app.filesDir) }
    Fehlerbericht.umgebung = {
        val code = runCatching {
            val p = app.packageManager.getPackageInfo(app.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) p.longVersionCode.toString() else @Suppress("DEPRECATION") p.versionCode.toString()
        }.getOrDefault("unknown")
        val typ = if ((app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) "debug" else "release"
        listOf(
            "Version code" to code,
            "Build type" to typ,
            "OS" to "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Device" to "${Build.MANUFACTURER} ${Build.MODEL}",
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

// Bericht ueber den Teilen-Dialog von Android senden: eine .txt-Datei als Kopie im Unterordner "geteilt" des Caches, Leserecht
// ueber den FileProvider der App (Authority applicationId + ".bilder"), ohne Berechtigungsfenster. Alte Kopien werden vorher
// geloescht. null heisst: diese Plattform hat kein Teilen (dann bietet die Seite Speichern und Kopieren an).
@Composable
fun rememberBerichtTeilen(fertig: (ok: Boolean) -> Unit): ((dateiname: String, text: String) -> Unit)? {
    val context = LocalContext.current
    val ende by rememberUpdatedState(fertig)
    return remember(context) {
        { dateiname: String, text: String ->
            runCatching {
                val ordner = File(context.cacheDir, "geteilt")
                ordner.listFiles()?.forEach { it.delete() }
                ordner.mkdirs()
                val datei = File(ordner, dateiname.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "report.txt" })
                datei.writeText(text, Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(context, context.packageName + ".bilder", datei)
                val senden = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(dateiname, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val wahl = Intent.createChooser(senden, null)
                if (context !is Activity) wahl.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(wahl)
            }.onFailure { Fehlerprotokoll.ausnahme("share", "report share failed", it) }.let { ende(it.isSuccess) }
        }
    }
}
