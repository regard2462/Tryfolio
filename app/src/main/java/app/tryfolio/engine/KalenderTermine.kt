package app.tryfolio.engine

import app.tryfolio.market.NasdaqKalender
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

// Fixed dates of the trading calendar as fallback and basis: interest rate decisions of the Fed and the ECB, US inflation (CPI)
// and the peculiarities of exchange days (closed, shortened). They are in the calendar even without network; dates from the
// Nasdaq economic calendar are added and deliver forecast and value.
// [0.90] Plus the interest rate decisions of the Bank of England, the Bank of Japan and the Swiss National Bank.
// Sources (retrieved 30.11.2026):
// Fed: federalreserve.gov/monetarypolicy/fomccalendars.htm, decision on the second day of every meeting.
// ECB: ecb.europa.eu/press/calendars/mgcgc, decision with press conference on the second day of the meeting. The page only lists
//   upcoming meetings; for 2026 before 29.10. documented days are missing, there the economic calendar delivers the dates.
// BoE: bankofengland.co.uk/monetary-policy/upcoming-mpc-dates (each a Thursday, announcement 12:00 British time).
// BoJ: boj.or.jp/en/mopo/mpmsche_minu/index.htm (meeting on two days, decision on the second; the bank does not state the time in advance).
// SNB: snb.ch/en/the-snb/mandates-goals/monetary-policy/decisions (2026) and snb.ch/en/services-events/digital-services/event-schedule
//   (2027), statement 09:30, press conference 10:00 Swiss time. All three retrieved on 15.12.2026.
// CPI: bls.gov/schedule/2026/home.htm and bls.gov/schedule/news_release/cpi.htm.
// NYSE: nyse.com/trade/hours-calendars. Xetra: cashmarket.deutsche-boerse.com, Trading calendar (trading days 2026, 2027);
//   there an early market close is listed for 30.12.2026.
object KalenderTermine {

    private fun d(j: Int, m: Int, t: Int) = LocalDate.of(j, m, t)

    val FED: List<LocalDate> = listOf(
        d(2026, 1, 28), d(2026, 3, 18), d(2026, 4, 29), d(2026, 6, 17), d(2026, 7, 29), d(2026, 9, 16), d(2026, 10, 28), d(2026, 12, 9),
        d(2027, 1, 27), d(2027, 3, 17), d(2027, 4, 28), d(2027, 6, 9), d(2027, 7, 28), d(2027, 9, 15), d(2027, 10, 27), d(2027, 11, 17),
    )

    val EZB: List<LocalDate> = listOf(
        d(2026, 10, 29), d(2026, 12, 17),
        d(2027, 2, 4), d(2027, 3, 18), d(2027, 4, 29), d(2027, 6, 10), d(2027, 7, 22), d(2027, 9, 9), d(2027, 10, 28), d(2027, 12, 16),
    )

    // Announcement 12:00 British time
    val BOE: List<LocalDate> = listOf(
        d(2026, 2, 5), d(2026, 3, 19), d(2026, 4, 30), d(2026, 6, 18), d(2026, 7, 30), d(2026, 9, 17), d(2026, 11, 5), d(2026, 12, 17),
        d(2027, 2, 4), d(2027, 3, 18), d(2027, 4, 29), d(2027, 6, 17), d(2027, 7, 29), d(2027, 9, 16), d(2027, 11, 4), d(2027, 12, 16),
    )

    // Decision day (second meeting day) by the Tokyo calendar, without a fixed time
    val BOJ: List<LocalDate> = listOf(
        d(2026, 1, 23), d(2026, 3, 19), d(2026, 4, 28), d(2026, 6, 16), d(2026, 7, 31), d(2026, 9, 18), d(2026, 10, 30), d(2026, 12, 18),
        d(2027, 1, 22), d(2027, 3, 18), d(2027, 4, 28), d(2027, 6, 11), d(2027, 7, 22), d(2027, 9, 22), d(2027, 10, 29), d(2027, 12, 17),
    )

    // Statement 09:30 Swiss time
    val SNB: List<LocalDate> = listOf(
        d(2026, 3, 19), d(2026, 6, 18), d(2026, 9, 24), d(2026, 12, 10),
        d(2027, 3, 18), d(2027, 6, 24), d(2027, 9, 23), d(2027, 12, 16),
    )

