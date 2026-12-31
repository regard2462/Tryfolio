package app.tryfolio.engine

import app.tryfolio.i18n.DatenstandTexte
import app.tryfolio.market.MarketApi
import app.tryfolio.market.ProfilPlausibel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Round 14, implementer Z: crash on "Mischung entfernen" (remove mix) (1757), implausible metrics from remembered profiles (1750), data status (1706),
// price-to-book of banks in the stock finder row (1702), numbers of the bubbles (1754), date in the name (1753).
class Fassung081R14ZTest {

    // ---------------------------------------------------------------- 1757 list with selected index

    @Test fun validIndexStaysInTheList() {
        assertEquals(0, Runde14z.validIndex(2, 0))
        assertEquals(1, Runde14z.validIndex(2, 2))
        assertEquals(0, Runde14z.validIndex(-3, 2))
        assertEquals(2, Runde14z.validIndex(2, 3))
    }

    @Test fun firstMixIsActiveAfterRemoval() {
        // three mixes, the last one active and removed: two remain, the first is active
        assertEquals(0, Runde14z.indexAfterRemoval(2))
        assertEquals(0, Runde14z.indexAfterRemoval(1))
        assertEquals(0, Runde14z.indexAfterRemoval(0))
    }

    @Test fun oldResultFitsOnlyTheSameNumber() {
        // after removing, three runs still belong to the old result, two mixes are displayed
        assertFalse(Runde14z.isResultMatching(3, 2))
        assertFalse(Runde14z.isResultMatching(1, 2))
        assertTrue(Runde14z.isResultMatching(2, 2))
    }

    @Test fun rememberedPositionPastTheEndDoesNotCount() {
        val xs = listOf(10.0, 20.0, 30.0)
        assertEquals(2, Runde14z.placeOf(2, xs.size) { kotlin.math.abs(xs[it] - 19.0) })
        // position 5 no longer exists: the point closest to price 19 is index 1
        assertEquals(1, Runde14z.placeOf(5, xs.size) { kotlin.math.abs(xs[it] - 19.0) })
        assertEquals(1, Runde14z.placeOf(null, xs.size) { kotlin.math.abs(xs[it] - 19.0) })
        assertEquals(0, Runde14z.placeOf(3, 0) { 0.0 })
    }

    // ---------------------------------------------------------------- 1754 numbers

    @Test fun numbersOnlyForBubblesWithoutRoom() {
        val n = Runde14z.markerNumbers(listOf(4, 2, 7, 5), setOf(2, 5))
        assertEquals(mapOf(4 to 1, 7 to 2), n)
        assertTrue(Runde14z.markerNumbers(listOf(1, 2), setOf(1, 2)).isEmpty())
    }

    // ---------------------------------------------------------------- 1753 date in the name

    @Test fun dateDoesNotBreakBetweenDayAndMonth() {
        assertEquals("Verkauft  GameStop Put 24,50 $  04. Dez.", Runde14z.joinedDate("Verkauft  GameStop Put 24,50 $  04. Dez."))
        assertEquals("Call 16. Juni 28", Runde14z.joinedDate("Call 16. Juni 28"))
        // no month after it: unchanged
        assertEquals("1. Quartal", Runde14z.joinedDate("1. Quartal"))
        assertEquals("Apple Inc.", Runde14z.joinedDate("Apple Inc."))
    }

    // ---------------------------------------------------------------- 1755 sources of the manual lists

    @Test fun listReferencesAreUnderstandable() {
        val de = Runde14z.listProofLabel("Handliste der Route (IWF PortWatch)", true)!!
        val en = Runde14z.listProofLabel("Handliste der Route (IWF PortWatch)", false)!!
        assertFalse(de.contains("Handliste"))
        assertFalse(en.contains("Handliste"))
        assertFalse(de.contains("—") || de.contains("–") || en.contains("—") || en.contains("–"))
        assertNull(Runde14z.listProofLabel("Chipfertigung und Elektronikexport der Anrainer", true))
        assertTrue(Einflussverzeichnis.isListReference("Handliste der Region (GDELT)"))
        assertTrue(Runde14z.listProofLabel("Handliste der Region (GDELT)", true) != null)
        assertTrue(Runde14z.listProofLabel("Handliste Agrarwerte (NOAA ENSO)", false) != null)
    }

    // ---------------------------------------------------------------- 1750 plausibility for remembered profiles too

    // Michelin according to the batch query: earnings of the last twelve months 10.24, expected 3.48, book value 83.87, dividend 4.5
    private fun michelinStatements(epsErwartet: Double = 0.0) = MarketApi.Profile(
        eps = 10.24, trailingPe = 3.15, priceToBook = 0.38, dividendRate = 4.5, dividendYield = 13.9, currentPrice = 32.22, epsErwartet = epsErwartet,
        mehr = MarketApi.MehrKennzahlen(buchwertJeAktie = 83.87, peg = 0.2),
    )

