package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 13, Teil b. Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Runde13bTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "rs.zurueck" to "Dein Depot: heutige Mischung, über den Zeitraum zurückgerechnet",
        "or.mittelkurs" to "Mittelkurs, Kauf zum Briefkurs",
        "faktor.unbrauchbar" to "Zu ungenau für eine Zerlegung: Das Modell erklärt nur {0} der Schwankung, und die Faktorgewichte (Ladungen) fallen unplausibel groß aus. Darum fehlen hier Zahlen.",
    )

    private val EN = mapOf(
        "rs.zurueck" to "Your portfolio: today's mix, calculated back over the period",
        "or.mittelkurs" to "Mid price, buying at the ask",
        "faktor.unbrauchbar" to "Too imprecise for a breakdown: the model explains only {0} of the swings, and the loadings come out implausibly large. That is why no figures are shown.",
    )
}
