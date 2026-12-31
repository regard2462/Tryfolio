package app.tryfolio.engine

import app.tryfolio.i18n.Runde7eTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Average P/E of the baskets without funds (weight loss, hydrogen): median of the positive P/E
class Fassung0912M1TrendKgvTest {

    private val korb = Themenkoerbe.Korb("T", listOf("A", "B", "C", "D", "E"))

    @Test
    fun medianOnlyOverPositiveValues() {
        val r = TrendListe.basketPe(korb, mapOf("A" to 10.0, "B" to 30.0, "C" to -5.0, "D" to 20.0))
        assertEquals(20.0, r!!.first, 1e-9)
        assertEquals(3, r.second)
    }

    @Test
    fun evenCountAveragesTheMiddle() {
        assertEquals(25.0, TrendListe.basketPe(korb, mapOf("A" to 10.0, "B" to 20.0, "C" to 30.0, "D" to 40.0))!!.first, 1e-9)
    }

    @Test
    fun noPeWithoutPositiveValue() {
        assertNull(TrendListe.basketPe(korb, mapOf("A" to -1.0, "B" to 0.0, "C" to Double.NaN)))
        assertNull(TrendListe.basketPe(korb, emptyMap()))
    }

    @Test
    fun basketsWithoutFundAreWeightLossAndHydrogen() {
        val ids = TrendListe.KORB_OHNE_FONDS.map { it.schluessel }
        assertTrue(ids.toString(), "ABNEHMEN" in ids && "WASSERSTOFF" in ids)
        assertTrue("KI hat einen ETF", "KI" !in ids)
    }

    @Test
    fun textInBothLanguages() {
        assertNotNull(Runde7eTexte.text(true, "tl.kgvschnitt").takeIf { it.isNotBlank() })
        assertNotNull(Runde7eTexte.text(false, "tl.kgvschnitt").takeIf { it.isNotBlank() })
        assertEquals(Runde7eTexte.keyOf(true), Runde7eTexte.keyOf(false))
    }
}
