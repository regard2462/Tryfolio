package app.tryfolio.ui

import app.tryfolio.engine.Quellenrang
import app.tryfolio.engine.Quellenwahl
import app.tryfolio.i18n.Runde11Texte
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Maerkte, Bewegungen und Ausblick: Quartalszahlen, Dividendentermine und Wirtschaftstermine kommen von Nasdaq. Nasdaq hat eine
// eigene Zustimmung; wer nur den Hinweis zu Yahoo Finance bestaetigt, hat sie nicht. Die Bloecke sagten dann "nicht erreichbar"
// und liessen Platz fuer eine Zeile, nach der Antwort sprang alles darunter.
class KalenderNasdaqHinweisTest {

    private val vorher = Quellenwahl.zugestimmtFlow.value

    @Before fun aus() { Quellenwahl.setzen(emptySet()) }

    @After fun zurueck() { Quellenwahl.zustimmungSetzen(vorher) }

    @Test fun nachDemYahooHinweisBleibtNasdaqAus() {
        Quellenwahl.zustimmungSetzen(setOf(Quellenrang.Q.YAHOO))
        assertTrue(Quellenwahl.erlaubt(Quellenrang.Q.YAHOO))
        assertFalse(Quellenwahl.erlaubt(Quellenrang.Q.NASDAQ))
        assertTrue(Quellenwahl.ohneZustimmung(Quellenrang.Q.NASDAQ))
    }

    @Test fun mitZustimmungZuNasdaqIstDieQuelleAn() {
        Quellenwahl.zustimmungSetzen(setOf(Quellenrang.Q.YAHOO, Quellenrang.Q.NASDAQ))
        assertTrue(Quellenwahl.erlaubt(Quellenrang.Q.NASDAQ))
    }

    @Test fun derKalenderBrauchtNasdaq() {
        assertEquals(Quellenrang.Q.NASDAQ, KalenderZustand.QUELLE)
        assertTrue(Quellenrang.quelle(KalenderZustand.QUELLE)?.zustimmung == true)
    }

    @Test fun ohneDatenUndOhneZustimmungStehtDerHinweisDaNichtDieFehlermeldung() {
        assertEquals(KalenderAnsicht.HINWEIS, KalenderZustand.von(nasdaqAus = true, hatDaten = false, fehlt = true))
        assertEquals(KalenderAnsicht.HINWEIS, KalenderZustand.von(nasdaqAus = true, hatDaten = false, fehlt = false))
    }

    @Test fun mitZustimmungLaedtDannFehltOderZeigtDaten() {
        assertEquals(KalenderAnsicht.LAEDT, KalenderZustand.von(nasdaqAus = false, hatDaten = false, fehlt = false))
        assertEquals(KalenderAnsicht.FEHLER, KalenderZustand.von(nasdaqAus = false, hatDaten = false, fehlt = true))
        assertEquals(KalenderAnsicht.DATEN, KalenderZustand.von(nasdaqAus = false, hatDaten = true, fehlt = false))
    }

    @Test fun vorhandeneTerminebleibenAuchOhneZustimmungSichtbar() {
        // zum Beispiel die Termine der eigenen Werte aus Yahoo
        assertEquals(KalenderAnsicht.DATEN, KalenderZustand.von(nasdaqAus = true, hatDaten = true, fehlt = false))
    }

    @Test fun platzhalterHatDieHoeheDerFertigenZeilen() {
        // Quartalszahlen: Datumszeile, zwei Zeitkoepfe, fuenf Terminzeilen
        assertEquals(24 + 2 * 28 + 5 * 66, KalenderZustand.platzDp(zeilen = 5, zeilenHoehe = KalenderZustand.TERMIN_HOEHE, gruppen = 2))
        // Dividenden: Datumszeile und fuenf Zeilen
        assertEquals(24 + 5 * 66, KalenderZustand.platzDp(zeilen = 5, zeilenHoehe = KalenderZustand.TERMIN_HOEHE, gruppen = 0))
    }

    // Die Vollseiten (Quartalszahlen, Dividenden, Wirtschaft ueber discover/...) zeigen denselben Hinweis wie die Maerkte-Seite
    @Test fun vollseitenZeigenDenHinweisMitSchalter() {
        val ui = java.io.File("src/main/java/app/tryfolio/ui").takeIf { it.isDirectory } ?: java.io.File("app/src/main/java/app/tryfolio/ui")
        for (datei in listOf("NasdaqSeiten.kt", "QuartalszahlenSeite.kt")) {
            val text = java.io.File(ui, datei).readText()
            assertTrue(datei, text.contains("rememberNasdaqAus()") && text.contains("NasdaqKalenderHinweis(oeffnen)"))
        }
        val wochen = java.io.File(ui, "NasdaqSeiten.kt").readText().split("NasdaqKalenderHinweis(oeffnen)").size - 1
        assertTrue("Dividenden, Wirtschaft (Seite und Abschnitt), Maerkte", wochen >= 4)
        val discover = java.io.File(ui, "Discover.kt").readText()
        for (seite in listOf("QuartalszahlenPage", "DividendenPage", "WirtschaftPage")) {
            assertTrue(seite, discover.contains("$seite(state, onBack = onBack") && discover.lines().first { it.contains("$seite(") }.contains("oeffnen = oeffnen"))
        }
    }

    @Test fun hinweistextGibtEsInBeidenSprachen() {
        assertTrue(Runde11Texte.text(true, "kal.nasdaq").contains("Nasdaq"))
        assertTrue(Runde11Texte.text(false, "kal.nasdaq").contains("Nasdaq"))
        assertEquals(Runde11Texte.schluessel(true), Runde11Texte.schluessel(false))
    }
}
