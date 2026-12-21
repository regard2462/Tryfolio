package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// Balance sheet quality from annual statements: Piotroski F-score (nine yes-no checks on earnings, debt and
// efficiency, Joseph Piotroski 2000) and Altman Z-score (closeness to insolvency from balance sheet ratios, Edward Altman: version
// of 1968 for listed manufacturers, Z'' for other companies). Neither fits banks, insurers and other financials,
// because their balance sheets are structured differently, and Altman does not fit real estate companies.
// Amounts in the reporting currency.
object Qualitaet {

    // Fields of the Yahoo endpoint ws/fundamentals-timeseries (annual values).
    val FELDER = listOf(
        "annualNetIncome", "annualTotalAssets", "annualOperatingCashFlow", "annualLongTermDebt", "annualCurrentAssets",
        "annualCurrentLiabilities", "annualOrdinarySharesNumber", "annualShareIssued", "annualGrossProfit", "annualTotalRevenue",
        // [08.12.] For some securities (Apple, Nvidia) Yahoo leaves total revenue empty but fills operating revenue
        "annualOperatingRevenue",
        "annualWorkingCapital", "annualRetainedEarnings", "annualEBIT", "annualOperatingIncome", "annualTotalLiabilitiesNetMinorityInterest",
        "annualInterestExpense", "annualTaxRateForCalcs", "annualInvestedCapital", "annualCapitalExpenditure", "annualFreeCashFlow",
        // Research and development, share buybacks
        "annualResearchAndDevelopment", "annualRepurchaseOfCapitalStock",
        // [0.83] Dividends paid (reported negative), first the total, otherwise common stock only
        "annualCashDividendsPaid", "annualCommonStockDividendPaid",
        "trailingOperatingCashFlow", "trailingFreeCashFlow", "annualDilutedEPS",
        "annualNetPPE", "annualTotalDebt", "annualCashCashEquivalentsAndShortTermInvestments", "annualCashAndCashEquivalents",
        // [0.78] Beneish M-score (Beneish.kt)
        "annualAccountsReceivable", "annualReceivables", "annualDepreciationAndAmortization", "annualSellingGeneralAndAdministration",
        "annualCurrentDebt", "annualIncomeTaxPayable",
        // [0.90] Montier C-score, Mohanram G-score: inventories, other current assets, gross property and equipment, selling and marketing expenses
        "annualInventory", "annualOtherCurrentAssets", "annualGrossPPE", "annualSellingAndMarketingExpense",
        // [0.90] Bank and net cash models (Bewertungsmodelle090): common shareholders' equity, tangible book value, equity effect
        // without retained earnings (counterpart of AOCI), earnings to common shareholders, securities (Kiyohara), pretax income and credit loss provision
        // (P/PPNR). Sample 15.12.2026: JPM, DBK.DE, ALV.DE, AAPL, 7203.T, 6758.T, SAP.DE four years each, the fields are only missing where they do not exist.
        "annualCommonStockEquity", "annualStockholdersEquity", "annualTangibleBookValue", "annualGainsLossesNotAffectingRetainedEarnings",
        "annualNetIncomeCommonStockholders", "annualAvailableForSaleSecurities", "annualInvestmentinFinancialAssets", "annualInvestmentsAndAdvances",
        "annualPretaxIncome", "annualCreditLossesProvision", "annualProvisionForLoanLeaseAndOtherLosses",
        // [0.90] Exxon reports no DepreciationAndAmortization, but ReconciledDepreciation (25.99 bn 2025): fallback for owner earnings, 10-cap, Beneish
        "annualReconciledDepreciation",
        // [0.90] Package 4: share-based compensation (SBC) and net issuance of stock (negative = net buyback). Sample 15.12.2026: SBC for AAPL, MSFT, KO,
        // CRM, F four years each, empty for JPM and BASF; NetCommonStockIssuance for all seven securities.
        "annualStockBasedCompensation", "annualNetCommonStockIssuance", "annualIssuanceOfCapitalStock",
        // [0.90] Tangible book value of the latest quarter (Allianz: 30.09.2026 with 41.6 instead of 44.1 bn EUR at year end): P/TBV and ROTCE use the current state
        "quarterlyTangibleBookValue",
        // [0.90] Altman Z with the latest quarter instead of the eleven-month-old annual statement (balance sheet items of the quarter, EBIT and revenue of the last twelve months)
        "quarterlyTotalAssets", "quarterlyTotalLiabilitiesNetMinorityInterest", "quarterlyCurrentAssets", "quarterlyCurrentLiabilities", "quarterlyRetainedEarnings",
        "trailingEBIT", "trailingTotalRevenue",
    )

