package app.tryfolio.ui

import app.tryfolio.data.Quote
import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.KgvSchaetzung
import app.tryfolio.i18n.RueckfallTexte
import app.tryfolio.market.MarketApi

// Geschaetztes erwartetes KGV auf der Wertpapierseite (Rechnung in engine/KgvSchaetzung.kt): steht nur da, wo Yahoo kein
// erwartetes KGV nennt, mit dem Zusatz "geschaetzt" im Wert und dem Rechenweg hinter dem Antippen der Zeile.
internal object KgvSchaetzungAnzeige {

    // Schaetzung zu Profil und Kurs; null, wenn Yahoo ein erwartetes KGV nennt (auch ein negatives: Verlust), der Kurs fehlt, Kurs
    // und Gewinn in verschiedenen Waehrungen stehen oder die Zahlen nicht reichen
    fun fuer(p: MarketApi.Profile?, q: Quote?): KgvSchaetzung.Ergebnis? {
        if (p == null || q == null || p.forwardPe != 0.0) return null
        val kurs = q.nativePrice.takeIf { it > 0.0 } ?: return null
        if (p.financialCurrency.isNotBlank() && p.financialCurrency != q.nativeCurrency) return null
        val m = p.mehr
        return KgvSchaetzung.schaetzen(
            KgvSchaetzung.Eingabe(
                kurs = kurs, gewinnJeAktie = p.eps, gewinnErwartet = m.gewinnErwartet,
                wachstumJahr = m.gewinnWachstumJahr, wachstumFolgejahr = m.gewinnWachstumFolgejahr,
                jahresGewinne = p.yearly.takeLast(5).map { it.earnings }, umsatz = p.revenue, umsatzWachstum = m.umsatzWachstumFolgejahr,
                nettomarge = p.profitMargin, aktien = m.aktien,
            ),
        )
    }

    // Wert in der Zeile: "22,3× (geschaetzt)"
    fun wert(e: KgvSchaetzung.Ergebnis): String = "${Fmt.num(e.kgv, 1)}×"

    private fun wachstum(v: Double): String = (if (v > 0.0) "+" else "") + Fmt.pct(v, 1)

    // Rechenweg als Text mit Stichpunkten: Kopf, die Schritte des gewaehlten Wegs, bei einem gegriffenen Deckel ein Satz dazu
    fun rechenweg(e: KgvSchaetzung.Ergebnis, waehrung: String): String {
        val symbol = Derivatives.currencySymbol(waehrung)
        fun geld(v: Double) = Fmt.price(v, symbol)
        val schritte = RueckfallTexte.t(
            "kgvS." + e.weg.name,
            geld(e.gewinnErwartet), geld(e.kurs), Fmt.num(e.kgv, 1), e.gewinnJetzt?.let { geld(it) }.orEmpty(),
            e.wachstum?.let { wachstum(it) }.orEmpty(), e.jahre.toString(), e.umsatz?.let { Fmt.compact(it) + " " + symbol }.orEmpty(),
            e.marge?.let { Fmt.pct(it, 1) }.orEmpty(), e.aktien?.let { Fmt.compact(it) }.orEmpty(),
        )
        return RueckfallTexte.t("kgvS.kopf") + "\n\n" + schritte + if (e.gedeckelt) "\n\n" + RueckfallTexte.t("kgvS.deckel") else ""
    }
}
