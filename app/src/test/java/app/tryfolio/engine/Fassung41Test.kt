package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.Auswertung
import app.tryfolio.market.Kongress
import app.tryfolio.market.Portfolioverlauf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.TreeMap

// Evaluation per person, portfolio check and chart indicators; all data are made up.
class Fassung41Test {

    private fun ms(iso: String) = LocalDate.parse(iso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun dayOf(iso: String) = Portfolioverlauf.dayOf(ms(iso))

    private fun g(datum: String, kuerzel: String, kauf: Boolean, von: Long = 1_001, bis: Long? = 15_000, typ: String = "ST") =
        Kongress.Geschaeft("", "Wert $kuerzel", kuerzel, typ, if (kauf) Kongress.Art.KAUF else Kongress.Art.VERKAUF, ms(datum), 0L, von, bis)

    // Daily prices from start for tage calendar days, value per day from f.
    private fun seriesOf(start: String, tage: Int, f: (Int) -> Double) = TreeMap<Long, Double>().apply {
        val t0 = dayOf(start)
        for (i in 0 until tage) put(t0 + i, f(i))
    }

    @Test
    fun buysAndSalesAfterwards() {
        // AAA rises steadily, BBB falls steadily, the market rises half as fast as AAA
        val kurse = mapOf(
            "AAA" to seriesOf("2025-01-01", 600) { 100.0 + it * 0.2 },
            "BBB" to seriesOf("2025-01-01", 600) { 200.0 - it * 0.2 },
        )
        val markt = seriesOf("2025-01-01", 600) { 100.0 + it * 0.1 }
        val l = listOf(g("2025-02-01", "AAA", true), g("2025-03-01", "BBB", true), g("2025-04-01", "BBB", false), g("2025-05-01", "AAA", true, typ = "OP"))
        val e = Auswertung.calculateIt(l, kurse, markt, { if (it == "AAA") "Software" else "Banken" }, ms("2026-08-01"))
        val h30 = e.kaeufe.first { it.tage == 30 }
        assertEquals(2, h30.anzahl)
        assertEquals(1, h30.treffer)
        assertEquals(1, h30.gegenMarkt)
        val v30 = e.verkaeufe.first { it.tage == 30 }
        assertEquals(1, v30.anzahl)
        assertEquals(1, v30.treffer)
        // Options do not count, but the frequency does
        assertEquals(3, e.bewertet)
        assertEquals(4, e.haeufigkeit.geschaefte)
        assertEquals(0.75, e.haeufigkeit.kaufAnteil, 1e-9)
        assertEquals(4, e.haeufigkeit.monate)
        // after a year the price for the sale of April is still known (series up to August 2026)
        assertNotNull(e.verkaeufe.firstOrNull { it.tage == 365 })
    }

    @Test
    fun notableMonthsAndIndustries() {
        val l = ArrayList<Kongress.Geschaeft>()
        // twelve months with two purchases each, thirty in June 2025
        for (m in 1..12) repeat(if (m == 6) 30 else 2) { l += g("2025-%02d-10".format(m), if (m <= 6) "AAA" else "BBB", true) }
        val e = Auswertung.calculateIt(l, emptyMap(), null, { if (it == "AAA") "Software" else "Banken" }, ms("2026-01-01"))
        assertEquals(listOf(YearMonth.of(2025, 6)), e.auffaellig.map { it.monat })
        val b = e.branchen!!
        // the two halves: first software, then banks
        assertEquals("Software", b.frueher.first().first)
        assertEquals("Banken", b.zuletzt.first().first)
        assertEquals(1.0, b.abgedeckt, 1e-9)
    }

    @Test
    fun beforeLargePriceMoves() {
        // Price jumps up by 15 % for one day every 20 days; purchases exactly two days before each jump
        val kurse = mapOf("AAA" to seriesOf("2025-01-01", 400) { if (it % 20 == 0 && it > 0) 115.0 else 100.0 })
        val l = (1..15).map { i -> g(LocalDate.parse("2025-01-01").plusDays(i * 20L - 2).toString(), "AAA", true) }
        val v = Auswertung.calculateIt(l, kurse, null, { null }, ms("2026-06-01")).vorBewegung!!
        assertEquals(15, v.kaeufe)
        assertEquals(15, v.vorAnstieg)
        // on random days only about every second day lies before a jump within ten trading days
        assertTrue("Basis ${v.basisKauf}", v.basisKauf in 0.4..0.6)
    }

    @Test
    fun depotCheck() {
        val werte = listOf(
            DepotCheck.Wert("Apple", 3000.0, DepotCheck.Art.AKTIE, "USD", "Computer", 10.0),
            DepotCheck.Wert("Nvidia", 1000.0, DepotCheck.Art.AKTIE, "USD", "Halbleiter", -60.0),
            DepotCheck.Wert("Welt-ETF", 5000.0, DepotCheck.Art.ETF, "EUR", null, 5.0),
            DepotCheck.Wert("Turbo", 1000.0, DepotCheck.Art.DERIVAT, "EUR", null, 0.0),
        )
        val b = DepotCheck.verify(werte, cash = 100.0, gebuehren = 10.0, volumen = 1500.0, orders = 10, sparplaene = 0).associateBy { it.regel }
        assertEquals(DepotCheck.Stufe.KRITISCH, b.getValue(DepotCheck.Regel.GROESSTE).stufe)
        assertEquals("Apple", b.getValue(DepotCheck.Regel.GROESSTE).name)
        assertEquals(0.3, b.getValue(DepotCheck.Regel.GROESSTE).anteil, 1e-9)
        // half in ETFs: the number of single securities is not a problem
        assertEquals(DepotCheck.Stufe.GUT, b.getValue(DepotCheck.Regel.ANZAHL).stufe)
        assertEquals(DepotCheck.Stufe.ACHTUNG, b.getValue(DepotCheck.Regel.BRANCHE).stufe)
        assertEquals(DepotCheck.Stufe.GUT, b.getValue(DepotCheck.Regel.WAEHRUNG).stufe)
        assertEquals(DepotCheck.Stufe.GUT, b.getValue(DepotCheck.Regel.HEBEL).stufe)
        assertEquals(0.1, b.getValue(DepotCheck.Regel.HEBEL).anteil, 1e-9)
        assertEquals(DepotCheck.Stufe.ACHTUNG, b.getValue(DepotCheck.Regel.KOSTEN).stufe)
        assertEquals(DepotCheck.Stufe.ACHTUNG, b.getValue(DepotCheck.Regel.RESERVE).stufe)
        assertEquals(DepotCheck.Stufe.HINWEIS, b.getValue(DepotCheck.Regel.SPARPLAN).stufe)
        assertEquals("Nvidia", b.getValue(DepotCheck.Regel.VERLUSTE).name)
        assertNull(b[DepotCheck.Regel.KRYPTO])
        assertTrue(DepotCheck.verify(emptyList(), 100.0, 0.0, 0.0, 0, 0).isEmpty())
    }

    @Test
    fun indicatorSet() {
        assertEquals(listOf(null, null, 2.0, 3.0, 4.0), Indikatoren.sma(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 3))
        // steadily rising: RSI 100; alternating equally far up and down: RSI 50
        assertEquals(100.0, Indikatoren.rsi((0..30).map { it.toDouble() }).last()!!, 1e-9)
        val zickzack = (0..60).map { if (it % 2 == 0) 10.0 else 11.0 }
        assertEquals(50.0, Indikatoren.rsi(zickzack).last()!!, 2.0)
        assertNull(Indikatoren.rsi(zickzack)[13])
        assertNotNull(Indikatoren.rsi(zickzack)[14])
        // placed on the points of the chart, with a factor for another currency
        val tage = TreeMap<Long, Double>().apply { put(dayOf("2026-01-05"), 10.0); put(dayOf("2026-01-06"), 20.0) }
        val c = listOf("2026-01-05", "2026-01-06", "2026-01-07").map { Candle(ms(it) + 15 * 3_600_000L, 1.0, 1.0, 1.0, 1.0) }
        assertEquals(listOf(20.0, 40.0, 40.0), Indikatoren.alignToChart(c, tage, 2.0))
    }
}
