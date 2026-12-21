package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Analystenbilanz.Urteil
import app.tryfolio.i18n.MarktDaten0812Texte
import app.tryfolio.market.IpoKalender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

// Hand calculations for the data and tools (08.12.2026): price reaction 7 and 30 days, scenarios, trend regime,
// price target history, relative time, list selection. The expected values are in the comments step by step.
class MarktDatenTest {

    private val basis = 20_000L

    // Candle on day basis+i at 15:00 UTC (same date in New York)
    private fun candleAt(i: Int, open: Double, close: Double) =
        Candle((basis + i) * 86_400_000L + 15 * 3_600_000L, open, maxOf(open, close), minOf(open, close), close, 1_000.0)

    // Day 0: close 100. Day 1 (reaction day): open 105, close 110. Then close = 109 + day, so day 8 = 117, day 31 = 140.
    private fun seriesOf(ohne: Set<Int> = emptySet(), bis: Int = 40): List<Candle> = (0..bis).filter { it !in ohne }.map { i ->
        when (i) { 0 -> candleAt(0, 100.0, 100.0); 1 -> candleAt(1, 105.0, 110.0); else -> candleAt(i, 109.0 + i, 109.0 + i) }
    }

    @Test
    fun priceReactionSevenAndThirtyDays() {
        // Gap: 105 / 100 - 1 = 5 %. 7 days: target day 8, close 117, 117 / 100 - 1 = 17 %. 30 days: target day 31, close 140, 40 %.
        val f = KursNachZahlen.sequenceOf(seriesOf(), basis + 1, basis + 40)!!
        assertEquals(5.0, f.luecke!!, 1e-9)
        assertEquals(17.0, f.tag7!!, 1e-9)
        assertEquals(40.0, f.tag30!!, 1e-9)
    }

    @Test
    fun priceReactionWeekendTargetTakesLastClose() {
        // Day 8 is missing (no trading): day 7 with close 116 counts, 116 / 100 - 1 = 16 %
        val f = KursNachZahlen.sequenceOf(seriesOf(ohne = setOf(8)), basis + 1, basis + 40)!!
        assertEquals(16.0, f.tag7!!, 1e-9)
    }

    @Test
    fun priceReactionNotElapsedAndSeriesTooShort() {
        // Today is day 6: neither 7 nor 30 days have passed, only the gap is there
        val frueh = KursNachZahlen.sequenceOf(seriesOf(), basis + 1, basis + 6)!!
        assertNull(frueh.tag7)
        assertNull(frueh.tag30)
        assertEquals(5.0, frueh.luecke!!, 1e-9)
        // The candles end at day 20: 7 days are there, for day 31 the price is missing (eleven days apart)
        val kurz = KursNachZahlen.sequenceOf(seriesOf(bis = 20), basis + 1, basis + 40)!!
        assertEquals(17.0, kurz.tag7!!, 1e-9)
        assertNull(kurz.tag30)
    }

    @Test
    fun priceReactionWithoutOpenHasNoGap() {
        val ohne = seriesOf().map { if (it.t == seriesOf()[1].t) it.copy(open = 0.0) else it }
        assertNull(KursNachZahlen.sequenceOf(ohne, basis + 1, basis + 40)!!.luecke)
    }

    @Test
    fun scenarioPriceFactorAndReturn() {
        // Price P/E 20, target P/E 15, 10 years, 10 % growth: 1.1^10 = 2.59374; times 15 divided by 20 = 1.94531; tenth root = 1.06880
        val e = Szenario.calculateIt(20.0, 15.0, 10, 10.0, 5.0, 8.0)!!
        assertEquals(1.94531, e.base.kursFaktor, 1e-4)
        assertEquals(6.88, e.base.rendite, 0.01)
        assertEquals(5.0, e.bear.wachstum, 1e-9)
        assertEquals(15.0, e.bull.wachstum, 1e-9)
        // Maximum price for 8 %: 2.59374 times 15 divided by 1.08^10 (2.158925) = 18.0211; divided by P/E 20 = 0.90105
        assertEquals(0.90105, e.hoechstFaktor, 0.001)
        assertTrue(e.bear.rendite < e.base.rendite && e.base.rendite < e.bull.rendite)
    }

