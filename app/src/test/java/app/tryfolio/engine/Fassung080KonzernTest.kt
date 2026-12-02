package app.tryfolio.engine

import app.tryfolio.engine.Konzern.Rolle
import app.tryfolio.i18n.KonzernTexte
import app.tryfolio.market.FirmaGeschichte
import app.tryfolio.market.KonzernQuellen
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Konzern und Leitung: Organe nach Rechtsform und Sitz, Zusammenfuehren der Toechter, GLEIF-Kinder, Wikidata-Leitung, Kernzeile.
class Fassung080KonzernTest {

    // Gekuerzte echte Antwort von api.gleif.org (direct-children der Alphabet Inc., Seite 1, drei von vier Datensaetzen)
    private val gleifSeite = """{"meta":{"pagination":{"currentPage":1,"perPage":4,"from":1,"to":4,"total":32,"lastPage":8}},"data":[{"type":"lei-records","id":"9845003T366A4EB2EE58","attributes":{"lei":"9845003T366A4EB2EE58","entity":{"legalName":{"name":"GOOGLE CLOUD FRANCE","language":"fr"},"otherNames":[],"legalAddress":{"country":"FR"},"jurisdiction":"FR","status":"ACTIVE"}}},{"type":"lei-records","id":"6488JJ7LW4MS85G57298","attributes":{"lei":"6488JJ7LW4MS85G57298","entity":{"legalName":{"name":"Google Payment Lithuania, UAB","language":"lt"},"otherNames":[],"legalAddress":{"country":"LT"},"jurisdiction":"LT","status":"ACTIVE"}}},{"type":"lei-records","id":"98450066EDFC0Y6C2A54","attributes":{"lei":"98450066EDFC0Y6C2A54","entity":{"legalName":{"name":"GOOGLE ARGENTINA S.R.L.","language":"es"},"otherNames":[],"legalAddress":{"country":"AR"},"jurisdiction":"AR","status":"ACTIVE"}}}]}"""

    // Gekuerzte echte Aussagen aus wikidata.org (Eintrag der Apple Inc.): zwei beendete CEO-Amtszeiten, aktueller Vorsitz, ein beendetes Board-Mandat
    private val wikidata = """{"entities":{"Q312":{"claims":{"P169":[{"mainsnak":{"datavalue":{"value":{"id":"Q926972"}}},"rank":"normal","qualifiers":{"P580":[{"datavalue":{"value":{"time":"+1977-01-01T00:00:00Z","precision":9}}}],"P582":[{"datavalue":{"value":{"time":"+1981-01-01T00:00:00Z","precision":9}}}]}},{"mainsnak":{"datavalue":{"value":{"id":"Q369783"}}},"rank":"normal","qualifiers":{"P580":[{"datavalue":{"value":{"time":"+1981-01-01T00:00:00Z","precision":9}}}],"P582":[{"datavalue":{"value":{"time":"+1983-01-01T00:00:00Z","precision":9}}}]}}],"P488":[{"mainsnak":{"datavalue":{"value":{"id":"Q709063"}}},"rank":"normal","qualifiers":{"P580":[{"datavalue":{"value":{"time":"+2011-11-15T00:00:00Z","precision":11}}}]}}],"P3320":[{"mainsnak":{"datavalue":{"value":{"id":"Q5494950"}}},"rank":"normal","qualifiers":{"P582":[{"datavalue":{"value":{"time":"+2006-10-00T00:00:00Z","precision":10}}}]}}]}}}}"""

    // Selbst formuliert: aktuelle CEO-Aussage, zwei Board-Aussagen und zwei Toechter (eine beendet)
    private val wikidataAktuell = """{"entities":{"Q1":{"claims":{"P169":[{"mainsnak":{"datavalue":{"value":{"id":"Q10"}}},"rank":"normal","qualifiers":{"P580":[{"datavalue":{"value":{"time":"+2011-08-24T00:00:00Z","precision":11}}}]}}],"P3320":[{"mainsnak":{"datavalue":{"value":{"id":"Q10"}}},"rank":"normal"},{"mainsnak":{"datavalue":{"value":{"id":"Q11"}}},"rank":"normal"}],"P355":[{"mainsnak":{"datavalue":{"value":{"id":"Q20"}}},"rank":"normal","qualifiers":{"P1107":[{"datavalue":{"value":{"amount":"+0.51"}}}]}},{"mainsnak":{"datavalue":{"value":{"id":"Q21"}}},"rank":"normal","qualifiers":{"P582":[{"datavalue":{"value":{"time":"+2015-01-01T00:00:00Z","precision":9}}}]}}]}}}}"""

