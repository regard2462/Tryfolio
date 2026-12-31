package app.tryfolio.engine

import app.tryfolio.data.Series
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

// [0.83] Daily chart (1T): a stored or freshly fetched day must not stand as the latest state if a newer
// trading day may already have begun (Monday morning with Friday's data from last night).
object ChartTag {
    // Trading hours of the German venues start before New York's window: a little lead so the new day does not count too late
    private const val VORLAUF_MS = 2 * 3_600_000L
    private const val RUND_UM_DIE_UHR_MS = 23 * 3_600_000L

    // May a new trading day already have begun after the day of this series? Without a trading window of the series the day of the last
    // candle applies. At the weekend no new day begins for securities with trading breaks (Friday stays the state), round-the-clock
    // securities (crypto) start anew every day. Holidays are unknown: there the day counts as possible, the fetch then brings the same prices.
    fun isNewDayPossible(serie: Series, jetzt: Long, zone: ZoneId): Boolean {
        val kerzen = serie.candles
        if (kerzen.isEmpty()) return false
        val hatFenster = serie.dayStart > 0L && serie.dayEnd > serie.dayStart
        val start = if (hatFenster) serie.dayStart else kerzen.first().t
        val ende = if (hatFenster) serie.dayEnd else kerzen.last().t
        if (jetzt <= ende) return false
        val rundUmDieUhr = hatFenster && ende - start >= RUND_UM_DIE_UHR_MS
        var tag = Instant.ofEpochMilli(start).atZone(zone).toLocalDate().plusDays(1)
        if (!rundUmDieUhr) while (tag.dayOfWeek == DayOfWeek.SATURDAY || tag.dayOfWeek == DayOfWeek.SUNDAY) tag = tag.plusDays(1)
        val naechsterStart = Instant.ofEpochMilli(start).atZone(zone).toLocalTime().atDate(tag).atZone(zone).toInstant().toEpochMilli()
        return jetzt >= naechsterStart - VORLAUF_MS
    }

    // Is the series' trading window currently running (pre-market to after-hours)? Then the chart keeps reloading.
    fun isWindowRunning(serie: Series, jetzt: Long): Boolean =
        serie.dayStart > 0L && serie.dayEnd > serie.dayStart && jetzt in serie.dayStart..serie.dayEnd
}
