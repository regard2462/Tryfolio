package app.tryfolio.engine

import app.tryfolio.data.DepotRegeln
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.Risikoregeln.Grenze
import app.tryfolio.engine.Risikoregeln.Regel
import app.tryfolio.i18n.RisikoTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

// Risk rules, position size with limits and risk/reward (0.78), all numbers invented.
class Fassung078RisikoTest {

    private val tagMs = 86_400_000L
    private val jetzt = 20_000L * tagMs + 15 * 3_600_000L

    private fun b(type: TxType, ts: Long = jetzt - 3_600_000L, realized: Double = 0.0, via: String = "", tag: String = "") =
        Transaction(id = "t$ts$type$via$tag$realized", ts = ts, type = type, title = "", realized = realized, via = via, tag = tag)

    @Test
    fun rewardToRiskAndHitRate() {
        assertEquals(2.0, Risikoregeln.rewardRiskRatio(100.0, 95.0, 110.0)!!, 1e-9)
        assertEquals(0.5, Risikoregeln.rewardRiskRatio(100.0, 90.0, 105.0)!!, 1e-9)
        // Stop above the price, target below the price or missing values
        assertNull(Risikoregeln.rewardRiskRatio(100.0, 101.0, 110.0))
        assertNull(Risikoregeln.rewardRiskRatio(100.0, 95.0, 99.0))
        assertNull(Risikoregeln.rewardRiskRatio(100.0, 0.0, 110.0))
        assertNull(Risikoregeln.rewardRiskRatio(100.0, 95.0, 0.0))
        assertEquals(1.0 / 3.0, Risikoregeln.breakEvenHitRate(2.0)!!, 1e-12)
        assertEquals(0.5, Risikoregeln.breakEvenHitRate(1.0)!!, 1e-12)
        assertEquals(0.25, Risikoregeln.breakEvenHitRate(3.0)!!, 1e-12)
        assertNull(Risikoregeln.breakEvenHitRate(0.0))
        assertEquals(110.0, Risikoregeln.targetOf(100.0, 95.0, 2.0)!!, 1e-9)
        assertEquals(2.0, Risikoregeln.rewardRiskRatio(100.0, 95.0, Risikoregeln.targetOf(100.0, 95.0, 2.0)!!)!!, 1e-9)
        assertNull(Risikoregeln.targetOf(100.0, 100.0, 2.0))
    }

    @Test
    fun dayStateFromTheBookings() {
        val buchungen = listOf(
            b(TxType.BUY), b(TxType.BUY, via = "ORDER"), b(TxType.BUY, via = "PLAN"), b(TxType.BUY, via = "IMPORT_TR"),
            b(TxType.BUY, tag = "BUY_CLOSE", realized = -10.0), b(TxType.SELL, tag = "SELL_OPEN"),
            b(TxType.SELL, realized = -50.0), b(TxType.SELL, realized = 20.0), b(TxType.KNOCKOUT, realized = -5.0),
            // Yesterday and tomorrow do not count
            b(TxType.SELL, ts = jetzt - tagMs, realized = -500.0), b(TxType.BUY, ts = jetzt - tagMs), b(TxType.BUY, ts = jetzt + tagMs),
        )
        val t = Risikoregeln.todaysTradeStats(buchungen, jetzt, ZoneOffset.UTC)
        // Manual buy, buy by order and the opened writer position
        assertEquals(3, t.geschaefte)
        assertEquals(45.0, t.verlust, 1e-9)
        // A day in profit has no loss
        assertEquals(0.0, Risikoregeln.todaysTradeStats(listOf(b(TxType.SELL, realized = -50.0), b(TxType.SELL, realized = 80.0)), jetzt, ZoneOffset.UTC).verlust, 0.0)
        assertEquals(Risikoregeln.Tag(), Risikoregeln.todaysTradeStats(emptyList(), jetzt, ZoneOffset.UTC))
    }

