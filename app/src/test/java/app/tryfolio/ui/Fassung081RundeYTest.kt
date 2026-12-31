package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import app.tryfolio.data.Lang
import app.tryfolio.engine.BildExporte
import app.tryfolio.engine.ExportSchrift
import app.tryfolio.engine.ExportSeite
import app.tryfolio.engine.Konzern
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.OrgGrafik.KnotenArt
import app.tryfolio.engine.SeitenAusrichtung
import app.tryfolio.engine.SeitenText
import app.tryfolio.engine.Struktur
import app.tryfolio.engine.StrukturRegeln
import app.tryfolio.i18n.BildExportRundeTexte
import app.tryfolio.i18n.GrafikRahmenTexte
import app.tryfolio.i18n.I18n
import app.tryfolio.market.Antwortgrenze
import app.tryfolio.market.KonzernQuellen
import app.tryfolio.market.SecInsider
import app.tryfolio.market.WikidataAnspruch
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element

// Round 14, implementer Y: diagram exports. No text in the SVG lies on another (text width estimated), frame with title, timestamp,
// source and legend, portfolio and heatmap image, memory protection of the Wikidata fetches, persons of the management.
class Fassung081RundeYTest {

    @Before
    fun inGerman() { I18n.lang = Lang.DE }

    // ---- Estimating the text frames in the SVG

    private class Box(val text: String, val x0: Float, val x1: Float, val y0: Float, val y1: Float)