    @Test
    fun organeNachRechtsformUndSitz() {
        assertEquals(Konzern.Modell.ZWEISTUFIG, Konzern.organe("DE").modell)
        assertTrue(Konzern.organe("DE").ueblich)
        assertEquals(Konzern.Modell.ZWEISTUFIG, Konzern.organe("AT").modell)
        assertEquals(Konzern.Modell.ZWEISTUFIG, Konzern.organe("NL").modell)
        assertFalse(Konzern.organe("NL").ueblich)
        for (l in listOf("US", "GB", "CH")) {
            assertEquals(Konzern.Modell.EINSTUFIG, Konzern.organe(l).modell)
            assertTrue(Konzern.organe(l).ueblich)
        }
        assertEquals(Konzern.Modell.EINSTUFIG, Konzern.organe("FR").modell)
        assertFalse(Konzern.organe("FR").ueblich)
        assertFalse(Konzern.organe("").ueblich)
        assertEquals(Konzern.Modell.EINSTUFIG, Konzern.organe(null as String?).modell)
    }

    @Test
    fun organeVerteilenPersonen() {
        val l = listOf(
            Konzern.Person("Anna Aufsicht", rollen = listOf(Rolle.VORSITZ)),
            Konzern.Person("Bert Beirat", rollen = listOf(Rolle.MITGLIED)),
            Konzern.Person("Carla Chef", rollen = listOf(Rolle.CEO, Rolle.MITGLIED)),
            Konzern.Person("Dirk Finanz", rollen = listOf(Rolle.CFO)),
        )
        val zwei = Konzern.organe(l, Konzern.Modell.ZWEISTUFIG)
        assertEquals(listOf("Anna Aufsicht", "Bert Beirat"), zwei.first { it.art == Konzern.OrgArt.AUFSICHTSRAT }.personen.map { it.name })
        assertEquals(listOf("Carla Chef", "Dirk Finanz"), zwei.first { it.art == Konzern.OrgArt.VORSTAND }.personen.map { it.name })
        val ein = Konzern.organe(l, Konzern.Modell.EINSTUFIG)
        assertEquals(listOf("Anna Aufsicht", "Bert Beirat", "Carla Chef"), ein.first { it.art == Konzern.OrgArt.BOARD }.personen.map { it.name })
        assertEquals(listOf("Carla Chef", "Dirk Finanz"), ein.first { it.art == Konzern.OrgArt.OFFICERS }.personen.map { it.name })
    }

    @Test
    fun gleichePersonNachNachnameUndVornamenanfang() {
        assertTrue(Konzern.gleichePerson("Tim Cook", "Timothy D Cook"))
        assertTrue(Konzern.gleichePerson("Cook, Tim", "Tim Cook"))
        assertFalse(Konzern.gleichePerson("Tim Cook", "Tom Cook"))
        assertFalse(Konzern.gleichePerson("Tim Cook", "Tim Cooke"))
        assertEquals("Timothy D Cook", Konzern.secName("Cook Timothy D"))
        assertEquals("John Smith Jr", Konzern.secName("Smith John Jr"))
        val m = Konzern.personenZusammen(
            listOf(Konzern.Person("Tim Cook", "Q1", listOf(Rolle.CEO), seit = "2011")),
            listOf(Konzern.Person("Timothy D Cook", rollen = listOf(Rolle.CEO, Rolle.MITGLIED), titel = "CEO")),
        )
        assertEquals(1, m.size)
        assertEquals("Q1", m[0].qid)
        assertEquals(listOf(Rolle.CEO, Rolle.MITGLIED), m[0].rollen)
    }

