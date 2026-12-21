package app.tryfolio.engine

import kotlin.math.roundToInt
import kotlin.math.abs

// Valuation, balance sheet and growth of a stock at a glance (5.92): one traffic light each with the reasons that the
// security page shows in everyday language. Plus the direction of short sales and the deviation of reported figures
// from expectations. Pure calculation, the texts are in the language files.
object Bewertungsblick {

    enum class Ampel { GRUEN, GELB, ROT }

    // Assumptions for the valuation row: ten years, 8 % expected return, afterwards P/E 15 (or that of the industry).
    const val JAHRE = 10
    const val RENDITE = 8.0
    const val ZIEL_KGV = 15.0

    // The P/E of a security for all displays and calculations: first from the profile, otherwise from the price fetch.
    // null without a positive P/E.
    fun priceEarningsOrNull(profil: Double?, kurs: Double?): Double? =
        profil?.takeIf { it > 0 && it.isFinite() } ?: kurs?.takeIf { it > 0 && it.isFinite() }

    // P/E at the end of the ten years: rounded industry average between 8 and 20, without industry 15. [Runde 25] Upper limit 20 instead of 35:
    // a premium to a P/E of 35 after ten years (for example chip companies, software) pays the expected return solely from the
    // revaluation of the P/E, what is priced in would then be "0 % growth". 20 is a long-term usual level for mature companies.
    fun targetPe(branche: Double?): Double =
        branche?.takeIf { it.isFinite() }?.let { it.roundToInt().coerceIn(8, 20).toDouble() } ?: ZIEL_KGV

    // Banks and insurers (5.94): debt is their business, earnings fluctuate with provisions, the P/E says
    // little. They are valued by the price-to-book ratio against what the return on equity justifies:
    // appropriate P/B = (ROE − g) / (r − g) with g = 2 % growth and r from the central rate (Kapitalkosten.kt, at least 7 %); BANK_KAPITALKOSTEN (10 %) applied until 0.89. Up to the appropriate
    // P/B green, up to 30 % above it yellow, otherwise red; if the return does not cover the growth, red.
    const val BANK_KAPITALKOSTEN = 10.0
    const val BANK_WACHSTUM = 2.0
    const val BANK_SPIELRAUM = 1.3

    // [0.90] Cost of capital of the bank from the central rate (Kapitalkosten.kt: interest rate by trading currency, premium, beta, country premium), as in the
    // models. Without a passed rate the fallback interest rate with beta and a fixed premium applies.
    fun bankCostOfCapital(beta: Double?): Double = Bewertungsmodelle.costOfEquity(Kapitalkosten.ZINS_RUECKFALL, beta)

    // Business with the own balance sheet (Yahoo industries): banks, insurers, mortgage and credit financiers.
    // Asset managers and exchanges earn from fees and stay with the P/E.
    fun isBalanceSheetBusiness(branche: String): Boolean {
        val b = branche.lowercase()
        return listOf("bank", "insurance", "mortgage", "credit services").any { b.contains(it) }
    }

    // roe in percent; angemessen null if the return does not cover the growth.
    data class BankBewertung(val ampel: Ampel, val kbv: Double, val roe: Double, val angemessen: Double?, val kapitalkosten: Double = BANK_KAPITALKOSTEN)

    fun bankValuation(kbv: Double, roe: Double, beta: Double? = null, kapitalkosten: Double? = null): BankBewertung? {
        if (!(kbv > 0) || !roe.isFinite() || roe == 0.0) return null
        val kosten = kapitalkosten?.takeIf { it.isFinite() && it > BANK_WACHSTUM } ?: bankCostOfCapital(beta)
        val angemessen = ((roe - BANK_WACHSTUM) / (kosten - BANK_WACHSTUM)).takeIf { it > 0 }
        val ampel = when {
            angemessen == null -> Ampel.ROT
            kbv <= angemessen -> Ampel.GRUEN
            kbv <= angemessen * BANK_SPIELRAUM -> Ampel.GELB
            else -> Ampel.ROT
        }
        return BankBewertung(ampel, kbv, roe, angemessen, kosten)
    }

    // Balance sheet quality of a bank: return on total assets (from 1 % good, below 0.5 % weak) and equity ratio
    // (from 8 % good, below 5 % thin), both in percent. The worse traffic light counts; without both values null.
    data class BankBilanz(val ampel: Ampel, val roa: Double?, val ekQuote: Double?)

    fun bankBalanceSheet(roa: Double?, ekQuote: Double?): BankBilanz? {
        val a = roa?.takeIf { it.isFinite() && it != 0.0 }
        val e = ekQuote?.takeIf { it.isFinite() && it > 0 && it < 100 }
        if (a == null && e == null) return null
        val stufen = listOfNotNull(
            a?.let { if (it >= 1.0) 0 else if (it >= 0.5) 1 else 2 },
            e?.let { if (it >= 8.0) 0 else if (it >= 5.0) 1 else 2 },
        )
        return BankBilanz(Ampel.entries[stufen.max()], a, e)
    }

