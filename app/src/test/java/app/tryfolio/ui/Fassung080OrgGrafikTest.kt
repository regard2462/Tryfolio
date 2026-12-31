package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import app.tryfolio.data.Lang
import app.tryfolio.engine.Konzern
import app.tryfolio.engine.Konzern.Rolle
import app.tryfolio.engine.LaenderPolitik
import app.tryfolio.engine.OrgGrafik
import app.tryfolio.engine.OrgGrafik.Kante
import app.tryfolio.engine.OrgGrafik.KantenArt
import app.tryfolio.engine.OrgGrafik.Knoten
import app.tryfolio.engine.OrgGrafik.KnotenArt
import app.tryfolio.engine.OrgGrafik.Ziel
import app.tryfolio.engine.Struktur
import app.tryfolio.engine.StrukturRegeln
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.OrgGrafikTexte
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element

// Org chart as graphic: graphic model per org chart from small sample models, layout without overlap and with paths
// outside foreign boxes, grouping with many children, tapping, SVG.
class Fassung080OrgGrafikTest {

    @Before
    fun inGerman() { I18n.lang = Lang.DE }

    // ---- Helpers: sizes without font measurement

    private fun el(text: String, i: Int, rolle: OrgRolle) = OrgTextEl(10f, 7f + i * 14f, null, listOf(SvgZeile(text, 0f, 11f)), 12f, 400, rolle)

    private fun contentOf(m: OrgGrafik.Modell): Map<String, OrgInhalt> = m.knoten.associate { n ->
        val texte = ArrayList<OrgTextEl>()
        val treffer = ArrayList<OrgTreffer>()
        var i = 0
        texte += el(n.titel, i++, OrgRolle.TITEL)
        n.unter?.let { texte += el(it, i++, OrgRolle.UNTER) }
        for (z in n.zeilen) {
            val oben = 7f + i * 14f
            texte += el(z.text, i++, OrgRolle.ZEILE)
            z.unter?.let { texte += el(it, i++, OrgRolle.ZEILE_UNTER) }
            if (z.ziel != null) treffer += OrgTreffer(oben, 7f + i * 14f - oben, z.ziel)
        }
        val breit = texte.maxOf { t -> t.zeilen.first().text.length } * 7f + 24f + (if (n.art == KnotenArt.GRUPPE) 26f else 0f)
        n.id to OrgInhalt(max(breit, 90f), 14f + i * 14f, texte, treffer)
    }

    private fun labels(m: OrgGrafik.Modell): Map<Int, OrgInhalt> =
        m.kanten.withIndex().filter { !it.value.text.isNullOrBlank() }.associate { (i, k) ->
            val t = k.text.orEmpty()
            i to OrgInhalt(t.length * 6f + 10f, 16f, listOf(OrgTextEl(5f, 3f, null, listOf(SvgZeile(t, 0f, 11f)), 10f, 400, OrgRolle.LABEL)))
        }

    private fun arrange(m: OrgGrafik.Modell, ink: Map<String, OrgInhalt> = contentOf(m), lab: Map<Int, OrgInhalt> = labels(m)) = OrgGrafik.arrange(
        m, ink.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, lab.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, OrgGrafik.Mass.forItem(1f),
    )

    // ---- Helpers: geometry

    private fun rectanglesOverlap(a: OrgGrafik.Kasten, b: OrgGrafik.Kasten): Boolean =
        a.x < b.x + b.b && b.x < a.x + a.b && a.y < b.y + b.h && b.y < a.y + a.h

    // Axis-parallel segment inside the rectangle shrunk by 0.5: touching at the edge does not count
    private fun intersects(x1: Float, y1: Float, x2: Float, y2: Float, k: OrgGrafik.Kasten): Boolean {
        val rx0 = k.x + 0.5f; val rx1 = k.x + k.b - 0.5f; val ry0 = k.y + 0.5f; val ry1 = k.y + k.h - 0.5f
        return min(x1, x2) < rx1 && max(x1, x2) > rx0 && min(y1, y2) < ry1 && max(y1, y2) > ry0
    }

