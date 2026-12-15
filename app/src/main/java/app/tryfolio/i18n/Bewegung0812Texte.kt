package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 08.12.2026 (0.88): Zeile "Warum bewegt sich die Aktie" unter dem Kurs der Wertpapierseite (engine/BewegungsGrund.kt).
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Bewegung0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "zeile.mit" to "Starke Bewegung, {0}× üblich. Mögliche Ursache: {1}",
        "zeile.ohne" to "Starke Bewegung, {0}× üblich. Keine passende Meldung gefunden.",
        "zeile.mehr" to "{0} und {1} weitere",
        "art.MELDUNG_WICHTIG" to "Wichtige Meldung",
        "art.MELDUNG" to "Meldung",
        "blatt.titel" to "Warum bewegt sich die Aktie",
        "blatt.kopf" to "Der Kurs bewegte sich um {0} am {1}. Das ist das {2}-Fache der üblichen Tagesschwankung von {3}.",
        "blatt.liste" to "Mögliche Ursachen, nach Rang:",
        "blatt.keine" to "Zu diesem Tag liegt keine passende Meldung vor. Geprüft wurden Quartalszahlen, 8-K-Meldungen, Analystenänderungen, Meldungen von Großaktionären und Schlagzeilen.",
        "blatt.tag0" to "am selben Handelstag",
        "blatt.tag1" to "am Vortag",
        "blatt.regel" to "Üblich ist die Standardabweichung der Tagesveränderungen der letzten 60 Handelstage. Ab dem 2,5-Fachen und mindestens 1 % gilt eine Bewegung als stark.\n\nAls Ursache zählt, was am selben Handelstag oder bei Meldungen ohne Uhrzeit am Vortag öffentlich wurde. Schlagzeilen zählen am selben Handelstag, nach Börsenschluss in New York am nächsten. Spätere Meldungen und Analystenänderungen gegen die Richtung der Bewegung zählen nicht.\n\nRang: Quartalszahlen, Übernahmen, 8-K-Warnzeichen, Analystenänderungen, Großaktionäre, wichtige Schlagzeilen, übrige Schlagzeilen. Bei gleichem Rang gewinnt der selbe Handelstag, dann die höhere Punktzahl der Schlagzeile.\n\nZeitliche Nähe belegt keine Ursache.",
    )

    private val EN = mapOf(
        "zeile.mit" to "Strong move, {0}× usual. Possible cause: {1}",
        "zeile.ohne" to "Strong move, {0}× usual. No matching news found.",
        "zeile.mehr" to "{0} and {1} more",
        "art.MELDUNG_WICHTIG" to "Important news",
        "art.MELDUNG" to "News",
        "blatt.titel" to "Why is the stock moving",
        "blatt.kopf" to "The price moved {0} on {1}. That is {2} times the usual daily swing of {3}.",
        "blatt.liste" to "Possible causes, by rank:",
        "blatt.keine" to "No matching news exists for this day. Checked were earnings, 8-K filings, analyst changes, large holder filings and headlines.",
        "blatt.tag0" to "on the same trading day",
        "blatt.tag1" to "the day before",
        "blatt.regel" to "The usual swing is the standard deviation of the daily changes over the last 60 trading days. From 2.5 times that and at least 1% a move counts as strong.\n\nA cause counts if it became public on the same trading day, or the day before for items without a time of day. Headlines count on the same trading day, after the close in New York on the next one. Later items and analyst changes against the direction of the move do not count.\n\nRank: earnings, takeovers, 8-K warning signs, analyst changes, large holders, important headlines, other headlines. At equal rank the same trading day wins, then the higher headline score.\n\nBeing close in time does not prove a cause.",
    )
}
