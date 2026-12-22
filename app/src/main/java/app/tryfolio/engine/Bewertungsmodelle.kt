package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.pow
import kotlin.math.sqrt

// Valuation by models (0.81): what a stock is worth per share according to the common models of value investing, plus
// an overall classification as a range. All amounts are in the reporting currency of the financial statements; the price must be
// passed in the same currency (null if no conversion is possible, then there is no distance, but there are the
// values). The result is a calculation on assumptions, not a recommendation. Pure calculation, the texts are in
// i18n/BewertungsmodelleTexte.kt.
//
// Models (source in the explanation of the display):
//  - DCF: free cash flow to shareholders, two phases (five years with the growth so far, five years fading towards
//    terminal growth), cost of equity = risk-free rate plus premium times beta; [RM-1] plus cash per share
//    (balance sheet status today, if missing: the last financial statement; for REITs only the cash). A shrinking company shrinks on (shrinkRate).
//  - Graham number: square root of 22.5 times earnings times book value per share (Benjamin Graham 1949/1962).
//  - Graham formula: earnings times (8.5 plus 2 times growth) times 4.4 divided by the bond rate (Graham 1962, revised 1974).
//  - Earnings power value without growth (EPV, Bruce Greenwald 2001): Ertragswert.kt.
//  - Gordon model (1959): next year's dividend divided by cost of equity minus growth, only for a stable dividend
//    and a payout ratio of at least 25 % (if the ratio is known).
//  - Residual income: book value plus fading excess return over the cost of equity (Edwards/Bell/Ohlson).
//  - Lynch (1989): fair P/E equals earnings growth plus dividend yield (PEGY equals 1), only for growth types.
//  - Metrics against own history: median of P/E, EV/EBIT and P/S at the balance sheet dates (three to ten years).
//  - P/E against the industry average (Damodaran, US industries).
//  - Net-net (Graham): current assets minus all debt per share. A lower limit, does not count towards the range.
// Banks and insurers: only models based on book value, earnings and dividend. REITs: only DCF, Gordon and
// residual income (earnings and EBIT are distorted by depreciation).
object Bewertungsmodelle {

    // ---------------------------------------------------------------- Assumptions of the calculation

    // [0.90] Cost of equity: one source for all models, see Kapitalkosten.kt (interest rate by trading currency, premium selectable,
    // country premium, limits 7 to 15 %). The names remain for tests and texts.
    const val AKTIENPRAEMIE = Kapitalkosten.ERP_FEST
    const val KOSTEN_MIN = Kapitalkosten.KOSTEN_MIN
    const val KOSTEN_MAX = Kapitalkosten.KOSTEN_MAX
    const val BETA_MIN = Kapitalkosten.BETA_MIN
    const val BETA_MAX = Kapitalkosten.BETA_MAX

    // Growth from history: earnings (otherwise revenue) per year, limited to 0 to 15 percent.
    const val WACHSTUM_MAX = 15.0
    const val WACHSTUM_MIN_JAHRE = 3
    const val WACHSTUM_JAHRE = 6

    // DCF: first phase five, second phase five years, afterwards terminal growth in percent.
    const val DCF_PHASE = 5
    const val DCF_DAUERWACHSTUM = 2.5
    const val DCF_FCF_JAHRE = 3

    // Graham: markup of the AAA corporate bond rate over the yield of ten-year government bonds (percentage points),
    // minimum rate of the formula and factors.
    const val ANLEIHE_AUFSCHLAG = 1.0
    const val ANLEIHE_MIN = 1.0
    const val GRAHAM_ZAHL_FAKTOR = 22.5
    const val GRAHAM_BASIS_KGV = 8.5
    const val GRAHAM_WACHSTUM_FAKTOR = 2.0
    const val GRAHAM_BASIS_ZINS = 4.4

    // Gordon: growth of the dividend at most this high, payout ratio at most and at least this high (percent;
    // an unknown ratio of 0 does not brake), minimum distance of the cost of equity from growth.
    const val GORDON_WACHSTUM_MAX = 4.0
    const val GORDON_AUSSCHUETTUNG_MAX = 90.0
    const val GORDON_AUSSCHUETTUNG_MIN = 25.0
    const val GORDON_ABSTAND_MIN = 3.0
    const val GORDON_GEWINNJAHRE = 3

    // Residual income: share of the excess return that remains from year to year (persistence ω); return on equity at most this high.
    // [0.90] 0.9 instead of 0.7: the Korean S-RIM method names 1.0 (excess return stays), 0.9 and 0.8 (fading) as levels, 0.9 counts as
    // standard (https://wikidocs.net/94787, snippet); there was no evidence for 0.7 (fact check 15.12.2026). 1.0 would no longer be fading.
    const val RESIDUAL_BLEIBT = 0.9
    const val RESIDUAL_ROE_MAX = 30.0
    const val RESIDUAL_JAHRE = 3

    // Lynch: growth applied at most this high (percent).
    const val LYNCH_WACHSTUM_MAX = 25.0

    // Metrics against history: years at least, at most; plausible upper limits of the metrics.
    const val HISTORIE_MIN = 3
    const val HISTORIE_MAX = 10
    const val KGV_OBERGRENZE = 200.0
    const val EV_EBIT_OBERGRENZE = 100.0
    const val KUV_OBERGRENZE = 100.0

    // [0.81] A model value that lies more than this factor above or below the price is no longer a price target but a sign that the
    // model is not suitable for the security. It is listed as not applicable and counts neither in median nor in rating.
    const val PLAUSIBEL_FAKTOR = 5.0

    fun isPlausible(wert: Double, kurs: Double?): Boolean =
        kurs == null || !(kurs > 0) || !kurs.isFinite() || (wert > 0 && wert <= kurs * PLAUSIBEL_FAKTOR && wert >= kurs / PLAUSIBEL_FAKTOR)

    // Net-net: a purchase at two thirds of net current asset value (Graham) counts as a safe margin.
    const val NETNET_SCHWELLE = 2.0 / 3.0

    // Overall range: from this many models with a value the range between upper and lower quartile applies, below that minimum to
    // maximum. [0.90] At least four models (previously three): below that there is neither a range nor a verdict, the median is shown only for information
    // (infoMedian). This is the only minimum number: page, dossier, finder and notes read it here (Widerspruch.MIN_MODELLE_URTEIL points to it).
    const val SPANNE_MIN_MODELLE = 4
    const val VIERTEL_AB = 4

    // ---------------------------------------------------------------- Types

    enum class Gattung { NORMAL, BANK, REIT }

    // gesamt: whether the value counts towards the overall range. [RM-35] The Graham formula is shown as a side value (Graham himself advised against it in 1974), like net-net.
    enum class Modell(val gesamt: Boolean = true) {
        DCF, GRAHAM_ZAHL, GRAHAM_FORMEL(false), EPV, GORDON, RESIDUAL, LYNCH, KGV_HISTORIE, EV_EBIT_HISTORIE, KUV_HISTORIE, KGV_BRANCHE,
        NETNET(false),
    }

    // Why a model is not calculated.
    enum class Grund {
        BANK, REIT, VERLUST, KEIN_CASHFLOW, KEIN_WACHSTUM, KEIN_ANLEIHEZINS, KEIN_BUCHWERT, KEINE_DIVIDENDE, DIVIDENDE_INSTABIL, AUSSCHUETTUNG_NIEDRIG,
        WERT_NEGATIV, LYNCH_ZYKLIKER, LYNCH_TURNAROUND, LYNCH_SUBSTANZ, KEINE_KURSHISTORIE, ZU_WENIG_JAHRE, SPLIT, KEINE_BRANCHE,
        NETTO_UMLAUF_NEGATIV, KEINE_DATEN,
        // [0.81] Value more than PLAUSIBEL_FAKTOR times above or below the price: the model does not suit this security (such as a growth stock with P/E 200)
        UNPLAUSIBEL,
        // Earnings power value after deducting debt not positive (average margin of the years too low or debt too high)
        EPV_NICHT_POSITIV,
        // [0.90] Manufacturers with a finance arm: the debt in enterprise value is to a large part customer loans
        FINANZSPARTE,
    }

    enum class Einheit { PROZENT, GELD, FAKTOR, ZAHL }

