package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Version 5.94: corrections to valuation, balance sheet quality and analysts from the expert review.
class Fassung594BewertungTest {

    @Test fun changeWithNegativePreviousYear() {
        assertEquals(150.0, Bewertungsblick.changeBetween(5.0, -10.0)!!, 1e-9)
        assertEquals(50.0, Bewertungsblick.changeBetween(-5.0, -10.0)!!, 1e-9)
        assertEquals(-20.0, Bewertungsblick.changeBetween(8.0, 10.0)!!, 1e-9)
    }

    @Test fun pegOneIsNeutral() {
        assertEquals(50.0, Aktienfinder.pegPoints(1.0), 1e-9)
        assertEquals(70.0, Aktienfinder.pegPoints(0.5), 1e-9)
    }

    private val jahr = Qualitaet.Jahr(
        ende = "2025-12-31", bilanzsumme = 1000.0, verbindlichkeiten = 600.0, betriebskapital = 100.0,
        gewinnruecklagen = 200.0, ebit = 80.0, umsatz = 1500.0,
    )

    @Test fun altmanForManufacturersAndOthers() {
        val h = Qualitaet.altman(jahr, 800.0, Qualitaet.Fassung.HERSTELLER)!!
        assertEquals(1.2 * 0.1 + 1.4 * 0.2 + 3.3 * 0.08 + 0.6 * 800 / 600 + 1.5, h.z, 1e-9)
        val a = Qualitaet.altman(jahr, null, Qualitaet.Fassung.ANDERE)!!
        assertEquals(6.56 * 0.1 + 3.26 * 0.2 + 6.72 * 0.08 + 1.05 * 400 / 600, a.z, 1e-9)
        assertEquals(Qualitaet.Zone.GRAU, a.zone)
        assertEquals(Qualitaet.Zone.SICHER, Qualitaet.zone(2.7, Qualitaet.Fassung.ANDERE))
        assertEquals(Qualitaet.Zone.GRAU, Qualitaet.zone(2.7))
        assertNull(Qualitaet.altman(jahr, null, Qualitaet.Fassung.HERSTELLER))
    }

    @Test fun variantByIndustry() {
        assertEquals(Qualitaet.Fassung.HERSTELLER, Qualitaet.modelVariant("Industrials", "Specialty Industrial Machinery"))
        assertEquals(Qualitaet.Fassung.ANDERE, Qualitaet.modelVariant("Technology", "Software - Infrastructure"))
        assertEquals(Qualitaet.Fassung.ANDERE, Qualitaet.modelVariant("Consumer Cyclical", "Internet Retail"))
        assertEquals(Qualitaet.Fassung.ANDERE, Qualitaet.modelVariant("Utilities", "Utilities - Regulated Electric"))
        assertNull(Qualitaet.modelVariant("Real Estate", "REIT - Industrial"))
        assertNull(Qualitaet.modelVariant("Financial Services", "Banks - Regional"))
        assertEquals(Qualitaet.Fassung.HERSTELLER, Qualitaet.finderVariant("MASCHINEN"))
        assertEquals(Qualitaet.Fassung.ANDERE, Qualitaet.finderVariant("SOFTWARE"))
        assertNull(Qualitaet.finderVariant("IMMOBILIEN"))
    }

    @Test fun sellCountsSingle() {
        assertEquals(-1, Analystenbilanz.levelOf("Sell"))
        assertEquals(-2, Analystenbilanz.levelOf("Strong Sell"))
        assertEquals(1, Analystenbilanz.levelOf("Buy"))
    }
}
