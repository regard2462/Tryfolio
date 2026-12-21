package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.i18n.Finanz084Texte
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class Fassung084FinanzAnalyseTest {

    private fun ms(iso: String): Long = LocalDate.parse(iso).toEpochDay() * 86_400_000L

    private fun yearFor(
        ende: String,
        umsatz: Double? = 1_000.0,
        nettogewinn: Double? = 150.0,
        bilanzsumme: Double? = 2_000.0,
        verbindlichkeiten: Double? = 1_200.0,
        aktien: Double? = 100.0,
        ebit: Double? = 200.0,
        abschreibungen: Double? = 50.0,
        gesamtschulden: Double? = 400.0,
        kasse: Double? = 100.0,
    ) = Qualitaet.Jahr(
        ende = ende,
        waehrung = "USD",
        nettogewinn = nettogewinn,
        bilanzsumme = bilanzsumme,
        umsatz = umsatz,
        verbindlichkeiten = verbindlichkeiten,
        aktien = aktien,
        ebit = ebit,
        abschreibungen = abschreibungen,
        gesamtschulden = gesamtschulden,
        kasse = kasse,
    )

    // ------------------------------------------------------------ 1. DuPont decomposition

    @Test
    fun dupontComputesComponentsAndIdentityExactly() {
        val erg = FinanzAnalyse084.dupontYears(listOf(yearFor("2025-12-31")))
        assertEquals(1, erg.size)
        val d = erg.first()
        // net margin = 150 / 1000 = 15 %, asset turnover = 1000 / 2000 = 0.5,
        // equity = 800, financial leverage = 2000 / 800 = 2.5, ROE = 15 * 0.5 * 2.5 = 18.75 %
        assertEquals("2025", d.jahr)
        assertEquals(15.0, d.nettomargePct, 1e-9)
        assertEquals(0.5, d.kapitalumschlag, 1e-9)
        assertEquals(2.5, d.finanzhebel, 1e-9)
        assertEquals(18.75, d.roePct, 1e-9)
        assertEquals(d.nettomargePct * d.kapitalumschlag * d.finanzhebel, d.roePct, 1e-9)
    }

    @Test
    fun dupontLimitedToFiveYearsAndSortedChronologically() {
        val jahre = (2019..2025).reversed().map { y ->
            yearFor("$y-12-31", nettogewinn = 100.0 + (y - 2019) * 10.0)
        }
        val erg = FinanzAnalyse084.dupontYears(jahre)
        assertEquals(5, erg.size)
        assertEquals(listOf("2021", "2022", "2023", "2024", "2025"), erg.map { it.jahr })
    }

    @Test
    fun dupontGuardsAgainstDivisionByZeroAndNegativeEquity() {
        val jahre = listOf(
            yearFor("2021-12-31", umsatz = 0.0),
            yearFor("2022-12-31", bilanzsumme = 0.0, verbindlichkeiten = 0.0),
            yearFor("2023-12-31", bilanzsumme = 1_000.0, verbindlichkeiten = 1_000.0), // EK = 0
            yearFor("2024-12-31", bilanzsumme = 1_000.0, verbindlichkeiten = 1_200.0), // EK < 0
            yearFor("2025-12-31", nettogewinn = -100.0, umsatz = 1_000.0, bilanzsumme = 2_000.0, verbindlichkeiten = 1_000.0), // loss with positive equity allowed
        )
        val erg = FinanzAnalyse084.dupontYears(jahre)
        assertEquals(1, erg.size)
        assertEquals("2025", erg.first().jahr)
        assertEquals(-10.0, erg.first().nettomargePct, 1e-9)
        assertEquals(-10.0, erg.first().roePct, 1e-9)
    }

    @Test
    fun dupontFromProfileAsFallback() {
        val p = MarketApi.Profile(
            yearly = listOf(MarketApi.FinPeriod("2025", ms("2025-12-31"), revenue = 500.0, earnings = 50.0)),
            totalAssets = 1_000.0,
            equity = 250.0,
        )
        val erg = FinanzAnalyse084.dupontFromProfile(p)
        assertEquals(1, erg.size)
        assertEquals(10.0, erg.first().nettomargePct, 1e-9)
        assertEquals(0.5, erg.first().kapitalumschlag, 1e-9)
        assertEquals(4.0, erg.first().finanzhebel, 1e-9)
        assertEquals(20.0, erg.first().roePct, 1e-9)
    }

    // ------------------------------------------------------------ 2. Common-size and YoY

    @Test
    fun commonSizeAndYoyCalculationAndEdgeCases() {
        assertEquals(25.0, FinanzAnalyse084.commonSizePercent(250.0, 1_000.0)!!, 1e-9)
        assertEquals(-10.0, FinanzAnalyse084.commonSizePercent(-100.0, 1_000.0)!!, 1e-9)
        assertNull(FinanzAnalyse084.commonSizePercent(100.0, 0.0))
        assertNull(FinanzAnalyse084.commonSizePercent(100.0, -50.0))

        assertEquals(20.0, FinanzAnalyse084.yoyPercent(120.0, 100.0)!!, 1e-9)
        assertEquals(-25.0, FinanzAnalyse084.yoyPercent(75.0, 100.0)!!, 1e-9)
        assertNull(FinanzAnalyse084.yoyPercent(100.0, 0.0))
        assertNull(FinanzAnalyse084.yoyPercent(100.0, -50.0))
    }

    @Test
    fun priorYearPeriodFindsPriorYearQuarter() {
        val quartale = listOf(
            MarketApi.FinPeriod("3Q2024", ms("2024-09-30"), 100.0, 10.0),
            MarketApi.FinPeriod("4Q2024", ms("2024-12-31"), 110.0, 11.0),
            MarketApi.FinPeriod("1Q2025", ms("2025-03-31"), 120.0, 12.0),
            MarketApi.FinPeriod("2Q2025", ms("2025-06-30"), 130.0, 13.0),
            MarketApi.FinPeriod("3Q2025", ms("2025-09-30"), 140.0, 14.0),
        )
        assertEquals("3Q2024", FinanzAnalyse084.previousYearPeriod(quartale, quarterly = true)?.label)
        assertEquals("2Q2025", FinanzAnalyse084.previousYearPeriod(quartale, quarterly = false)?.label)
    }

    // ------------------------------------------------------------ 3. valuation against its own history (point-in-time)

    private fun dailyPrices(von: LocalDate, bis: LocalDate, schritt: Long, kurs: (Int) -> Double): List<Candle> {
        val l = ArrayList<Candle>()
        var d = von
        var idx = 0
        while (!d.isAfter(bis)) {
            val k = kurs(idx)
            l.add(Candle(d.toEpochDay() * 86_400_000L, k, k, k, k))
            d = d.plusDays(schritt)
            idx++
        }
        return l
    }

    @Test
    fun weeklySeriesRespectsPointInTimeAndComputesPercentiles() {
        // statement 2020-12-31 applies from +60 days (2021-03-01): EPS = 1.5, revenue = 1000, equity = 800, EBITDA = 250, shares = 100
        // the statements 2021 to 2024 name: EPS = 3.0, revenue = 2000, equity = 1600, EBITDA = 500, shares = 100
        val jahre = listOf(
            yearFor("2020-12-31", umsatz = 1_000.0, nettogewinn = 150.0, bilanzsumme = 2_000.0, verbindlichkeiten = 1_200.0, aktien = 100.0, ebit = 200.0, abschreibungen = 50.0, gesamtschulden = 400.0, kasse = 100.0),
        ) + listOf("2021-12-31", "2022-12-31", "2023-12-31", "2024-12-31").map {
            yearFor(it, umsatz = 2_000.0, nettogewinn = 300.0, bilanzsumme = 4_000.0, verbindlichkeiten = 2_400.0, aktien = 100.0, ebit = 400.0, abschreibungen = 100.0, gesamtschulden = 400.0, kasse = 100.0)
        }
        // daily prices from 2021-01-01 to 2026-01-01 (every 5 days) with steadily rising price
        val kurse = dailyPrices(LocalDate.of(2021, 1, 1), LocalDate.of(2026, 1, 1), 5) { 15.0 + it * 0.15 }
        val basen = Historie078.basesFromYears(jahre)
        val letzter = kurse.last().close

        for (art in listOf(Historie078.Art.KGV, Historie078.Art.EV_EBITDA, Historie078.Art.KUV, Historie078.Art.KBV)) {
            val raster = Historie078.returnGrid(art, basen, kurse, 1.0)
            assertTrue("$art ohne Punkte", raster.isNotEmpty())
            // no look into the future: no point before 2020-12-31 + 60 days = 2021-03-01
            assertTrue(raster.first().tag >= LocalDate.of(2020, 12, 31).toEpochDay() + 60L)
            val a = Historie078.bandView(art, basen, kurse, 1.0, letzter, Historie078.valuationMultiple(art, basen.last(), letzter), Historie078.Spanne(1.0, 2.0, 1.5, 1.5, 0, 0L, 0L, 1.0, 2.0))
            val s = a.spanne
            assertTrue(s.unten <= s.median && s.median <= s.oben)
            assertTrue(a.rang!! in 0.0..100.0)
        }

        // around 4.8 years of series: 3Y is offered, 5Y and 10Y not (the whole series is called "Alle")
        assertEquals(listOf(3), Historie078.availableWindows(Historie078.returnGrid(Historie078.Art.KGV, basen, kurse, 1.0).let { it.last().tag - it.first().tag }))
    }

    @Test
    fun periodsOfferedOnlyWhenSeriesIsLonger() {
        // around 2 years of data: no shorter period
        val kurzBasen = Historie078.basesFromYears(listOf(yearFor("2023-12-31"), yearFor("2024-12-31")))
        val kurz = Historie078.returnGrid(Historie078.Art.KGV, kurzBasen, dailyPrices(LocalDate.of(2024, 1, 1), LocalDate.of(2026, 1, 1), 5) { 20.0 }, 1.0)
        assertTrue(Historie078.availableWindows(kurz.last().tag - kurz.first().tag).isEmpty())

        // around 7 years of data: 3Y and 5Y, not 10Y
        val langBasen = Historie078.basesFromYears((2018..2025).map { yearFor("$it-12-31") })
        val lang = Historie078.returnGrid(Historie078.Art.KGV, langBasen, dailyPrices(LocalDate.of(2019, 1, 1), LocalDate.of(2026, 1, 1), 7) { 25.0 }, 1.0)
        assertEquals(listOf(3, 5), Historie078.availableWindows(lang.last().tag - lang.first().tag))
    }

    @Test
    fun weeklySeriesEmptyWithTooLittleData() {
        assertTrue(Historie078.basesFromYears(emptyList()).isEmpty())
        assertTrue(Historie078.returnGrid(Historie078.Art.KGV, emptyList(), emptyList(), 1.0).isEmpty())
        val kurz = (0 until 5).map { i -> Candle(ms("2025-06-01") + i * 86_400_000L, 10.0, 10.0, 10.0, 10.0) }
        val basen = Historie078.basesFromYears(listOf(yearFor("2024-12-31")))
        assertNull(Historie078.gridRange(Historie078.returnGrid(Historie078.Art.KGV, basen, kurz, 1.0), 10.0))
    }

    @Test
    fun rankStatementSaysPricierFromHalf() {
        val hoch = Historie078.rankStatement(92.0)
        assertTrue(hoch.teurer)
        assertEquals(92.0, hoch.anteil, 1e-9)
        val tief = Historie078.rankStatement(8.0)
        assertFalse(tief.teurer)
        assertEquals(92.0, tief.anteil, 1e-9)
        assertTrue(Historie078.rankStatement(50.0).teurer)
    }

    // ------------------------------------------------------------ 4. language and style check (DE / EN)

    @Test
    fun textsSymmetricAndInStyle() {
        val deKeys = Finanz084Texte.keyOf(deutsch = true)
        val enKeys = Finanz084Texte.keyOf(deutsch = false)
        assertEquals(deKeys, enKeys)
        assertTrue(deKeys.isNotEmpty())

        for (k in deKeys) {
            for (deutsch in listOf(true, false)) {
                val txt = Finanz084Texte.text(deutsch, k)
                assertTrue("Leerer Text fuer $k", txt.isNotBlank())
                assertFalse("Kein (i)-Symbol in $k: $txt", txt.contains("(i)"))
                if (k == "modus.leer") {
                    assertEquals("–", txt)
                } else {
                    assertFalse("Kein Gedankenstrich in $k: $txt", txt.contains("—") || txt.contains("–"))
                }
                assertFalse("Kein Semikolon in $k: $txt", txt.contains(";"))
            }
        }
    }
}
