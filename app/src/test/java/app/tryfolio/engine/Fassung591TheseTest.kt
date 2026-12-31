package app.tryfolio.engine

import app.tryfolio.data.DepotRegeln
import app.tryfolio.data.These
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// Version 5.91: investment thesis (review dates) and own portfolio rules (warnings on purchase, portfolio check).
class Fassung591TheseTest {

    private fun ms(j: Int, m: Int, t: Int): Long = LocalDate.of(j, m, t).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun suggestionInThreeMonths() {
        val v = Anlagethese.suggestionFor(ms(2026, 10, 26))
        assertEquals(ms(2027, 1, 26), v)
        // End of month: 30 November instead of 31.
        assertEquals(ms(2026, 11, 30), Anlagethese.suggestionFor(ms(2026, 8, 31)))
    }

    @Test fun dueDates() {
        val jetzt = ms(2026, 10, 26)
        val thesen = mapOf(
            "AAA" to These(pruefAm = ms(2026, 10, 1)),
            "BBB" to These(pruefAm = ms(2026, 12, 1)),
            "CCC" to These(pruefAm = ms(2026, 10, 20), gemeldetAm = ms(2026, 10, 21)),
            "DDD" to These(pruefAm = ms(2026, 9, 1)),
            "EEE" to These(pruefAm = 0L),
        )
        // DDD is sold, BBB not yet due, CCC already reported, EEE without date
        assertEquals(listOf("AAA"), Anlagethese.dueOnes(thesen, setOf("AAA", "BBB", "CCC", "EEE"), jetzt))
        assertTrue(Anlagethese.openOnes(thesen.getValue("CCC"), jetzt))
        // Confirm: new date in three months, reminder free again
        val neu = Anlagethese.confirmNow(thesen.getValue("CCC"), jetzt)
        assertEquals(ms(2027, 1, 26), neu.pruefAm)
        assertEquals(0L, neu.gemeldetAm)
        assertTrue(Anlagethese.dueOnes(mapOf("CCC" to neu), setOf("CCC"), jetzt).isEmpty())
        assertEquals(listOf("CCC"), Anlagethese.dueOnes(mapOf("CCC" to neu), setOf("CCC"), ms(2027, 1, 27)))
    }

    @Test fun buyWarnings() {
        val r = DepotRegeln(maxPosition = 20.0, keineHebel = true, minBargeld = 10.0)
        // Portfolio 10,000 EUR, of which 2,000 balance, position so far 1,000
        val ok = Anlagethese.checkPurchase(r, 0.0, 10_000.0, 2_000.0, 1_000.0, 500.0, hebel = false)
        assertTrue(ok.isEmpty())
        val zuViel = Anlagethese.checkPurchase(r, 0.0, 10_000.0, 2_000.0, 1_000.0, 1_500.0, hebel = false)
        // Position 2,500 of 9,999 = 25 %, balance 499 = 5 %
        assertEquals(listOf(Anlagethese.Verstoss.POSITION, Anlagethese.Verstoss.BARGELD), zuViel.map { it.verstoss })
        assertEquals(25.0, zuViel[0].ist, 0.01)
        assertEquals(4.99, zuViel[1].ist, 0.01)
        val hebel = Anlagethese.checkPurchase(r, 0.0, 10_000.0, 2_000.0, 0.0, 100.0, hebel = true)
        assertEquals(listOf(Anlagethese.Verstoss.HEBEL), hebel.map { it.verstoss })
        // Limit from the thesis
        val these = Anlagethese.checkPurchase(DepotRegeln(), 10.0, 10_000.0, 2_000.0, 500.0, 600.0, hebel = false)
        assertEquals(listOf(Anlagethese.Verstoss.THESE), these.map { it.verstoss })
        // Without rules no warning
        assertTrue(Anlagethese.checkPurchase(DepotRegeln(), 0.0, 10_000.0, 2_000.0, 1_000.0, 1_999.0, hebel = true).isEmpty())
        assertTrue(!DepotRegeln().aktiv)
    }

    @Test fun checkPortfolio() {
        val r = DepotRegeln(maxPosition = 30.0, keineHebel = true, minBargeld = 5.0)
        val posten = listOf(
            Anlagethese.Posten("Gross", 4_000.0, false),
            Anlagethese.Posten("Klein", 1_500.0, false),
            Anlagethese.Posten("Turbo", 500.0, true),
        )
        val b = Anlagethese.checkPortfolio(r, posten, 100.0)
        assertEquals(listOf(Anlagethese.Verstoss.POSITION, Anlagethese.Verstoss.HEBEL, Anlagethese.Verstoss.BARGELD), b.map { it.verstoss })
        assertEquals("Gross", b[0].name)
        assertEquals(4_000.0 / 6_100.0 * 100, b[0].ist, 1e-9)
        assertEquals("Turbo", b[1].name)
        assertTrue(Anlagethese.checkPortfolio(DepotRegeln(), posten, 100.0).isEmpty())
        assertTrue(Anlagethese.checkPortfolio(r, emptyList(), 0.0).isEmpty())
    }
}
