package app.tryfolio.desktop

import java.awt.Rectangle
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.util.Properties

// Switches for Windows, macOS and Linux in the desktop code. Everything here is testable without a window: operating system,
// screens and files come in as parameters. The parts that touch AWT (DesktopIntegration) run only in main.
// The file is the same in both versions, the display name comes in as a parameter.

enum class Os {
    WINDOWS, MAC, LINUX;

    companion object {
        fun recognize(name: String?): Os {
            val n = name.orEmpty()
            return when {
                n.startsWith("Windows", ignoreCase = true) -> WINDOWS
                n.startsWith("Mac", ignoreCase = true) || n.startsWith("Darwin", ignoreCase = true) -> MAC
                else -> LINUX
            }
        }

        val aktuell: Os by lazy { recognize(System.getProperty("os.name")) }
    }
}

// Keyboard shortcuts: on the Mac Cmd applies, otherwise Strg. The Super key (Windows key) is left to the system.
object Kuerzel {
    fun primaryModifierPressed(os: Os, ctrl: Boolean, meta: Boolean): Boolean = if (os == Os.MAC) meta else ctrl

    // Cmd+W closes the window on the Mac; elsewhere that is not customary.
    fun closesWindow(os: Os, meta: Boolean): Boolean = os == Os.MAC && meta

    // Settings: Cmd+comma, only on the Mac.
    fun opensSettings(os: Os, meta: Boolean): Boolean = os == Os.MAC && meta

    // „Strg+K“ or „Ctrl+K“ in the app's texts becomes „Cmd+K“ on the Mac.
    fun shortcutLabel(os: Os, text: String): String =
        if (os == Os.MAC) text.replace("Strg+", "Cmd+").replace("Ctrl+", "Cmd+") else text
}

// Size, position and state of the main window, in AWT units (equal to dp). If after a change of screens the window
// lies outside, it starts in the middle; if it is larger than the screen, it is shrunk.
class FensterLage(val breite: Int, val hoehe: Int, val x: Int?, val y: Int?, val maximiert: Boolean)

object FensterMerker {
    const val DATEI = "fenster.properties"
    const val MIN_BREITE = 360
    const val MIN_HOEHE = 600
    const val STANDARD_BREITE = 420
    const val STANDARD_HOEHE = 900

    // Initial size without a remembered position: phone shape, but at most 90 % of the screen height (laptop with 768 lines).
    fun initialWindowSize(bildschirm: Rectangle?): Pair<Int, Int> {
        val h = bildschirm?.let { minOf(STANDARD_HOEHE, (it.height * 0.9).toInt()).coerceAtLeast(MIN_HOEHE) } ?: STANDARD_HOEHE
        val b = bildschirm?.let { minOf(STANDARD_BREITE, it.width) } ?: STANDARD_BREITE
        return b to h
    }

    // Part of the title bar must lie on a screen, otherwise the window cannot be grabbed.
    fun isShown(x: Int, y: Int, breite: Int, bildschirme: List<Rectangle>): Boolean {
        val titel = Rectangle(x, y, breite, 40)
        return bildschirme.any { b -> titel.intersection(b).let { it.width >= 100 && it.height >= 20 } }
    }

    fun clampValue(lage: FensterLage, bildschirme: List<Rectangle>): FensterLage {
        if (bildschirme.isEmpty()) return lage
        val gross = bildschirme.maxBy { it.width.toLong() * it.height }
        val b = lage.breite.coerceIn(MIN_BREITE, maxOf(MIN_BREITE, gross.width))
        val h = lage.hoehe.coerceIn(MIN_HOEHE, maxOf(MIN_HOEHE, gross.height))
        val ok = lage.x != null && lage.y != null && isShown(lage.x, lage.y, b, bildschirme)
        return FensterLage(b, h, if (ok) lage.x else null, if (ok) lage.y else null, lage.maximiert)
    }

    fun loadFrom(datei: File, bildschirme: List<Rectangle>): FensterLage? = runCatching {
        if (!datei.isFile) return null
        val p = Properties().apply { datei.inputStream().use { load(it) } }
        val b = p.getProperty("breite")?.toIntOrNull() ?: return null
        val h = p.getProperty("hoehe")?.toIntOrNull() ?: return null
        clampValue(
            FensterLage(b, h, p.getProperty("x")?.toIntOrNull(), p.getProperty("y")?.toIntOrNull(), p.getProperty("maximiert") == "true"),
            bildschirme,
        )
    }.getOrNull()

    fun persist(datei: File, lage: FensterLage) {
        runCatching {
            val p = Properties()
            p.setProperty("breite", lage.breite.toString())
            p.setProperty("hoehe", lage.hoehe.toString())
            lage.x?.let { p.setProperty("x", it.toString()) }
            lage.y?.let { p.setProperty("y", it.toString()) }
            p.setProperty("maximiert", lage.maximiert.toString())
            datei.parentFile?.mkdirs()
            val tmp = File(datei.parentFile, datei.name + ".neu")
            tmp.outputStream().use { p.store(it, null) }
            if (!tmp.renameTo(datei)) { datei.delete(); tmp.renameTo(datei) }
        }
    }
}

