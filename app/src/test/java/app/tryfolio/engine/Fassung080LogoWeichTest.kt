package app.tryfolio.engine

import app.tryfolio.ui.LogoLru
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

// Fassung 0.80: weiche Kanten beim Freistellen und bei Schwarz-weiss (lineare Entmischung statt harter Schwelle).
class Fassung080LogoWeichTest {

    private val weiss = 0xFFFFFFFF.toInt()
    private val schwarz = 0xFF000000.toInt()
    private val g = 40

    private fun grau(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    // Schwarze Scheibe mit Radius r auf Weiss, Kanten wie in einer Vorlage geglaettet (4 mal 4 Teilproben je Pixel)
    private fun scheibe(r: Double, loch: Double = 0.0): IntArray = IntArray(g * g) { i ->
        val x = i % g; val y = i / g
        var c = 0
        for (sy in 0 until 4) for (sx in 0 until 4) {
            val px = x + (sx + 0.5) / 4 - g / 2.0; val py = y + (sy + 0.5) / 4 - g / 2.0
            val d2 = px * px + py * py
            if (d2 <= r * r && d2 >= loch * loch) c++
        }
        grau(255 - 255 * c / 16)
    }

    // Schwarzer Streifen quer durchs Bild (kein Plaettchen), Kanten geglaettet
    private fun streifen(): IntArray = IntArray(g * g) { i ->
        val x = i % g; val y = i / g
        var c = 0
        for (sy in 0 until 4) for (sx in 0 until 4) {
            val d = abs((x + (sx + 0.5) / 4) - (y + (sy + 0.5) / 4)) / sqrt(2.0)
            if (d <= 3.0) c++
        }
        grau(255 - 255 * c / 16)
    }

    private fun a(p: Int) = p ushr 24

    @Test fun Fassung080WeicheKanteBleibtErhalten() {
        val aus = LogoFreistellen.freistellen(scheibe(12.0), g, g)
        assertEquals(0, a(aus[0]))
        assertEquals(schwarz, aus[(g / 2) * g + g / 2])
        // Zwischenwerte in der Deckkraft: die Kantenglaettung der Vorlage ist da
        assertTrue(aus.count { a(it) in 1..254 } >= 20)
        // Teiltransparente Pixel sind reines Schwarz, kein graues oder weisses Restband der Flaeche
        for (p in aus) if (a(p) in 1..255) assertEquals("Farbe bei Deckkraft ${a(p)}", 0, p and 0xFFFFFF)
    }

    @Test fun Fassung080DeckkraftFolgtDemMischanteil() {
        val px = IntArray(g * g) { weiss }
        for (y in 10..29) for (x in 10..29) px[y * g + x] = schwarz
        // Kantenpixel mit halber Deckung zwischen Flaeche und Zeichen
        px[20 * g + 9] = grau(128)
        val aus = LogoFreistellen.freistellen(px, g, g)
        assertTrue(a(aus[20 * g + 9]) in 90..160)
        assertEquals(0, aus[20 * g + 9] and 0xFFFFFF)
        // Pixel mit schwachem Anteil ist weniger deckend als das mit starkem
        px[22 * g + 9] = grau(200)
        val aus2 = LogoFreistellen.freistellen(px, g, g)
        assertTrue(a(aus2[22 * g + 9]) < a(aus2[20 * g + 9]))
    }

    @Test fun Fassung080WeisserRandMitSchwarzemZeichen() {
        val aus = LogoFreistellen.freistellen(scheibe(12.0), g, g)
        for ((x, y) in listOf(0 to 0, 39 to 0, 0 to 39, 39 to 39, 3 to 20, 20 to 3)) assertEquals(0, a(aus[y * g + x]))
        assertEquals(schwarz, aus[20 * g + 20])
        assertEquals(schwarz, aus[20 * g + 12])
    }

    @Test fun Fassung080InnereLoecherBleiben() {
        val px = scheibe(14.0, loch = 5.0)
        val aus = LogoFreistellen.freistellen(px, g, g)
        assertEquals(0, a(aus[0]))
        // Loch: nicht mit dem Rand verbunden, bleibt weiss und deckend
        assertEquals(weiss, aus[20 * g + 20])
        assertEquals(schwarz, aus[20 * g + 20 - 10])
    }

    @Test fun Fassung080UneinheitlicherRandBleibtUnveraendert() {
        val px = scheibe(12.0)
        for (y in 0 until g) for (x in 0 until 8) px[y * g + x] = grau(64)
        val kopie = px.copyOf()
        assertNull(LogoFreistellen.randfarbe(px, g, g))
        assertTrue(kopie.contentEquals(LogoFreistellen.freistellen(px, g, g)))
    }

    @Test fun Fassung080FarbigesZeichenBehaeltSeineFarbe() {
        val orange = 0xFFFF8800.toInt()
        val px = IntArray(g * g) { weiss }
        for (y in 10..29) for (x in 10..29) px[y * g + x] = orange
        // halb gemischte Kante: Orange zu 50 % ueber Weiss
        px[20 * g + 9] = 0xFFFFC480.toInt()
        val aus = LogoFreistellen.freistellen(px, g, g)
        assertEquals(orange, aus[20 * g + 20])
        val p = aus[20 * g + 9]
        assertTrue(a(p) in 1..254)
        // entmischt: wieder (fast) das reine Orange
        assertTrue(abs(((p shr 16) and 0xFF) - 0xFF) <= 2)
        assertTrue(abs(((p shr 8) and 0xFF) - 0x88) <= 6)
        assertTrue((p and 0xFF) <= 6)
    }

    @Test fun Fassung080SchwarzWeissMaskeKeepsWeicheKante() {
        val px = streifen()
        val m = LogoFreistellen.tinteMaske(px, g, g, weiss)
        assertEquals(255, a(m[20 * g + 20]))
        assertEquals(0, a(m[0 * g + 39]))
        // Zwischenwerte statt harter Stufen
        assertTrue(m.count { a(it) in 20..235 } >= 20)
        // Maske ist weiss, die Farbe kommt erst beim Zeichnen
        for (p in m) assertEquals(0xFFFFFF, p and 0xFFFFFF)
        // Deckkraft steigt mit dem Zeichenanteil: dunkleres Eingangspixel gibt deckendere Maske
        var geprueft = 0
        for (y in 0 until g) for (x in 0 until g) {
            val i = y * g + x
            val v = px[i] and 0xFF
            // Der Streifen hat an der Kante den Grauwert 96 (10 von 16 Teilproben), darum ein Bereich, der ihn einschliesst
            if (v in 80..175) { assertTrue(a(m[i]) in 60..200); geprueft++ }
        }
        assertTrue(geprueft > 0)
    }

    @Test fun Fassung080SchwarzWeissAusFlaecheHatGrauStufen() {
        val px = streifen()
        val sw = LogoFreistellen.schwarzWeiss(px, weiss)
        assertEquals(255, sw[0 * g + 39] and 0xFF)
        assertEquals(0, sw[20 * g + 20] and 0xFF)
        assertTrue(sw.count { (it and 0xFF) in 20..235 } >= 20)
        // gleichmaessig: R, G und B gleich, Deckkraft unveraendert
        for (p in sw) { assertEquals(p and 0xFF, (p shr 8) and 0xFF); assertEquals(0xFF, a(p)) }
    }

    @Test fun Fassung080SkalaIstDerMedianDesZeichens() {
        val px = IntArray(100) { weiss }
        for (i in 0 until 40) px[i] = schwarz
        // einzelne Kantenpixel verschieben den Median nicht
        px[50] = grau(128); px[51] = grau(150)
        assertEquals(255, LogoFreistellen.tintenSkala(px, weiss))
        val hell = IntArray(100) { weiss }
        for (i in 0 until 40) hell[i] = 0xFFC8C8FF.toInt()
        // blasses Zeichen (Abstand 55): Skala mindestens doppelte Toleranz, damit Rauschen nicht als Zeichen zaehlt
        assertEquals(80, LogoFreistellen.tintenSkala(hell, weiss))
        assertEquals(0.0, LogoFreistellen.tintenAnteil(0, 255), 0.0)
        assertEquals(1.0, LogoFreistellen.tintenAnteil(255, 255), 0.0)
        assertTrue(LogoFreistellen.tintenAnteil(128, 255) in 0.4..0.6)
    }

    @Test fun Fassung080ZwischenspeicherVerdraengtDasAelteste() {
        val c = LogoLru<String>(maxBytes = 25, maxEintraege = 10) { 10L }
        c.setzen("a", "A"); c.setzen("b", "B")
        assertNotNull(c.holen("a"))
        c.setzen("c", "C")
        // 30 Byte ueber dem Budget: b war am laengsten unbenutzt
        assertNull(c.holen("b"))
        assertEquals("A", c.holen("a"))
        assertEquals("C", c.holen("c"))
        val d = LogoLru<String>(maxBytes = 1000, maxEintraege = 2) { 1L }
        d.setzen("x", "1"); d.setzen("y", "2"); d.setzen("z", "3")
        assertNull(d.holen("x"))
        assertEquals("3", d.holen("z"))
    }
}
