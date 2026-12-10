package app.tryfolio.engine

// Rechnung und Zeilenbruch der Analystenkarte. Der Abstand rechnet Kursziel und Kurs in derselben Waehrung (der Handelswaehrung
// der Notierung), in Prozent des Kurses; die Anzeige rechnet das Ziel getrennt davon in die Waehrung der Seite um.
object AnalystenKarteText {
    private const val NBSP = " "
    private val ZAHL_EINHEIT = Regex("(?<=\\d) (?=[^\\d\\s]{1,3}(?:\\s|$))")

    fun abstandProzent(kursziel: Double, kurs: Double): Double = (kursziel / kurs - 1.0) * 100.0

    // Zahl und kurze Einheit („34,7 %“, „394,33 $“, „12 kr“) mit geschuetztem Leerzeichen: nie ein Zeichen allein in der naechsten Zeile.
    fun zusammenhalten(text: String): String = text.replace(ZAHL_EINHEIT, NBSP)
}
