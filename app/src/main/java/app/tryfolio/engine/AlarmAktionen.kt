package app.tryfolio.engine

import app.tryfolio.data.PriceAlert

// Actions on the notification of an alert: snooze for two hours, mute, rearm (price alert),
// pause. Snooze and mute apply to the security (AlarmEinstellung.ruhend), pause to one kind of this security.
object AlarmAktionen {
    enum class Aktion { ZURUECK, STUMM, SCHARF, PAUSE }

    // Distance of the new mark when rearming a price alert: 5 percent further in the reported direction
    const val SCHRITT = 0.05

    // Identifier of the radar (not an alert of the user, only a notification)
    const val RADAR = "RADAR"

    fun newAlertLevel(marke: Double, ueber: Boolean): Double = if (ueber) marke * (1 + SCHRITT) else marke * (1 - SCHRITT)

    // Kind in the sense of the bell for the booking of a notification; null = no actions
    fun kindForTag(tag: String): String? = when (tag) {
        "ALERT_ABOVE", "ALERT_BELOW" -> Wertglocke.MARKE
        "ALERT_MOVE" -> Wertglocke.BEWEGUNG
        "ALERT_SIGMA" -> Alarmarten.SIGMA
        "ALERT_VOLUME" -> Alarmarten.VOLUMEN
        "ALERT_SMA_UP", "ALERT_SMA_DOWN" -> Alarmarten.SCHNITT
        "ALERT_HIGH52", "ALERT_LOW52" -> Alarmarten.WOCHEN52
        "ALERT_RADAR" -> RADAR
        else -> null
    }

    // Which actions the notification offers (Android shows at most three): a reported price alert is used up and is
    // rearmed; radar notifications have no alert to pause.
    fun alertActions(art: String?): List<Aktion> = when (art) {
        null -> emptyList()
        Wertglocke.MARKE -> listOf(Aktion.SCHARF, Aktion.STUMM)
        RADAR -> listOf(Aktion.ZURUECK, Aktion.STUMM)
        else -> listOf(Aktion.ZURUECK, Aktion.STUMM, Aktion.PAUSE)
    }

    // Pause or rearm the alerts of a kind of a security
    fun pauseAlerts(alarme: List<PriceAlert>, symbol: String, art: String, pause: Boolean): List<PriceAlert> =
        alarme.map { if (it.symbol == symbol && Wertglocke.kindOf(it) == art && it.pausiert != pause) it.copy(pausiert = pause) else it }

    // Whether the alert is silent now: paused, or the security is snoozed or muted
    fun isSilenced(a: PriceAlert, e: AlarmEinstellung, jetzt: Long): Boolean = a.pausiert || e.isResting(a.symbol, jetzt)

    // „Zeitkritisch“ applies to all alerts of a security
    fun isTimeCritical(alarme: List<PriceAlert>, symbol: String): Boolean = alarme.any { it.symbol == symbol && it.zeitkritisch }

    fun setTimeCritical(alarme: List<PriceAlert>, symbol: String, an: Boolean): List<PriceAlert> =
        alarme.map { if (it.symbol == symbol && it.zeitkritisch != an) it.copy(zeitkritisch = an) else it }
}