    @Test
    fun scenarioAtPricedInGrowthMaxPriceIsPrice() {
        val g = ReverseDcf.growthOf(20.0, 8.0, 15.0)!!.wachstum
        val e = Szenario.calculateIt(20.0, 15.0, 10, g, 3.0, 8.0)!!
        assertEquals(1.0, e.hoechstFaktor, 1e-6)
        // Without dividends the price return is then exactly the desired return
        assertEquals(8.0, e.base.rendite, 1e-6)
    }

    @Test
    fun scenarioRangeFromGrowthDispersion() {
        // Earnings 100, 110, 99, 118.8: rates +10, -10, +20; mean 6.6667; deviations 3.3333 / -16.6667 / 13.3333;
        // squares 11.111 + 277.778 + 177.778 = 466.667; divided by 2 = 233.333; root = 15.2753
        assertEquals(15.2753, Szenario.rangeFromDispersion(listOf(100.0, 110.0, 99.0, 118.8))!!, 1e-3)
        // Only two rates or a loss year: no range, no fixed substitute number
        assertNull(Szenario.rangeFromDispersion(listOf(100.0, 110.0, 99.0)))
        assertNull(Szenario.rangeFromDispersion(listOf(100.0, -5.0, 99.0, 118.8)))
    }

    @Test
    fun trendRegimeAllSevenLevels() {
        // regime(price, 20-day, 50-day, 200-day)
        assertEquals(Trendregime.Regime.STARK_AUF, Trendregime.regimeOf(110.0, 105.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.AUF, Trendregime.regimeOf(101.0, 110.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.RUECKSETZER, Trendregime.regimeOf(95.0, 98.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.SEITWAERTS, Trendregime.regimeOf(80.0, 85.0, 100.0, 90.0))
        assertEquals(Trendregime.Regime.SEITWAERTS, Trendregime.regimeOf(100.0, 100.0, 90.0, 95.0))
        assertEquals(Trendregime.Regime.GEGENBEWEGUNG, Trendregime.regimeOf(90.0, 85.0, 80.0, 100.0))
        assertEquals(Trendregime.Regime.AB, Trendregime.regimeOf(70.0, 60.0, 80.0, 100.0))
        assertEquals(Trendregime.Regime.STARK_AB, Trendregime.regimeOf(50.0, 60.0, 80.0, 100.0))
    }

    @Test
    fun trendRegimeFromCloses() {
        // Linearly rising 1 to 250: price 250, 20-day 240.5, 50-day 225.5, 200-day 150.5: strong uptrend
        assertEquals(Trendregime.Regime.STARK_AUF, Trendregime.aus((1..250).map { it.toDouble() }))
        assertEquals(Trendregime.Regime.STARK_AB, Trendregime.aus((250 downTo 1).map { it.toDouble() }))
        // 1 to 230, then 20 days 150: 50-day = (30 days with mean 215.5 plus 20 times 150) / 50 = 189.3; 200-day = 141.45; price 150
        // is above the 200-day, below the 50-day, the 50-day above the 200-day: pullback
        assertEquals(Trendregime.Regime.RUECKSETZER, Trendregime.aus((1..230).map { it.toDouble() } + List(20) { 150.0 }))
        assertNull(Trendregime.aus((1..199).map { it.toDouble() }))
    }

    private fun ms(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun targetHistoryMeanPerDate() {
        val u = listOf(
            Urteil("Zeta", ms(2026, 11, 20), "Buy", "Hold", "up", 100.0),
            Urteil("Zeta", ms(2026, 5, 10), "Hold", "Hold", "main", 80.0),
            Urteil("Omega", ms(2026, 10, 5), "Buy", "Buy", "main", 120.0),
            Urteil("Morgan Stanley", ms(2026, 12, 1), "Buy", "Buy", "main", 150.0),
            Urteil("morgan stanley", ms(2026, 6, 1), "Buy", "Buy", "main", 90.0),
        )
        val s = KurszielVerlauf.cumulativeLevels(u, LocalDate.of(2026, 12, 8))
        // Today: A 100 (20.11.), B 120, Morgan Stanley 150 (both spellings one firm, the latest counts): (100 + 120 + 150) / 3
        val heute = s.first { it.monateZurueck == 0 }
        assertEquals(123.3333, heute.mittel, 1e-3)
        assertEquals(3, heute.anzahl)
        // End of June: A 80 (10.5.), Morgan Stanley 90 (1.6.), B still without target: (80 + 90) / 2 = 85
        val juni = s.first { it.monateZurueck == 6 }
        assertEquals(85.0, juni.mittel, 1e-9)
        assertEquals(2, juni.anzahl)
        // End of December 2025: no firm with a target, no state
        assertTrue(s.none { it.monateZurueck == 12 })
    }

    @Test
    fun targetHistoryByFirmMergesSpellings() {
        val u = listOf(
            Urteil("Morgan Stanley", ms(2026, 12, 1), "Buy", "Buy", "main", 150.0),
            Urteil("morgan stanley", ms(2026, 6, 1), "Buy", "Buy", "main", 90.0),
            Urteil("Omega", ms(2026, 10, 5), "Buy", "Buy", "main", 120.0),
        )
        val g = KurszielVerlauf.ratingsByFirm(u)
        assertEquals(2, g.size)
        assertEquals("Morgan Stanley", g[0].first)
        assertEquals(listOf(150.0, 90.0), g[0].second.map { it.ziel })
    }

    @Test
    fun relativeTimeBoundaries() {
        fun r(ms: Long) = AnzeigeZustand.relativeToMean(ms)
        assertEquals(AnzeigeZustand.Alter.GERADE, r(59_999).alter)
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.MINUTEN, 1), r(60_000))
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.MINUTEN, 59), r(3_599_000))
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.STUNDEN, 1), r(3_600_000))
        assertEquals(AnzeigeZustand.Alter.GESTERN, r(86_400_000).alter)
        assertEquals(AnzeigeZustand.Relativ(AnzeigeZustand.Alter.TAGE, 2), r(172_800_000))
        assertEquals(AnzeigeZustand.Alter.GERADE, r(-5_000).alter)
    }

    @Test
    fun delayedErrorDisplay() {
        val v = AnzeigeZustand.Verzoegerung(180_000L, start = 0L)
        assertTrue(!v.isShown(179_999L))
        assertTrue(v.isShown(180_000L))
        v.markSuccess(200_000L)
        assertTrue(!v.isShown(300_000L))
        assertTrue(v.isShown(380_000L))
        assertEquals(AnzeigeZustand.Fehlerart.PAUSIERT, AnzeigeZustand.errorKind(false, false, true))
        assertEquals(AnzeigeZustand.Fehlerart.KEIN_NETZ, AnzeigeZustand.errorKind(true, true, true))
    }

    private fun ipo(deal: String, name: String, volumen: Double?, preis: String?, status: IpoKalender.Status) =
        IpoKalender.Angebot(deal, deal, name, "NASDAQ", preis, null, volumen, null, status)

    @Test
    fun ipoFilterBySizeAndType() {
        val a1 = ipo("A1", "Orion Acquisition Corp", 300e6, "10.00", IpoKalender.Status.ANGEKUENDIGT)
        val a2 = ipo("A2", "Neptun AG", 600e6, "20.00", IpoKalender.Status.ANGEKUENDIGT)
        val a3 = ipo("A3", "Mars Inc", 900e6, null, IpoKalender.Status.EINGEREICHT)
        val a4 = ipo("A4", "Venus Inc", 50e6, "8.00", IpoKalender.Status.ANGEKUENDIGT)
        val alle = listOf(a1, a2, a3, a4)
        // A3 is filed without a price: the amount is a placeholder and does not count as deal size
        assertEquals(listOf(a2), ListenAuswahl.upcomingIpos(alle, ListenAuswahl.Groesse.AB_500, ListenAuswahl.Typ.ALLE))
        assertEquals(listOf(a2, a3, a4), ListenAuswahl.upcomingIpos(alle, ListenAuswahl.Groesse.ALLE, ListenAuswahl.Typ.OHNE_SPAC))
        assertEquals(listOf(a1), ListenAuswahl.upcomingIpos(alle, ListenAuswahl.Groesse.ALLE, ListenAuswahl.Typ.NUR_SPAC))
        assertEquals(listOf(a2), ListenAuswahl.upcomingIpos(alle, ListenAuswahl.Groesse.AB_100, ListenAuswahl.Typ.OHNE_SPAC))
        assertEquals(alle, ListenAuswahl.upcomingIpos(alle, ListenAuswahl.Groesse.ALLE, ListenAuswahl.Typ.ALLE))
    }

    @Test
    fun recentlyUsedTools() {
        assertEquals("c,a,b", ListenAuswahl.rememberIt("a,b,c", "c"))
        assertEquals("e,d,c,b", ListenAuswahl.rememberIt("d,c,b,a", "e"))
        assertEquals(listOf("z", "x", "y"), ListenAuswahl.putInOrder(listOf("x", "y", "z"), listOf("z", "q")))
        assertEquals(listOf("x", "y"), ListenAuswahl.putInOrder(listOf("x", "y"), emptyList()))
    }

    @Test
    fun textKeysMatchInBothLanguages() {
        assertEquals(MarktDaten0812Texte.keyOf(true), MarktDaten0812Texte.keyOf(false))
        assertNotNull(MarktDaten0812Texte.text(true, "tr.STARK_AUF"))
        Trendregime.Regime.entries.forEach { assertTrue(MarktDaten0812Texte.text(true, "tr." + it.name).isNotBlank()) }
    }

    @Test
    fun heatmapSortingWithinSector() {
        val w = listOf(
            HeatmapSortierung.Wert("A", "A", 60.0, 1.0),
            HeatmapSortierung.Wert("B", "B", 30.0, -4.0),
            HeatmapSortierung.Wert("C", "C", 10.0, 5.0),
            HeatmapSortierung.Wert("D", "D", 5.0, null),
        )
        // Sum 105; contribution A 60 / 105 * 1 = 0.571; B 30 / 105 * -4 = -1.143; C 10 / 105 * 5 = 0.476
        assertEquals(listOf("A", "B", "C", "D"), HeatmapSortierung.sortHeatmapValues(w, HeatmapSortierung.Art.BOERSENWERT).map { it.symbol })
        assertEquals(listOf("C", "A"), HeatmapSortierung.sortHeatmapValues(w, HeatmapSortierung.Art.GEWINNER).map { it.symbol })
        assertEquals(listOf("B"), HeatmapSortierung.sortHeatmapValues(w, HeatmapSortierung.Art.VERLIERER).map { it.symbol })
        assertEquals(listOf("B", "A", "C"), HeatmapSortierung.sortHeatmapValues(w, HeatmapSortierung.Art.BEITRAG).map { it.symbol })
        assertEquals(-1.1429, HeatmapSortierung.contributionOf(w[1], 105.0), 1e-3)
    }

    private fun assetStub(name: String): String {
        val f = listOf("src/main/assets/$name", "app/src/main/assets/$name", "../app/src/main/assets/$name").map { java.io.File(it) }.first { it.exists() }
        return f.readText()
    }

    @Test
    fun quarterSelectionReadsRealIndexLists() {
        val sp = QuartalAuswahl.todaysTickers(assetStub("indizes/sp500_mitglieder.json"))
        val nd = QuartalAuswahl.todaysTickers(assetStub("indizes/ndx100_mitglieder.json"))
        assertTrue("S&P 500 hat ${sp.size} heutige Mitglieder", sp.size in 450..520)
        assertTrue("Nasdaq-100 hat ${nd.size} heutige Mitglieder", nd.size in 90..110)
        assertTrue("AAPL" in sp && "AAPL" in nd)
        assertEquals("BRK-B", QuartalAuswahl.norm("brk.b"))
    }

    @Test
    fun discoverGroupsAreInCatalog() {
        val katalog = assetStub("katalog.json")
        EntdeckenGruppen.GRUPPEN.forEach { g ->
            assertTrue(g.schluessel, g.symbole.size >= 4 && g.symbole.distinct().size == g.symbole.size)
            g.symbole.forEach { assertTrue("$it fehlt im Katalog", katalog.contains("\"s\":\"$it\"") || katalog.contains("\"s\": \"$it\"")) }
            assertTrue(MarktDaten0812Texte.text(true, "ent." + g.schluessel).isNotBlank())
        }
    }
}
