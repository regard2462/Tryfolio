package app.tryfolio.engine

// Laufende Kursmitteilung (0.88, nur Android): bis zu drei Werte, die in der Mitteilungsleiste stehen. Diese Datei
// enthaelt die plattformfreie Seite: Auswahl der Werte und die Zeilen. Die Mitteilung selbst baut KursLeiste (Android).
object KursLeiste {
    const val MAX = 3

    // Auswahl als Text im Speicher: Kuerzel getrennt durch Komma
    fun lesen(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX)

    fun schreiben(symbole: List<String>): String = symbole.distinct().take(MAX).joinToString(",")

    // Ein Tipp schaltet den Wert um; ist die Auswahl voll, ersetzt der neue Wert den aeltesten
    fun umschalten(symbole: List<String>, symbol: String): List<String> = when {
        symbol in symbole -> symbole - symbol
        symbole.size >= MAX -> symbole.drop(symbole.size - MAX + 1) + symbol
        else -> symbole + symbol
    }

    // abzeichen: Sitzung des Kurses (Vorboerse, Nachboerse, Overnight mit Aenderung), leer in der regulaeren Sitzung
    class Zeile(val name: String, val kurs: String, val aenderung: String, val steigt: Boolean, val abzeichen: String = "")

    // Zeile je Wert: "Name Kurs Aenderung" und das Abzeichen; Werte ohne Kurs entfallen
    fun text(z: Zeile): String = z.name + " " + z.kurs + " " + z.aenderung + if (z.abzeichen.isEmpty()) "" else "  " + z.abzeichen

    fun zeilen(werte: List<Zeile>): List<String> = werte.map { text(it) }

    // Kurztext der eingeklappten Mitteilung: alle Zeilen hintereinander, getrennt durch einen senkrechten Strich
    fun kurz(werte: List<Zeile>): String = werte.joinToString(" | ") { text(it) }
}
