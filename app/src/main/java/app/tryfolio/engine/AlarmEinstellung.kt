package app.tryfolio.engine

// Settings for alerts and notifications (0.88), as one text in the settings storage: watchlist radar,
// quiet hours, time of the reminders, reminders for IPOs and macro dates, snoozed and muted securities
// and the reminders already reported. Format: key=value, separated by semicolon; lists by comma.
data class AlarmEinstellung(
    // Radar: sigma alert for every security of the watchlist without an own sigma alert
    val radarAn: Boolean = false,
    val radarStufe: SigmaAlarm.Stufe = SigmaAlarm.Stufe.AUSGEWOGEN,
    val radarBuendel: Boolean = true,
    // Quiet hours in minutes since midnight (local time)
    val ruheAn: Boolean = false,
    val ruheVon: Int = 22 * 60,
    val ruheBis: Int = 7 * 60,
    // Time of the reminders for quarterly results, ex-date, IPOs and macro dates
    val erinnerungMin: Int = Alarmarten.ERINNERUNG_STUNDE * 60,
    val ipoErinnerung: Boolean = false,
    val makroErinnerung: Boolean = false,
    // Ongoing price notification: show only from the start of trading, hide after the close, pre-market and after-hours count too
    val kursStart: Boolean = false,
    val kursStopp: Boolean = false,
    val kursErweitert: Boolean = true,
    // Security (symbol) with end of the pause in ms; STUMM = until further notice
    val ruhend: Map<String, Long> = emptyMap(),
    // Keys of already reported reminders (newest last)
    val erinnert: List<String> = emptyList(),
    // Identifiers of the bookings of alerts that came in silently during quiet hours and are reported together after it ends
    val aufgeschoben: List<String> = emptyList(),
) {
    fun encodeText(): String = listOf(
        "radar=" + (if (radarAn) 1 else 0), "stufe=" + radarStufe.ordinal, "buendel=" + (if (radarBuendel) 1 else 0),
        "ruhe=" + (if (ruheAn) 1 else 0), "von=$ruheVon", "bis=$ruheBis", "uhr=$erinnerungMin",
        "ipo=" + (if (ipoErinnerung) 1 else 0), "makro=" + (if (makroErinnerung) 1 else 0),
        "kstart=" + (if (kursStart) 1 else 0), "kstopp=" + (if (kursStopp) 1 else 0), "kerw=" + (if (kursErweitert) 1 else 0),
        "ruhend=" + ruhend.entries.joinToString(",") { it.key + "|" + it.value },
        "erinnert=" + erinnert.takeLast(MAX_ERINNERT).joinToString(","),
        "aufg=" + aufgeschoben.takeLast(MAX_AUFGESCHOBEN).joinToString(","),
    ).joinToString(";")

    // Whether the local time (minutes since midnight) is within the quiet hours; allowed across midnight.
    fun isInQuietHours(minute: Int): Boolean = when {
        !ruheAn || ruheVon == ruheBis -> false
        ruheVon < ruheBis -> minute in ruheVon until ruheBis
        else -> minute >= ruheVon || minute < ruheBis
    }

    // Whether the security is currently snoozed or muted
    fun isResting(symbol: String, jetzt: Long): Boolean = (ruhend[symbol] ?: return false) > jetzt

    fun isSilent(symbol: String): Boolean = ruhend[symbol] == STUMM

    fun snoozed(symbol: String, jetzt: Long, minuten: Int = ZURUECK_MIN): AlarmEinstellung =
        copy(ruhend = cleaned(jetzt, ruhend + (symbol to jetzt + minuten * 60_000L)))

    fun silenced(symbol: String, jetzt: Long): AlarmEinstellung = copy(ruhend = cleaned(jetzt, ruhend + (symbol to STUMM)))

    fun unmuted(symbol: String): AlarmEinstellung = copy(ruhend = ruhend - symbol)

    fun markReminded(schluessel: String): AlarmEinstellung = copy(erinnert = (erinnert + schluessel).distinct().takeLast(MAX_ERINNERT))

    // Note a booking that came in silently during quiet hours; nachgemeldet removes the reported ones after the joint notification
    fun deferred(id: String): AlarmEinstellung = if (id.isBlank() || id.any { it == ',' || it == ';' || it == '=' }) this else copy(aufgeschoben = (aufgeschoben + id).distinct().takeLast(MAX_AUFGESCHOBEN))

    fun deliveredLater(ids: Collection<String>): AlarmEinstellung = copy(aufgeschoben = aufgeschoben - ids.toSet())

    private fun cleaned(jetzt: Long, m: Map<String, Long>): Map<String, Long> = m.filterValues { it > jetzt }

    companion object {
        const val STUMM = Long.MAX_VALUE
        const val ZURUECK_MIN = 120
        const val MAX_ERINNERT = 60
        const val MAX_AUFGESCHOBEN = 60

        fun readFrom(text: String): AlarmEinstellung {
            if (text.isBlank()) return AlarmEinstellung()
            val w = text.split(';').mapNotNull { z -> z.indexOf('=').takeIf { it > 0 }?.let { z.substring(0, it) to z.substring(it + 1) } }.toMap()
            val d = AlarmEinstellung()
            fun min(k: String, vor: Int) = w[k]?.toIntOrNull()?.takeIf { it in 0 until 24 * 60 } ?: vor
            fun an(k: String, vor: Boolean) = w[k]?.let { it == "1" } ?: vor
            return AlarmEinstellung(
                radarAn = an("radar", d.radarAn),
                radarStufe = w["stufe"]?.toIntOrNull()?.let { SigmaAlarm.Stufe.values().getOrNull(it) } ?: d.radarStufe,
                radarBuendel = an("buendel", d.radarBuendel),
                ruheAn = an("ruhe", d.ruheAn), ruheVon = min("von", d.ruheVon), ruheBis = min("bis", d.ruheBis),
                erinnerungMin = min("uhr", d.erinnerungMin),
                ipoErinnerung = an("ipo", d.ipoErinnerung), makroErinnerung = an("makro", d.makroErinnerung),
                kursStart = an("kstart", d.kursStart), kursStopp = an("kstopp", d.kursStopp), kursErweitert = an("kerw", d.kursErweitert),
                ruhend = w["ruhend"].orEmpty().split(',').mapNotNull { e ->
                    val i = e.lastIndexOf('|')
                    if (i <= 0) null else e.substring(0, i) to (e.substring(i + 1).toLongOrNull() ?: return@mapNotNull null)
                }.toMap(),
                erinnert = w["erinnert"].orEmpty().split(',').filter { it.isNotEmpty() },
                aufgeschoben = w["aufg"].orEmpty().split(',').filter { it.isNotEmpty() },
            )
        }
    }
}
