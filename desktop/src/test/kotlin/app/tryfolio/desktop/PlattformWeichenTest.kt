package app.tryfolio.desktop

import app.tryfolio.plattform.Plattform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Rectangle
import java.io.File
import java.nio.file.Files

// Switches for Windows, macOS and Linux: testable without a window and without the respective operating system.
class PlattformWeichenTest {
    private fun syncTempFolder() = Files.createTempDirectory("tryfolio-weichen").toFile().also { it.deleteOnExit() }
    private val schirm = listOf(Rectangle(0, 0, 1920, 1080))

    @Test fun detectOperatingSystem() {
        assertEquals(Os.WINDOWS, Os.recognize("Windows 11"))
        assertEquals(Os.MAC, Os.recognize("Mac OS X"))
        assertEquals(Os.MAC, Os.recognize("Darwin"))
        assertEquals(Os.LINUX, Os.recognize("Linux"))
        assertEquals(Os.LINUX, Os.recognize(null))
        assertEquals(Os.LINUX, Os.recognize("FreeBSD"))
    }

    @Test fun shortcutCtrlAndCmd() {
        // Mac: only Cmd, Strg belongs to Emacs keys in the text field
        assertTrue(Kuerzel.primaryModifierPressed(Os.MAC, ctrl = false, meta = true))
        assertFalse(Kuerzel.primaryModifierPressed(Os.MAC, ctrl = true, meta = false))
        // Windows and Linux: only Strg, the Super key is left to the system
        assertTrue(Kuerzel.primaryModifierPressed(Os.WINDOWS, ctrl = true, meta = false))
        assertTrue(Kuerzel.primaryModifierPressed(Os.LINUX, ctrl = true, meta = false))
        assertFalse(Kuerzel.primaryModifierPressed(Os.LINUX, ctrl = false, meta = true))
        assertTrue(Kuerzel.closesWindow(Os.MAC, meta = true))
        assertFalse(Kuerzel.closesWindow(Os.LINUX, meta = true))
        assertTrue(Kuerzel.opensSettings(Os.MAC, meta = true))
        assertFalse(Kuerzel.opensSettings(Os.WINDOWS, meta = true))
    }

    @Test fun shortcutDisplay() {
        assertEquals("Suchen (Cmd+K)", Kuerzel.shortcutLabel(Os.MAC, "Suchen (Strg+K)"))
        assertEquals("Search (Cmd+K)", Kuerzel.shortcutLabel(Os.MAC, "Search (Ctrl+K)"))
        assertEquals("Suchen (Strg+K)", Kuerzel.shortcutLabel(Os.LINUX, "Suchen (Strg+K)"))
        assertEquals("Search (Ctrl+K)", Kuerzel.shortcutLabel(Os.WINDOWS, "Search (Ctrl+K)"))
    }

    @Test fun dataFolderPerSystem() {
        val home = syncTempFolder().path
        val win = Plattform.dataDirFor("Windows 11", home, File(home, "Roaming").path, null)
        assertEquals(File(home, "Roaming").path, win.parent)
        assertTrue(win.name.startsWith("Tryfolio"))
        val winOhne = Plattform.dataDirFor("Windows 10", home, null, null)
        // The Windows path carries the backslash on other systems too
        assertEquals("$home\\AppData\\Roaming", winOhne.parent)
        val mac = Plattform.dataDirFor("Mac OS X", home, null, null)
        assertEquals(File(File(home, "Library"), "Application Support").path, mac.parent)
        assertTrue(mac.name.startsWith("Tryfolio"))
        val xdg = File(home, "daten").path
        val linuxXdg = Plattform.dataDirFor("Linux", home, null, xdg)
        assertEquals(xdg, linuxXdg.parent)
        assertTrue(linuxXdg.name.startsWith("tryfolio"))
        val linux = Plattform.dataDirFor("Linux", home, null, "  ")
        assertEquals(File(File(home, ".local"), "share").path, linux.parent)
    }