    // Equity ratio in percent from total assets and liabilities of the last financial statement.
    fun equityRatio(bilanzsumme: Double?, verbindlichkeiten: Double?): Double? =
        if (bilanzsumme != null && verbindlichkeiten != null && bilanzsumme > 0 && verbindlichkeiten >= 0 && verbindlichkeiten < bilanzsumme)
            (bilanzsumme - verbindlichkeiten) / bilanzsumme * 100 else null

    // Valuation: necessary is the earnings growth per year priced into the price (ReverseDcf), so far the growth of the
    // last annual earnings, expected that of the analysts (all in percent). Green if the growth so far (otherwise the
    // expected one) is enough, yellow up to 5 points above it, otherwise red. Without a comparison the necessary growth
    // counts alone: up to 3 % green, up to 10 % yellow.
    data class Bewertung(val ampel: Ampel, val noetig: Double, val vergleich: Double?)

    fun valuationOf(noetig: Double, bisher: Double?, erwartet: Double?): Bewertung {
        val vergleich = bisher ?: erwartet
        val ampel = if (vergleich != null) {
            val luecke = noetig - vergleich
            when {
                luecke <= 0.0 -> Ampel.GRUEN
                luecke <= 5.0 -> Ampel.GELB
                else -> Ampel.ROT
            }
        } else when {
            noetig <= 3.0 -> Ampel.GRUEN
            noetig <= 10.0 -> Ampel.GELB
            else -> Ampel.ROT
        }
        return Bewertung(ampel, noetig, vergleich)
    }

    // Growth for the fair value: the growth so far, limited to 0 to 25 % per year, so that single outliers
    // (a loss year at the start) do not produce a nonsensical value.
    fun growthAssumption(bisher: Double?): Double? = bisher?.coerceIn(0.0, 25.0)

    // Fair value per share at wachstum percent earnings growth with the same assumptions as ReverseDcf: price times value
    // today per earnings, divided by today's P/E. At exactly the priced-in growth it equals the price.
    // null without a positive P/E.
    fun fairPrice(kurs: Double, kgv: Double, wachstum: Double, zielKgv: Double = ZIEL_KGV, dividendenrendite: Double = 0.0): Double? {
        if (!(kurs > 0) || !(kgv > 0) || !(zielKgv > 0)) return null
        return kurs * ReverseDcf.presentValue(wachstum, JAHRE, zielKgv, RENDITE, ReverseDcf.payoutShareFor(kgv, dividendenrendite)) / kgv
    }

    // Reasons for the balance sheet traffic light in the order in which they appear in the sentence.
    enum class Grund(val gut: Boolean) {
        PROFITABEL(true), VERLUST(false), SCHULDEN_SINKEN(true), SCHULDEN_STEIGEN(false), GEWINNE_STEIGEN(true), GEWINNE_SINKEN(false),
        GELD_FLIESST(true), GELD_FEHLT(false), PLEITE_RISIKO(false), NEUE_AKTIEN(false),
    }

    data class Bilanz(val ampel: Ampel, val gruende: List<Grund>)

    // Balance sheet from Piotroski and Altman: green for a strong F-score without distress, red for a weak F-score or
    // an Altman zone at risk, otherwise yellow. Up to three reasons, for green the good ones first, otherwise the bad ones.
    fun balanceOf(f: Qualitaet.Piotroski?, z: Qualitaet.Altman?): Bilanz? {
        val stufe = f?.let { Qualitaet.levelOf(it) }
        if (stufe == null && z == null) return null
        val ampel = when {
            stufe == Qualitaet.Stufe.SCHWACH || z?.zone == Qualitaet.Zone.GEFAEHRDET -> Ampel.ROT
            (stufe == Qualitaet.Stufe.STARK || stufe == null) && (z == null || z.zone == Qualitaet.Zone.SICHER) -> Ampel.GRUEN
            else -> Ampel.GELB
        }
        fun isFulfilled(p: Qualitaet.Punkt): Boolean? = f?.pruefungen?.firstOrNull { it.punkt == p }?.erfuellt
        val alle = buildList {
            when (isFulfilled(Qualitaet.Punkt.RENDITE)) { true -> add(Grund.PROFITABEL); false -> add(Grund.VERLUST); null -> {} }
            when (isFulfilled(Qualitaet.Punkt.SCHULDEN_SINKEN)) { true -> add(Grund.SCHULDEN_SINKEN); false -> add(Grund.SCHULDEN_STEIGEN); null -> {} }
            when (isFulfilled(Qualitaet.Punkt.RENDITE_STEIGT)) { true -> add(Grund.GEWINNE_STEIGEN); false -> add(Grund.GEWINNE_SINKEN); null -> {} }
            when (isFulfilled(Qualitaet.Punkt.CASHFLOW)) { true -> add(Grund.GELD_FLIESST); false -> add(Grund.GELD_FEHLT); null -> {} }
            if (z?.zone == Qualitaet.Zone.GEFAEHRDET) add(Grund.PLEITE_RISIKO)
            if (isFulfilled(Qualitaet.Punkt.KEINE_NEUEN_AKTIEN) == false) add(Grund.NEUE_AKTIEN)
        }
        val gute = alle.filter { it.gut }
        val schlechte = alle.filter { !it.gut }
        val gruende = when (ampel) {
            Ampel.GRUEN -> gute + schlechte
            Ampel.ROT -> schlechte + gute
            // Yellow: one good point, then the bad ones
            Ampel.GELB -> gute.take(1) + schlechte + gute.drop(1)
        }.take(3)
        return Bilanz(ampel, gruende)
    }

