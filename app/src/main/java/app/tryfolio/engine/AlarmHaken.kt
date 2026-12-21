package app.tryfolio.engine

// Link between the UI (all platforms) and the notifications with actions (Android only). On desktop and iOS
// verfuegbar stays false; then the UI does not show the reference to the system channel. AppState keeps einst up to date.
object AlarmHaken {
    @Volatile var verfuegbar: Boolean = false

    // Last setting of the alerts (quiet hours for the notifier)
    @Volatile var einst: AlarmEinstellung = AlarmEinstellung()

    // Opens the system setting of the channel „zeitkritisch“
    @Volatile var kanalOeffnen: () -> Unit = {}
}

// What an alert notification belongs to and what its actions should do. art: kind in the sense of the bell (AlarmAktionen.kindForTag),
// marke and ueber: the reported price alert for „wieder scharf“.
data class AlarmBezug(
    val symbol: String,
    val name: String,
    val art: String?,
    val marke: Double = 0.0,
    val ueber: Boolean = true,
    val zeitkritisch: Boolean = false,
    val aktionen: List<AlarmAktionen.Aktion> = emptyList(),
)
