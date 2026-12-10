package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

// Netz als SVG: gueltiges XML, Anzahl der Kaesten und Kanten, Escaping, Strichelung, viewBox, Dateiname, Logo als PNG.
class Fassung080NetzSvgTest {

    private fun parse(svg: String): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(ByteArrayInputStream(svg.encodeToByteArray()))

    private fun mitKlasse(d: Document, tag: String, klasse: String): List<Element> {
        val l = d.getElementsByTagName(tag)
        return (0 until l.length).map { l.item(it) as Element }.filter { it.getAttribute("class") == klasse }
    }

    private fun netz(logo: String? = null): SvgNetz {
        val rot = Color(0xFFD9648A)
        val formen = listOf(
            SvgLinie(100f, 50f, 300f, 50f, Color(0xFF5B95FF), 3.2f, null, "kante"),
            SvgDreieck(300f, 50f, 278f, 59.9f, 278f, 40.1f, Color(0xFF5B95FF), "pfeil"),
            SvgLinie(100f, 120f, 300f, 120f, Color(0xFFE5883A).copy(alpha = 0.35f), 3.2f, SvgStrich(20f, 14f), "kante"),
            SvgRechteck(40f, 30f, 120f, 40f, 20f, Color(0xFF3366FF), klasse = "kasten"),
            SvgRechteck(
                240f, 100f, 140f, 40f, 20f, Color(0xFF222222), rand = Color.Gray.copy(alpha = 0.7f), randBreite = 2.4f,
                randStrich = SvgStrich(10f, 8f), klasse = "kasten",
            ),
            SvgText(
                listOf(SvgZeile("Tom & Jerry <Holding> \"A\"", 50f, 55f), SvgZeile("Zeile 2 'x'", 50f, 70f)),
                28f, 500, Color.White, klasse = "name",
            ),
            SvgRechteck(150f, 60f, 60f, 24f, 12f, Color(0xFF111111).copy(alpha = 0.92f), rand = rot.copy(alpha = 0.7f), randBreite = 2f, klasse = "marke"),
        ) + (if (logo != null) listOf(SvgBild(70f, 50f, 26f, logo)) else emptyList())
        return SvgNetz(30f, 20f, 390f, 150f, 2f, Color(0xFF101010), formen)
    }

    @Test
    fun gueltigesXmlMitKastenUndKanten() {
        val svg = svgSchreiben(netz())
        val d = parse(svg)
        assertEquals("svg", d.documentElement.tagName)
        assertEquals(2, mitKlasse(d, "rect", "kasten").size)
        assertEquals(2, mitKlasse(d, "line", "kante").size)
        assertEquals(1, mitKlasse(d, "rect", "marke").size)
        assertEquals(1, mitKlasse(d, "polygon", "pfeil").size)
    }

    @Test
    fun viewBoxUmfasstNetzMitRand() {
        val d = parse(svgSchreiben(netz()))
        // Rand 24 * Dichte 2 = 48
        assertEquals("-18 -28 456 226", d.documentElement.getAttribute("viewBox"))
        assertEquals("228", d.documentElement.getAttribute("width"))
        assertEquals("113", d.documentElement.getAttribute("height"))
    }

    @Test
    fun sonderzeichenSindMaskiert() {
        val svg = svgSchreiben(netz())
        assertTrue(svg.contains("Tom &amp; Jerry &lt;Holding&gt; &quot;A&quot;"))
        assertTrue(svg.contains("Zeile 2 &apos;x&apos;"))
        val d = parse(svg)
        val t = mitKlasse(d, "text", "name").single()
        assertEquals("Tom & Jerry <Holding> \"A\"", t.getElementsByTagName("tspan").item(0).textContent)
        assertEquals(2, t.getElementsByTagName("tspan").length)
    }

    @Test
    fun steuerzeichenFallenWeg() {
        val n = SvgNetz(0f, 0f, 10f, 10f, 1f, Color.White, listOf(SvgText(listOf(SvgZeile("a\u0001b\u0000c", 0f, 5f)), 12f, 400, Color.Black)))
        val d = parse(svgSchreiben(n))
        assertEquals("abc", d.getElementsByTagName("tspan").item(0).textContent)
    }

    @Test
    fun strichelungNurBeiAbsicht() {
        val d = parse(svgSchreiben(netz()))
        val kanten = mitKlasse(d, "line", "kante")
        assertEquals("", kanten[0].getAttribute("stroke-dasharray"))
        assertEquals("20 14", kanten[1].getAttribute("stroke-dasharray"))
        assertEquals(0.35, kanten[1].getAttribute("stroke-opacity").toDouble(), 0.01)
        val kaesten = mitKlasse(d, "rect", "kasten")
        assertEquals("", kaesten[0].getAttribute("stroke-dasharray"))
        assertEquals("10 8", kaesten[1].getAttribute("stroke-dasharray"))
        assertEquals(0.7, kaesten[1].getAttribute("stroke-opacity").toDouble(), 0.01)
    }

