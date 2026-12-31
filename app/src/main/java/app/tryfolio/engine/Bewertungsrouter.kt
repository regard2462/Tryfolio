package app.tryfolio.engine

// [0.90] Sector routing of the valuation models: ONE mapping of category and model to a role. Every place that asks whether a model fits a stock
// (base models, additional models, rows below the models, financials) calls rolle() or passt(); nowhere else is there a category rule.
//
// Roles: ZAEHLT = the value goes into median and range, NEBENWERT = the value is shown and does not count (floor, convention without study,
// duplication),
// AUS = the model does not fit the category and is not computed. How the counting models are combined (families of related models, so that five
// earnings multiples do not outvote one cash flow model) is stated in ValuationFamilies.
//
// Categories: bank and insurer (Yahoo industry with bank, insurance, mortgage, credit service; the table separates them as a precaution),
// REIT (sector
// Real Estate, industry REIT), software (growth: industry software, SaaS, cloud, IT services, internet), cyclical (Lynch type cyclical, LynchTyp.kt)
// and mature (all others). Order of checking: bank, REIT, software, cyclical, mature.
//
//   Model                     Bank Ins. REIT Soft. Cycl. Mature
//   DCF (FCF to shareholders)  -    -    Z    Z     Z     Z     for REIT replaced by the AFFO model as soon as it has a value
//   Graham number              -    -    -    Z     Z     Z
//   Graham formula             -    -    -    N     N     N     Graham himself advised against it in 1974
//   Earnings power (EPV)       -    -    -    Z     Z     Z
//   Gordon                     Z    Z    Z    Z     Z     Z     replaced by the total payout model if buybacks exceed the dividend
//   Residual income            Z    Z    Z    Z     Z     Z     for bank and insurer replaced by Excess Return as soon as it has a value
//   Lynch                      Z    Z    -    Z     Z     Z     for cyclicals the model itself reports the reason cyclical
//   P/E history                Z    Z    -    Z     Z     Z
//   EV/EBIT history            -    -    -    Z     Z     Z
//   P/S history                -    -    -    Z     Z     Z
//   P/E industry               -    -    -    Z     Z     Z
//   Net-net                    -    -    -    N     N     N     floor
//   EV/FCF history             -    -    -    Z     Z     Z
//   FCF yield (entity FCF)     -    -    -    Z     Z     Z
//   EVA                        -    -    -    Z     Z     Z
//   REIT P/FFO, AFFO           -    -    Z    -     -     -
//   H model                    Z    Z    Z    Z     Z     Z     secondary value if Gordon or total payout is in the range (same dividend)
//   Rule of 40                 -    -    -    N     -     -
//   Excess Return              Z    Z    -    -     -     -
//   Justified P/B              N    N    -    -     -     -
//   Book value without AOCI    N    N    -    -     -     -
//   Bazin                      N    N    N    N     N     N
//   Rankia                     N    N    -    N     N     N
//   EV/EBITDA history          -    -    -    Z     Z     Z
//   Forward P/E                Z    Z    -    Z     Z     Z
//   Total payout               Z    Z    Z    Z     Z     Z     secondary value as long as buybacks do not exceed the dividend
//   Weiss                      N    N    -    N     N     N     REIT: payout is always above the 80 % limit
//   Strict net-net (NNWC)      -    -    -    N     N     N
//   Normalized earnings        -    -    -    -     Z     -     cyclicals only
//   Growth that fades          -    -    -    Z     -     Z     own model; for cyclicals the starting earnings are those of one phase of the cycle
//   10-Cap, Payback, Lao Tang  -    -    -    N     N     N     need owner earnings or free cash flow
//   Sticker Price              N    N    -    N     N     N
//   PR ratio                   N    N    -    -     -     N     per Ding Ning not for cyclicals and tech
//   Row Expected return        N    N    -    N     N     N     row below the models, no range value
//   Row Rule of X              -    -    -    N     -     -
//   Row Franchise Value        -    -    -    N     N     N     only where EPV is computed
//
// History models (P/E, P/S, EV/EBIT, EV/EBITDA, EV/FCF, P/FFO, forward P/E) count only if their median comes from at least HISTORIE_JAHRE_MIN years;
// from fewer years the value is shown as a secondary value (SAP: 58.2 times from four reports, model value $432 at a price far below).
//
// Z counts, N secondary value (or row without range value), - off. Replacements at runtime (two models of the same family, only one counts) are in
// Bewertungsmodelle085.ersetzt: the replaced row stays visible as a secondary value. Graham number, EV models and net-net never exist for banks.
object Bewertungsrouter {

