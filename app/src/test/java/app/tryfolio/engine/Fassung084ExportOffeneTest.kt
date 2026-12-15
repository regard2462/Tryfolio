package app.tryfolio.engine

import app.tryfolio.i18n.ExportTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Offene Punkte des Exports (29.11.2026): Umbruch mit Einheiten, Namen, Titel, Nachrichtenfilter, Segmentnamen, Einzahl-Texte
class Fassung084ExportOffeneTest {

    @Test fun umbruchLaesstEinheitBeiDerZahl() {
        for (breite in listOf(40f, 60f, 80f, 120f)) {
            val zeilen = ExportSchrift.umbrechen("Umsatz von 1,2 Mrd. USD und 30 Mio. EUR im Jahr", 8.4f, false, breite)
            assertTrue(zeilen.toString(), zeilen.none { it.startsWith("USD") || it.startsWith("Mrd.") || it.startsWith("Mio.") || it.startsWith("EUR") })
        }
    }

    @Test fun namenEinheitlich() {
        assertEquals("Jen Hsun Huang", ExportHilfen.personName("JEN Hsun Huang"))
        assertEquals("Arthur D. Levinson", ExportHilfen.personName("Arthur d. Levinson"))
        assertEquals("UBS Group AG", ExportHilfen.personName("UBS Group AG"))
        assertEquals("VANGUARD", ExportHilfen.personName("VANGUARD"))
    }

    @Test fun abgeschnittenerTitelWirdGekuerzt() {
        assertEquals("Senior Vice President, APAC", ExportHilfen.titelOhneAbbruch("Senior Vice President, APAC und"))
        assertEquals("Senior Vice President, APAC", ExportHilfen.titelOhneAbbruch("Senior Vice President, APAC and,"))
        assertEquals("Chief Financial Officer", ExportHilfen.titelOhneAbbruch("Chief Financial Officer"))
    }

    @Test fun nachrichtenOhneRatgeberBoulevardProfil() {
        assertFalse(NachrichtenRegeln.brauchbar("Apple Inc. (AAPL) Stock Price, News, Quote & History"))
        assertFalse(NachrichtenRegeln.brauchbar("Tim Cook: Net Worth, Biography and more"))
        assertFalse(NachrichtenRegeln.brauchbar("So geht's: Aktien kaufen als Anfänger"))
        assertFalse(NachrichtenRegeln.brauchbar("Promi-Hochzeit: Der Tech-Milliardär heiratet"))
        assertTrue(NachrichtenRegeln.brauchbar("Apple steigert Umsatz im vierten Quartal"))
        assertTrue(NachrichtenRegeln.brauchbar("Nvidia-Chef verkauft Aktien für 100 Millionen Dollar"))
        assertTrue(NachrichtenRegeln.brauchbar("Skandal bei VW: Staatsanwaltschaft ermittelt"))
    }

    @Test fun segmentnamenUndWeltregionen() {
        assertEquals("Amerika", ExportBericht.regionName("Americas Segment", true))
        assertEquals("Americas", ExportBericht.regionName("Americas", false))
        assertEquals("Übriges Asien-Pazifik", ExportBericht.regionName("Rest of Asia Pacific", true))
        assertTrue(ExportBericht.segmenteSindRegionen(listOf("Americas", "Europe", "Greater China", "Japan", "Rest of Asia Pacific")))
        assertFalse(ExportBericht.segmenteSindRegionen(listOf("iPhone", "Mac", "iPad", "Services")))
    }

    @Test fun einzahlTexteVorhanden() {
        for (de in listOf(true, false)) {
            assertTrue(ExportTexte.text(de, "konzern.inLand1", listOf("5")).contains("1 "))
            assertTrue(ExportTexte.text(de, "konzern.ohneLand1", listOf("5", "1", "2")).contains("1 "))
            assertTrue(ExportTexte.text(de, "ua.hinweisGleich", listOf("4", "USD", "12.2025", "12.2025", "29.11.2026")).contains("12.2025"))
            assertFalse(ExportTexte.text(de, "ua.hinweisGleich", listOf("4", "USD", "12.2025", "12.2025", "29.11.2026")).contains("zwischen"))
        }
    }

    @Test fun kurzblattHinweisImBerichtVerweistNichtAufSich() {
        assertFalse(ExportTexte.text(true, "kurz.fehltBericht", listOf("Insider")).contains("im Bericht"))
        assertTrue(ExportTexte.text(true, "kurz.fehlt", listOf("Insider")).contains("im Bericht"))
    }
}