    @Test
    fun rulesWarnOnlyWhenSet() {
        val ohne = Risikoregeln.Tag()
        // Default: everything off
        assertFalse(DepotRegeln().risikoAktiv)
        assertTrue(Risikoregeln.checkPurchase(DepotRegeln(), 10_000.0, 100.0, 100.0, 50.0, 101.0, Risikoregeln.Tag(5_000.0, 50)).isEmpty())
        // The old portfolio rules alone do not switch the risk rules on
        assertFalse(DepotRegeln(maxPosition = 20.0, keineHebel = true, minBargeld = 10.0).risikoAktiv)

        // Maximum loss per trade: 20 shares times 5 euros are 1 % of 10,000
        val r1 = DepotRegeln(maxVerlustGeschaeft = 1.0)
        assertTrue(r1.risikoAktiv)
        assertTrue(Risikoregeln.checkPurchase(r1, 10_000.0, 100.0, 20.0, 95.0, 0.0, ohne).isEmpty())
        val zuViel = Risikoregeln.checkPurchase(r1, 10_000.0, 100.0, 30.0, 95.0, 0.0, ohne).single()
        assertEquals(Regel.VERLUST_GESCHAEFT, zuViel.regel)
        assertEquals(1.5, zuViel.ist, 1e-9)
        assertEquals(1.0, zuViel.grenze, 0.0)
        // Without a stop the loss cannot be checked
        assertTrue(Risikoregeln.checkPurchase(r1, 10_000.0, 100.0, 90.0, 0.0, 0.0, ohne).isEmpty())

        // Maximum loss per day: reached from 2 % realised loss, even without a stop
        val r2 = DepotRegeln(maxVerlustTag = 2.0)
        assertTrue(Risikoregeln.checkPurchase(r2, 10_000.0, 100.0, 1.0, 0.0, 0.0, Risikoregeln.Tag(verlust = 150.0)).isEmpty())
        assertEquals(Regel.VERLUST_TAG, Risikoregeln.checkPurchase(r2, 10_000.0, 100.0, 1.0, 0.0, 0.0, Risikoregeln.Tag(verlust = 200.0)).single().regel)

        // New trades per day: the third at a limit of 2
        val r3 = DepotRegeln(maxGeschaefteTag = 2)
        assertTrue(Risikoregeln.checkPurchase(r3, 10_000.0, 100.0, 1.0, 0.0, 0.0, Risikoregeln.Tag(geschaefte = 1)).isEmpty())
        val drittes = Risikoregeln.checkPurchase(r3, 10_000.0, 100.0, 1.0, 0.0, 0.0, Risikoregeln.Tag(geschaefte = 2)).single()
        assertEquals(Regel.GESCHAEFTE_TAG, drittes.regel)
        assertEquals(3.0, drittes.ist, 0.0)

        // Risk/reward: only with stop and target
        val r4 = DepotRegeln(minChanceRisiko = 2.0)
        assertTrue(Risikoregeln.checkPurchase(r4, 10_000.0, 100.0, 10.0, 95.0, 110.0, ohne).isEmpty())
        assertTrue(Risikoregeln.checkPurchase(r4, 10_000.0, 100.0, 10.0, 95.0, 0.0, ohne).isEmpty())
        val knapp = Risikoregeln.checkPurchase(r4, 10_000.0, 100.0, 10.0, 95.0, 107.5, ohne).single()
        assertEquals(Regel.CHANCE_RISIKO, knapp.regel)
        assertEquals(1.5, knapp.ist, 1e-9)

        // Several rules at once
        val alle = DepotRegeln(maxVerlustGeschaeft = 1.0, maxVerlustTag = 2.0, maxGeschaefteTag = 2, minChanceRisiko = 2.0)
        assertEquals(
            listOf(Regel.VERLUST_GESCHAEFT, Regel.VERLUST_TAG, Regel.GESCHAEFTE_TAG, Regel.CHANCE_RISIKO),
            Risikoregeln.checkPurchase(alle, 10_000.0, 100.0, 30.0, 95.0, 105.0, Risikoregeln.Tag(300.0, 4)).map { it.regel },
        )
    }

