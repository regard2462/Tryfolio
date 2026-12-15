package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Zusätze 0.83 auf der Wertpapierseite (Indexzugehörigkeit in der Historie).
// Ein Schlüssel je Text, Platzhalter {0}, {1}.
internal object Zusatz083Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "idx.auf" to "Aufnahme in den {0}",
        "idx.weg" to "Aus dem {0} gestrichen",
        "idx.erkl" to "Der {0} nimmt Firmen nach festen Regeln auf und streicht sie wieder. Das Datum stammt aus der Quelle am Seitenende. Nicht belegte Zeiträume fehlen.",
        "idx.quelleSp500" to "S&P-500-Mitgliederliste (MIT-Lizenz)",
        "idx.quelleNdx" to "Nasdaq-100-Mitgliederliste (MIT-Lizenz)",
    )

    private val EN = mapOf(
        "idx.auf" to "Added to the {0}",
        "idx.weg" to "Removed from the {0}",
        "idx.erkl" to "The {0} adds and removes companies by fixed rules. The date comes from the source at the end of the page. Periods without evidence are missing.",
        "idx.quelleSp500" to "S&P 500 constituent list (MIT license)",
        "idx.quelleNdx" to "Nasdaq-100 constituent list (MIT license)",
    )
}
