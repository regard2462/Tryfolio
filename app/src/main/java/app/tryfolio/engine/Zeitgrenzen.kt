package app.tryfolio.engine

// Zeitgrenzen je Datenart an einer Stelle (08.12.2026): wie lange eine Antwort ohne neuen Abruf gilt. Die Werte sind die, die vorher
// als Zahl neben dem jeweiligen Zwischenspeicher standen; hier haben sie einen Namen. Eine Kursreihe der Vergangenheit aendert sich
// kaum, ein Wechselkurs oder eine Analystenzahl schneller. Ist der Abruf gescheitert, darf ein abgelaufener Stand trotzdem dienen
// ("veraltet erlaubt"): Rechner und Rueckblicke zeigen dann den letzten Stand statt nichts.
object Zeitgrenzen {

    private const val MIN = 60_000L
    private const val STUNDE = 3_600_000L

    // Tageskerzen der letzten zehn Jahre und Wechselkursreihen: der laufende Tag zaehlt wenig, die Vergangenheit bleibt
    const val TAGESKERZEN_MS = 6 * STUNDE

    // Reihen ueber die ganze Notierungszeit (Indizes seit 1928 eingeschlossen) und ihre Umrechnung in Euro
    const val GESAMTREIHE_MS = 24 * STUNDE

    // Gesamtrendite-Reihen der Rechner (Hebel, Margin, Backtest)
    const val GESAMTRENDITE_MS = 12 * STUNDE

    // Reihe fuer einen frei gewaehlten Zeitraum
    const val ZEITRAUM_MS = 15 * MIN

    // Ein Fehlschlag bei der Wechselkursreihe wird so lange nicht wiederholt
    const val FEHLER_PAUSE_MS = 10 * MIN

    // Datei der Rechner-Reihen: so lange bleibt ein Stand als Rueckfall erhalten
    const val DATEI_MAX_ALTER_MS = 30 * 24 * STUNDE

    // Frisch heisst innerhalb der Grenze; eine zurueckgestellte Uhr (Alter unter null) nie.
    fun frisch(abgerufen: Long, grenzeMs: Long, jetzt: Long): Boolean = jetzt - abgerufen in 0 until grenzeMs

    // Ob ein Stand genommen wird: frisch immer, abgelaufen nur wenn veraltet erlaubt ist (Netzfehler) und er nicht zu alt ist.
    fun gilt(abgerufen: Long, grenzeMs: Long, jetzt: Long, veraltetErlaubt: Boolean): Boolean =
        frisch(abgerufen, grenzeMs, jetzt) || (veraltetErlaubt && jetzt - abgerufen in 0..DATEI_MAX_ALTER_MS)
}
