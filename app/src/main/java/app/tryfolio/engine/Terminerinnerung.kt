package app.tryfolio.engine

import app.tryfolio.data.PriceAlert

// Reminder for a date in the events sheet (earnings, ex-dividend): the bell of the date row sets an
// alarm of kind QUARTAL or EXDIV (Alarmarten) with lead time in days. When it fires is decided by Alarmarten.isReminderDue,
// it is reported via the existing path (tick in the foreground, NewsPruefung in the background, Notifier).
object Terminerinnerung {
    // Selectable lead time in days: on the day itself, 1 day, 3 days, 1 week.
    val STUFEN = listOf(0, 1, 3, 7)
    const val STANDARD = 1

    // Kinds that are a reminder for a date.
    fun isDateAlertKind(art: String): Boolean = art == Alarmarten.QUARTAL || art == Alarmarten.EXDIV

    // Lead time of the security's reminder of this kind; null = none set.
    fun leadDays(alarme: List<PriceAlert>, symbol: String, art: String): Int? =
        alarme.firstOrNull { it.symbol == symbol && it.art == art }?.vorlaufTage

    // Set a reminder or change the lead time of an existing one. The marker is cleared so that the reminder for the
    // next date reports even after a change. neu returns the alarm if none exists yet.
    fun setTo(alarme: List<PriceAlert>, symbol: String, art: String, vorlaufTage: Int, neu: () -> PriceAlert): List<PriceAlert> {
        if (!isDateAlertKind(art)) return alarme
        val v = vorlaufTage.coerceIn(0, STUFEN.last())
        val da = alarme.any { it.symbol == symbol && it.art == art }
        if (!da) return alarme + neu().copy(art = art, vorlaufTage = v, merk = "")
        return alarme.map { if (it.symbol == symbol && it.art == art) it.copy(vorlaufTage = v, merk = "") else it }
    }

    // Remove reminder.
    fun removeEntry(alarme: List<PriceAlert>, symbol: String, art: String): List<PriceAlert> =
        alarme.filterNot { it.symbol == symbol && it.art == art }
}