    @Test
    fun farbenUndZahlen() {
        val svg = svgSchreiben(netz())
        assertTrue(svg.contains("stroke=\"#5b95ff\""))
        assertTrue(svg.contains("points=\"300,50 278,59.9 278,40.1\""))
        assertFalse(svg.contains("E-"))
        assertFalse(svg.contains("NaN"))
    }

    @Test
    fun dateiname() {
        assertEquals("tryfolio-netz-nvidia-2026-11-13.svg", netzSvgDateiname("Nvidia", "2026-11-13"))
        assertEquals("tryfolio-netz-ki-kreislaeufe-2026-11-13.svg", netzSvgDateiname("KI-Kreisläufe", "2026-11-13"))
        assertEquals("tryfolio-netz-novo-nordisk-a-s-2026-11-13.svg", netzSvgDateiname("Novo Nordisk A/S", "2026-11-13"))
        assertEquals("tryfolio-netz-netz-2026-11-13.svg", netzSvgDateiname("///", "2026-11-13"))
    }

    // Kleiner PNG-Leser fuer den Test (javax.imageio fehlt in den Android-Unit-Tests): Farbtyp 2/6, 8 Bit, Filter 0
    private class Png(val width: Int, val height: Int, val px: IntArray) { fun getRGB(x: Int, y: Int) = px[y * width + x] }

    private fun png(adresse: String): Png {
        val b = Base64.getDecoder().decode(adresse.removePrefix("data:image/png;base64,"))
        fun u32(i: Int) = ((b[i].toInt() and 255) shl 24) or ((b[i + 1].toInt() and 255) shl 16) or ((b[i + 2].toInt() and 255) shl 8) or (b[i + 3].toInt() and 255)
        assertEquals(0x89.toByte(), b[0])
        var i = 8; var w = 0; var h = 0; var typ = 0
        val idat = java.io.ByteArrayOutputStream()
        while (i < b.size) {
            val len = u32(i); val art = String(b, i + 4, 4, Charsets.US_ASCII)
            if (art == "IHDR") { w = u32(i + 8); h = u32(i + 12); assertEquals(8, b[i + 16].toInt()); typ = b[i + 17].toInt() }
            if (art == "IDAT") idat.write(b, i + 8, len)
            i += 12 + len
        }
        val n = if (typ == 6) 4 else 3
        val roh = java.util.zip.InflaterInputStream(ByteArrayInputStream(idat.toByteArray())).readBytes()
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val z = y * (1 + w * n)
            assertEquals(0, roh[z].toInt())
            for (x in 0 until w) {
                val o = z + 1 + x * n
                val a = if (n == 4) roh[o + 3].toInt() and 255 else 255
                px[y * w + x] = (a shl 24) or ((roh[o].toInt() and 255) shl 16) or ((roh[o + 1].toInt() and 255) shl 8) or (roh[o + 2].toInt() and 255)
            }
        }
        return Png(w, h, px)
    }

    @Test
    fun logoAlsPngImKreis() {
        val px = IntArray(4 * 3) { if (it % 2 == 0) 0xFFFF0000.toInt() else 0x8000FF00.toInt() }
        val adresse = logoDatenAdresse(LogoFeld(4, 3, px))
        assertTrue(adresse.startsWith("data:image/png;base64,"))
        val bild = png(adresse)
        assertNotNull(bild)
        assertEquals(4, bild.width)
        assertEquals(3, bild.height)
        assertEquals(0xFFFF0000.toInt(), bild.getRGB(0, 0))
        assertEquals(0x8000FF00.toInt(), bild.getRGB(1, 0))

        // Deckende Pixel als RGB
        val rgb = logoDatenAdresse(LogoFeld(2, 2, IntArray(4) { 0xFF0000FF.toInt() }))
        val b2 = png(rgb)
        assertEquals(0xFF0000FF.toInt(), b2.getRGB(1, 1))

        val d = parse(svgSchreiben(netz(adresse)))
        assertEquals(1, d.getElementsByTagName("clipPath").length)
        val img = d.getElementsByTagName("image").item(0) as Element
        assertEquals(adresse, img.getAttributeNS("http://www.w3.org/1999/xlink", "href"))
        assertEquals("url(#logo0)", img.getAttribute("clip-path"))
    }

    @Test
    fun grossesLogoUeberMehrereDeflateBloecke() {
        val breite = 300; val hoehe = 100
        val px = IntArray(breite * hoehe) { (it * 2654435761L).toInt() or 0xFF000000.toInt() }
        val adresse = logoDatenAdresse(LogoFeld(breite, hoehe, px))
        val bild = png(adresse)
        assertEquals(breite, bild.width)
        assertEquals(px[12345], bild.getRGB(12345 % breite, 12345 / breite))
    }
}
