package app.tryfolio.engine

import app.tryfolio.market.Quartalszahlen
import java.time.DayOfWeek
import java.time.LocalDate

// Evening report (0.88): addition to the notification of the daily review (setting "Rueckblick melden", off by default) with the
// biggest winner and loser in the portfolio and the most important dates of the next trading day. Pure calculation from the
// values of the review, the fixed dates (KalenderTermine) and the quarterly results calendar.
object AbendBericht {
    const val MAX_TERMINE = 3

    class Paar(val gewinner: Tagesrueckblick.Bewegung?, val verlierer: Tagesrueckblick.Bewegung?)

    // Biggest winner (percent of the day above zero) and biggest loser (below zero) among the movements in the portfolio
    fun winnersAndLosers(bewegungen: List<Tagesrueckblick.Bewegung>): Paar = Paar(
        bewegungen.filter { it.prozent > 0.0 }.maxByOrNull { it.prozent },
        bewegungen.filter { it.prozent < 0.0 }.minByOrNull { it.prozent },
    )

    // Next trading day after the day: Monday to Thursday the following day, Friday to Sunday the Monday
    fun nextWorkday(tag: LocalDate): LocalDate = when (tag.dayOfWeek) {
        DayOfWeek.FRIDAY -> tag.plusDays(3)
        DayOfWeek.SATURDAY -> tag.plusDays(2)
        else -> tag.plusDays(1)
    }

    sealed class Termin {
        class Makro(val art: TradeCalendar.MakroArt) : Termin()
        class Zahlen(val symbol: String, val name: String) : Termin()
    }

    // Most important dates of the day: first rate decisions and inflation, then quarterly results of securities in the portfolio, then of the
    // watchlist (order of input), at most MAX_TERMINE
    fun eventsOf(tag: LocalDate, makro: List<TradeCalendar.Makro>, zahlen: List<Quartalszahlen.Termin>, depot: Set<String>, merkliste: Set<String>): List<Termin> {
        val fest = makro.filter { it.datum == tag }.map { it.art }.distinct().sortedBy { it.ordinal }.map { Termin.Makro(it) }
        val tagNr = tag.toEpochDay()
        val heute = zahlen.filter { it.tag == tagNr }
        val imDepot = heute.filter { it.symbol in depot }
        val liste = heute.filter { it.symbol in merkliste && it.symbol !in depot }
        val z = (imDepot + liste).distinctBy { it.symbol }.map { Termin.Zahlen(it.symbol, it.name) }
        return (fest + z).take(MAX_TERMINE)
    }

    // Lines of the notification below the summary: winners, losers and the dates of the next trading day. tr translates
    // a key (Funktionen0812Texte) with values; naechsterIstMorgen: the day is the following calendar day.
    fun linesFor(
        paar: Paar, termine: List<Termin>, naechsterIstMorgen: Boolean,
        name: (Tagesrueckblick.Bewegung) -> String, pct: (Double) -> String, tr: (String, List<String>) -> String,
    ): List<String> {
        val aus = ArrayList<String>()
        paar.gewinner?.let { aus += tr("bericht.gewinner", listOf(name(it), pct(it.prozent))) }
        paar.verlierer?.let { aus += tr("bericht.verlierer", listOf(name(it), pct(it.prozent))) }
        if (termine.isNotEmpty()) {
            val liste = termine.joinToString(", ") { t ->
                when (t) {
                    is Termin.Makro -> tr(
                        when (t.art) {
                            TradeCalendar.MakroArt.FED -> "bericht.fed"
                            TradeCalendar.MakroArt.EZB -> "bericht.ezb"
                            TradeCalendar.MakroArt.CPI -> "bericht.cpi"
                            TradeCalendar.MakroArt.BOE -> "bericht.boe"
                            TradeCalendar.MakroArt.BOJ -> "bericht.boj"
                            TradeCalendar.MakroArt.SNB -> "bericht.snb"
                        },
                        emptyList(),
                    )
                    is Termin.Zahlen -> tr("bericht.zahlen", listOf(t.name))
                }
            }
            aus += tr(if (naechsterIstMorgen) "bericht.morgen" else "bericht.montag", listOf(liste))
        }
        return aus
    }
}
