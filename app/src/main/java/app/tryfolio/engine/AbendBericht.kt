package app.tryfolio.engine

import app.tryfolio.market.Quartalszahlen
import java.time.DayOfWeek
import java.time.LocalDate

// Abendbericht (0.88): Ergaenzung der Mitteilung zum Tagesrueckblick (Einstellung "Rueckblick melden", ab Werk aus) um den
// groessten Gewinner und Verlierer im Depot und die wichtigsten Termine des naechsten Handelstags. Reine Rechnung aus den
// Werten des Rueckblicks, den festen Terminen (KalenderTermine) und dem Kalender der Quartalszahlen.
object AbendBericht {
    const val MAX_TERMINE = 3

    class Paar(val gewinner: Tagesrueckblick.Bewegung?, val verlierer: Tagesrueckblick.Bewegung?)

    // Groesster Gewinner (Prozent des Tages ueber null) und groesster Verlierer (unter null) unter den Bewegungen im Depot
    fun gewinnerVerlierer(bewegungen: List<Tagesrueckblick.Bewegung>): Paar = Paar(
        bewegungen.filter { it.prozent > 0.0 }.maxByOrNull { it.prozent },
        bewegungen.filter { it.prozent < 0.0 }.minByOrNull { it.prozent },
    )

    // Naechster Handelstag nach dem Tag: Montag bis Donnerstag der folgende Tag, Freitag bis Sonntag der Montag
    fun naechsterTag(tag: LocalDate): LocalDate = when (tag.dayOfWeek) {
        DayOfWeek.FRIDAY -> tag.plusDays(3)
        DayOfWeek.SATURDAY -> tag.plusDays(2)
        else -> tag.plusDays(1)
    }

    sealed class Termin {
        class Makro(val art: TradeCalendar.MakroArt) : Termin()
        class Zahlen(val symbol: String, val name: String) : Termin()
    }

    // Wichtigste Termine des Tages: zuerst Zinsentscheide und Inflation, dann Quartalszahlen von Werten im Depot, dann der
    // Merkliste (Reihenfolge der Eingabe), hoechstens MAX_TERMINE
    fun termine(tag: LocalDate, makro: List<TradeCalendar.Makro>, zahlen: List<Quartalszahlen.Termin>, depot: Set<String>, merkliste: Set<String>): List<Termin> {
        val fest = makro.filter { it.datum == tag }.map { it.art }.distinct().sortedBy { it.ordinal }.map { Termin.Makro(it) }
        val tagNr = tag.toEpochDay()
        val heute = zahlen.filter { it.tag == tagNr }
        val imDepot = heute.filter { it.symbol in depot }
        val liste = heute.filter { it.symbol in merkliste && it.symbol !in depot }
        val z = (imDepot + liste).distinctBy { it.symbol }.map { Termin.Zahlen(it.symbol, it.name) }
        return (fest + z).take(MAX_TERMINE)
    }

    // Zeilen der Mitteilung unter dem Fazit: Gewinner, Verlierer und die Termine des naechsten Handelstags. tr uebersetzt
    // einen Schluessel (Funktionen0812Texte) mit Werten; naechsterIstMorgen: der Tag ist der folgende Kalendertag.
    fun zeilen(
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
