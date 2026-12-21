package app.tryfolio.engine

// [0.78] Rules for the layout of sheets: scale of share bars, distribution of fields over two columns,
// labeling of tiles and the shared year of a legend.
object Blattaufbau {
    // Length of a bar whose number is a share in percent: scale 0 to 100 %, independent of the largest
    // entry in the list (63.9 % fills just under two thirds).
    fun balkenAnteil(prozent: Double): Float = if (prozent.isFinite()) (prozent / 100.0).coerceIn(0.0, 1.0).toFloat() else 0f

    // Fields row by row over two columns: narrow fields in pairs, a wide field (long value) alone in its row.
    // A wide field waits until the open narrow field has its neighbor, so that no half row stays empty. Only
    // with an odd number of narrow fields does the last one stand alone. Returns the field numbers per row.
    fun feldZeilen(breit: List<Boolean>): List<List<Int>> {
        val aus = ArrayList<List<Int>>()
        var offen: Int? = null
        val wartend = ArrayList<Int>()
        for (i in breit.indices) {
            if (breit[i]) {
                if (offen == null) aus += listOf(i) else wartend += i
            } else if (offen == null) {
                offen = i
            } else {
                aus += listOf(offen, i)
                offen = null
                for (w in wartend) aus += listOf(w)
                wartend.clear()
            }
        }
        for (w in wartend) aus += listOf(w)
        offen?.let { aus += listOf(it) }
        return aus
    }

    // Label of a tile: the first of the names (full name, then symbol) that fits entirely into the tile;
    // -1 if none fits. Nothing is clipped.
    fun kachelName(breiten: List<Int>, platz: Int): Int = breiten.indexOfFirst { it in 1..platz }

    // Year that is the same for all rows and therefore appears once instead of in every row; null if no row shows a year
    // or the years differ (then the year stays on the row).
    fun gemeinsamesJahr(jahre: List<Int?>): Int? {
        val mit = jahre.filterNotNull()
        if (mit.isEmpty() || mit.size != jahre.size) return null
        return mit.first().takeIf { j -> mit.all { it == j } }
    }
}
