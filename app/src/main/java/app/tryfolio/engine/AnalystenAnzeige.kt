package app.tryfolio.engine

// Wie die Analystenkarte eine Empfehlung nennt: Bei wenigen Einschaetzungen steht die Zahl vorn und keine „klare“
// Empfehlung, die auf einer einzigen Stimme beruht.
object AnalystenAnzeige {

    // Ab so vielen Einschaetzungen gilt die Empfehlung mit ihrer Stufe (klare Kaufempfehlung).
    const val MIN_KLARE = 3

    enum class Form { OHNE_ZAHL, WENIGE, KLAR }

    fun form(anzahl: Int): Form = when {
        anzahl <= 0 -> Form.OHNE_ZAHL
        anzahl < MIN_KLARE -> Form.WENIGE
        else -> Form.KLAR
    }

    // Richtung des Yahoo-Schluessels: 1 kaufen, 0 halten, -1 verkaufen; null bei unbekanntem Schluessel.
    fun richtung(schluessel: String): Int? = when (schluessel.lowercase()) {
        "strong_buy", "buy" -> 1
        "hold" -> 0
        "sell", "strong_sell" -> -1
        else -> null
    }
}