    @Test fun cachedProfileWithPriceBasedExpectationIsCleaned() {
        val p = ProfilPlausibel.cleaned(michelinStatements(), erwartetKurs = 3.48)
        assertEquals(0.0, p.trailingPe, 0.0)
        assertEquals(0.0, p.eps, 0.0)
        assertEquals(0.0, p.priceToBook, 0.0)
        assertEquals(0.0, p.mehr.buchwertJeAktie, 0.0)
        assertEquals(0.0, p.mehr.peg, 0.0)
        // the dividend is above the expected earnings: removed
        assertEquals(0.0, p.dividendRate, 0.0)
        assertEquals(0.0, p.dividendYield, 0.0)
        assertEquals(3.48, p.epsErwartet, 1e-9)
    }

    @Test fun expectationInProfileSufficesWithoutPrice() {
        val p = ProfilPlausibel.cleaned(michelinStatements(epsErwartet = 2.76))
        assertEquals(0.0, p.trailingPe, 0.0)
        // a second pass changes nothing more
        assertEquals(p, ProfilPlausibel.cleaned(p))
    }

    @Test fun expectationFromForwardPeAndPrice() {
        val p = ProfilPlausibel.cleaned(michelinStatements().copy(forwardPe = 9.0))
        assertEquals(0.0, p.trailingPe, 0.0)
    }

    @Test fun profileStaysWithoutExpectationOrWithPlausibleNumbers() {
        val ohne = michelinStatements()
        assertSame(ohne, ProfilPlausibel.cleaned(ohne))
        val normal = MarketApi.Profile(eps = 6.0, trailingPe = 25.0, priceToBook = 30.0, epsErwartet = 6.8, currentPrice = 150.0)
        assertSame(normal, ProfilPlausibel.cleaned(normal, erwartetKurs = 6.8))
        // earnings only slightly above the expectation and P/E 4: not implausible
        val knapp = MarketApi.Profile(eps = 5.0, trailingPe = 4.0, epsErwartet = 4.0)
        assertSame(knapp, ProfilPlausibel.cleaned(knapp))
    }

    @Test fun expectedEpsTakesFirstUsableSource() {
        assertEquals(2.0, Runde14z.expectedEps(null, 0.0, 2.0, 3.0)!!, 0.0)
        assertEquals(5.0, Runde14z.expectedEps(null, kurs = 50.0, kgvErwartet = 10.0)!!, 1e-9)
        assertNull(Runde14z.expectedEps(null, 0.0))
    }

    // ---------------------------------------------------------------- 1706 data status

    // ---------------------------------------------------------------- 1702 price-to-book of banks

    private fun bank(symbol: String, kgv: Double, kbv: Double, branche: String = "Banks - Regional") = Aktienfinder.Daten(
        symbol, symbol, land = "IN", branche = branche, kgv = kgv, kbv = kbv, eigenkapitalRendite = 11.0, marge = 26.0, gewinn = 5.0, gewinnErwartet = 6.0,
    )

    @Test fun bankRowNamesPriceToBookRatio() {
        // six banks of the same industry with mean 1.86: the P/B of the target bank lies exactly on the mean and is not a strong reason
        val feld = (1..5).map { bank("B$it", 15.0, 1.86) }
        val ziel = Aktienfinder.Daten(
            "HDB", "HDFC", land = "IN", branche = "Banks - Regional", kgv = 6.0, kbv = 1.86, eigenkapitalRendite = 30.0, marge = 40.0,
            gewinn = 5.0, gewinnErwartet = 9.0, kgvErwartet = 5.0,
        )
        val e = Aktienfinder.assess(feld + ziel).first { it.symbol == "HDB" }
        val kbv = e.gruende.firstOrNull { it.kennzahl == Aktienfinder.Kennzahl.KBV }
        assertTrue("KBV fehlt unter den Gruenden: " + e.gruende.map { it.kennzahl }, kbv != null)
        assertEquals(1.86, kbv!!.wert, 1e-9)
        assertTrue(e.gruende.size <= 3)
    }

    @Test fun nonBankGetsNoForcedPriceToBook() {
        val feld = (1..5).map { bank("S$it", 15.0, 1.86, "Software - Application") }
        val ziel = Aktienfinder.Daten(
            "SW", "Software", branche = "Software - Application", kgv = 6.0, kbv = 1.86, eigenkapitalRendite = 30.0, marge = 40.0,
            gewinn = 5.0, gewinnErwartet = 9.0, kgvErwartet = 5.0,
        )
        val e = Aktienfinder.assess(feld + ziel).first { it.symbol == "SW" }
        assertFalse(e.gruende.any { it.kennzahl == Aktienfinder.Kennzahl.KBV })
        assertTrue(Runde14z.shouldAlwaysShowPb("Banks - Regional", false))
        assertTrue(Runde14z.shouldAlwaysShowPb("Insurance - Life", false))
        assertFalse(Runde14z.shouldAlwaysShowPb("Banks - Regional", true))
        assertFalse(Runde14z.shouldAlwaysShowPb("Software - Application", false))
    }
}