    val CPI: List<LocalDate> = listOf(
        d(2026, 1, 13), d(2026, 2, 13), d(2026, 3, 11), d(2026, 4, 10), d(2026, 5, 12), d(2026, 6, 10), d(2026, 7, 14),
        d(2026, 8, 12), d(2026, 9, 11), d(2026, 10, 14), d(2026, 11, 10), d(2026, 12, 10),
        d(2027, 1, 13), d(2027, 2, 11), d(2027, 3, 10), d(2027, 4, 13), d(2027, 5, 12), d(2027, 6, 10), d(2027, 7, 14),
        d(2027, 8, 11), d(2027, 9, 14), d(2027, 10, 14), d(2027, 11, 10), d(2027, 12, 10),
    )

    // Last month up to which the fixed dates reach; the calendar can be paged up to then (at most twelve months).
    val ENDE: YearMonth = YearMonth.of(2027, 12)

    // Shortened trading days that do not follow from a rule: Xetra on 30.12.2026 (early close, time open).
    private val KURZ_DE: Set<LocalDate> = setOf(d(2026, 12, 30))

    // Times in minutes since midnight in New York (as Wirtschaftstermin.minute)
    private const val FED_MINUTE = 14 * 60
    private const val CPI_MINUTE = 8 * 60 + 30

    // Local time of another zone in minutes since midnight in New York on the same day. Daylight saving times start and end on
    // different days in Europe and the USA; with fixed minutes the display was off by one hour in March and from the end of October to the beginning of November.
    internal fun newYorkMinute(tag: LocalDate, zone: String, stunde: Int, minute: Int): Int {
        val ny = LocalDateTime.of(tag, LocalTime.of(stunde, minute)).atZone(ZoneId.of(zone)).withZoneSameInstant(ZoneId.of("America/New_York"))
        return ny.hour * 60 + ny.minute
    }

    private fun dateOfEvent(tag: LocalDate, art: TradeCalendar.MakroArt): TradeCalendar.Makro {
        val (minute, land, name) = when (art) {
            TradeCalendar.MakroArt.FED -> Triple<Int?, String, String>(FED_MINUTE, "United States", "Fed Interest Rate Decision")
            TradeCalendar.MakroArt.EZB -> Triple<Int?, String, String>(newYorkMinute(tag, "Europe/Berlin", 14, 15), "Euro Zone", "ECB Interest Rate Decision")
            TradeCalendar.MakroArt.BOE -> Triple<Int?, String, String>(newYorkMinute(tag, "Europe/London", 12, 0), "United Kingdom", "BoE Interest Rate Decision")
            TradeCalendar.MakroArt.BOJ -> Triple<Int?, String, String>(null, "Japan", "BoJ Interest Rate Decision")
            TradeCalendar.MakroArt.SNB -> Triple<Int?, String, String>(newYorkMinute(tag, "Europe/Zurich", 9, 30), "Switzerland", "SNB Interest Rate Decision")
            TradeCalendar.MakroArt.CPI -> Triple<Int?, String, String>(CPI_MINUTE, "United States", "CPI")
        }
        return TradeCalendar.Makro(tag, art, NasdaqKalender.Wirtschaftstermin(tag.toEpochDay(), minute, land, name, null, null, null))
    }

    // All fixed dates, sorted by day and type.
    val MAKRO: List<TradeCalendar.Makro> = (
        FED.map { dateOfEvent(it, TradeCalendar.MakroArt.FED) } + EZB.map { dateOfEvent(it, TradeCalendar.MakroArt.EZB) } +
            BOE.map { dateOfEvent(it, TradeCalendar.MakroArt.BOE) } + BOJ.map { dateOfEvent(it, TradeCalendar.MakroArt.BOJ) } +
            SNB.map { dateOfEvent(it, TradeCalendar.MakroArt.SNB) } + CPI.map { dateOfEvent(it, TradeCalendar.MakroArt.CPI) }
        ).sortedWith(compareBy({ it.datum }, { it.art }))

    // Dates from the economic calendar plus fixed dates where the economic calendar has nothing of this type on this day.
    fun withFixedEvents(netz: List<TradeCalendar.Makro>): List<TradeCalendar.Makro> {
        val belegt = netz.mapTo(HashSet()) { it.datum to it.art }
        return netz + MAKRO.filter { (it.datum to it.art) !in belegt }
    }

