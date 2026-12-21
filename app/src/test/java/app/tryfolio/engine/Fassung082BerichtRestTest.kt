package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// r29e: remaining errors of the report as pure functions (fiscal year end, anchor of heading and introduction, speculative stocks)
class Fassung082BerichtRestTest {

    @Test fun jahresendeEinDatumFuerBeideOrte() {
        // Apple: provider names Saturday 26.09., table ends at month end. Both places compute with the same function
        val bilanz = ExportBericht.jahrEndeAnzeige("2026-09-26", "2026-09-30")
        val bewertung = ExportBericht.jahrEndeAnzeige("2026-09-26", "2026-09-30")
        assertEquals("2026-09-26", bilanz)
        assertEquals(bilanz, bewertung)
        // NVIDIA: 25.01. instead of 31.01. (six days)
        assertEquals("2026-01-25", ExportBericht.jahrEndeAnzeige("2026-01-25", "2026-01-31"))
        // without data or with a large distance the table's date stays
        assertEquals("2026-01-31", ExportBericht.jahrEndeAnzeige("", "2026-01-31"))
        assertEquals("2026-01-31", ExportBericht.jahrEndeAnzeige("2025-01-26", "2026-01-31"))
    }

    @Test fun ankerZiehtMitWennUeberschriftNichtOben() {
        // heading in the middle of the page, short introduction: moves along
        assertTrue(SeitenRegeln.ankerZiehtMit(true, 600f, 700f, 40f))
        // without anchor, already at the top or with a very long introduction: no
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
