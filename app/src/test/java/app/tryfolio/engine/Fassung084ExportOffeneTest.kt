package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// open points of the export (29.11.2026): wrapping with units, names, titles, news filter, segment names, singular texts
class Fassung084ExportOffeneTest {

    @Test fun lineBreakKeepsUnitWithNumber() {
        for (breite in listOf(40f, 60f, 80f, 120f)) {
            val zeilen = ExportSchrift.wrapText("Umsatz von 1,2 Mrd. USD und 30 Mio. EUR im Jahr", 8.4f, false, breite)
            assertTrue(zeilen.toString(), zeilen.none { it.startsWith("USD") || it.startsWith("Mrd.") || it.startsWith("Mio.") || it.startsWith("EUR") })
        }
    }

    @Test fun namesAreConsistent() {
        assertEquals("Jen Hsun Huang", ExportHilfen.personName("JEN Hsun Huang"))
        assertEquals("Arthur D. Levinson", ExportHilfen.personName("Arthur d. Levinson"))
        assertEquals("UBS Group AG", ExportHilfen.personName("UBS Group AG"))
        assertEquals("VANGUARD", ExportHilfen.personName("VANGUARD"))
    }

    @Test fun truncatedTitleIsShortened() {
        assertEquals("Senior Vice President, APAC", ExportHilfen.titleWithoutCutoff("Senior Vice President, APAC und"))
        assertEquals("Senior Vice President, APAC", ExportHilfen.titleWithoutCutoff("Senior Vice President, APAC and,"))
        assertEquals("Chief Financial Officer", ExportHilfen.titleWithoutCutoff("Chief Financial Officer"))
    }

    @Test fun newsWithoutAdvisorTabloidProfile() {
        assertFalse(NachrichtenRegeln.usableUrl("Apple Inc. (AAPL) Stock Price, News, Quote & History"))
        assertFalse(NachrichtenRegeln.usableUrl("Tim Cook: Net Worth, Biography and more"))
        assertFalse(NachrichtenRegeln.usableUrl("So geht's: Aktien kaufen als Anfänger"))
        assertFalse(NachrichtenRegeln.usableUrl("Promi-Hochzeit: Der Tech-Milliardär heiratet"))
        assertTrue(NachrichtenRegeln.usableUrl("Apple steigert Umsatz im vierten Quartal"))
        assertTrue(NachrichtenRegeln.usableUrl("Nvidia-Chef verkauft Aktien für 100 Millionen Dollar"))
        assertTrue(NachrichtenRegeln.usableUrl("Skandal bei VW: Staatsanwaltschaft ermittelt"))
    }

    @Test fun segmentNamesAndWorldRegions() {
        assertEquals("Amerika", ExportBericht.regionName("Americas Segment", true))
        assertEquals("Americas", ExportBericht.regionName("Americas", false))
        assertEquals("Übriges Asien-Pazifik", ExportBericht.regionName("Rest of Asia Pacific", true))
        assertTrue(ExportBericht.areSegmentsRegions(listOf("Americas", "Europe", "Greater China", "Japan", "Rest of Asia Pacific")))
        assertFalse(ExportBericht.areSegmentsRegions(listOf("iPhone", "Mac", "iPad", "Services")))
    }

    @Test fun singularTextsPresent() {
        for (de in listOf(true, false)) {
            assertTrue(ExportTexte.text(de, "konzern.inLand1", listOf("5")).contains("1 "))
            assertTrue(ExportTexte.text(de, "konzern.ohneLand1", listOf("5", "1", "2")).contains("1 "))
            assertTrue(ExportTexte.text(de, "ua.hinweisGleich", listOf("4", "USD", "12.2025", "12.2025", "29.11.2026")).contains("12.2025"))
            assertFalse(ExportTexte.text(de, "ua.hinweisGleich", listOf("4", "USD", "12.2025", "12.2025", "29.11.2026")).contains("zwischen"))
        }
    }

    @Test fun summaryNoteInReportDoesNotReferToItself() {
        assertFalse(ExportTexte.text(true, "kurz.fehltBericht", listOf("Insider")).contains("im Bericht"))
        assertTrue(ExportTexte.text(true, "kurz.fehlt", listOf("Insider")).contains("im Bericht"))
    }
}
