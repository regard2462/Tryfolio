package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// [0.82] Revenue share in the sector: shortened response from ws/fundamentals-timeseries (trial run 22.11.2026) and the calculation
class ExportUmsatzAnteilTest {
    private fun answerFor(werte: List<Triple<String, Double, String>>): String =
        "{\"timeseries\":{\"result\":[{\"meta\":{\"symbol\":[\"X\"]},\"annualTotalRevenue\":[" + werte.joinToString(",") {
            "{\"asOfDate\":\"${it.first}\",\"currencyCode\":\"${it.third}\",\"reportedValue\":{\"raw\":${it.second},\"fmt\":\"x\"}}"
        } + "]}],\"error\":null}}"

    private fun f(s: String, u: Double, ende: String = "2025-12-31", w: String = "USD") = UmsatzAnteil.Firma(s, s, u, w, ende)

    @Test fun takesLastYearWithCurrency() {
        val t = answerFor(listOf(Triple("2023-12-31", 1.0e9, "USD"), Triple("2025-12-31", 3.0e9, "USD"), Triple("2024-12-31", 2.0e9, "USD")))
        val x = UmsatzAnteil.revenueOf(t, "X", "Xname")
        assertNotNull(x)
        assertEquals(3.0e9, x!!.umsatz, 1.0)
        assertEquals("USD", x.waehrung)
        assertEquals("2025-12-31", x.ende)
        assertNull(UmsatzAnteil.revenueOf("{\"timeseries\":{\"result\":[{\"meta\":{}}]}}", "X", "Xname"))
        assertNull(UmsatzAnteil.revenueOf("kein json", "X", "Xname"))
    }

    @Test fun pharmaTotalAndShares() {
        // Values from the trial run: LLY, JNJ, ABBV, MRK, AMGN, GILD (billions USD)
        val selbst = f("LLY", 65.179e9)
        val andere = listOf(f("JNJ", 94.193e9), f("ABBV", 61.160e9), f("MRK", 65.011e9), f("AMGN", 36.751e9), f("GILD", 29.442e9))
        val e = UmsatzAnteil.calculate(selbst, andere)!!
        assertEquals(5, e.zeilen.size)
        assertEquals(1, e.uebrige)
        assertEquals(1.0, e.zeilen.sumOf { it.anteil } + e.uebrigeAnteil, 1e-9)
        assertEquals(6, e.firmen)
        assertEquals("JNJ", e.zeilen.first().name)
        assertEquals(94.193 / 351.736, e.zeilen.first().anteil, 1e-4)
        assertTrue(e.zeilen.single { it.selbst }.name == "LLY")
    }

    @Test fun companyItselfStaysEvenIfSmallest() {
        val selbst = f("KLEIN", 1.0e9)
        val andere = listOf(f("A", 50e9), f("B", 40e9), f("C", 30e9), f("D", 20e9), f("E", 10e9))
        val e = UmsatzAnteil.calculate(selbst, andere)!!
        assertEquals(5, e.zeilen.size)
        assertTrue(e.zeilen.any { it.selbst })
        assertEquals(1.0, e.zeilen.sumOf { it.anteil } + e.uebrigeAnteil, 1e-9)
    }

    @Test fun fewerThanThreeCompaniesShowNothing() {
        assertNull(UmsatzAnteil.calculate(f("A", 1e9), listOf(f("B", 2e9))))
        // other reporting currency does not count
        assertNull(UmsatzAnteil.calculate(f("A", 1e9), listOf(f("B", 2e9), f("C", 3e9, w = "KRW"))))
        assertNotNull(UmsatzAnteil.calculate(f("A", 1e9), listOf(f("B", 2e9), f("C", 3e9))))
    }

    @Test fun shareClassesAndOldYearsDoNotCount() {
        val selbst = f("GOOGL", 400e9)
        val e = UmsatzAnteil.calculate(selbst, listOf(f("GOOG", 400e9), f("META", 200e9), f("PINS", 40e9), f("ALT", 50e9, ende = "2022-12-31")))!!
        assertEquals(3, e.firmen)
        assertFalse(e.zeilen.any { it.name == "GOOG" || it.name == "ALT" })
    }

    @Test fun candidatesWithoutSelfByWeight() {
        val blatt = YahooBranche.Blatt("B", (1..12).map { YahooBranche.Eintrag("S$it", "N$it", 1.0 / it) } + YahooBranche.Eintrag("X", "ohne", null), emptyList(), emptyList(), emptyList())
        val k = UmsatzAnteil.candidatesFor(blatt, "s2")
        assertEquals(9, k.size)
        assertFalse(k.any { it.symbol == "S2" })
        assertEquals("S1", k.first().symbol)
    }
}
