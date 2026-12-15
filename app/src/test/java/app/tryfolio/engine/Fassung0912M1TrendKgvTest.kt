package app.tryfolio.engine

import app.tryfolio.i18n.Runde7eTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Durchschnittliches KGV der Koerbe ohne Fonds (Abnehmen, Wasserstoff): Median der positiven KGV
class Fassung0912M1TrendKgvTest {

    private val korb = Themenkoerbe.Korb("T", listOf("A", "B", "C", "D", "E"))

    @Test
    fun medianNurUeberPositiveWerte() {
        val r = TrendListe.korbKgv(korb, mapOf("A" to 10.0, "B" to 30.0, "C" to -5.0, "D" to 20.0))
        assertEquals(20.0, r!!.first, 1e-9)
        assertEquals(3, r.second)
    }

    @Test
    fun geradeZahlMitteltDieMitte() {
        assertEquals(25.0, TrendListe.korbKgv(korb, mapOf("A" to 10.0, "B" to 20.0, "C" to 30.0, "D" to 40.0))!!.first, 1e-9)
    }

    @Test
    fun ohnePositivenWertKeinKgv() {
        assertNull(TrendListe.korbKgv(korb, mapOf("A" to -1.0, "B" to 0.0, "C" to Double.NaN)))
        assertNull(TrendListe.korbKgv(korb, emptyMap()))
    }

    @Test
    fun koerbeOhneFondsSindAbnehmenUndWasserstoff() {
        val ids = TrendListe.KORB_OHNE_FONDS.map { it.schluessel }
        assertTrue(ids.toString(), "ABNEHMEN" in ids && "WASSERSTOFF" in ids)
        assertTrue("KI hat einen ETF", "KI" !in ids)
    }

    @Test
    fun textBeiderSprachen() {
        assertNotNull(Runde7eTexte.text(true, "tl.kgvschnitt").takeIf { it.isNotBlank() })
        assertNotNull(Runde7eTexte.text(false, "tl.kgvschnitt").takeIf { it.isNotBlank() })
        assertEquals(Runde7eTexte.schluessel(true), Runde7eTexte.schluessel(false))
    }
}
