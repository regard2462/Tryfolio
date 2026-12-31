package app.tryfolio.engine

import app.tryfolio.engine.FinderRueckblickMessung.Stichtag
import app.tryfolio.i18n.FinderZufallTexte
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.pow

// Version 0.78: random portfolios as a comparison in the stock finder review.
class Fassung078ZufallsdepotsRueckblickTest {

    // 24 months, 50 securities: security i returns 0.1 % * i every month (0 to 4.9 %)
    private val monate = List(24) { List(50) { 0.001 * it } }

    @Test
    fun fixedSeedSameResult() {
        val a = Zufallsdepots.annualReturns(monate, 20, 200)
        val b = Zufallsdepots.annualReturns(monate, 20, 200)
        assertArrayEquals(a, b, 0.0)
        assertEquals(200, a.size)
        val c = Zufallsdepots.annualReturns(monate, 20, 200, startwert = 79L)
        assertFalse(a.contentEquals(c))
        // The input stays unchanged
        assertEquals(0.049, monate[0][49], 1e-12)
    }

    @Test
    fun randomPortfolioBounds() {
        val r = Zufallsdepots.annualReturns(monate, 20, 500)
        // Every monthly return lies between the average of the 20 worst (0.95 %) and of the 20 best (3.95 %)
        val unten = 1.0095.pow(12) - 1
        val oben = 1.0395.pow(12) - 1
        assertTrue(r.all { it > unten && it < oben })
        // The average is at the average of the universe (2.45 % a month)
        assertEquals(1.0245.pow(12) - 1, r.average(), 0.01)
        // Portfolio as large as the universe: always exactly the universe
        val alle = Zufallsdepots.annualReturns(monate, 50, 10)
        assertTrue(alle.all { kotlin.math.abs(it - (1.0245.pow(12) - 1)) < 1e-9 })
        // Larger than the universe: takes all securities
        assertEquals(alle[0], Zufallsdepots.annualReturns(monate, 80, 1)[0], 1e-12)
        assertEquals(0, Zufallsdepots.annualReturns(emptyList(), 20).size)
        assertEquals(0, Zufallsdepots.annualReturns(listOf(emptyList()), 20).size)
    }

    @Test
    fun distributionAgainstSelection() {
        // Selection: the 20 best securities every month, better than any random portfolio
        val beste = List(24) { 0.0395 }
        val v = Zufallsdepots.distributionOf(monate, beste, 20)!!
        assertEquals(Zufallsdepots.ANZAHL, v.anzahl)
        assertEquals(20, v.groesse)
        assertEquals(24, v.monate)
        assertEquals(1.0, v.besserAls, 0.0)
        assertEquals(1.0395.pow(12) - 1, v.auswahl, 1e-12)
        assertEquals(Zufallsdepots.STUFEN + 1, v.quantile.size)
        assertEquals(v.quantile.sorted(), v.quantile)
        assertTrue(v.quantile.first() < v.median && v.median < v.quantile.last())
        assertEquals(v.quantile[1], v.quantileOfSorted(0.05), 0.0)
        assertEquals(v.quantile[19], v.quantileOfSorted(0.95), 0.0)
        // Selection of the size of the universe: about half of the random portfolios are below it
        val mitte = Zufallsdepots.distributionOf(monate, List(24) { 0.0245 }, 20)!!
        assertEquals(0.5, mitte.besserAls, 0.08)
        // The worst 20: better than none
        assertEquals(0.0, Zufallsdepots.distributionOf(monate, List(24) { 0.0095 }, 20)!!.besserAls, 0.0)
        // Below twelve months and with unequal length no distribution
        assertNull(Zufallsdepots.distributionOf(monate.take(11), beste.take(11), 20))
        assertNull(Zufallsdepots.distributionOf(monate, beste.take(23), 20))
    }

    @Test
    fun inTheReviewSummary() {
        // 14 reference dates with 60 securities: the points in the trend rise with the later return, the top 20 are the best
        val horizonte = listOf(1, 3, 6, 12)
        val st = (0 until 14).map { m ->
            val tag = LocalDate.of(2020, 1, 31).plusMonths(m.toLong()).toEpochDay()
            val werte = (0 until 60).map { i ->
                FinderRueckblickMessung.Wert("S$i", mapOf(Aktienfinder.Bereich.TREND to i.toDouble()), horizonte.associateWith { 0.0005 * i })
            }
            Stichtag(tag, werte, horizonte.associateWith { 0.01 }, horizonte.associateWith { 0.01 }, 60)
        }
        val g = mapOf(Aktienfinder.Bereich.TREND to 1.0)
        val z = FinderRueckblickMessung.randomValue(st, g)
        assertNotNull(z)
        assertEquals(14, z!!.monate)
        assertEquals(FinderRueckblickMessung.TOP, z.groesse)
        assertEquals(1.0, z.besserAls, 0.0)
        val d = FinderRueckblickMessung.summarize(st, g, "2026-11-12", false, universum = "ndx100")
        assertEquals(z, d.zufall)
        assertEquals("ndx100", d.universum)
        // Selection before costs as in monthly rebalancing
        assertEquals(d.strategie!!.top20, d.zufall!!.auswahl, 1e-12)
        // msci/spx per year are no longer written to the file (computed at runtime)
        assertEquals(
            d.copy(jahre = d.jahre.map { it.copy(msci = 0.0, spx = 0.0) }),
            FinderRueckblickMessung.readFrom(FinderRueckblickMessung.writeOut(d)),
        )
        // Older file without random portfolios
        val alt = FinderRueckblickMessung.readFrom("""{"stand":"2026-11-12","stichtage":166}""")!!
        assertNull(alt.zufall)
        assertEquals("", alt.universum)
        // Too few reporting dates
        assertNull(FinderRueckblickMessung.randomValue(st.take(5), g))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(FinderZufallTexte.keyOf(true), FinderZufallTexte.keyOf(false))
        for (k in FinderZufallTexte.keyOf(true)) for (d in listOf(true, false)) {
            val text = FinderZufallTexte.text(d, k, listOf("1", "2", "3", "4", "5"))
            assertTrue(k, text.isNotBlank())
            assertFalse(k, text.contains("{"))
            listOf("—", "–", "…").forEach { assertFalse("$k: $it", text.contains(it)) }
        }
    }
}
