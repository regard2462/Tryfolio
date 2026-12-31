package app.tryfolio.engine

// Three-letter month abbreviations for the date field (events): same length in every language, so the field always fits.
object DatumKuerzel {

    private val DE = listOf("JAN", "FEB", "MÄR", "APR", "MAI", "JUN", "JUL", "AUG", "SEP", "OKT", "NOV", "DEZ")
    private val EN = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

    // All twelve abbreviations in the order of the months.
    fun allOf(deutsch: Boolean): List<String> = if (deutsch) DE else EN

    // monat 1 to 12.
    fun monthOf(monat: Int, deutsch: Boolean): String = allOf(deutsch)[(monat - 1).coerceIn(0, 11)]
}