    private fun checkIt(an: OrgGrafik.Anordnung) {
        val ks = an.kaesten.values.toList()
        for (i in ks.indices) for (j in i + 1 until ks.size) assertFalse("${ks[i].id} und ${ks[j].id} ueberlappen", rectanglesOverlap(ks[i], ks[j]))
        for (p in an.pfade) {
            assertTrue(p.punkte.size >= 2)
            for (s in 0 until p.punkte.size - 1) {
                val a = p.punkte[s]; val b = p.punkte[s + 1]
                assertTrue("Strecke nicht rechtwinklig", abs(a.x - b.x) < 0.01f || abs(a.y - b.y) < 0.01f)
                for (k in ks) assertFalse("Pfad ${p.kante.von} nach ${p.kante.nach} schneidet ${k.id}", intersects(a.x, a.y, b.x, b.y, k))
            }
            if (p.beschriftet) {
                for (k in ks) {
                    val l = OrgGrafik.Kasten("l", p.lx - p.lb / 2f, p.ly - p.lh / 2f, p.lb, p.lh)
                    assertFalse("Beschriftung ${p.kante.text} liegt auf ${k.id}", rectanglesOverlap(l, k))
                }
            }
        }
    }

    private fun edgeOf(m: OrgGrafik.Modell, von: String, nach: String): Kante = m.kanten.first { it.von == von && it.nach == nach }

    private fun ids(m: OrgGrafik.Modell) = m.knoten.map { it.id }

    // ---- Sample models

    private fun groupStructure(land: String, mehrToechter: Boolean = false): Konzern.Daten {
        val leitung = listOf(
            Konzern.Person("Anna Aufsicht", "Q1", listOf(Rolle.VORSITZ)),
            Konzern.Person("Bernd Beirat", "", listOf(Rolle.MITGLIED)),
            Konzern.Person("Carla Chefin", "Q3", listOf(Rolle.CEO), seit = "2019"),
            Konzern.Person("Dirk Finanz", "", listOf(Rolle.CFO)),
        )
        val toechter = if (!mehrToechter) listOf(Konzern.Tochter("Beta GmbH", "DE", 100.0), Konzern.Tochter("Beta Inc", "US", 51.0, "BETA"))
        else (1..12).map { Konzern.Tochter("Tochter %02d".format(it), "DE", if (it == 1) 80.0 else null) } +
            listOf("FR", "IT", "ES", "NL", "BE", "AT", "CH", "PL", "CZ").map { Konzern.Tochter("Filiale $it", it) }
        return Konzern.Daten(land = land, mutter = "Holding AG", leitung = leitung, toechter = toechter)
    }

    private fun corporateGroupModel(d: Konzern.Daten, offen: Set<String> = emptySet(), segmente: List<Konzern.Segment> = emptyList()) =
        corporateGroupOrg(d, "Alpha", segmente, mapOf("Holding AG" to "HOLD", "Tochter 02" to "TT2"), { it }, true, offen)

    @Test
    fun groupTwoTierGerman() {
        val m = corporateGroupModel(groupStructure("DE"), segmente = listOf(Konzern.Segment("Cloud", 0.6), Konzern.Segment("Werbung", 0.4)))
        assertEquals(listOf("mutter", "hv", "organ-aufsichtsrat", "organ-vorstand", "firma"), ids(m).take(5))
        assertEquals(KantenArt.ANTEIL, edgeOf(m, "mutter", "hv").art)
        assertEquals(KantenArt.WAEHLT, edgeOf(m, "hv", "organ-aufsichtsrat").art)
        assertTrue(KantenArt.WAEHLT.gestrichelt)
        assertEquals("wählt", edgeOf(m, "hv", "organ-aufsichtsrat").text)
        assertEquals(KantenArt.FUEHRT, edgeOf(m, "organ-aufsichtsrat", "organ-vorstand").art)
        assertEquals(KantenArt.FUEHRT, edgeOf(m, "organ-vorstand", "firma").art)
        // Parent with ticker opens the security
        assertTrue((m.knoten.first { it.id == "mutter" }.ziel as Ziel.Wert).symbol == "HOLD")
        // Persons: tappable only with ID, in the management board CEO before CFO
        val ar = m.knoten.first { it.id == "organ-aufsichtsrat" }
        assertEquals(listOf("Anna Aufsicht", "Bernd Beirat"), ar.zeilen.map { it.text })
        assertTrue(ar.zeilen[0].ziel is Ziel.Person)
        // Person without ID: info sheet with search by name and company
        assertEquals("Alpha", (ar.zeilen[1].ziel as Ziel.Info).firma)
        val vs = m.knoten.first { it.id == "organ-vorstand" }
        assertEquals(listOf("Carla Chefin", "Dirk Finanz"), vs.zeilen.map { it.text })
        // Segments with share on the edge
        assertEquals(Fmt.pct(60.0, 0) + " vom Umsatz", edgeOf(m, "firma", "seg-0").text)
        assertEquals(KantenArt.ANTEIL, edgeOf(m, "firma", "seg-1").art)
        assertEquals(KnotenArt.HERVOR, m.knoten.first { it.id == "firma" }.art)
        checkIt(arrange(m))
    }

