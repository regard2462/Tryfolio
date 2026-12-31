package app.tryfolio.engine

import app.tryfolio.ui.Geldanzeige
import org.junit.Assert.assertEquals
import org.junit.Test

// B9 finding 2: the analysts' price target (card opportunities and risks) stood in euros after startup, the page in dollars. The price target
// kept the currency of the first build (settings and exchange rates load only afterwards) and computed only with the rates of the
// exchange rate table. Now it follows the currency of the page and computes with the display rate until the table arrives.
class Fassung084KurszielWaehrungTest {
    private val folge = listOf("USD", "EUR", Waehrungsfolge.ORIGINAL)
    private val ersatz: (String) -> Double? = { w -> if (w == "USD") 1.0976 else null }

    @Test
    fun fallbackRateUsedWithoutTable() {
        val euro = Geldanzeige(emptyMap(), "EUR", {}, folge, ersatz)
        val (v, w) = euro.convertAmount(347.76, "USD")
        assertEquals("EUR", w)
        assertEquals(316.84, v, 0.01)
        val dollar = Geldanzeige(emptyMap(), "USD", {}, folge, ersatz)
        assertEquals(347.76 to "USD", dollar.convertAmount(347.76, "USD"))
    }

    @Test
    fun amountStaysInItsCurrencyWithoutFallback() {
        val euro = Geldanzeige(emptyMap(), "EUR", {}, folge)
        assertEquals(347.76 to "USD", euro.convertAmount(347.76, "USD"))
    }

    @Test
    fun tableTakesPrecedenceOverFallback() {
        val euro = Geldanzeige(mapOf("USD" to 1.10), "EUR", {}, folge, ersatz)
        assertEquals(100.0, euro.convertAmount(110.0, "USD").first, 1e-9)
    }

    @Test
    fun originalChoiceStaysInAmountCurrency() {
        val g = Geldanzeige(emptyMap(), Waehrungsfolge.ORIGINAL, {}, folge, ersatz)
        assertEquals(347.76 to "USD", g.convertAmount(347.76, "USD"))
    }
}
