package app.tryfolio.engine

// Dreibuchstabige Monatskuerzel fuer das Datumsfeld (Ereignisse): in jeder Sprache gleich lang, damit das Feld immer passt.
object DatumKuerzel {

    private val DE = listOf("JAN", "FEB", "MÄR", "APR", "MAI", "JUN", "JUL", "AUG", "SEP", "OKT", "NOV", "DEZ")
    private val EN = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

    // Alle zwoelf Kuerzel in der Reihenfolge der Monate.
    fun alle(deutsch: Boolean): List<String> = if (deutsch) DE else EN

    // monat 1 bis 12.
    fun monat(monat: Int, deutsch: Boolean): String = alle(deutsch)[(monat - 1).coerceIn(0, 11)]
}
