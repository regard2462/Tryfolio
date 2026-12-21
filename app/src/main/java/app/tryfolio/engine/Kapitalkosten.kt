package app.tryfolio.engine

// [0.90] Cost of equity from a single mould. Every model that discounts with the cost of equity (DCF, Gordon, residual income,
// earnings value via the WACC, entity FCF, EVA, AFFO, H model, bank traffic light) and the Graham formula (bond rate) calculates with
// this rate:
//
//     cost of equity = safe rate + equity risk premium × beta + country risk premium, limited to 7 to 15 %.
//
//  - Safe rate by the stock's trading currency: USD the yield of ten-year US government bonds (^TNX), EUR the ten-year
//    German government bond (ECB, euro area), the currencies of the FRED countries the OECD series of ten-year yields, otherwise the deposit rate
//    of the settings as fallback (marked as fallback in the assumptions line).
//  - Equity risk premium selectable: fixed 5 % (default) or the implied premium of the S&P 500 after Damodaran (engine/Damodaran.kt).
//    Source of the 5 %: beta factor convention of the app since 0.81. Damodaran implies 4.62 % on 1.12.2026, his variants
//    lie at 3.55 to 6.08 % (https://pages.stern.nyu.edu/~adamodar/New_Home_Page/home.htm), so 5 % is justifiable.
//  - Country premium (Damodaran, engine/LaenderPraemie.kt) the same in all models.
//  - Beta limited to 0.6 to 1.6, without beta 1.0.
// Model for the structure: Simply Wall St (rate, Damodaran premium, sector beta 0.8 to 2)
// https://raw.githubusercontent.com/SimplyWallSt/Company-Analysis-Model/master/MODEL.markdown
// Pure calculation without network fetch; the fetches are in AppStateKapital.kt.
object Kapitalkosten {

    // Equity risk premium in percent per beta point (default)
    const val ERP_FEST = 5.0
    // Limits of a read implied premium; what lies outside is a reading error and the fixed premium applies
    const val ERP_MIN = 2.0
    const val ERP_MAX = 9.0

    // Limits of the cost of equity in percent (uniform for all models)
    const val KOSTEN_MIN = 7.0
    const val KOSTEN_MAX = 15.0
    const val BETA_MIN = 0.6
    const val BETA_MAX = 1.6
    const val LAENDER_MAX = 15.0

    // Rate if the input contains no usable safe rate (percent)
    const val ZINS_RUECKFALL = 2.0

    // Where the safe rate comes from. EINSTELLUNG is the fallback (deposit rate of the settings), not a long-term rate.
    // [0.90] LAND_AMT: the ten-year yield from the country's finance ministry (Japan, daily value), before the OECD monthly series at FRED (LAND_RENDITE); at the end
    // of the list because the index is stored in the assumptions
    enum class ZinsQuelle { US_RENDITE, EURO_RENDITE, LAND_RENDITE, EINSTELLUNG, LAND_AMT }

    enum class ErpModus { FEST, DAMODARAN }

    // Rate in percent with source
    data class Zins(val wert: Double, val quelle: ZinsQuelle)

    // Read market rates for the choice by currency; null where the source is missing
    class Zinsen(val usRendite: Double?, val euroRendite: Double?, val landRendite: Double?, val einstellung: Double, val landAmtlich: Boolean = false)

    // All components of the rate; the assumptions line of the models shows them
    data class Satz(
        val zins: Double, val zinsQuelle: ZinsQuelle, val erp: Double, val beta: Double, val laenderPraemie: Double, val eigenkapital: Double,
    )

    // Subunits (pence, agorot, cents) count as the main currency
    fun currencyCodeFor(handel: String): String {
        val h = handel.trim()
        return when (h) {
            "GBp", "GBX" -> "GBP"
            "ILA" -> "ILS"
            "ZAc", "ZAC" -> "ZAR"
            else -> h.uppercase()
        }
    }

    // Safe rate by trading currency: USD the US yield, EUR the Bund yield, otherwise the country yield of the currency (FRED),
    // otherwise the deposit rate of the settings. A missing source falls back to the deposit rate (source EINSTELLUNG).
    fun riskFreeRate(handelsWaehrung: String, z: Zinsen): Zins {
        fun usableUrl(x: Double?) = x?.takeIf { it.isFinite() && it > 0.0 && it < 30.0 }
        val code = currencyCodeFor(handelsWaehrung)
        val gewaehlt = when (code) {
            "USD" -> usableUrl(z.usRendite)?.let { Zins(it, ZinsQuelle.US_RENDITE) }
            "EUR" -> usableUrl(z.euroRendite)?.let { Zins(it, ZinsQuelle.EURO_RENDITE) }
            "" -> null
            else -> usableUrl(z.landRendite)?.let { Zins(it, if (z.landAmtlich) ZinsQuelle.LAND_AMT else ZinsQuelle.LAND_RENDITE) }
        }
        return gewaehlt ?: Zins(z.einstellung.takeIf { it.isFinite() && it >= 0.0 } ?: ZINS_RUECKFALL, ZinsQuelle.EINSTELLUNG)
    }

    // Equity risk premium: fixed or the implied premium (percent), if chosen and readable
    fun erp(modus: ErpModus, damodaranImplizit: Double?): Double =
        if (modus == ErpModus.DAMODARAN) damodaranImplizit?.takeIf { it.isFinite() && it in ERP_MIN..ERP_MAX } ?: ERP_FEST else ERP_FEST

    fun beta(beta: Double?): Double = beta?.takeIf { it.isFinite() && it > 0.0 }?.coerceIn(BETA_MIN, BETA_MAX) ?: 1.0

    // The rate from its components (percent)
    fun sentenceOrRate(zins: Double, zinsQuelle: ZinsQuelle, beta: Double?, erp: Double, laenderPraemie: Double): Satz {
        val z = zins.takeIf { it.isFinite() && it >= 0.0 } ?: ZINS_RUECKFALL
        val b = beta(beta)
        val e = erp.takeIf { it.isFinite() && it > 0.0 } ?: ERP_FEST
        val crp = laenderPraemie.takeIf { it.isFinite() && it >= 0.0 }?.coerceAtMost(LAENDER_MAX) ?: 0.0
        return Satz(z, zinsQuelle, e, b, crp, (z + e * b + crp).coerceIn(KOSTEN_MIN, KOSTEN_MAX))
    }

    // The rate of a model's input: one function for all
    fun sentenceOrRate(e: Bewertungsmodelle.Eingabe): Satz = sentenceOrRate(e.risikofrei, e.zinsQuelle, e.beta, e.erp, e.laenderPraemie)

    // Cost of equity of the input in percent
    fun equityOf(e: Bewertungsmodelle.Eingabe): Double = sentenceOrRate(e).eigenkapital
}
