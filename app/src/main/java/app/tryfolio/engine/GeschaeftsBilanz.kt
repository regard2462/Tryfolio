package app.tryfolio.engine

// What a purchase or sale by a person from the filings yields today, without inventing anything: the price since the trade
// from the person's point of view, the remaining holding at today's value and the profit only where the cost basis is documented
// (market purchase in the filings or exercise price of an option on the day of the sale). A Form 4 gives no cost basis for freely
// bought stocks; without evidence there is no profit.
object GeschaeftsBilanz {

    // profit (betrag, negative for a loss) and percent (0.35 = 35 % above cost basis).
    data class Gewinn(val betrag: Double, val prozent: Double)

    // price distance since the trade (today against purchase or sale price, -0.23 = 23 % below) from the person's point of view:
    // positive is good for them. After a sale a fallen price is good (sold right), after a purchase a risen one.
    fun distanceInView(abstand: Double, verkauf: Boolean): Double = if (verkauf) -abstand else abstand

    // value of the remaining holding at today's price; null without holding or price.
    fun remainingValue(stueck: Double?, kurs: Double?): Double? =
        if (stueck == null || kurs == null || stueck <= 0 || kurs <= 0) null else stueck * kurs

    // value of a purchase today: the purchase amount times (1 + distance).
    fun purchaseValueToday(betrag: Double, abstand: Double): Double = betrag * (1 + abstand)

    // profit of a sale against a documented cost basis per share (proceeds divided by sale price gives the share count).
    fun profitOf(erloes: Double, verkaufskurs: Double, einstand: Double): Gewinn? {
        if (erloes <= 0 || verkaufskurs <= 0 || einstand <= 0) return null
        return Gewinn(erloes - erloes / verkaufskurs * einstand, verkaufskurs / einstand - 1)
    }

    // profit of a fully sold purchase: kaufBetrag is the amount at the entry price, verkaufskurs the mean sale price.
    fun gainFromPurchase(kaufBetrag: Double, einstieg: Double, verkaufskurs: Double?): Gewinn? {
        if (verkaufskurs == null || kaufBetrag <= 0 || einstieg <= 0 || verkaufskurs <= 0) return null
        val p = verkaufskurs / einstieg - 1
        return Gewinn(kaufBetrag * p, p)
    }
}
