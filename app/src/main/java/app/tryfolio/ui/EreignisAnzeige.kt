package app.tryfolio.ui

import app.tryfolio.engine.Gewinnueberraschung
import app.tryfolio.i18n.Ereignis0112Texte
import app.tryfolio.i18n.S
import kotlin.math.abs

// Texts of the event rows from numbers: dividend per share and EPS against expectation.
internal object EreignisAnzeige {

    // The dividends from the market service are already in euros per unit (converted at today's rate). They are therefore brought as euros
    // into the page's currency and never once more from the security's trading currency.
    const val DIVIDENDE_WAEHRUNG = "EUR"

    // Amount with as few decimals as necessary, at least two: 0,9800 becomes 0,98, 0,1317 stays (four digits carry information).
    fun shortForm(text: String, deutsch: Boolean): String {
        val sep = if (deutsch) "," else "."
        return Regex("(?<=[0-9])" + Regex.escape(sep) + "([0-9]{3,})").replace(text) { m -> sep + m.groupValues[1].trimEnd('0').padEnd(2, '0') }
    }

    fun priceFor(umr: SeitenWaehrung, wert: Double, waehrung: String): String =
        shortForm(umr.priceFor(wert, waehrung), app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)

    // Addition before the text of a past row: the year if it is not the current one (day and month are in the date field); otherwise null.
    fun yearSuffix(ts: Long, jetzt: Long): String? {
        val zone = java.time.ZoneId.systemDefault()
        val j = java.time.Instant.ofEpochMilli(ts).atZone(zone).year
        return if (j == java.time.Instant.ofEpochMilli(jetzt).atZone(zone).year) null else j.toString()
    }

    fun dividendAmountText(betragEuro: Double, umr: SeitenWaehrung): String = priceFor(umr, betragEuro, DIVIDENDE_WAEHRUNG)

    // Past ex-dates of the sheet: time and text per dividend whose ex-date is not after now.
    class DividendenZeile(val ts: Long, val text: String)

    fun pastDividends(dividenden: List<app.tryfolio.market.MarketApi.DividendEvent>, jetzt: Long, umr: SeitenWaehrung): List<DividendenZeile> =
        dividenden.filter { it.exDate <= jetzt }.map { DividendenZeile(it.exDate, Ereignis0112Texte.t("div.jeAktie", dividendAmountText(it.amount, umr))) }

    // EPS with expectation. If the two are in different units (factor above three with more than one unit
    // difference), only the result is shown, with the note that the expectation is not comparable.
    fun epsComparisonText(ist: Double, erwartet: Double, waehrung: String, umr: SeitenWaehrung): String =
        if (Gewinnueberraschung.isComparable(ist, erwartet)) S.epsInsteadOf(priceFor(umr, ist, waehrung), priceFor(umr, erwartet, waehrung))
        else Ereignis0112Texte.t("eps.nichtVergleichbar", priceFor(umr, ist, waehrung))

    // Instead of a percentage that says nothing (expectation near zero, change of sign): the difference in the currency with
    // sign. null if the percentage says something or nothing can be compared.
    fun surpriseText(ist: Double, erwartet: Double, waehrung: String, umr: SeitenWaehrung): String? {
        if (!Gewinnueberraschung.isComparable(ist, erwartet) || Gewinnueberraschung.deviationFromEstimate(ist, erwartet) == null) return null
        if (Gewinnueberraschung.isPercentMeaningful(ist, erwartet)) return null
        return signOf(ist - erwartet) + priceFor(umr, abs(ist - erwartet), waehrung)
    }

    // Difference between result and expectation in a currency already in display form (number in page currency).
    fun surpriseTextFrom(ist: Double, erwartet: Double, zahl: (Double) -> String): String? {
        if (!Gewinnueberraschung.isComparable(ist, erwartet) || Gewinnueberraschung.deviationFromEstimate(ist, erwartet) == null) return null
        if (Gewinnueberraschung.isPercentMeaningful(ist, erwartet)) return null
        return signOf(ist - erwartet) + zahl(abs(ist - erwartet))
    }

    private fun signOf(d: Double): String = if (d < 0) "−" else "+"
}
