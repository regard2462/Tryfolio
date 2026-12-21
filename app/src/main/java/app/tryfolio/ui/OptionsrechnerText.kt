package app.tryfolio.ui

import app.tryfolio.engine.Optionsrechner
import app.tryfolio.engine.Optionsrechner.Bein
import app.tryfolio.engine.Optionsrechner.Vorlage
import app.tryfolio.engine.OptionsrechnerPlan
import app.tryfolio.engine.OptionsrechnerPlan.Gewinn
import app.tryfolio.i18n.S
import kotlin.math.abs

// Sentence building blocks of the options calculator from the real numbers: key statement and plain-language line on the strategy. Numbers and
// date are joined by non-breaking spaces and never wrap.
// Currency symbols instead of codes: „222 $“ as everywhere in the app (round 9a, 2013)
private const val USD = "$"

private fun asFixed(t: String) = t.replace(' ', ' ')
private fun priceQuoteOf(v: Double) = asFixed(Fmt.price(v, USD))
private fun moneyText(v: Double) = asFixed(Fmt.moneyIn(abs(v), USD, 0))

// One sentence: stake or proceeds, profit range at expiry, maximum profit, maximum loss.
internal fun strategySummarySentence(name: String, tag: String, kurs: Double, e: Optionsrechner.Ergebnis, beine: List<Bein>): String {
    val t = asFixed(tag)
    val n = asFixed(name)
    fun pct(a: Double) = asFixed(Fmt.signedPct((a / kurs - 1) * 100, 1))
    val teile = ArrayList<String>()
    teile += if (e.einsatz >= 0) S.orCoreCost(moneyText(e.einsatz)) else S.orCoreIncome(moneyText(e.einsatz))
    teile += when (val g = OptionsrechnerPlan.profitRange(beine, e.breakEven)) {
        is Gewinn.Ueber -> S.orCoreProfitAbove(n, t, priceQuoteOf(g.a), pct(g.a))
        is Gewinn.Unter -> S.orCoreProfitBelow(n, t, priceQuoteOf(g.a), pct(g.a))
        is Gewinn.Zwischen -> S.orCoreProfitBetween(n, t, priceQuoteOf(g.a), priceQuoteOf(g.b))
        is Gewinn.Ausserhalb -> S.orCoreProfitOutside(n, t, priceQuoteOf(g.a), priceQuoteOf(g.b))
        Gewinn.Immer -> S.orKernGewinnImmer
        Gewinn.Nie -> S.orKernGewinnNie
    }
    e.maxGewinn.wert?.takeIf { it > 0.5 }?.let { teile += S.orCoreMaxProfit(moneyText(it)) }
    val v = e.maxVerlust.wert
    if (v == null) teile += S.orKernVerlustUnbegrenzt else if (v < -0.5) teile += S.orCoreMaxLoss(moneyText(v))
    return teile.joinToString(" ")
}

// One line on the selected template, null for own options or missing numbers.
internal fun plainStrategyText(v: Vorlage, e: Optionsrechner.Ergebnis, beine: List<Bein>): String? {
    val be = e.breakEven
    val einnahme = moneyText(e.einsatz)
    val gewinn = e.maxGewinn.wert?.let { moneyText(it) }
    val s = when (v) {
        Vorlage.LONG_CALL, Vorlage.LONG_PUT -> be.firstOrNull()?.let { listOf(priceQuoteOf(it), "", "") }
        Vorlage.COVERED_CALL -> beine.firstOrNull { it.art == Optionsrechner.Art.CALL }?.let { listOf(einnahme, priceQuoteOf(it.strike), "") }
        Vorlage.CASH_SECURED_PUT -> be.firstOrNull()?.let { listOf(einnahme, priceQuoteOf(it), "") }
        Vorlage.BULL_CALL_SPREAD, Vorlage.BEAR_PUT_SPREAD -> if (be.isNotEmpty() && gewinn != null) listOf(priceQuoteOf(be.first()), gewinn, "") else null
        Vorlage.STRADDLE, Vorlage.STRANGLE -> if (be.size >= 2) listOf(priceQuoteOf(be.last()), priceQuoteOf(be.first()), "") else null
        Vorlage.IRON_CONDOR -> if (be.size >= 2) listOf(einnahme, priceQuoteOf(be.first()), priceQuoteOf(be.last())) else null
        Vorlage.BUTTERFLY -> if (be.size >= 2 && gewinn != null) listOf(priceQuoteOf(be.first()), priceQuoteOf(be.last()), gewinn) else null
        Vorlage.COLLAR -> {
            val put = beine.firstOrNull { it.art == Optionsrechner.Art.PUT }
            val call = beine.firstOrNull { it.art == Optionsrechner.Art.CALL }
            if (put != null && call != null) listOf(priceQuoteOf(put.strike), priceQuoteOf(call.strike), "") else null
        }
        Vorlage.SCHUTZ_PUT -> beine.firstOrNull { it.art == Optionsrechner.Art.PUT }?.let { listOf(priceQuoteOf(it.strike), einnahme, "") }
        Vorlage.EIGENE -> null
    } ?: return null
    return S.orPlain(v.name, s[0], s[1], s[2]).takeIf { it.isNotBlank() }
}

// Expiry in the selection: day and month, in another year with the year, e.g. „15. Jan. 27“.
internal fun expiryDateText(verfallS: Long): String {
    val ms = verfallS * 1000
    val jahr = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).year
    val jetzt = java.time.LocalDate.now().year
    return if (jahr == jetzt) Fmt.dayMonth(ms) else Fmt.dayMonth(ms) + " " + Fmt.shortDate(ms).takeLast(2)
}