    // One fiscal year; null where the figure is missing. Serializable for the stock finder's cache.
    @Serializable
    data class Jahr(
        val ende: String,
        val waehrung: String = "",
        val nettogewinn: Double? = null,
        val bilanzsumme: Double? = null,
        val cashflow: Double? = null,
        val langfristSchulden: Double? = null,
        val umlaufvermoegen: Double? = null,
        val kurzfristSchulden: Double? = null,
        val aktien: Double? = null,
        val bruttogewinn: Double? = null,
        val umsatz: Double? = null,
        val betriebskapital: Double? = null,
        val gewinnruecklagen: Double? = null,
        val ebit: Double? = null,
        val verbindlichkeiten: Double? = null,
        val zinsaufwand: Double? = null,
        val steuersatz: Double? = null,
        val investiertesKapital: Double? = null,
        val capex: Double? = null,
        val freierCashflow: Double? = null,
        // Operating cash flow of the last twelve months (type with prefix trailing), belongs to the latest year
        val cashflowLaufend: Double? = null,
        // Free cash flow of the last twelve months (operating cash flow minus capital expenditure, since 5.94)
        val freierCashflowLaufend: Double? = null,
        // Issued shares including treasury shares held (0.77); aktien are the shares outstanding
        val aktienAusgegeben: Double? = null,
        // Diluted earnings per share of the fiscal year (Yahoo usually restates it for later splits)
        val gewinnJeAktie: Double? = null,
        // [0.78] For the selection screens in the stock finder: net property and equipment, interest-bearing debt, cash including short-term investments
        val sachanlagen: Double? = null,
        val gesamtschulden: Double? = null,
        val kasse: Double? = null,
        // [0.78] For the Beneish M-score: trade receivables, depreciation (including that on
        // intangible assets), selling and administrative expenses, short-term financial debt, tax liabilities
        val forderungen: Double? = null,
        val abschreibungen: Double? = null,
        val vertriebVerwaltung: Double? = null,
        val kurzfristFinanzschulden: Double? = null,
        val steuerschuld: Double? = null,
        // Research and development expenses (positive), buyback of own shares (reported positive)
        val forschung: Double? = null,
        val rueckkauf: Double? = null,
        // [0.83] Dividends paid (positive)
        val dividenden: Double? = null,
        // [08.12.] Operating result (without interest and other income), where Yahoo reports it separately from EBIT; for the insights
        val betriebsergebnis: Double? = null,
        // [0.90] For Montier C-score and Mohanram G-score (Scores090): inventories, other current assets, property and equipment before
        // depreciation, selling and marketing expenses (approximation of advertising spend, Yahoo does not report it separately)
        val vorraete: Double? = null,
        val sonstigesUmlauf: Double? = null,
        val sachanlagenBrutto: Double? = null,
        val werbung: Double? = null,
        // [0.90] Common shareholders' equity (without preferred stock), tangible book value, equity effect without retained earnings (AOCI counterpart),
        // earnings to common shareholders, investment securities (AvailableForSale, otherwise InvestmentinFinancialAssets, otherwise InvestmentsAndAdvances),
        // pretax income and credit loss provision as expense (positive). Null where Yahoo does not report the field.
        val eigenkapitalStamm: Double? = null,
        val sachBuchwert: Double? = null,
        val aoci: Double? = null,
        val nettogewinnStamm: Double? = null,
        val wertpapiere: Double? = null,
        val vorsteuergewinn: Double? = null,
        val kreditvorsorge: Double? = null,
        // [0.90] Package 4: share-based compensation (positive) and net buyback of own shares (positive = buyback after deducting newly issued shares,
        // negative = net new shares). Null where Yahoo does not report the field.
        val aktienVerguetung: Double? = null,
        val nettoRueckkauf: Double? = null,
        // [0.90] Tangible book value of the latest quarter (belongs to the latest year, like the trailing cash flow); sachBuchwertQuartalAm: reference date "YYYY-MM-DD"
        val sachBuchwertQuartal: Double? = null,
        val sachBuchwertQuartalAm: String? = null,
        // [0.90] The balance sheet of the latest quarter (only if all five items are there for the same reference date): Altman Z calculates with it
        val quartal: Quartal? = null,
    )

