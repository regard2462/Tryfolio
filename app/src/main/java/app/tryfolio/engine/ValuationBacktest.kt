package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs

// Look back at the valuation models: what would the fair value of the stock page have been on an earlier day, calculated only with what was known on that
// day? The models are the real ones (Bewertungsmodelle085.evaluate), here only their input is built for the past:
//  - financial reports from the SEC as they had been filed by then. If a figure was corrected later, the version of that time counts.
//  - prices, dividends and beta up to that day, interest rate of that day.
//  - share counts, earnings per share, prices and dividends on today's share basis (splits), so that they fit together.
// Not available for the past and therefore missing: analysts' estimates (forward P/E, expected growth) and the industry P/E. The models that need them do not
// calculate or fall back to past growth. So this measures the core of the valuation, not every number of today's page.
// Statistics are in ValuationBacktestStats, fetching is in the tool :desktop:valuationBacktest.
object ValuationBacktest {

    // Annual reports that the page shows at most
    const val MAX_YEARS = 10

    // A share count from the cover page counts if it is close to the average count of the income statement. Companies with several share classes often state
    // only one of them on the cover page.
    val SHARE_COUNT_MATCH = 0.7..1.4

    private const val BETA_MONTHS = 60
    private const val BETA_MIN_MONTHS = 24
    private const val YIELD_QUARTERS = 20
    private const val LYNCH_YEARS = 4

    // ------------------------------------------------------------ Reports as known on a day

    // Concepts for the annual figures, in order of priority. Those of the quarterly series are in Historie078.BEGRIFFE_US.
    private val SHORT_INVESTMENTS = listOf("ShortTermInvestments", "MarketableSecuritiesCurrent", "AvailableForSaleSecuritiesCurrent", "AvailableForSaleSecuritiesDebtSecuritiesCurrent")
    private val TOTAL_DEBT = listOf("LongTermDebt", "LongTermDebtAndCapitalLeaseObligationsIncludingCurrentMaturities")
    private val LONG_DEBT = listOf("LongTermDebtNoncurrent", "LongTermDebtAndCapitalLeaseObligations")
    private val CURRENT_DEBT = listOf("LongTermDebtCurrent", "LongTermDebtAndCapitalLeaseObligationsCurrent")
    private val SHORT_BORROWINGS = listOf("ShortTermBorrowings", "CommercialPaper")
    private val DIVIDENDS = listOf("PaymentsOfDividendsCommonStock", "PaymentsOfDividends")
    private val BUYBACKS = listOf("PaymentsForRepurchaseOfCommonStock")
    private val NEW_SHARES = listOf("ProceedsFromIssuanceOfCommonStock", "ProceedsFromStockOptionsExercised")
    private val EQUITY_WITH_MINORITIES = listOf("StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest", "StockholdersEquity")
    private val INTANGIBLES = listOf("IntangibleAssetsNetExcludingGoodwill", "FiniteLivedIntangibleAssetsNet")
    private val RECEIVABLES = listOf("AccountsReceivableNetCurrent", "ReceivablesNetCurrent")
    private val OVERHEAD = listOf("SellingGeneralAndAdministrativeExpense")
    private val RESEARCH = listOf("ResearchAndDevelopmentExpense", "ResearchAndDevelopmentExpenseExcludingAcquiredInProcessCost")
    private const val COVER_SHARES = "EntityCommonStockSharesOutstanding"

    private val B = Historie078.BEGRIFFE_US

    private val CONCEPTS: Set<String> = buildSet {
        listOf(
            B.eps, B.umsatz, B.cashflow, B.ebit, B.abschreibung, B.aktienLaufend, B.schulden, B.kasse, B.eigenkapital, B.investition, B.gewinn,
            B.aktienVerguetung, B.zinsaufwand, B.vorSteuern, B.gesamtkosten, B.steuer,
            SHORT_INVESTMENTS, TOTAL_DEBT, LONG_DEBT, CURRENT_DEBT, SHORT_BORROWINGS, DIVIDENDS, BUYBACKS, NEW_SHARES, EQUITY_WITH_MINORITIES, INTANGIBLES,
            RECEIVABLES, OVERHEAD, RESEARCH,
            listOf(
                COVER_SHARES, "Assets", "Liabilities", "AssetsCurrent", "LiabilitiesCurrent", "GrossProfit", "RetainedEarningsAccumulatedDeficit",
                "PropertyPlantAndEquipmentNet", "InventoryNet", "Goodwill",
            ),
        ).forEach { addAll(it) }
    }

