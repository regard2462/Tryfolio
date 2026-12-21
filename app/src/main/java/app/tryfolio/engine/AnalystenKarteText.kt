package app.tryfolio.engine

// Calculation and line breaking of the analyst card. The distance calculates price target and price in the same currency (the trading currency
// of the listing), in percent of the price; the display converts the target separately into the currency of the page.
object AnalystenKarteText {
    private const val NBSP = " "
    private val ZAHL_EINHEIT = Regex("(?<=\\d) (?=[^\\d\\s]{1,3}(?:\\s|$))")

    fun abstandProzent(kursziel: Double, kurs: Double): Double = (kursziel / kurs - 1.0) * 100.0

    // Number and short unit („34,7 %“, „394,33 $“, „12 kr“) with a non-breaking space: never a single character on the next line.
    fun zusammenhalten(text: String): String = text.replace(ZAHL_EINHEIT, NBSP)
}
