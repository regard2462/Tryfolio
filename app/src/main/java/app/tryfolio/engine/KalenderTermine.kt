package app.tryfolio.engine

import app.tryfolio.market.NasdaqKalender
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

// Feste Termine des Handelskalenders als Rueckfall und Grundlage: Zinsentscheide der Fed und der EZB, US-Inflation (CPI)
// und die Besonderheiten der Boersentage (geschlossen, verkuerzt). Sie stehen auch ohne Netz im Kalender; Termine aus dem
// Wirtschaftskalender der Nasdaq kommen dazu und liefern Prognose und Wert.
// [0.90] Dazu die Zinsentscheide der Bank of England, der Bank of Japan und der Schweizerischen Nationalbank.
// Quellen (abgerufen 30.11.2026):
// Fed: federalreserve.gov/monetarypolicy/fomccalendars.htm, Entscheid am zweiten Tag jeder Sitzung.
// EZB: ecb.europa.eu/press/calendars/mgcgc, Entscheid mit Pressekonferenz am zweiten Tag der Sitzung. Die Seite listet nur
//   kommende Sitzungen; fuer 2026 vor dem 29.10. fehlen belegte Tage, dort liefert der Wirtschaftskalender die Termine.
// BoE: bankofengland.co.uk/monetary-policy/upcoming-mpc-dates (je ein Donnerstag, Bekanntgabe 12:00 Uhr britischer Zeit).
// BoJ: boj.or.jp/en/mopo/mpmsche_minu/index.htm (Sitzung an zwei Tagen, Entscheid am zweiten; die Uhrzeit nennt die Bank nicht vorab).
// SNB: snb.ch/en/the-snb/mandates-goals/monetary-policy/decisions (2026) und snb.ch/en/services-events/digital-services/event-schedule
//   (2027), Mitteilung 09:30 Uhr, Pressekonferenz 10:00 Uhr Schweizer Zeit. Alle drei abgerufen am 15.12.2026.
// CPI: bls.gov/schedule/2026/home.htm und bls.gov/schedule/news_release/cpi.htm.
// NYSE: nyse.com/trade/hours-calendars. Xetra: cashmarket.deutsche-boerse.com, Trading calendar (Handelstage 2026, 2027);
//   dort steht fuer den 30.12.2026 ein vorzeitiger Handelsschluss.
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

    // Bekanntgabe 12:00 Uhr britischer Zeit
    val BOE: List<LocalDate> = listOf(
        d(2026, 2, 5), d(2026, 3, 19), d(2026, 4, 30), d(2026, 6, 18), d(2026, 7, 30), d(2026, 9, 17), d(2026, 11, 5), d(2026, 12, 17),
        d(2027, 2, 4), d(2027, 3, 18), d(2027, 4, 29), d(2027, 6, 17), d(2027, 7, 29), d(2027, 9, 16), d(2027, 11, 4), d(2027, 12, 16),
    )

    // Entscheidstag (zweiter Sitzungstag) nach Tokioter Kalender, ohne feste Uhrzeit
    val BOJ: List<LocalDate> = listOf(
        d(2026, 1, 23), d(2026, 3, 19), d(2026, 4, 28), d(2026, 6, 16), d(2026, 7, 31), d(2026, 9, 18), d(2026, 10, 30), d(2026, 12, 18),
        d(2027, 1, 22), d(2027, 3, 18), d(2027, 4, 28), d(2027, 6, 11), d(2027, 7, 22), d(2027, 9, 22), d(2027, 10, 29), d(2027, 12, 17),
    )

    // Mitteilung 09:30 Uhr Schweizer Zeit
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

    // Letzter Monat, fuer den die festen Termine reichen; der Kalender laesst sich bis dahin (hoechstens zwoelf Monate) blaettern.
    val ENDE: YearMonth = YearMonth.of(2027, 12)

    // Verkuerzte Handelstage, die nicht aus einer Regel folgen: Xetra am 30.12.2026 (vorzeitiger Schluss, Uhrzeit offen).
    private val KURZ_DE: Set<LocalDate> = setOf(d(2026, 12, 30))

    // Zeiten in Minuten seit Mitternacht in New York (wie Wirtschaftstermin.minute)
    private const val FED_MINUTE = 14 * 60
    private const val CPI_MINUTE = 8 * 60 + 30

    // Ortszeit einer anderen Zone in Minuten seit Mitternacht in New York am selben Tag. Die Sommerzeiten beginnen und enden in Europa und
    // den USA an verschiedenen Tagen; mit festen Minuten wich die Anzeige im Maerz und von Ende Oktober bis Anfang November um eine Stunde ab.
    internal fun minuteNy(tag: LocalDate, zone: String, stunde: Int, minute: Int): Int {
        val ny = LocalDateTime.of(tag, LocalTime.of(stunde, minute)).atZone(ZoneId.of(zone)).withZoneSameInstant(ZoneId.of("America/New_York"))
        return ny.hour * 60 + ny.minute
    }

    private fun termin(tag: LocalDate, art: TradeCalendar.MakroArt): TradeCalendar.Makro {
        val (minute, land, name) = when (art) {
            TradeCalendar.MakroArt.FED -> Triple<Int?, String, String>(FED_MINUTE, "United States", "Fed Interest Rate Decision")
            TradeCalendar.MakroArt.EZB -> Triple<Int?, String, String>(minuteNy(tag, "Europe/Berlin", 14, 15), "Euro Zone", "ECB Interest Rate Decision")
            TradeCalendar.MakroArt.BOE -> Triple<Int?, String, String>(minuteNy(tag, "Europe/London", 12, 0), "United Kingdom", "BoE Interest Rate Decision")
            TradeCalendar.MakroArt.BOJ -> Triple<Int?, String, String>(null, "Japan", "BoJ Interest Rate Decision")
            TradeCalendar.MakroArt.SNB -> Triple<Int?, String, String>(minuteNy(tag, "Europe/Zurich", 9, 30), "Switzerland", "SNB Interest Rate Decision")
            TradeCalendar.MakroArt.CPI -> Triple<Int?, String, String>(CPI_MINUTE, "United States", "CPI")
        }
        return TradeCalendar.Makro(tag, art, NasdaqKalender.Wirtschaftstermin(tag.toEpochDay(), minute, land, name, null, null, null))
    }

    // Alle festen Termine, nach Tag und Art sortiert.
    val MAKRO: List<TradeCalendar.Makro> = (
        FED.map { termin(it, TradeCalendar.MakroArt.FED) } + EZB.map { termin(it, TradeCalendar.MakroArt.EZB) } +
            BOE.map { termin(it, TradeCalendar.MakroArt.BOE) } + BOJ.map { termin(it, TradeCalendar.MakroArt.BOJ) } +
            SNB.map { termin(it, TradeCalendar.MakroArt.SNB) } + CPI.map { termin(it, TradeCalendar.MakroArt.CPI) }
        ).sortedWith(compareBy({ it.datum }, { it.art }))

    // Termine aus dem Wirtschaftskalender plus feste Termine, wo der Wirtschaftskalender an diesem Tag zu dieser Art nichts hat.
    fun mitFesten(netz: List<TradeCalendar.Makro>): List<TradeCalendar.Makro> {
        val belegt = netz.mapTo(HashSet()) { it.datum to it.art }
        return netz + MAKRO.filter { (it.datum to it.art) !in belegt }
    }

    // Boersen, die im Kalender zaehlen: USA und Deutschland immer, dazu die Laender der gehaltenen Werte, soweit der Code
    // deren Boersenkalender kennt. Reihenfolge: USA, Deutschland, dann die uebrigen nach Kuerzel.
    fun boersen(gehalten: Set<String>): List<String> =
        (setOf("US", "DE") + gehalten.filter { it in MIT_KALENDER }).sortedWith(compareBy({ if (it == "US") 0 else if (it == "DE") 1 else 2 }, { it }))

    private val MIT_KALENDER = setOf("US", "DE", "GB", "JP", "FR", "NL", "BE", "PT")

    // Verkuerzter Handelstag; Regeln fuer die USA (Boersenzeiten.verkuerzt), Xetra aus der Bekanntmachung.
    fun verkuerzt(land: String, datum: LocalDate): Boolean {
        if (datum.dayOfWeek == DayOfWeek.SATURDAY || datum.dayOfWeek == DayOfWeek.SUNDAY) return false
        return Boersenzeiten.verkuerzt(land, datum) || (land == "DE" && datum in KURZ_DE)
    }

    // Boersen unter der Woche, die an diesem Tag geschlossen sind
    fun geschlossen(datum: LocalDate, gehalten: Set<String>): List<String> {
        if (datum.dayOfWeek == DayOfWeek.SATURDAY || datum.dayOfWeek == DayOfWeek.SUNDAY) return emptyList()
        return boersen(gehalten).filter { Boersenzeiten.feiertag(it, datum) }
    }

    // Boersen mit verkuerztem Handel an diesem Tag
    fun kurz(datum: LocalDate, gehalten: Set<String>): List<String> = boersen(gehalten).filter { verkuerzt(it, datum) }

    // Tag mit geschlossener oder verkuerzter Boerse unter den relevanten
    fun auffaellig(datum: LocalDate, gehalten: Set<String>): Boolean = geschlossen(datum, gehalten).isNotEmpty() || kurz(datum, gehalten).isNotEmpty()

    // Anlass der Schliessung (Feiertagsname) fuer USA und Deutschland; sonst null
    fun anlass(land: String, datum: LocalDate, deutsch: Boolean): String? {
        val j = datum.year
        val o = Boersenzeiten.ostern(j)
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
