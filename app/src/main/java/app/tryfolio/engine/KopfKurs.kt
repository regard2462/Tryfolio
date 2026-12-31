package app.tryfolio.engine

import app.tryfolio.data.Quote
import kotlin.math.abs

// Price in the header of the expanded chart: the same as on the security page. The last daily candle is the close of the
// home exchange and may differ from the most recent price (after-hours, pre-market, more recent German secondary listing).
object KopfKurs {

    class Wahl(val preis: Double, val zeit: Long)

    // The price if it is usable and not older than the last candle and does not stand out as a bad price (more than 25 %
    // away from the close); else null, then the candle applies.
    fun chooseValue(quote: Quote?, letzteKerzeZeit: Long, letzterSchluss: Double): Wahl? {
        val q = quote ?: return null
        val preis = q.price
        if (!preis.isFinite() || preis <= 0) return null
        val zeit = if (q.marketTime > 0) q.marketTime else q.updatedAt
        if (zeit < letzteKerzeZeit) return null
        if (letzterSchluss > 0 && abs(preis / letzterSchluss - 1) > 0.25) return null
        return Wahl(preis, zeit)
    }
}
