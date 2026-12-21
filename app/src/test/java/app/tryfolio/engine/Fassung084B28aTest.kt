package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Position
import app.tryfolio.data.Quote
import app.tryfolio.data.Side
import app.tryfolio.data.TxType
import app.tryfolio.market.MarketApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// B28 part 1: calculation cases for the fixed findings of the calculation model check 0.84
class Fassung084B28aTest {

    // ------------------------------------------------------------ no. 3 PDF import foreign currency

    private fun dkb(kurszeile: String, extra: String = "") = BrokerPdfImport.parseText(
        listOf(
            "Deutsche Kreditbank AG",
            "Wertpapierabrechnung Kauf",
            "Ausfuehrungstag: 07.05.2026",
            "Wertpapierbezeichnung: Microsoft Corp.",
            "ISIN: US5949181045",
            "Stueck: 10",
            kurszeile,
            extra,
        ).joinToString("\n"),
    )

    @Test
    fun pdfForeignCurrencyIsConvertedToEuro() {
        val a = dkb("Ausfuehrungskurs: USD 200,00")!!
        assertEquals("USD", a.waehrung)
        val z = BrokerPdfImport.toImportRow(a, mapOf("USD" to 1.10))
        // 200 USD at 1.10 USD per euro = 181.82 EUR, 10 shares = 1818.18 EUR
        assertEquals(200.0 / 1.10, z.preis!!, 1e-9)
        assertEquals(-2000.0 / 1.10, z.betrag, 1e-9)
        assertFalse(BrokerPdfImport.isRateMissing(a, mapOf("USD" to 1.10)))
    }

    @Test
    fun pdfForeignCurrencyWithoutRateReportsMissing() {
        val a = dkb("Ausfuehrungskurs: USD 200,00")!!
        assertTrue(BrokerPdfImport.isRateMissing(a, emptyMap()))
        // without rate the amount stays unchanged (as in the file imports) and is reported
        assertEquals(-2000.0, BrokerPdfImport.toImportRow(a, emptyMap()).betrag, 1e-9)
    }

    @Test
    fun pdfEuroStatementStaysUnchanged() {
        val a = dkb("Ausfuehrungskurs: 200,00 EUR")!!
        val z = BrokerPdfImport.toImportRow(a, mapOf("USD" to 1.10))
        assertEquals(200.0, z.preis!!, 1e-9)
        assertEquals(-2000.0, z.betrag, 1e-9)
    }

    @Test
    fun pdfForeignCurrencyFeeIsConverted() {
        val a = dkb("Ausfuehrungskurs: USD 200,00", "Entgelt: USD 11,00\nFremdkostenzuschlag: 1,00 EUR")!!
        assertEquals(1.0, a.gebuehr, 1e-9)
        assertEquals(11.0, a.gebuehrFremd["USD"]!!, 1e-9)
        val z = BrokerPdfImport.toImportRow(a, mapOf("USD" to 1.10))
        assertEquals(-(1.0 + 11.0 / 1.10), z.gebuehr, 1e-9)
    }

    @Test
    fun pdfPricePatternDoesNotMatchFxRate() {
        // forex rate stands before the execution price and must not be read as price
        val a = dkb("Devisenkurs: 1,1000\nAusfuehrungskurs: USD 200,00")!!
        assertEquals(200.0, a.kurs, 1e-9)
        assertEquals("USD", a.waehrung)
    }

    // ------------------------------------------------------------ no. 4 parsePdfAmount thousands separator

    @Test
    fun parseNumberThousandsDotWithoutComma() {
        assertEquals(1000.0, BrokerPdfImport.parsePdfAmount("1.000")!!, 1e-9)
        assertEquals(10000.0, BrokerPdfImport.parsePdfAmount("10.000")!!, 1e-9)
        assertEquals(1234567.0, BrokerPdfImport.parsePdfAmount("1.234.567")!!, 1e-9)
        assertEquals(1000.5, BrokerPdfImport.parsePdfAmount("1.000,5")!!, 1e-9)
        assertEquals(0.5, BrokerPdfImport.parsePdfAmount("0.5")!!, 1e-9)
        assertEquals(12.25, BrokerPdfImport.parsePdfAmount("12.25")!!, 1e-9)
        assertEquals(12.5, BrokerPdfImport.parsePdfAmount("12,5")!!, 1e-9)
    }

