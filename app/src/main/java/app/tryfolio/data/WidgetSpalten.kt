package app.tryfolio.data

// Columns of the widget rows (name, price, change) and separators between pieces of information. Pure calculation without Android.
// Names are never cut off: they wrap, and where the width is not enough for a whole word, the price column
// is dropped first. Values never wrap and are never shrunk: if a piece of information does not fit, the widget shows the shorter
// notation or the pieces of information one below the other.
object WidgetSpalten {
    // Space at the margin of the widget (14 dp each) and minimum width of the change column, as in the layouts
    const val RAND = 28f
    const val PROZENT_MIN = 64f
    private const val ABSTAND = 8f

    // Space of the sparkline in the row: 44 dp width and 6 dp spacing, as in the layout
    const val KURVE = 50f
    private const val SCHRIFT = 13f
    private const val TRENNER = "  "
    private val FEST: Char = 160.toChar()

    // Non-breaking space: a value like „16.607,77 €“ never wraps at it.
    fun asFixed(text: String): String = text.replace(' ', FEST)

    // Parts with a separator, but only between parts with content: never a loose dot at the start, end or doubled.
    fun joinWithSeparator(vararg teile: String, trenner: String = TRENNER): String =
        teile.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(trenner)

    // Width of a value in dp at sp font size, enlarged by the device's font size (skala).
    private fun textWidthBold(t: String, sp: Float, skala: Float, fett: Boolean = false): Float =
        if (t.isEmpty()) 0f else WidgetKarten.textWidth(t, sp, fett) * skala

    private fun longestWordWidth(t: String, skala: Float): Float =
        t.split(' ', FEST).maxOfOrNull { WidgetKarten.textWidth(it, SCHRIFT) * skala } ?: 0f

    // Does the list show the price column? Yes, as long as next to price and change the longest word of every name still fits
    // completely into the row (the name may wrap to two lines). One decision for all rows, so that the columns
    // look the same. breite zero or less: unknown, the price column stays.
    // kurve: space already occupied by the sparkline of the row (KURVE or 0).
    fun isPriceVisible(namen: List<String>, kurse: List<String>, prozente: List<String>, breite: Int, skala: Float = 1f, kurve: Float = 0f): Boolean {
        if (breite <= 0) return true
        val s = skala.coerceIn(0.8f, 2f)
        val innen = breite - RAND
        val prozent = maxOf(PROZENT_MIN, (prozente.maxOfOrNull { textWidthBold(it, SCHRIFT, s, true) } ?: 0f) + ABSTAND)
        val kurs = (kurse.maxOfOrNull { textWidthBold(it, SCHRIFT, s) } ?: 0f).let { if (it > 0f) it + ABSTAND else 0f }
        val wort = namen.maxOfOrNull { longestWordWidth(it, s) } ?: 0f
        return kurs == 0f || innen - prozent - kurs - kurve >= wort
    }

    // Does the list show the sparkline? Yes, as long as next to change (and price, if the column is there) the longest word of every
    // name fits completely into the row: names never wrap in the middle of a word. breite zero or less: unknown, the line stays.
    fun isCurveVisible(namen: List<String>, kurse: List<String>, prozente: List<String>, breite: Int, skala: Float = 1f, mitKurs: Boolean = true): Boolean {
        if (breite <= 0) return true
        val s = skala.coerceIn(0.8f, 2f)
        val innen = breite - RAND
        val prozent = maxOf(PROZENT_MIN, (prozente.maxOfOrNull { textWidthBold(it, SCHRIFT, s, true) } ?: 0f) + ABSTAND)
        val kurs = if (!mitKurs) 0f else (kurse.maxOfOrNull { textWidthBold(it, SCHRIFT, s) } ?: 0f).let { if (it > 0f) it + ABSTAND else 0f }
        val wort = namen.maxOfOrNull { longestWordWidth(it, s) } ?: 0f
        return innen - prozent - kurs - KURVE >= wort
    }

    // The large amount: the first notation that fits into the width (first with decimal places, then without), otherwise the
    // last. Always with currency sign, without a break point.
    fun chooseAmountLabel(kandidaten: List<String>, breite: Int, sp: Float, skala: Float = 1f): String {
        val liste = kandidaten.filter { it.isNotBlank() }
        if (liste.isEmpty()) return ""
        val s = skala.coerceIn(0.8f, 2f)
        val innen = breite - RAND
        val wahl = if (breite <= 0) liste.first() else liste.firstOrNull { textWidthBold(asFixed(it), sp, s, true) <= innen } ?: liste.last()
        return asFixed(wahl)
    }

    // Change below the amount: amount and percent with separator on one line if both fit; otherwise the amount on the
    // first and the percent on the second line. If one part is missing, the other stands alone and there is no separator.
    class Aenderung(val erste: String, val zweite: String)

    fun changeOf(betrag: String, prozent: String, breite: Int, skala: Float = 1f): Aenderung {
        val b = asFixed(betrag.trim())
        val p = asFixed(prozent.trim())
        if (b.isEmpty() || p.isEmpty()) return Aenderung(b.ifEmpty { p }, "")
        val s = skala.coerceIn(0.8f, 2f)
        val eine = joinWithSeparator(b, p)
        if (breite <= 0 || textWidthBold(eine, SCHRIFT, s) <= breite - RAND) return Aenderung(eine, "")
        return Aenderung(b, p)
    }
}
