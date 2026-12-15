package app.tryfolio.ui

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import app.tryfolio.DauerregelnHilfe

// [0.86 Rueckkehr] Die zuletzt offene Karte kommt zurueck, wenn die App aus der Uebersicht der letzten Apps geoeffnet wird.
class Fassung086RueckkehrTest {

    private val minute = 60_000L
    private val stand = RueckkehrMemo.Stand(1_000_000L, listOf("markets"), setOf("BlasenKarte:rueckblick#1"))

    @After
    fun aufraeumen() = RueckkehrMemo.zuruecksetzen()

    @Test
    fun ausDerUebersichtBinnenDerFristKommtDerStandZurueck() {
        assertTrue(RueckkehrMemo.wiederherstellen(stand, stand.zeit + 5 * minute, ausUebersicht = true, hatGespeichertenZustand = false))
        assertTrue(RueckkehrMemo.wiederherstellen(stand, stand.zeit + 30 * minute, ausUebersicht = true, hatGespeichertenZustand = false))
    }

    @Test
    fun nachDerFristNormalerStart() {
        assertFalse(RueckkehrMemo.wiederherstellen(stand, stand.zeit + 30 * minute + 1, ausUebersicht = true, hatGespeichertenZustand = false))
        assertFalse(RueckkehrMemo.wiederherstellen(stand, stand.zeit + 3 * 60 * minute, ausUebersicht = true, hatGespeichertenZustand = false))
    }

    @Test
    fun vomStarterSymbolNormalerStart() {
        assertFalse(RueckkehrMemo.wiederherstellen(stand, stand.zeit + minute, ausUebersicht = false, hatGespeichertenZustand = false))
    }

    @Test
    fun hatAndroidDenZustandWiederhergestelltBrauchtEsDenMerkerNicht() {
        assertFalse(RueckkehrMemo.wiederherstellen(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = true))
    }

    @Test
    fun widgetStartHatSeinEigenesZiel() {
        assertFalse(RueckkehrMemo.wiederherstellen(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = false, ausWidget = true))
    }

    @Test
    fun ohneStandOderLeerNichts() {
        assertFalse(RueckkehrMemo.wiederherstellen(null, 5L, ausUebersicht = true, hatGespeichertenZustand = false))
        assertFalse(RueckkehrMemo.wiederherstellen(RueckkehrMemo.Stand(5L, emptyList(), emptySet()), 6L, ausUebersicht = true, hatGespeichertenZustand = false))
        // Uhr zurueckgestellt: kein Stand aus der Zukunft
        assertFalse(RueckkehrMemo.wiederherstellen(stand, stand.zeit - 1, ausUebersicht = true, hatGespeichertenZustand = false))
    }

    @Test
    fun merkerUeberlebtKodierenUndDekodieren() {
        val z = RueckkehrMemo.dekodieren(RueckkehrMemo.kodieren(stand))!!
        assertEquals(stand.zeit, z.zeit)
        assertEquals(stand.routen, z.routen)
        assertEquals(stand.karten, z.karten)
        assertNull(RueckkehrMemo.dekodieren(null))
        assertNull(RueckkehrMemo.dekodieren("kaputt"))
        assertTrue(RueckkehrMemo.dekodieren("5\n\n")!!.leer())
    }

    @Test
    fun karteWirdEinmalAbgeholtUndSeitenEinmal() {
        RueckkehrMemo.laden(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = false)
        assertEquals(listOf("markets"), RueckkehrMemo.routenAbholen())
        assertTrue(RueckkehrMemo.routenAbholen().isEmpty())
        assertTrue(RueckkehrMemo.kartenAbholen("BlasenKarte:rueckblick#1"))
        assertFalse(RueckkehrMemo.kartenAbholen("BlasenKarte:rueckblick#1"))
        assertFalse(RueckkehrMemo.kartenAbholen("Anderes:x#1"))
    }

    @Test
    fun normalerStartLaedtNichts() {
        RueckkehrMemo.laden(stand, stand.zeit + minute, ausUebersicht = false, hatGespeichertenZustand = false)
        assertTrue(RueckkehrMemo.routenAbholen().isEmpty())
        assertFalse(RueckkehrMemo.kartenAbholen("BlasenKarte:rueckblick#1"))
    }

    @Test
    fun wartendeKarteBleibtImMerkerBisSieOffenIst() {
        val geschrieben = ArrayList<String>()
        RueckkehrMemo.speicher = { geschrieben += it }
        RueckkehrMemo.laden(stand, stand.zeit + minute, ausUebersicht = true, hatGespeichertenZustand = false)
        // Erste Meldung des Stapels ist noch leer: Merker darf Seite und Karte nicht verlieren
        RueckkehrMemo.routenMelden(emptyList())
        RueckkehrMemo.routenMelden(listOf("x"))
        RueckkehrMemo.routenMelden(emptyList())
        val z = RueckkehrMemo.dekodieren(geschrieben.last())!!
        assertTrue(z.karten.contains("BlasenKarte:rueckblick#1"))
        assertEquals(listOf("markets"), z.routen)
        // Karte geoeffnet und wieder geschlossen: Merker enthaelt sie nicht mehr
        assertTrue(RueckkehrMemo.kartenAbholen("BlasenKarte:rueckblick#1"))
        RueckkehrMemo.kartenMelden("BlasenKarte:rueckblick#1", true)
        RueckkehrMemo.kartenMelden("BlasenKarte:rueckblick#1", false)
        assertFalse(RueckkehrMemo.dekodieren(geschrieben.last())!!.karten.contains("BlasenKarte:rueckblick#1"))
    }

    @Test
    fun beimVerlassenZaehltDieFristNeu() {
        val geschrieben = ArrayList<String>()
        RueckkehrMemo.speicher = { geschrieben += it }
        RueckkehrMemo.kartenMelden("A:b#1", true)
        RueckkehrMemo.beimVerlassen(777L)
        assertEquals(777L, RueckkehrMemo.dekodieren(geschrieben.last())!!.zeit)
    }

    @Test
    fun karteMerktIhrenZustandUeberRememberSaveable() {
        // Kein Merker in remember: Blatt-Merker der Seiten laufen ueber rememberBlattOffen (Quelltextpruefung)
        val ui = File(DauerregelnHilfe.quellen(), "ui")
        val q = File(ui, "BlasenKarte.kt").readText()
        assertTrue(q.contains("var rueckblick by rememberBlattOffen("))
        val w = File(ui, "WarnRueckblickScreen.kt").readText()
        assertTrue("Warnzeichen-Karte merkt ihren Zustand", w.contains("var offen by rememberBlattOffen("))
        val r = File(ui, "Rueckkehr.kt").readText()
        assertTrue(r.contains("rememberSaveable { mutableStateOf(false) }"))
    }

    @Test
    fun appNavUndActivityBindenDenMerkerEin() {
        val n = File(File(DauerregelnHilfe.quellen(), "ui"), "AppNav.kt").readText()
        assertTrue("Sperre haelt die Karte zurueck", n.contains("RueckkehrMemo.frei = !gesperrt"))
        assertTrue("Stapel baut Seiten wieder auf", n.contains("RueckkehrMemo.routenAbholen()"))
        assertTrue("Stapel meldet Seiten", n.contains("RueckkehrMemo.routenMelden(it)"))
    }
}
