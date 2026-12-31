package app.tryfolio.plattform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler

// Page of a source on iPhone and iPad: no built-in browser with download detection. The page opens
// in the default browser, the downloaded file gets into the app via the import.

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
    val links = LocalUriHandler.current
    val fehler by rememberUpdatedState(onFehler)
    val schliessen by rememberUpdatedState(onSchliessen)
    LaunchedEffect(adresse) {
        if (runCatching { links.openUri(adresse) }.isFailure) fehler()
        schliessen()
    }
}
