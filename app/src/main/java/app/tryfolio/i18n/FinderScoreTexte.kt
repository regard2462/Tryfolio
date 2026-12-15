package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der weiteren Scores im Aktienfinder: Sortierungen, Warnzeichen mit Abzug, Suche nach einer einzelnen Aktie.
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object FinderScoreTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: Scores090Texte.text(deutsch, key).ifEmpty { return "" }
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "sort.PIOTROSKI" to "Bilanzstärke (Piotroski)",
        "sort.ALTMAN" to "Pleiterisiko (Altman)",
        "sort.BENEISH" to "Bilanzmanipulation (Beneish)",
        "sort.LEVERMANN" to "Levermann-Punkte",
        "sort.MODELLE" to "Abstand zum Fairwert (Bewertungsmodelle)",
        "sort.WAAGE" to "Waage aus Kennzahlen, ohne News (mehr Positives oben)",
        "wert.PIOTROSKI" to "Piotroski {0} von 9",
        "wert.ALTMAN" to "Altman {0} ({1})",
        "wert.BENEISH" to "Beneish {0}",
        "wert.LEVERMANN" to "Levermann {0}",
        "wert.WAAGE" to "Waage aus Kennzahlen: {0}",
        "wert.MODELLE.unter" to "Kurs {0} unter dem Median der Modelle",
        "wert.MODELLE.ueber" to "Kurs {0} über dem Median der Modelle",
        "wert.MODELLE.vereinfacht" to "(vereinfacht)",
        "filter" to "Warnzeichen ausblenden",
        "warn.zeile" to "Warnzeichen: {0}",
        "warn.ALTMAN" to "Altman",
        "warn.BENEISH" to "Beneish",
        "warn.PIOTROSKI" to "Piotroski",
        "warn.ALTMAN.text" to "Altman (Pleiterisiko): Die Bilanz liegt im Krisenbereich. Die Zahlen ähneln denen von Firmen, die später pleitegingen.",
        "warn.BENEISH.text" to "Beneish (Bilanzmanipulation): Die Bilanzzahlen ähneln denen von Firmen mit geschönten Gewinnen (Wert {0}, Schwelle {1}). Ein Hinweis, kein Befund.",
        "warn.PIOTROSKI.text" to "Piotroski (Bilanzstärke): Nur {0} von 9 Punkten.",
        "abzug.zeile" to "Punktzahl {0} statt {1}: Abzug von {2} Punkten für Warnzeichen",
        "abzug.regel" to "Warnzeichen kosten Punkte: 15 bei Altman im Krisenbereich, 15 bei Beneish über der Schwelle, 10 bei Piotroski mit höchstens 3 von 9 Punkten, zusammen höchstens 30. So stehen gewarnte Werte nicht oben. Ohne bekannte Branche gibt es keinen Abzug.",
        "warn.beschreibung" to "Warnzeichen, antippen für die Erklärung",
        "such.titel" to "Einzelne Aktie prüfen",
        "such.platzhalter" to "Name, Kürzel oder ISIN",
        "such.laedt" to "Lädt Kennzahlen",
        "such.keine" to "Keine Aktie gefunden",
        "such.keineDaten" to "Zu dieser Aktie liegen keine Kennzahlen vor",
        "such.bezug" to "Punktzahl im Vergleich mit {0}",
        "such.punkte" to "Punktzahl {0}",
        "such.keineWarnung" to "Keine Warnzeichen",
        "such.entfernen" to "Suche löschen",
    )

    private val EN = mapOf(
        "sort.PIOTROSKI" to "Balance sheet strength (Piotroski)",
        "sort.ALTMAN" to "Bankruptcy risk (Altman)",
        "sort.BENEISH" to "Accounting manipulation (Beneish)",
        "sort.LEVERMANN" to "Levermann points",
        "sort.MODELLE" to "Gap to fair value (valuation models)",
        "sort.WAAGE" to "Net score from key figures, without news (more positives first)",
        "wert.PIOTROSKI" to "Piotroski {0} of 9",
        "wert.ALTMAN" to "Altman {0} ({1})",
        "wert.BENEISH" to "Beneish {0}",
        "wert.LEVERMANN" to "Levermann {0}",
        "wert.WAAGE" to "Net score from key figures: {0}",
        "wert.MODELLE.unter" to "Price {0} below the median of the models",
        "wert.MODELLE.ueber" to "Price {0} above the median of the models",
        "wert.MODELLE.vereinfacht" to "(simplified)",
        "filter" to "Hide warning signs",
        "warn.zeile" to "Warning signs: {0}",
        "warn.ALTMAN" to "Altman",
        "warn.BENEISH" to "Beneish",
        "warn.PIOTROSKI" to "Piotroski",
        "warn.ALTMAN.text" to "Altman (bankruptcy risk): The balance sheet is in the distress zone. The figures resemble those of firms that later went bankrupt.",
        "warn.BENEISH.text" to "Beneish (accounting manipulation): The accounting figures resemble those of firms with flattered profits (value {0}, threshold {1}). A hint, not a finding.",
        "warn.PIOTROSKI.text" to "Piotroski (balance sheet strength): Only {0} of 9 points.",
        "abzug.zeile" to "Score {0} instead of {1}: {2} points deducted for warning signs",
        "abzug.regel" to "Warning signs cost points: 15 for Altman in the distress zone, 15 for Beneish above the threshold, 10 for Piotroski with at most 3 of 9 points, 30 at most in total. This keeps warned stocks from ranking at the top. Without a known industry there is no deduction.",
        "warn.beschreibung" to "Warning signs, tap for the explanation",
        "such.titel" to "Check a single stock",
        "such.platzhalter" to "Name, ticker or ISIN",
        "such.laedt" to "Loading figures",
        "such.keine" to "No stock found",
        "such.keineDaten" to "No figures available for this stock",
        "such.bezug" to "Score compared with {0}",
        "such.punkte" to "Score {0}",
        "such.keineWarnung" to "No warning signs",
        "such.entfernen" to "Clear search",
    )
}
