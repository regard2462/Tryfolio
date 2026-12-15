package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 7, zweiter Durchgang (Maerkte, Globus, Laenderseiten). Ein Schluessel je Text,
// Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Runde7eTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "tl.keine" to "k. A.",
        "tl.kgvschnitt" to "Durchschnittliches KGV (Median)",
        "netz.ganz" to "Ganzes Netz zeigen",
        "blatt.zu" to "Blatt schließen",
        "kat.hinweis" to "Ein Ereignis kann mehrere Länder treffen. Darum ist die Summe der Länder höher als die Zahl der Ereignisse.",
        "pz.rel" to "jetzt {0}, Vorjahr {1}, Stand {2}",
        "wk.abweich" to "{0} von {1} Meldungen weichen deutlich von der Erwartung ab, die übrigen liegen im Rahmen.",
        "wk.abweich1" to "1 von {1} Meldungen weicht deutlich von der Erwartung ab, die übrigen liegen im Rahmen.",
        "erw.wette" to "Mit Übungsgeld wetten",
        "wsb.basis" to "Grundlage: {0} Kommentare zu {1} Werten aus {2} Tagen.",
        "wsb.methode" to "Mittlerer Ton aller Kommentare (Tradestie-Score), nach Kommentaren gewichtet. Ab ±0,25 steht der Zeiger am Rand. Der Wert sagt keinen Kurs voraus.",
        "wsb.zuwenig" to "Zu wenig Daten",
        "wsb.zuwenig.mehr" to "{0} von mindestens {1} Kommentaren aus {2} Tagen. Darum gibt es keinen Wert, und er zählt nicht in die Gesamtstimmung.",
        "sperr.ohneFrist" to "Ohne feste Frist im Prospekt (gestaffelte Freigabe oder abhängig vom Kurs): {0}.",
    )

    private val EN = mapOf(
        "tl.keine" to "n/a",
        "tl.kgvschnitt" to "Average P/E (median)",
        "netz.ganz" to "Show whole network",
        "blatt.zu" to "Close sheet",
        "kat.hinweis" to "One event can hit several countries, so the countries add up to more than the number of events.",
        "pz.rel" to "now {0}, a year ago {1}, as of {2}",
        "wk.abweich" to "{0} of {1} releases deviate clearly from expectations, the rest are in line.",
        "wk.abweich1" to "1 of {1} releases deviates clearly from expectations, the rest are in line.",
        "erw.wette" to "Bet with practice money",
        "wsb.basis" to "Basis: {0} comments on {1} tickers over {2} days.",
        "wsb.methode" to "Average tone of all comments (Tradestie score), weighted by comments. The pointer reaches the edge at ±0.25. The value does not predict the price.",
        "wsb.zuwenig" to "Too little data",
        "wsb.zuwenig.mehr" to "{0} of at least {1} comments over {2} days. So there is no value, and it does not count toward overall sentiment.",
        "sperr.ohneFrist" to "No fixed lock-up in the prospectus (staggered release or price-dependent): {0}.",
    )
}