    @Test
    fun groupOneTierUs() {
        val d = Konzern.Daten(
            land = "US", leitung = listOf(
                Konzern.Person("Vera Vorsitz", "", listOf(Rolle.VORSITZ)),
                Konzern.Person("Carl Chef", "Q9", listOf(Rolle.CEO, Rolle.VORSITZ)),
            ),
        )
        val m = corporateGroupModel(d)
        assertEquals(listOf("hv", "organ-board", "organ-officers", "firma"), ids(m).take(4))
        assertFalse("mutter" in ids(m))
        assertEquals("bestellt", edgeOf(m, "organ-board", "organ-officers").text)
        checkIt(arrange(m))
    }

    @Test
    fun groupWithoutManagementOnlyParentAndCompany() {
        val m = corporateGroupModel(Konzern.Daten(mutter = "Holding AG"))
        assertEquals(listOf("mutter", "firma"), ids(m))
        assertEquals("Eigentümer", edgeOf(m, "mutter", "firma").text)
        checkIt(arrange(m))
    }

    @Test
    fun personListFromFiveWithMore() {
        val leitung = (1..8).map { Konzern.Person("Person $it", "", listOf(Rolle.VORSITZ)) }
        val d = Konzern.Daten(land = "DE", leitung = leitung)
        val zu = corporateGroupModel(d).knoten.first { it.id == "organ-aufsichtsrat" }
        assertEquals(6, zu.zeilen.size)
        assertEquals("Weitere 3", zu.zeilen.last().text)
        val auf = corporateGroupModel(d, setOf("personen:aufsichtsrat")).knoten.first { it.id == "organ-aufsichtsrat" }
        assertEquals(9, auf.zeilen.size)
        assertEquals("Weniger", auf.zeilen.last().text)
        assertEquals("personen:aufsichtsrat", (auf.zeilen.last().ziel as Ziel.Umschalten).schluessel)
    }

    @Test
    fun subsidiariesGroupedByCountry() {
        val d = groupStructure("DE", mehrToechter = true)
        // Closed: 8 countries plus "Weitere 2" (2 more)
        val zu = corporateGroupModel(d)
        val laender = zu.knoten.filter { it.art == KnotenArt.GRUPPE }
        assertEquals(8, laender.size)
        assertEquals("Weitere 2", zu.knoten.first { it.id == "w-laender" }.titel)
        assertEquals("12 Tochterunternehmen", laender.first { it.id == "land-DE" }.unter)
        assertEquals("1 Tochterunternehmen", laender.first { it.id == "land-FR" }.unter)
        assertTrue(zu.knoten.none { it.id.startsWith("t-") })
        // All countries
        val alle = corporateGroupModel(d, setOf("alle:laender"))
        assertEquals(10, alle.knoten.count { it.art == KnotenArt.GRUPPE })
        assertEquals("Weniger", alle.knoten.first { it.id == "w-laender" }.titel)
        // One country open: six subsidiaries and "Weitere 6"
        val offen = corporateGroupModel(d, setOf("land-DE"))
        assertEquals(6, offen.knoten.count { it.id.startsWith("t-DE-") })
        assertEquals("Weitere 6", offen.knoten.first { it.id == "w-land-DE" }.titel)
        assertTrue(offen.knoten.first { it.id == "land-DE" }.offen)
        assertEquals(Fmt.pct(80.0, 1), edgeOf(offen, "land-DE", "t-DE-0").text)
        assertEquals(KantenArt.GEHOERT, edgeOf(offen, "land-DE", "t-DE-2").art)
        assertEquals("TT2", (offen.knoten.first { it.id == "t-DE-1" }.ziel as Ziel.Wert).symbol)
        // All subsidiaries of the country
        val voll = corporateGroupModel(d, setOf("land-DE", "alle:land-DE"))
        assertEquals(12, voll.knoten.count { it.id.startsWith("t-DE-") })
        assertEquals("Weniger", voll.knoten.first { it.id == "w-land-DE" }.titel)
        for (m in listOf(zu, alle, offen, voll)) checkIt(arrange(m))
        // The tap on the country box toggles, on the subsidiary with ticker opens the security
        assertEquals("land-DE", (zu.knoten.first { it.id == "land-DE" }.ziel as Ziel.Umschalten).schluessel)
    }