    @Test fun saveAndLoadWindowPlacement() {
        val datei = File(syncTempFolder(), FensterMerker.DATEI)
        assertNull(FensterMerker.loadFrom(datei, schirm))
        FensterMerker.persist(datei, FensterLage(500, 800, 120, 60, false))
        val l = FensterMerker.loadFrom(datei, schirm)!!
        assertEquals(500, l.breite); assertEquals(800, l.hoehe)
        assertEquals(120, l.x); assertEquals(60, l.y)
        assertFalse(l.maximiert)
        FensterMerker.persist(datei, FensterLage(500, 800, 120, 60, true))
        assertTrue(FensterMerker.loadFrom(datei, schirm)!!.maximiert)
        // Without a screen list (no window system) the position stays unchanged
        assertEquals(120, FensterMerker.loadFrom(datei, emptyList())!!.x)
    }

    @Test fun windowOutsideScreens() {
        val datei = File(syncTempFolder(), FensterMerker.DATEI)
        // Second screen unplugged: position gone, size stays
        FensterMerker.persist(datei, FensterLage(500, 800, 2500, 100, false))
        val l = FensterMerker.loadFrom(datei, schirm)!!
        assertNull(l.x); assertNull(l.y)
        assertEquals(500, l.breite)
        // With the second screen the position stays
        val zwei = listOf(Rectangle(0, 0, 1920, 1080), Rectangle(1920, 0, 1920, 1080))
        assertEquals(2500, FensterMerker.loadFrom(datei, zwei)!!.x)
        // Title bar just outside: cannot be grabbed
        assertFalse(FensterMerker.isShown(1900, 10, 420, schirm))
        assertTrue(FensterMerker.isShown(1800, 10, 420, schirm))
        assertFalse(FensterMerker.isShown(100, -200, 420, schirm))
    }

    @Test fun windowSizeIsBounded() {
        val klein = listOf(Rectangle(0, 0, 1366, 728))
        val l = FensterMerker.clampValue(FensterLage(3000, 3000, 0, 0, false), klein)
        assertEquals(1366, l.breite); assertEquals(728, l.hoehe)
        val zuKlein = FensterMerker.clampValue(FensterLage(100, 100, 0, 0, false), schirm)
        assertEquals(FensterMerker.MIN_BREITE, zuKlein.breite); assertEquals(FensterMerker.MIN_HOEHE, zuKlein.hoehe)
    }

    @Test fun damagedFileStartsWithDefaults() {
        val datei = File(syncTempFolder(), FensterMerker.DATEI)
        datei.writeText("breite=abc\nhoehe=\n")
        assertNull(FensterMerker.loadFrom(datei, schirm))
        datei.writeBytes(byteArrayOf(0, 1, 2, -1, -2))
        assertNull(FensterMerker.loadFrom(datei, schirm))
    }

    @Test fun initialWindowSize() {
        assertEquals(420 to 900, FensterMerker.initialWindowSize(null))
        assertEquals(420 to 900, FensterMerker.initialWindowSize(Rectangle(0, 0, 2560, 1400)))
        // Laptop with 768 lines minus the bar: 90 % of the height
        val h = FensterMerker.initialWindowSize(Rectangle(0, 0, 1366, 728)).second
        assertEquals((728 * 0.9).toInt(), h)
        assertNotNull(h)
    }

    @Test fun singleInstance() {
        val datei = File(syncTempFolder(), "tryfolio.lock")
        val a = EinzelInstanzSperre(datei)
        val b = EinzelInstanzSperre(datei)
        assertTrue(a.shouldBlock())
        assertTrue("zweimal sperren ist unschaedlich", a.shouldBlock())
        assertFalse("zweite Instanz muss scheitern", b.shouldBlock())
        a.removeProtection()
        assertTrue("nach dem Freigeben geht es wieder", b.shouldBlock())
        b.removeProtection()
    }

    @Test fun systemCommands() {
        assertEquals(listOf(listOf("open", "https://a.b")), SystemBefehle.browser(Os.MAC, "https://a.b"))
        assertEquals("xdg-open", SystemBefehle.browser(Os.LINUX, "https://a.b").first().first())
        assertEquals("rundll32", SystemBefehle.browser(Os.WINDOWS, "https://a.b").first().first())
        // Title and text with quotation marks go in only as arguments, never into the script text
        val b = SystemBefehle.macNotificationCommand("Titel \"x\"", "Text \" & do shell script \"id\"")
        assertEquals("osascript", b.first())
        assertEquals("Text \" & do shell script \"id\"", b[b.size - 2])
        assertEquals("Titel \"x\"", b.last())
        assertFalse(b.filterIndexed { i, _ -> i in 1..6 }.any { "do shell script" in it })
    }
}
