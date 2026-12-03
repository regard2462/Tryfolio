package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Nachgezeichnetes, markenneutrales Motiv: weisse Flaeche, dunkler blauer Rahmen mit Luecken in zwei Ecken, eine Kante des
// Rahmens orange. Auf dunklem Grund durfte nur ein weisses Quadrat uebrig bleiben (alles Dunkle einfarbig gefaerbt).
class Fassung598LogoMehrfarbigTest {
    private val weiss = 0xFFFFFFFF.toInt()
    private val blau = 0xFF0A2A5A.toInt()
    private val orange = 0xFFFF7A1A.toInt()
    private val n = 120

    private fun alpha(p: Int) = (p ushr 24) and 0xFF
    private fun hell(p: Int) = (0.2126 * ((p shr 16) and 0xFF) + 0.7152 * ((p shr 8) and 0xFF) + 0.0722 * (p and 0xFF)) / 255.0

    private fun motiv(mitOrange: Boolean = true): IntArray = IntArray(n * n) { i ->
        val x = i % n; val y = i / n
        val aussen = x in 30..89 && y in 30..89
        val innen = x in 38..81 && y in 38..81
        val rahmen = aussen && !innen
        // Luecken oben links und unten rechts
        val luecke = (x in 30..45 && y in 30..37) || (x in 74..89 && y in 82..89)
        val orangeKante = mitOrange && rahmen && !luecke && ((y in 30..37 && x >= 56) || (x in 82..89 && y <= 60))
        if (orangeKante) orange else if (rahmen && !luecke) blau else weiss
    }

    @Test fun rahmenBleibtMitInnenUndAussenFrei() {
        val px = motiv()
        val frei = LogoFreistellen.freistellen(px, n, n)
        assertEquals(0, alpha(frei[60 * n + 60]))        // Mitte (weisse Flaeche im Rahmen) durchsichtig
        assertEquals(0, alpha(frei[5 * n + 5]))          // Aussenrand durchsichtig
        assertEquals(255, alpha(frei[60 * n + 33]))      // blaue Seite bleibt deckend
        assertEquals(blau, frei[60 * n + 33])
        assertEquals(orange, frei[33 * n + 70])          // orange Kante bleibt deckend und unveraendert
    }

    @Test fun alteUndNeueLochregelZeichnenDenRahmenGleich() {
        val px = motiv()
        val neu = LogoFreistellen.freistellen(px, n, n)
        val ohneLochregel = LogoFreistellen.freistellen(px, n, n, lochAnteil = 0.0)
        for (i in px.indices) if (px[i] != weiss) assertEquals("Pixel $i", alpha(ohneLochregel[i]), alpha(neu[i]))
    }

    @Test fun schwarzWeissMaskeBehaeltDenRahmen() {
        val px = motiv()
        val maske = LogoFreistellen.tinteMaske(px, n, n, LogoFreistellen.randfarbe(px, n, n))
        assertTrue(alpha(maske[60 * n + 33]) > 200)
        assertTrue(alpha(maske[33 * n + 70]) > 200)
        assertTrue(alpha(maske[60 * n + 60]) < 20)
    }

    @Test fun dunkleTeileWerdenHellBuntBleibt() {
        val frei = LogoFreistellen.freistellen(motiv(), n, n)
        val dunkel = LogoFreistellen.dunkleAufhellen(frei)
        assertNotNull(dunkel)
        assertTrue(hell(dunkel!![60 * n + 33]) > 0.9)    // blau wird hell
        assertEquals(255, alpha(dunkel[60 * n + 33]))
        assertEquals(orange, dunkel[33 * n + 70])        // orange bleibt
        assertEquals(0, alpha(dunkel[60 * n + 60]))      // Durchsichtiges bleibt durchsichtig
    }

    @Test fun einfarbigDunklesZeichenBrauchtKeineZweiteFassung() {
        val frei = LogoFreistellen.freistellen(motiv(mitOrange = false), n, n)
        assertNull(LogoFreistellen.dunkleAufhellen(frei))
    }

    @Test fun nurBuntesZeichenBrauchtKeineZweiteFassung() {
        val px = IntArray(n * n) { i -> if (i % n in 40..80 && i / n in 40..80) orange else weiss }
        assertNull(LogoFreistellen.dunkleAufhellen(LogoFreistellen.freistellen(px, n, n)))
    }
}
