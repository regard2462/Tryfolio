package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Disclosure text below model values, classifications and the example allocation as well as in the footer of image and PDF.
// Placeholders {0}, {1} for date and time; the test compares both languages.
internal object OffenlegungTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun keyOf(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Whole text: creator, separation of fact and model assumption, points in time, conflicts of interest.
    // kursStand: already formatted price time, empty without a value; berechnet: already formatted time of computation.
    fun wholeNumber(deutsch: Boolean, kursStand: String, berechnet: String): String {
        val zeit = if (kursStand.isBlank()) text(deutsch, "stand.nurBerechnet", berechnet) else text(deutsch, "stand.beide", kursStand, berechnet)
        return text(deutsch, "basis") + " " + zeit + " " + text(deutsch, "konflikt")
    }

    private val DE = mapOf(
        "basis" to "Erstellt von der App Tryfolio (quelloffen), Entwickler regard2462 (GitHub), rein rechnerisch, kein Finanzanalyst. Kurse und Kennzahlen sind Daten Dritter ohne eigene Prüfung. Modellwerte, Einstufungen und Aufteilungen sind Annahmen nach festen Formeln.",
        "kursstand" to "Kursstand {0}",
        "stand.beide" to "{0}, berechnet {1}.",
        "stand.nurBerechnet" to "Berechnet {0}.",
        "methode" to "Methode: Formeln und Annahmen je Modell stehen im Info-Blatt des Modells, Datenquellen am Seitenende.",
        "konflikt" to "Interessenkonflikte: Kein Auftrag und keine Vergütung von Emittenten. Der Entwickler kann privat Wertpapiere halten, die die Formeln nicht kennen.",
    )

    private val EN = mapOf(
        "basis" to "Created by the Tryfolio app (open source), developer regard2462 (GitHub), purely computed, not a financial analyst. Prices and key figures are third-party data without own verification. Model values, ratings and allocations are assumptions from fixed formulas.",
        "kursstand" to "Price as of {0}",
        "stand.beide" to "{0}, calculated {1}.",
        "stand.nurBerechnet" to "Calculated {0}.",
        "methode" to "Method: formulas and assumptions of each model are in the info sheet of the model, data sources at the bottom of the page.",
        "konflikt" to "Conflicts of interest: No mandate or payment from issuers. The developer may hold securities privately, which the formulas do not know.",
    )
}
