package app.tryfolio.engine

import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.pow

// [0.90] Valuation package 2 and 5 (new models and transparency). Everything computes with the central cost rate (Kapitalkosten.kt), no discount
// rates of its own. Missing inputs yield no value, never a zero. Pure computation without network.
//
// Integration points (everything else is here):
//  - Bewertungsmodelle085.alle() appends modelsOf() to the model list (counting models: Excess Return, EV/EBITDA history; secondary values:
//    Justified P/B, book value without AOCI, Bazin, Rankia).
//  - Bewertungsmodelle085.replacedModels() names the base models that a counting model here replaces in the range (bank: Excess Return instead of
//  residual income).
//  - Bewertungsmodelle085.Stand.zusatz holds the rows without a range value (DCF transparency, scenario DCF, bank metrics, Kiyohara,
//  EV/(EBITDA-Capex)).
object Bewertungsmodelle090 {

    // ---------------------------------------------------------------- Constants

    // Excess Return (Simply Wall St, Damodaran): perpetual growth of the excess return at most this high (percent) and at least this far below
    // the cost of equity.
    // Simply Wall St sets it to the yield of the long government bond; the 3 % cap is the app's own caution.
    const val EXCESS_WACHSTUM_MAX = 3.0
    const val ABSTAND_MIN = Bewertungsmodelle.GORDON_ABSTAND_MIN
    // Sustainable growth in the justified P/B at most this high (as in the Gordon model)
    const val PB_WACHSTUM_MAX = Bewertungsmodelle.GORDON_WACHSTUM_MAX
    // Return on equity in Excess Return bounded below (as in residual income)
    const val ROE_MIN = -50.0

    // DCF matrix: discount rate plus or minus one point, terminal growth plus or minus half a point (percentage points)
    const val MATRIX_ZINS = 1.0
    const val MATRIX_WACHSTUM = 0.5
    // Note if cost of equity minus terminal growth is below this (percentage points): the terminal value then takes off
    const val ABSTAND_WARNUNG = 3.0
    // A matrix cell with a smaller gap stays empty
    const val ABSTAND_NENNER_MIN = 1.0
    // Implied RONE (growth via reinvestment rate) above this value in percent counts as implausible
    const val RONE_MAX = 50.0
    // Years for the reinvestment rate (mean)
    const val REINVEST_JAHRE = 3

    // Scenario DCF: growth of the first five years plus or minus this many percentage points. The app's own choice without evidence (no consensus on the spread).
    const val SZENARIO_STREUUNG = 5.0

    // Bazin price ceiling: target yield default 6 % (Bazin, Brazil, tied to Brazilian interest rates, hence adjustable); years with dividend at least
    const val BAZIN_ZIEL = 6.0
    const val BAZIN_MIN_JAHRE = 3
    const val BAZIN_JAHRE = 5

    // Rankia: years of projection
    const val RANKIA_JAHRE = 10

    // EV/EBITDA history: at least this many reference dates (Yahoo gives four years)
    const val EVEBITDA_MIN_PUNKTE = 4
    // ASC 842 (US GAAP) and IFRS 16 apply to fiscal years from 2019: before that, operating leases are not in debt. Yahoo's TotalDebt includes
    // leases, the app's SEC concepts (LongTermDebt, Borrowings) do not.
    val LEASING_AB: Long = LocalDate.of(2019, 1, 1).toEpochDay()

    // Kiyohara: share of investment securities in net cash (tax on sale)
    const val KIYOHARA_WERTPAPIERE = 0.7

    // ---------------------------------------------------------------- Types

    enum class RoneHinweis { OK, KEINE_REINVESTITION, ZU_HOCH, UNTER_KAPITALKOSTEN }

    // rate: share of earnings that does not arrive as free cash flow (1 minus FCF divided by earnings), rone in percent (null without a positive rate)
    class Reinvest(val rate: Double, val rone: Double?, val hinweis: RoneHinweis)

    // zins: rows of the matrix (discount rate), wachstum: columns (terminal growth), matrix[zeile][spalte] per share (null: gap too small or
    // value not positive).
    // endwertAnteil: present value of the terminal value relative to the present value of all cash flows in percent. exitFcf: terminal value
    // divided by the
    // year-ten cash flow. exitKgv and exitEvEbitda: the terminal value expressed as a multiple of earnings and EBITDA in year ten (both in the
    // same ratio to
    // cash flow as in the mean of the cash flow years), null without the figure.
    class DcfTransparenz(
        val zins: List<Double>, val wachstum: List<Double>, val matrix: List<List<Double?>>,
        val endwertAnteil: Double, val exitFcf: Double, val exitKgv: Double?, val exitEvEbitda: Double?,
        val abstand: Double, val abstandMin: Double, val abstandWarnung: Boolean, val reinvest: Reinvest?,
    )

