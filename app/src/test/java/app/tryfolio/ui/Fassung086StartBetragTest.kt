package app.tryfolio.ui

import app.tryfolio.data.Lang
import app.tryfolio.engine.Verlaufsdarstellung
import app.tryfolio.i18n.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/*
 * "Aus 1.000 € wären …" (from 1,000 € would be …) in the trends: the starting amount is a round amount in every display currency (1.000, for yen 100.000),
 * never 1.000 euros converted (no "1.088 $"). The final amount follows the ratio of the series.
 */
class Fassung086StartBetragTest {

    @After
    fun navigateBack() {
        Fmt.basis = "EUR"; Fmt.basisJeEuro = 0.0; Fmt.usdJeEuro = 0.0; Fmt.stufe = 0; Fmt.kurse = emptyMap()
        I18n.lang = Lang.DE
    }

    private fun zeile(): Pair<String, String> {
        val start = Verlaufsdarstellung.startAmount(Fmt.anzeigeJeEuro)
        val faktor = start / 1000.0
        // The currency symbol comes after a non-breaking space
        return Fmt.rounded(start, 0).replace(' ', ' ') to Fmt.rounded(1091.0 * faktor, 0).replace(' ', ' ')
    }

    @Test
    fun parseEuroAmount() {
        I18n.lang = Lang.DE
        assertEquals("1.000 €" to "1.091 €", zeile())
    }

    @Test
    fun dollar() {
        I18n.lang = Lang.DE
        Fmt.basis = "USD"; Fmt.usdJeEuro = 1.0875; Fmt.basisJeEuro = 1.0875
        assertEquals("1.000 $" to "1.091 $", zeile())
    }

    @Test
    fun yen() {
        I18n.lang = Lang.DE
        Fmt.basis = "JPY"; Fmt.basisJeEuro = 165.0
        val (start, ende) = zeile()
        assertTrue(start, start.startsWith("100.000"))
        assertTrue(ende, ende.startsWith("109.100"))
    }

    @Test
    fun staysAtThousandWithoutRate() {
        assertEquals(1000.0, Verlaufsdarstellung.startAmount(0.0), 0.0)
        assertEquals(1000.0, Verlaufsdarstellung.startAmount(Double.NaN), 0.0)
        assertEquals(1000.0, Verlaufsdarstellung.startAmount(1.0875), 0.0)
        assertEquals(100_000.0, Verlaufsdarstellung.startAmount(165.0), 0.0)
    }
}
