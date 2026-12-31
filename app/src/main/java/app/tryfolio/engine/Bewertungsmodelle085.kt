package app.tryfolio.engine

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

// [0.85] Extended valuation and quality models (100 % from existing statement, price and country data):
//  1. EV/FCF history, entity FCF yield model (incl. net cash/debt) and entity FCF reverse DCF
//  2. ROIC-WACC spread & EVA valuation (with dynamic WACC incl. Damodaran country premium)
//  3. REIT-specific P/FFO and AFFO discount model (FFO = net income + depreciation)
//  4. 2-phase dividend H-model (Fuller-Hsia) + total shareholder yield (dividend + buybacks) & Chowder number
//  5. Rule of 40 (software/SaaS) + Ohlson O-score (1980, crisis-proof insolvency score also for buyback companies)
// Pure calculation without network fetch and without Android dependencies.
object Bewertungsmodelle085 {

    // ---------------------------------------------------------------- Constants

    const val WACC_MIN = 5.0
    const val WACC_MAX = 15.0
    const val STANDARD_STEUER = 0.25
    // [0.90] Upper limit of the tax rate with which after-tax interest is added back (Yahoo path and SEC series calculate with the same rate)
    const val STEUER_MAX = 0.40

    // [0.90] Effective tax rate of a year: tax expense divided by pre-tax result, limited to 0 to 40 %; without a positive pre-tax result or without information 25 %.
    // satz: already formed rate of the year (Yahoo: annualTaxRateForCalcs), applies like the quotient of tax expense and pre-tax result
    fun effectiveTaxRate(steuer: Double? = null, vorSteuern: Double? = null, satz: Double? = null): Double {
        val q = if (steuer != null && vorSteuern != null && steuer.isFinite() && vorSteuern.isFinite() && vorSteuern > 0.0) steuer / vorSteuern else satz
        return q?.takeIf { it.isFinite() }?.coerceIn(0.0, STEUER_MAX) ?: STANDARD_STEUER
    }

    const val EV_FCF_OBERGRENZE = 120.0
    const val FCF_WACHSTUM_MAX = 20.0
    const val FCF_DAUERWACHSTUM = 2.5
    const val FCF_PHASE = 5
    const val REVERSE_DCF_MIN = -30.0
    const val REVERSE_DCF_MAX = 80.0

    // Persistence of the excess return in the EVA model: the app's own choice without evidence (residual income uses 0.9 according to the S-RIM method,
    // see Bewertungsmodelle.RESIDUAL_BLEIBT). Stays at 0.75 until a source is available.
    const val EVA_OMEGA = 0.75
    const val EVA_ROIC_MAX = 50.0

    const val REIT_P_FFO_OBERGRENZE = 80.0
    const val REIT_WACHSTUM_MAX = 8.0
    const val REIT_DAUERWACHSTUM = 2.0
    const val REIT_CAPEX_ANTEIL_MAX = 0.25
    const val REIT_AFFO_RUECKFALL = 0.85

    const val H_MODEL_HALBWERTSZEIT = 5.0
    const val H_MODEL_G_LANG = 2.5
    const val H_MODEL_G_KURZ_MAX = 12.0
    const val H_MODEL_ABSTAND_MIN = 2.5

    const val RULE40_STARK = 40.0
    const val RULE40_SOLIDE = 25.0

    // Ohlson (1980, Journal of Accounting Research 18(1), 109 to 131): US GNP price index (base 1968 = 100, extrapolated to today's price
    // level). The coefficients are the original values of the study (data 1970 to 1976); they have not been re-estimated for today's companies.
    // [0.90] Danger from O > 0, that is P = 1/(1+e^-O) > 50 % (https://metricgate.com/docs/ohlson-o-score-bankruptcy/); previously 0.38 (P > 59
    // %) without evidence.
    const val OHLSON_GNP_INDEX = 700.0
    // [0.90] Unit of total assets in the SIZE term: US dollars (units), divided by the GNP price index (1968 equals 100); balance sheets in
    // another currency are first converted into dollars. Rationale (15.12.2026, second round): no retrievable text could evidence the wording
    // of the study (JSTOR, Scribd and Semantic Scholar block, the copy at Ryerson has no valid certificate); the replications name dollars
    // (FinanceToolkit: "in the units of the statements"; replication at CBS: mean of SIZE 13.4, so dollars; a comment in fonrex issue 91:
    // "total assets are in dollars, as Ohlson (1980) writes", not checked against the text). Decisive is the test with the figures of the study
    // itself: its cutoff is at P = 3.8 % (O = minus 3.23). A healthy industrial company (debt 45 % of total assets, working capital ratio 0.25,
    // profit 5 % of total assets) has O = 0.45 before the SIZE term and SIZE for total assets of 60 million dollars divided by index 130: in
    // dollars 13.0 (O minus 4.9, P 0.8 %), in thousands 6.1 (P 11 %, above the cutoff), in millions minus 0.8 (P 68 %). Only dollars keep
    // healthy companies below the cutoff of the study. For SAP: 0.09 % in dollars, 10 % in millions.
    const val OHLSON_EINHEIT = 1.0
    const val OHLSON_GEFAHR_AB = 0.0
    const val OHLSON_AUFMERKSAM_AB = -1.0

    // ---------------------------------------------------------------- Types

    // gesamt: whether the model value counts towards the overall range (Rule-of-40 EV/revenue is an indicative orientation for SaaS).
    enum class Modell(val gesamt: Boolean = true) {
        EV_FCF_HISTORIE,
        FCF_YIELD,
        EVA,
        REIT_P_FFO,
        REIT_AFFO,
        DIVIDEND_H_MODEL,
        RULE_OF_40_EV_UMSATZ(false),
        // [0.90] Package 2 and 5 (Bewertungsmodelle090): excess return replaces residual income in the range for banks, EV/EBITDA history counts;
        // the others are side values (do not count)
        EXCESS_RETURN,
        EV_EBITDA_HISTORIE,
        JUSTIFIED_PB(false),
        BV_OHNE_AOCI(false),
        BAZIN(false),
        RANKIA(false),
        // [0.90] Package 4 and 5 (Bewertungsmodelle090Paket4): forward P/E counts, total payout counts or is a side value (see Ergebnis.nebenwert),
        // the others are side values
        FORWARD_KGV,
        TOTAL_PAYOUT,
        WEISS(false),
        NNWC(false),
        // counts for cyclicals: their earnings of today are those of one phase of the cycle
        NORMALISIERTER_GEWINN,
        ZEHN_CAP(false),
        PAYBACK_ZEIT(false),
        LAO_TANG(false),
        STICKER_PREIS(false),
        PR_RATIO(false),
        // The app's own model (GrowthFade)
        GROWTH_FADE,
    }

    enum class Grund {
        UNPASSENDE_GATTUNG,
        KEINE_DATEN,
        KEIN_CASHFLOW,
        KEINE_KURSHISTORIE,
        ZU_WENIG_JAHRE,
        SPLIT,
        KEINE_DIVIDENDE,
        DIVIDENDE_INSTABIL,
        KEIN_SAAS,
        WERT_NEGATIV,
        UNPLAUSIBEL,
        // [0.90] The field equity effect without retained earnings (AOCI) is missing at the source; no positive EBITDA
        KEIN_AOCI,
        KEIN_EBITDA,
        // fewer than four reference dates with EBITDA (EV/EBITDA history)
        ZU_WENIG_STICHTAGE,
        // [0.90] Package 4: no expected earnings from analysts, no net buybacks, payout outside the limits of the model, no growth,
        // fewer than seven years for the average margin
        KEIN_ERWARTETER_GEWINN,
        KEINE_RUECKKAEUFE,
        AUSSCHUETTUNG_AUSSERHALB,
        KEIN_WACHSTUM,
        ZU_WENIG_JAHRE_SIEBEN,
    }

