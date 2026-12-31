package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.roundToInt

// Pure logic of the watchlist sheet: the pager's page and the watchlist belong together, the „+“ at the end of the tabs
// is not a page. All indices count from 0.
object WatchBlatt {

    // Active list within the bounds of the existing lists.
    fun activeOnes(gemerkt: Int, listen: Int): Int = gemerkt.coerceIn(0, (listen - 1).coerceAtLeast(0))

    // Pager page for a tab; the „+“ (index == listen) and everything above it is not a page.
    fun pageForTab(reiter: Int, listen: Int): Int? = reiter.takeIf { it in 0 until listen }

    // Page on which a swipe gesture ends: from half a page or with enough speed (pixels per second, positive =
    // towards the next page) it snaps onto the neighbouring page, never beyond the ends.
    fun targetPage(seite: Int, anteil: Float, tempo: Float, listen: Int, schnell: Float = 600f): Int {
        val letzte = (listen - 1).coerceAtLeast(0)
        val pos = seite + anteil
        val ziel = when {
            abs(tempo) >= schnell && anteil != 0f -> if (tempo > 0f) seite + (if (anteil > 0f) 1 else 0) else seite + (if (anteil > 0f) 0 else -1)
            abs(tempo) >= schnell -> seite + (if (tempo > 0f) 1 else -1)
            else -> pos.roundToInt()
        }
        return ziel.coerceIn(0, letzte)
    }
}