    class Szenario(val baer: Double, val basis: Double, val bulle: Double, val wachstum: Double, val streuung: Double)

    // ptbv: market cap divided by tangible book value, rotce: earnings to common shareholders divided by tangible book value in percent,
    // kapitalkosten: cost of
    // equity of the rate, pPpnr: market cap divided by pre-tax earnings plus provision for credit losses. Each null where the source does not carry it.
    class BankKennzahlen(val ptbv: Double?, val rotce: Double?, val kapitalkosten: Double, val pPpnr: Double?)

    // netCash: current assets plus 70 % of investment securities minus all liabilities (amount), quote: net cash divided by market cap, cnper:
    // (market cap minus net cash) divided by earnings (null if net cash or earnings not positive), mitWertpapieren: the source named securities
    class Kiyohara(val netCash: Double, val quote: Double, val cnper: Double?, val mitWertpapieren: Boolean, val finanzsparte: Boolean = false)

    class CapexMultiple(val evEbitdaCapex: Double, val evEbitda: Double, val capexAnteil: Double)

    class Zusatz(
        val dcf: DcfTransparenz? = null, val szenario: Szenario? = null, val bank: BankKennzahlen? = null,
        val kiyohara: Kiyohara? = null, val capex: CapexMultiple? = null,
        // [0.90] Package 4: expected return, Rule of X, Franchise Value (Bewertungsmodelle090Paket4)
        val rendite: Bewertungsmodelle090Paket4.ErwarteteRendite? = null, val ruleOfX: Bewertungsmodelle090Paket4.RuleOfX? = null,
        val franchise: Bewertungsmodelle090Paket4.Franchise? = null,
    ) {
        val leer: Boolean get() = dcf == null && szenario == null && bank == null && kiyohara == null && capex == null && rendite == null && ruleOfX == null && franchise == null
    }

    // Models of the additional list that are computed as secondary values and, with missing data, are not in the list of missing models
    val NEBENWERTE = setOf(
        Bewertungsmodelle085.Modell.JUSTIFIED_PB, Bewertungsmodelle085.Modell.BV_OHNE_AOCI, Bewertungsmodelle085.Modell.BAZIN, Bewertungsmodelle085.Modell.RANKIA,
        // Package 4: the secondary values
        Bewertungsmodelle085.Modell.WEISS, Bewertungsmodelle085.Modell.NNWC,
        Bewertungsmodelle085.Modell.ZEHN_CAP, Bewertungsmodelle085.Modell.PAYBACK_ZEIT, Bewertungsmodelle085.Modell.LAO_TANG, Bewertungsmodelle085.Modell.STICKER_PREIS,
        Bewertungsmodelle085.Modell.PR_RATIO,
    )

    // Models that are not in the list of missing models when they have no value: the secondary values and the total payout model (no value without buybacks)
    val OHNE_FEHLZEILE = NEBENWERTE + Bewertungsmodelle085.Modell.TOTAL_PAYOUT

