package app.tryfolio.plattform

import androidx.compose.ui.platform.UriHandler
import java.awt.Desktop
import java.net.URI

// Open addresses in the default browser; if need be with xdg-open (Linux), open (Mac) or rundll32 (Windows).
object Browser : UriHandler {
    // In tests (tryfolio.browser=aus) nothing opens; the addresses only end up here.
    private val aus = System.getProperty("tryfolio.browser") == "aus"
    val zuletzt = mutableListOf<String>()

    fun openResource(adresse: String): Boolean {
        val uri = runCatching { URI(adresse) }.getOrNull() ?: return false
        if (uri.scheme != "http" && uri.scheme != "https") return false
        zuletzt += adresse
        if (aus) return true
        val awt = runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(uri); true
            } else false
        }.getOrDefault(false)
        if (awt) return true
        return app.tryfolio.desktop.SystemBefehle.browser(app.tryfolio.desktop.Os.aktuell, uri.toString()).any { befehl ->
            runCatching { ProcessBuilder(befehl).start(); true }.getOrDefault(false)
        }
    }

    override fun openUri(uri: String) {
        if (!openResource(uri)) throw IllegalStateException("Browser nicht verfuegbar")
    }
}
