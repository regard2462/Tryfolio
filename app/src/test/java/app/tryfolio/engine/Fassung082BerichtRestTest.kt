package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// r29e: remaining errors of the report as pure functions (fiscal year end, anchor of heading and introduction, speculative stocks)
class Fassung082BerichtRestTest {

    @Test fun yearEndOneDateForBothPlaces() {
        // Apple: provider names Saturday 26.09., table ends at month end. Both places compute with the same function
        val bilanz = ExportBericht.displayYearEnd("2026-09-26", "2026-09-30")
        val bewertung = ExportBericht.displayYearEnd("2026-09-26", "2026-09-30")
        assertEquals("2026-09-26", bilanz)
        assertEquals(bilanz, bewertung)
        // NVIDIA: 25.01. instead of 31.01. (six days)
        assertEquals("2026-01-25", ExportBericht.displayYearEnd("2026-01-25", "2026-01-31"))
        // without data or with a large distance the table's date stays
        assertEquals("2026-01-31", ExportBericht.displayYearEnd("", "2026-01-31"))
        assertEquals("2026-01-31", ExportBericht.displayYearEnd("2025-01-26", "2026-01-31"))
    }

    @Test fun anchorMovesAlongWhenHeadingNotAtTop() {
        // heading in the middle of the page, short introduction: moves along
        assertTrue(SeitenRegeln.anchorMovesAlong(true, 600f, 700f, 40f))
        // without anchor, already at the top or with a very long introduction: no
        assertFalse(SeitenRegeln.anchorMovesAlong(false, 600f, 700f, 40f))
        assertFalse(SeitenRegeln.anchorMovesAlong(true, 40f, 700f, 40f))
        assertFalse(SeitenRegeln.anchorMovesAlong(true, 300f, 300f + SeitenRegeln.ANKER_MAX + 1f, 40f))
    }

    @Test fun speculationHeadlinesDroppedRealNewsStay() {
        assertFalse(NachrichtenRegeln.usableUrl("Trump plädiert für Ex-Apple-Chef Tim Cook als Nachfolger von Nvidia-Chef Huang"))
        assertFalse(NachrichtenRegeln.usableUrl("Trump pushes for Tim Cook as successor to Nvidia chief"))
        assertTrue(NachrichtenRegeln.usableUrl("Apple ernennt John Ternus zum Nachfolger von Tim Cook"))
        assertTrue(NachrichtenRegeln.usableUrl("Nvidia steigert Umsatz im Quartal auf 57 Milliarden Dollar"))
    }
}