    // Exchanges that count in the calendar: USA and Germany always, plus the countries of the held securities, as far as the code
    // knows their exchange calendar. Order: USA, Germany, then the others by code.
    fun relevantExchanges(gehalten: Set<String>): List<String> =
        (setOf("US", "DE") + gehalten.filter { it in MIT_KALENDER }).sortedWith(compareBy({ if (it == "US") 0 else if (it == "DE") 1 else 2 }, { it }))

    private val MIT_KALENDER = setOf("US", "DE", "GB", "JP", "FR", "NL", "BE", "PT")

    // Shortened trading day; rules for the USA (Boersenzeiten.verkuerzt), Xetra from the announcement.
    fun isShortenedDay(land: String, datum: LocalDate): Boolean {
        if (datum.dayOfWeek == DayOfWeek.SATURDAY || datum.dayOfWeek == DayOfWeek.SUNDAY) return false
        return Boersenzeiten.isShortenedDay(land, datum) || (land == "DE" && datum in KURZ_DE)
    }

    // Weekday exchanges that are closed on this day
    fun closedExchanges(datum: LocalDate, gehalten: Set<String>): List<String> {
        if (datum.dayOfWeek == DayOfWeek.SATURDAY || datum.dayOfWeek == DayOfWeek.SUNDAY) return emptyList()
        return relevantExchanges(gehalten).filter { Boersenzeiten.isHoliday(it, datum) }
    }

    // Exchanges with shortened trading on this day
    fun shortForm(datum: LocalDate, gehalten: Set<String>): List<String> = relevantExchanges(gehalten).filter { isShortenedDay(it, datum) }

    // Day with a closed or shortened exchange among the relevant ones
    fun isNotable(datum: LocalDate, gehalten: Set<String>): Boolean = closedExchanges(datum, gehalten).isNotEmpty() || shortForm(datum, gehalten).isNotEmpty()

    // Reason for the closure (holiday name) for USA and Germany; otherwise null
    fun jumpTrigger(land: String, datum: LocalDate, deutsch: Boolean): String? {
        val j = datum.year
        val o = Boersenzeiten.easterSunday(j)
        fun md(m: Int, t: Int) = datum.monthValue == m && datum.dayOfMonth == t
        return when (land) {
            "US" -> when {
                datum.monthValue == 1 && datum.dayOfWeek == DayOfWeek.MONDAY && datum.dayOfMonth in 15..21 -> if (deutsch) "Martin Luther King Day" else "Martin Luther King Jr. Day"
                datum.monthValue == 2 && datum.dayOfWeek == DayOfWeek.MONDAY && datum.dayOfMonth in 15..21 -> if (deutsch) "Presidents Day" else "Washington's Birthday"
                datum == o.minusDays(2) -> if (deutsch) "Karfreitag" else "Good Friday"
                datum.monthValue == 5 && datum.dayOfWeek == DayOfWeek.MONDAY && datum.dayOfMonth > 24 -> "Memorial Day"
                datum.monthValue == 6 && datum.dayOfMonth in 18..20 -> "Juneteenth"
                datum.monthValue == 7 && datum.dayOfMonth in 3..5 -> if (deutsch) "Unabhängigkeitstag" else "Independence Day"
                datum.monthValue == 9 && datum.dayOfWeek == DayOfWeek.MONDAY && datum.dayOfMonth <= 7 -> "Labor Day"
                datum.monthValue == 11 && datum.dayOfWeek == DayOfWeek.THURSDAY && datum.dayOfMonth in 22..28 -> "Thanksgiving"
                datum.monthValue == 12 && datum.dayOfMonth in 24..26 -> if (deutsch) "Weihnachten" else "Christmas"
                datum.monthValue == 1 || (datum.monthValue == 12 && datum.dayOfMonth == 31) -> if (deutsch) "Neujahr" else "New Year's Day"
                else -> null
            }
            "DE" -> when {
                md(1, 1) -> if (deutsch) "Neujahr" else "New Year's Day"
                datum == o.minusDays(2) -> if (deutsch) "Karfreitag" else "Good Friday"
                datum == o.plusDays(1) -> if (deutsch) "Ostermontag" else "Easter Monday"
                md(5, 1) -> if (deutsch) "Tag der Arbeit" else "Labour Day"
                md(12, 24) -> if (deutsch) "Heiligabend" else "Christmas Eve"
                md(12, 25) || md(12, 26) -> if (deutsch) "Weihnachten" else "Christmas"
                md(12, 31) -> if (deutsch) "Silvester" else "New Year's Eve"
                else -> null
            }
            else -> null
        }
    }
}
