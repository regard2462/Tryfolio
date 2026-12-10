package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Nachbesserung zu Alarmen und Watchlist vom 08.12.2026: gemeinsame Mitteilung nach der Ruhezeit, ausgeloeste Kursmarken.
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht die Schluessel beider Sprachen.
internal object AlarmNachbesserung0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "ruhe.titel.eins" to "Ein Alarm in der Ruhezeit",
        "ruhe.titel.n" to "{0} Alarme in der Ruhezeit",
        "ruhe.mehr" to "und {0} weitere",
        "marke.ausgeloest" to "Ausgelöst am {0}",
        "marke.scharf" to "Wieder scharf",
        "marke.schon.ueber" to "Der Kurs liegt schon über der Marke",
        "marke.schon.unter" to "Der Kurs liegt schon unter der Marke",
        "marke.kurz" to "Kursmarke ausgelöst",
        "marke.kurz.n" to "{0} Kursmarken ausgelöst",
    )

    private val EN = mapOf(
        "ruhe.titel.eins" to "One alert during quiet hours",
        "ruhe.titel.n" to "{0} alerts during quiet hours",
        "ruhe.mehr" to "and {0} more",
        "marke.ausgeloest" to "Triggered on {0}",
        "marke.scharf" to "Re-arm",
        "marke.schon.ueber" to "The price is already above the target",
        "marke.schon.unter" to "The price is already below the target",
        "marke.kurz" to "Price target triggered",
        "marke.kurz.n" to "{0} price targets triggered",
    )
}
