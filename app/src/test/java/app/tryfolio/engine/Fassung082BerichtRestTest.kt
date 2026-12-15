package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// r29e: Restfehler des Berichts als reine Funktionen (Geschaeftsjahresende, Anker von Ueberschrift und Einleitung, Spekulationstitel)
class Fassung082BerichtRestTest {

    @Test fun jahresendeEinDatumFuerBeideOrte() {
        // Apple: Anbieter nennt Samstag 26.09., Tabelle endet am Monatsende. Beide Stellen rechnen mit derselben Funktion
        val bilanz = ExportBericht.jahrEndeAnzeige("2026-09-26", "2026-09-30")
        val bewertung = ExportBericht.jahrEndeAnzeige("2026-09-26", "2026-09-30")
        assertEquals("2026-09-26", bilanz)
        assertEquals(bilanz, bewertung)
        // NVIDIA: 25.01. statt 31.01. (sechs Tage)
        assertEquals("2026-01-25", ExportBericht.jahrEndeAnzeige("2026-01-25", "2026-01-31"))
        // Ohne Angabe oder bei weitem Abstand bleibt das Datum der Tabelle
        assertEquals("2026-01-31", ExportBericht.jahrEndeAnzeige("", "2026-01-31"))
        assertEquals("2026-01-31", ExportBericht.jahrEndeAnzeige("2025-01-26", "2026-01-31"))
    }

    @Test fun ankerZiehtMitWennUeberschriftNichtOben() {
        // Ueberschrift mitten auf der Seite, kurze Einleitung: zieht mit
        assertTrue(SeitenRegeln.ankerZiehtMit(true, 600f, 700f, 40f))
        // Ohne Anker, schon oben oder mit sehr langer Einleitung: nicht
        assertFalse(SeitenRegeln.ankerZiehtMit(false, 600f, 700f, 40f))
        assertFalse(SeitenRegeln.ankerZiehtMit(true, 40f, 700f, 40f))
        assertFalse(SeitenRegeln.ankerZiehtMit(true, 300f, 300f + SeitenRegeln.ANKER_MAX + 1f, 40f))
    }

    @Test fun spekulationstitelFallenWegEchteMeldungenBleiben() {
        assertFalse(NachrichtenRegeln.brauchbar("Trump plädiert für Ex-Apple-Chef Tim Cook als Nachfolger von Nvidia-Chef Huang"))
        assertFalse(NachrichtenRegeln.brauchbar("Trump pushes for Tim Cook as successor to Nvidia chief"))
        assertTrue(NachrichtenRegeln.brauchbar("Apple ernennt John Ternus zum Nachfolger von Tim Cook"))
        assertTrue(NachrichtenRegeln.brauchbar("Nvidia steigert Umsatz im Quartal auf 57 Milliarden Dollar"))
    }
}