    // All reports of a company (JSON companyfacts of the SEC), every filed version of every figure
    class Reports(val name: String, private val facts: Map<String, List<Historie078.Fakt>>) {
        // Days on which something was filed, ascending
        val filingDays: LongArray = facts.values.flatten().map { it.eingereicht }.distinct().sorted().toLongArray()

        // Together with the reports of the predecessor (new holding company with its own CIK, e.g. Alphabet and Google)
        fun withPredecessor(p: Reports): Reports = Reports(name, (facts.keys + p.facts.keys).associateWith { facts[it].orEmpty() + p.facts[it].orEmpty() })

        // The figures of a concept as known on the day: only filed ones, per period the latest version of them. erst is the first filing of the period.
        // annualOnly: only from annual reports (some companies also state rolling twelve months in the quarterly ones).
        fun knownOn(concept: String, day: Long, annualOnly: Boolean = false): List<Historie078.Fakt> {
            val all = facts[concept] ?: return emptyList()
            val latest = LinkedHashMap<Pair<Long?, Long>, Historie078.Fakt>()
            for (f in all) {
                if (f.eingereicht > day || f.ende > day || (annualOnly && !XbrlFassung.isAnnualForm(f.form))) continue
                val key = f.start to f.ende
                val old = latest[key]
                latest[key] = when {
                    old == null -> f
                    f.eingereicht >= old.eingereicht -> Historie078.Fakt(f.start, f.ende, f.wert, f.eingereicht, f.form, f.fp, f.accn, minOf(old.erst, f.eingereicht))
                    else -> Historie078.Fakt(old.start, old.ende, old.wert, old.eingereicht, old.form, old.fp, old.accn, minOf(old.erst, f.eingereicht))
                }
            }
            return latest.values.sortedBy { it.ende }
        }
    }

    // null if the text is no companyfacts file. Only figures in US dollars: prices are in dollars too.
    fun parseReports(text: String): Reports? {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val spaces = root["facts"] as? JsonObject ?: return null
        val out = HashMap<String, List<Historie078.Fakt>>()
        for (space in listOf("us-gaap", "dei")) {
            for ((concept, body) in (spaces[space] as? JsonObject).orEmpty()) {
                if (concept !in CONCEPTS) continue
                val units = (body as? JsonObject)?.get("units") as? JsonObject ?: continue
                val list = listOf("USD", "USD/shares", "shares").firstNotNullOfOrNull { units[it] as? JsonArray } ?: continue
                out[concept] = list.mapNotNull { e ->
                    val o = e as? JsonObject ?: return@mapNotNull null
                    fun s(k: String) = (o[k] as? JsonPrimitive)?.content
                    Historie078.Fakt(
                        s("start")?.let { FinderRueckblick.dayOf(it) }, s("end")?.let { FinderRueckblick.dayOf(it) } ?: return@mapNotNull null,
                        s("val")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null, s("filed")?.let { FinderRueckblick.dayOf(it) } ?: return@mapNotNull null,
                        s("form").orEmpty(), s("fp").orEmpty(), s("accn").orEmpty(),
                    )
                }
            }
        }
        return Reports((root["entityName"] as? JsonPrimitive)?.content.orEmpty(), out)
    }

    private fun isYear(f: Historie078.Fakt): Boolean = f.start != null && f.ende - f.start in 350L..380L

