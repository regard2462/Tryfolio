package app.tryfolio.engine

import app.tryfolio.i18n.Leistung0912Texte
import app.tryfolio.market.Gleichwerte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

// F2 (09.12.2026): rebalancing with a large portfolio stays fast, name matching via the first word, share of external costs below 0.01 %.
class Fassung0912F2Test {

    private fun portfolioOf(n: Int, seed: Int = 7): Triple<List<Pair<String, Double>>, List<Double>, List<StuecklisteEintrag>> {
        val r = Random(seed)
        val werte = (0 until n).map { "S$it" to (50.0 + r.nextDouble() * 20_000.0) }
        val gew = (0 until n).map { 0.1 + r.nextDouble() * 3.0 }
        // Prices from 0.40 to 900 euros, plus a few very cheap securities
        val kurse = (0 until n).map { i -> StuecklisteEintrag("S$i", if (i % 40 == 0) 0.4 + r.nextDouble() else 2.0 + r.nextDouble() * 900.0) }
        return Triple(werte, gew, kurse)
    }

    private class StuecklisteEintrag(val key: String, val preis: Double)

    @Test fun largePortfolioComputesUnder200Milliseconds() {
        val (werte, gew, kurse) = portfolioOf(300)
        fun runOnce(): Long {
            val t0 = System.nanoTime()
            for (verkaufen in listOf(false, true)) {
                val trades = PortfolioTools.rebalance(werte, gew, 1_000_000.0, verkaufen)
                PortfolioTools.remainingDeviation(werte, gew, trades)
                PortfolioTools.deviation(werte.map { it.second }, gew)
                for (bruch in listOf(false, true)) {
                    val posten = trades.mapIndexed { i, t -> Stueckliste.Posten(t.key, kurse[i].preis, t.amount, werte[i].second / kurse[i].preis) }
                    val e = Stueckliste.calculateIt(posten, bruch)
                    assertTrue(e.rest >= 0.0)
                }
            }
            return (System.nanoTime() - t0) / 1_000_000
        }
        runOnce() // Warm-up
        val ms = runOnce()
        assertTrue("Rechnung dauerte $ms ms", ms < 200)
    }

    @Test fun buyingMoreDistributesOnlyNewMoney() {
        val (werte, gew, _) = portfolioOf(300)
        val trades = PortfolioTools.rebalance(werte, gew, 1_000_000.0, sell = false)
        assertTrue(trades.all { it.amount >= 0.0 })
        assertEquals(1_000_000.0, trades.sumOf { it.amount }, 1e-3)
    }

    @Test fun nameMatchingNeedsSameFirstWord() {
        // The catalog index searches via the first word of the stem: whoever is not found that way is never equal under namesMatch either
        val namen = listOf(
            "NVIDIA Corporation", "NVIDIA Corp.", "Apple Inc.", "Apple Inc", "Microsoft Corporation", "Alphabet Inc. Class A",
            "Alphabet Inc. Class C", "Siemens AG", "Siemens Energy AG", "Orion Group Holdings, Inc.", "Orion Oyj", "SAP SE",
            "Berkshire Hathaway Inc. Class B", "Berkshire Hathaway Inc.", "BP p.l.c.", "BP plc", "Coca-Cola Co", "The Coca-Cola Company",
        )
        for (a in namen) for (b in namen) {
            if (Gleichwerte.namesMatch(a, b)) {
                val x = Gleichwerte.stemOf(a)
                val y = Gleichwerte.stemOf(b)
                assertTrue("$a / $b", x.isNotEmpty() && y.isNotEmpty() && x[0] == y[0])
            }
        }
        assertTrue(Gleichwerte.namesMatch("NVIDIA Corporation", "NVIDIA Corp."))
    }

    @Test fun externalCostShareBelow001Percent() {
        // 1 euro on 33,000 euros is 0.003 %: was shown as "0,00 %"
        val klein = Rest081Logik.feeShare(1.0, 33_000.0)!!
        assertTrue(Rest081Logik.isShareSmall(klein))
        assertFalse(Rest081Logik.isShareSmall(Rest081Logik.feeShare(1.0, 9_000.0)!!))
        assertFalse(Rest081Logik.isShareSmall(Rest081Logik.feeShare(1.0, 100.0)!!))
        // exactly 0.01 % is still shown as a number
        assertFalse(Rest081Logik.isShareSmall(0.01))
    }

    @Test fun textsInBothLanguagesWithSameKeys() {
        assertEquals(Leistung0912Texte.keyOf(true), Leistung0912Texte.keyOf(false))
        for (de in listOf(true, false)) for (k in Leistung0912Texte.keyOf(de)) {
            val t = Leistung0912Texte.text(de, k, "0,01 %")!!
            assertTrue(k, t.isNotBlank() && !t.contains("{0}") && !t.contains('·') && !t.contains('–') && !t.contains('—'))
        }
        assertEquals("übergewichtet", Leistung0912Texte.text(true, "um.uebergew"))
        assertEquals("Feste Pauschale je Order, hier unter 0,01 % des Gegenwerts", Leistung0912Texte.text(true, "fee.klein", "0,01 %"))
    }
}