    @Test
    fun toechterOhneDubletten() {
        val ex21 = listOf(Konzern.Tochter("Google Argentina S.R.L.", "AR"), Konzern.Tochter("Alphabet Inc.", "US"), Konzern.Tochter("Waymo LLC", "US"))
        val gleif = listOf(
            Konzern.Tochter("Google Argentina SRL", "AR", lei = "98450066EDFC0Y6C2A54"), Konzern.Tochter("Google Cloud France", "FR", lei = "9845003T366A4EB2EE58"),
            Konzern.Tochter("Holding Mutter AG", "DE"),
        )
        val wd = listOf(Konzern.Tochter("Waymo", "", 100.0, "WAYM", qid = "Q1"), Konzern.Tochter("Fitbit", "US", 100.0))
        val aus = Konzern.toechterZusammen(listOf(ex21, gleif, wd), "Alphabet Inc", "Holding Mutter AG")
        assertEquals(listOf("Google Argentina S.R.L.", "Waymo LLC", "Google Cloud France", "Fitbit"), aus.map { it.name })
        assertEquals("98450066EDFC0Y6C2A54", aus.first { it.a2 == "AR" }.lei)
        val waymo = aus.first { it.qid == "Q1" }
        assertEquals("US", waymo.a2)
        assertEquals(100.0, waymo.anteil!!, 0.0)
        assertEquals("WAYM", waymo.kuerzel)
    }

    @Test
    fun gleicherNameInVerschiedenenLaendernBleibtGetrennt() {
        val aus = Konzern.toechterZusammen(listOf(listOf(Konzern.Tochter("Acme Sales GmbH", "DE"), Konzern.Tochter("Acme Sales Ltd", "GB"))), "Acme", "")
        assertEquals(2, aus.size)
        val gruppen = Konzern.nachLand(aus + Konzern.Tochter("Acme DE 2", "DE") + Konzern.Tochter("Ohne Land"))
        assertEquals(listOf("DE", "GB", ""), gruppen.map { it.a2 })
        assertEquals(2, Konzern.laender(aus))
    }

    @Test
    fun gleifKinderLeser() {
        val k = KonzernQuellen.kinderLesen(gleifSeite, "Alphabet Inc.")!!
        assertEquals(32, k.gesamt)
        assertEquals(8, k.letzteSeite)
        assertEquals(listOf("FR", "LT", "AR"), k.liste.map { it.a2 })
        assertEquals("9845003T366A4EB2EE58", k.liste[0].lei)
        assertTrue(k.liste[0].name.equals("Google Cloud France", ignoreCase = true))
        assertEquals("Google Payment Lithuania, UAB", k.liste[1].name)
        assertEquals(Konzern.schluessel("Google Argentina S.r.l."), Konzern.schluessel(k.liste[2].name))
        assertEquals(3, KonzernQuellen.kinder(k).size)
        assertEquals("https://api.gleif.org/api/v1/lei-records/ABC/direct-children?page%5Bsize%5D=200&page%5Bnumber%5D=2", KonzernQuellen.kinderAdresse("ABC", 2))
    }

    @Test
    fun gleifKinderOhneAktiveFallenWeg() {
        val ohne = gleifSeite.replaceFirst("\"status\":\"ACTIVE\"", "\"status\":\"INACTIVE\"")
        assertEquals(listOf("LT", "AR"), KonzernQuellen.kinderLesen(ohne, "Alphabet")!!.liste.map { it.a2 })
        assertNull(KonzernQuellen.kinderLesen("kein json", "x"))
    }

    @Test
    fun wikidataLeitungNurAktuelle() {
        val l = KonzernQuellen.leitungLesen(FirmaGeschichte.anspruch(wikidata, "Q312"))
        assertEquals(listOf("Q709063"), l.map { it.id })
        assertEquals(Rolle.VORSITZ, l[0].rolle)
        assertEquals("2011", l[0].seit)
        val a = KonzernQuellen.leitungLesen(FirmaGeschichte.anspruch(wikidataAktuell, "Q1"))
        val p = KonzernQuellen.personen(a, mapOf("Q10" to "Max Muster", "Q11" to "Eva Beispiel"))
        assertEquals(listOf("Max Muster", "Eva Beispiel"), p.map { it.name })
        assertEquals(listOf(Rolle.CEO, Rolle.MITGLIED), p[0].rollen)
        assertEquals("2011", p[0].seit)
    }

    @Test
    fun wikidataToechterMitAnteilUndEnde() {
        val t = KonzernQuellen.toechterLesen(FirmaGeschichte.anspruch(wikidataAktuell, "Q1"))
        assertEquals(listOf("Q20"), t.map { it.id })
        assertEquals(51.0, t[0].anteil!!, 1e-9)
        val aus = KonzernQuellen.toechter(t, mapOf("Q20" to "Tochter Eins"), mapOf("Q20" to "FR"))
        assertEquals("FR", aus[0].a2)
    }

