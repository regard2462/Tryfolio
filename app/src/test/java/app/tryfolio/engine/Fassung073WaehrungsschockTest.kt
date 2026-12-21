package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Currency shock: only the conversion, ETFs resolved by the currency of their countries.
class Fassung073WaehrungsschockTest {

    // World ETF in euros: 60 % USA, 10 % Japan, 30 % Germany
    private val welt = mapOf("US" to 0.6, "JP" to 0.1, "DE" to 0.3)
    private val etf: (String) -> Map<String, Double>? = { s -> if (s == "WELT") welt else null }

    private fun closeTo(soll: Double, ist: Double) = assertEquals(soll, ist, 1e-12)

    @Test
    fun codeMapsMinorCurrenciesBack() {
        assertEquals("GBP", Waehrungsschock.code("GBp"))
        assertEquals("GBP", Waehrungsschock.code("GBX"))
        assertEquals("USD", Waehrungsschock.code("USd"))
        assertEquals("ILS", Waehrungsschock.code("ILA"))
        assertEquals("ZAR", Waehrungsschock.code("ZAc"))
        assertEquals("EUR", Waehrungsschock.code("EUR"))
    }

    @Test
    fun distributionOfSingleStockAndFund() {
        assertEquals(mapOf("USD" to 1.0), Waehrungsschock.distributionOf("AAPL", "USD", etf))
        assertEquals(mapOf("GBP" to 1.0), Waehrungsschock.distributionOf("SHEL.L", "GBp", etf))
        val v = Waehrungsschock.distributionOf("WELT", "EUR", etf)
        closeTo(0.6, v.getValue("USD")); closeTo(0.1, v.getValue("JPY")); closeTo(0.3, v.getValue("EUR"))
        assertEquals(3, v.size)
    }

    @Test
    fun distributionKeepsUnknownCountriesInTradingCurrency() {
        // 50 % USA, 50 % without known currency: the rest stays in euros
        val v = Waehrungsschock.distributionOf("TEIL", "EUR") { mapOf("US" to 0.5, "ZZ" to 0.5) }
        closeTo(0.5, v.getValue("USD")); closeTo(0.5, v.getValue("EUR"))
        // Country shares above 100 % are brought to 100 %
        val ueber = Waehrungsschock.distributionOf("UEBER", "EUR") { mapOf("US" to 0.75, "JP" to 0.75) }
        closeTo(0.5, ueber.getValue("USD")); closeTo(0.5, ueber.getValue("JPY"))
    }

    @Test
    fun foreignShareIsAgainstHomeCurrency() {
        val v = Waehrungsschock.distributionOf("WELT", "EUR", etf)
        closeTo(0.7, Waehrungsschock.foreignShare(v, "EUR"))
        closeTo(0.4, Waehrungsschock.foreignShare(v, "USD"))
        closeTo(0.0, Waehrungsschock.foreignShare(mapOf("GBP" to 1.0), "GBp"))
        closeTo(0.0, Waehrungsschock.foreignShare(emptyMap(), "EUR"))
    }

    @Test
    fun conversionRisesAndFalls() {
        closeTo(-1.0 / 11.0, Waehrungsschock.conversionFactor(0.10))
        closeTo(1.0 / 0.9 - 1.0, Waehrungsschock.conversionFactor(-0.10))
        closeTo(0.0, Waehrungsschock.conversionFactor(0.0))
        // the shock stays short of zero: -200 % counts like -95 %
        closeTo(19.0, Waehrungsschock.conversionFactor(-2.0))
    }

    private val werte = listOf(1000.0, 1000.0, 2000.0)
    private val verteilungen = listOf(
        mapOf("EUR" to 1.0),
        mapOf("USD" to 1.0),
        Waehrungsschock.distributionOf("WELT", "EUR", etf),
    )

    @Test
    fun euroRisesTenPercentWithMixedCurrencies() {
        val e = Waehrungsschock.calculateIt(werte, verteilungen, "EUR", 0.10)
        // Euro stock stays, dollar stock -1/11, the fund 70 % in foreign currency: -0.7/11
        closeTo(0.0, e.bewegung[0])
        closeTo(-1.0 / 11.0, e.bewegung[1])
        closeTo(-0.7 / 11.0, e.bewegung[2])
        // Foreign currency: (0 + 1000 + 1400) / 4000
        closeTo(0.6, e.fremdanteil)
        // Portfolio: 1000 * 0 + 1000 * (-1/11) + 2000 * (-0.7/11) = -2400/11 of 4000
        val depot = werte.indices.sumOf { werte[it] * e.bewegung[it] } / werte.sum()
        closeTo(-0.6 / 11.0, depot)
        closeTo(-2400.0 / 11.0 / 4000.0, depot)
    }

    @Test
    fun euroFallsTenPercent() {
        val e = Waehrungsschock.calculateIt(werte, verteilungen, "EUR", -0.10)
        closeTo(0.0, e.bewegung[0])
        closeTo(1.0 / 0.9 - 1.0, e.bewegung[1])
        closeTo(0.7 * (1.0 / 0.9 - 1.0), e.bewegung[2])
        closeTo(0.6, e.fremdanteil)
    }

    @Test
    fun homeCurrencyIsNotFixedToEuro() {
        // Home US dollar: euro stock entirely foreign, dollar stock not, the fund only 40 % (yen and euro)
        val e = Waehrungsschock.calculateIt(werte, verteilungen, "USD", 0.10)
        closeTo(-1.0 / 11.0, e.bewegung[0])
        closeTo(0.0, e.bewegung[1])
        closeTo(-0.4 / 11.0, e.bewegung[2])
        // (1000 + 0 + 800) / 4000
        closeTo(0.45, e.fremdanteil)
    }

    @Test
    fun homeCurrencyOnlyHasNoShock() {
        val e = Waehrungsschock.calculateIt(listOf(500.0, 300.0), listOf(mapOf("EUR" to 1.0), mapOf("EUR" to 1.0)), "EUR", 0.10)
        assertTrue(e.bewegung.all { it == 0.0 })
        closeTo(0.0, e.fremdanteil)
    }

    @Test
    fun emptyPortfolioAndMinorCurrencyAsHome() {
        val leer = Waehrungsschock.calculateIt(emptyList(), emptyList(), "EUR", 0.10)
        assertTrue(leer.bewegung.isEmpty())
        closeTo(0.0, leer.fremdanteil)
        // Pence quotation counts as pounds: home GBP, value in GBp is not a foreign currency
        val e = Waehrungsschock.calculateIt(listOf(100.0), listOf(Waehrungsschock.distributionOf("X.L", "GBp") { null }), "GBP", 0.10)
        closeTo(0.0, e.bewegung[0])
    }
}
