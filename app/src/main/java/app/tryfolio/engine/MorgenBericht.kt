package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

// Morgenbericht und Wochenvorschau (0.88), gebaut wie der Abendbericht (AbendBericht): reine Rechnung aus vorhandenen Daten,
// als Mitteilung, ab Werk aus. Der Morgenbericht kommt werktags am Morgen und nennt die Futures und die Termine des Tages,
// die Wochenvorschau montags die Termine der Woche. Beide melden je Tag oder Woche hoechstens einmal und nichts ohne Inhalt.
object MorgenBericht {
    // Morgenbericht: ab 8 Uhr Ortszeit bis 12 Uhr, nur Montag bis Freitag. Wochenvorschau: montags ab 8 Uhr bis 18 Uhr.
    val MORGEN_AB: LocalTime = LocalTime.of(8, 0)
    val MORGEN_BIS: LocalTime = LocalTime.of(12, 0)
    val WOCHE_BIS: LocalTime = LocalTime.of(18, 0)

    private fun werktag(t: LocalDate) = t.dayOfWeek != DayOfWeek.SATURDAY && t.dayOfWeek != DayOfWeek.SUNDAY

    // Gemerkte Tage aus "morgen=Tag;woche=Montag"
    class Zuletzt(val morgen: Long, val woche: Long) {
        fun text(): String = "morgen=$morgen;woche=$woche"
    }

    fun zuletzt(text: String): Zuletzt {
        val m = text.split(';').mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toLongOrNull() ?: return@mapNotNull null) } }.toMap()
        return Zuletzt(m["morgen"] ?: Long.MIN_VALUE, m["woche"] ?: Long.MIN_VALUE)
    }

    // Ob der Morgenbericht des Tages jetzt faellig ist: Werktag, im Zeitfenster, heute noch nicht gemeldet.
    fun morgenFaellig(jetzt: ZonedDateTime, z: Zuletzt): Boolean {
        val tag = jetzt.toLocalDate()
        val zeit = jetzt.toLocalTime()
        return werktag(tag) && !zeit.isBefore(MORGEN_AB) && zeit.isBefore(MORGEN_BIS) && z.morgen != tag.toEpochDay()
    }

    // Ob die Wochenvorschau jetzt faellig ist: Montag, im Zeitfenster, diese Woche noch nicht gemeldet.
    fun wocheFaellig(jetzt: ZonedDateTime, z: Zuletzt): Boolean {
        val tag = jetzt.toLocalDate()
        val zeit = jetzt.toLocalTime()
        return tag.dayOfWeek == DayOfWeek.MONDAY && !zeit.isBefore(MORGEN_AB) && zeit.isBefore(WOCHE_BIS) && z.woche != tag.toEpochDay()
    }

    // Werktage der Woche, die mit dem Montag beginnt
    fun wochentage(montag: LocalDate): List<LocalDate> = (0L..4L).map { montag.plusDays(it) }

    class Futures(val name: String, val prozent: Double)

    // Zeilen der Mitteilung am Morgen: die Futures (hoechstens drei) und die Termine des Tages.
    fun zeilenMorgen(
        futures: List<Futures>, termine: List<AbendBericht.Termin>,
        pct: (Double) -> String, tr: (String, List<String>) -> String,
    ): List<String> {
        val aus = ArrayList<String>()
        if (futures.isNotEmpty()) aus += tr("morgen.futures", listOf(futures.take(3).joinToString(", ") { it.name + " " + pct(it.prozent) }))
        if (termine.isNotEmpty()) aus += tr("morgen.heute", listOf(termine.joinToString(", ") { termin(it, tr) }))
        return aus
    }

    // Zeilen der Wochenvorschau: je Tag mit Terminen eine Zeile, Wochentag voran.
    fun zeilenWoche(tage: List<Pair<LocalDate, List<AbendBericht.Termin>>>, wochentag: (LocalDate) -> String, tr: (String, List<String>) -> String): List<String> =
        tage.filter { it.second.isNotEmpty() }.map { (tag, termine) ->
            tr("woche.zeile", listOf(wochentag(tag), termine.joinToString(", ") { termin(it, tr) }))
        }

    private fun termin(t: AbendBericht.Termin, tr: (String, List<String>) -> String): String = when (t) {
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