// Only one running app per data folder: two instances would write the same files (portfolio, settings).
// The lock is tied to the file system and disappears with the process, even after a crash.
class EinzelInstanzSperre(private val datei: File) {
    private var kanal: FileChannel? = null
    private var sperre: FileLock? = null

    // true: this instance is the only one (or the lock could not be created, then the app starts anyway).
    @Synchronized
    fun shouldBlock(): Boolean {
        if (sperre != null) return true
        return try {
            datei.parentFile?.mkdirs()
            val k = FileChannel.open(datei.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val l = try { k.tryLock() } catch (_: OverlappingFileLockException) { null }
            if (l == null) {
                k.close()
                false
            } else {
                kanal = k
                sperre = l
                true
            }
        } catch (_: IOException) {
            true
        }
    }

    @Synchronized
    fun removeProtection() {
        runCatching { sperre?.release() }
        runCatching { kanal?.close() }
        sperre = null
        kanal = null
    }
}

// Commands for opening and for notifications, per system. Built purely from text so that they can be tested.
object SystemBefehle {
    // Address in the default browser when AWT cannot do it.
    fun browser(os: Os, adresse: String): List<List<String>> = when (os) {
        Os.MAC -> listOf(listOf("open", adresse))
        Os.WINDOWS -> listOf(listOf("rundll32", "url.dll,FileProtocolHandler", adresse))
        Os.LINUX -> listOf(listOf("xdg-open", adresse), listOf("gio", "open", adresse))
    }

    // Notification on Mac via AppleScript. Title and text go in as arguments, never into the script text.
    fun macNotificationCommand(titel: String, text: String): List<String> = listOf(
        "osascript",
        "-e", "on run argv",
        "-e", "display notification (item 1 of argv) with title (item 2 of argv)",
        "-e", "end run",
        text, titel,
    )
}

// Parts that touch AWT. Call only from main, never in tests (they run without a screen).
object DesktopIntegration {
    // Before the first AWT call: menu bar at the top of the screen and name in the Dock, light or dark following the system.
    fun beforeAwtStart(os: Os, anzeigename: String) {
        if (os == Os.MAC) {
            System.setProperty("apple.laf.useScreenMenuBar", "true")
            System.setProperty("apple.awt.application.name", anzeigename)
            System.setProperty("apple.awt.application.appearance", "system")
        }
    }

    // Window class under X11 and XWayland. The taskbar uses it to match the window to the launcher
    // (StartupWMClass in the .desktop file). Without access to sun.awt.X11 the default value remains, nothing breaks.
    fun setLinuxWindowClass(os: Os, klasse: String) {
        if (os != Os.LINUX || java.awt.GraphicsEnvironment.isHeadless()) return
        runCatching {
            val t = java.awt.Toolkit.getDefaultToolkit()
            val f = t.javaClass.getDeclaredField("awtAppClassName")
            f.isAccessible = true
            f.set(t, klasse)
        }
    }

    // Dock and taskbar icon (takes effect where the system allows it) and the entries of the Mac application menu.
    fun afterAwtStart(
        os: Os,
        anzeigename: String,
        symbol: java.awt.Image?,
        beenden: () -> Unit,
        einstellungen: () -> Unit,
    ) {
        if (symbol != null) runCatching {
            if (java.awt.Taskbar.isTaskbarSupported() && java.awt.Taskbar.getTaskbar().isSupported(java.awt.Taskbar.Feature.ICON_IMAGE)) {
                java.awt.Taskbar.getTaskbar().iconImage = symbol
            }
        }
        if (os != Os.MAC) return
        runCatching {
            val d = java.awt.Desktop.getDesktop()
            if (d.isSupported(java.awt.Desktop.Action.APP_QUIT_HANDLER)) {
                // Cmd+Q and „Beenden“ (quit) in the application menu go through the same path as closing the window
                d.setQuitHandler { _, antwort -> antwort.cancelQuit(); beenden() }
            }
            if (d.isSupported(java.awt.Desktop.Action.APP_PREFERENCES)) d.setPreferencesHandler { einstellungen() }
            if (d.isSupported(java.awt.Desktop.Action.APP_ABOUT)) {
                d.setAboutHandler {
                    val version = System.getProperty("jpackage.app-version").orEmpty()
                    javax.swing.JOptionPane.showMessageDialog(null, "$anzeigename $version".trim() + "\nAGPL-3.0-or-later", anzeigename, javax.swing.JOptionPane.PLAIN_MESSAGE)
                }
            }
        }
    }

    // Screens in AWT units; empty without a screen (tests, server).
    fun screenBounds(): List<Rectangle> = runCatching {
        if (java.awt.GraphicsEnvironment.isHeadless()) emptyList()
        else java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
    }.getOrDefault(emptyList())

    // Usable area of the main screen without taskbar and Dock.
    fun primaryScreenBounds(): Rectangle? = runCatching {
        if (java.awt.GraphicsEnvironment.isHeadless()) return null
        val gc = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val rand = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc)
        val b = gc.bounds
        Rectangle(b.x + rand.left, b.y + rand.top, b.width - rand.left - rand.right, b.height - rand.top - rand.bottom)
    }.getOrNull()
}