    enum class Art(val einheit: Bewertungsmodelle.Einheit) {
        EV_FCF(Bewertungsmodelle.Einheit.FAKTOR),
        FCF_YIELD(Bewertungsmodelle.Einheit.PROZENT),
        WACC(Bewertungsmodelle.Einheit.PROZENT),
        ROIC(Bewertungsmodelle.Einheit.PROZENT),
        SPREAD(Bewertungsmodelle.Einheit.PROZENT),
        EVA_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        LAENDERPRAEMIE(Bewertungsmodelle.Einheit.PROZENT),
        FFO_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        AFFO_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        P_FFO(Bewertungsmodelle.Einheit.FAKTOR),
        DIVIDENDE_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        WACHSTUM_KURZ(Bewertungsmodelle.Einheit.PROZENT),
        WACHSTUM_LANG(Bewertungsmodelle.Einheit.PROZENT),
        HALBWERTSZEIT(Bewertungsmodelle.Einheit.ZAHL),
        DISKONTSATZ(Bewertungsmodelle.Einheit.PROZENT),
        RULE_OF_40(Bewertungsmodelle.Einheit.PROZENT),
        EV_UMSATZ(Bewertungsmodelle.Einheit.FAKTOR),
        JAHRE(Bewertungsmodelle.Einheit.ZAHL),
        NETTOKASSE_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        // [0.90] Components of the cost of equity (Kapitalkosten.kt)
        SICHERER_ZINS(Bewertungsmodelle.Einheit.PROZENT),
        ZINS_QUELLE(Bewertungsmodelle.Einheit.ZAHL),
        RISIKOPRAEMIE(Bewertungsmodelle.Einheit.PROZENT),
        BETA(Bewertungsmodelle.Einheit.ZAHL),
        // [0.90] Package 2 and 5
        BUCHWERT_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        BUCHWERT_BEREINIGT(Bewertungsmodelle.Einheit.GELD),
        AOCI_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        UEBERRENDITE_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        EK_RENDITE(Bewertungsmodelle.Einheit.PROZENT),
        FAIRES_KBV(Bewertungsmodelle.Einheit.FAKTOR),
        EV_EBITDA(Bewertungsmodelle.Einheit.FAKTOR),
        KGV(Bewertungsmodelle.Einheit.FAKTOR),
        GEWINN_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        ZIELRENDITE(Bewertungsmodelle.Einheit.PROZENT),
        // Note without a number: 1 = the debt contains leasing (Yahoo), 0 = without leasing (SEC)
        LEASING(Bewertungsmodelle.Einheit.ZAHL),
        // [0.90] Package 4 and 5
        SBC_ABZUG(Bewertungsmodelle.Einheit.PROZENT),
        GEWINN_ERWARTET(Bewertungsmodelle.Einheit.GELD),
        KGV_ERWARTET(Bewertungsmodelle.Einheit.FAKTOR),
        RUECKKAUF_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        RENDITE_5J(Bewertungsmodelle.Einheit.PROZENT),
        AUSSCHUETTUNG(Bewertungsmodelle.Einheit.PROZENT),
        MARGE_MEDIAN(Bewertungsmodelle.Einheit.PROZENT),
        OWNER_EARNINGS_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        FCF_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        KAUFGRENZE(Bewertungsmodelle.Einheit.GELD),
        VERKAUFSGRENZE(Bewertungsmodelle.Einheit.GELD),
        ABSCHLAG_SCHULDEN(Bewertungsmodelle.Einheit.PROZENT),
        KGV_ZUKUNFT(Bewertungsmodelle.Einheit.FAKTOR),
        FAKTOR_N(Bewertungsmodelle.Einheit.ZAHL),
        NNWC_JE_AKTIE(Bewertungsmodelle.Einheit.GELD),
        USUAL_GROWTH(Bewertungsmodelle.Einheit.PROZENT),
    }

    // [0.90] The assumptions of the rate in uniform order; the country premium is shown (where available) as LAENDERPRAEMIE
    fun rateAssumptions(s: Kapitalkosten.Satz): List<Annahme> = buildList {
        add(Annahme(Art.SICHERER_ZINS, s.zins))
        add(Annahme(Art.ZINS_QUELLE, s.zinsQuelle.ordinal.toDouble()))
        add(Annahme(Art.RISIKOPRAEMIE, s.erp))
        add(Annahme(Art.BETA, s.beta))
        if (s.laenderPraemie > 0.0) add(Annahme(Art.LAENDERPRAEMIE, s.laenderPraemie))
    }

    data class Annahme(val art: Art, val wert: Double, val kurz: Boolean = false)

    data class Ergebnis(
        val modell: Modell,
        val wertJeAktie: Double?,
        val annahmen: List<Annahme>,
        val anwendbar: Boolean,
        val grund: Grund?,
        // [0.90] The model has a value but does not count towards the range because another one on the same basis counts
        // (H-model next to Gordon: both calculate with the same dividend)
        val nebenwert: Boolean = false,
        // Calculated value of a dropped model, see Bewertungsmodelle.Ergebnis.rawValue
        val rawValue: Double? = null,
    ) {
        // counts towards the overall range
        val zaehlt: Boolean get() = modell.gesamt && !nebenwert
    }

    data class WaccErgebnis(
        val wacc: Double,
        val eigenkapitalkosten: Double,
        val fremdkapitalkosten: Double,
        val steuersatz: Double,
        val eigenkapitalAnteil: Double,
        val laenderPraemie: Double,
        // [0.90] the rate of the cost of equity with all components (Kapitalkosten.kt)
        val satz: Kapitalkosten.Satz,
    )

    data class FcfReverseDcfErgebnis(
        val implizitesWachstum: Double,
        val ausserhalb: Boolean,
        val fcfYieldEv: Double,
        val evFcf: Double,
        val wacc: Double,
    )

    data class EvaAnalyse(
        val roic: Double,
        val wacc: Double,
        val spread: Double,
        val eva: Double,
        val investiertesKapital: Double,
        val nopat: Double,
        val laenderPraemie: Double,
        val wertschaffend: Boolean,
    )

    data class ShareholderYieldErgebnis(
        val dividendenRendite: Double,
        val rueckkaufRendite: Double,
        val gesamtRendite: Double,
        val dividendenWachstum: Double?,
        val chowder: Double?,
    )

    enum class RuleOf40Stufe { STARK, SOLIDE, SCHWACH }

    data class RuleOf40Ergebnis(
        val punktzahl: Double,
        val umsatzWachstum: Double,
        val marge: Double,
        val ausFcf: Boolean,
        val stufe: RuleOf40Stufe,
        val fairesEvUmsatz: Double,
        val aktuellesEvUmsatz: Double?,
    )

    enum class OhlsonZone { SICHER, AUFMERKSAM, GEFAEHRDET }

    data class OhlsonErgebnis(
        val oScore: Double,
        val wahrscheinlichkeit: Double,
        val zone: OhlsonZone,
        val negativesEigenkapital: Boolean,
    )

    data class Stand(
        val modelle: List<Ergebnis>,
        val wacc: WaccErgebnis,
        val fcfReverseDcf: FcfReverseDcfErgebnis?,
        val evaAnalyse: EvaAnalyse?,
        val shareholderYield: ShareholderYieldErgebnis?,
        val ruleOf40: RuleOf40Ergebnis?,
        val ohlson: OhlsonErgebnis?,
        // [0.90] Rows without a range value (DCF transparency, scenario DCF, bank metrics, Kiyohara, EV/(EBITDA minus Capex))
        val zusatz: Bewertungsmodelle090.Zusatz = Bewertungsmodelle090.Zusatz(),
        // [0.90] Base models of the own history whose median comes from too few years (Bewertungsrouter.HISTORIE_JAHRE_MIN): side value like a replaced model
        val kurzeHistorie: Set<Bewertungsmodelle.Modell> = emptySet(),
    )

    // ---------------------------------------------------------------- Helpers

    private fun ok(x: Double?): Double? = x?.takeIf { it.isFinite() }

    private fun nicht(m: Modell, g: Grund, a: List<Annahme> = emptyList()) = Ergebnis(m, null, a, false, g)

    private fun mit(m: Modell, wert: Double, a: List<Annahme>): Ergebnis =
        if (wert.isFinite() && wert > 0.0) Ergebnis(m, wert, a, true, null) else nicht(m, Grund.WERT_NEGATIV, a).copy(rawValue = wert.takeIf { it.isFinite() })

    private fun shareCount(e: Bewertungsmodelle.Eingabe): Double? =
        e.aktien?.takeIf { it > 0 && it.isFinite() }
            ?: e.jahre.maxByOrNull { it.ende }?.let { it.aktien ?: it.aktienAusgegeben }?.takeIf { it > 0 && it.isFinite() }