    @Test
    fun pdfQuantityWithThousandsDot() {
        val a = BrokerPdfImport.parseText(
            listOf(
                "ING-DiBa AG",
                "Wertpapierabrechnung Kauf",
                "Schlusstag: 19.01.2026",
                "Wertpapierbezeichnung: Anleihe",
                "ISIN: DE0007164600",
                "Nominale: 10.000",
                "Kurs: 10,00 EUR",
            ).joinToString("\n"),
        )!!
        assertEquals(10000.0, a.stueck, 1e-9)
        val b = BrokerPdfImport.parseText(
            listOf(
                "Trade Republic Bank GmbH",
                "Wertpapierabrechnung Kauf",
                "Datum: 14.03.2026",
                "ISIN: US0378331005",
                "1.000 Stueck",
                "Kurs: 10,00 EUR",
            ).joinToString("\n"),
        )!!
        assertEquals(1000.0, b.stueck, 1e-9)
    }

    // ------------------------------------------------------------ no. 2 cost basis for orders

    private val t0 = 1_700_000_000_000L
    private val jetzt = t0 + 5L * 86_400_000L

    // lots 10 at 50 and 10 at 120
    private fun accountWithLot(limit: Double): Account {
        val lots = listOf(Lot(qty = 10.0, price = 50.0, ts = t0), Lot(qty = 10.0, price = 120.0, ts = t0 + 86_400_000L))
        val pos = Position(key = "TEST", symbol = "TEST", name = "Test", qty = 20.0, avgPrice = 85.0, openedAt = t0, lots = lots)
        val o = Order("o1", "TEST", "Test", "TEST", Side.SELL, OrderType.LIMIT, 10.0, limit, createdAt = t0 + 1000L)
        return Trading.placeOrder(Account(cash = 1000.0, positions = listOf(pos)), o)
    }

