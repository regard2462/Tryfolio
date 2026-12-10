package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 07.12.2026 (0.88): EIA-Lager nach Kalenderwoche, Hinweis im Erklaer-Blatt, Abweichungsmarke zwischen eigenem Import (FMP, EODHD)
// und SEC. Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht die Schluessel beider Sprachen.
internal object Basis0712Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Lager der EIA: Stand und Schnitt mit Kalenderwoche
        "lager.stand" to "Stand {0}, KW {1}: {2}",
        "lager.schnitt" to "Schnitt der Vorjahre, gleiche KW: {0}",
        // Erklaer-Blatt
        "erk.hinweis" to "Erklärt die gezeigten Zahlen. Keine Anlageberatung.",
        // Abweichungsmarke
        "abw.marke" to "SEC weicht ab",
        "abw.eigen" to "Eigener Import",
        "abw.sec" to "SEC",
        "abw.diff" to "Abstand zum SEC-Wert {0}. Gleiche Periode, gleiche Währung.",
        "abw.neu" to "Die SEC nennt diese Periode in einer späteren Meldung mit anderem Wert. Verglichen wird mit der zuerst eingereichten Fassung.",
    )

    private val EN = mapOf(
        "lager.stand" to "As of {0}, week {1}: {2}",
        "lager.schnitt" to "Average of earlier years, same week: {0}",
        "erk.hinweis" to "Explains the figures shown. Not investment advice.",
        "abw.marke" to "SEC differs",
        "abw.eigen" to "Your import",
        "abw.sec" to "SEC",
        "abw.diff" to "{0} away from the SEC value. Same period, same currency.",
        "abw.neu" to "The SEC reports this period again with another value in a later filing. The comparison uses the first filing.",
    )
}