    // ---------------------------------------------------------------- Helpers

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Bewertungsmodelle085.Modell, g: Bewertungsmodelle085.Grund, a: List<Bewertungsmodelle085.Annahme> = emptyList()) =
        Bewertungsmodelle085.Ergebnis(m, null, a, false, g)

    // nebenwert: the value does not count toward the range (displayed as "Nebenwert", secondary value)
    private fun mit(m: Bewertungsmodelle085.Modell, wert: Double, a: List<Bewertungsmodelle085.Annahme>, nebenwert: Boolean = false): Bewertungsmodelle085.Ergebnis =
        if (wert.isFinite() && wert > 0.0) Bewertungsmodelle085.Ergebnis(m, wert, a, true, null, nebenwert)
        else nicht(m, Bewertungsmodelle085.Grund.WERT_NEGATIV, a).copy(rawValue = wert.takeIf { it.isFinite() && !nebenwert }, nebenwert = nebenwert)

    private fun latestYear(e: Bewertungsmodelle.Eingabe): Qualitaet.Jahr? = Qualitaet.unitCorrected(e.jahre).maxByOrNull { it.ende }

    private fun marketValue(e: Bewertungsmodelle.Eingabe): Double? {
        val k = e.kurs?.takeIf { it > 0 && it.isFinite() } ?: return null
        val a = Bewertungsmodelle.shareCount(e) ?: return null
        return (k * a).takeIf { it > 0 && it.isFinite() }
    }

    // Payout ratio as a fraction: the source's figure, otherwise dividend divided by earnings of the last annual report; null without both
    private fun payoutShareFor(e: Bewertungsmodelle.Eingabe): Double? {
        if (e.ausschuettung.isFinite() && e.ausschuettung in 1.0..100.0) return e.ausschuettung / 100.0
        val l = latestYear(e) ?: return null
        val d = ok(l.dividenden)?.takeIf { it >= 0.0 } ?: return null
        val n = ok(l.nettogewinn)?.takeIf { it > 0.0 } ?: return null
        return (d / n).coerceIn(0.0, 1.0)
    }

    // Sustainable growth in percent for the justified P/B: return on equity times retention (Damodaran), without a ratio the historical growth;
    // at most PB_WACHSTUM_MAX and r minus ABSTAND_MIN, never below zero.
    fun sustainableGrowth(roe: Double, ausschuettung: Double?, historie: Double?, r: Double): Double {
        val roh = if (ausschuettung != null && roe > 0) roe * (1.0 - ausschuettung) else historie ?: 0.0
        return roh.coerceIn(0.0, minOf(PB_WACHSTUM_MAX, r - ABSTAND_MIN))
    }

    // ---------------------------------------------------------------- Models in the range and secondary values

    // All models of this package in display order. Bank models only for banks and insurers, EV/EBITDA only for category NORMAL.
    fun modelsOf(e: Bewertungsmodelle.Eingabe): List<Bewertungsmodelle085.Ergebnis> = listOf(
        excessReturn(e), justifiedPb(e), bookValueExAoci(e), historicalEvEbitda(e), bazin(e), rankia(e),
    )

    // Excess Return (Simply Wall St, https://raw.githubusercontent.com/SimplyWallSt/Company-Analysis-Model/master/MODEL.markdown, after Damodaran,
    // Valuing Financial Service Firms 2009):
    //   excess return = (return on equity minus cost of equity) times book value, terminal value = excess return divided by (cost minus growth),
    //   value per share = book value + terminal value. The excess return persists forever, grows at g (at most EXCESS_WACHSTUM_MAX, never above
    //   the rate).
    // Hand calculation: book value 100, return 15 %, cost 10 %, g 2 %: excess return 5, terminal value 5 divided by 0.08 equals 62.5, value 162.5.
    // For banks and insurers this model counts in the range instead of residual income (same model family, otherwise double).
    fun excessReturn(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.EXCESS_RETURN
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val bw = Bewertungsmodelle.bookValue(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roh = Bewertungsmodelle.averageRoe(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = roh.coerceAtLeast(ROE_MIN)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val g = satz.zins.coerceIn(0.0, minOf(EXCESS_WACHSTUM_MAX, r - ABSTAND_MIN))
        val ueber = bw * (roe - r) / 100.0
        // [0.90] A negative excess return does not grow at g: otherwise the value falls the higher the growth (Deutsche Bank)
        val gWirkt = if (ueber < 0.0) 0.0 else g
        val wert = bw + ueber / ((r - gWirkt) / 100.0)
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.BUCHWERT_JE_AKTIE, bw, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DISKONTSATZ, r),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, gWirkt),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.UEBERRENDITE_JE_AKTIE, ueber),
            ) + Bewertungsmodelle085.rateAssumptions(satz),
        )
    }

    // Justified P/B (Damodaran, https://pages.stern.nyu.edu/~adamodar/podcasts/valUGspr19/session19slides.pdf): P/B = (return minus g) divided
    // by (cost minus g),
    // value per share = P/B times book value per share. g is the sustainable growth (return times retention, at most 4 % and r minus 3 points).
    // Hand calculation: return 12 %, payout 40 % (g 7.2 %, capped at 4 %), cost 9 %, book value 50: (12 minus 4) divided by (9 minus 4) equals
    // 1.6, value 80.
    // Secondary value: the Excess Return model computes with the same family and counts.
    fun justifiedPb(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.JUSTIFIED_PB
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val bw = Bewertungsmodelle.bookValue(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = Bewertungsmodelle.averageRoe(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val g = sustainableGrowth(roe, payoutShareFor(e), Bewertungsmodelle.growthOf(e), r)
        val kbv = (roe - g) / (r - g)
        return mit(
            m, kbv * bw,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.BUCHWERT_JE_AKTIE, bw, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, g),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.FAIRES_KBV, kbv),
            ) + Bewertungsmodelle085.rateAssumptions(satz),
            nebenwert = true,
        )
    }

    // Book value without AOCI (banks and insurers): adjusted book value BV = common shareholders' equity minus the equity effect outside retained
    // earnings (Yahoo GainsLossesNotAffectingRetainedEarnings, the counterpart of AOCI); value per share = (NI divided by BV minus g)
    // divided by (r minus g) times BV divided by shares. Hartford, Lincoln National and ProAssurance report this book value themselves
    // (https://www.sec.gov/Archives/edgar/data/874766/000087476626000079/ex991earningsnewsrelease93.htm),
    // there is no study on its predictive power: secondary value. If the field is missing (for example Allianz), there is no value.
    // Hand calculation: equity 1000, AOCI minus 100, BV 1100, earnings 110 (return 10 %), g 4 %, cost 9 %, 10 shares: (10 minus 4) divided by
    // (9 minus 4) times 1100 divided by 10 equals 132.
    fun bookValueExAoci(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.BV_OHNE_AOCI
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val l = latestYear(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ek = ok(l.eigenkapitalStamm) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val aoci = ok(l.aoci) ?: return nicht(m, Bewertungsmodelle085.Grund.KEIN_AOCI)
        val bv = ek - aoci
        if (!(bv > 0)) return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ni = ok(l.nettogewinnStamm) ?: ok(l.nettogewinn) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val roe = ni / bv * 100.0
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val g = sustainableGrowth(roe, payoutShareFor(e), Bewertungsmodelle.growthOf(e), r)
        val wert = (roe - g) / (r - g) * bv / a
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.BUCHWERT_BEREINIGT, bv / a, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EK_RENDITE, roe, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_LANG, g),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.AOCI_JE_AKTIE, aoci / a),
            ) + Bewertungsmodelle085.rateAssumptions(satz),
            nebenwert = true,
        )
    }

    // EV/EBITDA against own history: median of the multiple (enterprise value divided by EBITDA) at the reference dates times EBITDA today, minus debt,
    // plus cash, per share. EBITDA = EBIT plus depreciation (fallback for the Yahoo field, empty since December 2026, Historie078.ebitdaChain).
    // Source of the
    // reference dates: the SEC series (US companies only, the page passes them in Eingabe.ebitdaBasen), otherwise the annual reports with at
    // least four dates.
    // Leases: Yahoo's debt includes lease liabilities, under US GAAP not yet before 2019 (ASC 842): earlier reference dates do not count for this source
    // (LEASING_AB). The app's SEC concepts (LongTermDebt, Borrowings) contain no leases, there every year applies.
    fun historicalEvEbitda(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.EV_EBITDA_HISTORIE
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val a = Bewertungsmodelle.shareCount(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        // [0.90] The median of the page's band (same source, same weekly series) takes precedence. Without a band: the SEC reference dates; if they
        // do not have
        // enough dates with EBITDA (Microsoft, Exxon: no Operating Income or no depreciation), the annual reports, never an empty row.
        val band = e.historie[Historie078.Art.EV_EBITDA]?.takeIf { it.median > 0 && it.median.isFinite() && it.n >= EVEBITDA_MIN_PUNKTE }
        if (band == null && e.kursHistorie.isEmpty()) return nicht(m, Bewertungsmodelle085.Grund.KEINE_KURSHISTORIE)
        if (band == null && GewinnSchnitt.isSplitUnresolved(e.jahre, e.splits, a)) return nicht(m, Bewertungsmodelle085.Grund.SPLIT)
        var sec = e.ebitdaBasen.isNotEmpty() && e.ebitdaBasenSec
        fun multiplesHistory(roh: List<Historie078.Basis>, quelleSec: Boolean): List<Historie078.Punkt> {
            val basen = if (quelleSec) roh else roh.filter { it.tag >= LEASING_AB }
            return Historie078.seriesOf(Historie078.Art.EV_EBITDA, basen, e.kursHistorie, 1.0)
                .filter { it.wert.isFinite() && it.wert > 0.0 && it.wert <= Bewertungsmodelle.EV_EBIT_OBERGRENZE }
        }
        var mult = if (band != null) emptyList() else multiplesHistory(if (e.ebitdaBasen.isNotEmpty()) e.ebitdaBasen else Historie078.basesFromYears(e.jahre, e.splits, a), sec)
        if (band == null && mult.size < EVEBITDA_MIN_PUNKTE && sec) {
            sec = false
            mult = multiplesHistory(Historie078.basesFromYears(e.jahre, e.splits, a), false)
        }
        if (band == null && mult.size < EVEBITDA_MIN_PUNKTE) return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE)
        val med = band?.median ?: Bewertungsmodelle.median(mult.map { it.wert }) ?: return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_STICHTAGE)
        // [0.90] Years the history covers (not the number of reference dates): first to last week of the band, otherwise first to last reference date plus one report
        val jahre = if (band != null) Bewertungsmodelle.bandYears(band) else if (mult.size < 2) mult.size.toDouble() else (mult.last().tag - mult.first().tag) / 365.25 + 1.0
        val l = latestYear(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ebit = ok(e.ebitTtm) ?: ok(l.ebit) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val da = ok(l.abschreibungen)?.let { abs(it) } ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val ebitda = ebit + da
        if (!(ebitda > 0.0)) return nicht(m, Bewertungsmodelle085.Grund.KEIN_EBITDA)
        val heute = Bewertungsmodelle.currentNetDebt(e)
        val schuld = heute?.first ?: ok(l.gesamtschulden) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val kasse = heute?.second ?: ok(l.kasse) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val wert = (med * ebitda - schuld + kasse) / a
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.EV_EBITDA, med, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, jahre, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.LEASING, if (sec) 0.0 else 1.0),
            ),
        )
    }

    // Dividend per share of the last years with dividends (share count converted to today's shares), oldest first
    private fun dividendsPerShare(e: Bewertungsmodelle.Eingabe): List<Double> {
        val a = Bewertungsmodelle.shareCount(e)
        return Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }.mapNotNull { x ->
            val d = ok(x.dividenden)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val st = GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: a ?: return@mapNotNull null
            (d / st).takeIf { it.isFinite() && it > 0.0 }
        }.takeLast(BAZIN_JAHRE)
    }

    // Bazin price ceiling (Decio Bazin, Brazil; Status Invest and Investidor10 show it as "preco teto",
    // https://investidor10.com.br/conteudo/preco-justo-das-acoes-graham-x-bazin-103692/):
    // price ceiling = mean dividend per share of the last five years (for a shorter series the whole period, at least three years) divided by
    // the target yield.
    // The 6 % are tied to Brazilian interest rates and adjustable. Convention without return evidence: secondary value. Related to Gordon with
    // g equal to 0.
    // Hand calculation: dividends per share 1.0, 1.2, 1.4 (mean 1.2), target 6 %: 1.2 divided by 0.06 equals 20.
    fun bazin(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.BAZIN
        val ziel = e.bazinZiel.takeIf { it.isFinite() && it > 0.0 } ?: BAZIN_ZIEL
        val d = dividendsPerShare(e)
        if (d.isEmpty()) return nicht(m, Bewertungsmodelle085.Grund.KEINE_DIVIDENDE)
        if (d.size < BAZIN_MIN_JAHRE) return nicht(m, Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE)
        val mittel = d.average()
        return mit(
            m, mittel / (ziel / 100.0),
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DIVIDENDE_JE_AKTIE, mittel, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.ZIELRENDITE, ziel, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, d.size.toDouble()),
            ),
            nebenwert = true,
        )
    }

    // Rankia half growth (Rankia blog "Toros, osos y borricos", 25.08.2006): project EPS ten years with half of the past growth,
    // times the mean historical P/E, discounted at the cost of equity of the central rate (the blog names the bond yield, the app computes with
    // one rate).
    // Hand calculation: earnings 2, growth 10 % (half 5 %), P/E 15, cost 9 %: 2 times 1.05^10 times 15 divided by 1.09^10 equals 20.64.
    // Convention without return evidence, related to the P/E history model: secondary value.
    fun rankia(e: Bewertungsmodelle.Eingabe): Bewertungsmodelle085.Ergebnis {
        val m = Bewertungsmodelle085.Modell.RANKIA
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Bewertungsmodelle085.Grund.UNPASSENDE_GATTUNG)
        val eps = Bewertungsmodelle.earningsPerShare(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val kgv = Bewertungsmodelle.historicalPe(e)
        val med = kgv.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.KGV }?.wert?.takeIf { kgv.anwendbar && it > 0.0 }
            ?: return nicht(m, if (e.kursHistorie.isEmpty()) Bewertungsmodelle085.Grund.KEINE_KURSHISTORIE else Bewertungsmodelle085.Grund.ZU_WENIG_JAHRE)
        val g = Bewertungsmodelle.growthOf(e) ?: return nicht(m, Bewertungsmodelle085.Grund.KEINE_DATEN)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val halb = g / 2.0
        val wert = eps * (1.0 + halb / 100.0).pow(RANKIA_JAHRE) * med / (1.0 + r / 100.0).pow(RANKIA_JAHRE)
        return mit(
            m, wert,
            listOf(
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.WACHSTUM_KURZ, halb, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.KGV, med, true),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.GEWINN_JE_AKTIE, eps),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.JAHRE, RANKIA_JAHRE.toDouble()),
                Bewertungsmodelle085.Annahme(Bewertungsmodelle085.Art.DISKONTSATZ, r),
            ) + Bewertungsmodelle085.rateAssumptions(satz),
            nebenwert = true,
        )
    }

    // ---------------------------------------------------------------- Rows without a range value

    fun extrasOf(e: Bewertungsmodelle.Eingabe): Zusatz {
        if (e.jeAktieGesperrt) return Zusatz()
        return Zusatz(
            dcf = dcfTransparency(e), szenario = scenarioAnalysis(e), bank = bankMetrics(e), kiyohara = kiyohara(e), capex = evEbitdaCapex(e),
            rendite = Bewertungsmodelle090Paket4.expectedReturn(e), ruleOfX = Bewertungsmodelle090Paket4.ruleOfX(e), franchise = Bewertungsmodelle090Paket4.franchise(e),
        )
    }

    // Is the gap between cost and terminal growth below ABSTAND_WARNUNG? The terminal value then grows strongly (denominator near zero).
    fun isSpreadTooNarrow(r: Double, gt: Double): Boolean = (r - gt) < ABSTAND_WARNUNG

    // Value comparison per share of the DCF with changed rate and terminal growth; null if the gap is too small or the value is not positive
    private fun dcfValue(b: Bewertungsmodelle.DcfBasis, g: Double, r: Double, gt: Double): Double? {
        if (!(r - gt >= ABSTAND_NENNER_MIN)) return null
        val k = Bewertungsmodelle.dcfCore(b.basis, g, r, gt)
        return (k.summe + k.ende + b.kasseJeAktie).takeIf { it.isFinite() && it > 0.0 }
    }

    // DCF transparency (Damodaran, "Terminal Value: The tail that wags the dog": terminal value often three quarters and more,
    // https://pages.stern.nyu.edu/~adamodar/pdfiles/country/TerminalValue.pdf):
    //  - Terminal value share: present value of the terminal value divided by present value of all cash flows (without cash), in percent.
    //  - Matrix: discount rate plus or minus MATRIX_ZINS, terminal growth plus or minus MATRIX_WACHSTUM, center equals DCF value.
    //  - Exit multiples: terminal value in year ten divided by the cash flow (and, where known, by earnings and EBITDA of year ten, which stand
    //  in the same
    //    ratio to cash flow as in the mean of the same years, not like today's earnings).
    //  - Reinvestment (McKinsey, Valuation: value = NOPLAT times (1 minus g/RONIC) divided by (WACC minus g)): rate = 1 minus FCF divided by
    //  earnings (mean of
    //    the years), implied RONE = terminal growth divided by rate. Note if rate not positive, RONE above 50 % or below cost of equity
    //    (terminal growth above zero).
    // Hand calculation of the shares: basis 100, g 0, gt 0, r 10: terminal present value 385.54 of 1000 equals 38.55 %, exit multiple 1/0.10 equals 10.
    fun dcfTransparency(e: Bewertungsmodelle.Eingabe): DcfTransparenz? {
        if (!Bewertungsrouter.fitsTo(e, Bewertungsmodelle.Modell.DCF)) return null
        val b = Bewertungsmodelle.dcfBasis(e).first ?: return null
        val r = b.satz.eigenkapital
        val gt = b.terminalGrowth
        val k = Bewertungsmodelle.dcfCore(b.basis, b.g, r, gt)
        val barwert = k.summe + k.ende
        if (!(barwert > 0.0)) return null
        val zins = listOf(r - MATRIX_ZINS, r, r + MATRIX_ZINS)
        val wachstum = listOf(gt - MATRIX_WACHSTUM, gt, gt + MATRIX_WACHSTUM)
        val matrix = zins.map { z -> wachstum.map { w -> dcfValue(b, b.g, z, w) } }
        val multiplikator = (1.0 + gt / 100.0) / ((r - gt) / 100.0)
        // Earnings and EBITDA on the same basis as the cash flow (mean of the same years), otherwise the mean would be compared with today's earnings
        val exitKgv = earningsBasisPerShare(e, b)?.let { multiplikator * b.basis / it }
        val l = latestYear(e)
        val ebitda = ebitdaBase(e)
        val exitEv = ebitda?.let { eb ->
            val schuld = Bewertungsmodelle085.currentDebt(e, l)
            val kasse = Bewertungsmodelle085.currentCash(e, l)
            // Total terminal value to shareholders in year ten plus today's net debt (assumed to stay the same), divided by EBITDA in year ten
            val tv = multiplikator * b.basis * b.aktien * k.faktor
            ((tv + schuld - kasse) / (eb * k.faktor)).takeIf { it.isFinite() && it > 0.0 }
        }
        // smallest gap in the matrix: lowest discount rate, highest terminal growth
        val abstandMin = (r - MATRIX_ZINS) - (gt + MATRIX_WACHSTUM)
        return DcfTransparenz(
            zins, wachstum, matrix, k.ende / barwert * 100.0, multiplikator, exitKgv, exitEv,
            r - gt, abstandMin, isSpreadTooNarrow(abstandMin, 0.0), reinvest(e, gt, r),
        )
    }

    // EPS on the basis of the DCF cash flow: mean of the net earnings of the same years, divided by the same shares. The last year uses the
    // trailing EPS (price divided by P/E) where the cash flow is trailing. Null on a loss, missing earnings of a year, or mean not positive.
    // Hand calculation: cash flow 2, 4, 12 equals mean 6, earnings 3, 6, 15 equals mean 8: ratio 0.75, with a terminal multiple of 10 this
    // gives an exit P/E of 7.5
    // (today's earnings 15 would give 4 and would pit the mean against the peak value).
    private fun earningsBasisPerShare(e: Bewertungsmodelle.Eingabe, b: Bewertungsmodelle.DcfBasis): Double? {
        if (e.verlust) return null
        val j = e.jahre.sortedBy { it.ende }.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE)
        val werte = ArrayList<Double>()
        for ((i, x) in j.withIndex()) {
            val letztes = i == j.lastIndex
            val fcf = (if (letztes) x.freierCashflowLaufend ?: x.freierCashflow else x.freierCashflow)?.takeIf { it.isFinite() } ?: continue
            val laufend = if (letztes && x.freierCashflowLaufend != null) Bewertungsmodelle.earningsPerShare(e) else null
            werte.add(laufend ?: (ok(x.nettogewinn)?.let { it / b.aktien } ?: return null))
        }
        return werte.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() && it > 0.0 }
    }

    // EBITDA (EBIT plus depreciation) as the mean of the years of the DCF cash flow (the years with a figure), null without a figure or if mean not positive
    private fun ebitdaBase(e: Bewertungsmodelle.Eingabe): Double? {
        val j = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE)
        val w = j.mapNotNull { x -> ok(x.ebit)?.let { eb -> ok(x.abschreibungen)?.let { da -> eb + abs(da) } } }
        return w.takeIf { it.isNotEmpty() }?.average()?.takeIf { it.isFinite() && it > 0.0 }
    }

    // Reinvestment rate and implied RONE from the mean of the last years with earnings and free cash flow
    fun reinvest(e: Bewertungsmodelle.Eingabe, gt: Double, r: Double): Reinvest? {
        val j = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }.takeLast(REINVEST_JAHRE)
        var fcf = 0.0
        var ni = 0.0
        var n = 0
        for (x in j) {
            val f = ok(x.freierCashflow) ?: ok(Kapitalkennzahlen.unleveredCashFlow(x)) ?: continue
            val g = ok(x.nettogewinn) ?: continue
            fcf += f; ni += g; n++
        }
        if (n == 0 || !(ni > 0.0)) return null
        val rate = 1.0 - fcf / ni
        if (!(rate > 0.0)) return Reinvest(rate, null, RoneHinweis.KEINE_REINVESTITION)
        val rone = gt / rate
        val hinweis = when {
            rone > RONE_MAX -> RoneHinweis.ZU_HOCH
            gt > 0.0 && rone < r -> RoneHinweis.UNTER_KAPITALKOSTEN
            else -> RoneHinweis.OK
        }
        return Reinvest(rate, rone, hinweis)
    }

    // Scenario DCF: the same DCF with the growth of the first five years minus and plus SZENARIO_STREUUNG percentage points (bear, bull), base unchanged.
    // A bandwidth, not a range value and no probabilities (no pseudo-precision).
    fun scenarioAnalysis(e: Bewertungsmodelle.Eingabe): Szenario? {
        if (!Bewertungsrouter.fitsTo(e, Bewertungsmodelle.Modell.DCF)) return null
        val b = Bewertungsmodelle.dcfBasis(e).first ?: return null
        val r = b.satz.eigenkapital
        val gt = b.terminalGrowth
        val basis = dcfValue(b, b.g, r, gt) ?: return null
        val baer = dcfValue(b, b.g - SZENARIO_STREUUNG, r, gt) ?: return null
        val bulle = dcfValue(b, b.g + SZENARIO_STREUUNG, r, gt) ?: return null
        return Szenario(baer, basis, bulle, b.g, SZENARIO_STREUUNG)
    }

    // P/TBV versus ROTCE and P/PPNR for banks and insurers. ROTCE = earnings to common shareholders of the last fiscal year divided by the
    // tangible book value
    // of the latest quarter (otherwise of the year).
    // PPNR (Pre-Provision Net Revenue) = pre-tax earnings plus provision for credit losses (expense); Yahoo carries both, insurers lack the provision.
    // Hand calculation: market cap 300, TBV 100, common earnings 20: P/TBV 3.0, ROTCE 20 %; pre-tax 28 plus provision 7 equals PPNR 35: P/PPNR
    // 300/35 equals 8.57.
    fun bankMetrics(e: Bewertungsmodelle.Eingabe): BankKennzahlen? {
        if (!Bewertungsrouter.fitsTo(e, Bewertungsmodelle085.Modell.EXCESS_RETURN)) return null
        val l = latestYear(e) ?: return null
        val bw = marketValue(e)
        // [0.90] Tangible book value of the latest quarter before that of the fiscal year: the market cap is today's (Allianz 4.1x instead of 3.8x)
        val tbv = ok(l.sachBuchwertQuartal)?.takeIf { it > 0.0 } ?: ok(l.sachBuchwert)?.takeIf { it > 0.0 }
        val ni = ok(l.nettogewinnStamm) ?: ok(l.nettogewinn)
        val ptbv = if (bw != null && tbv != null) bw / tbv else null
        val rotce = if (tbv != null && ni != null) ni / tbv * 100.0 else null
        val ppnr = ok(l.vorsteuergewinn)?.let { v -> ok(l.kreditvorsorge)?.let { v + it } }?.takeIf { it > 0.0 }
        val pPpnr = if (bw != null && ppnr != null) bw / ppnr else null
        if (ptbv == null && rotce == null && pPpnr == null) return null
        return BankKennzahlen(ptbv, rotce, Kapitalkosten.equityOf(e), pPpnr)
    }

    // Kiyohara net cash (Diamond Online, https://diamond.jp/articles/-/399871; kabukiso,
    // https://kabukiso.com/column/security/monex_scouter_net_cash.html):
    //   net cash = current assets + 70 % of investment securities minus all liabilities (70 % because of the tax when selling the securities),
    //   net cash ratio = net cash divided by market cap (1 means: the company can be had for free),
    //   CNPER = (market cap minus net cash) divided by earnings, equals P/E times (1 minus ratio); only with positive net cash and earnings.
    // Contradiction among sources: ny-o.biz says "current assets minus inventories", Diamond and kabukiso deduct no inventories.
    // The app follows the two, no inventory deduction.
    // Securities: Yahoo AvailableForSaleSecurities, otherwise InvestmentinFinancialAssets, otherwise InvestmentsAndAdvances; without the field
    // the addition stands without securities.
    // Hand calculation: current assets 500, securities 200 (70 % equals 140), liabilities 400: net cash 240; market cap 600: ratio 0.40;
    // earnings 40: CNPER (600 minus 240) divided by 40 equals 9.
    fun kiyohara(e: Bewertungsmodelle.Eingabe): Kiyohara? {
        if (!Bewertungsrouter.fitsTo(e, Bewertungsmodelle.Modell.NETNET)) return null
        val l = latestYear(e) ?: return null
        val bw = marketValue(e) ?: return null
        val ca = ok(l.umlaufvermoegen) ?: return null
        val tl = ok(l.verbindlichkeiten) ?: return null
        val wp = ok(l.wertpapiere)?.takeIf { it >= 0.0 }
        val netCash = ca + KIYOHARA_WERTPAPIERE * (wp ?: 0.0) - tl
        val a = Bewertungsmodelle.shareCount(e)
        val eps = Bewertungsmodelle.earningsPerShare(e)
        val ni = if (eps != null && a != null) eps * a else ok(l.nettogewinn)
        val cnper = if (netCash > 0.0 && ni != null && ni > 0.0) (bw - netCash) / ni else null
        return Kiyohara(netCash, netCash / bw, cnper, wp != null, Bewertungsrouter.isFinancialSegment(e))
    }

    // Capital-intensive industries: utilities, telecom, industrials (Yahoo sector and industry)
    fun isCapitalIntensive(sektor: String, branche: String): Boolean {
        val s = sektor.lowercase()
        val b = branche.lowercase()
        return s.contains("utilities") || s.contains("industrials") || b.contains("telecom")
    }

    // EV/(EBITDA minus Capex) for capital-intensive industries: enterprise value against what remains of EBITDA after capital expenditure.
    // EBITDA and capex from the last annual report, enterprise value from today's market cap plus debt minus cash. Only with a positive denominator.
    // Hand calculation: enterprise value 1000, EBITDA 200, capex 80: 1000 divided by 120 equals 8.33 (EV/EBITDA 5.0, capex 40 % of EBITDA).
    fun evEbitdaCapex(e: Bewertungsmodelle.Eingabe): CapexMultiple? {
        if (!Bewertungsrouter.fitsTo(e, Bewertungsmodelle.Modell.EV_EBIT_HISTORIE) || !isCapitalIntensive(e.sektor, e.branche)) return null
        val l = latestYear(e) ?: return null
        val bw = marketValue(e) ?: return null
        val ebit = ok(l.ebit) ?: return null
        val da = ok(l.abschreibungen)?.let { abs(it) } ?: return null
        val capex = ok(l.capex)?.let { abs(it) } ?: return null
        val ebitda = ebit + da
        if (!(ebitda > 0.0) || !(ebitda - capex > 0.0)) return null
        val heute = Bewertungsmodelle.currentNetDebt(e)
        val schuld = heute?.first ?: ok(l.gesamtschulden) ?: return null
        val kasse = heute?.second ?: ok(l.kasse) ?: return null
        val ev = bw + schuld - kasse
        if (!(ev > 0.0)) return null
        return CapexMultiple(ev / (ebitda - capex), ev / ebitda, capex / ebitda * 100.0)
    }
}
