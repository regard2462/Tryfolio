package app.tryfolio.engine

import app.tryfolio.engine.BullBear.Thema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// round 23: findings from the review of the NVIDIA report (leadership crisis without minus point, reverse DCF with 0.0 %,
// outdated company description).
class Fassung081R23Test {
    private fun themen(t: String) = BullBear.themen(t).toSet()

    @Test(timeout = 5000)
    fun fuehrungskriseZaehltAlsMinuspunkt() {
        assertTrue(Thema.PERSONAL in themen("Nach dem Rauswurf von Jensen Huang: Nvidia-Verwaltungsrat schließt Rückkehr aus"))
        assertTrue(Thema.PERSONAL in themen("Nvidia board rules out return of founder Jensen Huang"))
        assertTrue(Thema.PERSONAL in themen("Nvidia names interim CEO after founder ousted"))
        assertTrue(Thema.PERSONAL in themen("Der Vorstand holt einen Übergangs-CEO"))
    }

    @Test(timeout = 5000)
    fun gewoehnlicheMeldungenBleibenOhnePersonalThema() {
        assertFalse(Thema.PERSONAL in themen("Nvidia beats estimates with record data center revenue"))
        assertFalse(Thema.PERSONAL in themen("Apple CEO Tim Cook presents new iPhone"))
    }

    @Test
    fun zielKgvHatEineObergrenzeVonZwanzig() {
        // industry 48.8 (chip companies): the target after ten years becomes 20 instead of 35, the price then implies growth and not 0 %
        val ziel = Bewertungsblick.zielKgv(48.8)
        assertEquals(20.0, ziel, 1e-9)
        val e = ReverseDcf.wachstum(16.2, Bewertungsblick.RENDITE, ziel, Bewertungsblick.JAHRE)!!
        assertEquals(5.7, e.wachstum, 0.1)
        // without the upper limit the result would be 0.0 %
        val alt = ReverseDcf.wachstum(16.2, Bewertungsblick.RENDITE, 35.0, Bewertungsblick.JAHRE)!!
        assertTrue(alt.wachstum < 1.0)
        // cheap stocks keep their information: P/E 9 and P/E 16 give different numbers
        val a = ReverseDcf.wachstum(9.0, Bewertungsblick.RENDITE, 15.0, Bewertungsblick.JAHRE)!!.wachstum
        val b = ReverseDcf.wachstum(16.0, Bewertungsblick.RENDITE, 15.0, Bewertungsblick.JAHRE)!!.wachstum
        assertTrue(a < b)
        assertEquals(8.0, Bewertungsblick.zielKgv(4.0), 1e-9)
        assertEquals(15.0, Bewertungsblick.zielKgv(null), 1e-9)
    }

    @Test(timeout = 5000)
    fun fuehrungskriseTrifftKeineHarmlosenMeldungen() {
        assertFalse(Thema.PERSONAL in themen("Nvidia CEO fired up about AI demand"))
        assertFalse(Thema.PERSONAL in themen("CEO says lawsuit dismissed"))
        assertFalse(Thema.PERSONAL in themen("Rival dismisses CEO's claims"))
        assertFalse(Thema.PERSONAL in themen("Board rejects plan to return capital to shareholders"))
        assertFalse(Thema.PERSONAL in themen("Abgang von Kunden bremst den Umsatz"))
        assertTrue(Thema.PERSONAL in themen("CEO ousted after probe"))
        assertTrue(Thema.PERSONAL in themen("Founder was fired by the board"))
        assertTrue(Thema.PERSONAL in themen("Board rules out return of founder Jensen Huang"))
    }

    @Test
    fun veralteteMessgroessenEntfallenAusDerBeschreibung() {
        val jetzt = 1_795_000_000_000L // November 2026
        val text = "Nvidia entwirft Grafikprozessoren. Im zweiten Quartal 2022 hatte das Unternehmen einen Marktanteil von 88 Prozent bei Desktop-Grafikkarten. Der Sitz ist Santa Clara."
        val neu = BeschreibungMarktwert.ohneMarktwert(text, jetzt)
        assertFalse(neu.contains("Marktanteil"))
        assertTrue(neu.contains("Grafikprozessoren"))
        assertTrue(neu.contains("Santa Clara"))
        // current data and sentences without a measured quantity stay
        val aktuell = "Das Unternehmen gründete sich 1993. Der Umsatz stieg 2026 auf 216 Milliarden Dollar."
        assertEquals(aktuell, BeschreibungMarktwert.ohneMarktwert(aktuell, jetzt))
    }
}
