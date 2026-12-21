package app.tryfolio.engine

import app.tryfolio.data.Candle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

// Globe 0.69, section economy and market: policy rate (BIS), yield (ECB, FRED), currency, country ETF, World Bank year.
class LaenderMarktTest {

    // Shortened real response from the BIS (06.11.2026): euro area XM, a euro country with an old end (AT 1998), NaN for PH
    private val bis = """
        FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE
        D,AU,2026-10-29,4.6
        D,AT,1998-12-31,3
        D,CA,2026-11-02,2.5
        D,CH,2026-11-03,0
        D,PH,2026-11-03,NaN
        D,US,2026-11-03,3.875
        D,XM,2026-11-03,2.5
    """.trimIndent()

    // Shortened real response from the ECB (dataset IRS, detail=dataonly)
    private val ezb = """
        KEY,FREQ,REF_AREA,IR_TYPE,TR_TYPE,MATURITY_CAT,BS_COUNT_SECTOR,CURRENCY_TRANS,IR_BUS_COV,IR_FV_TYPE,TIME_PERIOD,OBS_VALUE
        IRS.M.AT.L.L40.CI.0000.EUR.N.Z,M,AT,L,L40,CI,0000,EUR,N,Z,2026-09,3.6867
        IRS.M.DE.L.L40.CI.0000.EUR.N.Z,M,DE,L,L40,CI,0000,EUR,N,Z,2026-09,3.473
        IRS.M.IT.L.L40.CI.0000.EUR.N.Z,M,IT,L,L40,CI,0000,EUR,N,Z,2026-09,4.362
    """.trimIndent()

    // Shortened FRED response (OECD series, monthly), with a missing value
    private val fred = "observation_date,IRLTLT01GBM156N\n2026-07-01,4.9318\n2026-08-01,.\n2026-09-01,5.2421\n"

    @Test
    fun parsesPolicyRate() {
        val z = LaenderMarkt.parseRates(bis)
        assertEquals(3.875, z["US"]!!.wert, 1e-9)
        assertEquals(LocalDate.of(2026, 11, 3), z["US"]!!.datum)
        assertEquals(0.0, z["CH"]!!.wert, 1e-9)
        assertNull(z["PH"])
        // Euro countries take the euro area value, even if there is an old individual series
        assertEquals(2.5, LaenderMarkt.interestRateFor("AT", z)!!.wert, 1e-9)
        assertEquals(2.5, LaenderMarkt.interestRateFor("DE", z)!!.wert, 1e-9)
        assertEquals(4.6, LaenderMarkt.interestRateFor("AU", z)!!.wert, 1e-9)
        assertNull(LaenderMarkt.interestRateFor("XX", z))
        assertTrue(LaenderMarkt.parseRates("<html>gesperrt</html>").isEmpty())
        assertTrue(LaenderMarkt.parseRates("").isEmpty())
    }

    @Test
    fun ecbYield() {
        val r = LaenderMarkt.parseEcbIndex(ezb)
        assertEquals(3.473, r["DE"]!!.wert, 1e-9)
        assertEquals(YearMonth.of(2026, 9), r["DE"]!!.monat)
        assertEquals(3, r.size)
        // shortened form for storage reads the same
        val klein = LaenderMarkt.shortenEcbCsv(ezb)!!
        assertEquals(r, LaenderMarkt.parseEcbIndex(klein))
        assertNull(LaenderMarkt.shortenEcbCsv("kaputt"))
    }

    @Test
    fun fredYield() {
        val r = LaenderMarkt.parseFredSeries(fred)!!
        assertEquals(5.2421, r.wert, 1e-9)
        assertEquals(YearMonth.of(2026, 9), r.monat)
        assertEquals(r, LaenderMarkt.parseFredSeries(LaenderMarkt.shortenFredCsv(fred)!!))
        assertNull(LaenderMarkt.parseFredSeries("observation_date,X\n2026-08-01,.\n"))
        assertNull(LaenderMarkt.parseFredSeries("<html>404</html>"))
        assertTrue(LaenderMarkt.fredUrl("GB", LocalDate.of(2025, 5, 6)).endsWith("id=IRLTLT01GBM156N&cosd=2025-05-06"))
    }

