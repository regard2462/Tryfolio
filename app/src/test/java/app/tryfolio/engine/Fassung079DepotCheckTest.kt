package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Test

// Portfolio check (0.79): affected positions come individually, the sentence on the rule no longer contains a name.
class Fassung079DepotCheckTest {
    private fun valueFor(name: String, w: Double, art: DepotCheck.Art, verlust: Double = 0.0, ter: Double? = null, vorher: Double? = null) =
        DepotCheck.Wert(name, w, art, "EUR", null, verlust, ter, vorher)

    @Test
    fun deepLossesNameEveryAffectedPosition() {
        val b = DepotCheck.verify(
            listOf(valueFor("A, Inc.", 100.0, DepotCheck.Art.AKTIE, -60.0), valueFor("B", 100.0, DepotCheck.Art.AKTIE, -80.0), valueFor("C", 100.0, DepotCheck.Art.AKTIE, 5.0)),
            0.0, 0.0, 0.0, 0, 0,
        ).first { it.regel == DepotCheck.Regel.VERLUSTE }
        assertEquals(listOf("B", "A, Inc."), b.namenListe)
        assertEquals(2, b.anzahl)
    }

    @Test
    fun fundsThatGotPricierAreListedSeparately() {
        val b = DepotCheck.verify(
            listOf(valueFor("Fonds eins", 100.0, DepotCheck.Art.ETF, ter = 0.3, vorher = 0.2), valueFor("Fonds zwei", 100.0, DepotCheck.Art.ETF, ter = 0.2, vorher = 0.2)),
            0.0, 0.0, 0.0, 0, 0,
        ).first { it.regel == DepotCheck.Regel.TER_GESTIEGEN }
        assertEquals(listOf("Fonds eins"), b.namenListe)
    }
}
