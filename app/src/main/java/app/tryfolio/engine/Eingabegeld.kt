package app.tryfolio.engine

// Eingaben und Anzeige in der gewaehlten Anzeigewaehrung. Die App fuehrt ihr Geld intern in Euro; was jemand in den
// Eingabefeldern tippt (Betrag, Limit, Stopp, Sparrate), steht in der Anzeigewaehrung und wird hier in Euro
// zurueckgerechnet. jeEuro sind die Einheiten der Anzeigewaehrung je Euro (1 bei Euro, 0 oder unbrauchbar = ohne Kurs).
object Eingabegeld {

    private fun gueltig(jeEuro: Double) = jeEuro.isFinite() && jeEuro > 0.0

    // Getippter Betrag in der Anzeigewaehrung, als Euro.
    fun inEuro(eingabe: Double, jeEuro: Double): Double = if (gueltig(jeEuro)) eingabe / jeEuro else eingabe

    // Euro-Betrag in der Anzeigewaehrung.
    fun inAnzeige(euro: Double, jeEuro: Double): Double = if (gueltig(jeEuro)) euro * jeEuro else euro

    // Betrag als Eingabetext mit Komma: ganze Zahl ohne Nachkommastellen, sonst zwei Stellen ohne Endnullen.
    // abrunden: auf ganze Cent nach unten (Auszahlung des ganzen Guthabens darf es nicht uebersteigen).
    fun alsText(v: Double, abrunden: Boolean = false): String {
        if (!v.isFinite() || v <= 0.0) return ""
        val cent = if (abrunden) Math.floor(v * 100.0 + 1e-6).toLong() else Math.round(v * 100.0)
        if (cent <= 0L) return ""
        val ganz = cent / 100
        val rest = (cent % 100).toInt()
        return if (rest == 0) ganz.toString() else ganz.toString() + "," + (if (rest < 10) "0$rest" else "$rest").trimEnd('0')
    }
}
