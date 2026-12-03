package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen nach der vierten Testrunde (0.81). Ein Schlüssel je Text, Platzhalter {0}, {1}, {2}; der Test vergleicht beide
// Sprachen.
internal object Runde4Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "af.ohneLeer" to "Keine Antwort, meist fehlt die Verbindung.",
        "fw.na" to "Fairer Wert (Wachstumsrechnung) nicht aussagekräftig: Modellwert mehr als fünfmal so hoch oder niedrig wie der Kurs",
        "in.unplausibel" to "Angabe der Meldung, unplausibel",
        "tr.reserviert" to "Reserviert für offene Orders: {0}",
        "dv.keineZahler" to "Keine Position zahlt Dividende.",
        "fx.erhaeltst" to "Du erhältst",
        "fx.gibstAb" to "Du gibst ab",
        "fx.zahlst" to "Du zahlst",
        "fx.bekommst" to "Du bekommst",
        "fx.getauscht" to "Getauscht: {0} gegen {1}, Kurs {2}",
        "fx.einstand" to "Kurs beim Kauf",
        "ord.hinweisOffen" to "Sie steht unter Orders.",
        "ord.hinweisZu" to "Sie wird erst bei offener Börse ausgeführt und steht unter Orders.",
        "hm.sonstigeN" to "Sonstige ({0} Werte)",
        "hm.sonstige" to "Sonstige",
        "hm.standNport" to "Bestand laut SEC N-PORT, Stand {0}",
        "hm.kopf" to "Größte Bestandteile",
        "hm.gross" to "Heatmap vergrößern",
        "hm.nurZehn" to "Die Quelle nennt nur die zehn größten Positionen, der Rest steht als Sonstige.",
        "hm.info" to "{0}, {1} des Fonds, Tagesänderung {2}",
        "hm.infoOhne" to "{0}, {1} des Fonds, kein Kurs bekannt",
        "hm.titelGross" to "Bestandteile",
    )

    private val EN = mapOf(
        "af.ohneLeer" to "No response, usually the connection is missing.",
        "fw.na" to "Fair value (growth model) not meaningful: model value more than five times above or below the price",
        "in.unplausibel" to "Figure from the filing, implausible",
        "tr.reserviert" to "Reserved for open orders: {0}",
        "dv.keineZahler" to "None of your positions pays dividends.",
        "fx.erhaeltst" to "You receive",
        "fx.gibstAb" to "You give",
        "fx.zahlst" to "You pay",
        "fx.bekommst" to "You get",
        "fx.getauscht" to "Swapped: {0} for {1}, rate {2}",
        "fx.einstand" to "Rate at purchase",
        "ord.hinweisOffen" to "It is listed under Orders.",
        "ord.hinweisZu" to "It only runs while the exchange is open and is listed under Orders.",
        "hm.sonstigeN" to "Other ({0} holdings)",
        "hm.sonstige" to "Other",
        "hm.standNport" to "Holdings per SEC N-PORT, as of {0}",
        "hm.kopf" to "Largest holdings",
        "hm.gross" to "Enlarge heatmap",
        "hm.nurZehn" to "The source lists only the ten largest positions, the rest is shown as Other.",
        "hm.info" to "{0}, {1} of the fund, daily change {2}",
        "hm.infoOhne" to "{0}, {1} of the fund, no price known",
        "hm.titelGross" to "Holdings",
    )
}