    @Test
    fun ownersWithShareClassesRootBelow() {
        val e = Struktur.Ergebnis(
            firma = "Alpha", mutter = "Holding AG",
            gattungen = listOf(
                Struktur.Gattung("A", "Class A", kuerzel = "ALP.A", stimmen = 1.0, aktien = 100.0),
                Struktur.Gattung("B", "Class B", kuerzel = "ALP.B", stimmen = 10.0, aktien = 10.0),
                Struktur.Gattung("ADR", "ADS", art = Struktur.GArt.ADS, basis = "A"),
            ),
            halter = (1..7).map { Struktur.Halter("Halter $it", if (it == 1) Struktur.Art.PERSON else Struktur.Art.FONDS, kapital = 10.0 - it, stimmen = if (it == 1) 50.0 else null, gattung = if (it == 1) "B" else null) },
        )
        val v = StrukturRegeln.distributionOf(e.gattungen)
        val m = structureOrg(e, holderList(e, v), v, true, emptySet())
        assertTrue(m.wurzelUnten)
        // ADS does not count as a share class
        assertTrue("g-ADR" !in ids(m))
        assertEquals(KantenArt.ANTEIL, edgeOf(m, "g-B", "z-klasse").art)
        assertNotNull(edgeOf(m, "g-B", "z-klasse").text)
        // Holder 1 belongs to share class B, the others without class, with several classes, directly to the company
        assertEquals("g-B", m.kanten.first { it.von == "h-0" }.nach)
        assertEquals("z-eigner", m.kanten.first { it.von == "h-1" }.nach)
        // Five holders plus "Weitere n" (the list can still contain the row of the free float)
        val liste = holderList(e, v)
        assertTrue(liste.size >= 7)
        assertEquals(5, m.knoten.count { it.id.startsWith("h-") })
        assertEquals("Weitere ${liste.size - 5}", m.knoten.first { it.id == "w-halter" }.titel)
        val voll = structureOrg(e, liste, v, true, setOf("alle:halter"))
        assertEquals(liste.size, voll.knoten.count { it.id.startsWith("h-") })
        assertEquals("Weniger", voll.knoten.first { it.id == "w-halter" }.titel)
        // Owners at the top, company at the bottom
        val an = arrange(m)
        assertTrue(an.kaesten.getValue("h-0").y < an.kaesten.getValue("g-B").y)
        assertTrue(an.kaesten.getValue("g-B").y < an.kaesten.getValue("firma").y)
        assertTrue(an.kaesten.getValue("mutter").y < an.kaesten.getValue("firma").y)
        checkIt(an)
    }

    @Test
    fun ownersWithoutClassesLinkDirectly() {
        val e = Struktur.Ergebnis(firma = "Alpha", halter = listOf(Struktur.Halter("Max", Struktur.Art.PERSON, kapital = 12.0)))
        val v = StrukturRegeln.distributionOf(e.gattungen)
        val m = structureOrg(e, holderList(e, v), v, true, emptySet())
        assertEquals("firma", m.kanten.first { it.von == "h-0" }.nach)
        checkIt(arrange(m))
    }

    // ---- Politics

    private fun text(de: String, en: String = de) = LaenderPolitik.Text(de, en)

    private fun officeInfo(a: String, n: String, seit: String? = null) = LaenderPolitik.Amt(text(a), text(n), seit)

    private fun parliamentInfo(zwei: Boolean): LaenderPolitik.Parlament {
        val k = if (zwei) listOf(
            LaenderPolitik.Kammer(text("Bundestag"), 630, LaenderPolitik.KammerArt.UNTER),
            LaenderPolitik.Kammer(text("Bundesrat"), 69, LaenderPolitik.KammerArt.OBER),
        ) else listOf(LaenderPolitik.Kammer(text("Kongress"), 435, LaenderPolitik.KammerArt.UNTER))
        return LaenderPolitik.Parlament(if (zwei) text("Bundestag und Bundesrat") else null, k, null, emptyList(), null)
    }