    @Test
    fun positionSizeTakesTheTightestLimit() {
        // Only the risk limited: like the previous calculation
        val frei = Risikoregeln.sizeFor(10_000.0, 50.0, 1.0, 8.0, 0.0, 0.0, 10_000.0, 0.0, ganze = true)!!
        val alt = Analysis.positionSize(10_000.0, 50.0, 1.0, 8.0, true)!!
        assertEquals(alt.units, frei.stueck, 0.0)
        assertEquals(25.0, frei.stueck, 0.0)
        assertEquals(Grenze.RISIKO, frei.grenze)
        assertEquals(alt.stopPrice, frei.stoppKurs, 1e-9)
        assertEquals(alt.maxLoss, frei.hoechstverlust, 1e-9)
        assertFalse(Grenze.ANTEIL in frei.jeGrenze)

        // At most 10 % of the portfolio: 1,000 euros, 400 of them already in the portfolio, leaves 12 shares
        val anteil = Risikoregeln.sizeFor(10_000.0, 50.0, 1.0, 8.0, 10.0, 400.0, 10_000.0, 0.0, ganze = true)!!
        assertEquals(12.0, anteil.stueck, 0.0)
        assertEquals(Grenze.ANTEIL, anteil.grenze)
        assertEquals(6.0, anteil.anteil, 1e-9)

        // Cash 800, buffer 5 % of the portfolio and 1 euro fee: 299 euros, 5 shares
        val bar = Risikoregeln.sizeFor(10_000.0, 50.0, 1.0, 8.0, 10.0, 0.0, 800.0, 5.0, ganze = true)!!
        assertEquals(5.0, bar.stueck, 0.0)
        assertEquals(Grenze.BARGELD, bar.grenze)
        assertEquals(250.0, bar.kapital, 1e-9)
        assertEquals(setOf(Grenze.RISIKO, Grenze.ANTEIL, Grenze.BARGELD), bar.jeGrenze.keys)

        // Fractional shares to four places, no cash gives 0 shares
        assertEquals(5.98, Risikoregeln.sizeFor(10_000.0, 50.0, 1.0, 8.0, 0.0, 0.0, 300.0, 0.0, ganze = false)!!.stueck, 1e-9)
        val leer = Risikoregeln.sizeFor(10_000.0, 50.0, 1.0, 8.0, 0.0, 0.0, 0.0, 0.0, ganze = true)!!
        assertTrue(leer.einStueckZuViel)
        assertEquals(Grenze.BARGELD, leer.grenze)
        // Share already exceeded
        assertEquals(0.0, Risikoregeln.sizeFor(10_000.0, 50.0, 1.0, 8.0, 10.0, 1_500.0, 10_000.0, 0.0, ganze = true)!!.stueck, 0.0)
        assertNull(Risikoregeln.sizeFor(0.0, 50.0, 1.0, 8.0, 0.0, 0.0, 100.0, 0.0, ganze = true))
        assertNull(Risikoregeln.sizeFor(10_000.0, 50.0, 1.0, 100.0, 0.0, 0.0, 100.0, 0.0, ganze = true))

        // The share count from the position size does not violate the rule of the same level
        val regel = DepotRegeln(maxVerlustGeschaeft = 1.0)
        assertTrue(Risikoregeln.checkPurchase(regel, 10_000.0, 50.0, frei.stueck, frei.stoppKurs, 0.0, Risikoregeln.Tag()).isEmpty())
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(RisikoTexte.keyOf(true), RisikoTexte.keyOf(false))
        for (k in RisikoTexte.keyOf(true)) for (d in listOf(true, false)) {
            val t = RisikoTexte.text(d, k, listOf("1", "2"))
            assertTrue(k, t.isNotBlank())
            assertFalse(k, t.contains('{'))
            assertFalse(k, t.contains('–') || t.contains('—') || t.contains('…') || t.contains('?'))
        }
        for (r in Regel.entries) for (art in listOf("regel.", "verstoss.")) assertTrue(r.name, art + r.name in RisikoTexte.keyOf(true))
        for (g in Grenze.entries) assertTrue(g.name, "grenze." + g.name in RisikoTexte.keyOf(true))
        assertEquals("Chance zu Risiko 2,0  Trefferquote ab 33 %", RisikoTexte.text(true, "crvZeile", listOf("2,0", "33 %")))
    }
}