    // Annual reports as known on the day, oldest first, in the form in which the page gives them to the models
    fun yearsOn(r: Reports, day: Long, splits: List<Splits.Split>): List<Qualitaet.Jahr> {
        // Per period end the first concept with a value
        fun flow(concepts: List<String>): Map<Long, Historie078.Fakt> =
            XbrlFassung.mergeByPriority(*concepts.map { c -> r.knownOn(c, day, true).filter { isYear(it) }.associateBy { it.ende } }.toTypedArray())
        fun balance(concepts: List<String>): Map<Long, Historie078.Fakt> =
            XbrlFassung.mergeByPriority(*concepts.map { c -> r.knownOn(c, day, true).filter { it.start == null }.associateBy { it.ende } }.toTypedArray())
        val profit = flow(B.gewinn)
        val revenue = flow(B.umsatz)
        val operating = flow(B.ebit)
        val preTax = flow(B.vorSteuern)
        val interest = flow(B.zinsaufwand)
        val tax = flow(B.steuer)
        val cashFlow = flow(B.cashflow)
        val invest = flow(B.investition)
        val depreciation = flow(B.abschreibung)
        val dilutedShares = flow(B.aktienLaufend)
        val eps = flow(B.eps)
        val dividends = flow(DIVIDENDS)
        val buybacks = flow(BUYBACKS)
        val newShares = flow(NEW_SHARES)
        val stockPay = flow(B.aktienVerguetung)
        val gross = flow(listOf("GrossProfit"))
        val overhead = flow(OVERHEAD)
        val research = flow(RESEARCH)
        val assets = balance(listOf("Assets"))
        val liabilities = balance(listOf("Liabilities"))
        val equityAll = balance(EQUITY_WITH_MINORITIES)
        val equity = balance(B.eigenkapital)
        val currentAssets = balance(listOf("AssetsCurrent"))
        val currentLiabilities = balance(listOf("LiabilitiesCurrent"))
        val retained = balance(listOf("RetainedEarningsAccumulatedDeficit"))
        val cash = balance(B.kasse)
        val shortInvestments = balance(SHORT_INVESTMENTS)
        val totalDebt = balance(TOTAL_DEBT)
        val longDebt = balance(LONG_DEBT)
        val currentDebt = balance(CURRENT_DEBT)
        val borrowings = balance(SHORT_BORROWINGS)
        val property = balance(listOf("PropertyPlantAndEquipmentNet"))
        val receivables = balance(RECEIVABLES)
        val inventory = balance(listOf("InventoryNet"))
        val goodwill = balance(listOf("Goodwill"))
        val intangibles = balance(INTANGIBLES)
        return (profit.keys + revenue.keys).sorted().takeLast(MAX_YEARS).map { end ->
            fun Map<Long, Historie078.Fakt>.at(): Double? = this[end]?.wert
            val a = assets.at()
            val l = liabilities.at() ?: a?.let { x -> equityAll.at()?.let { x - it } }
            val shortDebt = listOfNotNull(currentDebt.at(), borrowings.at()).takeIf { it.isNotEmpty() }?.sum()
            val debt = totalDebt.at()?.let { it + (borrowings.at() ?: 0.0) } ?: longDebt.at()?.let { it + (shortDebt ?: 0.0) } ?: shortDebt
            val cf = cashFlow.at()
            val capex = invest.at()?.let { abs(it) }
            val pre = preTax.at()
            val int = interest.at()?.let { abs(it) }
            val ca = currentAssets.at()
            val cl = currentLiabilities.at()
            Qualitaet.Jahr(
                ende = FinderRueckblick.dateOf(end), waehrung = "USD", nettogewinn = profit.at(), bilanzsumme = a, cashflow = cf, langfristSchulden = longDebt.at() ?: totalDebt.at(),
                umlaufvermoegen = ca, kurzfristSchulden = cl,
                aktien = dilutedShares[end]?.let { it.wert * FinderRueckblick.cumulativeSplitFactor(splits, it.eingereicht) },
                bruttogewinn = gross.at(), umsatz = revenue.at(), betriebskapital = if (ca != null && cl != null) ca - cl else null, gewinnruecklagen = retained.at(),
                // Without an operating result: result before tax plus interest, as in the history bands
                ebit = operating.at() ?: if (pre != null && int != null) pre + int else null,
                verbindlichkeiten = l, zinsaufwand = int, steuersatz = tax.at()?.let { t -> pre?.takeIf { it > 0.0 }?.let { Bewertungsmodelle085.effectiveTaxRate(t, it) } },
                capex = capex, freierCashflow = if (cf != null && capex != null) cf - capex else null,
                gewinnJeAktie = eps[end]?.let { it.wert / FinderRueckblick.cumulativeSplitFactor(splits, it.eingereicht) },
                sachanlagen = property.at(), gesamtschulden = debt, kasse = cash.at()?.let { it + (shortInvestments.at() ?: 0.0) },
                forderungen = receivables.at(), abschreibungen = depreciation.at()?.let { abs(it) }, vertriebVerwaltung = overhead.at(), kurzfristFinanzschulden = shortDebt,
                forschung = research.at(), rueckkauf = buybacks.at()?.let { abs(it) }, dividenden = dividends.at()?.let { abs(it) }, betriebsergebnis = operating.at(),
                vorraete = inventory.at(), eigenkapitalStamm = equity.at(), sachBuchwert = equity.at()?.let { it - (goodwill.at() ?: 0.0) - (intangibles.at() ?: 0.0) },
                nettogewinnStamm = profit.at(), vorsteuergewinn = pre, aktienVerguetung = stockPay.at()?.let { abs(it) },
                nettoRueckkauf = buybacks.at()?.let { abs(it) - abs(newShares.at() ?: 0.0) },
            )
        }
    }