    @Test
    fun countrySystemWithTwoChambers() {
        val m = politicalSystemOrg(
            true, "Parlamentarische Republik", "Die Regierung ist dem Parlament verantwortlich.",
            "Frank Steinmeier", officeInfo("Bundespräsident", "Frank Steinmeier", "2017-03-19"), "Friedrich Merz", officeInfo("Bundeskanzler", "Friedrich Merz"),
            parliamentInfo(true), "Bundesverfassungsgericht", LaenderPolitik.Wahl(text("Bundestagswahl"), "2029-02"), "PARL_REP",
        )
        assertEquals(listOf("form", "oberhaupt", "chef", "parlament", "gericht", "wahl"), ids(m))
        val p = m.knoten.first { it.id == "parlament" }
        assertEquals("Bundestag und Bundesrat", p.titel)
        assertEquals(listOf("Bundestag", "Bundesrat"), p.zeilen.map { it.text })
        // Parliament controls the government: dashed arrow, not a main edge
        val k = edgeOf(m, "parlament", "chef")
        assertEquals(KantenArt.KONTROLLIERT, k.art)
        assertFalse(k.haupt)
        assertEquals("kontrolliert", k.text)
        val an = arrange(m)
        // The head of government hangs one level below the head of state
        assertTrue(an.kaesten.getValue("chef").y > an.kaesten.getValue("oberhaupt").y)
        assertTrue(an.kaesten.getValue("parlament").y < an.kaesten.getValue("chef").y)
        checkIt(an)
    }

    @Test
    fun presidentialSystemOneHeadWithoutOversight() {
        val a = officeInfo("Präsident", "Jane Doe")
        val m = politicalSystemOrg(true, null, null, "Jane Doe", a, "Jane Doe", a, parliamentInfo(false), null, null, "PRAES")
        assertEquals(listOf("form", "spitze", "parlament"), ids(m))
        assertTrue(m.kanten.none { it.art == KantenArt.KONTROLLIERT })
        assertEquals("Staatsform", m.knoten.first { it.id == "form" }.titel)
        checkIt(arrange(m))
    }

    private fun authorityOf(a: LaenderPolitik.Art, n: String, url: String? = null) =
        LaenderPolitik.Behoerde(a, text(n), null, null, url, null, if (a == LaenderPolitik.Art.ZENTRALBANK) true else null)

    private fun countryOf(b: List<LaenderPolitik.Behoerde>) = LaenderPolitik.Land(null, null, officeInfo("Kanzler", "Friedrich Merz"), null, null, null, b)

    @Test
    fun authoritiesWithAndWithoutList() {
        val l = countryOf(
            listOf(
                authorityOf(LaenderPolitik.Art.ZENTRALBANK, "Bundesbank", "https://www.bundesbank.de"), authorityOf(LaenderPolitik.Art.FINANZAUFSICHT, "BaFin"),
                authorityOf(LaenderPolitik.Art.WERTPAPIERAUFSICHT, "ESMA-Stelle"), authorityOf(LaenderPolitik.Art.BOERSE, "Börse Frankfurt"),
                authorityOf(LaenderPolitik.Art.STEUER, "Finanzamt"),
            ),
        )
        val m = authoritiesOrg(true, l, 2.0)
        assertEquals("regierung", ids(m).first())
        assertEquals(3, m.knoten.count { it.id.startsWith("gr.") })
        assertEquals(5, m.knoten.count { it.id.startsWith("b-") })
        // Supervision points dashed at the exchange
        val k = m.kanten.first { it.art == KantenArt.KONTROLLIERT }
        assertFalse(k.haupt)
        assertEquals("beaufsichtigt", k.text)
        assertEquals(m.knoten.first { it.titel == "ESMA-Stelle" }.id, k.von)
        assertEquals(m.knoten.first { it.titel == "Börse Frankfurt" }.id, k.nach)
        // Central bank: policy rate and independence as rows, website as target
        val zb = m.knoten.first { it.titel == "Bundesbank" }
        assertEquals(2, zb.zeilen.size)
        assertEquals("https://www.bundesbank.de", (zb.ziel as Ziel.Info).url)
        checkIt(arrange(m))
        // Empty list: only the government
        val leer = authoritiesOrg(true, countryOf(emptyList()), null)
        assertEquals(listOf("regierung"), ids(leer))
        assertTrue(leer.kanten.isEmpty())
        checkIt(arrange(leer))
    }

