package app.tryfolio.plattform

import androidx.compose.ui.platform.UriHandler
import java.awt.Desktop
import java.net.URI

// Adressen im Standardbrowser oeffnen; notfalls mit xdg-open (Linux), open (Mac) oder rundll32 (Windows).
object Browser : UriHandler {
    // In Tests (tryfolio.browser=aus) oeffnet sich nichts; die Adressen landen nur hier.
    private val aus = System.getProperty("tryfolio.browser") == "aus"
    val zuletzt = mutableListOf<String>()

    fun oeffnen(adresse: String): Boolean {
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
        if (!oeffnen(uri)) throw IllegalStateException("Browser nicht verfuegbar")
    }
}
