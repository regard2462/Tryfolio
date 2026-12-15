package app.tryfolio.engine

// Reihenfolge der einmaligen Fragen nach der Einrichtung (0.87): erst Yahoo Finance, danach die Logoquelle, nie beide zugleich.
// Auch wer die Kurzanleitung ueberspringt, bekommt die Yahoo-Frage: nur eine Antwort (Einschalten oder Spaeter) merkt sie als
// gesehen, ein Tippen daneben oder die Zurueck-Taste nicht. Rein rechnerisch, ohne Oberflaeche.
object QuellenFragen {
    enum class Frage { KEINE, YAHOO, LOGOS }

    fun naechste(eingerichtet: Boolean, yahooFrageGesehen: Boolean, logosFrageGesehen: Boolean, logosErlaubt: Boolean): Frage = when {
        !eingerichtet -> Frage.KEINE
        !yahooFrageGesehen -> Frage.YAHOO
        !logosFrageGesehen && !logosErlaubt -> Frage.LOGOS
        else -> Frage.KEINE
    }
}
