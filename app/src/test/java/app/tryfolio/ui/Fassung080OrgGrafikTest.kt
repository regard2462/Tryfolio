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

// Organigramm als Grafik: Grafikmodell je Organigramm aus kleinen Beispielmodellen, Anordnung ohne Ueberlappung und mit Pfaden
// ausserhalb fremder Kaesten, Gruppierung bei vielen Kindern, Antippen, SVG.
class Fassung080OrgGrafikTest {

    @Before
    fun deutsch() { I18n.lang = Lang.DE }

    // ---- Hilfen: Groessen ohne Schriftmessung

    private fun el(text: String, i: Int, rolle: OrgRolle) = OrgTextEl(10f, 7f + i * 14f, null, listOf(SvgZeile(text, 0f, 11f)), 12f, 400, rolle)

    private fun inhalt(m: OrgGrafik.Modell): Map<String, OrgInhalt> = m.knoten.associate { n ->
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

    private fun anordnen(m: OrgGrafik.Modell, ink: Map<String, OrgInhalt> = inhalt(m), lab: Map<Int, OrgInhalt> = labels(m)) = OrgGrafik.anordnen(
        m, ink.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, lab.mapValues { OrgGrafik.Groesse(it.value.b, it.value.h) }, OrgGrafik.Mass.fuer(1f),
    )

    // ---- Hilfen: Geometrie

    private fun ueberlappt(a: OrgGrafik.Kasten, b: OrgGrafik.Kasten): Boolean =
        a.x < b.x + b.b && b.x < a.x + a.b && a.y < b.y + b.h && b.y < a.y + a.h

    // Achsenparallele Strecke im Inneren des Rechtecks, das um 0,5 verkleinert ist: Beruehren am Rand zaehlt nicht
    private fun schneidet(x1: Float, y1: Float, x2: Float, y2: Float, k: OrgGrafik.Kasten): Boolean {
        val rx0 = k.x + 0.5f; val rx1 = k.x + k.b - 0.5f; val ry0 = k.y + 0.5f; val ry1 = k.y + k.h - 0.5f
        return min(x1, x2) < rx1 && max(x1, x2) > rx0 && min(y1, y2) < ry1 && max(y1, y2) > ry0
    }

    private fun pruefe(an: OrgGrafik.Anordnung) {
        val ks = an.kaesten.values.toList()
        for (i in ks.indices) for (j in i + 1 until ks.size) assertFalse("${ks[i].id} und ${ks[j].id} ueberlappen", ueberlappt(ks[i], ks[j]))
        for (p in an.pfade) {
            assertTrue(p.punkte.size >= 2)
            for (s in 0 until p.punkte.size - 1) {
                val a = p.punkte[s]; val b = p.punkte[s + 1]
                assertTrue("Strecke nicht rechtwinklig", abs(a.x - b.x) < 0.01f || abs(a.y - b.y) < 0.01f)
                for (k in ks) assertFalse("Pfad ${p.kante.von} nach ${p.kante.nach} schneidet ${k.id}", schneidet(a.x, a.y, b.x, b.y, k))
            }
            if (p.beschriftet) {
                for (k in ks) {
                    val l = OrgGrafik.Kasten("l", p.lx - p.lb / 2f, p.ly - p.lh / 2f, p.lb, p.lh)
                    assertFalse("Beschriftung ${p.kante.text} liegt auf ${k.id}", ueberlappt(l, k))
                }
            }
        }
    }

    private fun kante(m: OrgGrafik.Modell, von: String, nach: String): Kante = m.kanten.first { it.von == von && it.nach == nach }

    private fun ids(m: OrgGrafik.Modell) = m.knoten.map { it.id }

    // ---- Beispielmodelle

    private fun konzern(land: String, mehrToechter: Boolean = false): Konzern.Daten {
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

    private fun konzernModell(d: Konzern.Daten, offen: Set<String> = emptySet(), segmente: List<Konzern.Segment> = emptyList()) =
        konzernOrg(d, "Alpha", segmente, mapOf("Holding AG" to "HOLD", "Tochter 02" to "TT2"), { it }, true, offen)

    @Test
    fun konzernZweistufigDeutsch() {
        val m = konzernModell(konzern("DE"), segmente = listOf(Konzern.Segment("Cloud", 0.6), Konzern.Segment("Werbung", 0.4)))
        assertEquals(listOf("mutter", "hv", "organ-aufsichtsrat", "organ-vorstand", "firma"), ids(m).take(5))
        assertEquals(KantenArt.ANTEIL, kante(m, "mutter", "hv").art)
        assertEquals(KantenArt.WAEHLT, kante(m, "hv", "organ-aufsichtsrat").art)
        assertTrue(KantenArt.WAEHLT.gestrichelt)
        assertEquals("wählt", kante(m, "hv", "organ-aufsichtsrat").text)
        assertEquals(KantenArt.FUEHRT, kante(m, "organ-aufsichtsrat", "organ-vorstand").art)
        assertEquals(KantenArt.FUEHRT, kante(m, "organ-vorstand", "firma").art)
        // Mutter mit Kuerzel oeffnet das Wertpapier
        assertTrue((m.knoten.first { it.id == "mutter" }.ziel as Ziel.Wert).symbol == "HOLD")
        // Personen: nur mit Kennung antippbar, im Vorstand CEO vor CFO
        val ar = m.knoten.first { it.id == "organ-aufsichtsrat" }
        assertEquals(listOf("Anna Aufsicht", "Bernd Beirat"), ar.zeilen.map { it.text })
        assertTrue(ar.zeilen[0].ziel is Ziel.Person)
        // Person ohne Kennung: Infoblatt mit Suche ueber Name und Firma
        assertEquals("Alpha", (ar.zeilen[1].ziel as Ziel.Info).firma)
        val vs = m.knoten.first { it.id == "organ-vorstand" }
        assertEquals(listOf("Carla Chefin", "Dirk Finanz"), vs.zeilen.map { it.text })
        // Segmente mit Anteil an der Kante
        assertEquals(Fmt.pct(60.0, 0) + " vom Umsatz", kante(m, "firma", "seg-0").text)
        assertEquals(KantenArt.ANTEIL, kante(m, "firma", "seg-1").art)
        assertEquals(KnotenArt.HERVOR, m.knoten.first { it.id == "firma" }.art)
        pruefe(anordnen(m))
    }

    @Test
    fun konzernEinstufigUs() {
        val d = Konzern.Daten(
            land = "US", leitung = listOf(
                Konzern.Person("Vera Vorsitz", "", listOf(Rolle.VORSITZ)),
                Konzern.Person("Carl Chef", "Q9", listOf(Rolle.CEO, Rolle.VORSITZ)),
            ),
        )
        val m = konzernModell(d)
        assertEquals(listOf("hv", "organ-board", "organ-officers", "firma"), ids(m).take(4))
        assertFalse("mutter" in ids(m))
        assertEquals("bestellt", kante(m, "organ-board", "organ-officers").text)
        pruefe(anordnen(m))
    }

    @Test
    fun konzernOhneLeitungNurMutterUndFirma() {
        val m = konzernModell(Konzern.Daten(mutter = "Holding AG"))
        assertEquals(listOf("mutter", "firma"), ids(m))
        assertEquals("Eigentümer", kante(m, "mutter", "firma").text)
        pruefe(anordnen(m))
    }

    @Test
    fun personenListeAbFuenfMitWeitere() {
        val leitung = (1..8).map { Konzern.Person("Person $it", "", listOf(Rolle.VORSITZ)) }
        val d = Konzern.Daten(land = "DE", leitung = leitung)
        val zu = konzernModell(d).knoten.first { it.id == "organ-aufsichtsrat" }
        assertEquals(6, zu.zeilen.size)
        assertEquals("Weitere 3", zu.zeilen.last().text)
        val auf = konzernModell(d, setOf("personen:aufsichtsrat")).knoten.first { it.id == "organ-aufsichtsrat" }
        assertEquals(9, auf.zeilen.size)
        assertEquals("Weniger", auf.zeilen.last().text)
        assertEquals("personen:aufsichtsrat", (auf.zeilen.last().ziel as Ziel.Umschalten).schluessel)
    }

    @Test
    fun toechterNachLandGruppiert() {
        val d = konzern("DE", mehrToechter = true)
        // Zu: 8 Laender plus "Weitere 2"
        val zu = konzernModell(d)
        val laender = zu.knoten.filter { it.art == KnotenArt.GRUPPE }
        assertEquals(8, laender.size)
        assertEquals("Weitere 2", zu.knoten.first { it.id == "w-laender" }.titel)
        assertEquals("12 Tochterunternehmen", laender.first { it.id == "land-DE" }.unter)
        assertEquals("1 Tochterunternehmen", laender.first { it.id == "land-FR" }.unter)
        assertTrue(zu.knoten.none { it.id.startsWith("t-") })
        // Alle Laender
        val alle = konzernModell(d, setOf("alle:laender"))
        assertEquals(10, alle.knoten.count { it.art == KnotenArt.GRUPPE })
        assertEquals("Weniger", alle.knoten.first { it.id == "w-laender" }.titel)
        // Ein Land offen: sechs Toechter und "Weitere 6"
        val offen = konzernModell(d, setOf("land-DE"))
        assertEquals(6, offen.knoten.count { it.id.startsWith("t-DE-") })
        assertEquals("Weitere 6", offen.knoten.first { it.id == "w-land-DE" }.titel)
        assertTrue(offen.knoten.first { it.id == "land-DE" }.offen)
        assertEquals(Fmt.pct(80.0, 1), kante(offen, "land-DE", "t-DE-0").text)
        assertEquals(KantenArt.GEHOERT, kante(offen, "land-DE", "t-DE-2").art)
        assertEquals("TT2", (offen.knoten.first { it.id == "t-DE-1" }.ziel as Ziel.Wert).symbol)
        // Alle Toechter des Landes
        val voll = konzernModell(d, setOf("land-DE", "alle:land-DE"))
        assertEquals(12, voll.knoten.count { it.id.startsWith("t-DE-") })
        assertEquals("Weniger", voll.knoten.first { it.id == "w-land-DE" }.titel)
        for (m in listOf(zu, alle, offen, voll)) pruefe(anordnen(m))
        // Der Tipp auf den Landeskasten schaltet um, auf die Tochter mit Kuerzel oeffnet das Wertpapier
        assertEquals("land-DE", (zu.knoten.first { it.id == "land-DE" }.ziel as Ziel.Umschalten).schluessel)
    }

    @Test
    fun eigentuemerMitGattungenWurzelUnten() {
        val e = Struktur.Ergebnis(
            firma = "Alpha", mutter = "Holding AG",
            gattungen = listOf(
                Struktur.Gattung("A", "Class A", kuerzel = "ALP.A", stimmen = 1.0, aktien = 100.0),
                Struktur.Gattung("B", "Class B", kuerzel = "ALP.B", stimmen = 10.0, aktien = 10.0),
                Struktur.Gattung("ADR", "ADS", art = Struktur.GArt.ADS, basis = "A"),
            ),
            halter = (1..7).map { Struktur.Halter("Halter $it", if (it == 1) Struktur.Art.PERSON else Struktur.Art.FONDS, kapital = 10.0 - it, stimmen = if (it == 1) 50.0 else null, gattung = if (it == 1) "B" else null) },
        )
        val v = StrukturRegeln.verteilung(e.gattungen)
        val m = strukturOrg(e, halterListe(e, v), v, true, emptySet())
        assertTrue(m.wurzelUnten)
        // ADS zaehlt nicht als Gattung
        assertTrue("g-ADR" !in ids(m))
        assertEquals(KantenArt.ANTEIL, kante(m, "g-B", "z-klasse").art)
        assertNotNull(kante(m, "g-B", "z-klasse").text)
        // Halter 1 gehoert zur Gattung B, die uebrigen ohne Gattung bei mehreren Gattungen direkt zur Firma
        assertEquals("g-B", m.kanten.first { it.von == "h-0" }.nach)
        assertEquals("z-eigner", m.kanten.first { it.von == "h-1" }.nach)
        // Fuenf Halter plus "Weitere n" (die Liste kann noch die Zeile des Streubesitzes enthalten)
        val liste = halterListe(e, v)
        assertTrue(liste.size >= 7)
        assertEquals(5, m.knoten.count { it.id.startsWith("h-") })
        assertEquals("Weitere ${liste.size - 5}", m.knoten.first { it.id == "w-halter" }.titel)
        val voll = strukturOrg(e, liste, v, true, setOf("alle:halter"))
        assertEquals(liste.size, voll.knoten.count { it.id.startsWith("h-") })
        assertEquals("Weniger", voll.knoten.first { it.id == "w-halter" }.titel)
        // Eigentuemer oben, Firma unten
        val an = anordnen(m)
        assertTrue(an.kaesten.getValue("h-0").y < an.kaesten.getValue("g-B").y)
        assertTrue(an.kaesten.getValue("g-B").y < an.kaesten.getValue("firma").y)
        assertTrue(an.kaesten.getValue("mutter").y < an.kaesten.getValue("firma").y)
        pruefe(an)
    }

    @Test
    fun eigentuemerOhneGattungenHalterDirektZurFirma() {
        val e = Struktur.Ergebnis(firma = "Alpha", halter = listOf(Struktur.Halter("Max", Struktur.Art.PERSON, kapital = 12.0)))
        val v = StrukturRegeln.verteilung(e.gattungen)
        val m = strukturOrg(e, halterListe(e, v), v, true, emptySet())
        assertEquals("firma", m.kanten.first { it.von == "h-0" }.nach)
        pruefe(anordnen(m))
    }

    // ---- Politik

    private fun text(de: String, en: String = de) = LaenderPolitik.Text(de, en)

    private fun amt(a: String, n: String, seit: String? = null) = LaenderPolitik.Amt(text(a), text(n), seit)

    private fun parlament(zwei: Boolean): LaenderPolitik.Parlament {
        val k = if (zwei) listOf(
            LaenderPolitik.Kammer(text("Bundestag"), 630, LaenderPolitik.KammerArt.UNTER),
            LaenderPolitik.Kammer(text("Bundesrat"), 69, LaenderPolitik.KammerArt.OBER),
        ) else listOf(LaenderPolitik.Kammer(text("Kongress"), 435, LaenderPolitik.KammerArt.UNTER))
        return LaenderPolitik.Parlament(if (zwei) text("Bundestag und Bundesrat") else null, k, null, emptyList(), null)
    }

    @Test
    fun systemLandMitZweiKammern() {
        val m = systemOrg(
            true, "Parlamentarische Republik", "Die Regierung ist dem Parlament verantwortlich.",
            "Frank Steinmeier", amt("Bundespräsident", "Frank Steinmeier", "2017-03-19"), "Friedrich Merz", amt("Bundeskanzler", "Friedrich Merz"),
            parlament(true), "Bundesverfassungsgericht", LaenderPolitik.Wahl(text("Bundestagswahl"), "2029-02"), "PARL_REP",
        )
        assertEquals(listOf("form", "oberhaupt", "chef", "parlament", "gericht", "wahl"), ids(m))
        val p = m.knoten.first { it.id == "parlament" }
        assertEquals("Bundestag und Bundesrat", p.titel)
        assertEquals(listOf("Bundestag", "Bundesrat"), p.zeilen.map { it.text })
        // Parlament kontrolliert die Regierung: gestrichelter Pfeil, keine Hauptkante
        val k = kante(m, "parlament", "chef")
        assertEquals(KantenArt.KONTROLLIERT, k.art)
        assertFalse(k.haupt)
        assertEquals("kontrolliert", k.text)
        val an = anordnen(m)
        // Der Regierungschef haengt eine Ebene unter dem Staatsoberhaupt
        assertTrue(an.kaesten.getValue("chef").y > an.kaesten.getValue("oberhaupt").y)
        assertTrue(an.kaesten.getValue("parlament").y < an.kaesten.getValue("chef").y)
        pruefe(an)
    }

    @Test
    fun systemPraesidialEinKopfOhneKontrolle() {
        val a = amt("Präsident", "Jane Doe")
        val m = systemOrg(true, null, null, "Jane Doe", a, "Jane Doe", a, parlament(false), null, null, "PRAES")
        assertEquals(listOf("form", "spitze", "parlament"), ids(m))
        assertTrue(m.kanten.none { it.art == KantenArt.KONTROLLIERT })
        assertEquals("Staatsform", m.knoten.first { it.id == "form" }.titel)
        pruefe(anordnen(m))
    }

    private fun behoerde(a: LaenderPolitik.Art, n: String, url: String? = null) =
        LaenderPolitik.Behoerde(a, text(n), null, null, url, null, if (a == LaenderPolitik.Art.ZENTRALBANK) true else null)

    private fun land(b: List<LaenderPolitik.Behoerde>) = LaenderPolitik.Land(null, null, amt("Kanzler", "Friedrich Merz"), null, null, null, b)

    @Test
    fun behoerdenMitUndOhneListe() {
        val l = land(
            listOf(
                behoerde(LaenderPolitik.Art.ZENTRALBANK, "Bundesbank", "https://www.bundesbank.de"), behoerde(LaenderPolitik.Art.FINANZAUFSICHT, "BaFin"),
                behoerde(LaenderPolitik.Art.WERTPAPIERAUFSICHT, "ESMA-Stelle"), behoerde(LaenderPolitik.Art.BOERSE, "Börse Frankfurt"),
                behoerde(LaenderPolitik.Art.STEUER, "Finanzamt"),
            ),
        )
        val m = behoerdenOrg(true, l, 2.0)
        assertEquals("regierung", ids(m).first())
        assertEquals(3, m.knoten.count { it.id.startsWith("gr.") })
        assertEquals(5, m.knoten.count { it.id.startsWith("b-") })
        // Aufsicht zeigt gestrichelt auf die Boerse
        val k = m.kanten.first { it.art == KantenArt.KONTROLLIERT }
        assertFalse(k.haupt)
        assertEquals("beaufsichtigt", k.text)
        assertEquals(m.knoten.first { it.titel == "ESMA-Stelle" }.id, k.von)
        assertEquals(m.knoten.first { it.titel == "Börse Frankfurt" }.id, k.nach)
        // Zentralbank: Leitzins und Unabhaengigkeit als Zeilen, Webseite als Ziel
        val zb = m.knoten.first { it.titel == "Bundesbank" }
        assertEquals(2, zb.zeilen.size)
        assertEquals("https://www.bundesbank.de", (zb.ziel as Ziel.Info).url)
        pruefe(anordnen(m))
        // Leere Liste: nur die Regierung
        val leer = behoerdenOrg(true, land(emptyList()), null)
        assertEquals(listOf("regierung"), ids(leer))
        assertTrue(leer.kanten.isEmpty())
        pruefe(anordnen(leer))
    }

    @Test
    fun behoerdenNurEineArtOhneBoerse() {
        val m = behoerdenOrg(true, land(listOf(behoerde(LaenderPolitik.Art.ZENTRALBANK, "Notenbank"))), null)
        assertEquals(3, m.knoten.size)
        assertTrue(m.kanten.none { it.art == KantenArt.KONTROLLIERT })
        pruefe(anordnen(m))
    }

    // ---- Anordnung

    private fun k(id: String, art: KnotenArt = KnotenArt.NORMAL) = Knoten(id, "Kasten $id", art = art)

    @Test
    fun anordnungMitRueckwaertsUndUeberspringendenKanten() {
        val m = OrgGrafik.Modell(
            listOf(k("A"), k("B"), k("C")),
            listOf(
                Kante("A", "B", KantenArt.GEHOERT), Kante("B", "C", KantenArt.FUEHRT),
                // zurueck nach oben: seitlich herum
                Kante("C", "A", KantenArt.WAEHLT, "wählt", haupt = false),
                // eine Ebene uebersprungen
                Kante("A", "C", KantenArt.KONTROLLIERT, "prüft", haupt = false),
            ),
        )
        val an = anordnen(m)
        pruefe(an)
        val a = an.kaesten.getValue("A")
        val c = an.kaesten.getValue("C")
        val zurueck = an.pfade.first { it.kante.von == "C" }
        // Der Pfeil kommt von unten in A an und der Pfad geht ausserhalb der Kaesten herum
        assertEquals(a.y + a.h, zurueck.punkte.last().y, 0.01f)
        assertTrue(zurueck.punkte.last().x in a.x..(a.x + a.b))
        assertEquals(c.y, zurueck.punkte.first().y, 0.01f)
        val aussen = zurueck.punkte.maxOf { it.x }
        assertTrue(aussen > an.kaesten.values.maxOf { it.x + it.b })
        assertTrue(zurueck.beschriftet)
        assertTrue(an.rechts >= aussen)
    }

    @Test
    fun anordnungGeschwisterVerbindungen() {
        val m = OrgGrafik.Modell(
            listOf(k("A"), k("B1"), k("B2"), k("B3")),
            listOf(
                Kante("A", "B1", KantenArt.GEHOERT), Kante("A", "B2", KantenArt.GEHOERT), Kante("A", "B3", KantenArt.GEHOERT),
                Kante("B1", "B2", KantenArt.KONTROLLIERT, haupt = false),
                Kante("B1", "B3", KantenArt.KONTROLLIERT, "prüft", haupt = false),
            ),
        )
        val an = anordnen(m)
        pruefe(an)
        // Kaesten einer Ebene stehen nebeneinander, die Eltern in der Mitte darueber
        val b1 = an.kaesten.getValue("B1"); val b2 = an.kaesten.getValue("B2"); val b3 = an.kaesten.getValue("B3")
        assertTrue(b1.x + b1.b < b2.x && b2.x + b2.b < b3.x)
        assertEquals(b1.y + b1.h / 2f, b3.y + b3.h / 2f, 0.01f)
        assertEquals(an.kaesten.getValue("A").cx, b2.cx, 0.01f)
        // Benachbart ohne Beschriftung: gerade Linie zwischen den Kaesten
        val direkt = an.pfade.first { it.kante.von == "B1" && it.kante.nach == "B2" }
        assertEquals(2, direkt.punkte.size)
        // Nicht benachbart: ueber die Bahn oberhalb der Ebene
        val bogen = an.pfade.first { it.kante.nach == "B3" && !it.kante.haupt }
        assertTrue(bogen.punkte.size >= 3)
        assertTrue(bogen.punkte.all { it.y <= max(b1.y, b3.y) + 0.01f })
    }

    @Test
    fun anordnungVieleKinderNebeneinander() {
        val kinder = (1..30).map { k("K$it") }
        val m = OrgGrafik.Modell(listOf(k("W")) + kinder, kinder.map { Kante("W", it.id, KantenArt.GEHOERT) })
        val an = anordnen(m)
        pruefe(an)
        assertEquals(31, an.kaesten.size)
        // Die Wurzel steht mittig ueber den Kindern (Kasten "K1" bis "K9" schmaler als "K10" bis "K30", daher bis 2 Punkte Abweichung)
        val w = an.kaesten.getValue("W")
        assertEquals((an.kaesten.getValue("K1").cx + an.kaesten.getValue("K30").cx) / 2f, w.cx, 2f)
    }

    @Test
    fun anordnungMehrereWurzelnUndLeeresModell() {
        val m = OrgGrafik.Modell(listOf(k("A"), k("B"), k("A1")), listOf(Kante("A", "A1", KantenArt.GEHOERT)))
        val an = anordnen(m)
        pruefe(an)
        assertTrue(an.kaesten.getValue("A").cx < an.kaesten.getValue("B").cx)
        val leer = OrgGrafik.anordnen(OrgGrafik.Modell(emptyList(), emptyList()), emptyMap(), emptyMap(), OrgGrafik.Mass.fuer(1f))
        assertTrue(leer.kaesten.isEmpty())
    }

    @Test
    fun anordnungKreisUndFremdeKantenBleibenHeil() {
        // Hauptkanten im Kreis und Kanten zu unbekannten Knoten brechen nichts
        val m = OrgGrafik.Modell(
            listOf(k("A"), k("B")),
            listOf(Kante("A", "B", KantenArt.GEHOERT), Kante("B", "A", KantenArt.GEHOERT), Kante("A", "X", KantenArt.GEHOERT), Kante("A", "A", KantenArt.GEHOERT)),
        )
        val an = anordnen(m)
        pruefe(an)
        // A nach B als Baumkante, B nach A als zusaetzliche Kante; unbekannte Knoten und Schleifen entfallen
        assertEquals(2, an.pfade.size)
    }

    @Test
    fun anordnungWurzelUntenDreht() {
        val m = OrgGrafik.Modell(
            listOf(k("F", KnotenArt.HERVOR), k("G"), k("H")),
            listOf(Kante("G", "F", KantenArt.ANTEIL, "10 %"), Kante("H", "G", KantenArt.ANTEIL, "5 %")),
            wurzelUnten = true,
        )
        val an = anordnen(m)
        pruefe(an)
        assertTrue(an.kaesten.getValue("H").y < an.kaesten.getValue("G").y)
        assertTrue(an.kaesten.getValue("G").y < an.kaesten.getValue("F").y)
        // Pfeil endet oben an der Firma
        val p = an.pfade.first { it.kante.nach == "F" }
        assertEquals(an.kaesten.getValue("F").y, p.punkte.last().y, 0.01f)
    }

    // ---- Antippen

    @Test
    fun tippAufZeileUndKasten() {
        val m = konzernModell(konzern("DE", mehrToechter = true), setOf("land-DE"))
        val ink = inhalt(m)
        val an = anordnen(m, ink)
        val ar = an.kaesten.getValue("organ-aufsichtsrat")
        val person = ink.getValue("organ-aufsichtsrat").treffer.first()
        val z = orgZielAn(m, an, ink, ar.cx, ar.y + person.y + 2f)
        assertTrue(z is Ziel.Person)
        assertEquals("Anna Aufsicht", (z as Ziel.Person).name)
        // Titelzeile des Kastens ohne Ziel
        assertNull(orgZielAn(m, an, ink, ar.cx, ar.y + 3f))
        // Landeskasten schaltet um
        val land = an.kaesten.getValue("land-DE")
        assertEquals("land-DE", (orgZielAn(m, an, ink, land.cx, land.cy) as Ziel.Umschalten).schluessel)
        // Daneben nichts
        assertNull(orgZielAn(m, an, ink, an.links - 50f, an.oben - 50f))
    }

    // ---- SVG

    private fun farben() = ZFarben(
        Color(0xFFEEEEEE), Color(0xFF1E1E1E), Color(0xFF777777), Color(0xFF999999), Color(0xFF3FB950), Color(0xFFE5883A), Color(0xFFF85149),
        Color(0xFF5B95FF), Color(0xFF2A2A2A), Color(0xFF001133), Color(0xFF101010),
    )

    private fun parse(svg: String): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(ByteArrayInputStream(svg.encodeToByteArray()))

    private fun mitKlasse(d: Document, tag: String, klasse: String): List<Element> {
        val l = d.getElementsByTagName(tag)
        return (0 until l.length).map { l.item(it) as Element }.filter { it.getAttribute("class") == klasse }
    }

    @Test
    fun svgGueltigMitKastenKantenUndEscaping() {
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
        val ink = inhalt(m)
        val lab = labels(m)
        val an = anordnen(m, ink, lab)
        pruefe(an)
        val o = orgFormen(m, an, ink, lab, farben(), 1f)
        val svg = orgSvg(o, an, farben(), 1f)
        val d = parse(svg)
        assertEquals("svg", d.documentElement.tagName)
        assertEquals(3, mitKlasse(d, "rect", "kasten").size)
        // Pfeil nur bei gerichteten Kanten (zwei von drei), Beschriftungen als Marken
        assertEquals(2, mitKlasse(d, "polygon", "pfeil").size)
        assertEquals(2, mitKlasse(d, "rect", "marke").size)
        // gestrichelte Kante (Wahl) und gestrichelte Gruppe
        val gestrichelt = mitKlasse(d, "line", "kante").count { it.hasAttribute("stroke-dasharray") }
        assertTrue(gestrichelt >= 1)
        assertTrue(mitKlasse(d, "rect", "kasten").any { it.hasAttribute("stroke-dasharray") })
        // Plus der Gruppe
        assertTrue(mitKlasse(d, "line", "plus").size == 2)
        assertTrue(svg.contains("Tom &amp; Jerry &lt;Holding&gt;"))
        // Der Text liegt nach den Formen seines Kastens; keine Bilder
        assertFalse(svg.contains("<image"))
        // viewBox umfasst die Zeichnung mit Rand
        val vb = d.documentElement.getAttribute("viewBox").split(" ").map { it.toFloat() }
        assertTrue(vb[0] <= an.links - 24f + 0.1f && vb[1] <= an.oben - 24f + 0.1f)
        assertTrue(vb[0] + vb[2] >= an.rechts + 24f - 0.1f && vb[1] + vb[3] >= an.unten + 24f - 0.1f)
    }

    @Test
    fun svgJederOrganigrammTypIstGueltig() {
        val e = Struktur.Ergebnis(firma = "Alpha", halter = listOf(Struktur.Halter("Max", Struktur.Art.PERSON, kapital = 12.0)))
        val v = StrukturRegeln.verteilung(e.gattungen)
        val modelle = listOf(
            konzernModell(konzern("DE", mehrToechter = true), setOf("land-DE", "alle:land-DE")),
            strukturOrg(e, halterListe(e, v), v, true, emptySet()),
            systemOrg(true, "Republik", null, "A", null, "B", null, parlament(true), "Gericht", null, "PARL_REP"),
            behoerdenOrg(true, land(listOf(behoerde(LaenderPolitik.Art.BOERSE, "Börse"), behoerde(LaenderPolitik.Art.FINANZAUFSICHT, "Aufsicht"))), null),
        )
        for (m in modelle) {
            val ink = inhalt(m)
            val lab = labels(m)
            val an = anordnen(m, ink, lab)
            val d = parse(orgSvg(orgFormen(m, an, ink, lab, farben(), 1f), an, farben(), 1f))
            assertEquals(m.knoten.size, mitKlasse(d, "rect", "kasten").size)
        }
    }

    @Test
    fun svgDateiname() {
        assertEquals(
            "tryfolio-organigramm-konzern-und-leitung-alphabet-2026-11-14.svg",
            svgDateiname("tryfolio-organigramm", "Konzern und Leitung Alphabet", "2026-11-14", "organigramm"),
        )
        assertEquals("tryfolio-organigramm-organigramm-2026-11-14.svg", svgDateiname("tryfolio-organigramm", "", "2026-11-14", "organigramm"))
        // Das Netz behaelt seinen Dateinamen
        assertEquals("tryfolio-netz-nvidia-2026-11-14.svg", netzSvgDateiname("Nvidia", "2026-11-14"))
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(OrgGrafikTexte.schluessel(true), OrgGrafikTexte.schluessel(false))
        for (s in OrgGrafikTexte.schluessel(true)) {
            assertTrue(s, OrgGrafikTexte.text(true, s, listOf("3")).isNotBlank())
            assertTrue(s, OrgGrafikTexte.text(false, s, listOf("3")).isNotBlank())
        }
        assertEquals("3 more", OrgGrafikTexte.text(false, "weitere", listOf("3")))
    }
}
