package app.tryfolio.plattform

import java.io.File
import java.util.Properties

// What Windows and Linux do differently from Android. Counterpart to Plattform.kt in the Android source set;
// both have the same public parts.
object Plattform {
    // Folder for portfolio, settings and cache.
    lateinit var daten: File
        private set

    // Once at start (Main.kt).
    fun init(ordner: File) {
        ordner.mkdirs()
        // Only the own user may read the data folder: portfolio, settings, vault
        runCatching {
            java.nio.file.Files.setPosixFilePermissions(ordner.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
        }.onFailure {
            ordner.setReadable(false, false); ordner.setReadable(true, true)
            ordner.setWritable(false, false); ordner.setWritable(true, true)
            ordner.setExecutable(false, false); ordner.setExecutable(true, true)
        }
        daten = ordner
    }

    // Data folder by type of system: Windows %APPDATA%\Tryfolio, macOS ~/Library/Application Support/Tryfolio,
    // Linux $XDG_DATA_HOME/tryfolio (otherwise ~/.local/share/tryfolio). If only the folder of an earlier
    // version exists (name in alt), it is renamed; if that fails, the app uses that folder. The
    // system property tryfolio.daten sets a different folder (tests).
    fun standardOrdner(): File {
        System.getProperty("tryfolio.daten")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        return ordnerFuer(System.getProperty("os.name").orEmpty(), System.getProperty("user.home"), System.getenv("APPDATA"), System.getenv("XDG_DATA_HOME"))
    }

    // The selection per system, with all inputs as parameters (testable without the respective operating system).
    fun ordnerFuer(os: String, home: String, appdata: String?, xdgDaten: String?): File {
        val (basis, neu, alt) = if (os.startsWith("Windows")) {
            Triple(appdata ?: "$home\\AppData\\Roaming", "Tryfolio", "Troetenrepublik")
        } else if (os.startsWith("Mac")) {
            Triple("$home/Library/Application Support", "Tryfolio", "Troetenrepublik")
        } else {
            Triple(xdgDaten?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "tryfolio", "troetenrepublik")
        }
        val ordner = File(basis, neu)
        val vorher = File(basis, alt)
        if (!ordner.exists() && vorher.isDirectory && !runCatching { vorher.renameTo(ordner) }.getOrDefault(false)) return vorher
        return ordner
    }

    // Pages cannot be embedded in the app; they open in the browser.
    val webAnsicht: Boolean = false

    // Windows, macOS or Linux (mouse and keyboard instead of finger).
    val desktop: Boolean = true

    // No motion sensor.
    val schuetteln: Boolean = false

    // New versions come as a package; the app asks for them.
    val aktualisierbar: Boolean = true

    // There are notifications (not in the browser).
    val mitteilungen: Boolean = true

    // Prices come live from the network (in the browser from a bundled snapshot).
    val kursabruf: Boolean = true

    // File from assets/ of the app, which here is on the classpath.
    fun asset(name: String): ByteArray =
        (Plattform::class.java.classLoader.getResourceAsStream(name) ?: error("Ressource fehlt: $name")).use { it.readBytes() }

    // On the desktop there is no battery optimisation and there are no widgets.
    fun appEinstellungenOeffnen() {}

    private val logoDatei by lazy { File(daten, "logo_looks.properties") }
    private val logoLooks by lazy { Properties().apply { runCatching { logoDatei.inputStream().use { load(it) } } } }

    @Synchronized
    fun logoLooksLaden(): Map<String, String> = logoLooks.stringPropertyNames().associateWith { logoLooks.getProperty(it) }

    @Synchronized
    fun logoLookSpeichern(symbol: String, wert: String) {
        if (logoLooks.getProperty(symbol) == wert) return
        logoLooks.setProperty(symbol, wert)
        runCatching { SichereDatei(logoDatei).schreiben(java.io.ByteArrayOutputStream().also { logoLooks.store(it, null) }.toByteArray()) }
    }

    // [0.85] On the desktop there is no mobile data volume.
    fun istWlan(): Boolean = true
}
