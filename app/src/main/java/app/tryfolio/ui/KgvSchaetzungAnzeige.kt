package app.tryfolio.ui

import app.tryfolio.data.Quote
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.KgvSchaetzung
import app.tryfolio.i18n.RueckfallTexte
import app.tryfolio.market.MarketApi

// Estimated forward P/E on the security page (calculation in engine/KgvSchaetzung.kt): shown only where Yahoo gives no
// forward P/E, with the suffix "geschaetzt" (estimated) in the value and the calculation behind tapping the row.
internal object KgvSchaetzungAnzeige {

    // Estimate for profile and price; null if Yahoo gives a forward P/E (also a negative one: loss), the price is missing, price
    // and earnings are in different currencies or the figures are not enough
    fun forItem(p: MarketApi.Profile?, q: Quote?): KgvSchaetzung.Ergebnis? {
        if (p == null || q == null || p.forwardPe != 0.0) return null
        val kurs = q.nativePrice.takeIf { it > 0.0 } ?: return null
        if (p.financialCurrency.isNotBlank() && p.financialCurrency != q.nativeCurrency) return null
        val m = p.mehr
        return KgvSchaetzung.estimateFromPoints(
            KgvSchaetzung.Eingabe(
                kurs = kurs, gewinnJeAktie = p.eps, gewinnErwartet = m.gewinnErwartet,
                wachstumJahr = m.gewinnWachstumJahr, wachstumFolgejahr = m.gewinnWachstumFolgejahr,
                jahresGewinne = p.yearly.takeLast(5).map { it.earnings }, umsatz = p.revenue, umsatzWachstum = m.umsatzWachstumFolgejahr,
                nettomarge = p.profitMargin, aktien = m.aktien,
            ),
        )
    }

    // Value in the row: "22,3× (geschaetzt)"
    fun valueFor(e: KgvSchaetzung.Ergebnis): String = "${Fmt.num(e.kgv, 1)}×"

    private fun growthOf(v: Double): String = (if (v > 0.0) "+" else "") + Fmt.pct(v, 1)

    // Calculation as text with bullet points: header, the steps of the chosen path, if a cap was applied a sentence about it
    fun calculationSteps(e: KgvSchaetzung.Ergebnis, waehrung: String): String {
        val symbol = Derivatives.currencySymbol(waehrung)
        fun moneyText(v: Double) = Fmt.price(v, symbol)
        val schritte = RueckfallTexte.t(
            "kgvS." + e.weg.name,
            moneyText(e.gewinnErwartet), moneyText(e.kurs), Fmt.num(e.kgv, 1), e.gewinnJetzt?.let { moneyText(it) }.orEmpty(),
            e.wachstum?.let { growthOf(it) }.orEmpty(), e.jahre.toString(), e.umsatz?.let { Fmt.compact(it) + " " + symbol }.orEmpty(),
            e.marge?.let { Fmt.pct(it, 1) }.orEmpty(), e.aktien?.let { Fmt.compact(it) }.orEmpty(),
        )
        return RueckfallTexte.t("kgvS.kopf") + "\n\n" + schritte + if (e.gedeckelt) "\n\n" + RueckfallTexte.t("kgvS.deckel") else ""
    }
}
