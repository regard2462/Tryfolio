package app.tryfolio.engine

// How the analyst card names a recommendation: with few assessments the number comes first and no „klare“
// recommendation that rests on a single vote.
object AnalystenAnzeige {

    // From this many assessments the recommendation applies with its level (clear buy recommendation).
    const val MIN_KLARE = 3

    enum class Form { OHNE_ZAHL, WENIGE, KLAR }

    fun displayForm(anzahl: Int): Form = when {
        anzahl <= 0 -> Form.OHNE_ZAHL
        anzahl < MIN_KLARE -> Form.WENIGE
        else -> Form.KLAR
    }

    // Direction of the Yahoo key: 1 buy, 0 hold, -1 sell; null for an unknown key.
    fun directionOf(schluessel: String): Int? = when (schluessel.lowercase()) {
        "strong_buy", "buy" -> 1
        "hold" -> 0
        "sell", "strong_sell" -> -1
        else -> null
    }
}
