package app.tryfolio.engine

import app.tryfolio.data.PriceAlert

// Aktionen an der Mitteilung eines Alarms: zwei Stunden zurueckstellen, stumm stellen, wieder scharf stellen (Kursalarm),
// pausieren. Zurueckstellen und stumm gelten fuer den Wert (AlarmEinstellung.ruhend), Pausieren fuer eine Art dieses Werts.
object AlarmAktionen {
    enum class Aktion { ZURUECK, STUMM, SCHARF, PAUSE }

    // Abstand der neuen Marke beim Wiederscharfstellen eines Kursalarms: 5 Prozent weiter in die gemeldete Richtung
    const val SCHRITT = 0.05

    // Kennung des Radars (kein Alarm des Nutzers, nur Meldung)
    const val RADAR = "RADAR"

    fun neueMarke(marke: Double, ueber: Boolean): Double = if (ueber) marke * (1 + SCHRITT) else marke * (1 - SCHRITT)

    // Art im Sinne der Glocke zu der Buchung einer Meldung; null = keine Aktionen
    fun artZuTag(tag: String): String? = when (tag) {
        "ALERT_ABOVE", "ALERT_BELOW" -> Wertglocke.MARKE
        "ALERT_MOVE" -> Wertglocke.BEWEGUNG
        "ALERT_SIGMA" -> Alarmarten.SIGMA
        "ALERT_VOLUME" -> Alarmarten.VOLUMEN
        "ALERT_SMA_UP", "ALERT_SMA_DOWN" -> Alarmarten.SCHNITT
        "ALERT_HIGH52", "ALERT_LOW52" -> Alarmarten.WOCHEN52
        "ALERT_RADAR" -> RADAR
        else -> null
    }

    // Welche Aktionen die Mitteilung bietet (Android zeigt hoechstens drei): ein gemeldeter Kursalarm ist verbraucht und wird
    // wieder scharf gestellt; Radar-Meldungen haben keinen Alarm zum Pausieren.
    fun aktionen(art: String?): List<Aktion> = when (art) {
        null -> emptyList()
        Wertglocke.MARKE -> listOf(Aktion.SCHARF, Aktion.STUMM)
        RADAR -> listOf(Aktion.ZURUECK, Aktion.STUMM)
        else -> listOf(Aktion.ZURUECK, Aktion.STUMM, Aktion.PAUSE)
    }

    // Alarme der Art eines Werts pausieren oder wieder scharf stellen
    fun pausieren(alarme: List<PriceAlert>, symbol: String, art: String, pause: Boolean): List<PriceAlert> =
        alarme.map { if (it.symbol == symbol && Wertglocke.artVon(it) == art && it.pausiert != pause) it.copy(pausiert = pause) else it }

    // Ob der Alarm jetzt schweigt: pausiert, oder der Wert ist zurueckgestellt oder stumm
    fun schweigt(a: PriceAlert, e: AlarmEinstellung, jetzt: Long): Boolean = a.pausiert || e.ruht(a.symbol, jetzt)

    // „Zeitkritisch“ gilt fuer alle Alarme eines Werts
    fun zeitkritisch(alarme: List<PriceAlert>, symbol: String): Boolean = alarme.any { it.symbol == symbol && it.zeitkritisch }

    fun zeitkritischSetzen(alarme: List<PriceAlert>, symbol: String, an: Boolean): List<PriceAlert> =
        alarme.map { if (it.symbol == symbol && it.zeitkritisch != an) it.copy(zeitkritisch = an) else it }
}
