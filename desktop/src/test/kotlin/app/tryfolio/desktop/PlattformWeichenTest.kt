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

// Weichen fuer Windows, macOS und Linux: ohne Fenster und ohne das jeweilige Betriebssystem pruefbar.
class PlattformWeichenTest {
    private fun tmp() = Files.createTempDirectory("tryfolio-weichen").toFile().also { it.deleteOnExit() }
    private val schirm = listOf(Rectangle(0, 0, 1920, 1080))

    @Test fun betriebssystemErkennen() {
        assertEquals(Os.WINDOWS, Os.erkennen("Windows 11"))
        assertEquals(Os.MAC, Os.erkennen("Mac OS X"))
        assertEquals(Os.MAC, Os.erkennen("Darwin"))
        assertEquals(Os.LINUX, Os.erkennen("Linux"))
        assertEquals(Os.LINUX, Os.erkennen(null))
        assertEquals(Os.LINUX, Os.erkennen("FreeBSD"))
    }

    @Test fun kuerzelStrgUndCmd() {
        // Mac: nur Cmd, Strg gehoert Emacs-Tasten im Textfeld
        assertTrue(Kuerzel.hauptTaste(Os.MAC, ctrl = false, meta = true))
        assertFalse(Kuerzel.hauptTaste(Os.MAC, ctrl = true, meta = false))
        // Windows und Linux: nur Strg, die Super-Taste bleibt dem System
        assertTrue(Kuerzel.hauptTaste(Os.WINDOWS, ctrl = true, meta = false))
        assertTrue(Kuerzel.hauptTaste(Os.LINUX, ctrl = true, meta = false))
        assertFalse(Kuerzel.hauptTaste(Os.LINUX, ctrl = false, meta = true))
        assertTrue(Kuerzel.fensterSchliessen(Os.MAC, meta = true))
        assertFalse(Kuerzel.fensterSchliessen(Os.LINUX, meta = true))
        assertTrue(Kuerzel.einstellungen(Os.MAC, meta = true))
        assertFalse(Kuerzel.einstellungen(Os.WINDOWS, meta = true))
    }

    @Test fun kuerzelAnzeige() {
        assertEquals("Suchen (Cmd+K)", Kuerzel.anzeigen(Os.MAC, "Suchen (Strg+K)"))
        assertEquals("Search (Cmd+K)", Kuerzel.anzeigen(Os.MAC, "Search (Ctrl+K)"))
        assertEquals("Suchen (Strg+K)", Kuerzel.anzeigen(Os.LINUX, "Suchen (Strg+K)"))
        assertEquals("Search (Ctrl+K)", Kuerzel.anzeigen(Os.WINDOWS, "Search (Ctrl+K)"))
    }

    @Test fun datenordnerJeSystem() {
        val home = tmp().path
        val win = Plattform.ordnerFuer("Windows 11", home, File(home, "Roaming").path, null)
        assertEquals(File(home, "Roaming").path, win.parent)
        assertTrue(win.name.startsWith("Tryfolio"))
        val winOhne = Plattform.ordnerFuer("Windows 10", home, null, null)
        // Der Windows-Pfad traegt auch auf anderen Systemen den umgekehrten Schraegstrich
        assertEquals("$home\\AppData\\Roaming", winOhne.parent)
        val mac = Plattform.ordnerFuer("Mac OS X", home, null, null)
        assertEquals(File(File(home, "Library"), "Application Support").path, mac.parent)
        assertTrue(mac.name.startsWith("Tryfolio"))
        val xdg = File(home, "daten").path
        val linuxXdg = Plattform.ordnerFuer("Linux", home, null, xdg)
        assertEquals(xdg, linuxXdg.parent)
        assertTrue(linuxXdg.name.startsWith("tryfolio"))
        val linux = Plattform.ordnerFuer("Linux", home, null, "  ")
        assertEquals(File(File(home, ".local"), "share").path, linux.parent)
    }

    @Test fun fensterLageSpeichernUndLaden() {
        val datei = File(tmp(), FensterMerker.DATEI)
        assertNull(FensterMerker.laden(datei, schirm))
        FensterMerker.speichern(datei, FensterLage(500, 800, 120, 60, false))
        val l = FensterMerker.laden(datei, schirm)!!
        assertEquals(500, l.breite); assertEquals(800, l.hoehe)
        assertEquals(120, l.x); assertEquals(60, l.y)
        assertFalse(l.maximiert)
        FensterMerker.speichern(datei, FensterLage(500, 800, 120, 60, true))
        assertTrue(FensterMerker.laden(datei, schirm)!!.maximiert)
        // Ohne Bildschirmliste (kein Fenstersystem) bleibt die Lage unveraendert
        assertEquals(120, FensterMerker.laden(datei, emptyList())!!.x)
    }

