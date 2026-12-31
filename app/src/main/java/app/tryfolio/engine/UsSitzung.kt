package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// Session of the US exchanges by New York time (with daylight saving): pre-market from 4:00, regular 9:30 to 16:00 (on shortened
// days until 13:00), after-hours until 20:00 (shortened until 17:00), then the night (overnight) until 4:00, if there is trading on the next
// day. Source: 4:00 and 9:30 from the counter-analysis, 16:00 and 20:00 are the usual times of the venues; trading
// 23 hours on five days is not included. Boersenzeiten knows holidays and shortened days.
object UsSitzung {
    enum class Art { VORBOERSE, REGULAER, NACHBOERSE, OVERNIGHT, GESCHLOSSEN }

    // eroeffnung: next start of the regular session (null if it is already running), schluss: end of the current regular session
    class Lage(val art: Art, val eroeffnung: Instant?, val schluss: Instant?)

    val ZONE: ZoneId = ZoneId.of("America/New_York")
    private val VORBOERSE_BEGINN = LocalTime.of(4, 0)
    private val ERST = LocalTime.of(9, 30)
    private val SCHLUSS = LocalTime.of(16, 0)
    private val SCHLUSS_KURZ = LocalTime.of(13, 0)
    private val NACH_ENDE = LocalTime.of(20, 0)
    private val NACH_ENDE_KURZ = LocalTime.of(17, 0)

    private fun tradingDay(d: LocalDate) =
        d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && !Boersenzeiten.isUsHoliday(d)

    private fun closingTimeFor(d: LocalDate) = if (Boersenzeiten.isUsHalfDay(d)) SCHLUSS_KURZ else SCHLUSS
    private fun afterHoursEndFor(d: LocalDate) = if (Boersenzeiten.isUsHalfDay(d)) NACH_ENDE_KURZ else NACH_ENDE

    private fun am(d: LocalDate, t: LocalTime): Instant = ZonedDateTime.of(d, t, ZONE).toInstant()

    fun situationOf(jetzt: Instant): Lage {
        val z = jetzt.atZone(ZONE)
        val d = z.toLocalDate()
        val t = z.toLocalTime()
        val art = when {
            t < VORBOERSE_BEGINN -> if (tradingDay(d)) Art.OVERNIGHT else Art.GESCHLOSSEN
            !tradingDay(d) -> if (t >= NACH_ENDE && tradingDay(d.plusDays(1))) Art.OVERNIGHT else Art.GESCHLOSSEN
            t < ERST -> Art.VORBOERSE
            t < closingTimeFor(d) -> Art.REGULAER
            t < afterHoursEndFor(d) -> Art.NACHBOERSE
            t >= NACH_ENDE && tradingDay(d.plusDays(1)) -> Art.OVERNIGHT
            else -> Art.GESCHLOSSEN
        }
        val laufend = art == Art.REGULAER
        val schluss = if (laufend) am(d, closingTimeFor(d)) else null
        return Lage(art, if (laufend) null else nextOpening(jetzt), schluss)
    }

    // Next start of the regular session after jetzt
    fun nextOpening(jetzt: Instant): Instant {
        var d = jetzt.atZone(ZONE).toLocalDate()
        repeat(14) {
            if (tradingDay(d)) am(d, ERST).let { if (it.isAfter(jetzt)) return it }
            d = d.plusDays(1)
        }
        return am(d, ERST)
    }

    // Whether the ongoing price notification is visible now. Without a selection always. start: only show from the start of trading of the day (not
    // at all on days without trading), stopp: hide after the end of trading of the day. erweitert: pre-market and after-hours count as trading.
    fun isShown(jetzt: Instant, start: Boolean, stopp: Boolean, erweitert: Boolean): Boolean {
        if (!start && !stopp) return true
        val z = jetzt.atZone(ZONE)
        val d = z.toLocalDate()
        val t = z.toLocalTime()
        val handel = tradingDay(d)
        val von = if (erweitert) VORBOERSE_BEGINN else ERST
        val bis = if (erweitert) afterHoursEndFor(d) else closingTimeFor(d)
        return when {
            start && stopp -> handel && t >= von && t < bis
            start -> handel && t >= von
            else -> !(handel && t >= bis)
        }
    }

    // Duration in minutes, rounded up to full minutes
    fun minutesBetween(von: Instant, bis: Instant): Long {
        val s = Duration.between(von, bis).seconds
        return if (s <= 0) 0 else (s + 59) / 60
    }

    // Short form of the duration: "35 min", "2 h 10 min", "1 d 3 h" (from 24 hours without minutes)
    fun durationText(minuten: Long): String {
        val m = minuten.coerceAtLeast(0)
        return when {
            m < 60 -> "$m min"
            m < 24 * 60 -> if (m % 60 == 0L) "${m / 60} h" else "${m / 60} h ${m % 60} min"
            else -> if ((m / 60) % 24 == 0L) "${m / 1440} d" else "${m / 1440} d ${(m / 60) % 24} h"
        }
    }
}
