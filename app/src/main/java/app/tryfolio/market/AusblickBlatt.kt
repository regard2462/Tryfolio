package app.tryfolio.market

// Auswahl der Prognosesaetze fuer das Quartalszahlen-Blatt: hoechstens vier stehen im Abschnitt, der Rest bleibt dem Blatt.
object AusblickBlatt {
    const val MAX_SAETZE = 4

    fun sichtbar(saetze: List<String>, max: Int = MAX_SAETZE): List<String> =
        saetze.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(max)
}
