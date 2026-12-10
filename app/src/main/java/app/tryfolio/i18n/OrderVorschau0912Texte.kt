package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 09.12.2026 (0.88): Vorher-Nachher-Zeilen in der Uebersicht des Orderblatts. Ein Schluessel je Text,
// Platzhalter {0}, {1}; der Test vergleicht die Schluessel beider Sprachen.
internal object OrderVorschau0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "wechsel" to "{0} → {1}",
        "rechnet" to "wird gerechnet",
        "gew" to "Anteil am Depot",
        "gew.klumpen" to "Anteil am Depot (Klumpen ab {0})",
        "gew.info" to "Anteil der Position an Wertpapieren plus Guthaben, vor und nach der Order. Die Gebühr ist eingerechnet. Ab 15 % gilt eine Position als Klumpen: Fällt der Wert, trifft es das Depot stark.",
        "div" to "Dividendenrendite des Depots",
        "div.info" to "Rendite der Aktien und ETFs im Depot, nach Wert gewichtet, vor und nach der Order. Der Wert rechnet wie auf seiner Seite. Anleihen, Krypto und Rohstoffe zählen nicht.",
        "branche" to "Branche",
        "land" to "Land",
        "branche.name" to "Branche {0}",
        "branche.groesste" to "Größte Branche {0}",
        "land.name" to "Land {0}",
        "land.groesste" to "Größtes Land {0}",
        "gr.ohneBestand" to "Nur Direktpositionen und ETFs mit Bestandsliste",
        "gr.info" to "Anteil am Depot (Wertpapiere plus Guthaben) nach der Durchschau: ETFs zählen mit ihren Bestandteilen. Genannt wird die Gruppe des Werts und die größte Gruppe, wenn sie sich ändert.",
        "klumpen" to "Klumpen: {0}",
        "klumpen.info" to "Die Position kommt mit ETF-Anteilen auf einen großen Teil der Wertpapiere. Fällt der Wert stark, trifft es das Depot deutlich.",
        "gewinn" to "Gewinn (geschätzt)",
        "verlust" to "Verlust (geschätzt)",
        "steuer" to "Steuer (geschätzt)",
        "verkauf.infoOrder" to "Geschätzt zum Kurs deiner Order (Limit oder Stopp), gegen den Kaufpreis der verkauften Stücke, mit Sparerpauschbetrag und Verlusttopf wie bei der Ausführung. Der Kurs der Ausführung kann abweichen.",
        "verkauf.info" to "Geschätzt zum aktuellen Kurs, gegen den Kaufpreis der verkauften Stücke, mit Sparerpauschbetrag und Verlusttopf wie bei der Ausführung. Der Kurs der Ausführung kann abweichen.",
    )

    private val EN = mapOf(
        "wechsel" to "{0} → {1}",
        "rechnet" to "calculating",
        "gew" to "Share of portfolio",
        "gew.klumpen" to "Share of portfolio (cluster from {0})",
        "gew.info" to "Share of the position in securities plus cash, before and after the order. The fee is included. From 15 % a position counts as a cluster: If it falls, the portfolio takes a big hit.",
        "div" to "Portfolio dividend yield",
        "div.info" to "Yield of the stocks and ETFs in the portfolio, weighted by value, before and after the order. The holding is calculated as on its own page. Bonds, crypto and commodities do not count.",
        "branche" to "Sector",
        "land" to "Country",
        "branche.name" to "Sector {0}",
        "branche.groesste" to "Largest sector {0}",
        "land.name" to "Country {0}",
        "land.groesste" to "Largest country {0}",
        "gr.ohneBestand" to "Direct holdings and ETFs with a holdings list only",
        "gr.info" to "Share of the portfolio (securities plus cash) after look-through: ETFs count with their constituents. The holding's group and the largest group are named if they change.",
        "klumpen" to "Cluster: {0}",
        "klumpen.info" to "With its ETF shares the position makes up a large part of the securities. If it falls sharply, the portfolio takes a clear hit.",
        "gewinn" to "Gain (estimated)",
        "verlust" to "Loss (estimated)",
        "steuer" to "Tax (estimated)",
        "verkauf.infoOrder" to "Estimated at the price of your order (limit or stop), against the purchase price of the shares sold, with the saver's allowance and loss pot as at execution. The execution price can differ.",
        "verkauf.info" to "Estimated at the current price, against the purchase price of the shares sold, with the saver's allowance and loss pot as at execution. The execution price can differ.",
    )
}