    // Reference dates with twelve-month figures for the history bands, the same calculation as on the page
    fun basesOn(r: Reports, day: Long, splits: List<Splits.Split>): List<Historie078.Basis> = runBlocking {
        Historie078.buildSecHistory({ space, concept, _ -> if (space == Rechnungslegung.NAMENSRAUM_IFRS) emptyList() else r.knownOn(concept, day) }, splits)
    }?.basen.orEmpty()

    // ------------------------------------------------------------ Company and market

    class Company(
        val symbol: String, val sector: String, val industry: String,
        // Closing prices and dividends per share as Yahoo states them today (adjusted for splits), oldest first
        val prices: List<Candle>, val dividends: List<MarketApi.DividendEvent>, val splits: List<Splits.Split>, val reports: Reports,
    ) {
        val withDividends: List<Candle> by lazy { totalReturn(prices, dividends) }
    }

    // index: S&P 500, rate: yield of ten-year US bonds in percent
    class Market(val index: List<Candle>, val rate: List<Candle>)

    // Price series with reinvested dividends (dividend at the closing price of the ex-date)
    // Hand calculation: 100, then 99 with a dividend of 1 (100 in total), then 108.9: 100, 100, 110.
    fun totalReturn(prices: List<Candle>, dividends: List<MarketApi.DividendEvent>): List<Candle> {
        if (prices.isEmpty()) return prices
        val events = dividends.map { FinderRueckblick.dayOf(it.exDate) to it.amount }.filter { it.second > 0.0 && it.second.isFinite() }.sortedBy { it.first }
        var next = events.indexOfFirst { it.first > FinderRueckblick.dayOf(prices.first().t) }.let { if (it < 0) events.size else it }
        val out = ArrayList<Candle>(prices.size)
        var value = prices.first().close
        out += prices.first()
        for (i in 1 until prices.size) {
            val day = FinderRueckblick.dayOf(prices[i].t)
            var paid = 0.0
            while (next < events.size && events[next].first <= day) paid += events[next++].second
            value *= (prices[i].close + paid) / prices[i - 1].close
            out += Candle(prices[i].t, value, value, value, value)
        }
        return out
    }

    // Beta from monthly returns of the last five years against the index; null with less than two years
    fun betaOn(prices: List<Candle>, index: List<Candle>, day: Long): Double? {
        val end = LocalDate.ofEpochDay(day)
        val levels = (0..BETA_MONTHS).map { m ->
            val d = end.minusMonths(m.toLong()).toEpochDay()
            FinderRueckblick.priceOn(prices, d) to FinderRueckblick.priceOn(index, d)
        }
        val pairs = levels.zipWithNext().mapNotNull { (new, old) ->
            val a = new.first ?: return@mapNotNull null
            val b = old.first ?: return@mapNotNull null
            val c = new.second ?: return@mapNotNull null
            val d = old.second ?: return@mapNotNull null
            (a / b - 1.0) to (c / d - 1.0)
        }
        if (pairs.size < BETA_MIN_MONTHS) return null
        val ma = pairs.sumOf { it.first } / pairs.size
        val mb = pairs.sumOf { it.second } / pairs.size
        val variance = pairs.sumOf { (it.second - mb) * (it.second - mb) }
        return if (variance > 0.0) pairs.sumOf { (it.first - ma) * (it.second - mb) } / variance else null
    }