    // Balance sheet items of the latest quarter; ebitTtm and umsatzTtm: values of the last twelve months (null: then those of the fiscal year apply)
    @Serializable
    data class Quartal(
        val ende: String, val bilanzsumme: Double, val verbindlichkeiten: Double, val umlaufvermoegen: Double, val kurzfristSchulden: Double,
        val gewinnruecklagen: Double, val ebitTtm: Double? = null, val umsatzTtm: Double? = null,
    )

    // The year with the items of the latest quarter, if there is one (Altman Z): balance sheet and retained earnings from the quarter, EBIT and revenue of the last twelve months
    fun withQuarter(j: Jahr): Jahr {
        val q = j.quartal ?: return j
        return j.copy(
            bilanzsumme = q.bilanzsumme, verbindlichkeiten = q.verbindlichkeiten, umlaufvermoegen = q.umlaufvermoegen, kurzfristSchulden = q.kurzfristSchulden,
            betriebskapital = null, gewinnruecklagen = q.gewinnruecklagen, ebit = q.ebitTtm ?: j.ebit, umsatz = q.umsatzTtm ?: j.umsatz, quartal = null,
        )
    }

    // Reads the response of ws/fundamentals-timeseries: per field a list of annual values with asOfDate and
    // reportedValue.raw (single entries can be null). Result sorted by year end, oldest first.
    fun readFrom(text: String): List<Jahr> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val ergebnis = ((wurzel["timeseries"] as? JsonObject)?.get("result") as? JsonArray).orEmpty()
        val werte = HashMap<String, HashMap<String, Double>>()
        val waehrung = HashMap<String, String>()
        // Values with prefix trailing (last twelve months) belong to no reference date: per type the latest state counts
        val laufend = HashMap<String, Pair<String, Double>>()
        for (e in ergebnis) {
            val o = e as? JsonObject ?: continue
            val typ = ((o["meta"] as? JsonObject)?.get("type") as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.content } ?: continue
            for (p in (o[typ] as? JsonArray).orEmpty()) {
                val po = p as? JsonObject ?: continue
                val datum = (po["asOfDate"] as? JsonPrimitive)?.content ?: continue
                val roh = ((po["reportedValue"] as? JsonObject)?.get("raw") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                if (!roh.isFinite()) continue
                if (typ.startsWith("trailing") || typ.startsWith("quarterly")) {
                    val alt = laufend[typ]
                    if (alt == null || datum > alt.first) laufend[typ] = datum to roh
                    continue
                }
                werte.getOrPut(datum) { HashMap() }[typ] = roh
                (po["currencyCode"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && typ != "annualOrdinarySharesNumber" && typ != "annualShareIssued" }
                    ?.let { waehrung[datum] = it }
            }
        }
        val jahre = werte.keys.sorted().map { d ->
            val f = werte.getValue(d)
            Jahr(
                ende = d, waehrung = waehrung[d].orEmpty(),
                nettogewinn = f["annualNetIncome"], bilanzsumme = f["annualTotalAssets"], cashflow = f["annualOperatingCashFlow"],
                langfristSchulden = f["annualLongTermDebt"], umlaufvermoegen = f["annualCurrentAssets"],
                kurzfristSchulden = f["annualCurrentLiabilities"], aktien = f["annualOrdinarySharesNumber"] ?: f["annualShareIssued"],
                bruttogewinn = f["annualGrossProfit"], umsatz = f["annualTotalRevenue"] ?: f["annualOperatingRevenue"], betriebskapital = f["annualWorkingCapital"],
                gewinnruecklagen = f["annualRetainedEarnings"], ebit = f["annualEBIT"] ?: f["annualOperatingIncome"], betriebsergebnis = f["annualOperatingIncome"],
                verbindlichkeiten = f["annualTotalLiabilitiesNetMinorityInterest"], zinsaufwand = f["annualInterestExpense"],
                steuersatz = f["annualTaxRateForCalcs"], investiertesKapital = f["annualInvestedCapital"], capex = f["annualCapitalExpenditure"],
                freierCashflow = f["annualFreeCashFlow"], aktienAusgegeben = f["annualShareIssued"], gewinnJeAktie = f["annualDilutedEPS"],
                sachanlagen = f["annualNetPPE"], gesamtschulden = f["annualTotalDebt"],
                kasse = f["annualCashCashEquivalentsAndShortTermInvestments"] ?: f["annualCashAndCashEquivalents"],
                forderungen = f["annualAccountsReceivable"] ?: f["annualReceivables"], abschreibungen = f["annualDepreciationAndAmortization"] ?: f["annualReconciledDepreciation"],
                vertriebVerwaltung = f["annualSellingGeneralAndAdministration"], kurzfristFinanzschulden = f["annualCurrentDebt"],
                steuerschuld = f["annualIncomeTaxPayable"],
                vorraete = f["annualInventory"], sonstigesUmlauf = f["annualOtherCurrentAssets"], sachanlagenBrutto = f["annualGrossPPE"],
                werbung = f["annualSellingAndMarketingExpense"]?.let { kotlin.math.abs(it) },
                eigenkapitalStamm = f["annualCommonStockEquity"] ?: f["annualStockholdersEquity"], sachBuchwert = f["annualTangibleBookValue"],
                aoci = f["annualGainsLossesNotAffectingRetainedEarnings"], nettogewinnStamm = f["annualNetIncomeCommonStockholders"],
                wertpapiere = f["annualAvailableForSaleSecurities"] ?: f["annualInvestmentinFinancialAssets"] ?: f["annualInvestmentsAndAdvances"],
                vorsteuergewinn = f["annualPretaxIncome"],
                // CreditLossesProvision is negative when it is an expense (JPM 2025: minus 14.24 bn), ProvisionForLoanLeaseAndOtherLosses positive
                kreditvorsorge = f["annualCreditLossesProvision"]?.let { -it } ?: f["annualProvisionForLoanLeaseAndOtherLosses"],
                forschung = f["annualResearchAndDevelopment"]?.let { kotlin.math.abs(it) },
                rueckkauf = f["annualRepurchaseOfCapitalStock"]?.let { kotlin.math.abs(it) },
                dividenden = (f["annualCashDividendsPaid"] ?: f["annualCommonStockDividendPaid"])?.let { kotlin.math.abs(it) },
                aktienVerguetung = f["annualStockBasedCompensation"]?.let { kotlin.math.abs(it) },
                // NetCommonStockIssuance is negative when more was bought back than issued (AAPL 2026: minus 86.4 bn); if it is missing: buyback minus issuance
                nettoRueckkauf = f["annualNetCommonStockIssuance"]?.let { -it }
                    ?: f["annualRepurchaseOfCapitalStock"]?.let { kotlin.math.abs(it) - (f["annualIssuanceOfCapitalStock"]?.let { a -> kotlin.math.abs(a) } ?: 0.0) },
            )
        }
        // Trailing cash flow belongs to the latest year, not to a reference date of its own
        val cf = laufend["trailingOperatingCashFlow"]
        val fcf = laufend["trailingFreeCashFlow"]
        val mitCf = if (jahre.isNotEmpty() && (cf != null || fcf != null))
            jahre.dropLast(1) + jahre.last().copy(cashflowLaufend = cf?.second, freierCashflowLaufend = fcf?.second) else jahre
        // Balance sheet of the latest quarter: all five items on the same reference date, newer than the fiscal year
        val qTa = laufend["quarterlyTotalAssets"]
        val quartal = qTa?.let { ta ->
            fun am(typ: String) = laufend[typ]?.takeIf { it.first == ta.first }?.second
            val tl = am("quarterlyTotalLiabilitiesNetMinorityInterest"); val ca = am("quarterlyCurrentAssets"); val cl = am("quarterlyCurrentLiabilities"); val re = am("quarterlyRetainedEarnings")
            if (jahre.isNotEmpty() && ta.first > jahre.last().ende && ta.second > 0.0 && tl != null && tl > 0.0 && ca != null && cl != null && re != null)
                Quartal(ta.first, ta.second, tl, ca, cl, re, laufend["trailingEBIT"]?.second, laufend["trailingTotalRevenue"]?.second?.takeIf { it > 0.0 })
            else null
        }
        val tbvQ = laufend["quarterlyTangibleBookValue"]
        val mitTbv = if (mitCf.isNotEmpty() && tbvQ != null && tbvQ.first > mitCf.last().ende && tbvQ.second > 0.0)
            mitCf.dropLast(1) + mitCf.last().copy(sachBuchwertQuartal = tbvQ.second, sachBuchwertQuartalAm = tbvQ.first) else mitCf
        return unitCorrected(if (quartal != null && mitTbv.isNotEmpty()) mitTbv.dropLast(1) + mitTbv.last().copy(quartal = quartal) else mitTbv)
    }

    // Balance sheet figures in millions or thousands instead of units (SAP: total assets 79.1 thousand instead of 79.1 bn).
    // Total assets more than 500 times below revenue or market value (Runde20.balanceScaleFactor) are brought to the unit of revenue with
    // 1,000 or 1,000,000, as is every balance sheet item that is in the same unit (at most 1.5 times the wrong
    // total assets). If no factor fits, total assets and liabilities are dropped. Applies on reading and in every calculation (also
    // for remembered years). The income figures of the last twelve months are already in the unit of revenue. boersenwert: in the reporting currency, optional.
    fun unitCorrected(jahre: List<Jahr>, boersenwert: Double? = null): List<Jahr> {
        val umsatzFallback = jahre.lastOrNull { (it.umsatz ?: 0.0) > 0.0 }?.umsatz
        var geaendert = false
        val neu = jahre.map { j ->
            val ta = j.bilanzsumme ?: return@map j
            val f = Runde20.balanceScaleFactor(ta, j.umsatz?.takeIf { it > 0.0 } ?: umsatzFallback, boersenwert) ?: run {
                geaendert = true
                return@map j.copy(bilanzsumme = null, verbindlichkeiten = null)
            }
            if (f == 1.0) return@map j
            geaendert = true
            val grenze = ta * 1.5
            fun g(x: Double?): Double? = if (x != null && kotlin.math.abs(x) <= grenze) x * f else x
            j.copy(
                bilanzsumme = ta * f, verbindlichkeiten = g(j.verbindlichkeiten), langfristSchulden = g(j.langfristSchulden),
                umlaufvermoegen = g(j.umlaufvermoegen), kurzfristSchulden = g(j.kurzfristSchulden), betriebskapital = g(j.betriebskapital),
                gewinnruecklagen = g(j.gewinnruecklagen), investiertesKapital = g(j.investiertesKapital), sachanlagen = g(j.sachanlagen),
                gesamtschulden = g(j.gesamtschulden), kasse = g(j.kasse), forderungen = g(j.forderungen),
                kurzfristFinanzschulden = g(j.kurzfristFinanzschulden), steuerschuld = g(j.steuerschuld),
                vorraete = g(j.vorraete), sonstigesUmlauf = g(j.sonstigesUmlauf), sachanlagenBrutto = g(j.sachanlagenBrutto),
                eigenkapitalStamm = g(j.eigenkapitalStamm), sachBuchwert = g(j.sachBuchwert), sachBuchwertQuartal = g(j.sachBuchwertQuartal), quartal = j.quartal?.let { q -> q.copy(bilanzsumme = q.bilanzsumme * f, verbindlichkeiten = q.verbindlichkeiten * f, umlaufvermoegen = q.umlaufvermoegen * f, kurzfristSchulden = q.kurzfristSchulden * f, gewinnruecklagen = q.gewinnruecklagen * f) }, aoci = g(j.aoci), wertpapiere = g(j.wertpapiere),
                aktienVerguetung = g(j.aktienVerguetung), nettoRueckkauf = g(j.nettoRueckkauf),
            )
        }
        return if (geaendert) neu else jahre
    }

    // Banks, insurers and financial service providers (sector and industry as at Yahoo).
    fun isExcludedByTemplate(sektor: String, branche: String): Boolean {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        return s.contains("financial") || listOf("bank", "insurance", "financial", "capital markets", "asset management", "credit services", "mortgage")
            .any { b.contains(it) }
    }

    // Piotroski

    enum class Punkt { RENDITE, CASHFLOW, RENDITE_STEIGT, CASHFLOW_UEBER_GEWINN, SCHULDEN_SINKEN, LIQUIDITAET_STEIGT, KEINE_NEUEN_AKTIEN, MARGE_STEIGT, UMSCHLAG_STEIGT }

    // One check: passed (null = not checkable), plus the value in the last and previous year for the justification.
    data class Pruefung(val punkt: Punkt, val erfuellt: Boolean?, val jetzt: Double? = null, val vorher: Double? = null)

    data class Piotroski(val jahr: String, val vorjahr: String, val pruefungen: List<Pruefung>) {
        val score: Int get() = pruefungen.count { it.erfuellt == true }
        val geprueft: Int get() = pruefungen.count { it.erfuellt != null }
    }

    // Leeway on the share count (0.77): up to half a percent more counts as unchanged. That much comes together through
    // employee programs and rounded figures without the company raising capital.
    const val AKTIEN_SPIELRAUM = 0.005

    private fun partOf(a: Double?, b: Double?): Double? = if (a != null && b != null && b != 0.0) a / b else null

    // Nine checks for the latest year against the previous year. Returns on total assets at the start of the year (i.e.
    // those of the previous year) if available, otherwise at year end. null with fewer than two years.
    fun piotroski(jahreRoh: List<Jahr>): Piotroski? {
        val jahre = unitCorrected(jahreRoh)
        if (jahre.size < 2) return null
        val j = jahre[jahre.size - 1]
        val v = jahre[jahre.size - 2]
        val vv = jahre.getOrNull(jahre.size - 3)
        val basis = v.bilanzsumme ?: j.bilanzsumme
        val basisVorher = vv?.bilanzsumme ?: v.bilanzsumme
        val roa = partOf(j.nettogewinn, basis)
        val roaVorher = partOf(v.nettogewinn, basisVorher)
        val cfoQuote = partOf(j.cashflow, basis)
        // Long-term debt per average total assets (Piotroski), without previous year total at year end
        fun meanOf(a: Double?, b: Double?) = if (a != null && b != null) (a + b) / 2 else a
        // [RM-7] A year without a figure for long-term debt does not count as debt-free: total debt without short-term
        // financial debt applies, otherwise the point is not checkable (no free point for a missing year)
        fun longTermDebt(x: Jahr): Double? = x.langfristSchulden ?: x.gesamtschulden?.let { g -> (g - (x.kurzfristFinanzschulden ?: 0.0)).coerceAtLeast(0.0) }
        val langJ = longTermDebt(j)
        val langV = longTermDebt(v)
        val hebel = langJ?.takeIf { j.bilanzsumme != null }?.let { partOf(it, meanOf(j.bilanzsumme, v.bilanzsumme)) }
        val hebelVorher = langV?.takeIf { v.bilanzsumme != null }?.let { partOf(it, meanOf(v.bilanzsumme, vv?.bilanzsumme)) }
        // Without a figure in one of the two years: not checkable
        val hebelPruefbar = langJ != null && langV != null
        val liq = partOf(j.umlaufvermoegen, j.kurzfristSchulden)
        val liqVorher = partOf(v.umlaufvermoegen, v.kurzfristSchulden)
        val marge = partOf(j.bruttogewinn, j.umsatz)
        val margeVorher = partOf(v.bruttogewinn, v.umsatz)
        val umschlag = partOf(j.umsatz, basis)
        val umschlagVorher = partOf(v.umsatz, basisVorher)
        fun isGreater(a: Double?, b: Double?): Boolean? = if (a != null && b != null) a > b else null
        // New shares: the issued shares are counted. The shares outstanding also rise when the company hands out
        // treasury shares (employee programs); that is no issuance of new shares. Without the figure in
        // both years the shares outstanding count.
        val ausgegeben = j.aktienAusgegeben != null && v.aktienAusgegeben != null
        val stueck = if (ausgegeben) j.aktienAusgegeben else j.aktien
        val stueckVorher = if (ausgegeben) v.aktienAusgegeben else v.aktien
        return Piotroski(
            j.ende, v.ende,
            listOf(
                Pruefung(Punkt.RENDITE, roa?.let { it > 0 }, roa),
                Pruefung(Punkt.CASHFLOW, j.cashflow?.let { it > 0 }, j.cashflow),
                Pruefung(Punkt.RENDITE_STEIGT, isGreater(roa, roaVorher), roa, roaVorher),
                Pruefung(Punkt.CASHFLOW_UEBER_GEWINN, isGreater(cfoQuote, roa), cfoQuote, roa),
                // Debt: decreased (without debt in both years the point counts as passed)
                Pruefung(Punkt.SCHULDEN_SINKEN, if (hebelPruefbar && hebel != null && hebelVorher != null) hebel < hebelVorher || (hebel == 0.0 && hebelVorher == 0.0) else null, hebel, hebelVorher),
                Pruefung(Punkt.LIQUIDITAET_STEIGT, isGreater(liq, liqVorher), liq, liqVorher),
                Pruefung(Punkt.KEINE_NEUEN_AKTIEN, if (stueck != null && stueckVorher != null) stueck <= stueckVorher * (1 + AKTIEN_SPIELRAUM) else null, stueck, stueckVorher),
                Pruefung(Punkt.MARGE_STEIGT, isGreater(marge, margeVorher), marge, margeVorher),
                Pruefung(Punkt.UMSCHLAG_STEIGT, isGreater(umschlag, umschlagVorher), umschlag, umschlagVorher),
            ),
        )
    }

    // Classification: 7 to 9 strong, 4 to 6 medium, 0 to 3 weak (measured on the checkable points).
    enum class Stufe { STARK, MITTEL, SCHWACH }

    fun levelOf(p: Piotroski): Stufe? {
        if (p.geprueft < 6) return null
        // If checks are missing, the level only applies if it would be the same with every outcome of the missing ones
        fun von(punkte: Int) = when { punkte >= 7 -> Stufe.STARK; punkte >= 4 -> Stufe.MITTEL; else -> Stufe.SCHWACH }
        val fehlend = p.pruefungen.size - p.geprueft
        val schlecht = von(p.score)
        return if (von(p.score + fehlend) == schlecht) schlecht else null
    }

    // Altman

    enum class Zone { SICHER, GRAU, GEFAEHRDET }

    // HERSTELLER: version of 1968 with revenue and market value. ANDERE: Z'' for non-manufacturers (Altman, Hartzell,
    // Peck 1995; Altman et al. 2017) with book value instead of market value and without revenue, which lifts asset-light companies.
    enum class Fassung { HERSTELLER, ANDERE }

    private val NICHT_HERSTELLER = Regex("retail|restaurant|software|services|internet|travel|lodging|leisure|gambling|resort|education|staffing|consulting|airline|rental|trucking|railroad|shipping|freight|logistics|biotechnology|health care plans|healthcare plans|medical care|medical distribution|diagnostics|utilit|telecom|entertainment|broadcasting|publishing|advertising|waste|security & protection|personal services|stores|dealerships|distribution|engineering & construction|specialty business")

    // Version by sector and industry as at Yahoo; null for real estate (and financials, see ausgenommen).
    // [0.90] Manufacturers with their own finance arm (Toyota, Ford, VW, GM, BMW, Mercedes): Yahoo only reports the group balance sheet, whose debt is largely
    // customer loans and leasing of the finance arm. Detected by the industry car manufacturers and financial debt from 30 % of total assets.
    // Manual calculation: Toyota debt 43 trillion with total assets of 90 trillion equals 48 %: finance arm. Tesla 7 bn with 120 bn equals 6 %: none.
    const val FINANZSPARTE_SCHULDEN_AB = 0.30

    fun isFinancialSegment(branche: String, jahre: List<Jahr>): Boolean {
        if (!branche.lowercase().contains("auto manufacturers")) return false
        val l = jahre.maxByOrNull { it.ende } ?: return false
        val s = l.gesamtschulden?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val b = l.bilanzsumme?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        return s / b >= FINANZSPARTE_SCHULDEN_AB
    }

    fun modelVariant(sektor: String, branche: String): Fassung? {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        if (s.contains("real estate") || b.contains("reit") || isExcludedByTemplate(sektor, branche)) return null
        val herstellerSektor = listOf("industrials", "basic materials", "energy", "consumer cyclical", "consumer defensive", "technology", "healthcare")
            .any { s.contains(it) }
        return if (herstellerSektor && !NICHT_HERSTELLER.containsMatchIn(b)) Fassung.HERSTELLER else Fassung.ANDERE
    }

    private val HERSTELLER_BRANCHEN = setOf(
        "ALKOHOL_TABAK", "BAU", "BERGBAU", "CHEMIE", "COMPUTER", "ELEKTRO", "HALBLEITER", "FAHRZEUGE", "LUFTFAHRT", "FORST",
        "KONSUM", "MASCHINEN", "NAHRUNG", "PHARMA", "ROHSTOFFE", "TEXTIL", "OEL_GAS",
    )

    // Version by the industries of the stock finder; null for real estate, banks and insurers.
    fun finderVariant(branche: String): Fassung? = when (branche) {
        "IMMOBILIEN", "BANKEN", "VERSICHERUNG" -> null
        in HERSTELLER_BRANCHEN, "" -> Fassung.HERSTELLER
        else -> Fassung.ANDERE
    }

    // Manufacturers: above 2.99 safe, below 1.81 at risk. Others (Z''): above 2.6 safe, below 1.1 at risk.
    fun zone(z: Double, fassung: Fassung = Fassung.HERSTELLER): Zone = when (fassung) {
        Fassung.HERSTELLER -> when {
            z > 2.99 -> Zone.SICHER
            z >= 1.81 -> Zone.GRAU
            else -> Zone.GEFAEHRDET
        }
        Fassung.ANDERE -> when {
            z > 2.6 -> Zone.SICHER
            z >= 1.1 -> Zone.GRAU
            else -> Zone.GEFAEHRDET
        }
    }

    // The building blocks with their weight: working capital, retained earnings, EBIT and revenue per total assets, market value
    // (for ANDERE book value of equity) per liabilities; umsatz is 0 for ANDERE.
    data class Altman(val z: Double, val zone: Zone, val betriebskapital: Double, val ruecklagen: Double, val ebit: Double, val boersenwert: Double, val umsatz: Double, val fassung: Fassung = Fassung.HERSTELLER)

    // [0.85] Buyback blue chips (e.g. McDonald's, Starbucks, Home Depot): negative book equity due to share buybacks
    // with a strong operating business (positive EBIT, positive FCF, interest coverage > 5 or interest-free) is no bankruptcy alarm.
    fun isBuybackBluechip(j: Jahr): Boolean {
        val ta = j.bilanzsumme?.takeIf { it > 0 && it.isFinite() } ?: return false
        val tl = j.verbindlichkeiten?.takeIf { it > 0 && it.isFinite() } ?: return false
        if (ta >= tl) return false
        val ebit = j.ebit?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val fcf = (j.freierCashflowLaufend ?: j.freierCashflow ?: Kapitalkennzahlen.unleveredCashFlow(j))
            ?.takeIf { it.isFinite() && it > 0.0 } ?: return false
        val deckung = Kapitalkennzahlen.interestCoverage(j)
        val zinsOk = (deckung != null && deckung.isFinite() && deckung > 5.0) || Kapitalkennzahlen.isInterestFree(j)
        return zinsOk && ebit > 0.0 && fcf > 0.0
    }

    // boersenwert in the reporting currency (only needed for HERSTELLER). If working capital is missing, current assets
    // minus short-term debt applies. null if a building block is missing.
    fun altman(jRohJahr: Jahr, boersenwert: Double?, fassung: Fassung = Fassung.HERSTELLER): Altman? {
        // [0.90] With the balance sheet of the latest quarter if the source has it (the market value is from today, the balance sheet should be close to it too)
        val jRoh = withQuarter(jRohJahr)
        val j = unitCorrected(listOf(jRoh), boersenwert).first()
        val ta = j.bilanzsumme?.takeIf { it > 0 } ?: return null
        val tl = j.verbindlichkeiten?.takeIf { it > 0 } ?: return null
        val wc = j.betriebskapital ?: j.umlaufvermoegen?.let { a -> j.kurzfristSchulden?.let { a - it } } ?: return null
        val re = j.gewinnruecklagen ?: return null
        val ebit = j.ebit ?: return null
        if (fassung == Fassung.ANDERE) {
            val a = 6.56 * wc / ta
            val b = 3.26 * re / ta
            val c = 6.72 * ebit / ta
            val d = 1.05 * (ta - tl) / tl
            val z = a + b + c + d
            if (!Runde20.isAltmanUsable(z)) return null
            val zZone = zone(z, fassung)
            val finaleZone = if (zZone == Zone.GEFAEHRDET && isBuybackBluechip(j)) Zone.GRAU else zZone
            return Altman(z, finaleZone, a, b, c, d, 0.0, fassung)
        }
        val mv = boersenwert?.takeIf { it > 0 && it.isFinite() } ?: return null
        val umsatz = j.umsatz ?: return null
        val a = 1.2 * wc / ta
        val b = 1.4 * re / ta
        val c = 3.3 * ebit / ta
        val d = 0.6 * mv / tl
        val e = 1.0 * umsatz / ta
        val z = a + b + c + d + e
        return if (Runde20.isAltmanUsable(z)) Altman(z, zone(z), a, b, c, d, e) else null
    }
}
