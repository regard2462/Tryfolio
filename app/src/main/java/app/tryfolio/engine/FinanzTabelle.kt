package app.tryfolio.engine

// pure helper functions for quarter labels and table layout in the Finanzen sheet (0.68)
object FinanzTabelle {

    private val datumMuster = Regex("""(\d{4})-(\d{2})-(\d{2})""")
    private val quartalMuster = Regex("""^([1-4])Q(\d{4})$""")

    // turns a label into a short period, e.g. "2026-09-30" -> "Q3 2026"
    fun periodLabel(label: String): String {
        val text = label.trim()
        val datum = datumMuster.find(text)
        if (datum != null) {
            val jahr = datum.groupValues[1]
            val monat = datum.groupValues[2].toInt()
            if (monat in 1..12) return "Q${(monat - 1) / 3 + 1} $jahr"
            return text
        }
        val quartal = quartalMuster.find(text)
        if (quartal != null) return "Q${quartal.groupValues[1]} ${quartal.groupValues[2]}"
        return text
    }

    // checks whether all columns fit with spacing into the available width
    fun columnsFit(breiten: List<Int>, abstand: Int, verfuegbar: Int): Boolean {
        if (breiten.isEmpty()) return true
        return breiten.sum() + abstand * (breiten.size - 1) <= verfuegbar
    }

    // determines how many grid cells fit side by side (at least 1)
    fun gridColumnCount(zellBreite: Int, abstand: Int, verfuegbar: Int, max: Int = 2): Int {
        var beste = 1
        for (k in 1..max) {
            if (k * zellBreite + (k - 1) * abstand <= verfuegbar) beste = k
        }
        return beste
    }
}
