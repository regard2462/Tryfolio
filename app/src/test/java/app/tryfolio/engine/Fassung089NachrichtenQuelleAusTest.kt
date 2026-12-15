package app.tryfolio.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Aktuelle Nachrichten je Konflikt (0.89): Die Schlagzeilen kommen von Google News, einer Quelle mit Zustimmungspflicht. Ohne Zustimmung oder
// bei abgeschalteter Quelle endet der Abruf sofort; die Oberflaeche zeigt dann den Hinweis mit Schalter (ui/AktuelleNachrichten) statt
// „Keine Schlagzeilen geladen“. Hier die Bedingung, nach der sie das entscheidet (Quellenwahl.erlaubt) und die sie neu zeichnet (ausFlow).
class Fassung089NachrichtenQuelleAusTest {
    private val g = Quellenrang.Q.GOOGLENEWS
    private var zugestimmtVorher: Set<String> = emptySet()
    private var ausVorher: Set<String> = emptySet()

    @Before
    fun merken() {
        zugestimmtVorher = Quellenwahl.zugestimmtFlow.value
        ausVorher = Quellenwahl.ausFlow.value
        Quellenwahl.setzen(emptySet())
    }

    @After
    fun zurueck() {
        Quellenwahl.setzen(emptySet())
        Quellenwahl.zustimmungSetzen(zugestimmtVorher)
    }

    @Test
    fun googleNewsBrauchtZustimmung() {
        assertTrue(Quellenwahl.zustimmungNoetig(g))
        assertTrue(Quellenrang.quelle(g)?.schaltbar == true)
    }

    @Test
    fun ohneZustimmungIstDieQuelleAusUndDerHinweisErscheint() {
        Quellenwahl.zustimmungSetzen(emptySet())
        assertFalse(Quellenwahl.erlaubt(g))
        assertTrue(g in Quellenwahl.ausFlow.value)
    }

    @Test
    fun mitZustimmungKommenDieSchlagzeilen() {
        Quellenwahl.zustimmungSetzen(setOf(g))
        assertTrue(Quellenwahl.erlaubt(g))
        assertFalse(g in Quellenwahl.ausFlow.value)
    }

    @Test
    fun vomNutzerAbgeschaltetZeigtWiederDenHinweis() {
        Quellenwahl.zustimmungSetzen(setOf(g))
        Quellenwahl.setzen(setOf(g))
        assertFalse(Quellenwahl.erlaubt(g))
        assertTrue(g in Quellenwahl.ausFlow.value)
    }

    // Die Entscheidung, die alle Stellen teilen (Durchbrueche „Neu“, Engpass- und Spannungsblatt, Laender, Boersengang, Archiv):
    // Ohne Zustimmung oder bei abgeschalteter Quelle „abgeschaltet“ mit Schalter, nur mit erlaubter Quelle „nicht geladen“.
    @Test
    fun leerOhneZustimmungHeisstAbgeschaltetNichtNichtGeladen() {
        Quellenwahl.zustimmungSetzen(emptySet())
        assertEquals(QuelleLeer.Grund.ABGESCHALTET, QuelleLeer.googleNews())
        assertTrue(QuelleLeer.googleNewsAus())
    }

    @Test
    fun leerMitZustimmungHeisstNichtGeladen() {
        Quellenwahl.zustimmungSetzen(setOf(g))
        assertEquals(QuelleLeer.Grund.NICHT_GELADEN, QuelleLeer.googleNews())
        assertFalse(QuelleLeer.googleNewsAus())
    }

    @Test
    fun vomNutzerAbgeschaltetHeisstAbgeschaltet() {
        Quellenwahl.zustimmungSetzen(setOf(g))
        Quellenwahl.setzen(setOf(g))
        assertEquals(QuelleLeer.Grund.ABGESCHALTET, QuelleLeer.googleNews())
    }

    @Test
    fun eineFehlendeQuelleGenuegtFuerAbgeschaltet() {
        Quellenwahl.zustimmungSetzen(setOf(g))
        val yahoo = Quellenrang.Q.YAHOO
        assertEquals(QuelleLeer.Grund.NICHT_GELADEN, QuelleLeer.grund(listOf(g)))
        assertEquals(QuelleLeer.Grund.ABGESCHALTET, QuelleLeer.grund(listOf(g, yahoo)))
    }
}