    private fun g(p: String, r: String, t: String, d: String) = SecInsider.Geschaeft(a = "0001-$p-$d", k = "XYZ", e = "Xyz Corp", p = p, r = r, t = t, kauf = false, d = d)

    @Test
    fun fuehrungAusMeldungenDerSec() {
        val liste = listOf(
            g("Max Muster", "S", "Chief Executive Officer and Chairman", "2026-05-01"),
            g("Max Muster", "F", "SVP", "2025-01-01"),
            g("Eva Beispiel", "S", "Chief Financial Officer", "2026-04-01"),
            g("Paul Probe", "A", "", "2026-03-01"),
            g("Karl Kurz", "F", "Chief Technology Officer", "2026-02-01"),
            g("Fritz Fremd", "N", "", "2026-02-01"),
        )
        val p = KonzernQuellen.fuehrungAusMeldungen(liste, "xyz")
        assertEquals(listOf("Max Muster", "Eva Beispiel", "Paul Probe", "Karl Kurz"), p.map { it.name })
        assertEquals(listOf(Rolle.CEO, Rolle.VORSITZ), p[0].rollen)
        assertEquals(listOf(Rolle.CFO), p[1].rollen)
        assertEquals(listOf(Rolle.MITGLIED), p[2].rollen)
        assertEquals(listOf(Rolle.OFFICER), p[3].rollen)
        assertTrue(KonzernQuellen.fuehrungAusMeldungen(liste, "ABC").isEmpty())
        // Die Namen der Meldungen stehen schon in Anzeigeform: kein zweites Umstellen ("D. Levinson Arthur")
        val l2 = listOf(g("Arthur D Levinson", "A", "", "2026-03-01"))
        assertEquals(listOf("Arthur D. Levinson"), KonzernQuellen.fuehrungAusMeldungen(l2, "xyz").map { it.name })
    }

    @Test
    fun segmenteGroessteZuerst() {
        val s = Konzern.segmente(listOf("Services" to 0.25, "iPhone" to 0.5, "Leer" to 0.0, "" to 0.1))
        assertEquals(listOf("iPhone", "Services"), s.map { it.name })
    }

    @Test
    fun kernzeile() {
        val d = Konzern.Daten(
            land = "DE",
            leitung = listOf(Konzern.Person("Max Muster", rollen = listOf(Rolle.CEO))),
            toechter = listOf(Konzern.Tochter("A", "US"), Konzern.Tochter("B", "FR"), Konzern.Tochter("C", "FR")),
        )
        assertEquals(listOf("Zweistufig", "3 Tochterunternehmen in 2 Ländern", "CEO Max Muster"), Konzern.kern(d, true))
        assertEquals(listOf("Two-tier", "3 subsidiaries in 2 countries", "CEO Max Muster"), Konzern.kern(d, false))
        val e = Konzern.Daten(land = "", leitung = listOf(Konzern.Person("Eva Vorsitz", rollen = listOf(Rolle.VORSITZ))), toechter = listOf(Konzern.Tochter("A", "US")))
        assertEquals(listOf("Meist einstufig", "1 Tochterunternehmen", "Vorsitz Eva Vorsitz"), Konzern.kern(e, true))
        assertEquals(listOf("Einstufig"), Konzern.kern(Konzern.Daten(land = "US"), true))
    }

    @Test
    fun datenWerdenGespeichertUndGelesen() {
        val d = Konzern.Daten(
            1L, "US", "Mutter", listOf(Konzern.Person("A B", "Q1", listOf(Rolle.CEO), seit = "2020")),
            listOf(Konzern.Tochter("T", "US", 51.0)), listOf("GLEIF"), listOf("GLEIF", "SEC"),
        )
        val l = Konzern.lesen(Konzern.schreiben(d))
        assertNotNull(l)
        assertEquals("Q1", l!!.leitung[0].qid)
        assertEquals(51.0, l.toechter[0].anteil!!, 0.0)
        assertEquals(listOf("GLEIF", "SEC"), l.geprueft)
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(KonzernTexte.schluessel(true), KonzernTexte.schluessel(false))
        for (de in listOf(true, false)) for (k in KonzernTexte.schluessel(de)) {
            val t = KonzernTexte.text(de, k)
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('—') || t.contains(';') || t.contains('–'))
        }
    }
}