    private fun paidWithinYear(dividends: List<MarketApi.DividendEvent>, day: Long): Double =
        dividends.sumOf { d -> FinderRueckblick.dayOf(d.exDate).let { if (it in (day - 364)..day) d.amount else 0.0 } }

    // Share count: cover page of the latest report, if it matches the average count of the income statement, otherwise the latter
    private fun shareCountOn(c: Company, day: Long): Double? {
        fun last(concept: String): Double? = c.reports.knownOn(concept, day).lastOrNull { it.wert > 0.0 }
            ?.let { it.wert * FinderRueckblick.cumulativeSplitFactor(c.splits, it.eingereicht) }
        val cover = last(COVER_SHARES)
        val average = last(B.aktienLaufend.first())
        return if (cover != null && average != null && cover / average !in SHARE_COUNT_MATCH) average else cover ?: average
    }

    // ------------------------------------------------------------ Input of the models

    // What a report date yields does not change until the next filing: years and reference dates are kept per filing state
    class Memo {
        internal var filings = -1
        internal var years: List<Qualitaet.Jahr> = emptyList()
        internal var bases: List<Historie078.Basis> = emptyList()
    }

    // null without a price on the day or without a recent annual report
    fun inputOn(c: Company, market: Market, day: Long, memo: Memo = Memo()): Bewertungsmodelle.Eingabe? {
        val price = FinderRueckblick.priceOn(c.prices, day) ?: return null
        val rate = FinderRueckblick.priceOn(market.rate, day) ?: return null
        val filings = c.reports.filingDays.count { it <= day }
        if (filings != memo.filings) {
            memo.years = yearsOn(c.reports, day, c.splits)
            memo.bases = basesOn(c.reports, day, c.splits)
            memo.filings = filings
        }
        val last = memo.years.lastOrNull() ?: return null
        if (day - (FinderRueckblick.dayOf(last.ende) ?: return null) > FinderRueckblick.ABSCHLUSS_ALTER_TAGE) return null
        val prices = c.prices.subList(0, FinderRueckblick.untilDayOf(c.prices, day) + 1)
        val now = Historie078.basisOn(memo.bases, day)
        val years = memo.years.dropLast(1) + last.copy(cashflowLaufend = now?.cashflow, freierCashflowLaufend = now?.fcf)
        val shares = shareCountOn(c, day) ?: last.aktien
        val eps = now?.eps ?: last.gewinnJeAktie
        val equity = now?.eigenkapital ?: last.eigenkapitalStamm
        val paid = paidWithinYear(c.dividends, day)
        val until = c.dividends.filter { FinderRueckblick.dayOf(it.exDate) <= day }
        val dayMs = day * FinderRueckblick.TAG_MS
        val yields = (0 until YIELD_QUARTERS).mapNotNull { q ->
            val d = LocalDate.ofEpochDay(day).minusMonths(3L * q).toEpochDay()
            FinderRueckblick.priceOn(c.prices, d)?.let { paidWithinYear(c.dividends, d) / it * 100.0 }
        }
        val cap = shares?.let { it * price }
        // As on the page: a series whose share count does not fit the company is no good for the multiples
        val bases = memo.bases.takeIf { Historie078.isShareCountConsistent(it, shares) }.orEmpty()
        val bandBases = bases.ifEmpty { Historie078.basesFromYears(memo.years) }
        val bands = Historie078.Art.entries.mapNotNull { kind ->
            val today = bandBases.lastOrNull { Historie078.valuationMultiple(kind, it, price) != null }?.let { Historie078.valuationMultiple(kind, it, price) }
            (Historie078.historyOf(kind, bandBases, prices, 1.0, price, today)?.spanne ?: Historie078.spreadOf(Historie078.seriesOf(kind, bandBases, prices, 1.0), today))
                ?.let { kind to it }
        }.toMap()
        return Bewertungsmodelle.Eingabe(
            gattung = Bewertungsmodelle.stockCategory(c.sector, c.industry), kurs = price, kgv = eps?.takeIf { it > 0.0 }?.let { price / it }, verlust = (eps ?: 0.0) < 0.0,
            jahre = years, aktien = shares, kasse = last.kasse, schulden = last.gesamtschulden,
            ekRendite = equity?.takeIf { it > 0.0 }?.let { eq -> eps?.let { e -> shares?.let { e * it / eq * 100.0 } } }, buchwertJeAktie = null,
            dividendenrendite = paid / price * 100.0,
            ausschuettung = Bewertungsmodelle.stablePayout(eps?.takeIf { it > 0.0 }?.let { paid / it * 100.0 } ?: 0.0, years),
            dividendenrendite5J = if (yields.isEmpty()) 0.0 else yields.average(), beta = betaOn(c.prices, market.index, day), risikofrei = rate, anleihezins = rate,
            lynch = LynchTyp.computeFrom(
                LynchTyp.Eingabe(
                    years.takeLast(LYNCH_YEARS).mapNotNull { it.nettogewinn }, years.takeLast(LYNCH_YEARS).mapNotNull { it.umsatz }.filter { it > 0.0 }, paid / price * 100.0,
                    if (cap != null && equity != null && equity > 0.0) cap / equity else 0.0, BullBear.isCyclical(c.sector, c.industry),
                    last.gesamtschulden?.let { d -> equity?.takeIf { it > 0.0 }?.let { d / it * 100.0 } },
                ),
            ),
            kursHistorie = prices, dividendeJeAktie = paid, sektor = c.sector, branche = c.industry, umsatzTtm = now?.umsatz, ebitTtm = now?.ebit,
            zinsQuelle = Kapitalkosten.ZinsQuelle.US_RENDITE, ebitdaBasen = bases, ebitdaBasenSec = bases.isNotEmpty(),
            dividendenJahre = if (until.isEmpty()) null else Bewertungsmodelle090Paket4.consecutiveYears(until.map { it.exDate }, dayMs),
            dividendenWachstumSeite = if (until.isEmpty()) null else Analysis.dividends(until, dayMs, ZoneOffset.UTC).growth, historie = bands, berichtInDollar = 1.0,
        )
    }

