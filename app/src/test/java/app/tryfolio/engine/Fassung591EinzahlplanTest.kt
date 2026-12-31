package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

// Version 5.91: monthly virtual deposit (change of month, catching up missed months, pause).
class Fassung591EinzahlplanTest {

    private fun ms(j: Int, m: Int, t: Int, h: Int = 12): Long = LocalDate.of(j, m, t).atTime(h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun accountOf(betrag: Double, tag: Int, angelegt: Long) = Account(einzahlplan = Einzahlplaene.createNew(betrag, tag, angelegt))

    private fun depositPlan(a: Account) = a.transactions.filter { it.type == TxType.DEPOSIT && it.via == "PLAN" }

    @Test fun firstDate() {
        // Created before the day: still in this month
        var a = accountOf(200.0, 15, ms(2026, 10, 5))
        a = Einzahlplaene.executePlan(a, ms(2026, 10, 14))
        assertTrue(depositPlan(a).isEmpty())
        a = Einzahlplaene.executePlan(a, ms(2026, 10, 15, 0))
        assertEquals(1, depositPlan(a).size)
        assertEquals(200.0, a.cash, 1e-9)
        assertEquals(200.0, a.deposited, 1e-9)
        assertEquals("DEPOSIT", depositPlan(a)[0].tag)
        // Not again on the same day and in the same month
        a = Einzahlplaene.executePlan(a, ms(2026, 10, 15, 18))
        a = Einzahlplaene.executePlan(a, ms(2026, 10, 31))
        assertEquals(1, depositPlan(a).size)
        // Created on the day itself or after: only next month
        var b = accountOf(50.0, 15, ms(2026, 10, 15))
        b = Einzahlplaene.executePlan(b, ms(2026, 10, 20))
        assertTrue(depositPlan(b).isEmpty())
        assertEquals(ms(2026, 11, 15, 0), Einzahlplaene.nextAfter(b.einzahlplan!!, ms(2026, 10, 20)))
    }

    @Test fun turnOfMonthCard() {
        var a = accountOf(100.0, 1, ms(2026, 11, 20))
        a = Einzahlplaene.executePlan(a, ms(2026, 11, 30))
        assertTrue(depositPlan(a).isEmpty())
        // Turn of the year
        a = Einzahlplaene.executePlan(a, ms(2026, 12, 1, 0))
        a = Einzahlplaene.executePlan(a, ms(2027, 1, 1, 0))
        assertEquals(2, depositPlan(a).size)
        assertEquals(2027 * 12 + 1, a.einzahlplan!!.letzterMonat)
        assertEquals(2, a.einzahlplan!!.ausfuehrungen)
        assertEquals(200.0, a.einzahlplan!!.summe, 1e-9)
    }

    @Test fun shortMonths() {
        // Day 31: in February on the 28th.
        var a = accountOf(10.0, 31, ms(2027, 1, 31, 18))
        a = Einzahlplaene.executePlan(a, ms(2027, 2, 27))
        assertTrue(depositPlan(a).isEmpty())
        a = Einzahlplaene.executePlan(a, ms(2027, 2, 28))
        assertEquals(1, depositPlan(a).size)
    }

    @Test fun missedMonthsCaughtUpOnce() {
        var a = accountOf(100.0, 10, ms(2026, 6, 1))
        // App not opened for a long time: June, July, August and September once each
        a = Einzahlplaene.executePlan(a, ms(2026, 9, 12))
        assertEquals(4, depositPlan(a).size)
        assertEquals(400.0, a.cash, 1e-9)
        // Further ticks book nothing twice
        repeat(5) { a = Einzahlplaene.executePlan(a, ms(2026, 9, 20)) }
        assertEquals(4, depositPlan(a).size)
        // Before the day in October nothing yet, afterwards exactly one
        a = Einzahlplaene.executePlan(a, ms(2026, 10, 9))
        assertEquals(4, depositPlan(a).size)
        a = Einzahlplaene.executePlan(a, ms(2026, 10, 10))
        assertEquals(5, depositPlan(a).size)
        // Very long pause: at most MAX_NACHHOLEN months
        var b = accountOf(1.0, 1, ms(2020, 1, 15))
        b = Einzahlplaene.executePlan(b, ms(2026, 1, 15))
        assertEquals(Einzahlplaene.MAX_NACHHOLEN, depositPlan(b).size)
    }

    @Test fun pause() {
        var a = accountOf(100.0, 5, ms(2026, 6, 1))
        a = Einzahlplaene.executePlan(a, ms(2026, 6, 5))
        assertEquals(1, depositPlan(a).size)
        a = a.copy(einzahlplan = a.einzahlplan!!.copy(pausiert = true))
        a = Einzahlplaene.executePlan(a, ms(2026, 9, 6))
        assertEquals(1, depositPlan(a).size)
        // Resume on 6 September: paused months are dropped, next booking in October
        a = a.copy(einzahlplan = Einzahlplaene.resumePlan(a.einzahlplan!!, ms(2026, 9, 6)))
        a = Einzahlplaene.executePlan(a, ms(2026, 9, 7))
        assertEquals(1, depositPlan(a).size)
        a = Einzahlplaene.executePlan(a, ms(2026, 10, 5))
        assertEquals(2, depositPlan(a).size)
        assertEquals(0L, Einzahlplaene.nextAfter(a.einzahlplan!!.copy(pausiert = true), ms(2026, 10, 5)))
        // Without a plan the account stays as it is
        val leer = Account()
        assertNull(leer.einzahlplan)
        assertTrue(Einzahlplaene.executePlan(leer, ms(2026, 10, 5)) === leer)
    }
}