    @Test
    fun authoritiesOnlyOneTypeWithoutExchange() {
        val m = authoritiesOrg(true, countryOf(listOf(authorityOf(LaenderPolitik.Art.ZENTRALBANK, "Notenbank"))), null)
        assertEquals(3, m.knoten.size)
        assertTrue(m.kanten.none { it.art == KantenArt.KONTROLLIERT })
        checkIt(arrange(m))
    }

    // ---- Layout

    private fun k(id: String, art: KnotenArt = KnotenArt.NORMAL) = Knoten(id, "Kasten $id", art = art)

    @Test
    fun layoutWithBackwardAndSkippingEdges() {
        val m = OrgGrafik.Modell(
            listOf(k("A"), k("B"), k("C")),
            listOf(
                Kante("A", "B", KantenArt.GEHOERT), Kante("B", "C", KantenArt.FUEHRT),
                // back upwards: around the side
                Kante("C", "A", KantenArt.WAEHLT, "wählt", haupt = false),
                // one level skipped
                Kante("A", "C", KantenArt.KONTROLLIERT, "prüft", haupt = false),
            ),
        )
        val an = arrange(m)
        checkIt(an)
        val a = an.kaesten.getValue("A")
        val c = an.kaesten.getValue("C")
        val zurueck = an.pfade.first { it.kante.von == "C" }
        // The arrow arrives at A from below and the path goes around outside the boxes
        assertEquals(a.y + a.h, zurueck.punkte.last().y, 0.01f)
        assertTrue(zurueck.punkte.last().x in a.x..(a.x + a.b))
        assertEquals(c.y, zurueck.punkte.first().y, 0.01f)
        val aussen = zurueck.punkte.maxOf { it.x }
        assertTrue(aussen > an.kaesten.values.maxOf { it.x + it.b })
        assertTrue(zurueck.beschriftet)
        assertTrue(an.rechts >= aussen)
    }

    @Test
    fun layoutSiblingConnections() {
        val m = OrgGrafik.Modell(
            listOf(k("A"), k("B1"), k("B2"), k("B3")),
            listOf(
                Kante("A", "B1", KantenArt.GEHOERT), Kante("A", "B2", KantenArt.GEHOERT), Kante("A", "B3", KantenArt.GEHOERT),
                Kante("B1", "B2", KantenArt.KONTROLLIERT, haupt = false),
                Kante("B1", "B3", KantenArt.KONTROLLIERT, "prüft", haupt = false),
            ),
        )
        val an = arrange(m)
        checkIt(an)
        // Boxes of one level stand side by side, the parents in the middle above
        val b1 = an.kaesten.getValue("B1"); val b2 = an.kaesten.getValue("B2"); val b3 = an.kaesten.getValue("B3")
        assertTrue(b1.x + b1.b < b2.x && b2.x + b2.b < b3.x)
        assertEquals(b1.y + b1.h / 2f, b3.y + b3.h / 2f, 0.01f)
        assertEquals(an.kaesten.getValue("A").cx, b2.cx, 0.01f)
        // Adjacent without label: straight line between the boxes
        val direkt = an.pfade.first { it.kante.von == "B1" && it.kante.nach == "B2" }
        assertEquals(2, direkt.punkte.size)
        // Not adjacent: via the lane above the level
        val bogen = an.pfade.first { it.kante.nach == "B3" && !it.kante.haupt }
        assertTrue(bogen.punkte.size >= 3)
        assertTrue(bogen.punkte.all { it.y <= max(b1.y, b3.y) + 0.01f })
    }

    @Test
    fun layoutManyChildrenSideBySide() {
        val kinder = (1..30).map { k("K$it") }
        val m = OrgGrafik.Modell(listOf(k("W")) + kinder, kinder.map { Kante("W", it.id, KantenArt.GEHOERT) })
        val an = arrange(m)
        checkIt(an)
        assertEquals(31, an.kaesten.size)
        // The root is centred above the children (boxes "K1" to "K9" narrower than "K10" to "K30", hence up to 2 points deviation)
        val w = an.kaesten.getValue("W")
        assertEquals((an.kaesten.getValue("K1").cx + an.kaesten.getValue("K30").cx) / 2f, w.cx, 2f)
    }