    enum class Art(val einheit: Einheit) {
        WACHSTUM(Einheit.PROZENT), DAUERWACHSTUM(Einheit.PROZENT), DISKONTSATZ(Einheit.PROZENT), ANLEIHEZINS(Einheit.PROZENT),
        EK_RENDITE(Einheit.PROZENT), DIVIDENDENRENDITE(Einheit.PROZENT), MARGE(Einheit.PROZENT), KAPITALKOSTEN(Einheit.PROZENT),
        GEWINN_JE_AKTIE(Einheit.GELD), BUCHWERT_JE_AKTIE(Einheit.GELD), CASHFLOW_JE_AKTIE(Einheit.GELD),
        DIVIDENDE_JE_AKTIE(Einheit.GELD), NETTO_UMLAUF_JE_AKTIE(Einheit.GELD), NETTOKASSE_JE_AKTIE(Einheit.GELD), KASSE_JE_AKTIE(Einheit.GELD), DIVIDENDE_FORWARD(Einheit.GELD),
        KGV(Einheit.FAKTOR), EV_EBIT(Einheit.FAKTOR), KUV(Einheit.FAKTOR), FAIRES_KGV(Einheit.FAKTOR),
        JAHRE(Einheit.ZAHL), ABKLINGEN(Einheit.ZAHL), SCHWELLE(Einheit.ZAHL),
        // [RM-12] Note without a number: today's value comes from the last annual financial statement because values of the last twelve months are missing
        ABSCHLUSS_STATT_TTM(Einheit.ZAHL),
        // [0.90] Components of the cost of equity (Kapitalkosten.kt): safe rate, equity risk premium, beta, country premium, origin of the rate
        SICHERER_ZINS(Einheit.PROZENT), RISIKOPRAEMIE(Einheit.PROZENT), BETA(Einheit.ZAHL), LAENDERPRAEMIE(Einheit.PROZENT),
        // Value: ordinal of Kapitalkosten.ZinsQuelle
        ZINS_QUELLE(Einheit.ZAHL),
        // [0.90] Note without a number: the debt in enterprise value contains lease liabilities (Yahoo TotalDebt), under US GAAP EBIT is after full rent
        LEASING(Einheit.ZAHL),
        // [0.90] Package 4: stock-based compensation deducted from cash flow, in percent of cash flow
        SBC_ABZUG(Einheit.PROZENT),
    }

    // [0.90] The assumptions of the rate in uniform order (rate, origin, premium, beta, country premium): every model with cost of equity appends them
    fun rateAssumptions(s: Kapitalkosten.Satz): List<Annahme> = buildList {
        add(Annahme(Art.SICHERER_ZINS, s.zins))
        add(Annahme(Art.ZINS_QUELLE, s.zinsQuelle.ordinal.toDouble()))
        add(Annahme(Art.RISIKOPRAEMIE, s.erp))
        add(Annahme(Art.BETA, s.beta))
        if (s.laenderPraemie > 0.0) add(Annahme(Art.LAENDERPRAEMIE, s.laenderPraemie))
    }

    // kurz: shown in the row of the model, all are shown in the explanation.
    data class Annahme(val art: Art, val wert: Double, val kurz: Boolean = false)

    // wertJeAktie null where the model is not calculated (anwendbar false, then the reason is given).
    // rawValue: the calculated value of a model that was dropped because it is negative or implausibly far from the price (ValuationFamilies: vote at the edge)
    data class Ergebnis(
        val modell: Modell, val wertJeAktie: Double?, val annahmen: List<Annahme>, val anwendbar: Boolean, val grund: Grund?, val rawValue: Double? = null,
    )

    // Input in the reporting currency of the financial statements. Percent values in percent (not as a share), 0 or null means: no
    // information, except where the field says otherwise.
    class Eingabe(
        val gattung: Gattung,
        // Price in the reporting currency; null without conversion
        val kurs: Double?,
        // Today's P/E (positive) as the page shows it; null without
        val kgv: Double?,
        // Loss in the current year (earnings per share below zero)
        val verlust: Boolean,
        // Annual financial statements, oldest first
        val jahre: List<Qualitaet.Jahr>,
        // Shares outstanding today
        val aktien: Double?,
        // Cash and financial debt today (earnings power value); schulden null means none
        val kasse: Double?,
        val schulden: Double?,
        // Return on equity of the last twelve months in percent
        val ekRendite: Double?,
        // Book value per share, if it does not result from the financial statements
        val buchwertJeAktie: Double?,
        // Dividend yield in percent (0 = none), payout ratio in percent (0 = unknown), average yield of the last five
        // years (0 = unknown)
        val dividendenrendite: Double,
        val ausschuettung: Double,
        val dividendenrendite5J: Double,
        val beta: Double?,
        // Risk-free rate and yield of ten-year government bonds in percent
        val risikofrei: Double,
        val anleihezins: Double?,
        val lynch: LynchTyp.Ergebnis?,
        // Daily prices of the last years in the reporting currency (oldest first); empty without
        val kursHistorie: List<Candle> = emptyList(),
        val splits: List<Splits.Split> = emptyList(),
        // P/E of the industry, null without assignment
        val brancheKgv: Double? = null,
        // Per-share figures of the source unusable (ProfilPlausibel): no model calculates, thus no verdict either
        val jeAktieGesperrt: Boolean = false,
        // [Gemini-Pruefung] Dividend per share of the last twelve months in the reporting currency (null without information: then price times yield)
        val dividendeJeAktie: Double? = null,
        // [0.85] Sector, industry and Damodaran country risk premium (in %) for WACC, EVA, Rule of 40 and Ohlson O-score
        val sektor: String = "",
        val branche: String = "",
        val laenderPraemie: Double = 0.0,
        // [RM-12] Revenue and EBIT of the last twelve months (reporting currency); null without information, then the last financial statement applies.
        // This way EV/EBIT and P/S calculate over the same period as the P/E (price divided by earnings of the last twelve months).
        val umsatzTtm: Double? = null,
        val ebitTtm: Double? = null,
        // [0.90] Origin of the safe rate (risikofrei) and equity risk premium in percent: apply equally to all models (Kapitalkosten.kt)
        val zinsQuelle: Kapitalkosten.ZinsQuelle = Kapitalkosten.ZinsQuelle.EINSTELLUNG,
        val erp: Double = Kapitalkosten.ERP_FEST,
        // [0.90] Share of the excess return that remains from year to year in residual income (setting 0.8 / 0.9 / 1.0)
        val residualBleibt: Double = RESIDUAL_BLEIBT,
        // [0.90] Target yield of the Bazin price ceiling in percent (setting, default 6 %)
        val bazinZiel: Double = Bewertungsmodelle090.BAZIN_ZIEL,
        // [0.90] Reference dates for the EV/EBITDA history of the model: the SEC series (US companies) or empty, then the annual financial statements; ebitdaBasenSec: origin SEC
        val ebitdaBasen: List<Historie078.Basis> = emptyList(),
        val ebitdaBasenSec: Boolean = false,
        // [0.90] Package 4: expected P/E of the source (price divided by the expected earnings per share of next year, Yahoo forwardPE), expected
        // earnings growth of next year in percent (analysts, Yahoo earningsTrend), switch "SBC abziehen" (0 automatic, 1 always, 2 never, see
        // Aktienverguetung.kt), number of consecutive calendar years with a dividend (ex-dates from the chart, null without information)
        val kgvErwartet: Double? = null,
        val wachstumErwartet: Double? = null,
        val sbcModus: Int = Aktienverguetung.AUTO,
        val dividendenJahre: Int? = null,
        // [0.90] Dividend growth per year in percent as in the metrics sheet (ex-dates per calendar year): H-model and Chowder calculate with the same number as the page
        val dividendenWachstumSeite: Double? = null,
        // [0.90] The bands of the own history (finance sheet, card "Bewertung gegen die eigene Geschichte"): the same source, the same weekly series and
        // the same median as there. Empty if the card delivered nothing; then the history models calculate from the annual financial statements (fallback).
        val historie: Map<Historie078.Art, Historie078.Spanne> = emptyMap(),
        // [0.90] Dollars per unit of the reporting currency (null: unknown, then 1), for the size of the company in the Ohlson O-score
        val berichtInDollar: Double? = null,
    )

    // ---------------------------------------------------------------- Category

    fun stockCategory(sektor: String, branche: String): Gattung {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        return when {
            Bewertungsblick.isBalanceSheetBusiness(branche) -> Gattung.BANK
            s.contains("real estate") && b.contains("reit") -> Gattung.REIT
            else -> Gattung.NORMAL
        }
    }

    // [0.90] Which model suits which category is stated solely in Bewertungsrouter (table in the KDoc). Banks and insurers only calculate models on
    // book value, earnings and dividend (without KGV_BRANCHE, GRAHAM_FORMEL, GRAHAM_ZAHL, EV models, net-net), REITs only DCF, Gordon and residual income.
    fun fitsTo(g: Gattung, m: Modell): Boolean = Bewertungsrouter.fitsTo(g, m)

    // ---------------------------------------------------------------- Building blocks