    @Test fun fensterAusserhalbDerBildschirme() {
        val datei = File(tmp(), FensterMerker.DATEI)
        // Zweiter Bildschirm abgesteckt: Position weg, Groesse bleibt
        FensterMerker.speichern(datei, FensterLage(500, 800, 2500, 100, false))
        val l = FensterMerker.laden(datei, schirm)!!
        assertNull(l.x); assertNull(l.y)
        assertEquals(500, l.breite)
        // Mit dem zweiten Bildschirm bleibt die Position
        val zwei = listOf(Rectangle(0, 0, 1920, 1080), Rectangle(1920, 0, 1920, 1080))
        assertEquals(2500, FensterMerker.laden(datei, zwei)!!.x)
        // Titelleiste knapp ausserhalb: nicht greifbar
        assertFalse(FensterMerker.sichtbar(1900, 10, 420, schirm))
        assertTrue(FensterMerker.sichtbar(1800, 10, 420, schirm))
        assertFalse(FensterMerker.sichtbar(100, -200, 420, schirm))
    }

    @Test fun fensterGroesseBegrenzt() {
        val klein = listOf(Rectangle(0, 0, 1366, 728))
        val l = FensterMerker.begrenzen(FensterLage(3000, 3000, 0, 0, false), klein)
        assertEquals(1366, l.breite); assertEquals(728, l.hoehe)
        val zuKlein = FensterMerker.begrenzen(FensterLage(100, 100, 0, 0, false), schirm)
        assertEquals(FensterMerker.MIN_BREITE, zuKlein.breite); assertEquals(FensterMerker.MIN_HOEHE, zuKlein.hoehe)
    }

    @Test fun beschaedigteDateiStartetMitStandard() {
        val datei = File(tmp(), FensterMerker.DATEI)
        datei.writeText("breite=abc\nhoehe=\n")
        assertNull(FensterMerker.laden(datei, schirm))
        datei.writeBytes(byteArrayOf(0, 1, 2, -1, -2))
        assertNull(FensterMerker.laden(datei, schirm))
    }

    @Test fun anfangsgroesse() {
        assertEquals(420 to 900, FensterMerker.anfangsgroesse(null))
        assertEquals(420 to 900, FensterMerker.anfangsgroesse(Rectangle(0, 0, 2560, 1400)))
        // Laptop mit 768 Zeilen abzueglich Leiste: 90 % der Hoehe
        val h = FensterMerker.anfangsgroesse(Rectangle(0, 0, 1366, 728)).second
        assertEquals((728 * 0.9).toInt(), h)
        assertNotNull(h)
    }

    @Test fun einzelInstanz() {
        val datei = File(tmp(), "tryfolio.lock")
        val a = EinzelInstanzSperre(datei)
        val b = EinzelInstanzSperre(datei)
        assertTrue(a.sperren())
        assertTrue("zweimal sperren ist unschaedlich", a.sperren())
        assertFalse("zweite Instanz muss scheitern", b.sperren())
        a.freigeben()
        assertTrue("nach dem Freigeben geht es wieder", b.sperren())
        b.freigeben()
    }

    @Test fun systemBefehle() {
        assertEquals(listOf(listOf("open", "https://a.b")), SystemBefehle.browser(Os.MAC, "https://a.b"))
        assertEquals("xdg-open", SystemBefehle.browser(Os.LINUX, "https://a.b").first().first())
        assertEquals("rundll32", SystemBefehle.browser(Os.WINDOWS, "https://a.b").first().first())
        // Titel und Text mit Anfuehrungszeichen gehen nur als Argumente hinein, nie in den Skripttext
        val b = SystemBefehle.macMitteilung("Titel \"x\"", "Text \" & do shell script \"id\"")
        assertEquals("osascript", b.first())
        assertEquals("Text \" & do shell script \"id\"", b[b.size - 2])
        assertEquals("Titel \"x\"", b.last())
        assertFalse(b.filterIndexed { i, _ -> i in 1..6 }.any { "do shell script" in it })
    }
}
