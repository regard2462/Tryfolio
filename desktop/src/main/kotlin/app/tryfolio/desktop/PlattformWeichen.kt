package app.tryfolio.desktop

import java.awt.Rectangle
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption
import java.util.Properties

// Weichen fuer Windows, macOS und Linux im Desktop-Code. Alles hier ist ohne Fenster pruefbar: Betriebssystem,
// Bildschirme und Dateien kommen als Parameter. Die Teile, die AWT anfassen (DesktopIntegration), laufen nur in main.
// Die Datei ist in beiden Fassungen gleich, der Anzeigename kommt als Parameter.

enum class Os {
    WINDOWS, MAC, LINUX;

    companion object {
        fun erkennen(name: String?): Os {
            val n = name.orEmpty()
            return when {
                n.startsWith("Windows", ignoreCase = true) -> WINDOWS
                n.startsWith("Mac", ignoreCase = true) || n.startsWith("Darwin", ignoreCase = true) -> MAC
                else -> LINUX
            }
        }

        val aktuell: Os by lazy { erkennen(System.getProperty("os.name")) }
    }
}

// Tastenkuerzel: auf dem Mac gilt Cmd, sonst Strg. Die Super-Taste (Windows-Taste) bleibt dem System.
object Kuerzel {
    fun hauptTaste(os: Os, ctrl: Boolean, meta: Boolean): Boolean = if (os == Os.MAC) meta else ctrl

    // Cmd+W schliesst auf dem Mac das Fenster; anderswo ist das nicht ueblich.
    fun fensterSchliessen(os: Os, meta: Boolean): Boolean = os == Os.MAC && meta

    // Einstellungen: Cmd+Komma, nur auf dem Mac.
    fun einstellungen(os: Os, meta: Boolean): Boolean = os == Os.MAC && meta

    // „Strg+K“ bzw. „Ctrl+K“ in Texten der App wird auf dem Mac zu „Cmd+K“.
    fun anzeigen(os: Os, text: String): String =
        if (os == Os.MAC) text.replace("Strg+", "Cmd+").replace("Ctrl+", "Cmd+") else text
}

// Groesse, Lage und Zustand des Hauptfensters, in AWT-Einheiten (gleich dp). Liegt das Fenster nach dem Wechsel von
// Bildschirmen ausserhalb, startet es in der Mitte; ist es groesser als der Bildschirm, wird es verkleinert.
class FensterLage(val breite: Int, val hoehe: Int, val x: Int?, val y: Int?, val maximiert: Boolean)

object FensterMerker {
    const val DATEI = "fenster.properties"
    const val MIN_BREITE = 360
    const val MIN_HOEHE = 600
    const val STANDARD_BREITE = 420
    const val STANDARD_HOEHE = 900

    // Anfangsgroesse ohne gemerkte Lage: Telefonform, aber hoechstens 90 % der Bildschirmhoehe (Laptop mit 768 Zeilen).
    fun anfangsgroesse(bildschirm: Rectangle?): Pair<Int, Int> {
        val h = bildschirm?.let { minOf(STANDARD_HOEHE, (it.height * 0.9).toInt()).coerceAtLeast(MIN_HOEHE) } ?: STANDARD_HOEHE
        val b = bildschirm?.let { minOf(STANDARD_BREITE, it.width) } ?: STANDARD_BREITE
        return b to h
    }

    // Die Titelleiste muss ein Stueck auf einem Bildschirm liegen, sonst laesst sich das Fenster nicht greifen.
    fun sichtbar(x: Int, y: Int, breite: Int, bildschirme: List<Rectangle>): Boolean {
        val titel = Rectangle(x, y, breite, 40)
        return bildschirme.any { b -> titel.intersection(b).let { it.width >= 100 && it.height >= 20 } }
    }

    fun begrenzen(lage: FensterLage, bildschirme: List<Rectangle>): FensterLage {
        if (bildschirme.isEmpty()) return lage
        val gross = bildschirme.maxBy { it.width.toLong() * it.height }
        val b = lage.breite.coerceIn(MIN_BREITE, maxOf(MIN_BREITE, gross.width))
        val h = lage.hoehe.coerceIn(MIN_HOEHE, maxOf(MIN_HOEHE, gross.height))
        val ok = lage.x != null && lage.y != null && sichtbar(lage.x, lage.y, b, bildschirme)
        return FensterLage(b, h, if (ok) lage.x else null, if (ok) lage.y else null, lage.maximiert)
    }

