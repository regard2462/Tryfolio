package app.tryfolio.engine

// Order of the one-time questions after setup (0.87): first Yahoo Finance, then the logo source, never both at once.
// Whoever skips the quick guide also gets the Yahoo question: only an answer (switch on or later) marks it as
// seen, a tap outside or the back button does not. Purely computational, without UI.
object QuellenFragen {
    enum class Frage { KEINE, YAHOO, LOGOS }

    fun nextAfter(eingerichtet: Boolean, yahooFrageGesehen: Boolean, logosFrageGesehen: Boolean, logosErlaubt: Boolean): Frage = when {
        !eingerichtet -> Frage.KEINE
        !yahooFrageGesehen -> Frage.YAHOO
        !logosFrageGesehen && !logosErlaubt -> Frage.LOGOS
        else -> Frage.KEINE
    }
}
