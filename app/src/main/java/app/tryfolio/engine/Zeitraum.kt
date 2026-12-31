package app.tryfolio.engine

import app.tryfolio.data.Range

// Freely chosen period in the chart. vonTag and bisTag are days since 1.1.1970 (UTC), as the
// date picker delivers them.
object Zeitraum {
    const val TAG = 86_400_000L

    // Start and end in milliseconds; the end is the close of the last day, at most now.
    fun boundsOf(vonTag: Long, bisTag: Long, jetzt: Long): Pair<Long, Long> {
        val von = minOf(vonTag, bisTag) * TAG
        val bis = minOf((maxOf(vonTag, bisTag) + 1) * TAG, jetzt)
        return von to maxOf(bis, von + 1)
    }

    // Yahoo delivers 15 and 30 minutes only for the last 60 days, hours for two years.
    // The aim is a few hundred points per fetch.
    fun intervalOf(von: Long, bis: Long, jetzt: Long): String {
        val spanne = bis - von
        val alter = jetzt - von
        return when {
            spanne <= 8 * TAG && alter <= 58 * TAG -> "15m"
            spanne <= 40 * TAG && alter <= 58 * TAG -> "30m"
            spanne <= 100 * TAG && alter <= 720 * TAG -> "1h"
            spanne <= 3 * 366 * TAG -> "1d"
            else -> "1wk"
        }
    }

    fun intraday(intervall: String): Boolean = intervall.endsWith("m") || intervall.endsWith("h")

    // Smallest fixed period whose candles reach back to von (for the portfolio curve).
    fun coarseRange(von: Long, jetzt: Long): Range {
        val alter = jetzt - von
        return when {
            alter <= 6 * TAG -> Range.W1
            alter <= 29 * TAG -> Range.M1
            alter <= 88 * TAG -> Range.M3
            alter <= 180 * TAG -> Range.M6
            alter <= 362 * TAG -> Range.Y1
            else -> Range.MAX
        }
    }
}
