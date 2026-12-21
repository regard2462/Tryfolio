package app.tryfolio.engine

// [0812, Punkt 12] Small calculations for the display of age and errors: relative update time, kind of an outage
// and the delayed error display (an error only appears once the data has no longer been right for a while).
object AnzeigeZustand {

    enum class Alter { GERADE, MINUTEN, STUNDEN, GESTERN, TAGE }

    // einheit: number of minutes, hours or days; for GERADE and GESTERN 0
    data class Relativ(val alter: Alter, val einheit: Int)

    // Limits: under 60 seconds just now, under an hour minutes, under 24 hours hours, under 48 hours yesterday, otherwise days.
    // A time in the future (clock wrong) counts as just now.
    fun relativeToMean(alterMs: Long): Relativ {
        val s = alterMs / 1000
        return when {
            s < 60 -> Relativ(Alter.GERADE, 0)
            s < 3_600 -> Relativ(Alter.MINUTEN, (s / 60).toInt())
            s < 86_400 -> Relativ(Alter.STUNDEN, (s / 3_600).toInt())
            s < 172_800 -> Relativ(Alter.GESTERN, 0)
            else -> Relativ(Alter.TAGE, (s / 86_400).toInt())
        }
    }

    // Why is data missing? Order: no network, source switched off, source paused (too many fetches), otherwise a response without data.
    enum class Fehlerart { KEIN_NETZ, QUELLE_AUS, PAUSIERT, KEINE_DATEN }

    fun errorKind(ohneNetz: Boolean, quelleAus: Boolean, pausiert: Boolean): Fehlerart = when {
        ohneNetz -> Fehlerart.KEIN_NETZ
        quelleAus -> Fehlerart.QUELLE_AUS
        pausiert -> Fehlerart.PAUSIERT
        else -> Fehlerart.KEINE_DATEN
    }

    // Delayed error display: counts the time since the last success; the error is only visible after schwelleMs without success.
    // A success resets. Without a previous success the start of observation counts.
    class Verzoegerung(private val schwelleMs: Long = SCHWELLE_MS, start: Long) {
        private var letzterErfolg = start

        fun markSuccess(jetzt: Long) { letzterErfolg = jetzt }

        fun isShown(jetzt: Long): Boolean = jetzt - letzterErfolg >= schwelleMs

        fun stateOf(): Long = letzterErfolg
    }

    // The futures bar asks every minute; after three missed fetches the note appears.
    const val SCHWELLE_MS = 180_000L
}