    fun laden(datei: File, bildschirme: List<Rectangle>): FensterLage? = runCatching {
        if (!datei.isFile) return null
        val p = Properties().apply { datei.inputStream().use { load(it) } }
        val b = p.getProperty("breite")?.toIntOrNull() ?: return null
        val h = p.getProperty("hoehe")?.toIntOrNull() ?: return null
        begrenzen(
            FensterLage(b, h, p.getProperty("x")?.toIntOrNull(), p.getProperty("y")?.toIntOrNull(), p.getProperty("maximiert") == "true"),
            bildschirme,
        )
    }.getOrNull()

    fun speichern(datei: File, lage: FensterLage) {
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

// Nur eine laufende App je Datenordner: zwei Instanzen wuerden dieselben Dateien (Depot, Einstellungen) schreiben.
// Die Sperre haengt am Dateisystem und faellt mit dem Prozess weg, auch nach einem Absturz.
class EinzelInstanzSperre(private val datei: File) {
    private var kanal: FileChannel? = null
    private var sperre: FileLock? = null

    // true: diese Instanz ist die einzige (oder die Sperre liess sich nicht anlegen, dann startet die App trotzdem).
    @Synchronized
    fun sperren(): Boolean {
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
    fun freigeben() {
        runCatching { sperre?.release() }
        runCatching { kanal?.close() }
        sperre = null
        kanal = null
    }
}

// Befehle zum Oeffnen und fuer Mitteilungen, je System. Rein aus Text gebaut, damit sie sich pruefen lassen.
object SystemBefehle {
    // Adresse im Standardbrowser, wenn AWT es nicht kann.
    fun browser(os: Os, adresse: String): List<List<String>> = when (os) {
        Os.MAC -> listOf(listOf("open", adresse))
        Os.WINDOWS -> listOf(listOf("rundll32", "url.dll,FileProtocolHandler", adresse))
        Os.LINUX -> listOf(listOf("xdg-open", adresse), listOf("gio", "open", adresse))
    }

    // Mitteilung am Mac ueber AppleScript. Titel und Text gehen als Argumente hinein, nie in den Skripttext.
    fun macMitteilung(titel: String, text: String): List<String> = listOf(
        "osascript",
        "-e", "on run argv",
        "-e", "display notification (item 1 of argv) with title (item 2 of argv)",
        "-e", "end run",
        text, titel,
    )
}

// Teile, die AWT anfassen. Nur aus main aufrufen, nie in Tests (die laufen ohne Bildschirm).
object DesktopIntegration {
    // Vor dem ersten AWT-Aufruf: Menueleiste oben am Bildschirmrand und Name im Dock, Hell oder Dunkel nach dem System.
    fun vorAwt(os: Os, anzeigename: String) {
        if (os == Os.MAC) {
            System.setProperty("apple.laf.useScreenMenuBar", "true")
            System.setProperty("apple.awt.application.name", anzeigename)
            System.setProperty("apple.awt.application.appearance", "system")
        }
    }

    // Fensterklasse unter X11 und XWayland. Die Taskleiste ordnet das Fenster ueber sie dem Starter zu
    // (StartupWMClass in der .desktop-Datei). Ohne Zugriff auf sun.awt.X11 bleibt der Vorgabewert, nichts bricht.
    fun linuxFensterklasse(os: Os, klasse: String) {
        if (os != Os.LINUX || java.awt.GraphicsEnvironment.isHeadless()) return
        runCatching {
            val t = java.awt.Toolkit.getDefaultToolkit()
            val f = t.javaClass.getDeclaredField("awtAppClassName")
            f.isAccessible = true
            f.set(t, klasse)
        }
    }

    // Dock- und Taskleistensymbol (wirkt, wo das System es zulaesst) und die Eintraege des Mac-Programmmenues.
    fun nachAwt(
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
                // Cmd+Q und „Beenden“ im Programmmenue laufen ueber denselben Weg wie das Schliessen des Fensters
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

    // Bildschirme in AWT-Einheiten; ohne Bildschirm (Tests, Server) leer.
    fun bildschirme(): List<Rectangle> = runCatching {
        if (java.awt.GraphicsEnvironment.isHeadless()) emptyList()
        else java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { it.defaultConfiguration.bounds }
    }.getOrDefault(emptyList())

    // Nutzbarer Bereich des Hauptbildschirms ohne Taskleiste und Dock.
    fun hauptBildschirm(): Rectangle? = runCatching {
        if (java.awt.GraphicsEnvironment.isHeadless()) return null
        val gc = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        val rand = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(gc)
        val b = gc.bounds
        Rectangle(b.x + rand.left, b.y + rand.top, b.width - rand.left - rand.right, b.height - rand.top - rand.bottom)
    }.getOrNull()
}
