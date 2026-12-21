package app.tryfolio.engine

// Round 16, 1802: second plausibility check of the per-share figures, independent of estimates. EPS times share count
// must fit the reported net income, book value per share times share count the equity. If one of the two sums differs by more
// than a factor of 2, the source's per-share values are unusable (stock split not considered, different unit). Pure
// calculation, testable without network.
object Runde16 {
    const val FAKTOR = 2.0

    class Ergebnis(
        val unbrauchbar: Boolean,
        // Share count used for the check (market cap divided by price, otherwise reported share count); null without a check
        val aktien: Double?,
        // P/E and P/B from the totals (market cap divided by net income or equity); null if not computable
        val kgv: Double?,
        val kbv: Double?,
    )

    private val KEINE = Ergebnis(false, null, null, null)

    private fun positionOrValue(x: Double?): Boolean = x != null && x.isFinite() && x > 0.0

    private fun fitsTo(a: Double, b: Double): Boolean = a / b in (1.0 / FAKTOR)..FAKTOR

    // Price in the main currency: convert pence (GBp, GBX) and cents (ZAc) to pounds or rand, so that price and market cap fit together
    fun majorCurrency(w: String): String = when (w) { "GBp", "GBX" -> "GBP"; "ZAc", "ZAC" -> "ZAR"; "ILA" -> "ILS"; else -> w }

    fun priceInMajorCurrency(kurs: Double, waehrung: String?): Double = when (waehrung) {
        "GBp", "GBX", "ZAc", "ZAC", "ILA" -> kurs / 100.0
        else -> kurs
    }

    // eps, buchwert: per share; nettogewinn: earnings of the last twelve months (otherwise last fiscal year); eigenkapital: last balance sheet.
    // All amounts in the reporting currency. waehrungGleich: trading and reporting currency are the same (otherwise no check, e.g.
    // for depositary receipts). Loss and negative equity are not checked.
    fun verify(
        eps: Double, buchwert: Double, kurs: Double, boersenwert: Double, aktien: Double,
        nettogewinn: Double, eigenkapital: Double, waehrungGleich: Boolean,
        // P/E and P/B from the totals only if the market cap comes from the live price fetch that the page
        // also shows; a remembered or missing market cap yields no P/E (Michelin: 3.15 from a wrong market cap)
        kgvRechnen: Boolean = true,
    ): Ergebnis {
        if (!waehrungGleich) return KEINE
        val implizit = if (positionOrValue(kurs) && positionOrValue(boersenwert)) boersenwert / kurs else null
        val s = implizit ?: aktien.takeIf { positionOrValue(it) } ?: return KEINE
        val epsFalsch = positionOrValue(eps) && positionOrValue(nettogewinn) && !fitsTo(eps * s, nettogewinn)
        val buchFalsch = positionOrValue(buchwert) && positionOrValue(eigenkapital) && !fitsTo(buchwert * s, eigenkapital)
        if (!epsFalsch && !buchFalsch) return Ergebnis(false, s, null, null)
        // The market cap is usable if it fits the reported share count (or there is none)
        val boersenwertOk = kgvRechnen && positionOrValue(boersenwert) && (!positionOrValue(aktien) || implizit == null || fitsTo(implizit, aktien))
        val kgv = if (boersenwertOk && positionOrValue(nettogewinn)) boersenwert / nettogewinn else null
        val kbv = if (boersenwertOk && positionOrValue(eigenkapital)) boersenwert / eigenkapital else null
        return Ergebnis(true, s, kgv, kbv)
    }

    // The distribution (dividend per share times share count) is supported by the totals if it does not exceed net income
    fun isPayoutPlausible(dividendeJeAktie: Double, aktien: Double?, nettogewinn: Double): Boolean =
        positionOrValue(aktien) && positionOrValue(nettogewinn) && dividendeJeAktie.isFinite() && dividendeJeAktie * aktien!! <= nettogewinn
}
