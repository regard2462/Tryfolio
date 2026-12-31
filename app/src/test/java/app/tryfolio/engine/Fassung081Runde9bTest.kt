package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lang
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.engine.Quellenrang.Datenart
import app.tryfolio.engine.Quellenrang.Q
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.Runde9bTexte
import app.tryfolio.market.KursQuelle
import app.tryfolio.market.KursQuellenKette
import app.tryfolio.market.MarketApi
import app.tryfolio.market.Schaltbar
import app.tryfolio.ui.Fmt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// round 9b (Analytics, tools, stock finder): texts of both languages, dollar signs in the tools, source of the price history in
// the image export, marks and index comparison of the portfolio curve, result in percent, rule by remaining term, target fields and money slider.
class Fassung081Runde9bTest {
    // from 0.84 Yahoo is a source requiring consent and counts as off without consent; otherwise the chain does not ask it
    private val zustimmungVorher = Quellenwahl.consentSources().map { it.schluessel }.toSet()
    @org.junit.Before fun grantConsent() { Quellenwahl.setConsents(zustimmungVorher) }


    @After
    fun navigateBack() {
        Fmt.stufe = 0
        Fmt.usdJeEuro = 0.0
        I18n.lang = Lang.DE
        Runde9bLogik.clearHistorySources()
        Quellenwahl.setConsents(emptySet())
        Quellenstand.resetState()
    }

    // ------------------------------------------------------------ Texts

    @Test fun textsHaveBothLanguagesAndNoDashes() {
        assertEquals(Runde9bTexte.keyOf(true), Runde9bTexte.keyOf(false))
        for (k in Runde9bTexte.keyOf(true)) for (de in listOf(true, false)) {
            val t = Runde9bTexte.text(de, k)
            assertTrue("$k $de", t.isNotBlank())
            assertFalse("$k: Gedankenstrich", t.contains("–") || t.contains("—"))
            assertFalse("$k: Signale", t.contains("Signale"))
        }
        assertEquals("", Runde9bTexte.text(true, "gibt.es.nicht"))
        assertEquals("Trefferquote und Gewinnfaktor erscheinen ab 5 Verkäufen, bisher 3.", Runde9bTexte.text(true, "vk.ab", "5", "3"))
        assertEquals("Hit rate and profit factor appear from 5 sales, so far 3.", Runde9bTexte.text(false, "vk.ab", "5", "3"))
        // every diversify choice and every direction has its sentence
        for (k in listOf("GLEICH", "RISIKO", "LAENDER", "BRANCHEN", "MAX5", "MAX10", "MAX20")) assertTrue(k, Runde9bTexte.text(true, "div.$k").isNotBlank())
        for (f in listOf("ZINS", "DOLLAR")) for (r in listOf("1", "-1")) assertTrue("$f $r", Runde9bTexte.text(true, "rich.$f.$r").isNotBlank())
    }

    // ------------------------------------------------------------ dollar signs in the tools (addendum 2)

