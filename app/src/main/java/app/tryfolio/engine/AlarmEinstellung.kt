package app.tryfolio.engine

// Einstellungen zu Alarmen und Mitteilungen (0.88), als ein Text im Speicher der Einstellungen: Radar der Merkliste,
// Ruhezeiten, Uhrzeit der Erinnerungen, Erinnerungen an Boersengaenge und Makrotermine, zurueckgestellte und stumme Werte
// und die schon gemeldeten Erinnerungen. Format: Schluessel=Wert, getrennt durch Strichpunkt; Listen durch Komma.
data class AlarmEinstellung(
    // Radar: Sigma-Alarm fuer jeden Wert der Merkliste ohne eigenen Sigma-Alarm
    val radarAn: Boolean = false,
    val radarStufe: SigmaAlarm.Stufe = SigmaAlarm.Stufe.AUSGEWOGEN,
    val radarBuendel: Boolean = true,
    // Ruhezeit in Minuten seit Mitternacht (Ortszeit)
    val ruheAn: Boolean = false,
    val ruheVon: Int = 22 * 60,
    val ruheBis: Int = 7 * 60,
    // Uhrzeit der Erinnerungen zu Quartalszahlen, Ex-Tag, Boersengaengen und Makroterminen
    val erinnerungMin: Int = Alarmarten.ERINNERUNG_STUNDE * 60,
    val ipoErinnerung: Boolean = false,
    val makroErinnerung: Boolean = false,
    // Laufende Kursmitteilung: erst ab Handelsbeginn zeigen, nach Handelsschluss ausblenden, Vor- und Nachboerse zaehlen mit
    val kursStart: Boolean = false,
    val kursStopp: Boolean = false,
    val kursErweitert: Boolean = true,
    // Wert (Kuerzel) mit Ende der Pause in ms; STUMM = bis auf Weiteres
    val ruhend: Map<String, Long> = emptyMap(),
    // Schluessel schon gemeldeter Erinnerungen (neueste zuletzt)
    val erinnert: List<String> = emptyList(),
    // Kennungen der Buchungen von Alarmen, die in der Ruhezeit leise einliefen und nach ihrem Ende gemeinsam gemeldet werden
    val aufgeschoben: List<String> = emptyList(),
) {
    fun kodieren(): String = listOf(
        "radar=" + (if (radarAn) 1 else 0), "stufe=" + radarStufe.ordinal, "buendel=" + (if (radarBuendel) 1 else 0),
        "ruhe=" + (if (ruheAn) 1 else 0), "von=$ruheVon", "bis=$ruheBis", "uhr=$erinnerungMin",
        "ipo=" + (if (ipoErinnerung) 1 else 0), "makro=" + (if (makroErinnerung) 1 else 0),
        "kstart=" + (if (kursStart) 1 else 0), "kstopp=" + (if (kursStopp) 1 else 0), "kerw=" + (if (kursErweitert) 1 else 0),
        "ruhend=" + ruhend.entries.joinToString(",") { it.key + "|" + it.value },
        "erinnert=" + erinnert.takeLast(MAX_ERINNERT).joinToString(","),
        "aufg=" + aufgeschoben.takeLast(MAX_AUFGESCHOBEN).joinToString(","),
    ).joinToString(";")

    // Ob die Ortszeit (Minuten seit Mitternacht) in der Ruhezeit liegt; ueber Mitternacht erlaubt.
    fun inRuhe(minute: Int): Boolean = when {
        !ruheAn || ruheVon == ruheBis -> false
        ruheVon < ruheBis -> minute in ruheVon until ruheBis
        else -> minute >= ruheVon || minute < ruheBis
    }

    // Ob der Wert jetzt zurueckgestellt oder stumm ist
    fun ruht(symbol: String, jetzt: Long): Boolean = (ruhend[symbol] ?: return false) > jetzt

    fun stumm(symbol: String): Boolean = ruhend[symbol] == STUMM

    fun zurueckgestellt(symbol: String, jetzt: Long, minuten: Int = ZURUECK_MIN): AlarmEinstellung =
        copy(ruhend = bereinigt(jetzt, ruhend + (symbol to jetzt + minuten * 60_000L)))

    fun stummGestellt(symbol: String, jetzt: Long): AlarmEinstellung = copy(ruhend = bereinigt(jetzt, ruhend + (symbol to STUMM)))

    fun wiederAn(symbol: String): AlarmEinstellung = copy(ruhend = ruhend - symbol)

    fun gemeldet(schluessel: String): AlarmEinstellung = copy(erinnert = (erinnert + schluessel).distinct().takeLast(MAX_ERINNERT))

    // Eine Buchung vormerken, die in der Ruhezeit leise einlief; nachgemeldet streicht die gemeldeten nach der gemeinsamen Mitteilung
    fun aufgeschoben(id: String): AlarmEinstellung = if (id.isBlank() || id.any { it == ',' || it == ';' || it == '=' }) this else copy(aufgeschoben = (aufgeschoben + id).distinct().takeLast(MAX_AUFGESCHOBEN))

    fun nachgemeldet(ids: Collection<String>): AlarmEinstellung = copy(aufgeschoben = aufgeschoben - ids.toSet())

    private fun bereinigt(jetzt: Long, m: Map<String, Long>): Map<String, Long> = m.filterValues { it > jetzt }

    companion object {
        const val STUMM = Long.MAX_VALUE
        const val ZURUECK_MIN = 120
        const val MAX_ERINNERT = 60
        const val MAX_AUFGESCHOBEN = 60

        fun lesen(text: String): AlarmEinstellung {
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