    // ------------------------------------------------------------ Result per company and day

    // One valued stock on one day. models: value per share of every counting model within the plausible band. returns: total return after n months (0.1 = 10 %),
    // null while the period is still open.
    class Observation(
        val symbol: String, val price: Double, val fair: Double?, val plainMedian: Double?, val earningsYield: Double?, val models: Map<String, Double>,
        val rating: Bewertungsmodelle.Einstufung?, val uncertainty: ValuationFamilies.Uncertainty?, val returns: Map<Int, Double?>,
    )

    // The models that came in with the combination by families; the plain median of before did without them
    val NEW_MODELS = setOf(Bewertungsmodelle085.Modell.GROWTH_FADE.name)

    fun observe(c: Company, market: Market, day: Long, today: Long, horizons: List<Int>, memo: Memo = Memo()): Observation? {
        val e = inputOn(c, market, day, memo) ?: return null
        val price = e.kurs ?: return null
        val result = Bewertungsmodelle085.evaluate(e, null, false)
        val models = result.zaehlendeBasis.filter { it.modell.gesamt && it.anwendbar }.mapNotNull { r -> r.wertJeAktie?.let { r.modell.name to it } }.toMap() +
            result.zaehlendeErweiterung.mapNotNull { r -> r.wertJeAktie?.let { r.modell.name to it } }
        val before = models.filter { (k, v) -> k !in NEW_MODELS && v > 0.0 && v.isFinite() }.values.sorted()
        val combined = result.gesamt?.combined
        return Observation(
            c.symbol, price, result.gesamt?.median, before.takeIf { it.size >= Bewertungsmodelle.SPANNE_MIN_MODELLE }?.let { Bewertungsmodelle.median(it) },
            if (e.verlust) Historie078.basisOn(e.ebitdaBasen, day)?.eps?.let { it / price } else e.kgv?.let { 1.0 / it }, models.filterValues { it > 0.0 && it.isFinite() },
            result.gesamt?.einstufung, combined?.let { ValuationFamilies.uncertainty(result.anzahl, it.families.size, it.spread) },
            horizons.associateWith { FinderRueckblick.yieldOf(c.withDividends, day, it, today) },
        )
    }
}