    internal fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Modell, g: Grund, a: List<Annahme> = emptyList()) = Ergebnis(m, null, a, false, g)

    private fun mit(m: Modell, wert: Double, a: List<Annahme>): Ergebnis =
        if (wert.isFinite() && wert > 0) Ergebnis(m, wert, a, true, null) else nicht(m, Grund.WERT_NEGATIV, a).copy(rawValue = wert.takeIf { it.isFinite() })

    internal fun shareCount(e: Eingabe): Double? =
        e.aktien?.takeIf { it > 0 && it.isFinite() } ?: e.jahre.lastOrNull()?.aktien?.takeIf { it > 0 && it.isFinite() }

    // Earnings per share today: price divided by P/E, otherwise the earnings per share of the last fiscal year; null for a loss or
    // without information.
    fun earningsPerShare(e: Eingabe): Double? {
        if (e.verlust) return null
        val k = e.kurs
        val kgv = e.kgv
        if (k != null && k > 0 && kgv != null && kgv > 0) return (k / kgv).takeIf { it.isFinite() && it > 0 }
        val j = e.jahre.lastOrNull() ?: return null
        return GewinnSchnitt.earningsPerShare(j)?.takeIf { it > 0 }
    }

    // [0.90] Payout ratio in percent for the dividend models. The source's ratio applies to the last twelve months and jumps with
    // weak earnings (Nestle: 107 % with a dividend that has been rising for decades): if it is above the limit of the models (GORDON_AUSSCHUETTUNG_MAX),
    // the median of the last three financial statements counts (paid dividend divided by net income), if it is below that. Otherwise the source's ratio remains.
    // Worked example: source 107, statements 0.869, 0.82, 0.70 equals median 82: the ratio is 82.
    fun stablePayout(quelle: Double, jahre: List<Qualitaet.Jahr>): Double {
        if (!quelle.isFinite() || quelle <= GORDON_AUSSCHUETTUNG_MAX) return quelle
        val quoten = jahre.sortedBy { it.ende }.takeLast(GORDON_GEWINNJAHRE).mapNotNull { j ->
            val d = ok(j.dividenden)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val n = ok(j.nettogewinn)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            d / n * 100.0
        }
        if (quoten.size < 2) return quelle
        val m = median(quoten) ?: return quelle
        return if (m <= GORDON_AUSSCHUETTUNG_MAX) m else quelle
    }

    // Cost of equity in percent from the input: rate plus premium times beta plus country premium, limited (Kapitalkosten.kt).
    fun costOfEquity(e: Eingabe): Double = Kapitalkosten.equityOf(e)

    // The same calculation from rate and beta with a fixed premium and without country premium (tests and simple calls)
    fun costOfEquity(risikofrei: Double, beta: Double?): Double =
        Kapitalkosten.sentenceOrRate(risikofrei, Kapitalkosten.ZinsQuelle.EINSTELLUNG, beta, Kapitalkosten.ERP_FEST, 0.0).eigenkapital

    // Growth per year in percent from history, limited to 0 to WACHSTUM_MAX: annual earnings, without a usable series
    // revenues. null without at least three years with a positive start and end.
    fun growthOf(jahre: List<Qualitaet.Jahr>): Double? {
        val j = jahre.sortedBy { it.ende }.takeLast(WACHSTUM_JAHRE)
        // [RM-2] The distance between the first and last reference date counts, not the number of years with a value
        fun aus(werte: List<Pair<String, Double>>): Double? = if (werte.size < WACHSTUM_MIN_JAHRE) null else ReverseDcf.pastGrowthWithDates(werte)
        val g = aus(j.mapNotNull { x -> ok(x.nettogewinn)?.let { x.ende to it } }) ?: aus(j.mapNotNull { x -> ok(x.umsatz)?.let { x.ende to it } }) ?: return null
        return g.coerceIn(0.0, WACHSTUM_MAX)
    }

    // A company whose earnings and revenue both shrink: decline of the revenue per year in percent (at most SHRINK_MAX), null for all others. The growth of the
    // models ends at zero below; for the two cash flow models that turned a shrinking company into a stable one that later even grows. Revenue instead of
    // earnings, because earnings swing more. Not for cyclicals (there it is the cycle) and not with a detected base effect.
    const val SHRINK_MAX = -5.0
    const val SHRINK_TERMINAL = 0.0

    fun shrinkRate(e: Eingabe): Double? {
        val l = e.lynch
        if (l != null && (l.basiseffekt || l.typ == LynchTyp.Typ.ZYKLIKER)) return null
        if (BullBear.isCyclical(e.sektor, e.branche)) return null
        val j = e.jahre.sortedBy { it.ende }.takeLast(WACHSTUM_JAHRE)
        fun rate(pick: (Qualitaet.Jahr) -> Double?): Double? {
            val w = j.mapNotNull { x -> ok(pick(x))?.let { x.ende to it } }
            return if (w.size < WACHSTUM_MIN_JAHRE) null else ReverseDcf.pastGrowthWithDates(w)
        }
        val earnings = rate { it.nettogewinn } ?: return null
        val revenue = rate { it.umsatz } ?: return null
        return if (earnings < 0.0 && revenue < 0.0) revenue.coerceAtLeast(SHRINK_MAX) else null
    }

    // [0.90] Growth for all growth-dependent models (DCF, Graham formula, Gordon, H-model, payback, Lao Tang, total payout, Lynch, Rankia,
    // Sticker): if the base effect is detected (LynchTyp.basiseffekt: the first earnings year was far below the others), the earnings CAGR
    // contributes nothing, it only measures the recovery from the starting year. Then the analysts' growth counts (next year, only positive),
    // otherwise the median of the annual growth rates, at most WACHSTUM_MAX.
    fun growthOf(e: Eingabe): Double? {
        val roh = growthOf(e.jahre)
        val l = e.lynch
        if (l == null || !l.basiseffekt) return roh
        return growthWithoutBaseEffect(e) ?: roh
    }

    fun growthWithoutBaseEffect(e: Eingabe): Double? {
        val analysten = e.wachstumErwartet?.takeIf { it.isFinite() && it > 0.0 }
        val med = medianGrowth(e.jahre)?.takeIf { it > 0.0 }
        return (analysten ?: med)?.coerceIn(0.0, WACHSTUM_MAX)
    }

    // Median of the year-to-year growth rates (net income, only pairs with positive start and end), at least two rates, null otherwise
    fun medianGrowth(jahre: List<Qualitaet.Jahr>): Double? {
        val j = jahre.sortedBy { it.ende }.takeLast(WACHSTUM_JAHRE + 1)
        val raten = (1 until j.size).mapNotNull { i ->
            val a = ok(j[i - 1].nettogewinn)?.takeIf { it > 0 } ?: return@mapNotNull null
            val b = ok(j[i].nettogewinn)?.takeIf { it > 0 } ?: return@mapNotNull null
            (b / a - 1.0) * 100.0
        }
        return if (raten.size < 2) null else median(raten)
    }

    internal fun median(l: List<Double>): Double? {
        if (l.isEmpty()) return null
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    private fun quantileOfSorted(sortiert: List<Double>, p: Double): Double {
        val pos = (sortiert.size - 1) * p
        val u = pos.toInt()
        val o = minOf(u + 1, sortiert.size - 1)
        return sortiert[u] + (sortiert[o] - sortiert[u]) * (pos - u)
    }

    // Equity of a financial statement: total assets minus liabilities; null without information.
    private fun equityOf(j: Qualitaet.Jahr): Double? {
        val s = ok(j.bilanzsumme) ?: return null
        val v = ok(j.verbindlichkeiten) ?: return null
        return s - v
    }

    // Return on equity in percent: average of the last three financial statements with positive equity (at least two), otherwise
    // that of the last twelve months. Limited upwards to RESIDUAL_ROE_MAX.
    fun averageRoe(jahre: List<Qualitaet.Jahr>, laufend: Double?): Double? {
        val r = jahre.sortedBy { it.ende }.takeLast(RESIDUAL_JAHRE).mapNotNull { j ->
            val ek = equityOf(j)?.takeIf { it > 0 } ?: return@mapNotNull null
            ok(j.nettogewinn)?.let { it / ek * 100.0 }
        }
        val roe = if (r.size >= 2) r.average() else ok(laufend)
        return roe?.coerceAtMost(RESIDUAL_ROE_MAX)
    }

    // [0.90] One return on equity for banks and insurers: that of the card "Bewertung" (Yahoo, last twelve months), so that traffic light and models do not
    // name two returns (Deutsche Bank 9.0 % against 6.4 %). All others: average of the last financial statements as before.
    fun averageRoe(e: Eingabe): Double? {
        if (e.gattung == Gattung.BANK) ok(e.ekRendite)?.takeIf { it > 0.0 }?.let { return it.coerceAtMost(RESIDUAL_ROE_MAX) }
        return averageRoe(e.jahre, e.ekRendite)
    }

    // [0.90] Book value per share: equity of the common shareholders (without minority interests and preferred shares) of the latest statement
    // of the source (Yahoo bookValue, current quarter) takes precedence; otherwise the common equity of the last annual financial statement,
    // finally total assets minus liabilities. Previously the total assets calculation of the fiscal year came first: Allianz +9.5 % (minority
    // interests), JPM +5.9 % (preferred shares), NVIDIA 6.56 against 11.08 $ (old statement).
    internal fun bookValue(e: Eingabe): Double? {
        e.buchwertJeAktie?.takeIf { it > 0 && it.isFinite() }?.let { return it }
        val a = shareCount(e)
        val stamm = e.jahre.maxByOrNull { it.ende }?.eigenkapitalStamm?.takeIf { it > 0 && it.isFinite() }
        if (stamm != null && a != null) return (stamm / a).takeIf { it > 0 && it.isFinite() }
        return Ertragswert.bookValuePerShare(e.jahre, a)?.takeIf { it > 0 }
    }

    // ---------------------------------------------------------------- Models

    // [0.90] Inputs of the DCF, separated from the calculation: the transparency, the matrix and the scenario (Bewertungsmodelle090) calculate with the same ones.
    // basis: average free cash flow of the last three years per share, g: growth of the first five years in percent, kasseJeAktie: cash (or 0)
    // sbcAnteil: deducted stock-based compensation in percent of cash flow before deduction (null without deduction)
    internal class DcfBasis(val aktien: Double, val basis: Double, val g: Double, val satz: Kapitalkosten.Satz, val kasseJeAktie: Double, val sbcAnteil: Double? = null,
        // Growth after year ten in percent: DCF_DAUERWACHSTUM, for a shrinking company 0
        val terminalGrowth: Double = DCF_DAUERWACHSTUM,
    )

    // summe: present value of the ten cash flows, endwertRoh: terminal value in year ten (not discounted), ende: its present value, faktor: cash flow of year ten divided by base
    internal class DcfKern(val summe: Double, val endwertRoh: Double, val ende: Double, val faktor: Double)

    // Two phases: five years with growth g, five years fading linearly to gt, afterwards forever with gt (Gordon on the cash flow). All rates
    // in percent. Worked example: basis 100, g 0, gt 0, r 10: present value of the ten years 100 times 6.1446 equals 614.46 plus terminal value
    // 1000 divided by 1.1^10 equals 385.54 gives 1000.
    internal fun dcfCore(basis: Double, g: Double, r: Double, gt: Double): DcfKern {
        var cf = basis
        var summe = 0.0
        for (t in 1..2 * DCF_PHASE) {
            val wachs = if (t <= DCF_PHASE) g else g + (gt - g) * (t - DCF_PHASE) / DCF_PHASE
            cf *= 1.0 + wachs / 100.0
            summe += cf / (1.0 + r / 100.0).pow(t)
        }
        val roh = cf * (1.0 + gt / 100.0) / ((r - gt) / 100.0)
        return DcfKern(summe, roh, roh / (1.0 + r / 100.0).pow(2 * DCF_PHASE), cf / basis)
    }

    // The inputs of the DCF or the reason why there are none
    internal fun dcfBasis(e: Eingabe): Pair<DcfBasis?, Grund?> {
        val a = shareCount(e) ?: return null to Grund.KEINE_DATEN
        val j = e.jahre.sortedBy { it.ende }.takeLast(DCF_FCF_JAHRE)
        // [0.90] Deduct stock-based compensation (Aktienverguetung.kt) from free cash flow if the switch requires it
        val sbcAbziehen = Aktienverguetung.shouldDeductSbc(e.jahre, e.sbcModus)
        val fcfRoh = j.mapIndexedNotNull { i, x ->
            (if (i == j.lastIndex) x.freierCashflowLaufend ?: x.freierCashflow else x.freierCashflow)?.takeIf { it.isFinite() }?.let { x to it }
        }
        if (fcfRoh.isEmpty()) return null to Grund.KEINE_DATEN
        val fcf = fcfRoh.map { (x, v) -> v - Aktienverguetung.sbcDeduction(x, sbcAbziehen) }
        val abzugSumme = fcfRoh.sumOf { (x, _) -> Aktienverguetung.sbcDeduction(x, sbcAbziehen) }
        val rohSumme = fcfRoh.sumOf { it.second }
        val sbcAnteil = if (abzugSumme > 0.0 && rohSumme > 0.0) abzugSumme / rohSumme * 100.0 else null
        val basis = fcf.average() / a
        if (!(basis > 0)) return null to Grund.KEIN_CASHFLOW
        val shrink = shrinkRate(e)
        val g = shrink ?: growthOf(e) ?: return null to Grund.KEIN_WACHSTUM
        // [RM-1] Cash per share (balance sheet today, otherwise last financial statement) is added to the present value of the cash flows.
        // The cash flow is FCFE (after interest) and is discounted with the cost of equity: the debt is already in the cash flow via interest, a deduction would count it twice.
        val letztes = e.jahre.maxByOrNull { it.ende }
        val netto = Bewertungsmodelle085.currentCash(e, letztes) / a
        return DcfBasis(
            a, basis, g, Kapitalkosten.sentenceOrRate(e), if (netto.isFinite()) netto else 0.0, sbcAnteil, if (shrink != null) SHRINK_TERMINAL else DCF_DAUERWACHSTUM,
        ) to null
    }

    fun dcf(e: Eingabe): Ergebnis {
        val m = Modell.DCF
        val (b, grund) = dcfBasis(e)
        if (b == null) return nicht(m, grund ?: Grund.KEINE_DATEN)
        val r = b.satz.eigenkapital
        val gt = b.terminalGrowth
        val k = dcfCore(b.basis, b.g, r, gt)
        val nettoJeAktie = b.kasseJeAktie
        return mit(
            m, k.summe + k.ende + nettoJeAktie,
            listOf(
                Annahme(Art.WACHSTUM, b.g, true), Annahme(Art.DISKONTSATZ, r, true), Annahme(Art.DAUERWACHSTUM, gt),
                Annahme(Art.CASHFLOW_JE_AKTIE, b.basis), Annahme(Art.JAHRE, 2.0 * DCF_PHASE),
            ) + rateAssumptions(b.satz) + (if (nettoJeAktie != 0.0) listOf(Annahme(Art.KASSE_JE_AKTIE, nettoJeAktie)) else emptyList()) +
                (b.sbcAnteil?.let { listOf(Annahme(Art.SBC_ABZUG, it, true)) } ?: emptyList()),
        )
    }

    fun grahamNumber(e: Eingabe): Ergebnis {
        val m = Modell.GRAHAM_ZAHL
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = earningsPerShare(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bw = bookValue(e) ?: return nicht(m, Grund.KEIN_BUCHWERT)
        return mit(m, sqrt(GRAHAM_ZAHL_FAKTOR * eps * bw), listOf(Annahme(Art.GEWINN_JE_AKTIE, eps, true), Annahme(Art.BUCHWERT_JE_AKTIE, bw, true)))
    }

    fun grahamFormula(e: Eingabe): Ergebnis {
        val m = Modell.GRAHAM_FORMEL
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = earningsPerShare(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val g = growthOf(e) ?: return nicht(m, Grund.KEIN_WACHSTUM)
        val z = ok(e.anleihezins) ?: return nicht(m, Grund.KEIN_ANLEIHEZINS)
        val y = (z + ANLEIHE_AUFSCHLAG).coerceAtLeast(ANLEIHE_MIN)
        val wert = eps * (GRAHAM_BASIS_KGV + GRAHAM_WACHSTUM_FAKTOR * g) * GRAHAM_BASIS_ZINS / y
        return mit(m, wert, listOf(Annahme(Art.GEWINN_JE_AKTIE, eps, true), Annahme(Art.WACHSTUM, g, true), Annahme(Art.ANLEIHEZINS, y, true)))
    }

    fun earningsPowerValue(e: Eingabe): Ergebnis {
        val m = Modell.EPV
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        // [RM-4] Cost of capital from the WACC (rate, beta, country premium, capital structure), not a rigid 8 %
        val ew = Ertragswert.computeFrom(e.jahre, e.kasse, e.schulden, a, Bewertungsmodelle085.wacc(e).wacc) ?: return nicht(m, Grund.KEINE_DATEN)
        // The earnings power value takes the average EBIT margin of the last years (a loss year pulls it down) and deducts the debt:
        // with high debt it can be not positive despite a profit in the last year. That is shown with its own reason.
        if (!(ew.jeAktie > 0)) return nicht(m, Grund.EPV_NICHT_POSITIV).copy(rawValue = ew.jeAktie.takeIf { it.isFinite() })
        return mit(
            m, ew.jeAktie,
            listOf(
                Annahme(Art.KAPITALKOSTEN, ew.kapitalkosten, true), Annahme(Art.MARGE, ew.marge, true),
                Annahme(Art.GEWINN_JE_AKTIE, ew.gewinn / a), Annahme(Art.JAHRE, ew.jahre.toDouble()),
            ),
        )
    }

    fun gordon(e: Eingabe): Ergebnis {
        val m = Modell.GORDON
        val y = e.dividendenrendite
        if (!(y > 0) || !y.isFinite()) return nicht(m, Grund.KEINE_DIVIDENDE)
        val kurs = e.kurs?.takeIf { it > 0 }
        val dRate = e.dividendeJeAktie?.takeIf { it > 0 && it.isFinite() }
        if (kurs == null && dRate == null) return nicht(m, Grund.KEINE_DATEN)
        val letzte = e.jahre.sortedBy { it.ende }.takeLast(GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        val ausschuettungOk = e.gattung == Gattung.REIT || e.ausschuettung <= 0 || e.ausschuettung <= GORDON_AUSSCHUETTUNG_MAX
        val gewinneOk = e.gattung == Gattung.REIT || (letzte.isNotEmpty() && letzte.all { it > 0 })
        if (!ausschuettungOk || !gewinneOk || !(e.dividendenrendite5J > 0)) return nicht(m, Grund.DIVIDENDE_INSTABIL)
        // With a very small payout the dividend carries only a small part of the value; REITs have no earnings ratio
        if (e.gattung != Gattung.REIT && e.ausschuettung > 0 && e.ausschuettung < GORDON_AUSSCHUETTUNG_MIN) return nicht(m, Grund.AUSSCHUETTUNG_NIEDRIG)
        // The dividend per share does not depend on the price: it is the value of the source, only without it price times yield applies
        val d0 = dRate ?: (kurs!! * y / 100.0)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val roe = averageRoe(e)
        val nachhaltig = if (roe != null && roe > 0 && e.ausschuettung > 0) roe * (1.0 - e.ausschuettung.coerceAtMost(100.0) / 100.0) else null
        val g = listOfNotNull(nachhaltig, growthOf(e), GORDON_WACHSTUM_MAX).min().coerceIn(0.0, minOf(GORDON_WACHSTUM_MAX, r - GORDON_ABSTAND_MIN))
        val wert = d0 * (1.0 + g / 100.0) / ((r - g) / 100.0)
        // [RM-32] The calculation uses next year's dividend (forward), the row names it
        return mit(m, wert, listOf(Annahme(Art.DIVIDENDE_JE_AKTIE, d0, true), Annahme(Art.WACHSTUM, g, true), Annahme(Art.DISKONTSATZ, r, true), Annahme(Art.DIVIDENDE_FORWARD, d0 * (1.0 + g / 100.0))) + rateAssumptions(satz))
    }

    // [0.85] For banks and insurers: 2-phase excess return with book value retention (Damodaran),
    // since profitable financials retain part of the earnings and their equity per share grows as a result.
    const val RESIDUAL_BANK_JAHRE = 5
    const val RESIDUAL_BANK_AUSSCHUETTUNG_STANDARD = 0.50
    const val RESIDUAL_BANK_EINBEHALT_MAX = 0.85

    fun residualIncome(e: Eingabe): Ergebnis {
        val m = Modell.RESIDUAL
        val bw = bookValue(e) ?: return nicht(m, Grund.KEIN_BUCHWERT)
        val roe = averageRoe(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        // [RM-3] All categories calculate five years with retention: the retained earnings raise the book value, afterwards the
        // excess return fades. A negative return on equity counts at most with minus 50 %.
        val roeBegrenzt = roe.coerceAtLeast(-50.0)
        val letztes = e.jahre.maxByOrNull { it.ende }
        val ausschuettung = if (e.gattung == Gattung.BANK) {
            val quoteAusAbschluss = letztes?.let { j ->
                val d = ok(j.dividenden)?.takeIf { it >= 0.0 }
                val n = ok(j.nettogewinn)?.takeIf { it > 0.0 }
                if (d != null && n != null) (d / n).coerceIn(0.0, 1.0) else null
            }
            when {
                e.ausschuettung.isFinite() && e.ausschuettung in 1.0..100.0 -> e.ausschuettung / 100.0
                quoteAusAbschluss != null -> quoteAusAbschluss
                else -> RESIDUAL_BANK_AUSSCHUETTUNG_STANDARD
            }
        } else {
            // Dividends and buybacks together relative to the earnings of the last year; the provider's ratio (dividend only) applies if it is higher
            val d = ok(letztes?.dividenden)?.takeIf { it >= 0.0 }
            val rk = ok(letztes?.rueckkauf)?.takeIf { it >= 0.0 }
            val n = ok(letztes?.nettogewinn)?.takeIf { it > 0.0 }
            val abschluss = if (n != null && (d != null || rk != null)) (((d ?: 0.0) + (rk ?: 0.0)) / n).coerceIn(0.0, 1.0) else null
            val anbieter = e.ausschuettung.takeIf { it.isFinite() && it in 1.0..100.0 }?.let { it / 100.0 }
            when {
                anbieter != null && abschluss != null -> maxOf(anbieter, abschluss)
                else -> anbieter ?: abschluss ?: RESIDUAL_BANK_AUSSCHUETTUNG_STANDARD
            }
        }
        val einbehalt = (1.0 - ausschuettung).coerceIn(0.0, RESIDUAL_BANK_EINBEHALT_MAX)
        var bv = bw
        var barwert = 0.0
        for (t in 1..RESIDUAL_BANK_JAHRE) {
            val excess = bv * (roeBegrenzt - r) / 100.0
            barwert += excess / (1.0 + r / 100.0).pow(t)
            bv = maxOf(0.0, bv + bv * (roeBegrenzt / 100.0) * einbehalt)
        }
        val omega = e.residualBleibt.takeIf { it.isFinite() && it > 0.0 && it <= 1.0 } ?: RESIDUAL_BLEIBT
        val endExcess = bv * (roeBegrenzt - r) / 100.0 * omega / (1.0 + r / 100.0 - omega)
        val wert = bw + barwert + endExcess / (1.0 + r / 100.0).pow(RESIDUAL_BANK_JAHRE)
        return mit(m, wert, listOf(Annahme(Art.BUCHWERT_JE_AKTIE, bw, true), Annahme(Art.EK_RENDITE, roe, true), Annahme(Art.DISKONTSATZ, r, true), Annahme(Art.ABKLINGEN, omega)) + rateAssumptions(satz))
    }

    fun lynch(e: Eingabe): Ergebnis {
        val m = Modell.LYNCH
        val l = e.lynch ?: return nicht(m, Grund.KEINE_DATEN)
        when (l.typ) {
            LynchTyp.Typ.ZYKLIKER -> return nicht(m, Grund.LYNCH_ZYKLIKER)
            LynchTyp.Typ.TURNAROUND -> return nicht(m, Grund.LYNCH_TURNAROUND)
            LynchTyp.Typ.SUBSTANZ -> return nicht(m, Grund.LYNCH_SUBSTANZ)
            else -> {}
        }
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = earningsPerShare(e) ?: return nicht(m, Grund.KEINE_DATEN)
        // [0.90] With a detected base effect not the distorted earnings growth (SAP 46 %, CRM 230 % per year), but the adjusted growth
        val g = (if (l.basiseffekt) growthWithoutBaseEffect(e) ?: l.umsatzwachstum?.takeIf { it > 0.0 }?.coerceAtMost(WACHSTUM_MAX) else l.wachstum ?: l.umsatzwachstum)
            ?.takeIf { it.isFinite() }?.coerceIn(0.0, LYNCH_WACHSTUM_MAX) ?: return nicht(m, Grund.KEIN_WACHSTUM)
        val d = l.dividende.takeIf { it.isFinite() && it > 0 } ?: 0.0
        val fair = g + d
        return mit(m, eps * fair, listOf(Annahme(Art.FAIRES_KGV, fair, true), Annahme(Art.WACHSTUM, g), Annahme(Art.DIVIDENDENRENDITE, d), Annahme(Art.GEWINN_JE_AKTIE, eps)))
    }

    // Price on the balance sheet date from the daily prices, null without a price in the last days before it.
    private fun priceOnDay(e: Eingabe, ende: String): Double? {
        val tag = Historie078.dateOf(ende) ?: return null
        return FinderRueckblick.priceOn(e.kursHistorie, tag)
    }

    private fun recentYears(e: Eingabe): List<Qualitaet.Jahr> = e.jahre.sortedBy { it.ende }.takeLast(HISTORIE_MAX)

    // [0.90] A band of the page covers as many years as lie between the first and last week of the series (not the number of reference dates:
    // SEC series have four per year, Yahoo one to four in total)
    internal fun bandYears(b: Historie078.Spanne): Double = ((b.bis - b.von) / 365.25).coerceAtLeast(0.0)

    // [0.90] Median of a history and the number of years it comes from. The band of the page (weekly series, SEC if available) takes precedence
    // if it covers at least Bewertungsrouter.HISTORIE_JAHRE_MIN years; otherwise the annual financial statements if they reach that far;
    // otherwise the band of the page, without a band the annual financial statements (the model is then shown as a side value, see
    // Bewertungsrouter). Two years of reference dates are a whim of the market, not an own median.
    private class HistorieMedian(val median: Double, val jahre: Double)

    private fun bandOrMedian(band: Historie078.Spanne?, jahresReihe: List<Double>): HistorieMedian? {
        val vomBand = band?.let { HistorieMedian(it.median, bandYears(it)) }
        val ausJahren = if (jahresReihe.size >= HISTORIE_MIN) median(jahresReihe)?.let { HistorieMedian(it, jahresReihe.size.toDouble()) } else null
        val min = Bewertungsrouter.HISTORIE_JAHRE_MIN
        return when {
            vomBand != null && vomBand.jahre >= min -> vomBand
            ausJahren != null && ausJahren.jahre >= min -> ausJahren
            // No series is enough: the band of the page (the same number as in the insights), otherwise the annual financial statements
            else -> vomBand ?: ausJahren
        }
    }

    private fun validBand(e: Eingabe, art: Historie078.Art): Historie078.Spanne? =
        e.historie[art]?.takeIf { it.median > 0 && it.median.isFinite() && it.n >= HISTORIE_MIN }

    fun historicalPe(e: Eingabe): Ergebnis {
        val m = Modell.KGV_HISTORIE
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = earningsPerShare(e) ?: return nicht(m, Grund.KEINE_DATEN)
        // [0.90] The median of the page (weekly series of the source with the most weeks) takes precedence: one number for "eigener Median"
        val band = validBand(e, Historie078.Art.KGV)
        val kgvs = if (e.kursHistorie.isEmpty()) emptyList() else {
            val reihe = GewinnSchnitt.seriesOf(recentYears(e), e.splits, e.aktien)
            reihe.mapNotNull { g ->
                if (g.wert <= 0) return@mapNotNull null
                val k = FinderRueckblick.priceOn(e.kursHistorie, g.tag) ?: return@mapNotNull null
                (k / g.wert).takeIf { it.isFinite() && it in 0.0..KGV_OBERGRENZE }
            }
        }
        if (band == null && e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val h = bandOrMedian(band, kgvs) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        return mit(m, h.median * eps, listOf(Annahme(Art.KGV, h.median, true), Annahme(Art.JAHRE, h.jahre, true), Annahme(Art.GEWINN_JE_AKTIE, eps)))
    }

    // [RM-12] Debt and cash of today (balance sheet of the source); only with cash, so that missing cash is not mixed with debt of today
    // and cash of back then. If debt is missing while cash is present, it counts as zero.
    internal fun currentNetDebt(e: Eingabe): Pair<Double, Double>? {
        val kasse = ok(e.kasse)?.takeIf { it >= 0.0 } ?: return null
        val schuld = ok(e.schulden)?.takeIf { it >= 0.0 } ?: 0.0
        return schuld to kasse
    }

    // [0.90] Median and years of a multiple from the SEC reference dates (US companies, Eingabe.ebitdaBasen with ebitdaBasenSec): price on the
    // reference date times share count (plus debt minus cash for enterprise value multiples) divided by the quantity of the twelve months.
    // Yahoo gives only four years, the SEC reaches back up to twenty; this way EV/EBIT, EV/FCF and P/FFO count like P/E, P/S and EV/EBITDA with
    // the whole history. null without an SEC series or with fewer than EVEBITDA_MIN_PUNKTE reference dates.
    internal class SecHistorie(val median: Double, val jahre: Double, val n: Int)

    internal fun secMultipleHistory(e: Eingabe, mitEv: Boolean, nenner: (Historie078.Basis) -> Double?, obergrenze: Double): SecHistorie? {
        if (!e.ebitdaBasenSec || e.ebitdaBasen.isEmpty() || e.kursHistorie.isEmpty()) return null
        val punkte = e.ebitdaBasen.sortedBy { it.tag }.mapNotNull { b ->
            val k = FinderRueckblick.priceOn(e.kursHistorie, b.tag) ?: return@mapNotNull null
            val ak = b.aktien?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            val n = nenner(b)?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            val wert = k * ak + (if (mitEv) (b.schulden ?: 0.0) - (b.kasse ?: 0.0) else 0.0)
            if (!(wert > 0.0)) return@mapNotNull null
            (wert / n).takeIf { it.isFinite() && it in 1.0..obergrenze }?.let { b.tag to it }
        }
        if (punkte.size < Bewertungsmodelle090.EVEBITDA_MIN_PUNKTE) return null
        val med = median(punkte.map { it.second }) ?: return null
        val jahre = (punkte.last().first - punkte.first().first) / 365.25 + 1.0
        return SecHistorie(med, jahre, punkte.size)
    }

    fun historicalEvEbit(e: Eingabe): Ergebnis {
        val m = Modell.EV_EBIT_HISTORIE
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val sec = secMultipleHistory(e, true, { it.ebit }, EV_EBIT_OBERGRENZE)
        if (sec == null && GewinnSchnitt.isSplitUnresolved(e.jahre, e.splits, a)) return nicht(m, Grund.SPLIT)
        // [0.90] Yahoo's debt contains leasing, under US GAAP before 2019 (ASC 842) not yet: reference dates before that do not count (Bewertungsmodelle090.LEASING_AB)
        val j = recentYears(e).filter { x -> (Historie078.dateOf(x.ende) ?: Long.MAX_VALUE) >= Bewertungsmodelle090.LEASING_AB }
        val mult = if (sec != null) emptyList() else j.mapNotNull { x ->
            val k = priceOnDay(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: return@mapNotNull null
            val ebit = x.ebit?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            val schuld = ok(x.gesamtschulden) ?: return@mapNotNull null
            val kasse = ok(x.kasse) ?: return@mapNotNull null
            ((k * st + schuld - kasse) / ebit).takeIf { it.isFinite() && it in 0.0..EV_EBIT_OBERGRENZE }
        }
        if (sec == null && mult.size < HISTORIE_MIN) return nicht(m, Grund.ZU_WENIG_JAHRE)
        val med = sec?.median ?: median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        val l = recentYears(e).lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
        // [RM-12] EBIT of the last twelve months, debt and cash of today; if missing, the values of the last financial statement
        val ebit = ok(e.ebitTtm) ?: l.ebit?.takeIf { it.isFinite() } ?: return nicht(m, Grund.KEINE_DATEN)
        if (ebit <= 0) return nicht(m, Grund.VERLUST)
        val heute = currentNetDebt(e)
        val schuld = heute?.first ?: ok(l.gesamtschulden) ?: return nicht(m, Grund.KEINE_DATEN)
        val kasse = heute?.second ?: ok(l.kasse) ?: return nicht(m, Grund.KEINE_DATEN)
        val wert = (med * ebit - schuld + kasse) / a
        val rueckfall = ok(e.ebitTtm) == null || heute == null
        return mit(m, wert, listOf(Annahme(Art.EV_EBIT, med, true), Annahme(Art.JAHRE, sec?.jahre ?: mult.size.toDouble(), true), Annahme(Art.LEASING, if (sec != null) 0.0 else 1.0)) + (if (rueckfall) listOf(Annahme(Art.ABSCHLUSS_STATT_TTM, 1.0)) else emptyList()))
    }

    fun historicalPs(e: Eingabe): Ergebnis {
        val m = Modell.KUV_HISTORIE
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        // [0.90] Median of the page (see historicalPe)
        val band = validBand(e, Historie078.Art.KUV)
        if (band == null && e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        if (band == null && GewinnSchnitt.isSplitUnresolved(e.jahre, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = recentYears(e)
        val mult = if (e.kursHistorie.isEmpty() || GewinnSchnitt.isSplitUnresolved(e.jahre, e.splits, a)) emptyList() else j.mapNotNull { x ->
            val k = priceOnDay(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: return@mapNotNull null
            val u = x.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            (k * st / u).takeIf { it.isFinite() && it in 0.0..KUV_OBERGRENZE }
        }
        val h = bandOrMedian(band, mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        // [RM-12] Revenue of the last twelve months, otherwise that of the last financial statement
        val umsatz = e.umsatzTtm?.takeIf { it > 0 && it.isFinite() } ?: j.lastOrNull()?.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return nicht(m, Grund.KEINE_DATEN)
        val rueckfall = e.umsatzTtm?.takeIf { it > 0 && it.isFinite() } == null
        return mit(m, h.median * umsatz / a, listOf(Annahme(Art.KUV, h.median, true), Annahme(Art.JAHRE, h.jahre, true)) + (if (rueckfall) listOf(Annahme(Art.ABSCHLUSS_STATT_TTM, 1.0)) else emptyList()))
    }

    fun peOfSector(e: Eingabe): Ergebnis {
        val m = Modell.KGV_BRANCHE
        val b = e.brancheKgv?.takeIf { it > 0 && it.isFinite() } ?: return nicht(m, Grund.KEINE_BRANCHE)
        if (e.verlust) return nicht(m, Grund.VERLUST)
        val eps = earningsPerShare(e) ?: return nicht(m, Grund.KEINE_DATEN)
        return mit(m, b * eps, listOf(Annahme(Art.KGV, b, true), Annahme(Art.GEWINN_JE_AKTIE, eps)))
    }

    fun netNet(e: Eingabe): Ergebnis {
        val m = Modell.NETNET
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val j = e.jahre.maxByOrNull { it.ende } ?: return nicht(m, Grund.KEINE_DATEN)
        val u = ok(j.umlaufvermoegen) ?: return nicht(m, Grund.KEINE_DATEN)
        val v = ok(j.verbindlichkeiten) ?: return nicht(m, Grund.KEINE_DATEN)
        val je = (u - v) / a
        if (!(je > 0)) return nicht(m, Grund.NETTO_UMLAUF_NEGATIV)
        return mit(m, je, listOf(Annahme(Art.NETTO_UMLAUF_JE_AKTIE, je, true), Annahme(Art.SCHWELLE, NETNET_SCHWELLE)))
    }

    // ---------------------------------------------------------------- Overall function

    // All models in the order of Modell: one result per model, for an unsuitable category (bank, REIT) with the reason
    // BANK or REIT, otherwise with value or reason. For the report and the security page.
    fun allOf(e: Eingabe): List<Ergebnis> = Modell.entries.map { m ->
        if (!Bewertungsrouter.fitsTo(e, m)) return@map nicht(m, if (e.gattung == Gattung.BANK) Grund.BANK else Grund.REIT)
        if (m == Modell.EV_EBIT_HISTORIE && Bewertungsrouter.isFinancialSegment(e)) return@map nicht(m, Grund.FINANZSPARTE)
        if (e.jeAktieGesperrt) return@map nicht(m, Grund.KEINE_DATEN)
        val r = singleOf(m, e)
        val w = r.wertJeAktie
        // Net-net only names a lower limit far below the price and does not count
        if (m != Modell.NETNET && r.anwendbar && w != null && !isPlausible(w, e.kurs)) nicht(m, Grund.UNPLAUSIBEL, r.annahmen).copy(rawValue = w) else r
    }

    // [0.90] A history model individually (for checking the series length)
    internal fun singleModelHistory(m: Modell, e: Eingabe): Ergebnis = singleOf(m, e)

    private fun singleOf(m: Modell, e: Eingabe): Ergebnis =
        when (m) {
            Modell.DCF -> dcf(e)
            Modell.GRAHAM_ZAHL -> grahamNumber(e)
            Modell.GRAHAM_FORMEL -> grahamFormula(e)
            Modell.EPV -> earningsPowerValue(e)
            Modell.GORDON -> gordon(e)
            Modell.RESIDUAL -> residualIncome(e)
            Modell.LYNCH -> lynch(e)
            Modell.KGV_HISTORIE -> historicalPe(e)
            Modell.EV_EBIT_HISTORIE -> historicalEvEbit(e)
            Modell.KUV_HISTORIE -> historicalPs(e)
            Modell.KGV_BRANCHE -> peOfSector(e)
            Modell.NETNET -> netNet(e)
        }

    // Distance of the model value from the price in percent, relative to the price (positive: the model value is above the price).
    fun gapOf(wert: Double, kurs: Double?): Double? =
        if (kurs != null && kurs > 0 && wert.isFinite()) (wert / kurs - 1.0) * 100.0 else null

    // Margin of safety of a single model in percent of the model value: how far the price is below the value (positive)
    // or above it (negative). Null without a price. A value up to zero counts as a margin of -100 (price far above).
    fun safetyMarginPerModel(wert: Double, kurs: Double?): Double? = when {
        kurs == null || kurs <= 0 || !wert.isFinite() -> null
        wert <= 0 -> -100.0
        else -> (wert - kurs) / wert * 100.0
    }

    // Classification of a single model with the base thresholds (without scale); null without a price or for models that only name a
    // lower limit (net-net does not count towards the range and says nothing about "expensive").
    fun classificationPerModel(modell: Modell, wert: Double, kurs: Double?): Einordnung? {
        if (!modell.gesamt) return null
        return safetyMarginPerModel(wert, kurs)?.let { classificationFor(ratingFor(it)) }
    }

    enum class Lage { UNTER_SPANNE, IN_SPANNE, UEBER_SPANNE }

    // Verdict by fixed rules, measured by the margin of safety (distance of the price below the median of the models in percent
    // of the median): from KAUFEN_AB percent buy (undervalued), from VERKAUFEN_UNTER percent up to below that hold (fairly valued),
    // below VERKAUFEN_UNTER sell (overvalued). Calculation on assumptions, no investment advice.
    // The models are cautious: in the look back (ValuationBacktest, large US stocks 2012 to 2025) the price of the middle stock was USUAL_ABOVE percent above its
    // model value, and the middle half of all stocks lay between 5 and 78 % above. With thresholds of 25 % to both sides 60 % of all stocks counted as overvalued.
    // Therefore overvalued starts at the upper end of what is usual. Undervalued still needs a price below the model value: 10 %, so that even the best scale
    // (WAAGE_SCHIEBT) never calls a stock undervalued whose price is above it. The thresholds follow the usual distance, not later returns; they make the
    // verdicts more balanced, not more accurate.
    const val USUAL_ABOVE = 37.0
    const val KAUFEN_AB = 10.0
    const val VERKAUFEN_UNTER = -75.0

    // If the price is above all model values and at least this far above the median, the rating is not fairly valued:
    // all models say the same, even if the margin stays below the base threshold. Slightly more than the usual distance, otherwise it would hit the normal case.
    const val SPANNE_MARGE_MIN = 40.0

    // 1: no model value is above the price, -1: all are above it, otherwise 0.
    fun sideFor(ueberKurs: Int?, anzahl: Int): Int = when {
        ueberKurs == null || anzahl <= 0 -> 0
        ueberKurs == 0 -> 1
        ueberKurs == anzahl -> -1
        else -> 0
    }

    enum class Einstufung { KAUFEN, HALTEN, VERKAUFEN }
    enum class Einordnung { UNTERBEWERTET, FAIR, UEBERBEWERTET }

    fun ratingFor(sicherheitsmarge: Double): Einstufung = when {
        sicherheitsmarge >= KAUFEN_AB -> Einstufung.KAUFEN
        sicherheitsmarge >= VERKAUFEN_UNTER -> Einstufung.HALTEN
        else -> Einstufung.VERKAUFEN
    }

    fun classificationFor(e: Einstufung): Einordnung = when (e) {
        Einstufung.KAUFEN -> Einordnung.UNTERBEWERTET
        Einstufung.HALTEN -> Einordnung.FAIR
        Einstufung.VERKAUFEN -> Einordnung.UEBERBEWERTET
    }

    // [0.81] Scale (pros and cons of the security page, BullBear) in the verdict: it shifts both thresholds by up to
    // WAAGE_SCHIEBT percentage points (scale +100 lowers the buy threshold, -100 raises both, the sell threshold never drops), linear in between. If clearly against (scale at most
    // WAAGE_FALLE) there is no buy, at most hold: cheap with severe warning signs is often a value trap. The
    // classification (under-, fairly, overvalued) of the overall range follows the rating; the rows of the individual models use the base thresholds.
    const val WAAGE_SCHIEBT = 10.0
    const val WAAGE_FALLE = -50

    // [RM-29] Has the scale shifted the threshold that the justification sentence of the rating names? Buy names the buy threshold,
    // sell the sell threshold (it never drops, only rises with a negative scale), hold both.
    fun isStatedThresholdShifted(kaufenAb: Double, verkaufenUnter: Double, ergebnis: Einstufung): Boolean {
        val kaufen = kotlin.math.abs(kaufenAb - KAUFEN_AB) >= 0.05
        val verkaufen = kotlin.math.abs(verkaufenUnter - VERKAUFEN_UNTER) >= 0.05
        return when (ergebnis) {
            Einstufung.KAUFEN -> kaufen
            Einstufung.VERKAUFEN -> verkaufen
            else -> kaufen || verkaufen
        }
    }

    // Derivation of the rating: basis by the base thresholds, kaufenAb and verkaufenUnter after the scale, schub in
    // percentage points (positive: thresholds lowered), falle: buy set to hold because of the scale.
    class Herleitung(
        val marge: Double, val basis: Einstufung, val waage: Int?, val schub: Double,
        val kaufenAb: Double, val verkaufenUnter: Double, val falle: Boolean, val ergebnis: Einstufung,
        // [RM-11] Bank without a balance-sheet-based model (residual income): undervalued set to fairly valued
        val bankFalle: Boolean = false,
        // 1: price above all model values, -1: below all, with a margin from SPANNE_MARGE_MIN instead of fairly valued
        val spanne: Int = 0,
    )

    fun ratingDerivation(sicherheitsmarge: Double, waage: Int?, bankOhneBilanz: Boolean = false, seite: Int = 0): Herleitung {
        val basis = ratingFor(sicherheitsmarge)
        val w = waage?.coerceIn(-100, 100)
        val schub = (w ?: 0) / 100.0 * WAAGE_SCHIEBT
        val kaufenAb = KAUFEN_AB - schub
        // A good scale only lowers the buy threshold. The sell threshold never drops below the base threshold: a price
        // further above the median than the base threshold stays overvalued.
        val verkaufenUnter = VERKAUFEN_UNTER - minOf(schub, 0.0)
        val stufeRegel = when {
            sicherheitsmarge >= kaufenAb -> Einstufung.KAUFEN
            sicherheitsmarge >= verkaufenUnter -> Einstufung.HALTEN
            else -> Einstufung.VERKAUFEN
        }
        // Only towards overvalued: a buy verdict remains bound to the base threshold and scale
        val spanne = if (stufeRegel == Einstufung.HALTEN && seite > 0 && sicherheitsmarge <= -SPANNE_MARGE_MIN) 1 else 0
        val stufe = if (spanne > 0) Einstufung.VERKAUFEN else stufeRegel
        val falle = stufe == Einstufung.KAUFEN && w != null && w <= WAAGE_FALLE
        // [RM-11] A bank whose range consists only of earnings and dividend models can look cheap as a value trap
        // (weak earnings, bloated or bad loans): without a model on a book value basis there is no undervalued
        val bankFalle = stufe == Einstufung.KAUFEN && bankOhneBilanz && !falle
        return Herleitung(
            sicherheitsmarge, basis, w, schub, kaufenAb, verkaufenUnter, falle, if (falle || bankFalle) Einstufung.HALTEN else stufe, bankFalle, spanne,
        )
    }

    // anzahl: models with a value in the range, ueberKurs: of these with a value above the price (null without a price). unten and oben:
    // limits of the range. streuung: width of the range in percent of the median. abstandMedian: price against median in percent
    // (negative: price below the median). sicherheitsmarge: median against price in percent of the median (Graham, positive:
    // price is below the median). kursziel is the median; the rating follows from margin of safety and scale
    // (herleitung), the classification from the margin of safety alone (null without a price).
    class Gesamt(
        val anzahl: Int, val ueberKurs: Int?, val median: Double, val unten: Double, val oben: Double, val streuung: Double,
        val lage: Lage?, val abstandMedian: Double?, val sicherheitsmarge: Double?,
        val kursziel: Double = median,
        val waage: Int? = null,
        val bankOhneBilanz: Boolean = false,
        // Families of models, votes at the edge and spread (ValuationFamilies); null for a plain median without families
        val combined: ValuationFamilies.Combined? = null,
        val herleitung: Herleitung? = sicherheitsmarge?.let {
            // "Price above all models" must also hold for the models that vote at the edge
            ratingDerivation(it, waage, bankOhneBilanz, if (combined != null) sideFor(combined.abovePrice, combined.votes) else sideFor(ueberKurs, anzahl))
        },
        val einstufung: Einstufung? = herleitung?.ergebnis,
        // The classification follows the rating (with the scale), so that „Fair bewertet“ and „Kaufen“ never stand side by side
        val einordnung: Einordnung? = herleitung?.let { classificationFor(it.ergebnis) },
    )

    // The values that count towards the range (applicable models without net-net), ascending.
    fun valuesOf(ergebnisse: List<Ergebnis>): List<Double> =
        ergebnisse.filter { it.modell.gesamt && it.anwendbar }.mapNotNull { it.wertJeAktie?.takeIf { v -> v > 0 && v.isFinite() } }.sorted()

    // Extended valuation models (0.85: EV/FCF, entity FCF, EVA, REIT P/FFO & AFFO, dividend H-model, Rule of 40, Ohlson O-score).
    fun showsExtendedHours(e: Eingabe): Bewertungsmodelle085.Stand = Bewertungsmodelle085.allOf(e)

    // Median of the counting models as mere information if there are too few for a verdict (two to SPANNE_MIN_MODELLE minus one values);
    // otherwise null. It is no verdict: no classification, no range, no price target.
    fun infoMedian(werte: List<Double>): Double? {
        val w = werte.filter { it > 0 && it.isFinite() }.sorted()
        return if (w.size in 2 until SPANNE_MIN_MODELLE) median(w) else null
    }

    // Overall classification from the models with a value that count towards the range (not net-net); null with fewer than four (SPANNE_MIN_MODELLE).
    // waage: value of the scale (-100 to +100), null without a scale (then the base thresholds apply).
    // kennzahlenFehlen: earnings per share, market capitalization or P/E of the page are missing. Then a median above 1.8 times or below
    // 0.45 times the price is a sign of wrong inputs and leads to no verdict.
    fun overallOf(
        ergebnisse: List<Ergebnis>,
        kurs: Double?,
        waage: Int? = null,
        kennzahlenFehlen: Boolean = false,
        zusatzWerte: List<Double> = emptyList(),
        // [0.90] Value of a balance-sheet-based model that replaces residual income in the range for banks (excess return): it counts for the bank trap like the latter
        bilanzModell: Double? = null,
        // Weighted combination by families; without it every value counts the same
        combined: ValuationFamilies.Combined? = null,
    ): Gesamt? {
        val w = (valuesOf(ergebnisse) + zusatzWerte.filter { it > 0 && it.isFinite() }).sorted()
        if (w.size < SPANNE_MIN_MODELLE) return null
        val med = combined?.median ?: median(w) ?: return null
        if (Runde20.isMedianImplausible(med, kurs, kennzahlenFehlen)) return null
        val unten = combined?.lower ?: if (w.size >= VIERTEL_AB) quantileOfSorted(w, 0.25) else w.first()
        val oben = combined?.upper ?: if (w.size >= VIERTEL_AB) quantileOfSorted(w, 0.75) else w.last()
        val k = kurs?.takeIf { it > 0 && it.isFinite() }
        val lage = k?.let { if (it < unten) Lage.UNTER_SPANNE else if (it > oben) Lage.UEBER_SPANNE else Lage.IN_SPANNE }
        // [RM-11] Bank recognized by the reason BANK of the excluded models (alle()); residual income is balance-sheet-based
        // and only counts if this model itself is above the price (otherwise the balance sheet contradicts the earnings models)
        val residual = ergebnisse.firstOrNull { it.modell == Modell.RESIDUAL && it.anwendbar }?.wertJeAktie ?: bilanzModell
        val bilanzSagtGuenstig = residual != null && (k == null || residual > k)
        val bankOhneBilanz = ergebnisse.any { !it.anwendbar && it.grund == Grund.BANK } && !bilanzSagtGuenstig
        return Gesamt(
            w.size, k?.let { kk -> w.count { it > kk } }, med, unten, oben, (oben - unten) / med * 100.0,
            lage, k?.let { (it / med - 1.0) * 100.0 }, k?.let { (1.0 - it / med) * 100.0 }, waage = waage,
            bankOhneBilanz = bankOhneBilanz, combined = combined,
        )
    }

    // ---------------------------------------------------------------- Quality check

    // Piotroski, Altman, Beneish and Ohlson O-score next to the values; banks, insurers and financial securities are excluded as there
    // (all null), real estate without Altman. boersenwert in the reporting currency, only for Altman of manufacturers.
    class Pruefung(
        val piotroski: Qualitaet.Piotroski?,
        val altman: Qualitaet.Altman?,
        val beneish: Beneish.Ergebnis?,
        val ohlson: Bewertungsmodelle085.OhlsonErgebnis? = null,
        // [0.90] Manufacturers with a finance arm: Altman Z is omitted, the display names the reason
        val finanzsparte: Boolean = false,
    )

    fun qualityCheck(jahre: List<Qualitaet.Jahr>, boersenwert: Double?, sektor: String, branche: String, berichtInDollar: Double? = null): Pruefung {
        if (Qualitaet.isExcludedByTemplate(sektor, branche)) return Pruefung(null, null, null, null)
        val j = jahre.sortedBy { it.ende }
        val letztes = j.lastOrNull()
        // [0.90] Manufacturers with a finance arm: Altman Z counts the customer loans as industrial debt (Toyota 1.64 "gefaehrdet"), it is omitted
        val finanz = Qualitaet.isFinancialSegment(branche, j)
        val z = letztes?.takeIf { !finanz }?.let { l -> Qualitaet.modelVariant(sektor, branche)?.let { Qualitaet.altman(l, boersenwert, it) } }
        return Pruefung(Qualitaet.piotroski(j), z, Beneish.computeFrom(j), Bewertungsmodelle085.ohlsonOScore(j, berichtInDollar), finanz)
    }
}
