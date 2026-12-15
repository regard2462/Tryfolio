package app.tryfolio.engine

import app.tryfolio.ui.LogoPlatte
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Speicherlogik der Logo-Platte ohne Netz: Obergrenze, Ablauf, Nachpruefung, Sperre nach Fehlschlag.
class Fassung084LogoPlatteTest {
    private fun ordner(): File = Files.createTempDirectory("logoplatte").toFile().also { it.deleteOnExit() }
    private fun bild(n: Int, fuell: Int = 7) = ByteArray(n) { (fuell + it % 3).toByte() }

    @Test fun fassung084SpeichernUndHolen() {
        val dir = ordner()
        val p = LogoPlatte(dir, uhr = { 1_000L })
        assertNull(p.holen("https://a/x.png"))
        val b = bild(500)
        p.speichern("https://a/x.png", b)
        val t = p.holen("https://a/x.png")
        assertNotNull(t)
        assertArrayEquals(b, t!!.bytes)
        assertFalse(t.nachpruefen)
        // andere Adresse bleibt leer
        assertNull(p.holen("https://a/y.png"))
        // eine neue Platte im selben Ordner (zweiter Appstart) findet das Logo
        assertArrayEquals(b, LogoPlatte(dir, uhr = { 2_000L }).holen("https://a/x.png")!!.bytes)
    }

    @Test fun fassung084AblaufUndNachpruefung() {
        val dir = ordner()
        var jetzt = 0L
        val p = LogoPlatte(dir, ablaufMs = 10_000, nachpruefungMs = 4_000, uhr = { jetzt })
        p.speichern("u", bild(100))
        jetzt = 3_000
        assertFalse(p.holen("u")!!.nachpruefen)
        jetzt = 5_000
        assertTrue(p.holen("u")!!.nachpruefen)
        jetzt = 10_001
        assertNull(p.holen("u"))
        // abgelaufene Datei ist weg
        assertEquals(0, dir.listFiles()!!.count { it.name.endsWith(".l") })
        // erneut gespeichert gilt wieder als frisch
        p.speichern("u", bild(100))
        assertFalse(p.holen("u")!!.nachpruefen)
    }

    @Test fun fassung084ObergrenzeWirftAeltesteZuerstHinaus() {
        val dir = ordner()
        var jetzt = 1_000L
        // je Eintrag 1000 Byte plus 8 Kopf, Grenze knapp ueber drei Eintraegen
        val p = LogoPlatte(dir, maxBytes = 3_100, uhr = { jetzt })
        for (n in 1..3) { jetzt += 10; p.speichern("u$n", bild(1000, n)) }
        assertTrue(p.groesseBytes() <= 3_100)
        // u1 wird benutzt und ist damit nicht mehr der aelteste
        jetzt += 10
        assertNotNull(p.holen("u1"))
        jetzt += 10
        p.speichern("u4", bild(1000, 9))
        assertTrue(p.groesseBytes() <= 3_100)
        assertNotNull(p.holen("u1"))
        assertNull(p.holen("u2"))
        assertNotNull(p.holen("u4"))
    }

    @Test fun fassung084AufraeumenKuerztAufDieGrenze() {
        val dir = ordner()
        var jetzt = 1_000L
        val gross = LogoPlatte(dir, maxBytes = 10_000_000, uhr = { jetzt })
        for (n in 1..10) { jetzt += 10; gross.speichern("u$n", bild(1000, n)) }
        val klein = LogoPlatte(dir, maxBytes = 5_000, uhr = { jetzt })
        klein.aufraeumen()
        assertTrue(klein.groesseBytes() <= 5_000)
        // die neuesten bleiben
        assertNotNull(klein.holen("u10"))
        assertNull(klein.holen("u1"))
    }

    @Test fun fassung084FehlschlagSperrtKurz() {
        val dir = ordner()
        var jetzt = 0L
        val p = LogoPlatte(dir, fehlerSperreMs = 6_000, uhr = { jetzt })
        assertFalse(p.gesperrt("bad"))
        p.fehlschlag("bad")
        assertTrue(p.gesperrt("bad"))
        jetzt = 5_999
        assertTrue(p.gesperrt("bad"))
        jetzt = 6_000
        assertFalse(p.gesperrt("bad"))
        // Sperre nach Ablauf weg, neue Abfrage erlaubt
        assertEquals(0, dir.listFiles()!!.count { it.name.endsWith(".f") })
        // Ein spaeter gespeichertes Bild hebt die Sperre auf
        p.fehlschlag("bad")
        p.speichern("bad", bild(50))
        assertFalse(p.gesperrt("bad"))
        assertNotNull(p.holen("bad"))
    }

    @Test fun fassung084LeereUndZuGrosseBilderBleibenDraussen() {
        val p = LogoPlatte(ordner(), uhr = { 1L })
        p.speichern("leer", ByteArray(0))
        p.speichern("riesig", ByteArray(LogoPlatte.MAX_EINZEL + 1))
        assertNull(p.holen("leer"))
        assertNull(p.holen("riesig"))
        assertEquals(0L, p.groesseBytes())
    }

    @Test fun fassung084KennungVerschiedenProAdresse() {
        assertNotEquals(LogoPlatte.kennung("https://a/x.png"), LogoPlatte.kennung("https://a/x.jpg"))
        assertEquals(LogoPlatte.kennung("https://a/x.png"), LogoPlatte.kennung("https://a/x.png"))
        assertEquals(32, LogoPlatte.kennung("x").length)
    }
}