    enum class Typ { BANK, VERSICHERER, REIT, SOFTWARE, ZYKLIKER, REIFE }

    enum class Rolle { ZAEHLT, NEBENWERT, AUS }

    // [0.90] A median of own history needs this many years (reports, for bands years between first and last week) to count: a single business
    // cycle or three years of euphoria are no measure of "normal". This applies to all models in HISTORIE_MODELLE.
    const val HISTORIE_JAHRE_MIN = 6.0

    // Names (enum names of both model sets) of the models that take their value from their own history
    val HISTORIE_MODELLE: Set<String> = setOf("KGV_HISTORIE", "KUV_HISTORIE", "EV_EBIT_HISTORIE", "EV_EBITDA_HISTORIE", "EV_FCF_HISTORIE", "REIT_P_FFO", "FORWARD_KGV")

    // A band of six years has 5.996 years of 365 days: the rounding of days does not count against it
    private const val HISTORIE_TOLERANZ = 0.1

    fun isHistoryTooShort(jahre: Double?): Boolean = jahre != null && jahre < HISTORIE_JAHRE_MIN - HISTORIE_TOLERANZ

    // Columns in the order of Typ: bank, insurer, REIT, software, cyclical, mature
    private val TABELLE: Map<String, String> = mapOf(
        "DCF" to "--ZZZZ",
        "GRAHAM_ZAHL" to "---ZZZ",
        "GRAHAM_FORMEL" to "---NNN",
        "EPV" to "---ZZZ",
        "GORDON" to "ZZZZZZ",
        "RESIDUAL" to "ZZZZZZ",
        "LYNCH" to "ZZ-ZZZ",
        "KGV_HISTORIE" to "ZZ-ZZZ",
        "EV_EBIT_HISTORIE" to "---ZZZ",
        "KUV_HISTORIE" to "---ZZZ",
        "KGV_BRANCHE" to "---ZZZ",
        "NETNET" to "---NNN",
        "EV_FCF_HISTORIE" to "---ZZZ",
        "FCF_YIELD" to "---ZZZ",
        "EVA" to "---ZZZ",
        "REIT_P_FFO" to "--Z---",
        "REIT_AFFO" to "--Z---",
        "DIVIDEND_H_MODEL" to "ZZZZZZ",
        "RULE_OF_40_EV_UMSATZ" to "---N--",
        "EXCESS_RETURN" to "ZZ----",
        "JUSTIFIED_PB" to "NN----",
        "BV_OHNE_AOCI" to "NN----",
        "BAZIN" to "NNNNNN",
        "RANKIA" to "NN-NNN",
        "EV_EBITDA_HISTORIE" to "---ZZZ",
        "FORWARD_KGV" to "ZZ-ZZZ",
        "TOTAL_PAYOUT" to "ZZZZZZ",
        "WEISS" to "NN-NNN",
        "NNWC" to "---NNN",
        "NORMALISIERTER_GEWINN" to "----Z-",
        "GROWTH_FADE" to "---Z-Z",
        "ZEHN_CAP" to "---NNN",
        "PAYBACK_ZEIT" to "---NNN",
        "LAO_TANG" to "---NNN",
        "STICKER_PREIS" to "NN-NNN",
        "PR_RATIO" to "NN---N",
        "ZEILE_ERWARTETE_RENDITE" to "NN-NNN",
        "ZEILE_RULE_OF_X" to "---N--",
        "ZEILE_FRANCHISE" to "---NNN",
    )

