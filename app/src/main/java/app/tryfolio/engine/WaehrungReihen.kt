package app.tryfolio.engine

import app.tryfolio.engine.LangeReihen.Monatsreihe
import app.tryfolio.engine.LangeReihen.Reihe

// Exchange rates of the long series: value of one US dollar in another currency, monthly from 1971 (monthly average of
// H.10 of the Federal Reserve). The file carries the rates as the source states them (yen, francs, Canadian dollars and
// D-mark per US dollar, dollars per pound and per euro); here they are read uniformly as foreign currency per US dollar.
// The euro begins in 1999, before that the D-mark applies at the fixed conversion rate.
object WaehrungReihen {

    // Fixed conversion of the D-mark into euros (1 euro = 1.95583 marks)
    const val MARK_JE_EURO = 1.95583

    enum class Waehrung(val kuerzel: String) { EUR("EUR"), GBP("GBP"), JPY("JPY"), CHF("CHF"), CAD("CAD") }

    class Punkt(val monat: Int, val wert: Double)

    // first and last value of the series, highest and lowest level
    class Spanne(val erster: Punkt, val letzter: Punkt, val hoch: Punkt, val tief: Punkt) {
        // Change of the dollar since the first value in percent
        val aenderung: Double get() = (letzter.wert / erster.wert - 1.0) * 100.0
    }

    // First month from which the D-mark is replaced by the euro
    private val EURO_AB = LangeReihen.monthOf(1999, 1)

    private fun inverseSeries(r: Monatsreihe): Monatsreihe = Monatsreihe(r.ab, r.werte.map { v -> v?.takeIf { it > 0.0 }?.let { 1.0 / it } })

    // Value of one US dollar in the currency per month; null if the file does not have the series.
    fun dollarInCurrency(d: LangeReihen.Datei, w: Waehrung): Monatsreihe? = when (w) {
        Waehrung.EUR -> {
            val mark = d.reihen[Reihe.KURS_DEM]
            val euro = d.reihen[Reihe.KURS_EUR]?.let { inverseSeries(it) }
            when {
                mark == null && euro == null -> null
                euro == null -> Monatsreihe(mark!!.ab, mark.werte.map { v -> v?.takeIf { it > 0.0 }?.let { it / MARK_JE_EURO } })
                mark == null -> euro
                else -> {
                    val ab = minOf(mark.ab, euro.ab)
                    val bis = maxOf(mark.bis, euro.bis)
                    Monatsreihe(
                        ab,
                        (ab..bis).map { m ->
                            if (m >= maxOf(EURO_AB, euro.ab)) euro.valueFor(m)
                            else mark.valueFor(m)?.takeIf { it > 0.0 }?.let { it / MARK_JE_EURO }
                        },
                    )
                }
            }
        }
        Waehrung.GBP -> d.reihen[Reihe.KURS_GBP]?.let { inverseSeries(it) }
        Waehrung.JPY -> d.reihen[Reihe.KURS_JPY]
        Waehrung.CHF -> d.reihen[Reihe.KURS_CHF]
        Waehrung.CAD -> d.reihen[Reihe.KURS_CAD]
    }

    // Currencies that the file holds with values
    fun availableCurrencies(d: LangeReihen.Datei): List<Waehrung> =
        Waehrung.entries.filter { w -> dollarInCurrency(d, w)?.werte?.any { it != null } == true }

    fun spreadOf(r: Monatsreihe): Spanne? {
        val punkte = r.werte.mapIndexedNotNull { i, v -> v?.let { Punkt(r.ab + i, it) } }
        if (punkte.size < 2) return null
        return Spanne(punkte.first(), punkte.last(), punkte.maxBy { it.wert }, punkte.minBy { it.wert })
    }

    // Year and month (1 to 12) of a month number
    fun yearFor(monat: Int): Int = LangeReihen.yearFor(monat)
    fun monthOfYear(monat: Int): Int = monat - LangeReihen.yearFor(monat) * 12 + 1
}
