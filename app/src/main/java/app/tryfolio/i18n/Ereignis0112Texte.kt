package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Tryfolio 0.86: Ereigniszeilen. Ein Schluessel je Text, Platzhalter {0}.
internal object Ereignis0112Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "eps.nichtVergleichbar" to "{0}, Erwartung nicht vergleichbar",
        "past.termine" to "Vergangene Termine",
        "div.jeAktie" to "{0} je Aktie",
        "erin.titel" to "Erinnerung",
        "erin.uhr" to "Mitteilung um {0} Uhr",
        "erin.v0" to "Am Tag selbst",
        "erin.v1" to "1 Tag vorher",
        "erin.v3" to "3 Tage vorher",
        "erin.v7" to "1 Woche vorher",
        "erin.weg" to "Erinnerung entfernen",
    )

    private val EN = mapOf(
        "eps.nichtVergleichbar" to "{0}, estimate not comparable",
        "past.termine" to "Past events",
        "div.jeAktie" to "{0} per share",
        "erin.titel" to "Reminder",
        "erin.uhr" to "Notification at {0}",
        "erin.v0" to "On the day",
        "erin.v1" to "1 day before",
        "erin.v3" to "3 days before",
        "erin.v7" to "1 week before",
        "erin.weg" to "Remove reminder",
    )
}
