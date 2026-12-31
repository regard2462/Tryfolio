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
        UkRegister.parseProjectionPage(javaClass.classLoader!!.getResourceAsStream("ukregister/seite.json")!!.readBytes().toString(Charsets.UTF_8))!!
    }

    @Test
    fun parseProjectionPage() {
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
    fun unreadableResponse() {
        assertNull(UkRegister.parseProjectionPage("kein json"))
        assertNull(UkRegister.parseProjectionPage("{\"items\":[]}"))
        assertEquals(UkRegister.Seite(0, 0, emptyList()), UkRegister.parseProjectionPage("{\"totalResults\":0,\"items\":[]}"))
    }

    @Test
    fun addressesOf() {
        assertEquals("https://interests-api.parliament.uk/api/v1/Interests?CategoryId=8&Take=20&Skip=40", UkRegister.addressFrom(40))
        assertEquals("https://members.parliament.uk/member/701/registeredinterests", UkRegister.personPageUrl(701))
    }

    @Test
    fun searchAndCounting() {
        val l = seite.eintraege
        assertEquals(5, UkRegister.suche(l, " ").size)
        assertEquals(listOf(9002L, 9004L), UkRegister.suche(l, "bruno nordlicht").map { it.id })
        assertEquals(listOf(9005L), UkRegister.suche(l, "KIESEL").map { it.id })
        assertTrue(UkRegister.suche(l, "gibtesnicht").isEmpty())
        // Three persons with an existing holding (one with two entries, one only with an ended one)
        assertEquals(3, UkRegister.personsOf(l))
        assertEquals(listOf(9001L, 9002L, 9003L, 9004L, 9005L), UkRegister.sortiert(l.reversed()).map { it.id })
    }

    @Test
    fun companyKey() {
        assertEquals("nordlicht energy" to "plc", UkRegister.companyKey("The Nordlicht Energy p.l.c."))
        assertEquals("ionq" to "inc", UkRegister.companyKey("IonQ, Inc."))
        assertEquals("muster holdings" to "ltd", UkRegister.companyKey("Muster Holdings Co. Ltd"))
        assertEquals("kiesel and sohn" to "ltd", UkRegister.companyKey("Kiesel & Sohn Limited"))
        assertEquals("muster group" to "plc", UkRegister.companyKey("Muster Group Public Limited Company"))
        // Without legal form or with a core that is too short no assignment
        assertNull(UkRegister.companyKey("Nordlicht Energy"))
        assertNull(UkRegister.companyKey("AB plc"))
        assertNull(UkRegister.companyKey(""))
    }

    @Test
    fun assignmentToTheStock() {
        val l = seite.eintraege
        // Same name and same legal form; the Ltd of the same name and the ended holding do not count
        assertEquals(listOf(9001L, 9004L), UkRegister.holdingsOfCompany(l, "Nordlicht Energy PLC").map { it.id })
        assertEquals(listOf(9002L), UkRegister.holdingsOfCompany(l, "Nordlicht Energy Limited").map { it.id })
        assertEquals(listOf(9005L), UkRegister.holdingsOfCompany(l, "Kiesel and Sohn Ltd.").map { it.id })
        assertTrue(UkRegister.holdingsOfCompany(l, "Nordlicht Energy").isEmpty())
        assertTrue(UkRegister.holdingsOfCompany(l, "Nordlicht Energy Inc").isEmpty())
    }

    @Test
    fun thresholdFromTheWording() {
        assertEquals(null to 70_000L, UkRegister.quantileThreshold("(ii) Other shareholdings, valued at more than £70,000"))
        assertEquals(15 to null, UkRegister.quantileThreshold("(i) Shareholdings: over 15% of issued share capital"))
        assertEquals(null to null, UkRegister.quantileThreshold(""))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(UkRegisterTexte.keyOf(true), UkRegisterTexte.keyOf(false))
        for (k in UkRegisterTexte.keyOf(true)) {
            assertTrue(k, UkRegisterTexte.text(true, k).isNotBlank() && UkRegisterTexte.text(false, k).isNotBlank())
        }
    }
}
