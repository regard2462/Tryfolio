package app.tryfolio.engine

// Line of label and value (0.77): the value is on the right in the line of the label and does not wrap.
// If both do not fit in one line, the label wraps on the left and the value stays at the top right. Only a value
// that no longer leaves the label a minimum space (one fifth of the line) is placed below it.
object ZeilenLayout {
    enum class Art { NEBEN, BEZEICHNUNG_BRICHT, WERT_DARUNTER }

    const val BEZEICHNUNG_MIN = 0.2

    // laengstesWort: width of the longest indivisible word of the label. If the label wraps, it must fit next to the
    // value, otherwise it would be split mid-word; then the value is placed below the label.
    fun kindFor(bezeichnung: Int, wert: Int, breite: Int, abstand: Int, laengstesWort: Int = 0): Art = when {
        bezeichnung + abstand + wert <= breite -> Art.NEBEN
        wert + abstand + maxOf(laengstesWort, minOf(bezeichnung, (breite * BEZEICHNUNG_MIN).toInt())) <= breite -> Art.BEZEICHNUNG_BRICHT
        else -> Art.WERT_DARUNTER
    }

    // The value is on the right next to the label
    fun isValueOnRight(bezeichnung: Int, wert: Int, breite: Int, abstand: Int): Boolean = kindFor(bezeichnung, wert, breite, abstand) != Art.WERT_DARUNTER
}
