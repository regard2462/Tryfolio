package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote
import app.tryfolio.data.Series
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Day chart: the price at the top arrives every few seconds, the minute candles only with the fetch of the series. The fresh price
// continues the last candle or sets a new one, so that the last point of the line matches the price at the top.
object LivePunkt {
    // Distance to the last candle from which no price is appended any more (like the gap in the day chart).
    const val ALT_AB_MS = 20 * 60_000L

    // [0.81] offen: the price is only appended while the exchange is open (otherwise the series stays as it is). mehrtaegig: periods over several
    // trading days (5 days, one month) without the day's trading window; the price is appended there as a provisional end point and
    // is replaced at the next regular load of the series. No additional network fetch.
    fun flushSentence(serie: Series, quote: Quote?, jetzt: Long, offen: Boolean = true, mehrtaegig: Boolean = false): List<Candle> {
        val kerzen = serie.candles
        val letzte = kerzen.lastOrNull() ?: return kerzen
        if (!offen) return kerzen
        val q = quote ?: return kerzen
        val preis = q.price.takeIf { it.isFinite() && it > 0 } ?: return kerzen
        val t = min(q.marketTime.takeIf { it > 0 } ?: q.updatedAt, jetzt)
        if (t <= letzte.t) return kerzen
        // Only within the day's trading window; without a window at most one hour after the last candle
        val fenster = !mehrtaegig && serie.dayStart > 0 && serie.dayEnd > serie.dayStart
        if (fenster && (t < serie.dayStart || t > serie.dayEnd)) return kerzen
        if (!fenster && t - letzte.t > 3_600_000L) return kerzen
        // If the last candle lies far back, the series is a remembered state from before (the fetch is still running): an
        // appended price would draw a flat line with a jump across prices that existed but are not loaded yet (0.77).
        if (t - letzte.t > ALT_AB_MS) return kerzen
        // Omit bad prices
        if (letzte.close > 0 && abs(preis / letzte.close - 1) > 0.2) return kerzen
        val schritt = if (kerzen.size >= 2) letzte.t - kerzen[kerzen.size - 2].t else 0L
        return if (schritt > 0 && t - letzte.t < schritt) {
            kerzen.dropLast(1) + letzte.copy(high = max(letzte.high, preis), low = min(letzte.low, preis), close = preis)
        } else kerzen + Candle(t, preis, preis, preis, preis)
    }
}