    private fun textBoxes(svg: String): List<Box> {
        val d = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(svg.encodeToByteArray()))
        val liste = d.getElementsByTagName("text")
        val aus = ArrayList<Box>()
        for (i in 0 until liste.length) {
            val t = liste.item(i) as Element
            val groesse = t.getAttribute("font-size").toFloat()
            val gewicht = t.getAttribute("font-weight").toIntOrNull() ?: 400
            val anker = t.getAttribute("text-anchor")
            val zeilen = t.getElementsByTagName("tspan")
            for (j in 0 until zeilen.length) {
                val z = zeilen.item(j) as Element
                val x = z.getAttribute("x").toFloat()
                val y = z.getAttribute("y").toFloat()
                val text = z.textContent
                val b = SvgSchrift.breadthOf(text, groesse, gewicht)
                val x0 = when (anker) { "middle" -> x - b / 2f; "end" -> x - b; else -> x }
                aus += Box(text, x0, x0 + b, y - groesse * 0.8f, y + groesse * 0.2f)
            }
        }
        return aus
    }

    // Pairs of texts whose frames overlap (touching at the edge does not count)
    private fun overlapsOf(svg: String): List<String> {
        val b = textBoxes(svg)
        val aus = ArrayList<String>()
        for (i in b.indices) for (j in i + 1 until b.size) {
            val a = b[i]; val c = b[j]
            if (min(a.x1, c.x1) - max(a.x0, c.x0) > 0.5f && min(a.y1, c.y1) - max(a.y0, c.y0) > 0.5f) aus += "\"${a.text}\" und \"${c.text}\""
        }
        return aus
    }

    private fun sampleColors() = ZFarben(
        Color(0xFFEEEEEE), Color(0xFF1E1E1E), Color(0xFF777777), Color(0xFF999999), Color(0xFF3FB950), Color(0xFFE5883A), Color(0xFFF85149),
        Color(0xFF5B95FF), Color(0xFF2A2A2A), Color(0xFF001133), Color(0xFF101010),
    )

    // ---- Box sizes with estimated font (density as on a phone)

    private val dichte = 2.625f

    private fun testBox(n: OrgGrafik.Knoten): OrgInhalt {
        val px = 10f * dichte; val py = 7f * dichte
        val reserve = if (n.art == KnotenArt.GRUPPE) 26f * dichte else 0f
        val maxInnen = 200f * dichte - 2f * px - reserve
        val texte = ArrayList<OrgTextEl>()
        var y = py
        var breit = 0f
        fun add(text: String, groesse: Float, gewicht: Int, rolle: OrgRolle) {
            val zl = SvgSchrift.wrapText(text, groesse, gewicht, maxInnen)
            val zh = groesse * 1.25f
            texte += OrgTextEl(px, y, null, zl.mapIndexed { i, z -> SvgZeile(z, 0f, i * zh + groesse) }, groesse, gewicht, rolle)
            breit = max(breit, px + (zl.maxOfOrNull { SvgSchrift.breadthOf(it, groesse, gewicht) } ?: 0f))
            y += zl.size * zh
        }
        add(n.titel, 15f * dichte, 600, OrgRolle.TITEL)
        n.unter?.takeIf { it.isNotBlank() }?.let { y += dichte; add(it, 13f * dichte, 500, OrgRolle.UNTER) }
        if (n.zeilen.isNotEmpty()) {
            y += 5f * dichte
            n.zeilen.forEachIndexed { i, z ->
                if (i > 0) y += 4f * dichte
                add(z.text, 13f * dichte, 500, OrgRolle.ZEILE)
                z.unter?.takeIf { it.isNotBlank() }?.let { add(it, 13f * dichte, 500, OrgRolle.ZEILE_UNTER) }
            }
        }
        return OrgInhalt(max(breit + px + reserve, 90f * dichte), y + py, texte)
    }

    private fun label(text: String): OrgInhalt {
        val groesse = 13f * dichte
        val pad = 5f * dichte; val pv = 3f * dichte
        return OrgInhalt(SvgSchrift.breadthOf(text, groesse, 500) + 2f * pad, groesse * 1.25f + 2f * pv, listOf(OrgTextEl(pad, pv, null, listOf(SvgZeile(text, 0f, groesse)), groesse, 500, OrgRolle.LABEL)))
    }

    // SVG of a model with frame; writes it into the folder build/test-svg for visual inspection
    private fun svgOf(m: OrgGrafik.Modell, name: String, angaben: OrgRahmenAngaben): String {
        val ink = m.knoten.distinctBy { it.id }.associate { it.id to testBox(it) }
        val lab = m.kanten.withIndex().filter { !it.value.text.isNullOrBlank() }.associate { it.index to label(it.value.text.orEmpty()) }
        val an = OrgGrafik.arrange(m, ink.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, lab.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, OrgGrafik.Mass.forItem(dichte))
        val f = sampleColors()
        val svg = orgSvg(orgShapes(m, an, ink, lab, f, dichte), an, f, dichte, orgFrame(angaben, m, f, true))
        runCatching { File("build/test-svg").apply { mkdirs() }.resolve("$name.svg").writeText(svg) }
        return svg
    }

    private fun detailFields(titel: String, hinweise: List<String> = emptyList()) =
        OrgRahmenAngaben(titel, "Wer Kapital und Stimmrechte hält", "14.11.2026", "18.11.2026", "Quellen: GLEIF, Wikidata", hinweise)

    // ---- Examples: owners

    private fun alphabet(): Pair<Struktur.Ergebnis, StrukturRegeln.Verteilung> {
        val e = Struktur.Ergebnis(
            firma = "Alphabet Inc.",
            gattungen = listOf(
                Struktur.Gattung("A", "Class A", kuerzel = "GOOGL", stimmen = 1.0, aktien = 5800.0),
                Struktur.Gattung("B", "Class B", kuerzel = "", stimmen = 10.0, aktien = 880.0),
                Struktur.Gattung("C", "Class C", kuerzel = "GOOG", stimmen = 0.0, aktien = 5900.0),
            ),
            halter = listOf(
                Struktur.Halter("Larry Page", Struktur.Art.PERSON, kapital = 5.84, stimmen = 27.4, gattung = "B"),
                Struktur.Halter("Sergey Brin", Struktur.Art.PERSON, kapital = 5.39, stimmen = 25.3, gattung = "B"),
                Struktur.Halter("", Struktur.Art.GRUPPE, stimmen = 54.3),
                Struktur.Halter("", Struktur.Art.STREUBESITZ, kapital = 88.8, stimmen = 47.3),
            ),
        )
        return e to StrukturRegeln.distributionOf(e.gattungen)
    }

    private fun volkswagen(): Pair<Struktur.Ergebnis, StrukturRegeln.Verteilung> {
        val e = Struktur.Ergebnis(
            firma = "Volkswagen AG",
            gattungen = listOf(
                Struktur.Gattung("ST", "Stammaktie", kuerzel = "VOW", stimmen = 1.0, aktien = 295.0),
                Struktur.Gattung("VZ", "Vorzugsaktie", kuerzel = "VOW3", art = Struktur.GArt.VORZUG, stimmen = 0.0, aktien = 206.0),
            ),
            halter = listOf(
                Struktur.Halter("Porsche Automobil Holding SE", Struktur.Art.HOLDING, kapital = 31.9, stimmen = 53.3, gattung = "ST"),
                Struktur.Halter("Land Niedersachsen", Struktur.Art.STAAT, stimmen = 20.0, gattung = "ST"),
                Struktur.Halter("Qatar Holding LLC", Struktur.Art.STAAT, stimmen = 17.0, gattung = "ST"),
                Struktur.Halter("", Struktur.Art.STREUBESITZ, stimmen = 9.7),
            ),
        )
        return e to StrukturRegeln.distributionOf(e.gattungen)
    }

    private fun seriesOwner(name: String, e: Struktur.Ergebnis, v: StrukturRegeln.Verteilung): Pair<OrgGrafik.Modell, String> {
        val halter = holderList(e, v)
        val m = structureOrg(e, halter, v, true, emptySet())
        return m to svgOf(m, name, detailFields("Eigentümer und Rechte  " + e.firma, structureNotes(e, halter, v, true)))
    }

    @Test
    fun ownersAlphabetWithoutOverlap() {
        val (e, v) = alphabet()
        val (m, svg) = seriesOwner("eigentuemer-alphabet", e, v)
        assertEquals(emptyList<String>(), overlapsOf(svg))
        // Every label is within the image (seven edges with share: three classes, two persons, group, free float)
        val texte = textBoxes(svg).map { it.text }
        for (k in m.kanten.filter { !it.text.isNullOrBlank() }) assertTrue(k.text, k.text in texte)
        assertTrue(m.kanten.count { !it.text.isNullOrBlank() } >= 7)
        // Capital and votes carry their word, the tenfold votes of class B are in the box
        assertTrue(texte.any { it.contains("Kapital 5,84") && it.contains("Stimmen 27,4") })
        // The sentence can wrap in the box: the whole text is searched
        assertTrue(texte.joinToString(" ").contains("10 Stimmen je Aktie") || texte.joinToString(" ").contains("10 Stimmen je"))
    }

    @Test
    fun ownersVolkswagenWithoutOverlap() {
        val (e, v) = volkswagen()
        val (m, svg) = seriesOwner("eigentuemer-volkswagen", e, v)
        assertEquals(emptyList<String>(), overlapsOf(svg))
        val texte = textBoxes(svg).map { it.text }
        for (k in m.kanten.filter { !it.text.isNullOrBlank() }) assertTrue(k.text, k.text in texte)
        // No box is called "VOW" alone as the holders' class label: the class is shown with its title
        assertTrue(texte.any { it.contains("Staat") && it.contains("Stammaktie") })
    }

    @Test
    fun siblingLabelsBesideEdgeNeverOnRoot() {
        val (e, v) = alphabet()
        val m = structureOrg(e, holderList(e, v), v, true, emptySet())
        val ink = m.knoten.associate { it.id to testBox(it) }
        val lab = m.kanten.withIndex().filter { !it.value.text.isNullOrBlank() }.associate { it.index to label(it.value.text.orEmpty()) }
        val an = OrgGrafik.arrange(m, ink.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, lab.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, OrgGrafik.Mass.forItem(dichte))
        val rahmen = an.pfade.filter { it.beschriftet }
        for (i in rahmen.indices) for (j in i + 1 until rahmen.size) {
            val a = rahmen[i]; val b = rahmen[j]
            val dx = min(a.lx + a.lb / 2f, b.lx + b.lb / 2f) - max(a.lx - a.lb / 2f, b.lx - b.lb / 2f)
            val dy = min(a.ly + a.lh / 2f, b.ly + b.lh / 2f) - max(a.ly - a.lh / 2f, b.ly - b.lh / 2f)
            assertFalse("${a.kante.text} und ${b.kante.text} decken sich", dx > 0.5f && dy > 0.5f)
        }
        // Every label sits below the box of its holder (child), not below the company
        for (p in rahmen) {
            val kind = an.kaesten.getValue(p.kante.von)
            assertTrue("${p.kante.text} sitzt nicht am Kind", kotlin.math.abs(p.lx - kind.cx) < 1f)
        }
    }

    @Test
    fun checkReallyDetectsOverlap() {
        // Self-test: two texts at the same coordinates must be noticed
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text font-size=\"20\" font-weight=\"400\"><tspan x=\"10\" y=\"50\">Stimmen 41,1 %</tspan></text>" +
            "<text font-size=\"20\" font-weight=\"400\"><tspan x=\"10\" y=\"50\">Stimmen 58,9 %</tspan></text>" +
            "<text font-size=\"20\" font-weight=\"400\"><tspan x=\"400\" y=\"50\">Weit weg</tspan></text></svg>"
        assertEquals(1, overlapsOf(svg).size)
    }

    // ---- Examples: group, politics

    @Test
    fun groupWithoutOverlapWithHeaderAndLegend() {
        val d = Konzern.Daten(
            abgerufen = 1_700_000_000_000L, land = "DE", mutter = "Familienholding Beispiel SE",
            leitung = listOf(
                Konzern.Person("Anna Muster", "Q1", listOf(Konzern.Rolle.VORSITZ), seit = "2015"),
                Konzern.Person("Bernd Beispiel", "Q2", listOf(Konzern.Rolle.CEO), seit = "2022"),
            ),
            toechter = (1..30).map { Konzern.Tochter("Tochter Nummer $it GmbH", listOf("DE", "AT", "LU", "CZ", "IN", "ES", "HU", "MX", "US", "FR")[it % 10]) },
            quellen = listOf("GLEIF", "WIKIDATA"), geprueft = listOf("GLEIF", "WIKIDATA"),
        )
        val m = corporateGroupOrg(d, "Beispiel Konzern AG", emptyList(), emptyMap(), { Regionen0.name(it) }, true, setOf("land-DE", "alle:land-DE"))
        val svg = svgOf(m, "konzern", detailFields("Konzern und Leitung  Beispiel Konzern AG"))
        assertEquals(emptyList<String>(), overlapsOf(svg))
        // Frame: title, timestamp, source, legend, app name
        val t = textBoxes(svg).map { it.text }
        assertTrue(t.any { it.startsWith("Konzern und Leitung") })
        assertTrue(t.any { it.contains("Datenstand 14.11.2026") && it.contains("Erstellt am 18.11.2026") })
        assertTrue(t.any { it.startsWith("Quellen:") })
        assertTrue(t.contains("Tryfolio"))
        assertTrue(t.any { it.contains("Gruppe") })
        // "Weitere n" says what the further ones are
        assertTrue(m.knoten.filter { it.art == KnotenArt.WEITERE }.all { !it.unter.isNullOrBlank() || it.titel.startsWith("Weniger") })
    }

    private object Regionen0 { fun name(a2: String) = mapOf("DE" to "Deutschland", "AT" to "Österreich", "LU" to "Luxemburg", "CZ" to "Tschechien", "IN" to "Indien", "ES" to "Spanien", "HU" to "Ungarn", "MX" to "Mexiko", "US" to "USA", "FR" to "Frankreich")[a2] ?: a2 }

    @Test
    fun emptyBodiesStateReasonNotNoNames() {
        val d = Konzern.Daten(abgerufen = 1L, land = "DE", leitung = listOf(Konzern.Person("Bernd Beispiel", "Q2", listOf(Konzern.Rolle.CEO))))
        val m = corporateGroupOrg(d, "Firma AG", emptyList(), emptyMap(), { it }, true, emptySet())
        val alle = m.knoten.flatMap { it.zeilen.map { z -> z.text } }
        assertFalse(alle.any { it.contains("Keine Namen gefunden") })
        assertTrue(alle.any { it == GrafikRahmenTexte.text(true, "hin.keine") })
    }

    @Test
    fun systemChartWithoutOverlapCountryInTitle() {
        val text = { s: String -> LaenderPolitik.Text(s, s) }
        val amt = { a: String, n: String, seit: String? -> LaenderPolitik.Amt(text(a), text(n), seit) }
        val m = politicalSystemOrg(
            true, "Konstitutionelle Monarchie", "Die Regierung ist dem Parlament verantwortlich, der Monarch repräsentiert.",
            "Frederik X", amt("König", "Frederik X", "2024-01-14"), "Mette Frederiksen", amt("Premierminister", "Mette Frederiksen", "2019-06-27"),
            LaenderPolitik.Parlament(null, listOf(LaenderPolitik.Kammer(text("Parlament"), 179, LaenderPolitik.KammerArt.UNTER)), null, emptyList(), null),
            "Oberster Gerichtshof", null, "VERF_MON",
        )
        // The row below the name does not repeat it
        assertNull(m.knoten.first { it.id == "parlament" }.unter)
        val svg = svgOf(m, "system-daenemark", OrgRahmenAngaben("Politisches System  Dänemark", "Staatsform, Staatsspitze, Parlament und Gericht", "", "18.11.2026", "Quellen: CIA World Factbook, Wikidata"))
        assertEquals(emptyList<String>(), overlapsOf(svg))
        assertTrue(textBoxes(svg).any { it.text == "Politisches System  Dänemark" })
    }

    @Test
    fun subtitleDropsDuplicatedTitle() {
        assertNull(subtitleWithoutRepeat("Parlament", "Parlament"))
        assertNull(subtitleWithoutRepeat("Oberster Gerichtshof", "Oberstes Gericht"))
        assertEquals("Parlament", subtitleWithoutRepeat("Folketing", "Parlament"))
        assertEquals("Oberstes Gericht", subtitleWithoutRepeat("Bundesverfassungsgericht", "Oberstes Gericht"))
    }

    // ---- Frame of a network

    @Test
    fun networkFrameCoversNothing() {
        val f = sampleColors()
        val formen = listOf<SvgForm>(SvgRechteck(0f, 0f, 120f, 40f, 10f, Color.Gray, klasse = "kasten"), SvgText(listOf(SvgZeile("Alphabet", 10f, 25f)), 14f, 600, Color.White, klasse = "name"))
        val r = SvgRahmen(
            "Verflechtungen  Alphabet", "12 Knoten, 11 Verbindungen im gewählten Ausschnitt", "Stand 18.11.2026", "Quellen: SEC EDGAR, GLEIF (CC0), Wikidata (CC0)",
            listOf(
                SvgLegende(SvgLegende.Art.KASTEN_HERVOR, f.start, "Hervorgehoben: Ausgangspunkt"),
                SvgLegende(SvgLegende.Art.PFEIL, Color(0xFF3FB68B), "Beteiligung"),
                SvgLegende(SvgLegende.Art.PFEIL, Color(0xFFE5A53A), "Finanzierung"),
                SvgLegende(SvgLegende.Art.STRICH, Color(0xFFE5883A), "Gestrichelt: angekündigt"),
                SvgLegende(SvgLegende.Art.ZEICHEN, f.gutA, "A Primärdokument gelesen", "A"),
                SvgLegende(SvgLegende.Art.ZEICHEN, f.gutB, "B Presse oder Auswertung mit Link", "B"),
                SvgLegende(SvgLegende.Art.ZEICHEN, f.gutC, "C automatisch gelesen", "C"),
            ),
            emptyList(), "Tryfolio", f.text, f.grau, f.rand, f.knoten, f.rand, f.start,
        )
        val svg = writeSvg(svgWithFrame(SvgNetz(0f, 0f, 120f, 40f, 2.625f, f.ring, formen), r))
        assertEquals(emptyList<String>(), overlapsOf(svg))
        runCatching { File("build/test-svg").apply { mkdirs() }.resolve("netz-rahmen.svg").writeText(svg) }
        // The frame grew upwards and downwards, the drawing stays within the image
        val vb = Regex("viewBox=\"([^\"]+)\"").find(svg)!!.groupValues[1].split(" ").map { it.toFloat() }
        assertTrue(vb[1] < -24f && vb[1] + vb[3] > 64f)
        // Wide enough for title and legend even with narrow content
        assertTrue(vb[2] >= 520f * 2.625f)
    }

    @Test
    fun textWidthEstimateAndWrapping() {
        assertTrue(SvgSchrift.breadthOf("WWW", 10f) > SvgSchrift.breadthOf("iii", 10f))
        assertTrue(SvgSchrift.breadthOf("Text", 10f, 700) > SvgSchrift.breadthOf("Text", 10f, 400))
        val z = SvgSchrift.wrapText("Ein ziemlich langer Titel mit vielen Woertern", 20f, 400, 200f)
        assertTrue(z.size >= 2)
        assertEquals("Ein ziemlich langer Titel mit vielen Woertern", z.joinToString(" "))
        // A single long word stays whole
        assertEquals(listOf("Donaudampfschifffahrtsgesellschaft"), SvgSchrift.wrapText("Donaudampfschifffahrtsgesellschaft", 20f, 400, 50f))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(GrafikRahmenTexte.keyOf(true), GrafikRahmenTexte.keyOf(false))
        assertEquals(BildExportRundeTexte.keyOf(true), BildExportRundeTexte.keyOf(false))
        for (s in GrafikRahmenTexte.keyOf(true)) {
            assertTrue(s, GrafikRahmenTexte.text(true, s, listOf("x", "y")).isNotBlank())
            assertTrue(s, GrafikRahmenTexte.text(false, s, listOf("x", "y")).isNotBlank())
        }
        for (s in BildExportRundeTexte.keyOf(true)) {
            assertTrue(s, BildExportRundeTexte.text(true, s, "x", "y").isNotBlank())
            assertTrue(s, BildExportRundeTexte.text(false, s, "x", "y").isNotBlank())
        }
    }

    // ---- Memory protection of the Wikidata fetches

    // Stream that counts how many bytes were actually read
    private class Zaehler(private val n: Int) : InputStream() {
        var gelesen = 0
        override fun read(): Int = if (gelesen < n) { gelesen++; 1 } else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (gelesen >= n) return -1
            val k = minOf(len, n - gelesen)
            gelesen += k
            return k
        }
    }

    @Test
    fun responseLimitNeverReadsMoreThanLimit() {
        val gross = Zaehler(50_000_000)
        val bytes = Antwortgrenze.readUntil(gross, 100_000)
        assertEquals(100_000, bytes.size)
        assertEquals(100_000, gross.gelesen)
        // Over the limit: no truncated response, at most one byte more read
        val z2 = Zaehler(50_000_000)
        assertNull(Antwortgrenze.readOrNull(z2, 100_000))
        assertEquals(100_001, z2.gelesen)
        // Under the limit: whole
        assertEquals(5_000, Antwortgrenze.readOrNull(Zaehler(5_000), 100_000)!!.size)
        // Exactly at the limit still allowed
        assertEquals(100_000, Antwortgrenze.readOrNull(Zaehler(100_000), 100_000)!!.size)
    }

    @Test
    fun fetchStatementsSeparatelyAndMerge() = kotlinx.coroutines.runBlocking {
        val geholt = ArrayList<String>()
        val claims = WikidataAnspruch.loadFrom("Q246", listOf("P169", "P3320", "P355")) { url ->
            geholt += url
            when {
                "property=P169" in url -> """{"claims":{"P169":[{"mainsnak":{"snaktype":"value"}}]}}"""
                "property=P3320" in url -> """{"claims":{}}"""
                else -> null
            }
        }
        // One request per property, never the whole entry
        assertEquals(3, geholt.size)
        assertTrue(geholt.all { it.contains("wbgetclaims") && !it.contains("EntityData") && !it.contains("props=claims") })
        assertNotNull(claims)
        assertEquals(setOf("P169"), claims!!.keys)
        // Without a readable response: null (no network)
        assertNull(WikidataAnspruch.loadFrom("Q1", listOf("P169")) { null })
        // Date of death: present, not present, not readable
        assertEquals(true, WikidataAnspruch.hasClaim("""{"claims":{"P570":[{"mainsnak":{}}]}}""", "P570"))
        assertEquals(false, WikidataAnspruch.hasClaim("""{"claims":{}}""", "P570"))
        assertNull(WikidataAnspruch.hasClaim("kein json", "P570"))
    }

    // ---- Management

    private fun g(p: String, r: String, t: String, d: String) = SecInsider.Geschaeft(a = "0001-$p-$d", k = "XYZ", e = "Xyz Corp", p = p, r = r, t = t, kauf = false, d = d)

    @Test
    fun singleOfficeHasOneHolder() {
        val liste = listOf(
            g("Marsida Saraci", "F", "VP, Chief Accounting Officer", "2026-08-01"),
            g("Amie Thuener O'Toole", "F", "VP, Chief Accounting Officer", "2025-06-01"),
            g("Ruth Porat", "F", "President and Chief Investment Officer", "2026-05-01"),
        )
        val p = KonzernQuellen.managementFromFilings(liste, "XYZ")
        // The most recent holder applies, the predecessor is dropped
        assertEquals(listOf("Marsida Saraci", "Ruth Porat"), p.map { it.name })
    }

    // ---- Portfolio

    private fun textsFrom(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>()

    // Overlaps of the texts of an image (width by the app's Helvetica table)
    private fun pageOverlaps(s: ExportSeite): List<String> {
        class B(val t: String, val x0: Float, val x1: Float, val y0: Float, val y1: Float)
        val b = textsFrom(s).map {
            val w = ExportSchrift.breadthOf(it.text, it.groesse, it.fett)
            val x0 = when (it.aus) { SeitenAusrichtung.MITTE -> it.x - w / 2f; SeitenAusrichtung.RECHTS -> it.x - w; else -> it.x }
            B(it.text, x0, x0 + w, it.y - it.groesse * 0.75f, it.y + it.groesse * 0.2f)
        }
        val aus = ArrayList<String>()
        for (i in b.indices) for (j in i + 1 until b.size) {
            if (min(b[i].x1, b[j].x1) - max(b[i].x0, b[j].x0) > 0.5f && min(b[i].y1, b[j].y1) - max(b[i].y0, b[j].y0) > 0.5f) aus += "\"${b[i].t}\" und \"${b[j].t}\""
        }
        return aus
    }

    private fun portfolioImage(verbergen: Boolean): BildExporte.DepotBild {
        val kurve = List(60) { 100.0 + it * 0.004 - (it % 5) * 0.01 }
        val pos = listOf(
            BildExporte.DepotZeile("Bargeld", 38588.58, 84.8, null),
            BildExporte.DepotZeile("iShares Core MSCI World", 1818.0, 4.0, 0.02),
            BildExporte.DepotZeile("Apple", 1814.0, 4.0, -0.05),
            BildExporte.DepotZeile("Long 236,08 $, Basiswert AAPL", 53.0, 0.1, -0.16),
        )
        return BildExporte.DepotBild(
            "Übungsdepot", "18.11.2026, 10:00 bis 17:24", "18.11.2026, 17:24", "USD", 45505.72, -71.66, -0.16, kurve, "18.11.2026, 10:00", "18.11.2026, 17:24", pos, verbergen,
            hinweise = if (verbergen) emptyList() else listOf("Heute in Prozent vom Depotwert von gestern, mit Bargeld", "Nur die Wertpapiere: -1,03 % heute"),
            verlaufText = if (verbergen) "Verlauf der Wertpapiere, zeitgewichtet, Veränderung seit Beginn" else "Verlauf der Wertpapiere, zeitgewichtet, Beginn = 100",
        )
    }

    @Test
    fun portfolioImageWithCashReferenceAndCurrency() {
        val s = BildExporte.portfolioOf(portfolioImage(false), true)
        val t = textsFrom(s).map { it.text }
        assertEquals(emptyList<String>(), pageOverlaps(s))
        // Title with "Übungsdepot" (practice portfolio), display currency, cash as row, reference values and column headers
        assertTrue(t.contains("Übungsdepot"))
        assertTrue(t.any { it.contains("45.505,72 USD") })
        assertTrue(t.contains("Bargeld"))
        assertTrue(t.any { it.contains("Basiswert AAPL") })
        assertTrue(t.any { it.contains("vom Depotwert von gestern") })
        assertTrue(t.any { it.contains("Nur die Wertpapiere") })
        assertTrue(t.contains("Anteil") && t.contains("Wert") && t.contains("Heute"))
        assertFalse(t.any { it.contains("EUR") })
        // Time in the period, reference of the history
        assertTrue(t.any { it.contains("10:00 bis 17:24") })
        assertTrue(t.any { it.contains("Beginn = 100") })
        // Position amounts with two decimals like the total value
        assertTrue(t.any { it == "1.818,00 USD" })
        // The axis names only different values
        val achse = t.filter { it.matches(Regex("\\d{2,3}[.,]?\\d*")) }
        assertEquals(achse.size, achse.toSet().size)
    }

    @Test
    fun portfolioImagePercentWithoutAmounts() {
        val s = BildExporte.portfolioOf(portfolioImage(true), true)
        val t = textsFrom(s).map { it.text }
        assertEquals(emptyList<String>(), pageOverlaps(s))
        assertFalse(t.any { it.contains("USD") || it.contains("EUR") })
        assertTrue(t.any { it.contains("Veränderung seit Beginn") })
        assertTrue(t.contains("Bargeld"))
    }

    @Test
    fun axisLabelsNeverDuplicated() {
        // "100, 100, 99, 99" was the axis of an index between 99.2 and 100.4
        val t = BildExporte.axisTicks(99.2, 100.4)
        val texte = t.werte.map { app.tryfolio.engine.ExportFormat.numberFrom(it, t.stellen, true) }
        assertEquals(texte.size, texte.toSet().size)
        assertTrue(t.stellen >= 1)
        assertTrue(t.werte.size in 3..8)
        // Percent around zero: zero is a tick
        val p = BildExporte.axisTicks(-0.9, 0.3)
        assertTrue(p.werte.contains(0.0))
        // Large range: whole numbers
        val g = BildExporte.axisTicks(0.0, 4800.0)
        assertEquals(0, g.stellen)
        // No crash without a range
        assertEquals(1, BildExporte.axisTicks(5.0, 5.0).werte.size)
    }

    // ---- Heatmap

    private fun tileFor(s: String, n: String, g: Double, a: Double?, gr: String = "") = BildExporte.HeatKachel(s, n, g, a, gr)

    @Test
    fun heatmapWithGroupingCountScaleAndNames() {
        val kacheln = listOf(
            tileFor("005930", "Samsung Electronics Co., Ltd", 900.0, 1.2),
            tileFor("T", "AT&T Inc.", 700.0, -0.4),
            tileFor("AAPL", "Apple Inc.", 3000.0, -0.1),
            tileFor("BTC-EUR", "Bitcoin", 800.0, -3.5),
            tileFor("", "Sonstige", 5000.0, null),
            tileFor("MMM", "3M", 2.0, 0.1),
        )
        val b = BildExporte.HeatBild("Heatmap  Dow Jones  nach Branche", "Heute", "18.11.2026, 21:56", kacheln, false, 3.0, flaeche = "Fläche: Börsenwert", gesamt = 8, anteilAnzeigen = false)
        val s = BildExporte.heatmapFor(b, true)
        val t = textsFrom(s).map { it.text }
        assertEquals(emptyList<String>(), pageOverlaps(s))
        assertTrue(t.contains("Heatmap  Dow Jones  nach Branche"))
        assertTrue(t.contains("Fläche: Börsenwert"))
        // The count says when values are missing: only tiles with price count (5 of 8, the rest tile has none)
        assertTrue(t.any { it == "5 von 8 mit Kurs" })
        // Number codes and one-letter tickers are shown as names, no code alone
        assertFalse(t.contains("005930"))
        assertFalse(t.contains("T"))
        assertTrue(t.any { it.contains("Samsung Electronics") })
        assertTrue(t.contains("Bitcoin"))
        // The tile without change has its share and the legend explains the color
        assertTrue(t.any { it.contains("der Fläche") })
        assertTrue(t.any { it.contains("keine Veränderung bekannt") })
        // Scale with percentages and the note on saturation
        assertTrue(t.any { it.contains("Farbe voll ab ±3 %") })
        assertTrue(t.contains("-3 %") || t.contains("−3 %"))
    }

    @Test
    fun heatmapNamesFirstForPortfolio() {
        val kacheln = listOf(tileFor("UBER.WA", "Uber Technologies, Inc.", 90.0, 0.1), tileFor("EUNL.DE", "iShares Core MSCI World", 1800.0, 0.0), tileFor("AAPL", "Apple Inc.", 1800.0, -0.05))
        val b = BildExporte.HeatBild("Heatmap  Mein Depot", "Heute", "18.11.2026, 21:56", kacheln, false, 3.0, namenZuerst = true)
        val t = textsFrom(BildExporte.heatmapFor(b, true)).map { it.text }
        assertTrue(t.any { it.contains("Apple") })
        assertFalse(t.contains("EUNL"))
    }

    @Test
    fun shortNameOmitsLegalForms() {
        assertEquals("Samsung Electronics", BildExporte.abbreviatedName("Samsung Electronics Co., Ltd"))
        assertEquals("Apple", BildExporte.abbreviatedName("Apple Inc."))
        assertEquals("Deere", BildExporte.abbreviatedName("Deere & Company"))
        assertEquals("Home Depot", BildExporte.abbreviatedName("The Home Depot, Inc."))
        // A name consisting only of the legal form stays whole
        assertEquals("Holding", BildExporte.abbreviatedName("Holding"))
    }

    @Test
    fun heatmapFileNameDistinguishesGrouping() {
        val a = BildExporte.fileNameFor(BildExporte.Art.HEATMAP, "DJIA", "1T", "2026-11-18")
        val b = BildExporte.fileNameFor(BildExporte.Art.HEATMAP, "DJIA", "1T-branche", "2026-11-18")
        val c = BildExporte.fileNameFor(BildExporte.Art.HEATMAP, "DJIA", "1T-region", "2026-11-18")
        assertEquals(3, setOf(a, b, c).size)
        assertEquals("tryfolio-heatmap-DJIA-1T-branche-2026-11-18.png", b)
    }

    // Images for visual inspection: as PDF in build/test-svg (page as in the export, without Android)
    private fun pdf(name: String, seite: ExportSeite) {
        runCatching { File("build/test-svg").apply { mkdirs() }.resolve("$name.pdf").writeBytes(app.tryfolio.engine.ExportPdf.writeOut(listOf(seite), name)) }
    }

    @Test
    fun imagesForVisualCheck() {
        pdf("depot", BildExporte.portfolioOf(portfolioImage(false), true))
        pdf("depot-prozent", BildExporte.portfolioOf(portfolioImage(true), true))
        val dow = listOf(
            Triple("MSFT", "Microsoft Corporation", 3600.0), Triple("AAPL", "Apple Inc.", 3900.0), Triple("NVDA", "NVIDIA Corporation", 4300.0), Triple("AMZN", "Amazon.com, Inc.", 2400.0),
            Triple("GOOGL", "Alphabet Inc.", 3000.0), Triple("JPM", "JPMorgan Chase & Co.", 800.0), Triple("V", "Visa Inc.", 650.0), Triple("WMT", "Walmart Inc.", 780.0),
            Triple("UNH", "UnitedHealth Group Incorporated", 300.0), Triple("HD", "The Home Depot, Inc.", 400.0), Triple("CAT", "Caterpillar Inc.", 230.0), Triple("KO", "The Coca-Cola Company", 300.0),
            Triple("MMM", "3M Company", 80.0), Triple("SHW", "The Sherwin-Williams Company", 90.0), Triple("TRV", "The Travelers Companies, Inc.", 60.0), Triple("HON", "Honeywell International Inc.", 140.0),
            Triple("DIS", "The Walt Disney Company", 200.0), Triple("AMGN", "Amgen Inc.", 150.0), Triple("BA", "The Boeing Company", 130.0), Triple("DE", "Deere & Company", 130.0),
        )
        val gruppen = listOf("Internet und Software", "Kaufhäuser und Einzelhandel", "Elektronik und Halbleiter", "Banken und Finanzen", "Pharma und Kosmetik", "Industrie")
        val kacheln = dow.mapIndexed { i, (sy, n, g) -> tileFor(sy, n, g, ((i * 37) % 90 - 45) / 10.0, gruppen[i % gruppen.size]) }
        pdf("heatmap-dow-branche", BildExporte.heatmapFor(BildExporte.HeatBild("Heatmap  Dow Jones  nach Branche", "Heute", "18.11.2026, 21:56", kacheln, true, 3.0, flaeche = "Fläche: Börsenwert", gesamt = 30), true))
        val etf = listOf(tileFor("AAPL", "Apple Inc.", 5.1, -0.1), tileFor("NVDA", "NVIDIA", 4.8, -3.4), tileFor("MSFT", "Microsoft", 4.2, 0.2), tileFor("AMZN", "Amazon", 2.9, 3.7), tileFor("", "Sonstige", 83.0, null))
        pdf("heatmap-etf", BildExporte.heatmapFor(BildExporte.HeatBild("Heatmap  iShares Core MSCI World", "Heute", "18.11.2026, 21:46", etf, false, 3.0, quelle = "Größte Positionen laut Yahoo Finance, Kurse vom 18.11.2026", flaeche = "Fläche: Anteil im Fonds", anteilAnzeigen = true), true))
        val depot = listOf(tileFor("EUNL.DE", "iShares Core MSCI World", 1818.0, 0.02), tileFor("AAPL", "Apple Inc.", 1814.0, -0.05), tileFor("SAP.DE", "SAP SE", 1780.0, -4.97), tileFor("BTC-EUR", "Bitcoin", 903.0, -3.52), tileFor("NVDA", "NVIDIA Corporation", 453.0, -3.08), tileFor("UBER.WA", "Uber Technologies, Inc.", 90.0, 0.1))
        pdf("heatmap-depot", BildExporte.heatmapFor(BildExporte.HeatBild("Heatmap  Mein Depot", "Heute", "18.11.2026, 21:56", depot, false, 3.0, flaeche = "Fläche: Positionswert im Depot, ohne Hebelprodukte und Wetten", namenZuerst = true, stellen = 2), true))
        assertTrue(File("build/test-svg/depot.pdf").exists())
    }

    @Test
    fun breakdownsAreSeparateAndNeverExceed100() {
        val (e, v) = alphabet()
        val halter = holderList(e, v)
        val m = structureOrg(e, halter, v, true, emptySet())
        // Two labelled groups, every class and every owner hangs on exactly one
        assertEquals("Nach Aktienklasse", m.knoten.first { it.id == "z-klasse" }.titel)
        assertEquals("Nach Eigentümer", m.knoten.first { it.id == "z-eigner" }.titel)
        assertTrue(m.kanten.filter { it.von.startsWith("g-") }.all { it.nach == "z-klasse" })
        assertEquals("z-eigner", m.kanten.first { it.von == "h-2" }.nach)
        // The others are the rest after the group (54.3 % votes), not after the founders in it
        val uebrige = halter.first { it.art == Struktur.Art.STREUBESITZ }
        val (_, stimmen) = ownerStakes(uebrige, halter, v)
        assertEquals(45.7, stimmen!!, 0.01)
        val s = structureTotals(e, halter, v)
        for (x in listOf(s.klasseKapital, s.klasseStimmen, s.eignerKapital, s.eignerStimmen)) if (x != null) assertTrue("Summe $x", x <= 100.05)
        assertEquals(100.0, s.klasseKapital!!, 0.05)
        assertEquals(100.0, s.eignerStimmen!!, 0.05)
        // Without a complete group it says "Bekannt" (known) instead of "Summe" (total)
        val z = m.knoten.first { it.id == "z-eigner" }.unter.orEmpty()
        assertTrue(z, z.startsWith("Bekannt") || z.startsWith("Summe"))
        assertTrue(m.knoten.first { it.id == "z-klasse" }.unter.orEmpty().startsWith("Summe"))
    }
}
