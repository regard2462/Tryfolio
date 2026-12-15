package app.tryfolio.engine

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// Sitzung der US-Boersen nach Uhrzeit in New York (mit Sommerzeit): Vorboerse ab 4:00, regulaer 9:30 bis 16:00 (an verkuerzten
// Tagen bis 13:00), Nachboerse bis 20:00 (verkuerzt bis 17:00), danach die Nacht (Overnight) bis 4:00, wenn am naechsten Tag
// gehandelt wird. Beleg: 4:00 und 9:30 aus der Gegenanalyse, 16:00 und 20:00 sind die ueblichen Zeiten der Plaetze; Handel an
// 23 Stunden an fuenf Tagen ist nicht eingerechnet. Feiertage und verkuerzte Tage kennt Boersenzeiten.
object UsSitzung {
    enum class Art { VORBOERSE, REGULAER, NACHBOERSE, OVERNIGHT, GESCHLOSSEN }

    // eroeffnung: naechster Beginn der regulaeren Sitzung (null, wenn sie schon laeuft), schluss: Ende der laufenden regulaeren Sitzung
    class Lage(val art: Art, val eroeffnung: Instant?, val schluss: Instant?)

    val ZONE: ZoneId = ZoneId.of("America/New_York")
    private val VORBOERSE_BEGINN = LocalTime.of(4, 0)
    private val ERST = LocalTime.of(9, 30)
    private val SCHLUSS = LocalTime.of(16, 0)
    private val SCHLUSS_KURZ = LocalTime.of(13, 0)
    private val NACH_ENDE = LocalTime.of(20, 0)
    private val NACH_ENDE_KURZ = LocalTime.of(17, 0)

    private fun handelstag(d: LocalDate) =
        d.dayOfWeek != DayOfWeek.SATURDAY && d.dayOfWeek != DayOfWeek.SUNDAY && !Boersenzeiten.feiertagUs(d)

    private fun schlussVon(d: LocalDate) = if (Boersenzeiten.verkuerztUs(d)) SCHLUSS_KURZ else SCHLUSS
    private fun nachEndeVon(d: LocalDate) = if (Boersenzeiten.verkuerztUs(d)) NACH_ENDE_KURZ else NACH_ENDE

    private fun am(d: LocalDate, t: LocalTime): Instant = ZonedDateTime.of(d, t, ZONE).toInstant()

    fun lage(jetzt: Instant): Lage {
        val z = jetzt.atZone(ZONE)
        val d = z.toLocalDate()
        val t = z.toLocalTime()
        val art = when {
            t < VORBOERSE_BEGINN -> if (handelstag(d)) Art.OVERNIGHT else Art.GESCHLOSSEN
            !handelstag(d) -> if (t >= NACH_ENDE && handelstag(d.plusDays(1))) Art.OVERNIGHT else Art.GESCHLOSSEN
            t < ERST -> Art.VORBOERSE
            t < schlussVon(d) -> Art.REGULAER
            t < nachEndeVon(d) -> Art.NACHBOERSE
            t >= NACH_ENDE && handelstag(d.plusDays(1)) -> Art.OVERNIGHT
            else -> Art.GESCHLOSSEN
        }
        val laufend = art == Art.REGULAER
        val schluss = if (laufend) am(d, schlussVon(d)) else null
        return Lage(art, if (laufend) null else naechsteEroeffnung(jetzt), schluss)
    }

    // Naechster Beginn der regulaeren Sitzung nach jetzt
    fun naechsteEroeffnung(jetzt: Instant): Instant {
        var d = jetzt.atZone(ZONE).toLocalDate()
        repeat(14) {
            if (handelstag(d)) am(d, ERST).let { if (it.isAfter(jetzt)) return it }
            d = d.plusDays(1)
        }
        return am(d, ERST)
    }

    // Ob die laufende Kursmitteilung jetzt zu sehen ist. Ohne Auswahl immer. start: erst ab Handelsbeginn des Tages einblenden (an
    // Tagen ohne Handel gar nicht), stopp: nach Handelsende des Tages ausblenden. erweitert: Vor- und Nachboerse zaehlen zum Handel.
    fun sichtbar(jetzt: Instant, start: Boolean, stopp: Boolean, erweitert: Boolean): Boolean {
        if (!start && !stopp) return true
        val z = jetzt.atZone(ZONE)
        val d = z.toLocalDate()
        val t = z.toLocalTime()
        val handel = handelstag(d)
        val von = if (erweitert) VORBOERSE_BEGINN else ERST
        val bis = if (erweitert) nachEndeVon(d) else schlussVon(d)
        return when {
            start && stopp -> handel && t >= von && t < bis
            start -> handel && t >= von
            else -> !(handel && t >= bis)
        }
    }

    // Dauer in Minuten, auf ganze Minuten aufgerundet
    fun minuten(von: Instant, bis: Instant): Long {
        val s = Duration.between(von, bis).seconds
        return if (s <= 0) 0 else (s + 59) / 60
    }

    // Kurzform der Dauer: "35 min", "2 h 10 min", "1 d 3 h" (ab 24 Stunden ohne Minuten)
    fun dauerText(minuten: Long): String {
        val m = minuten.coerceAtLeast(0)
        return when {
            m < 60 -> "$m min"
            m < 24 * 60 -> if (m % 60 == 0L) "${m / 60} h" else "${m / 60} h ${m % 60} min"
            else -> if ((m / 60) % 24 == 0L) "${m / 1440} d" else "${m / 1440} d ${(m / 60) % 24} h"
        }
    }
}
