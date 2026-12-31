package app.tryfolio.ui

import app.tryfolio.data.AssetType
import app.tryfolio.engine.Aktienkennzahlen
import app.tryfolio.engine.DepotProfil
import app.tryfolio.engine.DepotProfil.Pruefung
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Inputs of the portfolio profile from a security's data: what fits the type of security and what is missing.
class Fassung080DepotProfilLaderTest {

    private fun metricsFor(r1: Double? = 0.2, r5: Double? = 0.1, r10: Double? = null, rueck: Double = -0.3, tage: Long = 400L) =
        Aktienkennzahlen.Ergebnis(
            rendite1 = r1, rendite5 = r5, rendite10 = r10, schwankung = 0.2, maxRueckgang = rueck, maxRueckgangTag = 0L,
            laengsterRueckgangTage = tage, laufend = false, ab = 0L, beta = null, korrelation = null,
        )

    private fun inputFor(
        typ: AssetType, p: MarketApi.Profile?, kz: Aktienkennzahlen.Ergebnis? = null, div: List<MarketApi.DividendEvent>? = null,
    ) = DepotProfilLader.profileInput(typ, p, emptyList(), kz, div, null, emptyMap(), null)

    @Test fun cryptoHasOnlyPriceData() {
        val e = inputFor(AssetType.CRYPTO, null, metricsFor())
        val m = DepotProfil.profileChecks(e.copy(ergebnisSeitKauf = 5.0))
        assertEquals(
            setOf(Pruefung.RENDITE_1J, Pruefung.RENDITE_5J, Pruefung.RUECKGANG, Pruefung.UNTER_HOCH, Pruefung.ERGEBNIS_KAUF), m.keys,
        )
        // Without prices and without profile only the result of the position remains
        assertEquals(setOf(Pruefung.ERGEBNIS_KAUF), DepotProfil.profileChecks(inputFor(AssetType.CRYPTO, null).copy(ergebnisSeitKauf = -3.0)).keys)
    }

    @Test fun etfHasNoBalanceSheetOrValuation() {
        val p = MarketApi.Profile(dividendYield = 1.5, trailingPe = 20.0)
        val m = DepotProfil.profileChecks(inputFor(AssetType.ETF, p, metricsFor()))
        assertEquals(true, m[Pruefung.ZAHLT])
        assertEquals(false, m[Pruefung.DIV_RENDITE])
        assertFalse(m.containsKey(Pruefung.KGV))
        assertFalse(m.containsKey(Pruefung.BILANZ))
        assertFalse(m.containsKey(Pruefung.AUSSCHUETTUNG))
        assertEquals(true, m[Pruefung.RENDITE_1J])
    }

    @Test fun stockWithoutDividendPaysNothing() {
        val p = MarketApi.Profile(sector = "Technology", industry = "Software - Infrastructure")
        val nichts = DepotProfil.profileChecks(inputFor(AssetType.STOCK, p, null, emptyList()))
        assertEquals(false, nichts[Pruefung.ZAHLT])
        assertEquals(false, nichts[Pruefung.DIV_RENDITE])
        assertEquals(false, nichts[Pruefung.ERHOEHT])
        assertFalse(nichts.containsKey(Pruefung.NICHT_GEKUERZT))
        // Dividend history not loaded: unknown whether the stock pays
        val unbekannt = DepotProfil.profileChecks(inputFor(AssetType.STOCK, p, null, null))
        assertFalse(unbekannt.containsKey(Pruefung.ZAHLT))
    }

    @Test fun stockWithNumbersFromProfile() {
        val p = MarketApi.Profile(
            sector = "Technology", industry = "Software - Infrastructure", trailingPe = 14.0, totalAssets = 100.0, equity = 30.0,
            yearly = listOf(MarketApi.FinPeriod("2024", 0L, 100.0, 10.0), MarketApi.FinPeriod("2025", 1L, 110.0, 12.0)),
        )
        val e = inputFor(AssetType.STOCK, p, metricsFor())
        assertFalse(e.bank)
        assertEquals(14.0, e.kgv!!, 1e-9)
        assertEquals(10.0, e.umsatzWachstum!!, 1e-9)
        assertEquals(20.0, e.gewinnWachstum!!, 1e-9)
        assertEquals(20.0, e.gewinnJeJahr!!, 1e-9)
        assertEquals(30.0, e.ekQuote!!, 1e-9)
        // Too few years for the fair P/E, no financial statements for balance sheet and cash flow, no price target
        assertNull(e.fairAbstand)
        assertNull(e.piotroski)
        assertNull(e.altman)
        assertNull(e.ownerEarnings)
        assertNull(e.kurszielPotenzial)
        val m = DepotProfil.profileChecks(e)
        assertEquals(true, m[Pruefung.KGV])
        assertEquals(true, m[Pruefung.UMSATZ])
        assertEquals(true, m[Pruefung.GEWINN])
        assertEquals(true, m[Pruefung.GEWINN_JAHRE])
        assertEquals(true, m[Pruefung.EK_QUOTE])
        assertEquals(true, m[Pruefung.EINGEPREIST])
        assertFalse(m.containsKey(Pruefung.FAIRES_KGV))
        assertFalse(m.containsKey(Pruefung.BILANZ))
        assertFalse(m.containsKey(Pruefung.CASHFLOW))
    }

    @Test fun lossCountsAsNotMet() {
        val p = MarketApi.Profile(sector = "Technology", industry = "Software - Infrastructure", eps = -1.0)
        val e = inputFor(AssetType.STOCK, p)
        assertEquals(-1.0, e.kgv!!, 1e-9)
        assertEquals(false, DepotProfil.profileChecks(e)[Pruefung.KGV])
    }

    @Test fun banksGetTheirOwnYardsticks() {
        val p = MarketApi.Profile(
            sector = "Financial Services", industry = "Banks - Regional", priceToBook = 1.0, returnOnEquity = 12.0,
            totalAssets = 100.0, equity = 12.0, mehr = MarketApi.MehrKennzahlen(gesamtkapitalRendite = 1.2),
        )
        val e = inputFor(AssetType.STOCK, p)
        assertTrue(e.bank)
        assertNull(e.fairAbstand)
        val m = DepotProfil.profileChecks(e)
        assertEquals(true, m[Pruefung.EINGEPREIST])
        assertEquals(true, m[Pruefung.BILANZ])
        assertEquals(true, m[Pruefung.EK_QUOTE])
        assertFalse(m.containsKey(Pruefung.ALTMAN))
        assertFalse(m.containsKey(Pruefung.CASHFLOW))
    }
}
