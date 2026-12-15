package app.tryfolio.engine

import app.tryfolio.data.PriceAlert

// Erinnerung zu einem Termin im Ereignisse-Blatt (Geschaeftszahlen, Ex-Dividende): die Glocke der Terminzeile setzt einen
// Alarm der Art QUARTAL oder EXDIV (Alarmarten) mit Vorlauf in Tagen. Wann er ausloest, entscheidet Alarmarten.erinnerungFaellig,
// gemeldet wird ueber den vorhandenen Weg (Takt im Vordergrund, NewsPruefung im Hintergrund, Notifier).
object Terminerinnerung {
    // Waehlbarer Vorlauf in Tagen: am Tag selbst, 1 Tag, 3 Tage, 1 Woche.
    val STUFEN = listOf(0, 1, 3, 7)
    const val STANDARD = 1

    // Arten, die eine Erinnerung zu einem Termin sind.
    fun istTerminArt(art: String): Boolean = art == Alarmarten.QUARTAL || art == Alarmarten.EXDIV

    // Vorlauf der Erinnerung des Werts zu dieser Art; null = keine gesetzt.
    fun vorlauf(alarme: List<PriceAlert>, symbol: String, art: String): Int? =
        alarme.firstOrNull { it.symbol == symbol && it.art == art }?.vorlaufTage

    // Erinnerung setzen oder den Vorlauf einer vorhandenen aendern. Der Merker wird geleert, damit die Erinnerung zum
    // naechsten Termin auch nach einer Aenderung meldet. neu liefert den Alarm, wenn es noch keinen gibt.
    fun setzen(alarme: List<PriceAlert>, symbol: String, art: String, vorlaufTage: Int, neu: () -> PriceAlert): List<PriceAlert> {
        if (!istTerminArt(art)) return alarme
        val v = vorlaufTage.coerceIn(0, STUFEN.last())
        val da = alarme.any { it.symbol == symbol && it.art == art }
        if (!da) return alarme + neu().copy(art = art, vorlaufTage = v, merk = "")
        return alarme.map { if (it.symbol == symbol && it.art == art) it.copy(vorlaufTage = v, merk = "") else it }
    }

    // Erinnerung entfernen.
    fun entfernen(alarme: List<PriceAlert>, symbol: String, art: String): List<PriceAlert> =
        alarme.filterNot { it.symbol == symbol && it.art == art }
}