    @Test
    fun layoutSeveralRootsAndEmptyModel() {
        val m = OrgGrafik.Modell(listOf(k("A"), k("B"), k("A1")), listOf(Kante("A", "A1", KantenArt.GEHOERT)))
        val an = arrange(m)
        checkIt(an)
        assertTrue(an.kaesten.getValue("A").cx < an.kaesten.getValue("B").cx)
        val leer = OrgGrafik.arrange(OrgGrafik.Modell(emptyList(), emptyList()), emptyMap(), emptyMap(), OrgGrafik.Mass.forItem(1f))
        assertTrue(leer.kaesten.isEmpty())
    }

    @Test
    fun layoutSurvivesCycleAndForeignEdges() {
        // Main edges in a cycle and edges to unknown nodes break nothing
        val m = OrgGrafik.Modell(
            listOf(k("A"), k("B")),
            listOf(Kante("A", "B", KantenArt.GEHOERT), Kante("B", "A", KantenArt.GEHOERT), Kante("A", "X", KantenArt.GEHOERT), Kante("A", "A", KantenArt.GEHOERT)),
        )
        val an = arrange(m)
        checkIt(an)
        // A to B as tree edge, B to A as additional edge; unknown nodes and loops are dropped
        assertEquals(2, an.pfade.size)
    }

    @Test
    fun layoutRootBelowFlips() {
        val m = OrgGrafik.Modell(
            listOf(k("F", KnotenArt.HERVOR), k("G"), k("H")),
            listOf(Kante("G", "F", KantenArt.ANTEIL, "10 %"), Kante("H", "G", KantenArt.ANTEIL, "5 %")),
            wurzelUnten = true,
        )
        val an = arrange(m)
        checkIt(an)
        assertTrue(an.kaesten.getValue("H").y < an.kaesten.getValue("G").y)
        assertTrue(an.kaesten.getValue("G").y < an.kaesten.getValue("F").y)
        // Arrow ends at the top of the company
        val p = an.pfade.first { it.kante.nach == "F" }
        assertEquals(an.kaesten.getValue("F").y, p.punkte.last().y, 0.01f)
    }

    // ---- Tapping

    @Test
    fun tapOnRowAndBox() {
        val m = corporateGroupModel(groupStructure("DE", mehrToechter = true), setOf("land-DE"))
        val ink = contentOf(m)
        val an = arrange(m, ink)
        val ar = an.kaesten.getValue("organ-aufsichtsrat")
        val person = ink.getValue("organ-aufsichtsrat").treffer.first()
        val z = orgTargetAt(m, an, ink, ar.cx, ar.y + person.y + 2f)
        assertTrue(z is Ziel.Person)
        assertEquals("Anna Aufsicht", (z as Ziel.Person).name)
        // Title row of the box without target
        assertNull(orgTargetAt(m, an, ink, ar.cx, ar.y + 3f))
        // Country box toggles
        val land = an.kaesten.getValue("land-DE")
        assertEquals("land-DE", (orgTargetAt(m, an, ink, land.cx, land.cy) as Ziel.Umschalten).schluessel)
        // Nothing beside it
        assertNull(orgTargetAt(m, an, ink, an.links - 50f, an.oben - 50f))
    }

    // ---- SVG

    private fun sampleColors() = ZFarben(
        Color(0xFFEEEEEE), Color(0xFF1E1E1E), Color(0xFF777777), Color(0xFF999999), Color(0xFF3FB950), Color(0xFFE5883A), Color(0xFFF85149),
        Color(0xFF5B95FF), Color(0xFF2A2A2A), Color(0xFF001133), Color(0xFF101010),
    )

    private fun parse(svg: String): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(ByteArrayInputStream(svg.encodeToByteArray()))

    private fun withClass(d: Document, tag: String, klasse: String): List<Element> {
        val l = d.getElementsByTagName(tag)
        return (0 until l.length).map { l.item(it) as Element }.filter { it.getAttribute("class") == klasse }
    }

