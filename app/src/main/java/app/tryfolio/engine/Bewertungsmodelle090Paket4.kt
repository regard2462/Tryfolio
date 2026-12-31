package app.tryfolio.engine

import java.time.LocalDate
import kotlin.math.pow

// [0.90] Valuation package 4 and 5 (adoptions from the counter-research, after fact checks 07 and 08): forward P/E, Weiss dividend yield theory,
// total payout model, Graham NNWC, normalized earnings, 10-Cap, Payback Time, Lao Tang, Sticker Price, PR ratio and the rows without a range value
// (expected return, Rule of X, Franchise Value). All models compute with the central cost rate (Kapitalkosten.kt), missing inputs yield no
// value, never a zero. Which model counts for which category is stated by Bewertungsrouter alone. Pure computation without network.
object Bewertungsmodelle090Paket4 {

    // ---------------------------------------------------------------- Constants

    // Total payout: payout (dividends plus net buybacks) relative to earnings, at least and at most in percent. Buybacks may briefly exceed
    // earnings (Apple 2026: dividends 15.7 and buybacks 86.4 billion on 132 billion earnings), above 120 % the value is not sustainable. The
    // app's own choice.
    const val TP_QUOTE_MIN = 25.0
    const val TP_QUOTE_MAX = 120.0
    // Years over which net buybacks are averaged (they fluctuate), and the minimum number of them with a figure
    const val TP_JAHRE = 3
    const val TP_JAHRE_MIN = 2

    // Weiss: minimum number of consecutive calendar years with dividend, and payout ratio at most (percent), per the task and the AAII article
    // (Weiss requires 25 years of uninterrupted dividends for blue chips, the app five)
    const val WEISS_JAHRE_MIN = 5
    const val WEISS_AUSSCHUETTUNG_MAX = 80.0

    // Graham NNWC (common haircuts, no primary text by Graham): receivables 75 %, inventories 50 % of book value
    const val NNWC_FORDERUNGEN = 0.75
    const val NNWC_VORRAETE = 0.5

    // Normalized earnings: at least this many years with revenue and earnings, gap between two reference dates in days at least (SEC delivers quarters)
    const val NORM_JAHRE_MIN = 7
    const val NORM_ABSTAND_TAGE = 340L

    // 10-Cap (Phil Town): owner earnings divided by 10 % yield
    const val ZEHN_CAP_RENDITE = 10.0

    // Payback Time (Phil Town): within eight years the cumulative free cash flow should reach the purchase price
    const val PAYBACK_JAHRE = 8

    // Lao Tang: years of projection, buy limit, sell limit (share of target value and price-earnings ratio), discount for high debt.
    // The source says "highly indebted" without a number: the threshold (financial debt divided by total assets) is the app's own choice.
    const val LAO_JAHRE = 3
    const val LAO_KAUF = 0.5
    const val LAO_VERKAUF = 1.5
    const val LAO_VERKAUF_KGV = 50.0
    const val LAO_ABSCHLAG_SCHULDEN = 0.7
    const val LAO_SCHULDEN_HOCH = 0.4
    // The safe rate in the denominator at least this high (percent): at 0.5 % the target value would be two hundred times the cash flow
    const val LAO_ZINS_MIN = 1.0

    // Sticker Price (Phil Town): years, minimum return, buy limit, growth cap. Town names no cap: 15 % is the app's own caution (like the models' history; at 25 % Microsoft stood at 2.6 times the price).
    const val STICKER_JAHRE = 10
    const val STICKER_RENDITE = 15.0
    const val STICKER_KAUF = 0.5
    const val STICKER_WACHSTUM_MAX = 15.0

    // Expected return: years of projection, growth bounded like the models' history (0 to 15 percent)
    const val RENDITE_JAHRE = 5

