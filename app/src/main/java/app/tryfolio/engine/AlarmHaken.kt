package app.tryfolio.engine

// Verbindung zwischen der Oberflaeche (alle Plattformen) und den Mitteilungen mit Aktionen (nur Android). Auf Desktop und iOS
// bleibt verfuegbar auf false; dann zeigt die Oberflaeche den Verweis auf den Systemkanal nicht. AppState haelt einst aktuell.
object AlarmHaken {
    @Volatile var verfuegbar: Boolean = false

    // Letzte Einstellung der Alarme (Ruhezeit fuer den Notifier)
    @Volatile var einst: AlarmEinstellung = AlarmEinstellung()

    // Oeffnet die Systemeinstellung des Kanals „zeitkritisch“
    @Volatile var kanalOeffnen: () -> Unit = {}
}

// Wozu eine Alarm-Mitteilung gehoert und was ihre Aktionen tun sollen. art: Art im Sinne der Glocke (AlarmAktionen.artZuTag),
// marke und ueber: der gemeldete Kursalarm fuer „wieder scharf“.
data class AlarmBezug(
    val symbol: String,
    val name: String,
    val art: String?,
    val marke: Double = 0.0,
    val ueber: Boolean = true,
    val zeitkritisch: Boolean = false,
    val aktionen: List<AlarmAktionen.Aktion> = emptyList(),
)
