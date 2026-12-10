package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu den Ereignissen im Chart: Schalter, Blatt am Marker, Sprung-Erklaerer. Ein Schluessel je Text, Platzhalter {0}.
internal object ChartEreignisTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "pille" to "Ereignisse im Chart",
        "titel" to "Ereignisse am {0}",
        "titelBis" to "Ereignisse vom {0} bis {1}",
        "kommend" to "Kommende Termine",
        "anlass" to "Wahrscheinlicher Anlass: {0}",
        "bewegung" to "Tagesbewegung {0}",
        "insKauf" to "Insiderkauf",
        "insVerkauf" to "Insiderverkauf",
        "g13d" to "Großaktionär, Meldung 13D",
        "g13g" to "Großaktionär, Meldung 13G",
        "split" to "Aktiensplit",
        "mehr" to "und {0} weitere",
        "quelleInsider" to "Insiderregister",
        "personen" to "{0} Personen",
        "news" to "Wichtige Schlagzeile",
        "trump" to "Beitrag des Präsidenten",
        "quelleTruth" to "Truth Social, Archiv",
        "terminZahlen" to "Quartalszahlen, Termin",
        "terminZahlenSchaetzung" to "Quartalszahlen, voraussichtlich",
        "terminEx" to "Ex-Dividendentag, Termin",
        "terminZahlung" to "Dividendenzahlung",
        "terminHv" to "Hauptversammlung, Ergebnis gemeldet",
    )

    private val EN = mapOf(
        "pille" to "Events in chart",
        "titel" to "Events on {0}",
        "titelBis" to "Events from {0} to {1}",
        "kommend" to "Upcoming dates",
        "anlass" to "Likely trigger: {0}",
        "bewegung" to "Daily move {0}",
        "insKauf" to "Insider purchase",
        "insVerkauf" to "Insider sale",
        "g13d" to "Major holder, filing 13D",
        "g13g" to "Major holder, filing 13G",
        "split" to "Stock split",
        "mehr" to "and {0} more",
        "quelleInsider" to "Insider register",
        "personen" to "{0} people",
        "news" to "Key headline",
        "trump" to "Post by the President",
        "quelleTruth" to "Truth Social, archive",
        "terminZahlen" to "Quarterly results, date",
        "terminZahlenSchaetzung" to "Quarterly results, expected",
        "terminEx" to "Ex-dividend date",
        "terminZahlung" to "Dividend payment",
        "terminHv" to "Shareholder meeting, result filed",
    )
}
