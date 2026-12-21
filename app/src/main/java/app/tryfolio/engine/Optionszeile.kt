package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.roundToLong

// Structure of the option rows in the tools and on the security page: name of a security, decimal places of the
// premium, warning threshold of the bid-ask spread and the split of label-value pairs into columns.
object Optionszeile {

    // From this spread between bid and ask (share of the mid) a contract counts as hard to trade.
    const val SPANNE_WARNUNG = 0.20

    fun isSpreadHigh(spanne: Double?): Boolean = spanne != null && spanne > SPANNE_WARNUNG

    // Two decimal places if the price is not quoted more finely; otherwise as many as it carries, at most four.
    fun premiumDecimals(v: Double): Int {
        var faktor = 100.0
        for (n in 2..3) {
            val x = abs(v) * faktor
            if (abs(x - x.roundToLong()) < 1e-6) return n
            faktor *= 10
        }
        return 4
    }

    // Name for the header: catalog, otherwise the name of the position, otherwise the one from the price. The ticker only
    // appears if no name is known.
    fun name(symbol: String, katalog: String?, position: String?, kurs: String?): String =
        listOf(katalog, position, kurs).firstOrNull { !it.isNullOrBlank() && it != symbol } ?: symbol

    // Pairs per row: all side by side, otherwise half, otherwise two, otherwise one (label left, value right).
    // breiten: space needed per pair (the wider of label and value), gesamt: width of the row, abstand:
    // gap between two columns. The columns are equally wide; it fits if the widest pair fits into one.
    fun columnsOf(breiten: List<Int>, gesamt: Int, abstand: Int): Int {
        val n = breiten.size
        if (n <= 1) return 1
        val groesste = breiten.max()
        return listOf(n, (n + 1) / 2, 2).distinct().firstOrNull { k -> k > 1 && (gesamt - (k - 1) * abstand) / k >= groesste } ?: 1
    }

    // Table with fixed columns: fits if all columns at their largest width including gaps stand side by side.
    fun doesTableFit(spalten: List<Int>, gesamt: Int, abstand: Int): Boolean =
        spalten.isNotEmpty() && spalten.sum() + (spalten.size - 1) * abstand <= gesamt
}
