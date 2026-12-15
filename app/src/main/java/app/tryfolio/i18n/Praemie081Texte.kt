package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des Abschnitts „Gekauft oder verkauft“ in der Karte Optionen (0.81). Ein Schlüssel je Text, Platzhalter {0}, {1};
// der Test vergleicht beide Sprachen.
internal object Praemie081Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Gekauft oder verkauft: Geld in Optionen",
        "stand" to "Stand {0}",
        "calls.gekauft" to "Calls gekauft",
        "puts.gekauft" to "Puts gekauft",
        "keine.kaeufe" to "Keine gekauften Kontrakte erkennbar",
        "calls.verkauft" to "Calls verkauft",
        "puts.verkauft" to "Puts verkauft",
        "verkauf.hinweis" to "Verkäufe zeigen keine Richtung: oft gedeckte Calls, Teil einer Kombination oder das Schließen einer Position.",
        "unklar" to "Nicht zuzuordnen",
        "anteil" to "Bei {0} des Geldes ist erkennbar, ob gekauft oder verkauft wurde",
        "schaetzung" to "Geschätzt: Handel nahe dem Briefkurs gilt als Kauf, nahe dem Geldkurs als Verkauf.",
        "quelle" to "Quelle: Optionskette von Yahoo Finance und Nasdaq",
        "quelleNasdaq" to "Quelle: Optionskette der Nasdaq",
    )

    private val EN = mapOf(
        "titel" to "Bought or sold: money in options",
        "stand" to "As of {0}",
        "calls.gekauft" to "Calls bought",
        "puts.gekauft" to "Puts bought",
        "keine.kaeufe" to "No bought contracts identified",
        "calls.verkauft" to "Calls sold",
        "puts.verkauft" to "Puts sold",
        "verkauf.hinweis" to "Sales show no direction: often covered calls, part of a combination or closing a position.",
        "unklar" to "Not attributable",
        "anteil" to "For {0} of the money it is clear whether it was bought or sold",
        "schaetzung" to "Estimated: trades near the ask count as bought, near the bid as sold.",
        "quelle" to "Source: option chain from Yahoo Finance and Nasdaq",
        "quelleNasdaq" to "Source: option chain from Nasdaq",
    )
}
