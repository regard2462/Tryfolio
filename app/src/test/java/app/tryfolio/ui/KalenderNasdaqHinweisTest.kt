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

// Markets, movements and outlook: quarterly figures, dividend dates and economic events come from Nasdaq. Nasdaq has its own
// consent; whoever has only confirmed the notice on Yahoo Finance does not have it. The blocks then said "nicht erreichbar" (not reachable)
// and left room for one row, after the response everything below jumped.
class KalenderNasdaqHinweisTest {

    private val vorher = Quellenwahl.zugestimmtFlow.value

    @Before fun aus() { Quellenwahl.setTo(emptySet()) }

    @After fun navigateBack() { Quellenwahl.setConsents(vorher) }

    @Test fun nasdaqStaysOffAfterYahooNotice() {
        Quellenwahl.setConsents(setOf(Quellenrang.Q.YAHOO))
        assertTrue(Quellenwahl.allowed(Quellenrang.Q.YAHOO))
        assertFalse(Quellenwahl.allowed(Quellenrang.Q.NASDAQ))
        assertTrue(Quellenwahl.lacksConsent(Quellenrang.Q.NASDAQ))
    }

    @Test fun nasdaqSourceOnWithConsent() {
        Quellenwahl.setConsents(setOf(Quellenrang.Q.YAHOO, Quellenrang.Q.NASDAQ))
        assertTrue(Quellenwahl.allowed(Quellenrang.Q.NASDAQ))
    }

    @Test fun calendarNeedsNasdaq() {
        assertEquals(Quellenrang.Q.NASDAQ, KalenderZustand.QUELLE)
        assertTrue(Quellenrang.quelle(KalenderZustand.QUELLE)?.zustimmung == true)
    }

    @Test fun noDataNoConsentShowsNoticeNotError() {
        assertEquals(KalenderAnsicht.HINWEIS, KalenderZustand.von(nasdaqAus = true, hatDaten = false, fehlt = true))
        assertEquals(KalenderAnsicht.HINWEIS, KalenderZustand.von(nasdaqAus = true, hatDaten = false, fehlt = false))
    }

    @Test fun withConsentLoadsThenMissingOrData() {
        assertEquals(KalenderAnsicht.LAEDT, KalenderZustand.von(nasdaqAus = false, hatDaten = false, fehlt = false))
        assertEquals(KalenderAnsicht.FEHLER, KalenderZustand.von(nasdaqAus = false, hatDaten = false, fehlt = true))
        assertEquals(KalenderAnsicht.DATEN, KalenderZustand.von(nasdaqAus = false, hatDaten = true, fehlt = false))
    }

    @Test fun existingDatesStayVisibleWithoutConsent() {
        // for example the dates of the own securities from Yahoo
        assertEquals(KalenderAnsicht.DATEN, KalenderZustand.von(nasdaqAus = true, hatDaten = true, fehlt = false))
    }

    @Test fun placeholderHasHeightOfFinalRows() {
        // Quarterly figures: date row, two time headers, five date rows
        assertEquals(24 + 2 * 28 + 5 * 66, KalenderZustand.placeholderHeightDp(zeilen = 5, zeilenHoehe = KalenderZustand.TERMIN_HOEHE, gruppen = 2))
        // Dividends: date row and five rows
        assertEquals(24 + 5 * 66, KalenderZustand.placeholderHeightDp(zeilen = 5, zeilenHoehe = KalenderZustand.TERMIN_HOEHE, gruppen = 0))
    }

    // The full pages (quarterly figures, dividends, economy via discover/...) show the same notice as the markets page
    @Test fun fullPagesShowNoticeWithToggle() {
        val ui = listOf("src", "app/src", "../app/src").map { java.io.File("$it/main/java/app/tryfolio/ui") }.first { it.isDirectory }
        for (datei in listOf("NasdaqSeiten.kt", "QuartalszahlenSeite.kt")) {
            val text = java.io.File(ui, datei).readText()
            assertTrue(datei, text.contains("rememberNasdaqOff()") && text.contains("NasdaqCalendarNote(oeffnen)"))
        }
        val wochen = java.io.File(ui, "NasdaqSeiten.kt").readText().split("NasdaqCalendarNote(oeffnen)").size - 1
        assertTrue("Dividenden, Wirtschaft (Seite und Abschnitt), Maerkte", wochen >= 4)
        val discover = java.io.File(ui, "Discover.kt").readText()
        for (seite in listOf("EarningsCalendarPage", "DividendsPage", "EconomyPage")) {
            assertTrue(seite, discover.contains("$seite(state, onBack = onBack") && discover.lines().first { it.contains("$seite(") }.contains("oeffnen = oeffnen"))
        }
    }

    @Test fun noticeTextExistsInBothLanguages() {
        assertTrue(Runde11Texte.text(true, "kal.nasdaq").contains("Nasdaq"))
        assertTrue(Runde11Texte.text(false, "kal.nasdaq").contains("Nasdaq"))
        assertEquals(Runde11Texte.keyOf(true), Runde11Texte.keyOf(false))
    }
}