    // ---------------------------------------------------------------- Helpers

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Bewertungsmodelle085.Modell, g: Bewertungsmodelle085.Grund, a: List<Bewertungsmodelle085.Annahme> = emptyList()) =
        Bewertungsmodelle085.Ergebnis(m, null, a, false, g)

    // nebenwert: the value does not count toward the range
    private fun mit(m: Bewertungsmodelle085.Modell, wert: Double, a: List<Bewertungsmodelle085.Annahme>, nebenwert: Boolean = false): Bewertungsmodelle085.Ergebnis =
        if (wert.isFinite() && wert > 0.0) Bewertungsmodelle085.Ergebnis(m, wert, a, true, null, nebenwert)
        else nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV, a).copy(rawValue = wert.takeIf { it.isFinite() && !nebenwert }, nebenwert = nebenwert)

    private fun latestYear(e: Bewertungsmodelle.Eingabe): Qualitaet.Jahr? = Qualitaet.unitCorrected(e.jahre).maxByOrNull { it.ende }

    private fun medianPe(e: Bewertungsmodelle.Eingabe): Pair<Double?, Bewertungsmodelle085.Grund> {
        val k = Bewertungsmodelle.historicalPe(e)
        val med = k.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.KGV }?.wert?.takeIf { k.anwendbar && it > 0.0 }
        val grund = if (e.kursHistorie.isEmpty()) Bewertungsmodelle085.Grund.KEINE_KURSHISTORIE else Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE
        return med to grund
    }

    // [0.90] Years the P/E median comes from (assumption JAHRE of the P/E model); null without a median
    private fun peYears(e: Bewertungsmodelle.Eingabe): Double? =
        Bewertungsmodelle.historicalPe(e).annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.JAHRE }?.wert

    // Dividend per share of the last twelve months: the source's figure, otherwise price times yield; null without a dividend
    private fun dividendTtm(e: Bewertungsmodelle.Eingabe): Double? {
        e.dividendeJeAktie?.takeIf { it > 0.0 && it.isFinite() }?.let { return it }
        val k = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        return (e.dividendenrendite.takeIf { it > 0.0 && it.isFinite() } ?: return null).let { k * it / 100.0 }
    }

    // Payout ratio as a fraction: the source's figure, otherwise dividend divided by earnings of the last annual report
    private fun payoutShareFor(e: Bewertungsmodelle.Eingabe): Double? {
        if (e.ausschuettung.isFinite() && e.ausschuettung in 1.0..100.0) return e.ausschuettung / 100.0
        val l = latestYear(e) ?: return null
        val d = ok(l.dividenden)?.takeIf { it >= 0.0 } ?: return null
        val n = ok(l.nettogewinn)?.takeIf { it > 0.0 } ?: return null
        return (d / n).coerceIn(0.0, 1.0)
    }

    // Consecutive calendar years with at least one ex-date, counting back from the latest year. The current year counts if it already has an ex-date,
    // otherwise counting starts in the previous year. exTageMs: ex-dates in milliseconds.
    // Hand calculation: ex-dates in 2021, 2022, 2023, 2025, 2026, now 2026: 2026, 2025 counted, 2024 missing: 2 years.
    fun consecutiveYears(exTageMs: List<Long>, jetztMs: Long): Int {
        fun yearFor(ms: Long) = LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L)).year
        val jahre = exTageMs.map { yearFor(it) }.toSet()
        if (jahre.isEmpty()) return 0
        val jetzt = yearFor(jetztMs)
        var j = if (jetzt in jahre) jetzt else jetzt - 1
        var n = 0
        while (j in jahre) { n++; j-- }
        return n
    }

    // ---------------------------------------------------------------- Models in the range and secondary values

    // All models of this package in display order
    fun modelsOf(e: Bewertungsmodelle.Eingabe): List<Bewertungsmodelle085.Ergebnis> = listOf(
        forwardPeModel(e), totalPayout(e), weissModel(e), nnwc(e), normalizedEarnings(e), tenCap(e), paybackTime(e), laoTang(e), stickerPrice(e), prRatio(e),
    )

    // Forward P/E (Liu, Nissim and Thomas, Journal of Accounting Research 40(1), 2002: multiples on expected earnings value more accurately
    // than on past ones,
    // https://business.columbia.edu/sites/default/files-efs/pubfiles/318/Equity_Valuation_Using_Multiples.pdf):
    //   value per share = expected EPS of next year times appropriate forward P/E.
    // The page's own median is a trailing P/E: it belongs to earnings already made. In a normal year the earnings grew on by the usual rate, so the
    // forward P/E that matched it was lower by exactly this rate: median divided by (1 plus usual growth). Usual growth is the median of the
    // company's yearly growth rates, 0 to 15 percent, without them its growth so far, otherwise zero.
    // The value thus says something the P/E model of the history does not: expected growth above the usual one lifts it, below lowers it. Until now the
    // median was multiplied by earnings today divided by expected earnings, which cancelled out the expected earnings: for every growing company the
    // model repeated the P/E model of the history and voted twice.
    // Expected earnings are price divided by the source's forward P/E (so the currency matches the price).
    // Hand calculation: price 100, forward P/E 20 equals earnings 5, median P/E 15, usual growth 10 %: 15 divided by 1.10 equals 13.64, value 68.18.
    fun forwardPeModel(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.FORWARD_KGV
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val fkgv = e.kgvErwartet?.takeIf { it > 0.0 && it.isFinite() } ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_ERWARTETER_GEWINN)
        val (med, grund) = medianPe(e)
        if (med == null) return nicht(m, grund)
        val eps = kurs / fkgv
        val usual = (Bewertungsmodelle.medianGrowth(e.jahre) ?: Bewertungsmodelle.growthOf(e) ?: 0.0).coerceIn(0.0, Bewertungsmodelle.WACHSTUM_MAX)
        val angemessen = med / (1.0 + usual / 100.0)
        return mit(
            m, eps * angemessen,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_ERWARTET, eps, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV, angemessen, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV_ERWARTET, fkgv),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.USUAL_GROWTH, usual),
            ) + listOfNotNull(peYears(e)?.let { Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, it, true) }),
        )
    }

    // Total payout model (Boudoukh, Michaely, Richardson and Roberts, Journal of Finance 62(2), 2007: dividends plus net buybacks predict returns
    // better than the dividend alone, https://econpapers.repec.org/RePEc:bla:jfinan:v:62:y:2007:i:2:p:877-915):
    //   payout per share = dividend of the last twelve months plus net buyback per share (mean of the last three years, since buybacks fluctuate),
    //   value per share = payout times (1 plus g) divided by (cost of equity minus g), g as in the Gordon model (historical growth, at most 4 %).
    // Net buyback = buybacks minus newly issued shares (Yahoo NetCommonStockIssuance with reversed sign). Counts toward the range and then replaces
    // the Gordon model if buybacks exceed the dividend; otherwise secondary value (both compute with the same dividend).
    // Hand calculation: dividend 1.0, net buyback 2.0 per share, cost 9 %, g 2 %: 3.0 times 1.02 divided by 0.07 equals 43.71.
    fun totalPayout(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.TOTAL_PAYOUT
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val jahre = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }
        val netto = jahre.takeLast(TP_JAHRE).mapNotNull { ok(it.nettoRueckkauf) }
        if (netto.size < TP_JAHRE_MIN) return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val rueck = netto.average() / a
        if (!(rueck > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEINE_RUECKKAEUFE)
        val div = dividendTtm(e) ?: 0.0
        val gewinne = jahre.takeLast(Bewertungsmodelle.GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        if (e.gattung != Bewertungsmodelle.Gattung.REIT && (gewinne.isEmpty() || gewinne.any { it <= 0.0 })) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val gesamt = div + rueck
        val eps = Bewertungsmodelle.earningsPerShare(e)
        if (eps != null) {
            val quote = gesamt / eps * 100.0
            if (quote < TP_QUOTE_MIN || quote > TP_QUOTE_MAX) return nicht(m, Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB)
        }
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val g = (Bewertungsmodelle.growthOf(e) ?: 0.0).coerceIn(0.0, minOf(Bewertungsmodelle.GORDON_WACHSTUM_MAX, r - Bewertungsmodelle.GORDON_ABSTAND_MIN))
        val wert = gesamt * (1.0 + g / 100.0) / ((r - g) / 100.0)
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DIVIDENDE_JE_AKTIE, div, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.RUECKKAUF_JE_AKTIE, rueck, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, g),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DISKONTSATZ, r),
            ) + Bewertungsmodelle085.rateAssumptions(satz),
            nebenwert = !(rueck > div),
        )
    }

    // Weiss dividend yield theory (Geraldine Weiss, "Investment Quality Trends"; AAII article "The Weiss Approach to Value in Blue-Chip Stocks",
    // https://www.aaii.com/journal/article/the-weiss-approach-to-value-in-blue-chip-stocks): a stock is cheap when the dividend yield is near its
    // historical high, expensive near the low. Rearranged: value per share = dividend of the last twelve months divided by the mean dividend yield of the
    // last five years. The rearrangement is not a quotation of Weiss (he names high and low, the app's source only delivers the five-year average).
    // Only with at least five consecutive calendar years with dividend and a payout below 80 %. For the rule there is no independent
    // single-stock evidence (fact check 15.12.2026, note 07 no. 8; market level: Fama and French 1988): secondary value.
    // Hand calculation: dividend 3.0, mean yield 3 %: 3.0 divided by 0.03 equals 100.
    fun weissModel(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.WEISS
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val d = dividendTtm(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DIVIDENDE)
        val y5 = e.dividendenrendite5J.takeIf { it > 0.0 && it.isFinite() } ?: return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val jahre = e.dividendenJahre ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (jahre < WEISS_JAHRE_MIN) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val q = payoutShareFor(e)?.times(100.0) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (q >= WEISS_AUSSCHUETTUNG_MAX) return nicht(m, Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB)
        return mit(
            m, d / (y5 / 100.0),
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DIVIDENDE_JE_AKTIE, d, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.RENDITE_5J, y5, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, jahre.toDouble()),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.AUSSCHUETTUNG, q),
            ),
            nebenwert = true,
        )
    }

    // Strict net-net, Graham NNWC (common haircuts, no primary text by Graham; oldschoolvalue.com/?p=190): cash including short-term
    // investments at 100 %,
    // receivables at 75 %, inventories at 50 %, minus all liabilities, per share. The stricter counterpart of net-net (current assets minus liabilities
    // without haircuts) and a floor that does not count toward the range. If the figure for inventories is missing (service companies carry
    // none), they count as zero;
    // if cash, receivables or liabilities are missing, there is no value.
    // Hand calculation: cash 100, receivables 200 (150), inventories 100 (50), liabilities 250: 50 in total, with 10 shares 5.
    fun nnwc(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.NNWC
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val l = latestYear(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val kasse = ok(l.kasse)?.takeIf { it >= 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ford = ok(l.forderungen)?.takeIf { it >= 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val vor = ok(l.vorraete)?.takeIf { it >= 0.0 } ?: 0.0
        val verb = ok(l.verbindlichkeiten) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val je = (kasse + NNWC_FORDERUNGEN * ford + NNWC_VORRAETE * vor - verb) / a
        if (!(je > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV)
        return mit(
            m, je, listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.NNWC_JE_AKTIE, je, true)), nebenwert = true,
        )
    }

    // Reference dates of the net margin: from the SEC series (EPS times shares divided by revenue per date, about one year apart, latest first)
    // or from the annual reports (net earnings divided by revenue). At least NORM_JAHRE_MIN dates, otherwise null.
    fun netMargins(e: Bewertungsmodelle.Eingabe): List<Double>? {
        if (e.ebitdaBasenSec) {
            val basen = e.ebitdaBasen.sortedByDescending { it.tag }
            val gewaehlt = ArrayList<Historie078.Basis>()
            for (b in basen) {
                if (gewaehlt.isEmpty() || gewaehlt.last().tag - b.tag >= NORM_ABSTAND_TAGE) gewaehlt.add(b)
            }
            val marge = gewaehlt.mapNotNull { b ->
                val eps = ok(b.eps) ?: return@mapNotNull null
                val ak = ok(b.aktien)?.takeIf { it > 0.0 } ?: return@mapNotNull null
                val u = ok(b.umsatz)?.takeIf { it > 0.0 } ?: return@mapNotNull null
                (eps * ak / u * 100.0).takeIf { it.isFinite() }
            }
            if (marge.size >= NORM_JAHRE_MIN) return marge
        }
        val marge = Qualitaet.unitCorrected(e.jahre).mapNotNull { j ->
            val n = ok(j.nettogewinn) ?: return@mapNotNull null
            val u = ok(j.umsatz)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            (n / u * 100.0).takeIf { it.isFinite() }
        }
        return marge.takeIf { it.size >= NORM_JAHRE_MIN }
    }

    // Normalized earnings, mid-cycle (Damodaran, "Normalizing earnings": for cyclical firms estimate earnings from revenue times the mean margin over the
    // cycle, https://pages.stern.nyu.edu/~adamodar/New_Home_Page/valquestions/normearn.htm):
    //   EPS = revenue per share times median of the net margin over at least seven years, value per share = these earnings times the median of own P/E.
    // For US companies the series comes from the SEC data, otherwise from the annual reports; Yahoo delivers only four years, so there is no value there.
    // Counts for cyclicals: P/E models on today's earnings call them cheap at the peak and dear in the trough, this model is the counterweight.
    // Hand calculation: margins 2, 4, 6, 8, 10, 12, 14 percent (median 8), revenue 1000 with 100 shares (10 per share), median P/E 12: 10 times
    // 0.08 times 12 equals 9.6.
    fun normalizedEarnings(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.NORMALISIERTER_GEWINN
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val margen = netMargins(e) ?: return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN)
        val med = Bewertungsmodelle.median(margen) ?: return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE_SIEBEN)
        if (!(med > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV)
        val l = latestYear(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val umsatz = e.umsatzTtm?.takeIf { it > 0.0 && it.isFinite() } ?: ok(l.umsatz)?.takeIf { it > 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val (kgv, grund) = medianPe(e)
        if (kgv == null) return nicht(m, grund)
        val eps = umsatz / a * med / 100.0
        return mit(
            m, eps * kgv,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.MARGE_MEDIAN, med, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV, kgv, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, margen.size.toDouble()),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps),
            ),
        )
    }

    // 10-Cap (Phil Town, Rule #1, ruleoneinvesting.com blog "Calculate the buy price of a stock"): the purchase price is such that owner
    // earnings make up 10 %
    // of the price, so owner earnings times 10. Owner earnings after Greenwald (Kapitalkennzahlen.ownerEarnings: maintenance capex instead of
    // total capex).
    // Convention without return evidence: secondary value.
    // Hand calculation: owner earnings 500 with 100 shares: 500 divided by 0.10 equals 5000, per share 50.
    fun tenCap(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.ZEHN_CAP
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val oe = Kapitalkennzahlen.ownerEarnings(Qualitaet.unitCorrected(e.jahre)) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val je = oe / a
        return mit(
            m, je / (ZEHN_CAP_RENDITE / 100.0),
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.OWNER_EARNINGS_JE_AKTIE, je, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ZIELRENDITE, ZEHN_CAP_RENDITE),
            ),
            nebenwert = true,
        )
    }

    // Free cash flow per share of the latest year (last twelve months before the report), per the switch without stock-based compensation
    private fun fcfPerShare(e: Bewertungsmodelle.Eingabe, a: Double): Pair<Double, Double?>? {
        val l = latestYear(e) ?: return null
        val roh = ok(l.freierCashflowLaufend) ?: ok(l.freierCashflow) ?: ok(Kapitalkennzahlen.unleveredCashFlow(l)) ?: return null
        val abz = Aktienverguetung.sbcDeduction(l, Aktienverguetung.shouldDeductSbc(e.jahre, e.sbcModus))
        val netto = roh - abz
        return netto / a to (if (abz > 0.0 && roh > 0.0) abz / roh * 100.0 else null)
    }

    // Payback Time (Phil Town, Rule #1, blog "Calculate the buy price of a stock": six to eight years until free cash flow earns back the price):
    //   price at which the sum of the free cash flows of the next eight years, projected with past earnings growth (0 to 15 %), equals the
    //   purchase price: FCF per share times the sum of (1 plus g) to the power t for t equals 1 to 8. Eight years are the upper end of Town's range.
    // Hand calculation: FCF 10 per share, g equals 10 %: 10 times (1.1 plus 1.1^2 through 1.1^8) equals 125.80. With g equal to 0 it is 80.
    fun paybackTime(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.PAYBACK_ZEIT
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val (fcf, sbc) = fcfPerShare(e, a) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (!(fcf > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_CASHFLOW)
        val g = Bewertungsmodelle.growthOf(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val summe = (1..PAYBACK_JAHRE).sumOf { (1.0 + g / 100.0).pow(it) }
        return mit(
            m, fcf * summe,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FCF_JE_AKTIE, fcf, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, g, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, PAYBACK_JAHRE.toDouble()),
            ) + (sbc?.let { listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.SBC_ABZUG, it)) } ?: emptyList()),
            nebenwert = true,
        )
    }

    // Lao Tang (老唐, "Value Investing Praxishandbuch"; blog values.fun/posts/2212afae.html, fact check 07 no. 10): target value in three years =
    // free cash flow
    // of the third year divided by the safe rate (4 % equals 25 times), with high debt minus 30 %. Buy at no more than 50 % of the target value, sell at
    // the smaller of 150 % of the target value and 50 times earnings. The third-year cash flow is today's projected with past growth
    // (0 to 15 %). A convention without a study: secondary value.
    // Hand calculation: FCF 10 per share, g equals 0, rate 4 %: target value 10 divided by 0.04 equals 250, buy limit 125, sell limit 375 (with
    // earnings 10: limit 500).
    fun laoTang(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.LAO_TANG
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val (fcf0, sbc) = fcfPerShare(e, a) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (!(fcf0 > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_CASHFLOW)
        val g = Bewertungsmodelle.growthOf(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val zins = maxOf(satz.zins, LAO_ZINS_MIN)
        val l = latestYear(e)
        val schuldenAnteil = l?.let { x -> ok(x.gesamtschulden)?.let { s -> ok(x.bilanzsumme)?.takeIf { it > 0.0 }?.let { b -> s / b } } }
        val hoch = schuldenAnteil != null && schuldenAnteil > LAO_SCHULDEN_HOCH
        val fcf3 = fcf0 * (1.0 + g / 100.0).pow(LAO_JAHRE)
        val ziel = fcf3 / (zins / 100.0) * (if (hoch) LAO_ABSCHLAG_SCHULDEN else 1.0)
        val eps = Bewertungsmodelle.earningsPerShare(e)
        // [0.90] The sell limit is never below the buy limit (Nestle: 166 versus 190)
        val verkauf = maxOf(minOf(LAO_VERKAUF * ziel, eps?.let { LAO_VERKAUF_KGV * it } ?: Double.MAX_VALUE), ziel * LAO_KAUF)
        return mit(
            m, ziel,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FCF_JE_AKTIE, fcf3, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.SICHERER_ZINS, zins),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KAUFGRENZE, ziel * LAO_KAUF, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.VERKAUFSGRENZE, verkauf),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, g),
            ) + (if (hoch) listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ABSCHLAG_SCHULDEN, (1.0 - LAO_ABSCHLAG_SCHULDEN) * 100.0)) else emptyList()) +
                (sbc?.let { listOf(Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.SBC_ABZUG, it)) } ?: emptyList()),
            nebenwert = true,
        )
    }

    // Sticker Price (Phil Town, Rule #1, AAII article "The Rule #1 Approach to Finding Wonderful Companies"):
    //   g = smaller of past equity growth and estimated earnings growth, earnings in ten years = earnings today times (1 plus g) to the power 10,
    //   future P/E = smaller of 2 times g and the mean historical P/E, Sticker Price = earnings times P/E, discounted over ten years at 15 %.
    //   Buy limit (margin of safety) 50 % of the Sticker Price.
    // Estimated earnings growth is the analysts' for next year, without them the past earnings growth. Growth at most 15 %.
    // Hand calculation: earnings 2, g 10 %, mean P/E 25: future P/E min(20, 25) equals 20, earnings in ten years 2 times 1.1^10 equals 5.187,
    // times 20 equals
    // 103.75, divided by 1.15^10 (4.0456) equals 25.65; buy limit 12.82.
    fun stickerPrice(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.STICKER_PREIS
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val eps = Bewertungsmodelle.earningsPerShare(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val jahre = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }
        val ekWachstum = Bewertungsmodelle085.datedCagr(jahre.mapNotNull { j -> ok(j.eigenkapitalStamm)?.let { j.ende to it } }) ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_WACHSTUM)
        val epsWachstum = e.wachstumErwartet?.takeIf { it.isFinite() } ?: Bewertungsmodelle.growthOf(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_WACHSTUM)
        val g = minOf(ekWachstum, epsWachstum).coerceAtMost(STICKER_WACHSTUM_MAX)
        if (!(g > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_WACHSTUM)
        val (kgv, grund) = medianPe(e)
        if (kgv == null) return nicht(m, grund)
        val zukunft = minOf(2.0 * g, kgv)
        val preis = eps * (1.0 + g / 100.0).pow(STICKER_JAHRE) * zukunft / (1.0 + STICKER_RENDITE / 100.0).pow(STICKER_JAHRE)
        return mit(
            m, preis,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, g, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV_ZUKUNFT, zukunft, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KAUFGRENZE, preis * STICKER_KAUF, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ZIELRENDITE, STICKER_RENDITE),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, STICKER_JAHRE.toDouble()),
            ),
            nebenwert = true,
        )
    }

    // N of the PR ratio (Ding Ning): 1 from 50 % payout, 2 down to 25 %, in between 0.5 divided by the payout (fraction)
    fun prFactorN(ausschuettung: Double): Double = when {
        ausschuettung >= 0.5 -> 1.0
        ausschuettung <= 0.25 -> 2.0
        else -> 0.5 / ausschuettung
    }

    // PR ratio (市赚率, Ding Ning on Xueqiu, community convention without a study; fact check 08 no. 3.16): PR = N times P/E divided by return on
    // equity (in percent),
    // fair at PR equals 1. Rearranged: fair P/E = return in percent divided by N, value per share = EPS times fair P/E, so earnings times 100
    // times return
    // (as a fraction) divided by N. Only for stable dividend payers (payout below 90 %, three years with dividend and earnings), not for
    // cyclicals and tech.
    // Hand calculation: earnings 5, return 20 %, payout 60 % (N equals 1): 5 times 100 times 0.20 divided by 1 equals 100. At 40 % N equals
    // 1.25 and the value 80.
    fun prRatio(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.PR_RATIO
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        if (!(e.dividendenrendite > 0.0) || !(e.dividendenrendite5J > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val eps = Bewertungsmodelle.earningsPerShare(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = Bewertungsmodelle.averageRoe(e)?.takeIf { it > 0.0 } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val q = payoutShareFor(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        if (!(q > 0.0) || q * 100.0 > Bewertungsmodelle.GORDON_AUSSCHUETTUNG_MAX) return nicht(m, Bewertungsmodelle085.Grund.AUSSCHUETTUNG_AUSSERHALB)
        val gewinne = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }.takeLast(Bewertungsmodelle.GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        if (gewinne.isEmpty() || gewinne.any { it <= 0.0 }) return nicht(m, Bewertungsmodelle085.Grund.DIVIDENDE_INSTABIL)
        val n = prFactorN(q)
        return mit(
            m, eps * 100.0 * (roe / 100.0) / n,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.AUSSCHUETTUNG, q * 100.0),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FAKTOR_N, n),
            ),
            nebenwert = true,
        )
    }

    // ---------------------------------------------------------------- Rows without a range value

    // Expected annual return in percent when holding five years: earnings projected with expected (otherwise past) growth, sold at the end at own
    // median P/E, plus the dividend growing with earnings. The computation is Analysis.fairValue (the app's fair value calculator, sliders growth,
    // years, exit P/E): impliedReturn solves price equals sum of dividends and final price, discounted at i. Not a forecast, a computation on
    // assumptions.
    // analysten: the growth comes from the analysts for next year, otherwise from the history.
    class ErwarteteRendite(val rendite: Double, val wachstum: Double, val exitKgv: Double, val jahre: Int, val analysten: Boolean)

    fun expectedReturn(e: Bewertungsmodelle.Eingabe): ErwarteteRendite? {
        if (!Bewertungsrouter.showsExpectedReturn(e)) return null
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val eps = Bewertungsmodelle.earningsPerShare(e) ?: return null
        val analysten = e.wachstumErwartet?.takeIf { it.isFinite() }
        val g = (analysten ?: Bewertungsmodelle.growthOf(e) ?: return null).coerceIn(0.0, Bewertungsmodelle.WACHSTUM_MAX)
        val (kgv, _) = medianPe(e)
        // [0.90] The P/E at sale is at most today's P/E: the return to an old median (NVIDIA 45.6 versus 13.3 today) gave 47.8 % a year from re-rating alone
        val exit = (kgv ?: return null).let { med -> e.kgv?.takeIf { it > 0.0 && it.isFinite() }?.let { minOf(med, it) } ?: med }
        val fv = Analysis.fairValue(eps, kurs, g, RENDITE_JAHRE, exit, 0.0, e.dividendenrendite) ?: return null
        if (!fv.impliedReturn.isFinite()) return null
        return ErwarteteRendite(fv.impliedReturn, g, exit, RENDITE_JAHRE, analysten != null)
    }

    // Rule of X (Bessemer Venture Partners, "The Rule of X", 02.01.2024, https://www.bvp.com/atlas/the-rule-of-x): growth times multiplier plus
    // free cash flow
    // margin. Bessemer names 2 for private and 2 to 3 for listed companies, the app computes with 2. Against fair enterprise value to revenue
    // the metric explains more than the Rule of 40 (R-squared 62 versus 50 percent, Bessemer, as of late 2023). Bessemer names no mapping of the number
    // to a price: metric row without a model value. Only for software with free cash flow.
    // Hand calculation: growth 20 %, free cash flow margin 22 %: 2 times 20 plus 22 equals 62.
    const val RULE_X_MULTIPLIKATOR = 2.0

    class RuleOfX(val punktzahl: Double, val wachstum: Double, val marge: Double, val multiplikator: Double)

    fun ruleOfX(e: Bewertungsmodelle.Eingabe): RuleOfX? {
        if (!Bewertungsrouter.showsRuleOfX(e)) return null
        val r = Bewertungsmodelle085.ruleOf40(e) ?: return null
        if (!r.ausFcf) return null
        val p = r.umsatzWachstum * RULE_X_MULTIPLIKATOR + r.marge
        if (!p.isFinite()) return null
        return RuleOfX(p, r.umsatzWachstum, r.marge, RULE_X_MULTIPLIKATOR)
    }

    // Franchise Value (Greenwald, Judd, Kahn, Sonkin, "Value Investing: From Graham to Buffett and Beyond", 2001): earnings power value (EPV) minus asset
    // reproduction value (ARV). If EPV exceeds ARV, a barrier to entry keeps earnings high, otherwise not. The ARV here is rough: book value
    // without goodwill
    // and intangibles (tangible book value, otherwise book value), without adjusting the individual items. Greenwald names haircuts per item
    // that the app's
    // sources do not provide (fact check 15.12.2026, note 07 no. 17). Per share.
    // Hand calculation: EPV 40, rough ARV 25: Franchise Value 15.
    class Franchise(val epv: Double, val arv: Double, val franchise: Double)

    fun franchise(e: Bewertungsmodelle.Eingabe): Franchise? {
        if (!Bewertungsrouter.showsFranchise(e)) return null
        val epv = Bewertungsmodelle.earningsPowerValue(e).takeIf { it.anwendbar }?.wertJeAktie?.takeIf { it > 0.0 } ?: return null
        val a = Bewertungsmodelle.shareCount(e) ?: return null
        val arv = latestYear(e)?.let { ok(it.sachBuchwert)?.takeIf { v -> v > 0.0 }?.let { v -> v / a } } ?: Bewertungsmodelle.bookValue(e)?.takeIf { it > 0.0 } ?: return null
        return Franchise(epv, arv, epv - arv)
    }
}
