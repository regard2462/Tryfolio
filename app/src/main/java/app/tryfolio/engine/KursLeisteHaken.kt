package app.tryfolio.engine

// Verbindung zwischen der Oberflaeche (alle Plattformen) und der laufenden Kursmitteilung (nur Android). Auf Desktop und iOS
// bleibt verfuegbar auf false, dann blendet die Oberflaeche die Einstellung aus. Android setzt die Werte beim Start.
object KursLeisteHaken {
    @Volatile var verfuegbar: Boolean = false

    // Darf die App Mitteilungen zeigen (Android 13: POST_NOTIFICATIONS)
    @Volatile var erlaubt: () -> Boolean = { false }

    // Fragt die Berechtigung an; das Ergebnis meldet der Rueckruf (wahr = erteilt)
    @Volatile var anfragen: ((Boolean) -> Unit) -> Unit = { it(false) }
}
