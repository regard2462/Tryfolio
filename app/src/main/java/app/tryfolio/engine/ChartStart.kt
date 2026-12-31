package app.tryfolio.engine

import app.tryfolio.data.Series
import java.time.Instant
import java.time.ZoneId

// Start of the daily chart (1T): what is drawn on opening and how a new series replaces the one shown.
// Rule: a series is shown immediately only if it belongs to the same venue and the same day as the expected response.
// Otherwise the placeholder stays until the response arrives. After that the chart changes only if something really differs.
object ChartStart {

    // Identifier of the venues the daily chart's response is built from: home venue and German secondary listing.
    // The same identifier is on the stored series (Series.platz) and on the expected response.
    fun placeFor(heimat: String, zweit: String?): String = heimat + "|" + (zweit ?: "")

    // May the stored series be drawn immediately? Outside the daily chart always. In the daily chart the identifier of the
    // venues must match the expected response (without an identifier, e.g. from an old state, never) and the day must be the
    // current one: freshly stored, or no new trading day possible yet (ChartTag).
    fun isDisplayable(serie: Series, frisch: Boolean, erwarteterPlatz: String, tageschart: Boolean, jetzt: Long, zone: ZoneId): Boolean {
        if (!tageschart) return true
        if (serie.platz.isEmpty() || serie.platz != erwarteterPlatz) return false
        return frisch || !ChartTag.isNewDayPossible(serie, jetzt, zone)
    }

    // May the preliminary series of the home venue (without secondary listing) be drawn? Only into an empty chart and only while the
    // home venue is in regular trading: then it leads the final series, the secondary listing only adds the time before and after.
    // Outside the session (pre-market, after the close) the German listing often leads with a different level and density,
    // the preliminary series would be replaced on arrival.
    fun showsPreview(gezeigt: Series, heimatHandeltRegulaer: Boolean): Boolean = gezeigt.candles.isEmpty() && heimatHandeltRegulaer

    // Whether the home venue is in regular trading, derived from the price: session open and the price is not from another listing.
    fun isHomeTrading(marktStatus: String, andererPlatz: String): Boolean =
        marktStatus.equals("REGULAR", ignoreCase = true) && andererPlatz.isBlank()

    enum class Wechsel {
        // Same series: change nothing
        KEINER,
        // Empty chart, continuation of the shown series or different range: replace immediately
        SOFORT,
        // The shown series is replaced by a different one (different history, different axis): cross-fade
        SANFT,
    }

    // How does neu replace the shown series alt? Continuation means: all candles of alt except the last (which is still growing) stand
    // unchanged at the start of neu, with the same time axis.
    fun changeOver(alt: Series, neu: Series): Wechsel {
        if (alt.candles.isEmpty() || neu.candles.isEmpty()) return if (alt == neu) Wechsel.KEINER else Wechsel.SOFORT
        if (alt.candles == neu.candles && alt.dayStart == neu.dayStart && alt.dayEnd == neu.dayEnd) return Wechsel.KEINER
        val gleicheAchse = alt.dayStart == neu.dayStart && alt.dayEnd == neu.dayEnd
        val a = alt.candles
        val n = neu.candles
        val fortsetzung = gleicheAchse && n.size >= a.size - 1 && (0 until a.size - 1).all { a[it] == n[it] }
        return if (fortsetzung) Wechsel.SOFORT else Wechsel.SANFT
    }

    // Page header (price, percent, time stamp) while only a remembered price is there and the fresh one is still coming.
    enum class KopfZeige {
        // Price with percent and time stamp (remembered price from today, or fresh price)
        ALLES,
        // Price and time stamp without daily percent: the remembered price is from another day, the fetch has failed or ended
        OHNE_PROZENT,
        // Nothing until the fetch answers: the remembered price is from another day and the fresh price arrives shortly
        NICHTS,
    }

    // standZeit: exchange time of the remembered price (otherwise time of the fetch). Daily percent and reference price belong to the day
    // of this price, so never mix them with today's price.
    fun headerOf(standZeit: Long, jetzt: Long, zone: ZoneId, laedt: Boolean): KopfZeige {
        fun dayOf(t: Long) = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        if (standZeit > 0 && dayOf(standZeit) == dayOf(jetzt)) return KopfZeige.ALLES
        return if (laedt) KopfZeige.NICHTS else KopfZeige.OHNE_PROZENT
    }
}
