package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 7 des Nutzertests (0.81): Heatmap von ETFs und Indizes, Notiz im Chart. Ein Schluessel je Text,
// Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Runde7Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Quelle und Stand an jeder Karte
        "hm.quelleYahoo" to "Größte Positionen laut Yahoo Finance, Kurse vom {0}",
        "hm.quelleIndex" to "Bestandteile laut Katalog der App, Kurse von Yahoo Finance vom {0}",
        "hm.flaecheFonds" to "Fläche: Anteil am Fonds",
        "hm.flaecheIndex" to "Fläche: Gewicht im Index",
        "hm.legendeGrau" to "Grau: kein Kurs",
        // Antippen von Kacheln
        "hm.sucht" to "{0} wird gesucht",
        "hm.keinWert" to "{0}, {1} des Fonds, kein handelbarer Wert gefunden",
        "hm.nurZehnUs" to "Die Quelle nennt nur die zehn größten Positionen. Eine vollständige Meldung bei der SEC lag für diesen Fonds nicht vor oder war nicht abrufbar.",
        "hm.nurZehnWelt" to "Die Quelle nennt nur die zehn größten Positionen. Fonds außerhalb der USA melden ihren Bestand nicht an die SEC. Die vollständige Liste liegt nur beim Anbieter.",
        // Sonstige
        "hm.sonstigeSumme" to "{0} Positionen, zusammen {1}",
        "hm.sonstigeRest" to "Dazu kommen {0} in Bargeld, Anleihen, Derivaten und Sonstigem",
        // Notiz im Erweiterten Chart
        "nt.hinweis" to "Text der Notiz",
    )

    private val EN = mapOf(
        "hm.quelleYahoo" to "Largest holdings per Yahoo Finance, prices of {0}",
        "hm.quelleIndex" to "Constituents per the app catalog, prices from Yahoo Finance of {0}",
        "hm.flaecheFonds" to "Area: share of the fund",
        "hm.flaecheIndex" to "Area: weight in the index",
        "hm.legendeGrau" to "Grey: no price",
        "hm.sucht" to "Looking for {0}",
        "hm.keinWert" to "{0}, {1} of the fund, no tradable security found",
        "hm.nurZehnUs" to "The source lists only the ten largest holdings. A complete filing at the SEC was not available for this fund or could not be retrieved.",
        "hm.nurZehnWelt" to "The source lists only the ten largest holdings. Funds outside the US do not file their holdings with the SEC. The full list is only available from the provider.",
        "hm.sonstigeSumme" to "{0} holdings, together {1}",
        "hm.sonstigeRest" to "In addition {0} in cash, bonds, derivatives and other assets",
        "nt.hinweis" to "Text of the note",
    )
}
