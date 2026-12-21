package app.tryfolio.engine

import app.tryfolio.i18n.UkRegisterTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Register of interests of the British House of Commons (0.78). The excerpt under resources/ukregister has the structure
// of the API; persons and companies are invented.
class Fassung078UkRegisterTest {

    private val seite: UkRegister.Seite by lazy {
        UkRegister.seiteLesen(javaClass.classLoader!!.getResourceAsStream("ukregister/seite.json")!!.readBytes().toString(Charsets.UTF_8))!!
    }

    @Test
    fun seiteLesen() {
        assertEquals(46, seite.gesamt)
        assertEquals(6, seite.gelesen)
        // The entry without the person's name is dropped
        assertEquals(listOf(9001L, 9002L, 9003L, 9004L, 9005L), seite.eintraege.map { it.id })
        val a = seite.eintraege[0]
        assertEquals("Ada Beispiel", a.person)
        assertEquals("Labour", a.partei)
        assertEquals("Nordlicht Energy plc", a.firma)
        assertEquals(701L, a.personId)
        assertNull(a.schwelleProzent)
        assertEquals(70_000L, a.schwellePfund)
        assertEquals("2026-10-19", a.gemeldet)
        assertEquals("2026-10-16", a.seit)
        assertTrue(a.aktuell)
        val b = seite.eintraege[1]
        assertEquals(15, b.schwelleProzent)
        assertNull(b.schwellePfund)
        // Whitespace in the name collapsed, end set
        val c = seite.eintraege[2]
        assertEquals("Nordlicht Energy PLC", c.firma)
        assertEquals("2026-09-30", c.ende)
        assertFalse(c.aktuell)
        // Without a filing date the day of publication applies, without a company field the summary
        assertEquals("2026-05-02", seite.eintraege[3].gemeldet)
        val e = seite.eintraege[4]
        assertEquals("Kiesel & Sohn Limited", e.firma)
        assertNull(e.schwelleProzent)
        assertNull(e.schwellePfund)
    }

    @Test
    fun unlesbareAntwort() {
        assertNull(UkRegister.seiteLesen("kein json"))
        assertNull(UkRegister.seiteLesen("{\"items\":[]}"))
        assertEquals(UkRegister.Seite(0, 0, emptyList()), UkRegister.seiteLesen("{\"totalResults\":0,\"items\":[]}"))
    }

    @Test
    fun adressen() {
        assertEquals("https://interests-api.parliament.uk/api/v1/Interests?CategoryId=8&Take=20&Skip=40", UkRegister.adresse(40))
        assertEquals("https://members.parliament.uk/member/701/registeredinterests", UkRegister.personSeite(701))
    }

    @Test
    fun sucheUndZaehlung() {
        val l = seite.eintraege
        assertEquals(5, UkRegister.suche(l, " ").size)
        assertEquals(listOf(9002L, 9004L), UkRegister.suche(l, "bruno nordlicht").map { it.id })
        assertEquals(listOf(9005L), UkRegister.suche(l, "KIESEL").map { it.id })
        assertTrue(UkRegister.suche(l, "gibtesnicht").isEmpty())
        // Three persons with an existing holding (one with two entries, one only with an ended one)
        assertEquals(3, UkRegister.personen(l))
        assertEquals(listOf(9001L, 9002L, 9003L, 9004L, 9005L), UkRegister.sortiert(l.reversed()).map { it.id })
    }

    @Test
    fun firmenSchluessel() {
        assertEquals("nordlicht energy" to "plc", UkRegister.firmenSchluessel("The Nordlicht Energy p.l.c."))
        assertEquals("ionq" to "inc", UkRegister.firmenSchluessel("IonQ, Inc."))
        assertEquals("muster holdings" to "ltd", UkRegister.firmenSchluessel("Muster Holdings Co. Ltd"))
        assertEquals("kiesel and sohn" to "ltd", UkRegister.firmenSchluessel("Kiesel & Sohn Limited"))
        assertEquals("muster group" to "plc", UkRegister.firmenSchluessel("Muster Group Public Limited Company"))
        // Without legal form or with a core that is too short no assignment
        assertNull(UkRegister.firmenSchluessel("Nordlicht Energy"))
        assertNull(UkRegister.firmenSchluessel("AB plc"))
        assertNull(UkRegister.firmenSchluessel(""))
    }

    @Test
    fun zuordnungZurAktie() {
        val l = seite.eintraege
        // Same name and same legal form; the Ltd of the same name and the ended holding do not count
        assertEquals(listOf(9001L, 9004L), UkRegister.zuFirma(l, "Nordlicht Energy PLC").map { it.id })
        assertEquals(listOf(9002L), UkRegister.zuFirma(l, "Nordlicht Energy Limited").map { it.id })
        assertEquals(listOf(9005L), UkRegister.zuFirma(l, "Kiesel and Sohn Ltd.").map { it.id })
        assertTrue(UkRegister.zuFirma(l, "Nordlicht Energy").isEmpty())
        assertTrue(UkRegister.zuFirma(l, "Nordlicht Energy Inc").isEmpty())
    }

    @Test
    fun schwelleAusDemWortlaut() {
        assertEquals(null to 70_000L, UkRegister.schwelle("(ii) Other shareholdings, valued at more than £70,000"))
        assertEquals(15 to null, UkRegister.schwelle("(i) Shareholdings: over 15% of issued share capital"))
        assertEquals(null to null, UkRegister.schwelle(""))
    }

    @Test
    fun texteInBeidenSprachen() {
        assertEquals(UkRegisterTexte.schluessel(true), UkRegisterTexte.schluessel(false))
        for (k in UkRegisterTexte.schluessel(true)) {
            assertTrue(k, UkRegisterTexte.text(true, k).isNotBlank() && UkRegisterTexte.text(false, k).isNotBlank())
        }
    }
}
