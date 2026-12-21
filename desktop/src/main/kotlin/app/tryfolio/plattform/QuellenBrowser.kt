package app.tryfolio.plattform

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import app.tryfolio.ui.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.SelbstabrufDatei
import app.tryfolio.i18n.S
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Page of a source without an own browser (since 5.93): the app opens the page in the default browser and watches
// the Downloads folder. A new file with a matching extension and name pattern is adopted automatically, only one per
// opening and for at most 15 minutes. The folder path appears only in the display, never in a web request.

// The desktop has no built-in browser; the page opens in the default browser.
fun sourcesInBrowser(): Boolean = false

@Composable
fun SourcesBrowser(
    adresse: String,
    endungen: List<String>,
    muster: String,
    modifier: Modifier,
    onDatei: (name: String, daten: ByteArray) -> Unit,
    onFehler: () -> Unit,
    onSchliessen: () -> Unit,
) {
    val datei by rememberUpdatedState(onDatei)
    val fehler by rememberUpdatedState(onFehler)
    val schliessen by rememberUpdatedState(onSchliessen)
    val ordner = remember { downloadDir() }

    Column(modifier.padding(20.dp)) {
        Text(S.saWaiting(ordner.path), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = schliessen) { Text(S.cancel) }
    }

    LaunchedEffect(adresse) {
        val start = System.currentTimeMillis()
        // Open the default browser; without a browser there is nothing to watch
        if (!withContext(Dispatchers.IO) { Browser.openResource(adresse) }) {
            fehler()
            return@LaunchedEffect
        }
        val groessen = HashMap<String, Long>()
        val abgelehnt = HashSet<String>()
        while (System.currentTimeMillis() - start < 15 * 60_000L) {
            delay(1500)
            val kandidaten = withContext(Dispatchers.IO) {
                ordner.listFiles()?.filter {
                    it.isFile && it.lastModified() >= start - 2000 && it.length() <= 40L * 1024 * 1024 &&
                        it.name !in abgelehnt && SelbstabrufDatei.fitsTo(it.name, endungen, muster)
                }.orEmpty()
            }
            for (f in kandidaten) {
                // Read only once the size is the same between two rounds (the browser is still writing)
                if (!SelbstabrufDatei.isStableSize(groessen[f.name], f.length())) {
                    groessen[f.name] = f.length()
                    continue
                }
                try {
                    datei(f.name, withContext(Dispatchers.IO) { f.readBytes() })
                    return@LaunchedEffect
                } catch (e: IOException) {
                    // do not try an unreadable file again in this round
                    abgelehnt += f.name
                }
            }
        }
        fehler()
        schliessen()
    }
}

// The user's Downloads folder: on Linux from .config/user-dirs.dirs (localised folder), otherwise Downloads in the
// user directory, otherwise the user directory itself (like unusedFile in Herunterladen.kt).
private fun downloadDir(): File {
    val heim = File(System.getProperty("user.home"))
    val xdg = File(heim, ".config/user-dirs.dirs").takeIf { it.isFile }
        ?.let { SelbstabrufDatei.downloadFolderFromXdg(it.readText(), heim.path) }
        ?.let(::File)
        ?.takeIf { it.isDirectory }
    if (xdg != null) return xdg
    return File(heim, "Downloads").takeIf { it.isDirectory } ?: heim
}