    private fun seriesOf(vararg c: Pair<Long, Double>) = c.map { Candle(it.first, it.second, it.second, it.second, it.second) }

    @Test
    fun percentChanges() {
        val tag = 86_400_000L
        // Rate in units per euro: from 150 to 165, the currency has lost against the euro
        val yen = seriesOf(0L to 150.0, 200 * tag to 160.0, 360 * tag to 165.0)
        assertEquals((150.0 / 165.0 - 1) * 100, LaenderMarkt.currencyChange(yen)!!, 1e-9)
        assertEquals(10.0, LaenderMarkt.priceChange(seriesOf(0L to 100.0, 360 * tag to 110.0))!!, 1e-9)
        // series too short or empty
        assertNull(LaenderMarkt.priceChange(seriesOf(0L to 100.0, 30 * tag to 110.0)))
        assertNull(LaenderMarkt.currencyChange(emptyList()))
        assertNull(LaenderMarkt.priceChange(seriesOf(0L to 0.0, 360 * tag to 110.0)))
    }

    @Test
    fun htmlTables() {
        assertEquals("EUR", LaenderMarkt.currencyCodeFor("DE"))
        assertEquals("EUR", LaenderMarkt.currencyCodeFor("BG"))
        assertEquals("JPY", LaenderMarkt.currencyCodeFor("JP"))
        assertEquals("EURJPY=X", LaenderMarkt.indexPriceSymbol("JPY"))
        assertNull(LaenderMarkt.currencyCodeFor("AQ"))
        assertEquals(44, LaenderMarkt.ETF.values.sumOf { it.size })
        assertEquals(listOf("MCHI", "FXI"), LaenderMarkt.ETF["CN"]!!.map { it.symbol })
        assertEquals("EWG", LaenderMarkt.ETF["DE"]!!.single().symbol)
        // every euro country has the euro, no euro country is in the FRED list
        assertTrue(LaenderMarkt.EURO.all { LaenderMarkt.currencyCodeFor(it) == "EUR" })
        assertTrue(LaenderMarkt.EURO.none { it in LaenderMarkt.FRED_LAENDER })
        assertEquals(12, LaenderMarkt.STRUKTUR.size)
        assertEquals(listOf("FR.INR.LEND", "FR.INR.RINR"), LaenderMarkt.ZINS_WELTBANK.map { it.weltbank })
        assertEquals("ILS", LaenderMarkt.currencyCodeFor("PS"))
    }

    @Test
    fun worldBankYear() {
        fun w(j: Int) = Weltbank.Wert(j, 1.0)
        // 10 countries with 2025, 2 with 2024, one with 2019: usual is 2025
        val r = Weltbank.Reihe("X", 0L, (1..10).associate { "A$it" to w(2025) } + mapOf("B1" to w(2024), "B2" to w(2024), "C1" to w(2019)))
        assertEquals(2025, LaenderMarkt.usualYear(r))
        assertFalse(LaenderMarkt.shouldShowYear(w(2025), 2025, 2026))
        assertTrue(LaenderMarkt.shouldShowYear(w(2024), 2025, 2026))
        assertTrue(LaenderMarkt.shouldShowYear(w(2019), 2025, 2026))
        // usual year, but old (commodity rents 2021): always show
        assertTrue(LaenderMarkt.shouldShowYear(w(2021), 2021, 2026))
        // usual year 2024, still at most two years old: do not show
        assertFalse(LaenderMarkt.shouldShowYear(w(2024), 2024, 2026))
        assertNull(LaenderMarkt.usualYear(Weltbank.Reihe("X", 0L, emptyMap())))
        assertNotNull(LaenderMarkt.usualYear(Weltbank.Reihe("X", 0L, mapOf("A" to w(2020)))))
    }
}
