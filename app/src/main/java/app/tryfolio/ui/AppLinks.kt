package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import app.tryfolio.engine.AppLinkRegel
import app.tryfolio.engine.WissenQuellen
import app.tryfolio.plattform.Plattform

// UriHandler of the platform that always opens externally (browser).
val LocalExterneLinks = staticCompositionLocalOf<UriHandler?> { null }

// Opener of the app (AppLinks). Own CompositionLocal, because Android resets LocalUriHandler with the platform's browser in sheets
// and dialogs (own window); this one still arrives there (0.69).
val LocalAppLinks = staticCompositionLocalOf<UriHandler?> { null }

// Open links as in the rest of the app: in the viewer, exceptions externally.
@Composable
fun appLinks(): UriHandler = LocalAppLinks.current ?: LocalUriHandler.current

// For buttons such as "Im Browser oeffnen" and for login pages.
@Composable
fun externalLinks(): UriHandler = LocalExterneLinks.current ?: LocalUriHandler.current

private class AppLinkOeffner(private val extern: UriHandler, private val zeigen: (String) -> Unit) : UriHandler {
    override fun openUri(uri: String) {
        val a = WissenQuellen.addressFrom(uri)
        if (Plattform.webAnsicht && a != null && AppLinkRegel.opensInApp(a)) zeigen(a) else extern.openUri(uri)
    }
}

// Root of the UI: web pages from the whole app open in the app's viewer, exceptions
// (AppLinkRegel) and other platforms externally.
@Composable
fun AppLinks(content: @Composable () -> Unit) {
    val extern = LocalUriHandler.current
    var link by remember { mutableStateOf<String?>(null) }
    val oeffner = remember(extern) { AppLinkOeffner(extern) { link = it } }
    CompositionLocalProvider(LocalExterneLinks provides extern, LocalUriHandler provides oeffner, LocalAppLinks provides oeffner) {
        content()
        link?.let { l -> KnowledgeSourceSheet(l, "") { link = null } }
    }
}