    @Test
    fun svgValidWithBoxesEdgesAndEscaping() {
        val m = OrgGrafik.Modell(
            listOf(
                Knoten("a", "Tom & Jerry <Holding> \"A\"", "Unter 'x'", listOf(OrgGrafik.Zeile("Zeile & Co", "klein")), KnotenArt.HERVOR),
                Knoten("b", "Zweiter", art = KnotenArt.GRUPPE, ziel = Ziel.Umschalten("b")),
                Knoten("c", "Dritter", art = KnotenArt.WEITERE),
            ),
            listOf(
                Kante("a", "b", KantenArt.WAEHLT, "wählt"), Kante("a", "c", KantenArt.GEHOERT),
                Kante("c", "a", KantenArt.FUEHRT, "zurück", haupt = false),
            ),
        )
        val ink = contentOf(m)
        val lab = labels(m)
        val an = arrange(m, ink, lab)
        checkIt(an)
        val o = orgShapes(m, an, ink, lab, sampleColors(), 1f)
        val svg = orgSvg(o, an, sampleColors(), 1f)
        val d = parse(svg)
        assertEquals("svg", d.documentElement.tagName)
        assertEquals(3, withClass(d, "rect", "kasten").size)
        // Arrow only on directed edges (two of three), labels as tags
        assertEquals(2, withClass(d, "polygon", "pfeil").size)
        assertEquals(2, withClass(d, "rect", "marke").size)
        // dashed edge (election) and dashed group
        val gestrichelt = withClass(d, "line", "kante").count { it.hasAttribute("stroke-dasharray") }
        assertTrue(gestrichelt >= 1)
        assertTrue(withClass(d, "rect", "kasten").any { it.hasAttribute("stroke-dasharray") })
        // Plus of the group
        assertTrue(withClass(d, "line", "plus").size == 2)
        assertTrue(svg.contains("Tom &amp; Jerry &lt;Holding&gt;"))
        // The text lies after the shapes of its box; no images
        assertFalse(svg.contains("<image"))
        // viewBox covers the drawing with margin
        val vb = d.documentElement.getAttribute("viewBox").split(" ").map { it.toFloat() }
        assertTrue(vb[0] <= an.links - 24f + 0.1f && vb[1] <= an.oben - 24f + 0.1f)
        assertTrue(vb[0] + vb[2] >= an.rechts + 24f - 0.1f && vb[1] + vb[3] >= an.unten + 24f - 0.1f)
    }

    @Test
    fun svgEveryOrgChartTypeIsValid() {
        val e = Struktur.Ergebnis(firma = "Alpha", halter = listOf(Struktur.Halter("Max", Struktur.Art.PERSON, kapital = 12.0)))
        val v = StrukturRegeln.distributionOf(e.gattungen)
        val modelle = listOf(
            corporateGroupModel(groupStructure("DE", mehrToechter = true), setOf("land-DE", "alle:land-DE")),
            structureOrg(e, holderList(e, v), v, true, emptySet()),
            politicalSystemOrg(true, "Republik", null, "A", null, "B", null, parliamentInfo(true), "Gericht", null, "PARL_REP"),
            authoritiesOrg(true, countryOf(listOf(authorityOf(LaenderPolitik.Art.BOERSE, "Börse"), authorityOf(LaenderPolitik.Art.FINANZAUFSICHT, "Aufsicht"))), null),
        )
        for (m in modelle) {
            val ink = contentOf(m)
            val lab = labels(m)
            val an = arrange(m, ink, lab)
            val d = parse(orgSvg(orgShapes(m, an, ink, lab, sampleColors(), 1f), an, sampleColors(), 1f))
            assertEquals(m.knoten.size, withClass(d, "rect", "kasten").size)
        }
    }

    @Test
    fun svgFileName() {
        assertEquals(
            "tryfolio-organigramm-konzern-und-leitung-alphabet-2026-11-14.svg",
            svgFileName("tryfolio-organigramm", "Konzern und Leitung Alphabet", "2026-11-14", "organigramm"),
        )
        assertEquals("tryfolio-organigramm-organigramm-2026-11-14.svg", svgFileName("tryfolio-organigramm", "", "2026-11-14", "organigramm"))
        // The network keeps its file name
        assertEquals("tryfolio-netz-nvidia-2026-11-14.svg", netSvgFileName("Nvidia", "2026-11-14"))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(OrgGrafikTexte.keyOf(true), OrgGrafikTexte.keyOf(false))
        for (s in OrgGrafikTexte.keyOf(true)) {
            assertTrue(s, OrgGrafikTexte.text(true, s, listOf("3")).isNotBlank())
            assertTrue(s, OrgGrafikTexte.text(false, s, listOf("3")).isNotBlank())
        }
        assertEquals("3 more", OrgGrafikTexte.text(false, "weitere", listOf("3")))
    }
}
