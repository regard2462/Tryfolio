package app.tryfolio.plattform

import app.tryfolio.ios.Dateien
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import java.io.File

// What iPhone and iPad do differently from Android. Counterpart to Plattform.kt in the Android source set and in the
// desktop module; all have the same public parts.
object Plattform {
    // Folder for portfolio, settings and cache (Application Support in the app's sandbox).
    lateinit var daten: File
        private set

    // Once at start (MainViewController.kt).
    fun init(ordner: File) {
        ordner.mkdirs()
        daten = ordner
        // [Security 0.71] Portfolio, settings and vault stay out of iCloud and computer backups: the
        // flag applies to the folder and everything below it. Whoever restores a device starts with an empty app;
        // credentials are encrypted in the keychain anyway.
        runCatching {
            NSURL.fileURLWithPath(ordner.absolutePath, true, null)
                .setResourceValue(true, forKey = platform.Foundation.NSURLIsExcludedFromBackupKey, error = null)
        }
    }

    // Library/Application Support/Tryfolio; only the app can access it, iCloud and computer backups include it.
    fun standardOrdner(): File {
        val basis = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String
            ?: (platform.Foundation.NSHomeDirectory() + "/Library/Application Support")
        return File(basis, "Tryfolio")
    }

    // Pages open in Safari; only the financial knowledge section is embedded.
    val webAnsicht: Boolean = false

    // Phone or tablet with finger operation.
    val desktop: Boolean = false

    // Shaking: no effect on iOS.
    val schuetteln: Boolean = false

    // New versions come as a new IPA via SideStore, AltStore or Sideloadly; the app does not look for them itself.
    val aktualisierbar: Boolean = false

    // Notifications via the Notification Center, while the app is running.
    val mitteilungen: Boolean = true

    // Prices come live from the network.
    val kursabruf: Boolean = true

    // File from assets/ of the app, which is the folder assets in the app bundle.
    fun asset(name: String): ByteArray {
        val wurzel = NSBundle.mainBundle.resourcePath ?: error("Ressource fehlt: $name")
        if (name.contains("..")) error("Ressource fehlt: $name")
        return Dateien.lesen("$wurzel/assets/$name") ?: error("Ressource fehlt: $name")
    }

    // Opens the app's settings in the Settings app (allow notifications).
    fun appEinstellungenOeffnen() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }

    private val logoDatei by lazy { File(daten, "logo_looks.json") }
    private val logoLooks: MutableMap<String, String> by lazy {
        runCatching { Json.decodeFromString<Map<String, String>>(logoDatei.readText()).toMutableMap() }.getOrDefault(LinkedHashMap())
    }

    fun logoLooksLaden(): Map<String, String> = app.tryfolio.ios.Sperre.mit { logoLooks.toMap() }

    fun logoLookSpeichern(symbol: String, wert: String) = app.tryfolio.ios.Sperre.mit {
        if (logoLooks[symbol] == wert) return@mit
        logoLooks[symbol] = wert
        runCatching { SichereDatei(logoDatei).schreiben(Json.encodeToString(logoLooks.toMap()).encodeToByteArray()) }
    }

    fun istWlan(): Boolean = true
}
