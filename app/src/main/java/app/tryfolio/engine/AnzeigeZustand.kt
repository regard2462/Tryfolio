package app.tryfolio.engine

// [0812, Punkt 12] Kleine Rechnungen fuer die Anzeige von Alter und Fehlern: relative Aktualisierungszeit, Art eines Ausfalls
// und die verzoegerte Fehleranzeige (ein Fehler erscheint erst, wenn die Daten schon eine Weile nicht mehr stimmen).
object AnzeigeZustand {

    enum class Alter { GERADE, MINUTEN, STUNDEN, GESTERN, TAGE }

    // einheit: Zahl der Minuten, Stunden oder Tage; bei GERADE und GESTERN 0
    data class Relativ(val alter: Alter, val einheit: Int)

    // Grenzen: unter 60 Sekunden gerade eben, unter einer Stunde Minuten, unter 24 Stunden Stunden, unter 48 Stunden gestern, sonst Tage.
    // Eine Zeit in der Zukunft (Uhr falsch) gilt als gerade eben.
    fun relativ(alterMs: Long): Relativ {
        val s = alterMs / 1000
        return when {
            s < 60 -> Relativ(Alter.GERADE, 0)
            s < 3_600 -> Relativ(Alter.MINUTEN, (s / 60).toInt())
            s < 86_400 -> Relativ(Alter.STUNDEN, (s / 3_600).toInt())
            s < 172_800 -> Relativ(Alter.GESTERN, 0)
            else -> Relativ(Alter.TAGE, (s / 86_400).toInt())
        }
    }

    // Warum fehlen Daten? Reihenfolge: kein Netz, Quelle abgeschaltet, Quelle pausiert (zu viele Abrufe), sonst Antwort ohne Daten.
    enum class Fehlerart { KEIN_NETZ, QUELLE_AUS, PAUSIERT, KEINE_DATEN }

    fun fehlerart(ohneNetz: Boolean, quelleAus: Boolean, pausiert: Boolean): Fehlerart = when {
        ohneNetz -> Fehlerart.KEIN_NETZ
        quelleAus -> Fehlerart.QUELLE_AUS
        pausiert -> Fehlerart.PAUSIERT
        else -> Fehlerart.KEINE_DATEN
    }

    // Verzoegerte Fehleranzeige: zaehlt die Zeit seit dem letzten Erfolg; erst ab schwelleMs ohne Erfolg ist der Fehler sichtbar.
    // Ein Erfolg setzt zurueck. Ohne bisherigen Erfolg zaehlt der Start der Beobachtung.
    class Verzoegerung(private val schwelleMs: Long = SCHWELLE_MS, start: Long) {
        private var letzterErfolg = start

        fun erfolg(jetzt: Long) { letzterErfolg = jetzt }

        fun sichtbar(jetzt: Long): Boolean = jetzt - letzterErfolg >= schwelleMs

        fun stand(): Long = letzterErfolg
    }

    // Die Futures-Leiste fragt jede Minute; nach drei verpassten Abrufen steht der Hinweis da.
    const val SCHWELLE_MS = 180_000L
}