    // Category without industry: bank, REIT or mature (for calls that only know the category of the input)
    fun typeFromCategory(g: Bewertungsmodelle.Gattung): Typ = when (g) {
        Bewertungsmodelle.Gattung.BANK -> Typ.BANK
        Bewertungsmodelle.Gattung.REIT -> Typ.REIT
        Bewertungsmodelle.Gattung.NORMAL -> Typ.REIFE
    }

    fun companyType(e: Bewertungsmodelle.Eingabe): Typ = when {
        e.gattung == Bewertungsmodelle.Gattung.BANK -> if (e.branche.lowercase().contains("insurance")) Typ.VERSICHERER else Typ.BANK
        e.gattung == Bewertungsmodelle.Gattung.REIT -> Typ.REIT
        Bewertungsmodelle085.isSaas(e.sektor, e.branche) -> Typ.SOFTWARE
        e.lynch?.typ == LynchTyp.Typ.ZYKLIKER -> Typ.ZYKLIKER
        // [0.90] A cyclical industry (Ford: car maker) is a cyclical for model selection, even if a loss year (turnaround) or price below book value (asset play) determine the Lynch type
        (e.lynch?.typ == LynchTyp.Typ.TURNAROUND || e.lynch?.typ == LynchTyp.Typ.SUBSTANZ) && BullBear.isCyclical(e.sektor, e.branche) -> Typ.ZYKLIKER
        else -> Typ.REIFE
    }

    // THE mapping: role of a model (name of the enum or of a row, see table) for a type. An unknown name is AUS.
    fun roleOf(typ: Typ, modell: String): Rolle = when (TABELLE[modell]?.get(typ.ordinal)) {
        'Z' -> Rolle.ZAEHLT
        'N' -> Rolle.NEBENWERT
        else -> Rolle.AUS
    }

    // [0.90] Models that need enterprise value (market cap plus debt minus cash): for manufacturers with a finance arm, customer loans in the
    // debt count as industrial debt and depressed the values (Toyota: EV/EBIT $8.5, EV/EBITDA $11.5 at a $21 price). There secondary value
    // instead of counting.
    private val EV_MODELLE = setOf("EV_EBIT_HISTORIE", "EV_EBITDA_HISTORIE", "EV_FCF_HISTORIE", "FCF_YIELD", "EVA")

    fun isFinancialSegment(e: Bewertungsmodelle.Eingabe): Boolean = Qualitaet.isFinancialSegment(e.branche, e.jahre)

    private fun withFinancialSegment(e: Bewertungsmodelle.Eingabe, name: String, r: Rolle): Rolle =
        if (r == Rolle.ZAEHLT && name in EV_MODELLE && isFinancialSegment(e)) Rolle.NEBENWERT else r

    fun roleOf(e: Bewertungsmodelle.Eingabe, m: Bewertungsmodelle085.Modell): Rolle = withFinancialSegment(e, m.name, roleOf(companyType(e), m.name))

    fun fitsTo(e: Bewertungsmodelle.Eingabe, m: Bewertungsmodelle085.Modell): Boolean = roleOf(e, m) != Rolle.AUS

    fun fitsTo(e: Bewertungsmodelle.Eingabe, m: Bewertungsmodelle.Modell): Boolean = roleOf(companyType(e), m.name) != Rolle.AUS

    // Only the category known (Bewertungsmodelle.passt)
    fun fitsTo(g: Bewertungsmodelle.Gattung, m: Bewertungsmodelle.Modell): Boolean = roleOf(typeFromCategory(g), m.name) != Rolle.AUS

    fun showsExpectedReturn(e: Bewertungsmodelle.Eingabe): Boolean = roleOf(companyType(e), "ZEILE_ERWARTETE_RENDITE") != Rolle.AUS
    fun showsRuleOfX(e: Bewertungsmodelle.Eingabe): Boolean = roleOf(companyType(e), "ZEILE_RULE_OF_X") != Rolle.AUS
    fun showsFranchise(e: Bewertungsmodelle.Eingabe): Boolean = roleOf(companyType(e), "ZEILE_FRANCHISE") != Rolle.AUS

    // All names of the table (for the test that looks up every model of both enums in it)
    internal val NAMEN: Set<String> get() = TABELLE.keys
}