    @Test fun pricesInToolsShowDollarSign() {
        I18n.lang = Lang.DE
        assertEquals("141,30 $", Fmt.price(141.30, "$").replace(' ', ' '))
        assertEquals("1.234,50 $", Fmt.price(1234.5, "$").replace(' ', ' '))
        assertEquals("0,3500 $", Fmt.priceWithDecimals(0.35, "$", 4).replace(' ', ' '))
        I18n.lang = Lang.EN
        assertEquals("$141.30", Fmt.price(141.30, "$"))
        // the three tools call Fmt.price and Fmt.priceWithDecimals with the sign, not with „USD“
        val ui = listOf("src/main/java/app/tryfolio/ui", "app/src/main/java/app/tryfolio/ui", "../app/src/main/java/app/tryfolio/ui").map { File(it) }.first { it.isDirectory }
        for (name in listOf("AuffaelligeTool.kt", "StillhalterTool.kt", "StufenTool.kt")) {
            val text = File(ui, name).readText()
            assertFalse("$name: Preis mit USD", Regex("""Fmt\.price(Stellen)?\([^)]*"USD"""").containsMatchIn(text))
            assertTrue("$name: Preis mit Dollarzeichen", text.contains("\"$\""))
        }
    }

    // ------------------------------------------------------------ source of the price history in the image export (addendum 3)

    @Test fun chartNamesHistorySource() {
        // without further data the main source
        assertEquals("Yahoo Finance", Runde9bLogik.chartSourceLabel(null, null, "AAPL", false, true))
        assertEquals("Yahoo Finance", Runde9bLogik.chartSourceLabel(null, "NasdaqGS", "AAPL", false, true))
        // a fallback source that delivered the history
        assertEquals("Finnhub", Runde9bLogik.chartSourceLabel(Q.FINNHUB, null, "AAPL", false, true))
        assertEquals("Twelve Data", Runde9bLogik.chartSourceLabel(Q.TWELVE, "Yahoo", "AAPL", false, false))
        // crypto: the source of the price (Quote.exchange) if the tier has several providers
        assertEquals("Kraken", Runde9bLogik.chartSourceLabel(null, "Kraken", "BTC-EUR", false, true))
        // exchange behind the ticker
        assertEquals("Moskauer Börse", Runde9bLogik.chartSourceLabel(null, null, "MOEX:GAZP", false, true))
        assertEquals("Moscow Exchange", Runde9bLogik.chartSourceLabel(null, null, "MOEX:GAZP", false, false))
        // own price file fills gaps: stands behind it
        assertEquals("Yahoo Finance, Eigene Kursdatei", Runde9bLogik.chartSourceLabel(Q.YAHOO, null, "AAPL", true, true))
        assertEquals("Yahoo Finance, Own price file", Runde9bLogik.chartSourceLabel(null, null, "AAPL", true, false))
        // unknown identifier: fallback to the main source
        assertEquals("Yahoo Finance", Runde9bLogik.chartSourceLabel("gibtEsNicht", null, "AAPL", false, true))
    }

    @Test fun chainRemembersWhichTierDeliveredHistory() = runBlocking {
        class Stufe(val kerzen: List<Candle>) : KursQuelle {
            override val praefix = ""
            override val waehrung = ""
            override suspend fun pricesOf(kennungen: List<String>): Map<String, Quote> = emptyMap()
            override suspend fun candlesFor(kennung: String, range: String, interval: String) = Series(kerzen)
            override suspend fun candlesInRange(kennung: String, vonMs: Long, bisMs: Long, interval: String) = Series(kerzen)
            override suspend fun dividendsOf(kennung: String): List<MarketApi.DividendEvent> = emptyList()
            override suspend fun splits(kennung: String): List<Splits.Split> = emptyList()
            override suspend fun suche(text: String): List<MarketApi.SearchHit> = emptyList()
            override suspend fun exchangeRates(): Map<String, Double> = emptyMap()
        }
        val leer = Stufe(emptyList())
        val voll = Stufe(listOf(Candle(1L, 10.0, 11.0, 9.0, 10.5)))
        val kette = KursQuellenKette(
            listOf(Schaltbar(listOf(Q.YAHOO), leer, false), Schaltbar(listOf(Q.FINNHUB), voll)),
            listOf(listOf(Q.YAHOO), listOf(Q.FINNHUB)), Datenart.HISTORIE_TAGE,
        )
        Runde9bLogik.clearHistorySources()
        assertNull(Runde9bLogik.historySource("AAPL", false))
        assertEquals(1, kette.candlesFor("AAPL", "1y", "1d").candles.size)
        assertEquals(Q.FINNHUB, Runde9bLogik.historySource("AAPL", false))
        // minute candles are a different data type and do not carry the source
        assertNull(Runde9bLogik.historySource("AAPL", true))
        // if the first tier delivers, it is shown
        val kette2 = KursQuellenKette(listOf(Schaltbar(listOf(Q.YAHOO), voll, false)), listOf(listOf(Q.YAHOO)), Datenart.HISTORIE_TAGE)
        kette2.candlesInRange("MSFT", 0L, 10L, "1d")
        assertEquals(Q.YAHOO, Runde9bLogik.historySource("MSFT", false))
        assertNotNull(Runde9bLogik.chartSourceLabel(Runde9bLogik.historySource("MSFT", false), null, "MSFT", false, true))
    }

    // ------------------------------------------------------------ portfolio curve: marks and daily line (1402, 1407)

    @Test fun ticksPerQuarterHourInFirstDaysElseDaily() {
        val jetzt = 1_800_000_000_000L
        val a = jetzt - 3_600_000L
        // two trades in the same quarter hour: the same mark; half an hour later: a different one
        assertEquals(Runde9bLogik.markerSlot(a, jetzt), Runde9bLogik.markerSlot(a + 60_000L, jetzt))
        assertTrue(Runde9bLogik.markerSlot(a, jetzt) != Runde9bLogik.markerSlot(a + 30 * 60_000L, jetzt))
        // older than seven days: grouped by day
        assertEquals(-1L, Runde9bLogik.markerSlot(jetzt - 8 * 86_400_000L, jetzt))
    }

    @Test fun markBeforeFirstPointSitsOnFirstPoint() {
        val t0 = 1_000_000L
        val t1 = 5_000_000L
        assertEquals(2_000_000L, Runde9bLogik.timeOfMarker(2_000_000L, t0, t1))
        // buy at 14:30, first point of the curve at 14:34
        assertEquals(t0, Runde9bLogik.timeOfMarker(t0 - 4 * 60_000L, t0, t1))
        // more than two hours before or after the end: no mark
        assertNull(Runde9bLogik.timeOfMarker(t0 - 3 * 3_600_000L, t0, t1))
        assertNull(Runde9bLogik.timeOfMarker(t1 + 1L, t0, t1))
    }

    @Test fun dayRowDistinguishesDayWithPurchase() {
        assertEquals("dv.tagKauf", Runde9bLogik.dayHeaderKey(500.0))
        assertEquals("dv.tagGanz", Runde9bLogik.dayHeaderKey(0.0))
        for (k in listOf("dv.tagKauf", "dv.tagGanz")) assertTrue(Runde9bTexte.text(true, k).startsWith("Ganzer Tag"))
    }

    // ------------------------------------------------------------ Index comparison (1403, 1409, 1415)

    @Test fun resultInPercentAgainstInvestedMoney() {
        // values of the tester: invested 7,334.42 $
        assertEquals(-0.56, Runde9bLogik.resultPercent(7293.57, 7334.42)!!, 0.005)
        assertEquals(-0.16, Runde9bLogik.resultPercent(7322.96, 7334.42)!!, 0.005)
        assertEquals(0.74, Runde9bLogik.resultPercent(7388.81, 7334.42)!!, 0.005)
        assertEquals(0.04, Runde9bLogik.resultPercent(7337.02, 7334.42)!!, 0.005)
        assertNull(Runde9bLogik.resultPercent(100.0, 0.0))
        assertNull(Runde9bLogik.resultPercent(Double.NaN, 100.0))
    }

    @Test fun annualRateOverWholeTimeScalesLateMoney() {
        // the error before 9b: 100 at the start, 900 after two thirds of the time, at the end 990 (one percent loss). The internal rate over the whole
        // time shows about two and a half times; the result against the money invested is correct
        val t = 90L * 86_400_000L
        val flows = listOf(PortfolioTools.Flow(0L, 100.0, "A"), PortfolioTools.Flow(t * 2 / 3, 900.0, "A"))
        val irr = PortfolioTools.moneyWeighted(flows, 990.0, t, t.toDouble())!! * 100
        val einfach = Runde9bLogik.resultPercent(990.0, 1000.0)!!
        assertEquals(-1.0, einfach, 1e-9)
        assertTrue("$irr", kotlin.math.abs(irr) > 2.0 * kotlin.math.abs(einfach))
    }

    @Test fun tieIsNeitherAheadNorBehindIndex() {
        assertTrue(Runde9bLogik.isTie(0.0))
        assertTrue(Runde9bLogik.isTie(0.04))
        assertTrue(Runde9bLogik.isTie(-0.04))
        assertFalse(Runde9bLogik.isTie(0.06))
        assertFalse(Runde9bLogik.isTie(-0.06))
    }

    @Test fun comparisonLineReachesCurrentPrice() {
        val jetzt = 1_000_000_000L
        val reihe = listOf((jetzt - 20 * 60_000L) to 100.0, (jetzt - 19 * 60_000L) to 101.0)
        // exchange open, price one minute ago: appends
        val neu = Runde9bLogik.seriesWithLivePoint(reihe, 102.0, jetzt - 60_000L, jetzt, true)
        assertEquals(3, neu.size)
        assertEquals(102.0, neu.last().second, 0.0)
        // exchange closed, no price, price older than the series, series far back, wrong price: stays
        assertTrue(Runde9bLogik.seriesWithLivePoint(reihe, 102.0, jetzt, jetzt, false) === reihe)
        assertTrue(Runde9bLogik.seriesWithLivePoint(reihe, 0.0, jetzt, jetzt, true) === reihe)
        assertTrue(Runde9bLogik.seriesWithLivePoint(reihe, 102.0, jetzt - 30 * 60_000L, jetzt, true) === reihe)
        assertTrue(Runde9bLogik.seriesWithLivePoint(reihe, 102.0, jetzt + 3 * 3_600_000L, jetzt + 3 * 3_600_000L, true) === reihe)
        assertTrue(Runde9bLogik.seriesWithLivePoint(reihe, 150.0, jetzt, jetzt, true) === reihe)
    }

    @Test fun fineCandleAppliesWithItsOpen() {
        val c = Candle(1L, 100.0, 105.0, 99.0, 104.0)
        assertEquals(100.0, Runde9bLogik.candleAsPricePoint(c).close, 0.0)
        assertEquals(104.0, Runde9bLogik.candleAsPricePoint(Candle(1L, 0.0, 105.0, 99.0, 104.0)).close, 0.0)
    }

    // ------------------------------------------------------------ Analytics (1411, 1413)

    @Test fun calculationStartForYoungPortfolioOrMissingBookings() {
        val tag = 86_400_000L
        val jetzt = 100 * tag
        assertEquals(5L, Runde9bLogik.calculationStart(5L, jetzt - tag, jetzt))
        assertEquals(jetzt - tag, Runde9bLogik.calculationStart(null, jetzt - tag, jetzt))
        assertNull(Runde9bLogik.calculationStart(null, jetzt - 40 * tag, jetzt))
        assertNull(Runde9bLogik.calculationStart(null, 0L, jetzt))
    }

    @Test fun volatilityOnlyFromTwentyDays() {
        val tag = 86_400_000L
        assertFalse(Runde9bLogik.hasEnoughDays(0L, 40 * 60_000L))
        assertFalse(Runde9bLogik.hasEnoughDays(0L, 19 * tag))
        assertTrue(Runde9bLogik.hasEnoughDays(0L, 20 * tag))
    }

    @Test fun soldOptionNamesUnderlyingAndExpiry() {
        assertEquals("Verkauft  GameStop Put 24,50 $  04. Dez.", Runde9bLogik.optionDisplayName("Verkauft", "GameStop", "Put 24,50 $", "04. Dez."))
        assertEquals("Verkauft  Put 24,50 $", Runde9bLogik.optionDisplayName("Verkauft", null, "Put 24,50 $", null))
        assertEquals("Verkauft  Put 24,50 $", Runde9bLogik.optionDisplayName("Verkauft", " ", "Put 24,50 $", ""))
    }

    @Test fun holdingPeriodUnderOneDay() {
        assertTrue(Runde9bLogik.isUnderOneDay(0.0))
        assertTrue(Runde9bLogik.isUnderOneDay(0.4))
        assertFalse(Runde9bLogik.isUnderOneDay(0.6))
        assertFalse(Runde9bLogik.isUnderOneDay(3.0))
    }

    @Test fun ordersDuringPortfolioSetupAreOnlyANote() {
        val t0 = 1_700_000_000_000L
        fun tx(i: Int) = Transaction(id = "o$i", ts = t0 + i * 60_000L, type = TxType.BUY, title = "X", qty = 1.0, price = 10.0, symbol = "X", key = "X")
        val h = Anlegerprofil.evaluate((0 until 15).map { tx(it) }, t0 + 3_600_000L).first { it.merkmal == Anlegerprofil.Merkmal.HAEUFIGKEIT }
        assertEquals(DepotCheck.Stufe.HINWEIS, h.stufe)
        assertEquals(15, h.zahl)
        assertTrue(h.wert2 < 1.0)
        // after two months the rate applies again with its traffic light
        val spaeter = Anlegerprofil.evaluate((0 until 15).map { tx(it) }, t0 + 60L * 86_400_000L).first { it.merkmal == Anlegerprofil.Merkmal.HAEUFIGKEIT }
        assertTrue(spaeter.wert2 >= 1.0)
        assertTrue(spaeter.stufe != DepotCheck.Stufe.HINWEIS)
    }

    // ------------------------------------------------------------ reallocation, target fields, money slider (1505, 1522)

    @Test fun targetFieldShowsOneDecimal() {
        assertEquals("6,6", Runde9bLogik.numberAsInput(6.6000000000000005, ','))
        assertEquals("26,7", Runde9bLogik.numberAsInput(26.65236051502146, ','))
        assertEquals("16,5", Runde9bLogik.numberAsInput(16.480686695278973, ','))
        assertEquals("53.4", Runde9bLogik.numberAsInput(53.400000000000006, '.'))
        assertEquals("10", Runde9bLogik.numberAsInput(10.0, ','))
        assertEquals("10", Runde9bLogik.numberAsInput(9.96, ','))
        assertEquals("", Runde9bLogik.numberAsInput(Double.NaN, ','))
    }

    @Test fun testPortfolioAmountWithDecimalComma() {
        assertEquals("1059,01", Runde9bLogik.amountInputText(1059.01, ','))
        assertEquals("1000", Runde9bLogik.amountInputText(1000.0, ','))
        assertEquals("504.25", Runde9bLogik.amountInputText(504.25, '.'))
        assertEquals("0,05", Runde9bLogik.amountInputText(0.05, ','))
    }

    @Test fun moneySlidersRoundInDisplayCurrency() {
        assertEquals(100.0, Runde9bLogik.snapToStep(98.0, 25.0), 0.0)
        assertEquals(125.0, Runde9bLogik.snapToStep(113.0, 25.0), 0.0)
        assertEquals(7.5, Runde9bLogik.snapToStep(7.5, 0.0), 0.0)
        // 100 $ into euros and back: the slider is at 100 again
        Fmt.stufe = 1
        Fmt.usdJeEuro = 1.0976
        assertTrue(Fmt.inUsd)
        val euro = Fmt.eurosFromInput(100.0)
        assertEquals(100.0, Fmt.eurosToInput(euro), 1e-9)
        assertEquals("100 $", Fmt.rounded(Fmt.eurosToInput(euro), 0).replace(' ', ' '))
    }

    // ------------------------------------------------------------ foreign currency, factors (1512, 1520)

    @Test fun forexPairCountsAsForeignCurrencyInCrashTest() {
        // home dollar: the pair EUR/USD is a euro holding, so entirely foreign
        val paar = Runde9bLogik.currencyDistribution("EURUSD=X", "USD", "USD") { null }
        assertEquals(1.0, Waehrungsschock.foreignShare(paar, "USD"), 1e-9)
        // a stock in dollars stays domestic, a euro stock is foreign
        assertEquals(0.0, Waehrungsschock.foreignShare(Runde9bLogik.currencyDistribution("NVDA", "USD", "USD") { null }, "USD"), 1e-9)
        assertEquals(1.0, Waehrungsschock.foreignShare(Runde9bLogik.currencyDistribution("NVD.DE", "EUR", "USD") { null }, "USD"), 1e-9)
    }

    @Test fun factorsWithLowFitOrHugeLoadingsAreUncertain() {
        // USA 5Y: 74 % explained, loadings between -1 and +1
        assertFalse(Runde9bLogik.isFactorUncertain(0.74, listOf(1.15, 0.18, -0.69, 0.08, -0.10), listOf(0.4, 0.5, 0.6, 0.7, 0.5)))
        // world: 21 % explained, size +9.16 with a range of 12.8
        assertTrue(Runde9bLogik.isFactorUncertain(0.21, listOf(1.53, 9.16, 7.59, 2.99), listOf(3.5, 12.8, 9.0, 5.0)))
        assertTrue(Runde9bLogik.isFactorUncertain(0.8, listOf(0.5, 4.0), listOf(1.0, 1.0)))
        assertTrue(Runde9bLogik.isFactorUncertain(0.8, listOf(0.5, 1.0), listOf(1.0, 6.5)))
    }

    // ------------------------------------------------------------ withdrawal plan: rule by remaining term (1523)

    @Test fun remainingTermWithTaxDoesNotRunEmpty() {
        val steuer = Entnahmeplan.Steuer(satz = 0.26, teilfreistellung = 0.3, pauschbetrag = 0.0, gewinnanteil = 0.5)
        val plan = Entnahmeplan.Plan(100_000.0, 0.0, 4, 1.0, 0.0, Entnahmeplan.Regel.RESTLAUFZEIT, steuer = steuer)
        val folge = Entnahmeplan.Folge(DoubleArray(4), DoubleArray(4), DoubleArray(4))
        val l = Entnahmeplan.runOnce(plan, folge)
        // in the last year everything goes out, less arrives after tax, but the money did not run out
        assertNull(l.leerIm)
        assertTrue(l.entnahmen.last() > 0.0)
        // with a floor it counts: 50 % of 40,000 are 20,000, the dwindling pension is no longer enough in the last year
        val knapp = Entnahmeplan.runOnce(plan.copy(entnahme = 40_000.0, untergrenze = 0.5, vermoegen = 50_000.0, steuer = null), folge)
        assertNotNull(knapp.leerIm)
        // fixed withdrawal without money stays empty
        assertEquals(9, Entnahmeplan.runOnce(Entnahmeplan.Plan(100.0, 11.0, 10, 1.0, 0.0), Entnahmeplan.Folge(DoubleArray(10), DoubleArray(10), DoubleArray(10))).leerIm)
    }
}
