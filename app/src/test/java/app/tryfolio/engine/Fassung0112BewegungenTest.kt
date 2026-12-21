package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.i18n.BewegungenTexte
import app.tryfolio.market.Catalog
import app.tryfolio.ui.movers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 0.86: „Größte Bewegungen“ (biggest movers) shows the same percentages as watchlist and security page and states the date when it is not today.
// Invented values.
class Fassung0112BewegungenTest {
    private val std = 3_600_000L
    // Tuesday, 15:00 UTC, i.e. before trading starts in New York
    private val jetzt = 1_796_000_000_000L - (1_796_000_000_000L % 86_400_000L) + 15 * std

    private val stocks = listOf(
        Catalog.Stock("ALFA", "Alfa Beispiel", "US", "SOFTWARE", emptyList()),
        Catalog.Stock("BETA", "Beta Beispiel", "US", "SOFTWARE", emptyList()),
    )

    // Yesterday +92 % against the close before, today pre-market minus 3 %
    private fun vorboerslich() = Quote(
        "ALFA", price = 9.7, prevClose = 10.0, regularPrice = 10.0, schlussDavor = 5.2, volume = 5e6,
        marketState = "PRE", marketTime = jetzt - 30 * 60_000L, updatedAt = jetzt,
    )

    @Test(timeout = 20_000)
    fun vortagUndHeuteZaehltDerVorboerslicheKurs() {
        val q = vorboerslich()
        assertEquals(-3.0, q.changePct, 1e-9)
        assertEquals(q.changePct, q.sitzungPct, 1e-9)
        assertEquals(BewegungenStand.Art.VORBOERSLICH, BewegungenStand.art(q, jetzt))
    }

    @Test(timeout = 20_000)
    fun listeStimmtMitDemAppTageswertUeberein() {
        val faelle = listOf(
            vorboerslich(),
            Quote("BETA", price = 102.0, prevClose = 100.0, volume = 5e6, marketState = "REGULAR", marketTime = jetzt - 60_000L),
            Quote("BETA", price = 98.0, prevClose = 100.0, volume = 5e6, marketState = "CLOSED", marketTime = jetzt - 40 * 60_000L),
            Quote("BETA", price = 98.0, prevClose = 100.0, volume = 5e6, marketState = "POST", marketTime = jetzt - 60_000L),
        )
        for (q in faelle) assertEquals(q.changePct, q.sitzungPct, 1e-9)
        val liste = movers(mapOf("ALFA" to faelle[0]), stocks, jetzt)
        assertEquals(listOf("ALFA"), liste.map { it.first.s })
        assertEquals(-3.0, liste[0].second.sitzungPct, 1e-9)
    }

    @Test(timeout = 20_000)
    fun ohneVorboerslichenKursBleibtDieLetzteSitzung() {
        // Yahoo response before trading starts without a pre-market price: the reference is the close before, the change that of the last session
        val q = Quote("BETA", price = 20.41, prevClose = 10.63, regularPrice = 20.41, schlussDavor = 10.63, volume = 5e6, marketState = "PRE", letzteSitzung = true, marketTime = jetzt - 17 * std)
        assertEquals(q.changePct, q.sitzungPct, 1e-9)
        assertEquals(BewegungenStand.Art.LETZTE_SITZUNG, BewegungenStand.art(q, jetzt))
    }

    @Test(timeout = 20_000)
    fun veralteterZwischenspeicherZaehltNicht() {
        val alt = vorboerslich().copy(marketTime = jetzt - 8 * 24 * std)
        assertFalse(BewegungenStand.frisch(alt, jetzt))
        assertTrue(BewegungenStand.frisch(vorboerslich(), jetzt))
        assertTrue(movers(mapOf("ALFA" to alt), stocks, jetzt).isEmpty())
        // Weekend and holiday: a four days old close stays valid
        assertTrue(BewegungenStand.frisch(vorboerslich().copy(marketTime = jetzt - 4 * 24 * std), jetzt))
    }

    @Test(timeout = 20_000)
    fun standDerListe() {
        val vor = vorboerslich()
        val heute = Quote("BETA", price = 102.0, prevClose = 100.0, marketState = "REGULAR", marketTime = jetzt - 60_000L)
        val gestern = Quote("BETA", price = 102.0, prevClose = 100.0, marketState = "CLOSED", marketTime = jetzt - 20 * std)
        assertEquals(BewegungenStand.Art.HEUTE, BewegungenStand.stand(listOf(heute), jetzt).art)
        assertEquals(BewegungenStand.Art.HEUTE, BewegungenStand.stand(emptyList(), jetzt).art)
        assertEquals(BewegungenStand.Art.VORBOERSLICH, BewegungenStand.stand(listOf(vor, vor, heute), jetzt).art)
        assertEquals(BewegungenStand.Art.HEUTE, BewegungenStand.stand(listOf(vor, heute), jetzt).art)
        val s = BewegungenStand.stand(listOf(gestern, gestern, heute), jetzt)
        assertEquals(BewegungenStand.Art.LETZTE_SITZUNG, s.art)
        assertEquals(gestern.marketTime, s.zeit)
    }

    @Test(timeout = 20_000)
    fun beschriftungInBeidenSprachen() {
        val vor = BewegungenStand.Stand(BewegungenStand.Art.VORBOERSLICH, 0L)
        val letzte = BewegungenStand.Stand(BewegungenStand.Art.LETZTE_SITZUNG, jetzt)
        assertEquals("Vorbörslich", BewegungenTexte.text(true, vor, ""))
        assertEquals("Pre-market", BewegungenTexte.text(false, vor, ""))
        assertEquals("Letzte Sitzung 30.11.", BewegungenTexte.text(true, letzte, "30.11."))
        assertEquals("Last session 30 Nov", BewegungenTexte.text(false, letzte, "30 Nov"))
        assertEquals("", BewegungenTexte.text(true, BewegungenStand.Stand(BewegungenStand.Art.HEUTE, 0L), ""))
    }
}