    @Test
    fun limitOrderUsesCostBasisSetting() {
        val quotes = mapOf("TEST" to Quote("TEST", price = 110.0, updatedAt = jetzt))
        // without bid-ask spread, otherwise the bid would be just below the limit
        val ohneSpanne = Trading.Spread(0.0, 0.0)
        val fifo = Trading.runOrders(accountWithLot(110.0), quotes, jetzt, spread = ohneSpanne, respectHours = false)
        val hifo = Trading.runOrders(accountWithLot(110.0), quotes, jetzt, spread = ohneSpanne, respectHours = false, kostenbasis = KostenbasisMethode.HIFO)
        assertEquals(OrderStatus.FILLED, hifo.orders.single().status)
        // FIFO: 1100 - 500 = 600, HIFO: 1100 - 1200 = -100
        assertEquals(600.0, fifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
        assertEquals(-100.0, hifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
        // the most expensive lot is gone, the cheap one remains
        assertEquals(50.0, hifo.positions.single().avgPrice, 1e-6)
    }

    @Test
    fun caughtUpOrderUsesCostBasisSetting() {
        val seit = t0 + 10_000L
        val reihe = mapOf("TEST" to Nachholen.Reihe(listOf(Candle(seit + 3_600_000L, 105.0, 112.0, 104.0, 108.0))))
        val a = accountWithLot(110.0).copy(letzterLauf = seit)
        val hifo = Nachholen.executePlan(a, seit, jetzt, reihe, respectHours = false, kostenbasis = KostenbasisMethode.HIFO)
        assertEquals(OrderStatus.FILLED, hifo.orders.single().status)
        val kurs = hifo.orders.single().executedPrice
        // HIFO books off the lot at 120, FIFO the one at 50
        assertEquals(10.0 * kurs - 1200.0, hifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
        val fifo = Nachholen.executePlan(a, seit, jetzt, reihe, respectHours = false)
        assertEquals(10.0 * kurs - 500.0, fifo.transactions.single { it.type == TxType.SELL }.realized, 1e-6)
    }

    @Test
    fun cashSettlementUsesCostBasisSetting() {
        val lots = listOf(Lot(qty = 10.0, price = 50.0, ts = t0), Lot(qty = 10.0, price = 120.0, ts = t0 + 86_400_000L))
        val pos = Position(key = "TEST", symbol = "TEST", name = "Test", qty = 20.0, avgPrice = 85.0, openedAt = t0, lots = lots)
        val a = Account(cash = -1000.0, positions = listOf(pos))
        val hifo = StillhalterDepot.settleStrategy(a, "TEST", 110.0, jetzt, 0.0, KostenbasisMethode.HIFO)
        val fifo = StillhalterDepot.settleStrategy(a, "TEST", 110.0, jetzt, 0.0)
        val vh = hifo.transactions.filter { it.type == TxType.SELL }
        val vf = fifo.transactions.filter { it.type == TxType.SELL }
        val rh = vh.first()
        val rf = vf.first()
        // first round same quantity, HIFO books off the most expensive lot, so less gain than FIFO
        assertEquals(rf.qty, rh.qty, 1e-9)
        assertTrue(rh.realized < rf.realized)
        assertEquals(rh.qty * 110.0 - rh.qty * 120.0, rh.realized, 1e-6)
    }

    // ------------------------------------------------------------ no. 1 Top 20: return per year up to today instead of up to the end of data

    private fun top20ReferenceDate(t: String, kauf: String) = FinderTop20.Stichtag(
        t = t, kauf = kauf, ph = "C", soll = 500, gem = 450, bew = 440, ana = 95, dat = listOf(90, 80, 95, 100),
        k = listOf("AAA", "BBB"), p = listOf(700, 700), b = listOf(70, 80, 50, 65, 70, 80, 50, 65),
        ik = listOf(100.0, 50.0), ks = 1000.0, km = 100.0, qp = listOf(1100, 1250), qs = listOf(1050, 1200),
    )

    private fun top20File(st: List<FinderTop20.Stichtag>) = FinderTop20.Datei(
        FinderTop20.Kopf(
            stand = "2026-11-24", bis = "2026-11-23", mitgliederStand = "2026-08-18",
            gewichte = mapOf("BEWERTUNG" to 25.0), bereiche = listOf("BEWERTUNG"),
            vergleich = mapOf("spx" to "^SP500TR", "msci" to "URTH"),
            vergleichEnde = mapOf("spx" to FinderTop20.Ende(1200.0, 600.0, "2026-11-23"), "msci" to FinderTop20.Ende(110.0, 110.0, "2026-11-23")),
            kostenKauf = 10.0, phasen = mapOf("B" to 0.7, "C" to 0.85),
            werte = mapOf("AAA" to FinderTop20.Ende(150.0, 120.0, "2026-11-23"), "BBB" to FinderTop20.Ende(50.0, 40.0, "2026-11-23")),
        ),
        st,
    )

    @Test
    fun top20EndsTodayOnlyWithLivePrice() {
        val d = top20File(emptyList())
        val bisTag = java.time.LocalDate.parse("2026-11-23").toEpochDay()
        val live = mapOf("^SP500TR" to 660.0)
        assertEquals("2026-11-23", FinderTop20Ansicht.effectiveEnd(d, emptyMap(), bisTag + 100))
        assertEquals("2027-03-03", FinderTop20Ansicht.effectiveEnd(d, live, bisTag + 100))
        // today not after the end of data: the end of data stays
        assertEquals("2026-11-23", FinderTop20Ansicht.effectiveEnd(d, live, bisTag - 1))
        assertTrue(FinderTop20Ansicht.isLiveValuation(d, live))
    }

    @Test
    fun top20PerYearComputesToTodayNotDataEnd() {
        val bisTag = java.time.LocalDate.parse("2026-11-23").toEpochDay()
        // buy exactly 366 days before the end of data, fetch 183 days after: 549 days holding period up to today
        val s = top20ReferenceDate("2025-10-31", java.time.LocalDate.ofEpochDay(bisTag - 366).toString())
        val ende = java.time.LocalDate.ofEpochDay(bisTag + 183).toString()
        val h = FinderTop20Ansicht.Heute(1.30, 1.10, 1.0)
        val jahre = 549 / 365.25
        val erwartet = (Math.pow(1.30, 1.0 / jahre) - 1.0) - (Math.pow(1.10, 1.0 / jahre) - 1.0)
        assertEquals(erwartet, FinderTop20Ansicht.differencePerYear(s, h, ende)!!, 1e-9)
        // computed up to the end of data the value would be clearly larger (holding period too short)
        val alt = FinderTop20Ansicht.differencePerYear(s, h, "2026-11-23")!!
        assertTrue(alt > erwartet + 0.01)
    }

    @Test
    fun top20YoungReferenceDateCountsToToday() {
        val bisTag = java.time.LocalDate.parse("2026-11-23").toEpochDay()
        // 300 days to the end of data, 400 days to today: only with the effective end is there a return per year
        val s = top20ReferenceDate("2026-01-31", java.time.LocalDate.ofEpochDay(bisTag - 300).toString())
        val h = mapOf(s.t to FinderTop20Ansicht.Heute(1.30, 1.10, 1.0))
        assertEquals(0, FinderTop20Ansicht.coreOf(listOf(s), h, "2026-11-23").anzahlProJahr)
        val ende = java.time.LocalDate.ofEpochDay(bisTag + 100).toString()
        assertEquals(1, FinderTop20Ansicht.coreOf(listOf(s), h, ende).anzahlProJahr)
    }

    // ------------------------------------------------------------ no. 6 valuation bands: split check

    private fun bandYear(ende: String, aktien: Double, umsatz: Double = 1_000.0, gewinn: Double = 150.0) = Qualitaet.Jahr(
        ende = ende, waehrung = "USD", nettogewinn = gewinn, bilanzsumme = 2_000.0, umsatz = umsatz, verbindlichkeiten = 1_200.0,
        aktien = aktien, ebit = 200.0, abschreibungen = 50.0, gesamtschulden = 400.0, kasse = 100.0,
    )

    private fun constantPrices(kurs: Double): List<Candle> {
        val l = ArrayList<Candle>()
        var d = LocalDate.of(2022, 1, 1)
        while (!d.isAfter(LocalDate.of(2026, 1, 1))) {
            l += Candle(d.toEpochDay() * 86_400_000L, kurs, kurs, kurs, kurs)
            d = d.plusDays(5)
        }
        return l
    }

    private fun weeklyValues(art: Historie078.Art, jahre: List<Qualitaet.Jahr>, aktienHeute: Double, splits: List<Splits.Split> = emptyList()): List<Double> =
        Historie078.returnGrid(art, Historie078.basesFromYears(jahre, splits, aktienHeute), constantPrices(20.0), 1.0).map { it.wert }

    @Test
    fun bandsAdjustShareCountAndEarningsForSplit() {
        // 4:1 split on 1.6.2022. The 2021 statement still names 100 shares (before split), that of 2022 400. The price is converted
        // to the split (constant 20). Real: price-to-sales 20 * 400 / 1000 = 8, P/E 20 / (150 / 400) = 53.3 over the whole period.
        val jahre = listOf(bandYear("2021-12-31", 100.0), bandYear("2022-12-31", 400.0))
        val split = listOf(Splits.Split(LocalDate.of(2022, 6, 1).toEpochDay() * 86_400_000L, 4.0, 1.0))
        val kuv = weeklyValues(Historie078.Art.KUV, jahre, 400.0, split)
        assertTrue(kuv.isNotEmpty())
        assertEquals(8.0, kuv.min(), 1e-9)
        assertEquals(8.0, kuv.max(), 1e-9)
        val kgv = weeklyValues(Historie078.Art.KGV, jahre, 400.0, split)
        assertEquals(20.0 / (150.0 / 400.0), kgv.min(), 1e-9)
        assertEquals(20.0 / (150.0 / 400.0), kgv.max(), 1e-9)
        // without split list the series jumps by a factor of 4 at the change of the statement
        val kuvOhne = weeklyValues(Historie078.Art.KUV, jahre, 400.0)
        assertEquals(2.0, kuvOhne.min(), 1e-9)
        assertEquals(8.0, kuvOhne.max(), 1e-9)
    }

    @Test
    fun bandsWithAdjustedShareCountStayUnchanged() {
        // both statements already name the shares after the split: no intervention
        val jahre = listOf(bandYear("2021-12-31", 400.0), bandYear("2022-12-31", 400.0))
        val split = listOf(Splits.Split(LocalDate.of(2022, 6, 1).toEpochDay() * 86_400_000L, 4.0, 1.0))
        val kuv = weeklyValues(Historie078.Art.KUV, jahre, 400.0, split)
        assertTrue(kuv.isNotEmpty())
        assertEquals(8.0, kuv.min(), 1e-9)
        assertEquals(8.0, kuv.max(), 1e-9)
    }

    // ------------------------------------------------------------ no. 5 prior-year quarter without fallback to the previous quarter

    @Test
    fun priorYearPeriodWithoutPriorQuarterIsNull() {
        // only four quarters (labels 1Q2025 to 4Q2025), revenue 10, 11, 10, 14: the previous quarter would be a wrong plus of 40 percent
        val q = listOf(
            MarketApi.FinPeriod("1Q2025", 0L, 10.0, 1.0),
            MarketApi.FinPeriod("2Q2025", 0L, 11.0, 1.0),
            MarketApi.FinPeriod("3Q2025", 0L, 10.0, 1.0),
            MarketApi.FinPeriod("4Q2025", 0L, 14.0, 1.0),
        )
        assertNull(FinanzAnalyse084.previousYearPeriod(q, quarterly = true))
        // annual view stays with the previous year
        assertEquals("3Q2025", FinanzAnalyse084.previousYearPeriod(q, quarterly = false)?.label)
    }

    @Test
    fun priorYearPeriodParsesDateLabel() {
        fun ms(iso: String) = LocalDate.parse(iso).toEpochDay() * 86_400_000L
        val q = listOf(
            MarketApi.FinPeriod("2024-09-30", ms("2024-09-30"), 100.0, 10.0),
            MarketApi.FinPeriod("2024-12-31", ms("2024-12-31"), 110.0, 11.0),
            MarketApi.FinPeriod("2025-03-31", ms("2025-03-31"), 120.0, 12.0),
            MarketApi.FinPeriod("2025-06-30", ms("2025-06-30"), 130.0, 13.0),
            MarketApi.FinPeriod("2025-09-30", ms("2025-09-30"), 140.0, 14.0),
        )
        assertEquals("2024-09-30", FinanzAnalyse084.previousYearPeriod(q, quarterly = true)?.label)
        // without a quarter about one year earlier: null instead of previous quarter
        assertNull(FinanzAnalyse084.previousYearPeriod(q.drop(1), quarterly = true))
    }

    // ------------------------------------------------------------ no. 10a PDF direction with footer text containing the opposite word

    private fun statementWithFooter(kopf: String, fuss: String) = BrokerPdfImport.parseText(
        listOf(
            "Scalable Capital Vermoegensverwaltung GmbH",
            kopf,
            "Handelstag: 02.04.2026",
            "Bezeichnung: iShares Core MSCI World",
            "ISIN: IE00B4L5Y983",
            "Anzahl: 25,00 Stk.",
            "Kurs: 92,15 EUR",
            "Ordergebuehr: 0,99 EUR",
            "Zeile 9", "Zeile 10", "Zeile 11", "Zeile 12", "Zeile 13", "Zeile 14", "Zeile 15", "Zeile 16",
            fuss,
        ).joinToString("\n"),
    )

    @Test
    fun savingsPlanWithSellInFooterStaysBuy() {
        // the header has only Sparplanausführung (no single word Kauf), the footer "Verkauf": previously that turned into a sale
        val b = statementWithFooter("Sparplanausführung", "Hinweis zum Verkauf: Steuerliche Behandlung bei Verkauf siehe Anlage")
        assertEquals(BrokerPdfImport.Richtung.KAUF, b!!.richtung)
    }

    @Test
    fun sellInHeaderWithBuyInFooterIsSale() {
        val a = statementWithFooter("Order executed: Sell", "Hinweis: Buy-Orders folgen derselben Regel")
        assertEquals(BrokerPdfImport.Richtung.VERKAUF, a!!.richtung)
    }

    @Test
    fun conflictingDirectionInHeaderStaysOpen() {
        assertNull(statementWithFooter("Wertpapierabrechnung Kauf und Verkauf", ""))
    }

    // ------------------------------------------------------------ no. 12 valuation bands: current after a loss

    @Test
    fun currentIsStaleWhenPeEndsAfterLoss() {
        // statement 2021 with profit (applies from 1.3.2022), statement mid-2025 with loss (applies from 29.8.2025): the P/E ends there,
        // the price continues until 2026. P/S continues.
        val jahre = listOf(bandYear("2021-12-31", 100.0), bandYear("2025-06-30", 100.0, gewinn = -50.0))
        val basen = Historie078.basesFromYears(jahre, emptyList(), 100.0)
        val kgv = Historie078.historyOf(Historie078.Art.KGV, basen, constantPrices(20.0), 1.0, 20.0, null)!!
        assertTrue(kgv.veraltet)
        val kuv = Historie078.historyOf(Historie078.Art.KUV, basen, constantPrices(20.0), 1.0, 20.0, null)!!
        assertFalse(kuv.veraltet)
    }

    @Test
    fun currentStaysCurrentWithProfitAtEnd() {
        val jahre = listOf(bandYear("2021-12-31", 100.0), bandYear("2025-06-30", 100.0))
        val basen = Historie078.basesFromYears(jahre, emptyList(), 100.0)
        assertFalse(Historie078.historyOf(Historie078.Art.KGV, basen, constantPrices(20.0), 1.0, 20.0, null)!!.veraltet)
    }

    // ------------------------------------------------------------ no. 7a withdrawal plan: highest withdrawal with income

    @Test
    fun maxWithdrawalWithPensionExceedingPortfolio() {
        // portfolio 20,000, pension 24,000 a year from age 65, 20 years without return and inflation. Up to 24,000 the portfolio takes nothing,
        // above that the rest: 20,000 / 20 = 1,000 per year, so the total withdrawal may rise to 25,000 (not only to 20,000).
        val folge = Entnahmeplan.Folge(DoubleArray(20), DoubleArray(20), DoubleArray(20))
        val plan = Entnahmeplan.Plan(
            vermoegen = 20_000.0, entnahme = 1_000.0, jahre = 20, aktienanteil = 1.0, kosten = 0.0,
            einkuenfte = listOf(Entnahmeplan.Einkunft("Rente", 24_000.0, 65)), startAlter = 65,
        )
        val h = Entnahmeplan.maxWithdrawal(listOf(folge), plan, 1.0)!!
        assertEquals(25_000.0, h, 1.0)
        // without income the cap stays at the assets: 20,000 spent in one year
        val ohne = Entnahmeplan.maxWithdrawal(listOf(folge), plan.copy(einkuenfte = emptyList(), jahre = 1), 1.0)!!
        assertEquals(20_000.0, ohne, 1.0)
    }

    // ------------------------------------------------------------ no. 8 withdrawal plan: Vorabpauschale in year-end euros

    @Test
    fun vorabpauschaleComputesBaseReturnInProfitUnit() {
        // 100,000 start, 1 year, inflation 10 percent, real return 20 percent, no withdrawal. Base rate 2.5 percent.
        // base income in year-end euros: 100,000 / 1.1 * 0.025 * 0.7 = 1,590.91 (not 1,750). Gain 29,090.91 does not cap.
        // partial exemption 30 percent, no saver's allowance: tax = 0.26375 * 1,590.91 * 0.7
        val folge = Entnahmeplan.Folge(doubleArrayOf(0.20), doubleArrayOf(0.0), doubleArrayOf(0.10))
        val st = Entnahmeplan.Steuer(0.26375, 0.30, 0.0, 0.0, vorabpauschale = true, basiszins = 0.025)
        val l = Entnahmeplan.runOnce(Entnahmeplan.Plan(100_000.0, 0.0, 1, 1.0, 0.0, steuer = st), folge)
        val erwartet = 0.26375 * (100_000.0 / 1.1 * 0.025 * 0.7) * 0.7
        assertEquals(erwartet, l.steuern, 1e-6)
        assertEquals(293.72, l.steuern, 0.01)
    }

    // ------------------------------------------------------------ no. 11 US liquidity: RRP with several operations per day

    @Test
    fun rrpTakesOvernightOperationInsteadOfFirstRow() {
        val json = """
            { "repo": { "operations": [
                { "operationDate": "2026-11-23", "operationType": "Reverse Repo", "term": "Term", "totalAmtAccepted": 0 },
                { "operationDate": "2026-11-23", "operationType": "Reverse Repo", "term": "Overnight", "totalAmtAccepted": 150000000000 },
                { "operationDate": "2026-11-20", "operationType": "Reverse Repo", "term": "Term", "totalAmtAccepted": 0 },
                { "operationDate": "2026-11-20", "operationType": "Reverse Repo", "term": "Overnight", "totalAmtAccepted": 200000000000 }
            ] } }
        """.trimIndent()
        val rrp = app.tryfolio.market.UsLiquiditaetApi.parseRrp(json)!!
        assertEquals("2026-11-23", rrp.datum)
        assertEquals(150.0, rrp.volumenMrd, 1e-9)
        assertEquals(-50.0, rrp.aenderungMrd!!, 1e-9)
    }

    @Test
    fun rrpWithoutTermFieldTakesLargestAmountPerDay() {
        val json = """
            { "repo": { "operations": [
                { "operationDate": "2026-11-23", "totalAmtAccepted": 0 },
                { "operationDate": "2026-11-23", "totalAmtAccepted": 150000000000 }
            ] } }
        """.trimIndent()
        val rrp = app.tryfolio.market.UsLiquiditaetApi.parseRrp(json)!!
        assertEquals(150.0, rrp.volumenMrd, 1e-9)
        assertNull(rrp.aenderungMrd)
    }

    // ------------------------------------------------------------ no. 14 unit of the balance sheet items in Beneish, DuPont and bands

    private val beneishVorjahr = Qualitaet.Jahr(
        ende = "2024-12-31", umsatz = 1000.0, forderungen = 100.0, bruttogewinn = 400.0, umlaufvermoegen = 500.0, sachanlagen = 300.0,
        bilanzsumme = 1000.0, abschreibungen = 50.0, vertriebVerwaltung = 200.0, langfristSchulden = 200.0, kurzfristSchulden = 200.0,
        kasse = 100.0, kurzfristFinanzschulden = 40.0, steuerschuld = 8.0,
    )
    private val beneishJahr = Qualitaet.Jahr(
        ende = "2025-12-31", umsatz = 1200.0, forderungen = 150.0, bruttogewinn = 450.0, umlaufvermoegen = 600.0, sachanlagen = 320.0,
        bilanzsumme = 1150.0, abschreibungen = 52.0, vertriebVerwaltung = 230.0, langfristSchulden = 220.0, kurzfristSchulden = 240.0,
        kasse = 110.0, kurzfristFinanzschulden = 50.0, steuerschuld = 10.0,
    )

    // as with SAP: revenue, gross profit, depreciation and selling costs in euros, the balance sheet in millions
    private fun mixedUnits(j: Qualitaet.Jahr) = j.copy(
        umsatz = j.umsatz!! * 1e6, bruttogewinn = j.bruttogewinn!! * 1e6, abschreibungen = j.abschreibungen!! * 1e6,
        vertriebVerwaltung = j.vertriebVerwaltung!! * 1e6,
    )

    @Test
    fun beneishNormalizesBalanceSheetUnit() {
        val richtig = Beneish.computeFrom(listOf(beneishVorjahr, beneishJahr))!!
        val gemischt = Beneish.computeFrom(listOf(mixedUnits(beneishVorjahr), mixedUnits(beneishJahr)))!!
        assertEquals(richtig.m, gemischt.m, 1e-9)
    }

    @Test
    fun dupontNormalizesBalanceSheetUnit() {
        val j = Qualitaet.Jahr(ende = "2025-12-31", waehrung = "EUR", umsatz = 1.2e9, nettogewinn = 1.5e8, bilanzsumme = 1_000.0, verbindlichkeiten = 600.0)
        val d = FinanzAnalyse084.dupontYears(listOf(j)).single()
        assertEquals(1.2, d.kapitalumschlag, 1e-9)
        assertEquals(2.5, d.finanzhebel, 1e-9)
        assertEquals(12.5, d.nettomargePct, 1e-9)
    }

    // ------------------------------------------------------------ no. 13 FIFO sorts by time

    @Test
    fun fifoTakesOldestLotEvenWithUnsortedInput() {
        val neu = Lot(qty = 10.0, price = 120.0, ts = t0 + 86_400_000L)
        val alt = Lot(qty = 10.0, price = 50.0, ts = t0)
        val ab = Posten.lotRemoval(listOf(neu, alt), 10.0, KostenbasisMethode.FIFO)
        assertEquals(500.0, ab.kosten, 1e-9)
        assertEquals(listOf(neu), ab.rest)
        // same time keeps the input order
        val a1 = Lot(qty = 5.0, price = 10.0, ts = t0)
        val a2 = Lot(qty = 5.0, price = 20.0, ts = t0)
        assertEquals(50.0, Posten.lotRemoval(listOf(a1, a2), 5.0, KostenbasisMethode.FIFO).kosten, 1e-9)
    }
}
