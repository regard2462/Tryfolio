package app.tryfolio.engine

import app.tryfolio.engine.CopyUebersicht.Geschaeft
import app.tryfolio.i18n.GeschaeftTexte
import app.tryfolio.market.SecInsider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Purchase and sale of a person today (0.79): price since the trade from the person's point of view, remainder in the holding, gain only with
// a documented cost basis.
class Fassung079GeschaeftsBilanzTest {

    private val T = CopyUebersicht.TAG
    private val jetzt = 1_000 * T
    private val kurse = KongressAuswertung.Kurse.aus(mapOf(900L to 10.0, 950L to 20.0, 1000L to 15.0))
    private fun priceQuoteOf(s: String, t: Long): Double? = if (s == "X") kurse.am(t) else null
    private fun heute(s: String): Double? = if (s == "X") kurse.letzter else null
    private val ohneSplit: (String, Long, Long) -> Double = { _, _, _ -> 1.0 }

    private fun v(tage: Int, betrag: Double, preis: Double?, vor: Double?, nach: Double?, einstand: Double? = null) =
        Geschaeft("a", "A", "X", false, jetzt - tage * T, betrag, preis, vor = vor, nach = nach, einstand = einstand)

    @Test
    fun colorFollowsThePersonsView() {
        // Price fallen after a sale: good for the person; risen after a purchase: good
        assertEquals(0.23, GeschaeftsBilanz.distanceInView(-0.23, true), 1e-12)
        assertEquals(-0.1, GeschaeftsBilanz.distanceInView(0.1, true), 1e-12)
        assertEquals(0.1, GeschaeftsBilanz.distanceInView(0.1, false), 1e-12)
        assertEquals(-0.05, GeschaeftsBilanz.distanceInView(-0.05, false), 1e-12)
    }

    @Test
    fun remainderAndPurchaseValueToday() {
        assertEquals(1_500.0, GeschaeftsBilanz.remainingValue(100.0, 15.0)!!, 1e-9)
        assertNull(GeschaeftsBilanz.remainingValue(0.0, 15.0))
        assertNull(GeschaeftsBilanz.remainingValue(100.0, null))
        assertNull(GeschaeftsBilanz.remainingValue(null, 15.0))
        assertEquals(880.0, GeschaeftsBilanz.purchaseValueToday(1_000.0, -0.12), 1e-9)
    }

    @Test
    fun profitOnlyWithCostBasis() {
        // Proceeds 1,100 at price 22 (50 shares), cost basis 10: gain 600, 120 % above cost basis
        val g = GeschaeftsBilanz.profitOf(1_100.0, 22.0, 10.0)!!
        assertEquals(600.0, g.betrag, 1e-9)
        assertEquals(1.2, g.prozent, 1e-9)
        // Loss with a cost basis above the sale price
        assertEquals(-250.0, GeschaeftsBilanz.profitOf(1_000.0, 20.0, 25.0)!!.betrag, 1e-9)
        assertNull(GeschaeftsBilanz.profitOf(1_000.0, 20.0, 0.0))
        // completely sold purchase: purchase amount 3,000 at 10, sold at 15
        val k = GeschaeftsBilanz.gainFromPurchase(3_000.0, 10.0, 15.0)!!
        assertEquals(1_500.0, k.betrag, 1e-9)
        assertEquals(0.5, k.prozent, 1e-9)
        assertNull(GeschaeftsBilanz.gainFromPurchase(3_000.0, 10.0, null))
    }

    @Test
    fun saleWithExercisePriceHasProfitAndRemainder() {
        // 50 shares at 22 (proceeds 1,100), option exercised at 10; holding 150 -> 100
        val o = CopyUebersicht.entryPoints(listOf(v(20, 1_100.0, 22.0, 150.0, 100.0, einstand = 10.0)), ::priceQuoteOf, ::heute, ohneSplit).ohneKauf.single()
        assertEquals(100.0, o.restStueck!!, 1e-9)
        assertEquals(15.0, o.aktuell!!, 1e-9)
        val g = o.gewinn!!
        assertEquals(600.0, g.betrag, 1e-9)
        assertEquals(1.2, g.prozent, 1e-9)
    }

    @Test
    fun withoutProofNoProfitAndNoRemainder() {
        // Sale without an exercise price: no gain, the remainder is shown anyway
        val a = CopyUebersicht.entryPoints(listOf(v(20, 1_100.0, 22.0, 150.0, 100.0)), ::priceQuoteOf, ::heute, ohneSplit).ohneKauf.single()
        assertNull(a.gewinn)
        assertEquals(100.0, a.restStueck!!, 1e-9)
        // One of two sales without evidence: no gain
        val b = CopyUebersicht.entryPoints(
            listOf(v(60, 550.0, 11.0, 200.0, 150.0, einstand = 5.0), v(20, 1_100.0, 22.0, 150.0, 100.0)), ::priceQuoteOf, ::heute, ohneSplit,
        ).ohneKauf.single()
        assertNull(b.gewinn)
        // Holding missing at the last sale: no remainder (the older holding would be wrong)
        val c = CopyUebersicht.entryPoints(
            listOf(v(60, 550.0, 11.0, 200.0, 150.0), v(20, 1_100.0, 22.0, null, null)), ::priceQuoteOf, ::heute, ohneSplit,
        ).ohneKauf.single()
        assertNull(c.restStueck)
        assertNull(c.reduziert)
        // Today's price is shown even without a sale price (value the remainder)
        val d = CopyUebersicht.entryPoints(listOf(v(20, 1_100.0, null, 150.0, 100.0)), ::priceQuoteOf, ::heute, ohneSplit).ohneKauf.single()
        assertNull(d.verkaufskurs)
        assertNull(d.abstand)
        assertEquals(15.0, d.aktuell!!, 1e-9)
    }

    @Test
    fun exercisePriceComesFromTheFilings() {
        val s = SecInsider.Geschaeft(
            a = "1", k = "X", e = "X", p = "Muster A", kauf = false, d = "1970-01-01", n = 50.0, preis = 22.0, wert = 1_100.0, nach = 100.0, ap = 10.0,
        )
        val trades = CopyUebersicht.fromInsiders(listOf(s)).first
        assertEquals(10.0, trades.single().einstand!!, 1e-9)
        assertNull(CopyUebersicht.fromInsiders(listOf(s.copy(ap = null))).first.single().einstand)
    }

    @Test
    fun textsFitInBothLanguages() {
        assertEquals(GeschaeftTexte.keyOf(true), GeschaeftTexte.keyOf(false))
        for (k in GeschaeftTexte.keyOf(true)) {
            assertTrue(k, GeschaeftTexte.text(true, k).isNotBlank())
            assertTrue(k, GeschaeftTexte.text(false, k).isNotBlank())
        }
        assertEquals("seit Verkauf", GeschaeftTexte.text(true, "seit.verkauf"))
        assertEquals("since sale", GeschaeftTexte.text(false, "seit.verkauf"))
        assertEquals("Rest 15,99 Mio. Stück", GeschaeftTexte.text(true, "rest", listOf("15,99 Mio. Stück")))
        assertNotNull(GeschaeftTexte.text(true, "gewinnBeleg"))
    }
}
