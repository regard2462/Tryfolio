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

// Runde 14, Umsetzer Y: Schaubild-Exporte. Kein Text im SVG liegt auf einem anderen (Textbreite geschaetzt), Rahmen mit Titel, Stand,
// Quelle und Legende, Depot- und Heatmap-Bild, Speicherschutz der Wikidata-Abrufe, Personen der Leitung.
class Fassung081RundeYTest {

    @Before
    fun deutsch() { I18n.lang = Lang.DE }

    // ---- Schaetzung der Textrahmen im SVG

    private class Box(val text: String, val x0: Float, val x1: Float, val y0: Float, val y1: Float)

    private fun textBoxen(svg: String): List<Box> {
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
                val b = SvgSchrift.breite(text, groesse, gewicht)
                val x0 = when (anker) { "middle" -> x - b / 2f; "end" -> x - b; else -> x }
                aus += Box(text, x0, x0 + b, y - groesse * 0.8f, y + groesse * 0.2f)
            }
        }
        return aus
    }

    // Paare von Texten, deren Rahmen sich ueberdecken (Beruehren am Rand zaehlt nicht)
    private fun ueberdeckungen(svg: String): List<String> {
        val b = textBoxen(svg)
        val aus = ArrayList<String>()
        for (i in b.indices) for (j in i + 1 until b.size) {
            val a = b[i]; val c = b[j]
            if (min(a.x1, c.x1) - max(a.x0, c.x0) > 0.5f && min(a.y1, c.y1) - max(a.y0, c.y0) > 0.5f) aus += "\"${a.text}\" und \"${c.text}\""
        }
        return aus
    }

    private fun farben() = ZFarben(
        Color(0xFFEEEEEE), Color(0xFF1E1E1E), Color(0xFF777777), Color(0xFF999999), Color(0xFF3FB950), Color(0xFFE5883A), Color(0xFFF85149),
        Color(0xFF5B95FF), Color(0xFF2A2A2A), Color(0xFF001133), Color(0xFF101010),
    )

    // ---- Groessen der Kaesten mit geschaetzter Schrift (Dichte wie auf einem Telefon)

    private val dichte = 2.625f

    private fun kasten(n: OrgGrafik.Knoten): OrgInhalt {
        val px = 10f * dichte; val py = 7f * dichte
        val reserve = if (n.art == KnotenArt.GRUPPE) 26f * dichte else 0f
        val maxInnen = 200f * dichte - 2f * px - reserve
        val texte = ArrayList<OrgTextEl>()
        var y = py
        var breit = 0f
        fun add(text: String, groesse: Float, gewicht: Int, rolle: OrgRolle) {
            val zl = SvgSchrift.umbrechen(text, groesse, gewicht, maxInnen)
            val zh = groesse * 1.25f
            texte += OrgTextEl(px, y, null, zl.mapIndexed { i, z -> SvgZeile(z, 0f, i * zh + groesse) }, groesse, gewicht, rolle)
            breit = max(breit, px + (zl.maxOfOrNull { SvgSchrift.breite(it, groesse, gewicht) } ?: 0f))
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
        return OrgInhalt(SvgSchrift.breite(text, groesse, 500) + 2f * pad, groesse * 1.25f + 2f * pv, listOf(OrgTextEl(pad, pv, null, listOf(SvgZeile(text, 0f, groesse)), groesse, 500, OrgRolle.LABEL)))
    }

    // SVG eines Modells mit Rahmen; schreibt es zur Sichtkontrolle in den Ordner build/test-svg
    private fun svgVon(m: OrgGrafik.Modell, name: String, angaben: OrgRahmenAngaben): String {
        val ink = m.knoten.distinctBy { it.id }.associate { it.id to kasten(it) }
        val lab = m.kanten.withIndex().filter { !it.value.text.isNullOrBlank() }.associate { it.index to label(it.value.text.orEmpty()) }
        val an = OrgGrafik.anordnen(m, ink.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, lab.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, OrgGrafik.Mass.fuer(dichte))
        val f = farben()
        val svg = orgSvg(orgFormen(m, an, ink, lab, f, dichte), an, f, dichte, orgRahmen(angaben, m, f, true))
        runCatching { File("build/test-svg").apply { mkdirs() }.resolve("$name.svg").writeText(svg) }
        return svg
    }

    private fun angaben(titel: String, hinweise: List<String> = emptyList()) =
        OrgRahmenAngaben(titel, "Wer Kapital und Stimmrechte hält", "14.11.2026", "18.11.2026", "Quellen: GLEIF, Wikidata", hinweise)

    // ---- Beispiele: Eigentuemer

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
        return e to StrukturRegeln.verteilung(e.gattungen)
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
        return e to StrukturRegeln.verteilung(e.gattungen)
    }

    private fun eigentuemer(name: String, e: Struktur.Ergebnis, v: StrukturRegeln.Verteilung): Pair<OrgGrafik.Modell, String> {
        val halter = halterListe(e, v)
        val m = strukturOrg(e, halter, v, true, emptySet())
        return m to svgVon(m, name, angaben("Eigentümer und Rechte · " + e.firma, strukturHinweise(e, halter, v, true)))
    }

    @Test
    fun eigentuemerAlphabetOhneUeberdeckung() {
        val (e, v) = alphabet()
        val (m, svg) = eigentuemer("eigentuemer-alphabet", e, v)
        assertEquals(emptyList<String>(), ueberdeckungen(svg))
        // Jede Beschriftung steht im Bild (sieben Kanten mit Anteil: drei Klassen, zwei Personen, Gruppe, Streubesitz)
        val texte = textBoxen(svg).map { it.text }
        for (k in m.kanten.filter { !it.text.isNullOrBlank() }) assertTrue(k.text, k.text in texte)
        assertTrue(m.kanten.count { !it.text.isNullOrBlank() } >= 7)
        // Kapital und Stimmen tragen ihr Wort, die zehnfachen Stimmen der Klasse B stehen im Kasten
        assertTrue(texte.any { it.contains("Kapital 5,84") && it.contains("Stimmen 27,4") })
        // Der Satz kann im Kasten umbrechen: gesucht wird im ganzen Text
        assertTrue(texte.joinToString(" ").contains("10 Stimmen je Aktie") || texte.joinToString(" ").contains("10 Stimmen je"))
    }

    @Test
    fun eigentuemerVolkswagenOhneUeberdeckung() {
        val (e, v) = volkswagen()
        val (m, svg) = eigentuemer("eigentuemer-volkswagen", e, v)
        assertEquals(emptyList<String>(), ueberdeckungen(svg))
        val texte = textBoxen(svg).map { it.text }
        for (k in m.kanten.filter { !it.text.isNullOrBlank() }) assertTrue(k.text, k.text in texte)
        // Kein Kasten heisst "VOW" allein als Gattungsangabe der Halter: die Klasse steht mit ihrem Titel da
        assertTrue(texte.any { it.contains("Staat") && it.contains("Stammaktie") })
    }

    @Test
    fun beschriftungenGeschwisterLiegenNebenDerKanteUndNieAufDerWurzel() {
        val (e, v) = alphabet()
        val m = strukturOrg(e, halterListe(e, v), v, true, emptySet())
        val ink = m.knoten.associate { it.id to kasten(it) }
        val lab = m.kanten.withIndex().filter { !it.value.text.isNullOrBlank() }.associate { it.index to label(it.value.text.orEmpty()) }
        val an = OrgGrafik.anordnen(m, ink.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, lab.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, OrgGrafik.Mass.fuer(dichte))
        val rahmen = an.pfade.filter { it.beschriftet }
        for (i in rahmen.indices) for (j in i + 1 until rahmen.size) {
            val a = rahmen[i]; val b = rahmen[j]
            val dx = min(a.lx + a.lb / 2f, b.lx + b.lb / 2f) - max(a.lx - a.lb / 2f, b.lx - b.lb / 2f)
            val dy = min(a.ly + a.lh / 2f, b.ly + b.lh / 2f) - max(a.ly - a.lh / 2f, b.ly - b.lh / 2f)
            assertFalse("${a.kante.text} und ${b.kante.text} decken sich", dx > 0.5f && dy > 0.5f)
        }
        // Jede Beschriftung sitzt unter dem Kasten ihres Halters (Kind), nicht unter der Firma
        for (p in rahmen) {
            val kind = an.kaesten.getValue(p.kante.von)
            assertTrue("${p.kante.text} sitzt nicht am Kind", kotlin.math.abs(p.lx - kind.cx) < 1f)
        }
    }

    @Test
    fun pruefungErkenntUeberdeckungWirklich() {
        // Selbstprobe: zwei Texte auf denselben Koordinaten muessen auffallen
        val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"><text font-size=\"20\" font-weight=\"400\"><tspan x=\"10\" y=\"50\">Stimmen 41,1 %</tspan></text>" +
            "<text font-size=\"20\" font-weight=\"400\"><tspan x=\"10\" y=\"50\">Stimmen 58,9 %</tspan></text>" +
            "<text font-size=\"20\" font-weight=\"400\"><tspan x=\"400\" y=\"50\">Weit weg</tspan></text></svg>"
        assertEquals(1, ueberdeckungen(svg).size)
    }

    // ---- Beispiele: Konzern, Politik

    @Test
    fun konzernOhneUeberdeckungMitKopfUndLegende() {
        val d = Konzern.Daten(
            abgerufen = 1_700_000_000_000L, land = "DE", mutter = "Familienholding Beispiel SE",
            leitung = listOf(
                Konzern.Person("Anna Muster", "Q1", listOf(Konzern.Rolle.VORSITZ), seit = "2015"),
                Konzern.Person("Bernd Beispiel", "Q2", listOf(Konzern.Rolle.CEO), seit = "2022"),
            ),
            toechter = (1..30).map { Konzern.Tochter("Tochter Nummer $it GmbH", listOf("DE", "AT", "LU", "CZ", "IN", "ES", "HU", "MX", "US", "FR")[it % 10]) },
            quellen = listOf("GLEIF", "WIKIDATA"), geprueft = listOf("GLEIF", "WIKIDATA"),
        )
        val m = konzernOrg(d, "Beispiel Konzern AG", emptyList(), emptyMap(), { Regionen0.name(it) }, true, setOf("land-DE", "alle:land-DE"))
        val svg = svgVon(m, "konzern", angaben("Konzern und Leitung · Beispiel Konzern AG"))
        assertEquals(emptyList<String>(), ueberdeckungen(svg))
        // Rahmen: Titel, Stand, Quelle, Legende, App-Name
        val t = textBoxen(svg).map { it.text }
        assertTrue(t.any { it.startsWith("Konzern und Leitung") })
        assertTrue(t.any { it.contains("Datenstand 14.11.2026") && it.contains("Erstellt am 18.11.2026") })
        assertTrue(t.any { it.startsWith("Quellen:") })
        assertTrue(t.contains("Tryfolio"))
        assertTrue(t.any { it.contains("Gruppe") })
        // "Weitere n" nennt, was weiter ist
        assertTrue(m.knoten.filter { it.art == KnotenArt.WEITERE }.all { !it.unter.isNullOrBlank() || it.titel.startsWith("Weniger") })
    }

    private object Regionen0 { fun name(a2: String) = mapOf("DE" to "Deutschland", "AT" to "Österreich", "LU" to "Luxemburg", "CZ" to "Tschechien", "IN" to "Indien", "ES" to "Spanien", "HU" to "Ungarn", "MX" to "Mexiko", "US" to "USA", "FR" to "Frankreich")[a2] ?: a2 }

    @Test
    fun leereOrganeNennenDenGrundStattKeineNamenGefunden() {
        val d = Konzern.Daten(abgerufen = 1L, land = "DE", leitung = listOf(Konzern.Person("Bernd Beispiel", "Q2", listOf(Konzern.Rolle.CEO))))
        val m = konzernOrg(d, "Firma AG", emptyList(), emptyMap(), { it }, true, emptySet())
        val alle = m.knoten.flatMap { it.zeilen.map { z -> z.text } }
        assertFalse(alle.any { it.contains("Keine Namen gefunden") })
        assertTrue(alle.any { it == GrafikRahmenTexte.text(true, "hin.keine") })
    }

    @Test
    fun systemGrafikOhneUeberdeckungLandImTitel() {
        val text = { s: String -> LaenderPolitik.Text(s, s) }
        val amt = { a: String, n: String, seit: String? -> LaenderPolitik.Amt(text(a), text(n), seit) }
        val m = systemOrg(
            true, "Konstitutionelle Monarchie", "Die Regierung ist dem Parlament verantwortlich, der Monarch repräsentiert.",
            "Frederik X", amt("König", "Frederik X", "2024-01-14"), "Mette Frederiksen", amt("Premierminister", "Mette Frederiksen", "2019-06-27"),
            LaenderPolitik.Parlament(null, listOf(LaenderPolitik.Kammer(text("Parlament"), 179, LaenderPolitik.KammerArt.UNTER)), null, emptyList(), null),
            "Oberster Gerichtshof", null, "VERF_MON",
        )
        // Die Zeile unter dem Namen wiederholt ihn nicht
        assertNull(m.knoten.first { it.id == "parlament" }.unter)
        val svg = svgVon(m, "system-daenemark", OrgRahmenAngaben("Politisches System · Dänemark", "Staatsform, Staatsspitze, Parlament und Gericht", "", "18.11.2026", "Quellen: CIA World Factbook, Wikidata"))
        assertEquals(emptyList<String>(), ueberdeckungen(svg))
        assertTrue(textBoxen(svg).any { it.text == "Politisches System · Dänemark" })
    }

    @Test
    fun unterOhneDoppelungKennt() {
        assertNull(unterOhneDoppelung("Parlament", "Parlament"))
        assertNull(unterOhneDoppelung("Oberster Gerichtshof", "Oberstes Gericht"))
        assertEquals("Parlament", unterOhneDoppelung("Folketing", "Parlament"))
        assertEquals("Oberstes Gericht", unterOhneDoppelung("Bundesverfassungsgericht", "Oberstes Gericht"))
    }

    // ---- Rahmen eines Netzes

    @Test
    fun rahmenDesNetzesUeberdecktNichts() {
        val f = farben()
        val formen = listOf<SvgForm>(SvgRechteck(0f, 0f, 120f, 40f, 10f, Color.Gray, klasse = "kasten"), SvgText(listOf(SvgZeile("Alphabet", 10f, 25f)), 14f, 600, Color.White, klasse = "name"))
        val r = SvgRahmen(
            "Verflechtungen · Alphabet", "12 Knoten, 11 Verbindungen im gewählten Ausschnitt", "Stand 18.11.2026", "Quellen: SEC EDGAR, GLEIF (CC0), Wikidata (CC0)",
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
        val svg = svgSchreiben(svgMitRahmen(SvgNetz(0f, 0f, 120f, 40f, 2.625f, f.ring, formen), r))
        assertEquals(emptyList<String>(), ueberdeckungen(svg))
        runCatching { File("build/test-svg").apply { mkdirs() }.resolve("netz-rahmen.svg").writeText(svg) }
        // Der Rahmen wuchs nach oben und unten, die Zeichnung bleibt im Bild
        val vb = Regex("viewBox=\"([^\"]+)\"").find(svg)!!.groupValues[1].split(" ").map { it.toFloat() }
        assertTrue(vb[1] < -24f && vb[1] + vb[3] > 64f)
        // Auch bei schmalem Inhalt breit genug fuer Titel und Legende
        assertTrue(vb[2] >= 520f * 2.625f)
    }

    @Test
    fun schriftSchaetzungUndUmbruch() {
        assertTrue(SvgSchrift.breite("WWW", 10f) > SvgSchrift.breite("iii", 10f))
        assertTrue(SvgSchrift.breite("Text", 10f, 700) > SvgSchrift.breite("Text", 10f, 400))
        val z = SvgSchrift.umbrechen("Ein ziemlich langer Titel mit vielen Woertern", 20f, 400, 200f)
        assertTrue(z.size >= 2)
        assertEquals("Ein ziemlich langer Titel mit vielen Woertern", z.joinToString(" "))
        // Ein einzelnes langes Wort bleibt ganz
        assertEquals(listOf("Donaudampfschifffahrtsgesellschaft"), SvgSchrift.umbrechen("Donaudampfschifffahrtsgesellschaft", 20f, 400, 50f))
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(GrafikRahmenTexte.schluessel(true), GrafikRahmenTexte.schluessel(false))
        assertEquals(BildExportRundeTexte.schluessel(true), BildExportRundeTexte.schluessel(false))
        for (s in GrafikRahmenTexte.schluessel(true)) {
            assertTrue(s, GrafikRahmenTexte.text(true, s, listOf("x", "y")).isNotBlank())
            assertTrue(s, GrafikRahmenTexte.text(false, s, listOf("x", "y")).isNotBlank())
        }
        for (s in BildExportRundeTexte.schluessel(true)) {
            assertTrue(s, BildExportRundeTexte.text(true, s, "x", "y").isNotBlank())
            assertTrue(s, BildExportRundeTexte.text(false, s, "x", "y").isNotBlank())
        }
    }

    // ---- Speicherschutz der Wikidata-Abrufe

    // Strom, der zaehlt, wie viele Bytes tatsaechlich gelesen wurden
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
    fun antwortgrenzeLiestNieMehrAlsDasLimit() {
        val gross = Zaehler(50_000_000)
        val bytes = Antwortgrenze.lesenBis(gross, 100_000)
        assertEquals(100_000, bytes.size)
        assertEquals(100_000, gross.gelesen)
        // Ueber dem Limit: keine abgeschnittene Antwort, hoechstens ein Byte mehr gelesen
        val z2 = Zaehler(50_000_000)
        assertNull(Antwortgrenze.lesenOderNull(z2, 100_000))
        assertEquals(100_001, z2.gelesen)
        // Unter dem Limit: ganz
        assertEquals(5_000, Antwortgrenze.lesenOderNull(Zaehler(5_000), 100_000)!!.size)
        // Genau am Limit noch erlaubt
        assertEquals(100_000, Antwortgrenze.lesenOderNull(Zaehler(100_000), 100_000)!!.size)
    }

    @Test
    fun aussagenEinzelnHolenUndZusammenlegen() = kotlinx.coroutines.runBlocking {
        val geholt = ArrayList<String>()
        val claims = WikidataAnspruch.laden("Q246", listOf("P169", "P3320", "P355")) { url ->
            geholt += url
            when {
                "property=P169" in url -> """{"claims":{"P169":[{"mainsnak":{"snaktype":"value"}}]}}"""
                "property=P3320" in url -> """{"claims":{}}"""
                else -> null
            }
        }
        // Eine Anfrage je Eigenschaft, nie der ganze Eintrag
        assertEquals(3, geholt.size)
        assertTrue(geholt.all { it.contains("wbgetclaims") && !it.contains("EntityData") && !it.contains("props=claims") })
        assertNotNull(claims)
        assertEquals(setOf("P169"), claims!!.keys)
        // Ohne eine lesbare Antwort: null (kein Netz)
        assertNull(WikidataAnspruch.laden("Q1", listOf("P169")) { null })
        // Sterbedatum: vorhanden, nicht vorhanden, nicht lesbar
        assertEquals(true, WikidataAnspruch.hatAussage("""{"claims":{"P570":[{"mainsnak":{}}]}}""", "P570"))
        assertEquals(false, WikidataAnspruch.hatAussage("""{"claims":{}}""", "P570"))
        assertNull(WikidataAnspruch.hatAussage("kein json", "P570"))
    }

    // ---- Leitung

    private fun g(p: String, r: String, t: String, d: String) = SecInsider.Geschaeft(a = "0001-$p-$d", k = "XYZ", e = "Xyz Corp", p = p, r = r, t = t, kauf = false, d = d)

    @Test
    fun einzelamtHatEinenInhaber() {
        val liste = listOf(
            g("Marsida Saraci", "F", "VP, Chief Accounting Officer", "2026-08-01"),
            g("Amie Thuener O'Toole", "F", "VP, Chief Accounting Officer", "2025-06-01"),
            g("Ruth Porat", "F", "President and Chief Investment Officer", "2026-05-01"),
        )
        val p = KonzernQuellen.fuehrungAusMeldungen(liste, "XYZ")
        // Der jueengste Inhaber gilt, der Vorgaenger entfaellt
        assertEquals(listOf("Marsida Saraci", "Ruth Porat"), p.map { it.name })
    }

    // ---- Depot

    private fun texteVon(s: ExportSeite) = s.befehle.filterIsInstance<SeitenText>()

    // Ueberdeckungen der Texte eines Bildes (Breite nach Helvetica-Tabelle der App)
    private fun ueberdeckungenSeite(s: ExportSeite): List<String> {
        class B(val t: String, val x0: Float, val x1: Float, val y0: Float, val y1: Float)
        val b = texteVon(s).map {
            val w = ExportSchrift.breite(it.text, it.groesse, it.fett)
            val x0 = when (it.aus) { SeitenAusrichtung.MITTE -> it.x - w / 2f; SeitenAusrichtung.RECHTS -> it.x - w; else -> it.x }
            B(it.text, x0, x0 + w, it.y - it.groesse * 0.75f, it.y + it.groesse * 0.2f)
        }
        val aus = ArrayList<String>()
        for (i in b.indices) for (j in i + 1 until b.size) {
            if (min(b[i].x1, b[j].x1) - max(b[i].x0, b[j].x0) > 0.5f && min(b[i].y1, b[j].y1) - max(b[i].y0, b[j].y0) > 0.5f) aus += "\"${b[i].t}\" und \"${b[j].t}\""
        }
        return aus
    }

    private fun depotBild(verbergen: Boolean): BildExporte.DepotBild {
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
    fun depotBildMitBargeldBezugUndWaehrung() {
        val s = BildExporte.depot(depotBild(false), true)
        val t = texteVon(s).map { it.text }
        assertEquals(emptyList<String>(), ueberdeckungenSeite(s))
        // Titel mit "Übungsdepot", Währung der Anzeige, Bargeld als Zeile, Bezugsgrössen und Spaltenköpfe
        assertTrue(t.contains("Übungsdepot"))
        assertTrue(t.any { it.contains("45.505,72 USD") })
        assertTrue(t.contains("Bargeld"))
        assertTrue(t.any { it.contains("Basiswert AAPL") })
        assertTrue(t.any { it.contains("vom Depotwert von gestern") })
        assertTrue(t.any { it.contains("Nur die Wertpapiere") })
        assertTrue(t.contains("Anteil") && t.contains("Wert") && t.contains("Heute"))
        assertFalse(t.any { it.contains("EUR") })
        // Uhrzeit im Zeitraum, Bezug des Verlaufs
        assertTrue(t.any { it.contains("10:00 bis 17:24") })
        assertTrue(t.any { it.contains("Beginn = 100") })
        // Beträge der Positionen mit zwei Nachkommastellen wie der Gesamtwert
        assertTrue(t.any { it == "1.818,00 USD" })
        // Die Achse nennt lauter verschiedene Werte
        val achse = t.filter { it.matches(Regex("\\d{2,3}[.,]?\\d*")) }
        assertEquals(achse.size, achse.toSet().size)
    }

    @Test
    fun depotBildProzentOhneBetraege() {
        val s = BildExporte.depot(depotBild(true), true)
        val t = texteVon(s).map { it.text }
        assertEquals(emptyList<String>(), ueberdeckungenSeite(s))
        assertFalse(t.any { it.contains("USD") || it.contains("EUR") })
        assertTrue(t.any { it.contains("Veränderung seit Beginn") })
        assertTrue(t.contains("Bargeld"))
    }

    @Test
    fun achsenBeschriftungNieDoppelt() {
        // "100, 100, 99, 99" war die Achse eines Index zwischen 99,2 und 100,4
        val t = BildExporte.teilstriche(99.2, 100.4)
        val texte = t.werte.map { app.tryfolio.engine.ExportFormat.zahl(it, t.stellen, true) }
        assertEquals(texte.size, texte.toSet().size)
        assertTrue(t.stellen >= 1)
        assertTrue(t.werte.size in 3..8)
        // Prozent um die Null: die Null ist ein Teilstrich
        val p = BildExporte.teilstriche(-0.9, 0.3)
        assertTrue(p.werte.contains(0.0))
        // Grosse Spanne: ganze Zahlen
        val g = BildExporte.teilstriche(0.0, 4800.0)
        assertEquals(0, g.stellen)
        // Ohne Spanne kein Absturz
        assertEquals(1, BildExporte.teilstriche(5.0, 5.0).werte.size)
    }

    // ---- Heatmap

    private fun kachel(s: String, n: String, g: Double, a: Double?, gr: String = "") = BildExporte.HeatKachel(s, n, g, a, gr)

    @Test
    fun heatmapMitGruppierungZaehlungSkalaUndNamen() {
        val kacheln = listOf(
            kachel("005930", "Samsung Electronics Co., Ltd", 900.0, 1.2),
            kachel("T", "AT&T Inc.", 700.0, -0.4),
            kachel("AAPL", "Apple Inc.", 3000.0, -0.1),
            kachel("BTC-EUR", "Bitcoin", 800.0, -3.5),
            kachel("", "Sonstige", 5000.0, null),
            kachel("MMM", "3M", 2.0, 0.1),
        )
        val b = BildExporte.HeatBild("Heatmap · Dow Jones · nach Branche", "Heute", "18.11.2026, 21:56", kacheln, false, 3.0, flaeche = "Fläche: Börsenwert", gesamt = 8, anteilAnzeigen = false)
        val s = BildExporte.heatmap(b, true)
        val t = texteVon(s).map { it.text }
        assertEquals(emptyList<String>(), ueberdeckungenSeite(s))
        assertTrue(t.contains("Heatmap · Dow Jones · nach Branche"))
        assertTrue(t.contains("Fläche: Börsenwert"))
        // Zählung nennt, wenn Werte fehlen: nur Kacheln mit Kurs zählen (5 von 8, die Restkachel hat keinen)
        assertTrue(t.any { it == "5 von 8 mit Kurs" })
        // Zahlenkürzel und Ein-Buchstaben-Kürzel stehen als Namen, kein Code allein
        assertFalse(t.contains("005930"))
        assertFalse(t.contains("T"))
        assertTrue(t.any { it.contains("Samsung Electronics") })
        assertTrue(t.contains("Bitcoin"))
        // Die Kachel ohne Veränderung hat ihren Anteil und die Legende erklärt die Farbe
        assertTrue(t.any { it.contains("der Fläche") })
        assertTrue(t.any { it.contains("keine Veränderung bekannt") })
        // Skala mit Prozentwerten und dem Hinweis auf die Sättigung
        assertTrue(t.any { it.contains("Farbe voll ab ±3 %") })
        assertTrue(t.contains("-3 %") || t.contains("−3 %"))
    }

    @Test
    fun heatmapNamenZuerstFuerDasDepot() {
        val kacheln = listOf(kachel("UBER.WA", "Uber Technologies, Inc.", 90.0, 0.1), kachel("EUNL.DE", "iShares Core MSCI World", 1800.0, 0.0), kachel("AAPL", "Apple Inc.", 1800.0, -0.05))
        val b = BildExporte.HeatBild("Heatmap · Mein Depot", "Heute", "18.11.2026, 21:56", kacheln, false, 3.0, namenZuerst = true)
        val t = texteVon(BildExporte.heatmap(b, true)).map { it.text }
        assertTrue(t.any { it.contains("Apple") })
        assertFalse(t.contains("EUNL"))
    }

    @Test
    fun kurzNameLaesstRechtsformenWeg() {
        assertEquals("Samsung Electronics", BildExporte.kurzName("Samsung Electronics Co., Ltd"))
        assertEquals("Apple", BildExporte.kurzName("Apple Inc."))
        assertEquals("Deere", BildExporte.kurzName("Deere & Company"))
        assertEquals("Home Depot", BildExporte.kurzName("The Home Depot, Inc."))
        // Ein Name, der nur aus Rechtsform besteht, bleibt ganz
        assertEquals("Holding", BildExporte.kurzName("Holding"))
    }

    @Test
    fun dateinameDerHeatmapUnterscheidetDieGruppierung() {
        val a = BildExporte.dateiname(BildExporte.Art.HEATMAP, "DJIA", "1T", "2026-11-18")
        val b = BildExporte.dateiname(BildExporte.Art.HEATMAP, "DJIA", "1T-branche", "2026-11-18")
        val c = BildExporte.dateiname(BildExporte.Art.HEATMAP, "DJIA", "1T-region", "2026-11-18")
        assertEquals(3, setOf(a, b, c).size)
        assertEquals("tryfolio-heatmap-DJIA-1T-branche-2026-11-18.png", b)
    }

    // Bilder zur Sichtkontrolle: als PDF in build/test-svg (Seite wie im Export, ohne Android)
    private fun pdf(name: String, seite: ExportSeite) {
        runCatching { File("build/test-svg").apply { mkdirs() }.resolve("$name.pdf").writeBytes(app.tryfolio.engine.ExportPdf.schreiben(listOf(seite), name)) }
    }

    @Test
    fun bilderZurSichtkontrolle() {
        pdf("depot", BildExporte.depot(depotBild(false), true))
        pdf("depot-prozent", BildExporte.depot(depotBild(true), true))
        val dow = listOf(
            Triple("MSFT", "Microsoft Corporation", 3600.0), Triple("AAPL", "Apple Inc.", 3900.0), Triple("NVDA", "NVIDIA Corporation", 4300.0), Triple("AMZN", "Amazon.com, Inc.", 2400.0),
            Triple("GOOGL", "Alphabet Inc.", 3000.0), Triple("JPM", "JPMorgan Chase & Co.", 800.0), Triple("V", "Visa Inc.", 650.0), Triple("WMT", "Walmart Inc.", 780.0),
            Triple("UNH", "UnitedHealth Group Incorporated", 300.0), Triple("HD", "The Home Depot, Inc.", 400.0), Triple("CAT", "Caterpillar Inc.", 230.0), Triple("KO", "The Coca-Cola Company", 300.0),
            Triple("MMM", "3M Company", 80.0), Triple("SHW", "The Sherwin-Williams Company", 90.0), Triple("TRV", "The Travelers Companies, Inc.", 60.0), Triple("HON", "Honeywell International Inc.", 140.0),
            Triple("DIS", "The Walt Disney Company", 200.0), Triple("AMGN", "Amgen Inc.", 150.0), Triple("BA", "The Boeing Company", 130.0), Triple("DE", "Deere & Company", 130.0),
        )
        val gruppen = listOf("Internet und Software", "Kaufhäuser und Einzelhandel", "Elektronik und Halbleiter", "Banken und Finanzen", "Pharma und Kosmetik", "Industrie")
        val kacheln = dow.mapIndexed { i, (sy, n, g) -> kachel(sy, n, g, ((i * 37) % 90 - 45) / 10.0, gruppen[i % gruppen.size]) }
        pdf("heatmap-dow-branche", BildExporte.heatmap(BildExporte.HeatBild("Heatmap · Dow Jones · nach Branche", "Heute", "18.11.2026, 21:56", kacheln, true, 3.0, flaeche = "Fläche: Börsenwert", gesamt = 30), true))
        val etf = listOf(kachel("AAPL", "Apple Inc.", 5.1, -0.1), kachel("NVDA", "NVIDIA", 4.8, -3.4), kachel("MSFT", "Microsoft", 4.2, 0.2), kachel("AMZN", "Amazon", 2.9, 3.7), kachel("", "Sonstige", 83.0, null))
        pdf("heatmap-etf", BildExporte.heatmap(BildExporte.HeatBild("Heatmap · iShares Core MSCI World", "Heute", "18.11.2026, 21:46", etf, false, 3.0, quelle = "Größte Positionen laut Yahoo Finance, Kurse vom 18.11.2026", flaeche = "Fläche: Anteil im Fonds", anteilAnzeigen = true), true))
        val depot = listOf(kachel("EUNL.DE", "iShares Core MSCI World", 1818.0, 0.02), kachel("AAPL", "Apple Inc.", 1814.0, -0.05), kachel("SAP.DE", "SAP SE", 1780.0, -4.97), kachel("BTC-EUR", "Bitcoin", 903.0, -3.52), kachel("NVDA", "NVIDIA Corporation", 453.0, -3.08), kachel("UBER.WA", "Uber Technologies, Inc.", 90.0, 0.1))
        pdf("heatmap-depot", BildExporte.heatmap(BildExporte.HeatBild("Heatmap · Mein Depot", "Heute", "18.11.2026, 21:56", depot, false, 3.0, flaeche = "Fläche: Positionswert im Depot, ohne Hebelprodukte und Wetten", namenZuerst = true, stellen = 2), true))
        assertTrue(File("build/test-svg/depot.pdf").exists())
    }

    @Test
    fun zerlegungenSindGetrenntUndSummierenNieUeber100() {
        val (e, v) = alphabet()
        val halter = halterListe(e, v)
        val m = strukturOrg(e, halter, v, true, emptySet())
        // Zwei beschriftete Gruppen, jede Klasse und jeder Eigentuemer haengt an genau einer
        assertEquals("Nach Aktienklasse", m.knoten.first { it.id == "z-klasse" }.titel)
        assertEquals("Nach Eigentümer", m.knoten.first { it.id == "z-eigner" }.titel)
        assertTrue(m.kanten.filter { it.von.startsWith("g-") }.all { it.nach == "z-klasse" })
        assertEquals("z-eigner", m.kanten.first { it.von == "h-2" }.nach)
        // Die Uebrigen sind der Rest nach der Gruppe (54,3 % Stimmen), nicht nach den Gruendern in ihr
        val uebrige = halter.first { it.art == Struktur.Art.STREUBESITZ }
        val (_, stimmen) = eignerAnteile(uebrige, halter, v)
        assertEquals(45.7, stimmen!!, 0.01)
        val s = strukturSummen(e, halter, v)
        for (x in listOf(s.klasseKapital, s.klasseStimmen, s.eignerKapital, s.eignerStimmen)) if (x != null) assertTrue("Summe $x", x <= 100.05)
        assertEquals(100.0, s.klasseKapital!!, 0.05)
        assertEquals(100.0, s.eignerStimmen!!, 0.05)
        // Ohne vollstaendige Gruppe steht "Bekannt" statt "Summe"
        val z = m.knoten.first { it.id == "z-eigner" }.unter.orEmpty()
        assertTrue(z, z.startsWith("Bekannt") || z.startsWith("Summe"))
        assertTrue(m.knoten.first { it.id == "z-klasse" }.unter.orEmpty().startsWith("Summe"))
    }
}
