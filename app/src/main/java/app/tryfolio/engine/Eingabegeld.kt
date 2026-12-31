package app.tryfolio.engine

// Inputs and display in the chosen display currency. The app keeps its money internally in euros; what someone types into the
// input fields (amount, limit, stop, savings rate) is in the display currency and is converted back to euros
// here. jeEuro is the units of the display currency per euro (1 for euro, 0 or unusable = without rate).
object Eingabegeld {

    private fun validated(jeEuro: Double) = jeEuro.isFinite() && jeEuro > 0.0

    // Typed amount in the display currency, as euros.
    fun amountInEuro(eingabe: Double, jeEuro: Double): Double = if (validated(jeEuro)) eingabe / jeEuro else eingabe

    // Euro amount in the display currency.
    fun toDisplayMoney(euro: Double, jeEuro: Double): Double = if (validated(jeEuro)) euro * jeEuro else euro

    // Amount as input text with comma: whole number without decimals, otherwise two places without trailing zeros.
    // abrunden: down to whole cents (paying out the whole balance must not exceed it).
    fun payloadToText(v: Double, abrunden: Boolean = false): String {
        if (!v.isFinite() || v <= 0.0) return ""
        val cent = if (abrunden) Math.floor(v * 100.0 + 1e-6).toLong() else Math.round(v * 100.0)
        if (cent <= 0L) return ""
        val ganz = cent / 100
        val rest = (cent % 100).toInt()
        return if (rest == 0) ganz.toString() else ganz.toString() + "," + (if (rest < 10) "0$rest" else "$rest").trimEnd('0')
    }
}
