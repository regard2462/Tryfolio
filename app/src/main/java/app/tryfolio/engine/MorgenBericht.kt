package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

// Morning report and week preview (0.88), built like the evening report (AbendBericht): pure calculation from existing data,
// as a notification, off by default. The morning report comes on weekdays in the morning and names the futures and the day's events,
// the week preview on Mondays the events of the week. Both report at most once per day or week and nothing without content.
object MorgenBericht {
    // Morning report: from 8 a.m. local time until 12 noon, only Monday to Friday. Week preview: Mondays from 8 a.m. until 6 p.m.
    val MORGEN_AB: LocalTime = LocalTime.of(8, 0)
    val MORGEN_BIS: LocalTime = LocalTime.of(12, 0)
    val WOCHE_BIS: LocalTime = LocalTime.of(18, 0)

    private fun nextUkWorkday(t: LocalDate) = t.dayOfWeek != DayOfWeek.SATURDAY && t.dayOfWeek != DayOfWeek.SUNDAY

    // Remembered days from "morgen=Tag;woche=Montag"
    class Zuletzt(val morgen: Long, val woche: Long) {
        fun text(): String = "morgen=$morgen;woche=$woche"
    }

    fun zuletzt(text: String): Zuletzt {
        val m = text.split(';').mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toLongOrNull() ?: return@mapNotNull null) } }.toMap()
        return Zuletzt(m["morgen"] ?: Long.MIN_VALUE, m["woche"] ?: Long.MIN_VALUE)
    }

    // Whether the day's morning report is due now: weekday, within the time window, not yet reported today.
    fun isMorningReportDue(jetzt: ZonedDateTime, z: Zuletzt): Boolean {
        val tag = jetzt.toLocalDate()
        val zeit = jetzt.toLocalTime()
        return nextUkWorkday(tag) && !zeit.isBefore(MORGEN_AB) && zeit.isBefore(MORGEN_BIS) && z.morgen != tag.toEpochDay()
    }

    // Whether the week preview is due now: Monday, within the time window, not yet reported this week.
    fun isWeeklyReportDue(jetzt: ZonedDateTime, z: Zuletzt): Boolean {
        val tag = jetzt.toLocalDate()
        val zeit = jetzt.toLocalTime()
        return tag.dayOfWeek == DayOfWeek.MONDAY && !zeit.isBefore(MORGEN_AB) && zeit.isBefore(WOCHE_BIS) && z.woche != tag.toEpochDay()
    }

    // Weekdays of the week that begins with the Monday
    fun weekdaysFrom(montag: LocalDate): List<LocalDate> = (0L..4L).map { montag.plusDays(it) }

    class Futures(val name: String, val prozent: Double)

    // Lines of the morning notification: the futures (at most three) and the day's events.
    fun morningLines(
        futures: List<Futures>, termine: List<AbendBericht.Termin>,
        pct: (Double) -> String, tr: (String, List<String>) -> String,
    ): List<String> {
        val aus = ArrayList<String>()
        if (futures.isNotEmpty()) aus += tr("morgen.futures", listOf(futures.take(3).joinToString(", ") { it.name + " " + pct(it.prozent) }))
        if (termine.isNotEmpty()) aus += tr("morgen.heute", listOf(termine.joinToString(", ") { dateOfEvent(it, tr) }))
        return aus
    }

    // Lines of the week preview: one line per day with events, weekday first.
    fun weekLines(tage: List<Pair<LocalDate, List<AbendBericht.Termin>>>, wochentag: (LocalDate) -> String, tr: (String, List<String>) -> String): List<String> =
        tage.filter { it.second.isNotEmpty() }.map { (tag, termine) ->
            tr("woche.zeile", listOf(wochentag(tag), termine.joinToString(", ") { dateOfEvent(it, tr) }))
        }

    private fun dateOfEvent(t: AbendBericht.Termin, tr: (String, List<String>) -> String): String = when (t) {
        is AbendBericht.Termin.Makro -> tr(
            when (t.art) {
                TradeCalendar.MakroArt.FED -> "morgen.fed"
                TradeCalendar.MakroArt.EZB -> "morgen.ezb"
                TradeCalendar.MakroArt.CPI -> "morgen.cpi"
                TradeCalendar.MakroArt.BOE -> "morgen.boe"
                TradeCalendar.MakroArt.BOJ -> "morgen.boj"
                TradeCalendar.MakroArt.SNB -> "morgen.snb"
            },
            emptyList(),
        )
        is AbendBericht.Termin.Zahlen -> tr("morgen.zahlen", listOf(t.name))
    }
}