    private fun median(l: List<Double>): Double? {
        if (l.isEmpty()) return null
        val s = l.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    private fun priceOnDay(e: Bewertungsmodelle.Eingabe, ende: String): Double? {
        val tag = Historie078.dateOf(ende) ?: return null
        return FinderRueckblick.priceOn(e.kursHistorie, tag)
    }

    private fun yearFraction(ende: String): Double? =
        runCatching { LocalDate.parse(ende.trim().take(10)).toEpochDay() / 365.25 }.getOrNull()
            ?: ende.trim().take(4).toDoubleOrNull()

    // Annual growth (CAGR in %) from dated pairs (reference date, positive value) over real calendar years
    // (prevents inflated rates with gap years).
    internal fun datedCagr(paare: List<Pair<String, Double>>, minJahre: Int = 3): Double? {
        val gueltig = paare.filter { it.second.isFinite() && it.second > 0.0 }
        if (gueltig.size < minJahre) return null
        val t0 = yearFraction(gueltig.first().first) ?: return null
        val t1 = yearFraction(gueltig.last().first) ?: return null
        val spanne = t1 - t0
        if (!(spanne >= 0.9)) return null
        val g = ((gueltig.last().second / gueltig.first().second).pow(1.0 / spanne) - 1.0) * 100.0
        return g.takeIf { it.isFinite() }
    }

    // [0.90] Free cash flow before interest (FCFF): the cash flow of the source is after interest (FCFE); whoever discounts it with the WACC or
    // sets it against enterprise value and then deducts net debt would charge the interest twice. The after-tax interest is added back
    // (interest expense times (1 minus tax rate) of the year). [0.90] Free cash flow of an SEC reference date by the same definition as
    // fcfBeforeInterest and the SBC deduction in the Yahoo path: operating cash flow minus capital expenditure (Basis.fcf), plus after-tax interest
    // expense (effective rate of the reference date from tax expense and pre-tax result of the SEC, otherwise 25 %), minus SBC if the switch
    // deducts it (without SBC information no deduction)
    internal fun secFcf(b: Historie078.Basis, sbcAb: Boolean): Double? {
        val f = b.fcf?.takeIf { it.isFinite() } ?: return null
        val zins = b.zins?.takeIf { it.isFinite() && it > 0.0 }?.let { it * (1.0 - effectiveTaxRate(satz = b.steuersatz)) } ?: 0.0
        val sbc = if (sbcAb) b.sbc?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0 else 0.0
        return f + zins - sbc
    }

    internal fun fcfBeforeInterest(j: Qualitaet.Jahr, laufendNutzen: Boolean): Double? {
        val f = fcfOf(j, laufendNutzen) ?: return null
        val zins = ok(j.zinsaufwand)?.takeIf { it > 0.0 } ?: return f
        return f + zins * (1.0 - effectiveTaxRate(satz = j.steuersatz))
    }

    private fun fcfOf(j: Qualitaet.Jahr, laufendNutzen: Boolean): Double? {
        val direkt = if (laufendNutzen) j.freierCashflowLaufend ?: j.freierCashflow else j.freierCashflow
        return ok(direkt) ?: ok(Kapitalkennzahlen.unleveredCashFlow(j))
    }

    internal fun currentDebt(e: Bewertungsmodelle.Eingabe, letztes: Qualitaet.Jahr?): Double =
        e.schulden?.takeIf { it.isFinite() && it >= 0.0 }
            ?: letztes?.gesamtschulden?.takeIf { it.isFinite() && it >= 0.0 }
            ?: ((letztes?.langfristSchulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0) +
                (letztes?.kurzfristFinanzschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0))

    internal fun currentCash(e: Bewertungsmodelle.Eingabe, letztes: Qualitaet.Jahr?): Double =
        e.kasse?.takeIf { it.isFinite() && it >= 0.0 }
            ?: letztes?.kasse?.takeIf { it.isFinite() && it >= 0.0 }
            ?: 0.0

    // Mapping of a country name or ISO-2 code to ISO alpha-3 for Damodaran country premiums.
    fun countryToIso3(land: String): String? {
        val roh = land.trim()
        if (roh.isEmpty()) return null
        val gross = roh.uppercase(Locale.ROOT)
        if (gross.length == 3 && gross.all { it in 'A'..'Z' }) return gross
        if (gross.length == 2) {
            runCatching { Locale("", gross).isO3Country }.getOrNull()?.takeIf { it.length == 3 }?.let { return it }
        }
        val klein = roh.lowercase(Locale.ROOT)
        Regionen.LAENDER.firstOrNull {
            it.en.equals(roh, ignoreCase = true) || it.de.equals(roh, ignoreCase = true) || it.code.equals(roh, ignoreCase = true)
        }?.let { l ->
            runCatching { Locale("", l.code).isO3Country }.getOrNull()?.takeIf { it.length == 3 }?.let { return it }
        }
        for (iso2 in Locale.getISOCountries()) {
            val loc = Locale("", iso2)
            if (loc.getDisplayCountry(Locale.ENGLISH).lowercase(Locale.ROOT) == klein ||
                loc.getDisplayCountry(Locale.GERMAN).lowercase(Locale.ROOT) == klein
            ) {
                return runCatching { loc.isO3Country }.getOrNull()?.takeIf { it.length == 3 }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- Dynamic WACC (incl. Damodaran CRP)

    fun wacc(e: Bewertungsmodelle.Eingabe): WaccErgebnis {
        val bereinigt = Qualitaet.unitCorrected(e.jahre)
        val letztes = bereinigt.maxByOrNull { it.ende }
        // [0.90] Cost of equity from the central function, as in all other models
        val satz = Kapitalkosten.sentenceOrRate(e)
        val rf = satz.zins
        val crp = satz.laenderPraemie
        val re = satz.eigenkapital

        val d = currentDebt(e, letztes)
        val a = shareCount(e)
        val boersenwert = if (e.kurs != null && e.kurs > 0.0 && e.kurs.isFinite() && a != null) e.kurs * a else null
        val buchEk = letztes?.let { j ->
            val ta = ok(j.bilanzsumme)
            val tl = ok(j.verbindlichkeiten)
            if (ta != null && tl != null && ta > tl) ta - tl else null
        }
        val ek = boersenwert ?: buchEk
        val steuer = letztes?.steuersatz?.takeIf { it.isFinite() && it in 0.0..0.5 } ?: STANDARD_STEUER
        val zins = letztes?.zinsaufwand?.takeIf { it.isFinite() && it > 0.0 }
        val rd = if (d > 0.0 && zins != null) {
            (zins / d * 100.0).coerceIn(rf.coerceAtLeast(1.0), 12.0)
        } else {
            (rf + 1.5).coerceIn(2.0, 12.0)
        }

        val (waccWert, wE) = if (ek != null && ek > 0.0 && ek + d > 0.0) {
            val eAnteil = ek / (ek + d)
            val dAnteil = d / (ek + d)
            val w = (eAnteil * re + dAnteil * rd * (1.0 - steuer)).coerceIn(WACC_MIN, WACC_MAX)
            w to eAnteil
        } else {
            re.coerceIn(WACC_MIN, WACC_MAX) to 1.0
        }
        return WaccErgebnis(waccWert, re, rd, steuer, wE, crp, satz)
    }

    // ---------------------------------------------------------------- 1. EV/FCF history, entity FCF yield & FCF reverse DCF

    fun historicalEvFcf(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.EV_FCF_HISTORIE
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val bereinigt = Qualitaet.unitCorrected(e.jahre)
        // [0.90] US companies with an SEC series: the median of the whole SEC history, Yahoo only as fallback. The same free cash flow as in the
        // Yahoo path: operating cash flow minus capital expenditure, after-tax interest added back (FCFF) and, depending on the switch "SBC
        // abziehen" (Auto, Immer, Nie), minus stock-based compensation.
        val sbcAb = Aktienverguetung.shouldDeductSbc(e.jahre, e.sbcModus)
        val sec = Bewertungsmodelle.secMultipleHistory(e, true, { b -> secFcf(b, sbcAb) }, EV_FCF_OBERGRENZE)
        if (sec != null) {
            val l = bereinigt.sortedBy { it.ende }.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
            val fcfAktuell = fcfBeforeInterest(l, true)?.let { it - Aktienverguetung.sbcDeduction(l, sbcAb) } ?: return nicht(m, Grund.KEINE_DATEN)
            if (!(fcfAktuell > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)
            val wert = (sec.median * fcfAktuell - currentDebt(e, l) + currentCash(e, l)) / a
            return mit(
                m, wert,
                listOf(
                    Annahme(Art.EV_FCF, sec.median, true),
                    Annahme(Art.JAHRE, sec.jahre, true),
                    Annahme(Art.NETTOKASSE_JE_AKTIE, (currentCash(e, l) - currentDebt(e, l)) / a),
                ),
            )
        }
        if (GewinnSchnitt.isSplitUnresolved(bereinigt, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = bereinigt.sortedBy { it.ende }.takeLast(Bewertungsmodelle.HISTORIE_MAX)
        // [0.90] Same setting "SBC abziehen" as DCF and entity FCF (Auto, Immer, Nie) and the cash flow before interest against enterprise value
        val fcfJahr = { x: Qualitaet.Jahr, laufend: Boolean -> fcfBeforeInterest(x, laufend)?.let { it - Aktienverguetung.sbcDeduction(x, sbcAb) } }
        val mult = j.mapNotNull { x ->
            val k = priceOnDay(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: return@mapNotNull null
            val fcf = fcfJahr(x, false)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val schuld = x.gesamtschulden?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val kasse = x.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val ev = k * st + schuld - kasse
            if (!(ev > 0.0)) return@mapNotNull null
            (ev / fcf).takeIf { it.isFinite() && it in 1.0..EV_FCF_OBERGRENZE }
        }
        // [0.90] If the reference dates are missing because free cash flow was negative in most years, the real reason is given (Toyota), not "too few years"
        if (mult.size < Bewertungsmodelle.HISTORIE_MIN) {
            val positiv = j.count { x -> fcfJahr(x, false)?.let { it > 0.0 } == true }
            return nicht(m, if (positiv < Bewertungsmodelle.HISTORIE_MIN && j.size >= Bewertungsmodelle.HISTORIE_MIN) Grund.KEIN_CASHFLOW else Grund.ZU_WENIG_JAHRE)
        }
        val med = median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        val l = j.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
        val fcfAktuell = fcfJahr(l, true) ?: return nicht(m, Grund.KEINE_DATEN)
        if (!(fcfAktuell > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)
        val schuld = currentDebt(e, l)
        val kasse = currentCash(e, l)
        val wert = (med * fcfAktuell - schuld + kasse) / a
        return mit(
            m, wert,
            listOf(
                Annahme(Art.EV_FCF, med, true),
                Annahme(Art.JAHRE, mult.size.toDouble(), true),
                Annahme(Art.NETTOKASSE_JE_AKTIE, (kasse - schuld) / a),
            ),
        )
    }

    // Entity FCF valuation with dynamic WACC and net cash/net debt (corrects substance bias for tech/quality).
    fun fcfYieldValuation(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): Ergebnis {
        val m = Modell.FCF_YIELD
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bereinigt = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }
        if (bereinigt.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val letzte = bereinigt.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE)
        // [0.90] Deduct stock-based compensation from free cash flow if the switch requires it (Aktienverguetung.kt)
        val sbcAb = Aktienverguetung.shouldDeductSbc(e.jahre, e.sbcModus)
        val fcfRoh = letzte.mapIndexedNotNull { i, x -> fcfBeforeInterest(x, laufendNutzen = i == letzte.lastIndex)?.let { x to it } }
        if (fcfRoh.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val fcfs = fcfRoh.map { (x, v) -> v - Aktienverguetung.sbcDeduction(x, sbcAb) }
        val abzugSumme = fcfRoh.sumOf { (x, _) -> Aktienverguetung.sbcDeduction(x, sbcAb) }
        val sbcAnteil = fcfRoh.sumOf { it.second }.takeIf { abzugSumme > 0.0 && it > 0.0 }?.let { abzugSumme / it * 100.0 }
        val basisFcf = fcfs.average()
        if (!(basisFcf > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)

        // Growth from real calendar years (FCF, otherwise earnings, otherwise revenue), capped at 0 to 20 %
        val reihe = bereinigt.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE)
        val gRoh = datedCagr(reihe.mapNotNull { x -> fcfOf(x, false)?.let { x.ende to it } })
            ?: datedCagr(reihe.mapNotNull { x -> ok(x.nettogewinn)?.let { x.ende to it } })
            ?: datedCagr(reihe.mapNotNull { x -> ok(x.umsatz)?.let { x.ende to it } })
            ?: Bewertungsmodelle.growthOf(bereinigt)
            ?: return nicht(m, Grund.KEINE_DATEN)
        // [0.90] At most as high as the growth of the DCF history (15 %): at 20 % Nestle stood at 355 $, 3.5 times the price, the DCF at 98 $
        val shrink = Bewertungsmodelle.shrinkRate(e)
        val g = shrink ?: gRoh.coerceIn(0.0, minOf(FCF_WACHSTUM_MAX, Bewertungsmodelle.WACHSTUM_MAX))
        val r = maxOf(waccErg.wacc, FCF_DAUERWACHSTUM + 1.5)
        val gt = if (shrink != null) Bewertungsmodelle.SHRINK_TERMINAL else FCF_DAUERWACHSTUM

        var cf = basisFcf
        var evSumme = 0.0
        for (t in 1..2 * FCF_PHASE) {
            val w = if (t <= FCF_PHASE) g else g + (gt - g) * (t - FCF_PHASE) / FCF_PHASE
            cf *= 1.0 + w / 100.0
            evSumme += cf / (1.0 + r / 100.0).pow(t)
        }
        val endwert = cf * (1.0 + gt / 100.0) / ((r - gt) / 100.0) / (1.0 + r / 100.0).pow(2 * FCF_PHASE)
        val l = bereinigt.last()
        val nettokasse = currentCash(e, l) - currentDebt(e, l)
        val wert = (evSumme + endwert + nettokasse) / a

        val fcfAktuell = fcfBeforeInterest(l, laufendNutzen = true)?.let { it - Aktienverguetung.sbcDeduction(l, sbcAb) }?.takeIf { it > 0.0 } ?: basisFcf
        val fcfYield = e.kurs?.takeIf { it > 0.0 && it.isFinite() }?.let { k ->
            val evAkt = k * a - nettokasse
            if (evAkt > 0.0) fcfAktuell / evAkt * 100.0 else null
        }
        val annahmen = buildList {
            if (fcfYield != null) add(Annahme(Art.FCF_YIELD, fcfYield, true))
            add(Annahme(Art.WACC, r, true))
            add(Annahme(Art.WACHSTUM_KURZ, g))
            add(Annahme(Art.WACHSTUM_LANG, gt))
            add(Annahme(Art.NETTOKASSE_JE_AKTIE, nettokasse / a))
            addAll(rateAssumptions(waccErg.satz))
            if (sbcAnteil != null) add(Annahme(Art.SBC_ABZUG, sbcAnteil))
        }
        return mit(m, wert, annahmen)
    }

    // Entity FCF reverse DCF: searches for the implied 10-year FCF growth g* that justifies the current enterprise value.
    fun fcfReverseDcf(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): FcfReverseDcfErgebnis? {
        if (!Bewertungsrouter.fitsTo(e, Modell.FCF_YIELD)) return null
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val a = shareCount(e) ?: return null
        val bereinigt = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }
        val l = bereinigt.lastOrNull() ?: return null
        val fcf0 = fcfBeforeInterest(l, laufendNutzen = true)?.let { it - Aktienverguetung.sbcDeduction(l, Aktienverguetung.shouldDeductSbc(e.jahre, e.sbcModus)) }?.takeIf { it > 0.0 } ?: return null
        val nettokasse = currentCash(e, l) - currentDebt(e, l)
        val ev = kurs * a - nettokasse
        if (!(ev > 0.0) || !ev.isFinite()) return null
        val waccPct = maxOf(waccErg.wacc, FCF_DAUERWACHSTUM + 1.5)
        val r = waccPct / 100.0
        val gt = minOf(FCF_DAUERWACHSTUM, waccPct - 1.5) / 100.0

        fun evAtGrowth(gProzent: Double): Double {
            val g = gProzent / 100.0
            var cf = fcf0
            var summe = 0.0
            for (t in 1..10) {
                cf *= 1.0 + g
                summe += cf / (1.0 + r).pow(t)
            }
            val terminal = cf * (1.0 + gt) / (r - gt) / (1.0 + r).pow(10)
            return summe + terminal
        }

        val fcfYieldEv = fcf0 / ev * 100.0
        val evFcf = ev / fcf0
        var lo = REVERSE_DCF_MIN
        var hi = REVERSE_DCF_MAX
        if (evAtGrowth(lo) >= ev) return FcfReverseDcfErgebnis(lo, true, fcfYieldEv, evFcf, waccPct)
        if (evAtGrowth(hi) <= ev) return FcfReverseDcfErgebnis(hi, true, fcfYieldEv, evFcf, waccPct)
        repeat(80) {
            val mid = (lo + hi) / 2.0
            if (evAtGrowth(mid) < ev) lo = mid else hi = mid
        }
        return FcfReverseDcfErgebnis((lo + hi) / 2.0, false, fcfYieldEv, evFcf, waccPct)
    }

    // ---------------------------------------------------------------- 2. ROIC-WACC spread & EVA valuation

    private fun investedCapital(j: Qualitaet.Jahr): Double? {
        Kapitalkennzahlen.investedCapital(j)?.let { return it }
        val ta = ok(j.bilanzsumme) ?: return null
        val cl = ok(j.kurzfristSchulden) ?: 0.0
        val kasse = ok(j.kasse) ?: 0.0
        val ic = ta - cl - kasse
        return ic.takeIf { it.isFinite() && it > 0.0 }
    }

    fun evaAnalysis(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): EvaAnalyse? {
        if (!Bewertungsrouter.fitsTo(e, Modell.EVA)) return null
        val bereinigt = Qualitaet.unitCorrected(e.jahre)
        val l = bereinigt.maxByOrNull { it.ende } ?: return null
        val ebit = ok(l.ebit) ?: return null
        val ic = investedCapital(l) ?: return null
        val steuer = l.steuersatz?.takeIf { it.isFinite() && it in 0.0..0.5 } ?: waccErg.steuersatz
        val nopat = ebit * (1.0 - steuer)
        val roic = nopat / ic * 100.0
        if (!roic.isFinite()) return null
        val spread = roic - waccErg.wacc
        val eva = (spread / 100.0) * ic
        return EvaAnalyse(roic, waccErg.wacc, spread, eva, ic, nopat, waccErg.laenderPraemie, spread > 0.0)
    }

    fun evaValuation(e: Bewertungsmodelle.Eingabe, waccErg: WaccErgebnis = wacc(e)): Ergebnis {
        val m = Modell.EVA
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val analyse = evaAnalysis(e, waccErg) ?: return nicht(m, Grund.KEINE_DATEN)
        val roicGekappt = analyse.roic.coerceIn(-50.0, EVA_ROIC_MAX)
        val evaGekappt = (roicGekappt - analyse.wacc) / 100.0 * analyse.investiertesKapital
        val nenner = 1.0 + analyse.wacc / 100.0 - EVA_OMEGA
        val ev = analyse.investiertesKapital + evaGekappt / nenner
        val l = Qualitaet.unitCorrected(e.jahre).maxByOrNull { it.ende }
        val nettokasse = currentCash(e, l) - currentDebt(e, l)
        val wert = (ev + nettokasse) / a
        val annahmen = buildList {
            add(Annahme(Art.ROIC, roicGekappt, true))
            add(Annahme(Art.WACC, analyse.wacc, true))
            add(Annahme(Art.SPREAD, roicGekappt - analyse.wacc))
            add(Annahme(Art.EVA_JE_AKTIE, evaGekappt / a))
            addAll(rateAssumptions(waccErg.satz))
        }
        return mit(m, wert, annahmen)
    }

    // ---------------------------------------------------------------- 3. REIT P/FFO & AFFO

    // NAREIT approximation: FFO = net income + depreciation (on real estate).
    fun ffo(j: Qualitaet.Jahr): Double? {
        val ni = ok(j.nettogewinn) ?: return null
        val da = ok(j.abschreibungen)?.let { abs(it) } ?: return null
        return (ni + da).takeIf { it.isFinite() }
    }

    // AFFO approximation: FFO minus maintenance CapEx (capped at 25 % of FFO, to delimit acquisition CapEx).
    fun affo(j: Qualitaet.Jahr): Double? {
        val f = ffo(j)?.takeIf { it > 0.0 } ?: return null
        val capex = ok(j.capex)?.let { abs(it) }
        val a = if (capex != null) f - minOf(capex, REIT_CAPEX_ANTEIL_MAX * f) else f * REIT_AFFO_RUECKFALL
        return a.takeIf { it.isFinite() && it > 0.0 }
    }

    // FFO payout ratio in percent (replaces the distorted EPS ratio for REITs).
    fun reitFfoRatio(j: Qualitaet.Jahr): Double? {
        val f = ffo(j)?.takeIf { it > 0.0 } ?: return null
        val div = ok(j.dividenden)?.takeIf { it > 0.0 } ?: return null
        return (div / f * 100.0).takeIf { it.isFinite() }
    }

    fun reitPFfo(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.REIT_P_FFO
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        if (e.kursHistorie.isEmpty()) return nicht(m, Grund.KEINE_KURSHISTORIE)
        val bereinigt = Qualitaet.unitCorrected(e.jahre)
        // [0.90] US companies with an SEC series: median from the whole SEC history (FFO equals earnings plus depreciation), Yahoo only as fallback
        val sec = Bewertungsmodelle.secMultipleHistory(e, false, { it.ffo }, REIT_P_FFO_OBERGRENZE)
        if (sec != null) {
            val l = bereinigt.sortedBy { it.ende }.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
            val ffoAktuell = ffo(l)?.takeIf { it > 0.0 } ?: return nicht(m, Grund.KEIN_CASHFLOW)
            val ffoJe = ffoAktuell / a
            return mit(m, sec.median * ffoJe, listOf(Annahme(Art.P_FFO, sec.median, true), Annahme(Art.FFO_JE_AKTIE, ffoJe, true), Annahme(Art.JAHRE, sec.jahre)))
        }
        if (GewinnSchnitt.isSplitUnresolved(bereinigt, e.splits, a)) return nicht(m, Grund.SPLIT)
        val j = bereinigt.sortedBy { it.ende }.takeLast(Bewertungsmodelle.HISTORIE_MAX)
        val mult = j.mapNotNull { x ->
            val k = priceOnDay(e, x.ende) ?: return@mapNotNull null
            val st = GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: return@mapNotNull null
            val f = ffo(x)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val ffoJe = f / st
            (k / ffoJe).takeIf { it.isFinite() && it in 1.0..REIT_P_FFO_OBERGRENZE }
        }
        if (mult.size < Bewertungsmodelle.HISTORIE_MIN) return nicht(m, Grund.ZU_WENIG_JAHRE)
        val med = median(mult) ?: return nicht(m, Grund.ZU_WENIG_JAHRE)
        val l = j.lastOrNull() ?: return nicht(m, Grund.KEINE_DATEN)
        val ffoAktuell = ffo(l)?.takeIf { it > 0.0 } ?: return nicht(m, Grund.KEIN_CASHFLOW)
        val ffoJe = ffoAktuell / a
        return mit(
            m, med * ffoJe,
            listOf(
                Annahme(Art.P_FFO, med, true),
                Annahme(Art.FFO_JE_AKTIE, ffoJe, true),
                Annahme(Art.JAHRE, mult.size.toDouble()),
            ),
        )
    }

    fun reitAffo(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.REIT_AFFO
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Grund.UNPASSENDE_GATTUNG)
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val bereinigt = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }
        // [0.90] AFFO per share of the respective year (share count of the year), not the sum divided by today's shares: with capital increases the base would be too high
        val affos = bereinigt.takeLast(Bewertungsmodelle.DCF_FCF_JAHRE).mapNotNull { x -> affo(x)?.let { f -> f / (GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: a) } }
        if (affos.isEmpty()) return nicht(m, Grund.KEINE_DATEN)
        val basis = affos.average()
        if (!(basis > 0.0)) return nicht(m, Grund.KEIN_CASHFLOW)
        // [0.90] Growth of FFO per share, not of total FFO: capital increases inflate the total (Realty Income: 12.1 % total, minus 0.1 % per share)
        val ffoPaare = bereinigt.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE).mapNotNull { x ->
            val st = GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: return@mapNotNull null
            ffo(x)?.let { f -> x.ende to f / st }
        }
        val g = (datedCagr(ffoPaare) ?: REIT_DAUERWACHSTUM).coerceIn(0.0, REIT_WACHSTUM_MAX)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val gt = REIT_DAUERWACHSTUM
        var cf = basis
        var summe = 0.0
        for (t in 1..2 * FCF_PHASE) {
            val w = if (t <= FCF_PHASE) g else g + (gt - g) * (t - FCF_PHASE) / FCF_PHASE
            cf *= 1.0 + w / 100.0
            summe += cf / (1.0 + r / 100.0).pow(t)
        }
        val ende = cf * (1.0 + gt / 100.0) / ((r - gt) / 100.0) / (1.0 + r / 100.0).pow(2 * FCF_PHASE)
        return mit(
            m, summe + ende,
            listOf(
                Annahme(Art.AFFO_JE_AKTIE, basis, true),
                Annahme(Art.WACHSTUM_KURZ, g, true),
                Annahme(Art.DISKONTSATZ, r),
                Annahme(Art.WACHSTUM_LANG, gt),
            ) + rateAssumptions(satz),
        )
    }

    // ---------------------------------------------------------------- 4. 2-phase dividend H-model & total shareholder yield

    internal fun dividendGrowth(e: Bewertungsmodelle.Eingabe): Double? {
        // [0.90] The number of the page (ex-dates) before the calculation from the financial statements: one number for one quantity (Apple 5.0 against 3.9 %, NVIDIA 20.1 against 35.4 %)
        e.dividendenWachstumSeite?.takeIf { it.isFinite() }?.let { return it }
        val a = shareCount(e)
        val bereinigt = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }.takeLast(Bewertungsmodelle.WACHSTUM_JAHRE)
        val jeAktie = bereinigt.mapNotNull { x ->
            val d = ok(x.dividenden)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val st = GewinnSchnitt.sharesInTodaysTerms(x, e.splits, a) ?: a ?: return@mapNotNull null
            x.ende to (d / st)
        }
        return datedCagr(jeAktie, minJahre = 3)
    }

    fun dividendHModel(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.DIVIDEND_H_MODEL
        val y = e.dividendenrendite
        if (!(y > 0.0) || !y.isFinite()) return nicht(m, Grund.KEINE_DIVIDENDE)
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() }
        val dRate = e.dividendeJeAktie?.takeIf { it > 0.0 && it.isFinite() }
        if (kurs == null && dRate == null) return nicht(m, Grund.KEINE_DATEN)

        val sortiert = e.jahre.sortedBy { it.ende }
        val letzte = sortiert.takeLast(Bewertungsmodelle.GORDON_GEWINNJAHRE).mapNotNull { ok(it.nettogewinn) }
        val reitQuoteOk = e.gattung == Bewertungsmodelle.Gattung.REIT &&
            (sortiert.lastOrNull()?.let { reitFfoRatio(it) }?.let { it <= 95.0 } ?: true)
        val ausschuettungOk = reitQuoteOk || e.ausschuettung <= 0.0 || e.ausschuettung <= Bewertungsmodelle.GORDON_AUSSCHUETTUNG_MAX
        val gewinneOk = e.gattung == Bewertungsmodelle.Gattung.REIT || (letzte.isNotEmpty() && letzte.all { it > 0.0 })
        val divJahre = sortiert.count { (it.dividenden ?: 0.0) > 0.0 }
        if (!ausschuettungOk || !gewinneOk || (!(e.dividendenrendite5J > 0.0) && divJahre < 3)) {
            return nicht(m, Grund.DIVIDENDE_INSTABIL)
        }

        val d0 = dRate ?: (kurs!! * y / 100.0)
        val satz = Kapitalkosten.sentenceOrRate(e)
        val r = satz.eigenkapital
        val gL = minOf(H_MODEL_G_LANG, r - H_MODEL_ABSTAND_MIN)
        val gRoh = dividendGrowth(e) ?: Bewertungsmodelle.growthOf(e) ?: gL
        val gS = gRoh.coerceIn(gL, H_MODEL_G_KURZ_MAX)
        val wert = (d0 * (1.0 + gL / 100.0) + d0 * H_MODEL_HALBWERTSZEIT * (gS - gL) / 100.0) / ((r - gL) / 100.0)
        return mit(
            m, wert,
            listOf(
                Annahme(Art.DIVIDENDE_JE_AKTIE, d0, true),
                Annahme(Art.WACHSTUM_KURZ, gS, true),
                Annahme(Art.WACHSTUM_LANG, gL),
                Annahme(Art.HALBWERTSZEIT, H_MODEL_HALBWERTSZEIT),
                Annahme(Art.DISKONTSATZ, r),
            ) + rateAssumptions(satz),
        )
    }

    fun shareholderYield(e: Bewertungsmodelle.Eingabe): ShareholderYieldErgebnis? {
        val kurs = e.kurs?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val a = shareCount(e) ?: return null
        val boersenwert = kurs * a
        if (!(boersenwert > 0.0)) return null
        val l = Qualitaet.unitCorrected(e.jahre).maxByOrNull { it.ende }
        val divRendite = when {
            e.dividendenrendite > 0.0 && e.dividendenrendite.isFinite() -> e.dividendenrendite
            l?.dividenden != null && l.dividenden > 0.0 && l.dividenden.isFinite() -> l.dividenden / boersenwert * 100.0
            else -> 0.0
        }
        val rueckkaufRendite = l?.rueckkauf?.takeIf { it > 0.0 && it.isFinite() }?.let { it / boersenwert * 100.0 } ?: 0.0
        val gesamt = divRendite + rueckkaufRendite
        if (!(gesamt > 0.0)) return null
        val divWachstum = if (divRendite > 0.0) dividendGrowth(e) else null
        val chowder = if (divRendite > 0.0 && divWachstum != null) divRendite + divWachstum else null
        return ShareholderYieldErgebnis(divRendite, rueckkaufRendite, gesamt, divWachstum, chowder)
    }

    // ---------------------------------------------------------------- 5A. Rule of 40 (software / SaaS)

    fun isSaas(sektor: String, branche: String): Boolean {
        val s = sektor.lowercase(Locale.ROOT)
        val b = branche.lowercase(Locale.ROOT)
        return listOf("software", "saas", "cloud", "information technology services").any { b.contains(it) } ||
            (s.contains("technology") && b.contains("internet"))
    }

    fun ruleOf40(e: Bewertungsmodelle.Eingabe): RuleOf40Ergebnis? {
        if (!Bewertungsrouter.fitsTo(e, Modell.RULE_OF_40_EV_UMSATZ)) return null
        val bereinigt = Qualitaet.unitCorrected(e.jahre).sortedBy { it.ende }
        if (bereinigt.size < 2) return null
        val l = bereinigt.last()
        val v = bereinigt[bereinigt.size - 2]
        val uNeu = ok(l.umsatz)?.takeIf { it > 0.0 } ?: return null
        val uAlt = ok(v.umsatz)?.takeIf { it > 0.0 } ?: return null
        val wachstum = (uNeu / uAlt - 1.0) * 100.0
        val fcf = fcfOf(l, laufendNutzen = true)
        val ebit = ok(l.ebit)
        val (marge, ausFcf) = when {
            fcf != null -> (fcf / uNeu * 100.0) to true
            ebit != null -> (ebit / uNeu * 100.0) to false
            else -> return null
        }
        val punktzahl = wachstum + marge
        if (!punktzahl.isFinite()) return null
        val stufe = when {
            punktzahl >= RULE40_STARK -> RuleOf40Stufe.STARK
            punktzahl >= RULE40_SOLIDE -> RuleOf40Stufe.SOLIDE
            else -> RuleOf40Stufe.SCHWACH
        }
        val fairesEvUmsatz = maxOf(1.0, 0.20 * punktzahl - 2.0)
        val a = shareCount(e)
        val aktuellesEvUmsatz = if (e.kurs != null && e.kurs > 0.0 && a != null) {
            val ev = e.kurs * a + currentDebt(e, l) - currentCash(e, l)
            if (ev > 0.0) ev / uNeu else null
        } else null
        return RuleOf40Ergebnis(punktzahl, wachstum, marge, ausFcf, stufe, fairesEvUmsatz, aktuellesEvUmsatz)
    }

    fun ruleOf40Valuation(e: Bewertungsmodelle.Eingabe): Ergebnis {
        val m = Modell.RULE_OF_40_EV_UMSATZ
        if (!Bewertungsrouter.fitsTo(e, m)) return nicht(m, Grund.KEIN_SAAS)
        val a = shareCount(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val r40 = ruleOf40(e) ?: return nicht(m, Grund.KEINE_DATEN)
        val l = Qualitaet.unitCorrected(e.jahre).maxByOrNull { it.ende } ?: return nicht(m, Grund.KEINE_DATEN)
        val umsatz = ok(l.umsatz)?.takeIf { it > 0.0 } ?: return nicht(m, Grund.KEINE_DATEN)
        val evFair = r40.fairesEvUmsatz * umsatz
        val wert = (evFair - currentDebt(e, l) + currentCash(e, l)) / a
        return mit(
            m, wert,
            listOf(
                Annahme(Art.RULE_OF_40, r40.punktzahl, true),
                Annahme(Art.EV_UMSATZ, r40.fairesEvUmsatz, true),
            ),
        )
    }

    // ---------------------------------------------------------------- 5B. Ohlson O-score (1980)

    // Crisis-proof insolvency score (Ohlson 1980): offsets negative book equity (X = 1) against size, cash flow (CFO/TL)
    // and profitability (NI/TA) instead of blindly marking buyback companies as a bankruptcy case. Not for banks/insurers.
    fun ohlsonOScore(jahreRoh: List<Qualitaet.Jahr>, berichtInDollar: Double? = null): OhlsonErgebnis? {
        val jahre = Qualitaet.unitCorrected(jahreRoh).sortedBy { it.ende }
        if (jahre.size < 2) return null
        val j = jahre.last()
        val v = jahre[jahre.size - 2]
        val ta = ok(j.bilanzsumme)?.takeIf { it > 0.0 } ?: return null
        val tl = ok(j.verbindlichkeiten)?.takeIf { it > 0.0 } ?: return null
        val ca = ok(j.umlaufvermoegen)?.takeIf { it > 0.0 } ?: return null
        val cl = ok(j.kurzfristSchulden)?.takeIf { it > 0.0 } ?: return null
        val wc = ok(j.betriebskapital) ?: (ca - cl)
        val ni = ok(j.nettogewinn) ?: return null
        val niVorher = ok(v.nettogewinn) ?: return null
        val cfo = ok(j.cashflowLaufend) ?: ok(j.cashflow) ?: return null

        val size = ln(maxOf(1.0, ta * (berichtInDollar?.takeIf { it > 0 && it.isFinite() } ?: 1.0) / OHLSON_EINHEIT / OHLSON_GNP_INDEX))
        val x = if (tl > ta) 1.0 else 0.0
        val y = if (ni < 0.0 && niVorher < 0.0) 1.0 else 0.0
        val chinNenner = abs(ni) + abs(niVorher)
        val chin = if (chinNenner > 0.0) (ni - niVorher) / chinNenner else 0.0

        val o = -1.32 -
            0.407 * size +
            6.03 * (tl / ta) -
            1.43 * (wc / ta) +
            0.0757 * (cl / ca) -
            1.72 * x -
            2.37 * (ni / ta) -
            1.83 * (cfo / tl) +
            0.285 * y -
            0.521 * chin
        if (!o.isFinite()) return null
        val p = (1.0 / (1.0 + exp(-o.coerceIn(-40.0, 40.0)))).coerceIn(0.0, 1.0)
        val zone = when {
            o > OHLSON_GEFAHR_AB -> OhlsonZone.GEFAEHRDET
            o > OHLSON_AUFMERKSAM_AB -> OhlsonZone.AUFMERKSAM
            else -> OhlsonZone.SICHER
        }
        return OhlsonErgebnis(o, p, zone, tl > ta)
    }

    // ---------------------------------------------------------------- Overall evaluation & integration

    fun allOf(e: Bewertungsmodelle.Eingabe): Stand {
        val waccErg = wacc(e)
        val roh = if (e.jeAktieGesperrt) {
            Modell.entries.map { nicht(it, Grund.KEINE_DATEN) }
        } else {
            listOf(
                historicalEvFcf(e),
                fcfYieldValuation(e, waccErg),
                evaValuation(e, waccErg),
                reitPFfo(e),
                reitAffo(e),
                dividendHModel(e),
                ruleOf40Valuation(e),
            ).plus(Bewertungsmodelle090.modelsOf(e)).plus(Bewertungsmodelle090Paket4.modelsOf(e)).plus(GrowthFade.evaluate(e)).map { r ->
                val w = r.wertJeAktie
                // [0.90] The band price divided by five to price times five also applies to side values (Weiss 3,333 $ at a price of 124 $, Bazin 0.44 $); only the
                // strict lower limits (net-net, NNWC) lie far below the price by design
                if (r.anwendbar && w != null && r.modell != Modell.NNWC && !Bewertungsmodelle.isPlausible(w, e.kurs)) {
                    nicht(r.modell, Grund.UNPLAUSIBEL, r.annahmen).copy(rawValue = w, nebenwert = r.nebenwert || Bewertungsrouter.roleOf(e, r.modell) == Bewertungsrouter.Rolle.NEBENWERT)
                } else if (r.anwendbar && !r.nebenwert && Bewertungsrouter.roleOf(e, r.modell) == Bewertungsrouter.Rolle.NEBENWERT) r.copy(nebenwert = true)
                // [0.90] History model with too short a series (fewer than HISTORIE_JAHRE_MIN years): shows its value but does not count
                else if (r.anwendbar && !r.nebenwert && r.modell.name in Bewertungsrouter.HISTORIE_MODELLE &&
                    Bewertungsrouter.isHistoryTooShort(r.annahmen.firstOrNull { it.art == Art.JAHRE }?.wert)
                ) r.copy(nebenwert = true) else r
            }.let { liste ->
                // The H-model only counts if neither Gordon nor the total payout model (both calculate with the same dividend) is in the range
                val tpZaehlt = liste.any { it.modell == Modell.TOTAL_PAYOUT && it.zaehlt && it.anwendbar }
                liste.map { r -> if (r.modell == Modell.DIVIDEND_H_MODEL && r.anwendbar && (tpZaehlt || gordonCounts(e))) r.copy(nebenwert = true) else r }
            }
        }
        val ohlson = if (e.gattung == Bewertungsmodelle.Gattung.BANK || Qualitaet.isExcludedByTemplate(e.sektor, e.branche)) null else ohlsonOScore(e.jahre, e.berichtInDollar)
        return Stand(
            modelle = roh,
            wacc = waccErg,
            fcfReverseDcf = if (e.jeAktieGesperrt) null else fcfReverseDcf(e, waccErg),
            evaAnalyse = if (e.jeAktieGesperrt) null else evaAnalysis(e, waccErg),
            shareholderYield = if (e.jeAktieGesperrt) null else shareholderYield(e),
            ruleOf40 = if (e.jeAktieGesperrt) null else ruleOf40(e),
            ohlson = ohlson,
            zusatz = Bewertungsmodelle090.extrasOf(e),
            kurzeHistorie = if (e.jeAktieGesperrt) emptySet() else shortHistoryModels(e),
        )
    }

    // [0.90] Base models of the own history (P/E, EV/EBIT, P/S) with a value and fewer than HISTORIE_JAHRE_MIN years of series
    internal fun shortHistoryModels(e: Bewertungsmodelle.Eingabe): Set<Bewertungsmodelle.Modell> =
        listOf(Bewertungsmodelle.Modell.KGV_HISTORIE, Bewertungsmodelle.Modell.EV_EBIT_HISTORIE, Bewertungsmodelle.Modell.KUV_HISTORIE).filter { m ->
            Bewertungsrouter.fitsTo(e, m) && Bewertungsmodelle.singleModelHistory(m, e).let { r ->
                r.anwendbar && Bewertungsrouter.isHistoryTooShort(r.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.JAHRE }?.wert)
            }
        }.toSet()

    // [0.90] Gordon and H-model both calculate with the dividend. Gordon counts towards the range; the H-model only if Gordon delivers no
    // plausible value (for example payout outside 25 to 90 %), otherwise it is shown as a side value. Also applies to banks.
    fun gordonCounts(e: Bewertungsmodelle.Eingabe): Boolean {
        if (e.jeAktieGesperrt || !Bewertungsrouter.fitsTo(e, Bewertungsmodelle.Modell.GORDON)) return false
        val g = Bewertungsmodelle.gordon(e)
        val w = g.wertJeAktie
        return g.anwendbar && w != null && w > 0.0 && Bewertungsmodelle.isPlausible(w, e.kurs)
    }

    // Values of the 0.85 models that count towards the overall range.
    fun valuesOf(stand: Stand): List<Double> =
        stand.modelle.filter { it.zaehlt && it.anwendbar }
            .mapNotNull { it.wertJeAktie?.takeIf { v -> v > 0.0 && v.isFinite() } }

    // Combined overall valuation from base and 0.85 models:
    // for REITs the specific AFFO model replaces the unsuitable standard DCF as soon as AFFO is available.
    fun totalWithExtensions(
        basis: List<Bewertungsmodelle.Ergebnis>,
        stand: Stand,
        gattung: Bewertungsmodelle.Gattung,
        kurs: Double?,
        waage: Int? = null,
        kennzahlenFehlen: Boolean = false,
    ): Bewertungsmodelle.Gesamt? {
        val gefilterteBasis = basis.filterNot { it.modell in replacedModels(stand, gattung) }
        // For banks the excess return value counts for the bank trap like the residual income that it replaces in the range
        val bilanz = stand.modelle.firstOrNull { it.modell == Modell.EXCESS_RETURN && it.zaehlt && it.anwendbar }?.wertJeAktie
        return Bewertungsmodelle.overallOf(
            gefilterteBasis, kurs, waage, kennzahlenFehlen, valuesOf(stand), bilanz, ValuationFamilies.combine(votes(gefilterteBasis, stand, kurs), kurs),
        )
    }

    // The votes of all counting models (base without the replaced ones, and additional models), dropped ones at the edge of the plausible band
    private fun votes(countingBase: List<Bewertungsmodelle.Ergebnis>, stand: Stand, price: Double?): List<ValuationFamilies.Vote> {
        val base = countingBase.filter { it.modell.gesamt }
        // A history from too few years never counts, so it has no vote at the edge either; the same for Gordon if the H-model counts instead of it
        val hModel = stand.modelle.any { it.modell == Modell.DIVIDEND_H_MODEL && it.zaehlt && it.anwendbar }
        val more = stand.modelle.filter { it.zaehlt }.filterNot {
            !it.anwendbar && it.modell.name in Bewertungsrouter.HISTORIE_MODELLE && Bewertungsrouter.isHistoryTooShort(it.annahmen.firstOrNull { a -> a.art == Art.JAHRE }?.wert)
        }
        val shortHistory = { r: Bewertungsmodelle.Ergebnis ->
            r.modell.name in Bewertungsrouter.HISTORIE_MODELLE &&
                Bewertungsrouter.isHistoryTooShort(r.annahmen.firstOrNull { it.art == Bewertungsmodelle.Art.JAHRE }?.wert)
        }
        return ValuationFamilies.votes(
            base.filter { it.anwendbar }.mapNotNull { r -> r.wertJeAktie?.let { r.modell.name to it } } +
                more.filter { it.anwendbar }.mapNotNull { r -> r.wertJeAktie?.let { r.modell.name to it } },
            base.filter { !it.anwendbar && !shortHistory(it) && !(hModel && it.modell == Bewertungsmodelle.Modell.GORDON) }.mapNotNull { r -> r.rawValue?.let { r.modell.name to it } } +
                more.filter { !it.anwendbar }.mapNotNull { r -> r.rawValue?.let { r.modell.name to it } },
            price,
        )
    }

    // [0.90] Base models that a counting model of the additional list replaces in the range (same model family, otherwise counted twice):
    //  - REIT: the AFFO model replaces the standard DCF
    //  - Bank and insurer: excess return replaces residual income
    // The replaced rows remain visible, as a side value.
    fun replacedModels(stand: Stand, gattung: Bewertungsmodelle.Gattung): Set<Bewertungsmodelle.Modell> {
        fun hasEntry(m: Modell) = stand.modelle.any { it.modell == m && it.zaehlt && it.anwendbar && (it.wertJeAktie ?: 0.0) > 0.0 }
        return buildSet {
            addAll(stand.kurzeHistorie)
            if (gattung == Bewertungsmodelle.Gattung.REIT && hasEntry(Modell.REIT_AFFO)) add(Bewertungsmodelle.Modell.DCF)
            if (gattung == Bewertungsmodelle.Gattung.BANK && hasEntry(Modell.EXCESS_RETURN)) add(Bewertungsmodelle.Modell.RESIDUAL)
            // Total payout calculates with dividend plus net buybacks and replaces Gordon (the same family) if the buybacks exceed the dividend
            if (hasEntry(Modell.TOTAL_PAYOUT)) add(Bewertungsmodelle.Modell.GORDON)
        }
    }

    // All model values effective in the overall range (base + 0.85), sorted ascending.
    fun combinedValues(
        basis: List<Bewertungsmodelle.Ergebnis>,
        stand: Stand,
        gattung: Bewertungsmodelle.Gattung,
    ): List<Double> {
        val gefilterteBasis = basis.filterNot { it.modell in replacedModels(stand, gattung) }
        return (Bewertungsmodelle.valuesOf(gefilterteBasis) + valuesOf(stand)).sorted()
    }

    // If the range of model values (highest divided by lowest) spreads beyond this factor, the verdict counts as mixed:
    // page, sheet and report then show "Uneinheitlich" instead of the rating of the rules.
    // [0.90] From four values Q3/Q1 > 3 applies (Runde17x.QUARTIL_UNEINHEITLICH), with three values highest divided by lowest > 5 (this constant).
    const val STREUUNG_UNEINHEITLICH = Runde17x.MAXMIN_UNEINHEITLICH

    // One source for model set, median and verdict: base and additional models (both count towards the range), the same values for
    // median, spread and position of the price. Page, valuation sheet, finder and export call only this function.
    // basis: all base models (also the non-applicable ones), zaehlendeBasis: the base models that can count towards the range
    // (for REITs with AFFO without the standard DCF), erweitert: the additional models, werte: all values of the range ascending,
    // gesamt: median, range and rating (null with fewer than four models), infoMedian: median only for information with too few models, streuFaktor: highest divided by lowest value.
    class Auswertung(
        val basis: List<Bewertungsmodelle.Ergebnis>,
        val zaehlendeBasis: List<Bewertungsmodelle.Ergebnis>,
        val erweitert: Stand,
        val werte: List<Double>,
        val gesamt: Bewertungsmodelle.Gesamt?,
        val streuFaktor: Double?,
    ) {
        // Additional models with a value that count towards the range (without Rule of 40)
        // Median as mere information if there are too few models for a verdict (null otherwise)
        val infoMedian: Double? get() = if (gesamt == null) Bewertungsmodelle.infoMedian(werte) else null

        val zaehlendeErweiterung: List<Ergebnis>
            get() = erweitert.modelle.filter { it.zaehlt && it.anwendbar && (it.wertJeAktie ?: 0.0).let { v -> v > 0.0 && v.isFinite() } }

        // Number of models that count in median and range: the same number as gesamt.anzahl
        val anzahl: Int get() = werte.size

        // Solid verdict with too broad a spread: "Uneinheitlich"
        val uneinheitlich: Boolean
            get() = isInconsistent(gesamt, streuFaktor)
    }

    // [0.90] Uncertainty level by the number of valid models (model: Finbox, https://finbox.com/blog/introducing-finbox-uncertainty-levels-to-fair-value-estimates/):
    // from 6 normal, 4 to 5 elevated; below that there is no range and no verdict (Bewertungsmodelle.SPANNE_MIN_MODELLE).
    enum class Unsicherheit { NORMAL, ERHOEHT }

    fun uncertaintyFor(anzahl: Int): Unsicherheit? = when {
        anzahl >= 6 -> Unsicherheit.NORMAL
        anzahl >= Bewertungsmodelle.SPANNE_MIN_MODELLE -> Unsicherheit.ERHOEHT
        else -> null
    }

    // Spread for "Uneinheitlich": upper to lower quartile of the weighted votes, the same numbers as the shown range; without an overall value that of the values
    fun spreadOf(gesamt: Bewertungsmodelle.Gesamt?, werte: List<Double>): Double? = gesamt?.combined?.spread ?: Runde17x.dispersionMeasure(werte)

    fun isInconsistent(gesamt: Bewertungsmodelle.Gesamt?, streuFaktor: Double?): Boolean =
        gesamt != null && gesamt.einstufung != null && Runde17x.isVerdictViable(gesamt.anzahl) && (streuFaktor ?: 0.0) > Runde17x.inconsistencyThreshold(gesamt.anzahl)

    fun evaluate(e: Bewertungsmodelle.Eingabe, waage: Int?, kennzahlenFehlen: Boolean): Auswertung {
        val basis = Bewertungsmodelle.allOf(e)
        val erw = allOf(e)
        val zaehlend = countedBaseResults(basis, erw, e.gattung)
        val werte = combinedValues(basis, erw, e.gattung)
        val gesamt = totalWithExtensions(basis, erw, e.gattung, e.kurs, waage, kennzahlenFehlen)
        return Auswertung(basis, zaehlend, erw, werte, gesamt, spreadOf(gesamt, werte))
    }

    // Base models that can count towards the range (without the replaced ones, see ersetzt)
    fun countedBaseResults(basis: List<Bewertungsmodelle.Ergebnis>, stand: Stand, gattung: Bewertungsmodelle.Gattung): List<Bewertungsmodelle.Ergebnis> =
        basis.filterNot { it.modell in replacedModels(stand, gattung) }
}
