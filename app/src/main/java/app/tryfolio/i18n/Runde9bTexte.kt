package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 9b (Analytics, Werkzeuge, Aktienfinder). Ein Schluessel je Text, Platzhalter {0}, {1};
// der Test vergleicht beide Sprachen. Unbekannte Schluessel ergeben "".
internal object Runde9bTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "dv.tagGanz" to "Ganzer Tag",
        "dv.tagKauf" to "Ganzer Tag ab Kaufkurs",
        "dv.bewegungenKauf" to "Tage mit Kauf rechnen ab dem Kaufkurs, die Kurve oben ab ihrem ersten Kurs danach.",
        "vk.ohneVerlust" to "Ohne Verlust gibt es keinen Gewinnfaktor und kein schlechtestes Geschäft.",
        "vk.ab" to "Trefferquote und Gewinnfaktor erscheinen ab {0} Verkäufen, bisher {1}.",
        "tage.unter" to "unter 1 Tag",
        "gap.gleich" to "Gleichauf mit dem Index",
        "anteil.netto" to "Anteile gerechnet auf die Summe der Beträge, verkaufte Optionen zählen negativ.",
        "or.nurDollar" to "Ausführen geht nur bei Werten in Dollar mit Optionen an der US-Börse.",
        "ap.haeufigKurz" to "{0} Orders seit dem ersten Geschäft",
        "ap.haltKurz" to "Im Median unter 1 Tag bei {0} Verkäufen",
        "um.rahmenMit" to "im Rahmen, wird mit umgeschichtet",
        "div.GLEICH" to "Alle Positionen sind gleich groß gesetzt.",
        "div.RISIKO" to "Jede Position trägt gleich viel Schwankungsrisiko bei. Ruhige Werte bekommen mehr Gewicht.",
        "div.LAENDER" to "Jedes Land soll möglichst seinem Anteil am Welt-BIP entsprechen. Positionen aus zu stark vertretenen Ländern wiegen weniger.",
        "div.BRANCHEN" to "Jede Branche bekommt gleich viel, die Positionen einer Branche teilen sich ihren Anteil.",
        "div.MAX5" to "Keine Position über 5 %, der Überschuss geht anteilig an die übrigen.",
        "div.MAX10" to "Keine Position über 10 %, der Überschuss geht anteilig an die übrigen.",
        "div.MAX20" to "Keine Position über 20 %, der Überschuss geht anteilig an die übrigen.",
        "ziele.gespeichert" to "Ziele gespeichert.",
        "ziele.geloescht" to "Gespeicherte Ziele gelöscht.",
        "ziele.loeschen" to "Gespeicherte Ziele löschen",
        "crash.ohneOption" to "Verkaufte Optionen ({0} des Depots) sind nicht eingerechnet.",
        "test.ohneDerivate" to "Derivate und verkaufte Optionen gehen nicht ins Testdepot.",
        "sz.beitrag" to "Beitrag zum Depot {0}",
        "rich.ZINS.1" to "lief bisher mit den Zinsen",
        "rich.ZINS.-1" to "lief bisher gegen die Zinsen",
        "rich.DOLLAR.1" to "lief bisher mit dem Dollar",
        "rich.DOLLAR.-1" to "lief bisher gegen den Dollar",
        "div.rendite.vor" to "vor Steuern",
        "div.imMonat" to "Zahlungen im {0}",
        "faktor.unsicher" to "Die Zerlegung ist hier ungenau: Das Modell erklärt wenig, oder Faktorgewichte (Ladungen) und Spannen sind sehr groß. Zahlen nicht wörtlich nehmen.",
        "cash.frei" to "Frei {0}",
    )

    private val EN = mapOf(
        "dv.tagGanz" to "Whole day",
        "dv.tagKauf" to "Whole day from purchase price",
        "dv.bewegungenKauf" to "Days with a purchase count from the purchase price, the curve above from its first price after that.",
        "vk.ohneVerlust" to "Without a loss there is no profit factor and no worst trade.",
        "vk.ab" to "Hit rate and profit factor appear from {0} sales, so far {1}.",
        "tage.unter" to "under 1 day",
        "gap.gleich" to "On par with the index",
        "anteil.netto" to "Shares are based on the sum of the amounts, sold options count as negative.",
        "or.nurDollar" to "Execute works only for securities in dollars with options on the US exchange.",
        "ap.haeufigKurz" to "{0} orders since the first trade",
        "ap.haltKurz" to "Median under 1 day over {0} sales",
        "um.rahmenMit" to "within range, rebalanced along",
        "div.GLEICH" to "All positions are set to the same size.",
        "div.RISIKO" to "Each position adds the same amount of volatility risk, calm holdings get more weight.",
        "div.LAENDER" to "Each country should match its share of world GDP as closely as possible. Positions from over-represented countries weigh less.",
        "div.BRANCHEN" to "Each sector gets the same amount, the positions of a sector share it.",
        "div.MAX5" to "No position above 5%, the excess goes proportionally to the others.",
        "div.MAX10" to "No position above 10%, the excess goes proportionally to the others.",
        "div.MAX20" to "No position above 20%, the excess goes proportionally to the others.",
        "ziele.gespeichert" to "Targets saved.",
        "ziele.geloescht" to "Saved targets deleted.",
        "ziele.loeschen" to "Delete saved targets",
        "crash.ohneOption" to "Sold options ({0} of the portfolio) are not included.",
        "test.ohneDerivate" to "Derivatives and sold options are not carried into the test portfolio.",
        "sz.beitrag" to "Contribution to the portfolio {0}",
        "rich.ZINS.1" to "has moved with rates",
        "rich.ZINS.-1" to "has moved against rates",
        "rich.DOLLAR.1" to "has moved with the dollar",
        "rich.DOLLAR.-1" to "has moved against the dollar",
        "div.rendite.vor" to "before tax",
        "div.imMonat" to "Payments in {0}",
        "faktor.unsicher" to "The breakdown is imprecise here: The model explains little, or loadings and ranges are very large. Do not take single figures literally.",
        "cash.frei" to "Free {0}",
    )
}