    // Growth in the last fiscal year (percent versus the previous year): green if revenue rises by more than 3 % and
    // earnings do not fall; red for shrinking revenue (below -3 %) or an earnings decline of more than 15 %.
    fun growthOf(umsatz: Double?, gewinn: Double?): Ampel? {
        if (umsatz == null && gewinn == null) return null
        return when {
            (umsatz != null && umsatz < -3.0) || (gewinn != null && gewinn < -15.0) -> Ampel.ROT
            (umsatz == null || umsatz > 3.0) && (gewinn == null || gewinn >= 0.0) -> Ampel.GRUEN
            else -> Ampel.GELB
        }
    }

    // Change versus the previous year in percent, relative to the magnitude of the previous year (from -10 to +5 is +150 %);
    // null without a previous year or with previous year 0.
    fun changeBetween(jetzt: Double?, vorher: Double?): Double? =
        if (jetzt != null && vorher != null && vorher != 0.0) (jetzt - vorher) / abs(vorher) * 100.0 else null

    // Sign change between previous year and now: a percentage would then be misleading (from -10 to +5 is
    // arithmetically +150 %), the display says instead that a loss turned into a profit or the other way round.
    enum class Wechsel { VERLUST_ZU_GEWINN, GEWINN_ZU_VERLUST }

    fun changeOver(jetzt: Double?, vorher: Double?): Wechsel? = when {
        jetzt == null || vorher == null -> null
        vorher < 0 && jetzt > 0 -> Wechsel.VERLUST_ZU_GEWINN
        vorher > 0 && jetzt < 0 -> Wechsel.GEWINN_ZU_VERLUST
        else -> null
    }

    enum class Trend { STEIGEND, FALLEND, GLEICH }

    // Level of short sales for a verdict in words (5.94): 0 few, 1 some, 2 many, 3 very many bets on
    // falling prices. US securities: share of the freely tradable shares (below 5, 10, 20 %). Otherwise the sum of the
    // reported positions from 0.5 %, which only captures the largest bets and is therefore lower (below 1, 3, 5 %).
    fun shortInterestLevel(anteil: Double, us: Boolean): Int {
        val grenzen = if (us) listOf(5.0, 10.0, 20.0) else listOf(1.0, 3.0, 5.0)
        return grenzen.count { anteil >= it }
    }

    // Direction of short sales: more than 5 % more shares sold short than before counts as rising, more than 5 %
    // fewer as falling. null without a comparison value.
    fun shortInterestTrend(jetzt: Double, vorher: Double?): Trend? {
        if (vorher == null || !(vorher > 0) || jetzt < 0) return null
        val r = jetzt / vorher - 1.0
        return when {
            r > 0.05 -> Trend.STEIGEND
            r < -0.05 -> Trend.FALLEND
            else -> Trend.GLEICH
        }
    }

    // Reported figures against expectations: deviation in percent of the expectation; above +2 % better (green), below -2 %
    // worse (red), in between as expected (yellow). null without an expectation.
    // prozentSinnvoll: false for a sign change or an expectation near zero, then the UI shows the difference in the currency.
    data class Ueberraschung(val ampel: Ampel, val abweichung: Double, val prozentSinnvoll: Boolean = true)

    // Without a result if actual and expectation are in different units (Gewinnueberraschung.vergleichbar).
    fun surpriseOf(ist: Double, erwartet: Double): Ueberraschung? {
        if (!Gewinnueberraschung.isComparable(ist, erwartet)) return null
        val a = Gewinnueberraschung.deviationFromEstimate(ist, erwartet) ?: return null
        val ampel = when (Gewinnueberraschung.verdictOf(a)) {
            Gewinnueberraschung.Urteil.UEBERTROFFEN -> Ampel.GRUEN
            Gewinnueberraschung.Urteil.VERFEHLT -> Ampel.ROT
            Gewinnueberraschung.Urteil.WIE_ERWARTET -> Ampel.GELB
        }
        return Ueberraschung(ampel, a, Gewinnueberraschung.isPercentMeaningful(ist, erwartet))
    }
}
