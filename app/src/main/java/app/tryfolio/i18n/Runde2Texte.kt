package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the corrections after the second test round (0.81). One key per text, placeholders {0}, {1}; the test
// compares both languages.
internal object Runde2Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In the chosen language
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Search
        "su.meintest" to "Meintest du",
        // Order window
        "tk.zu" to "Börse zu: Markt-Order erst nach Öffnung. Limit, Stopp und Trailing warten und laufen ab Öffnung um {0} (Ortszeit der Börse).",
        "tk.zuOhne" to "Börse zu: Markt-Order erst nach Öffnung. Limit, Stopp und Trailing warten und laufen ab Öffnung.",
        "tk.zuDerivat" to "Für Hebelprodukte gelten die Handelszeiten der Derivate.",
        "tk.limitHoch" to "Dein Limit liegt {0} über dem Briefkurs. Prüfe den Preis vor dem Absenden.",
        "tk.limitTief" to "Dein Limit liegt {0} unter dem Geldkurs. Prüfe den Preis vor dem Absenden.",
        "tk.limitWartetKauf" to "Dein Limit liegt {0} unter dem Briefkurs. Die Order wird erst ausgeführt, wenn der Kurs auf {1} fällt.",
        "tk.limitWartetVerkauf" to "Dein Limit liegt {0} über dem Geldkurs. Die Order wird erst ausgeführt, wenn der Kurs auf {1} steigt.",
        // Foreign exchange
        "fx.zu" to "Devisenmarkt geschlossen. Handel ab Sonntag 22 Uhr UTC.",
        "fx.entspricht" to "entspricht {0} {1}",
        "fx.haelst" to "Du hältst",
        "fx.gezahlt" to "Dafür gezahlt",
        "fx.tauschKauf" to "Euro gegen {0} tauschen, Kurs in {0} je 1 €",
        "fx.tauschVerkauf" to "{0} gegen Euro tauschen, Kurs in {0} je 1 €",
        // Portfolio history
        "kz.abTagen" to "ab {0} Tagen",
        "dv.wertpapiere" to "Wertpapiere im Depot",
        // Efficient frontier
        "g.kurz" to "Nur {0} von {1} Positionen haben Kurse über den ganzen Zeitraum ({2}). Nötig sind mindestens {3}.",
        "g.nichts" to "Mit diesen Kursen lässt sich keine Effizienzgrenze berechnen.",
        // Portfolio backtest
        "bt.depot" to "Deine heutige Mischung, zurückgerechnet",
        "bt.hinweis" to "Rückrechnung deiner heutigen Mischung über die Kursgeschichte, kein Ergebnis deines Depots.",
        // Analysts
        "an.zielQuelle" to "Aktienseite: Kursziel {0} aus {1} Einschätzungen. Diese Tabelle: Mittel der letzten Urteile von {2} Häusern mit Kursziel.",
        "an.zielHaeuser" to "Kursziel im Schnitt aus den letzten Urteilen von {0} Häusern mit Kursziel.",
        "an.kursziel" to "Mittleres Kursziel der Analysten {0}",
        "an.zahl" to "{0} Einschätzungen",
        "an.zahl1" to "1 Einschätzung",
        "an.zielkurz" to "Kursziel {0}",
        "an.q.quelle" to "Quelle {0}",
        "an.q.analysten" to "{0} Analysten",
        "an.q.analyst1" to "1 Analyst",
        "an.q.haeuser" to "{0} Häuser",
        "an.q.haus1" to "1 Haus",
        "an.q.stand" to "Stand {0}",
        "an.q.aus" to "aus {0} Häusern",
        // Note
        "nz.ort" to "Bleibt bei diesem Wert. Eine Notiz zu einer einzelnen Order steht im Orderfenster.",
        // Bell
        "al.weitere" to "Mitteilungen",
        // Options
        "op.liste" to "Optionsscheine kaufen und verkaufen",
        "op.maxpain" to "Kurs, bei dem die Optionen dieses Verfalls insgesamt am wenigsten wert wären.",
        "op.seite" to "Gekauft oder verkauft: Der letzte Preis lag nahe am Brief- oder am Geldkurs. Dazwischen bleibt die Seite unklar.",
        "op.tief" to "tief im Geld, eher kein Richtungssignal",
        // Access credentials
        "zg.frei" to "Alles hier ist freiwillig. Die App läuft ohne.",
        // Copytrading
        "cp.invZeile" to "{0}  {2} Positionen  {3}",
        "cp.seit" to "Gemeldetes Depot seit {0}",
    )

    private val EN = mapOf(
        "su.meintest" to "Did you mean",
        "tk.zu" to "Market closed: market orders only after the open. Limit, stop and trailing orders wait and run from the open at {0} (exchange local time).",
        "tk.zuOhne" to "Market closed: market orders only after the open. Limit, stop and trailing orders wait and run from the open.",
        "tk.zuDerivat" to "Leveraged products follow the trading hours of derivatives.",
        "tk.limitHoch" to "Your limit is {0} above the ask price. Check the price before you send.",
        "tk.limitTief" to "Your limit is {0} below the bid price. Check the price before you send.",
        "tk.limitWartetKauf" to "Your limit is {0} below the ask price. The order only fills once the price falls to {1}.",
        "tk.limitWartetVerkauf" to "Your limit is {0} above the bid price. The order only fills once the price rises to {1}.",
        "fx.zu" to "Currency market closed. Trading resumes Sunday 22:00 UTC.",
        "fx.entspricht" to "equals {0} {1}",
        "fx.haelst" to "You hold",
        "fx.gezahlt" to "Paid for it",
        "fx.tauschKauf" to "Swap euros for {0}, rate in {0} per €1",
        "fx.tauschVerkauf" to "Swap {0} for euros, rate in {0} per €1",
        "kz.abTagen" to "from {0} days",
        "dv.wertpapiere" to "Securities in your portfolio",
        "g.kurz" to "Only {0} of {1} positions have prices over the whole period ({2}). At least {3} are needed.",
        "g.nichts" to "No efficient frontier can be computed from these prices.",
        "bt.depot" to "Your current mix, calculated back",
        "bt.hinweis" to "Your current mix calculated back over price history, not a result of your portfolio.",
        "an.zielQuelle" to "Stock page: target {0} from {1} estimates. This table: average of the latest ratings of {2} firms with a target.",
        "an.zielHaeuser" to "Average target from the latest ratings of {0} firms with a target.",
        "an.kursziel" to "Mean analyst target {0}",
        "an.zahl" to "{0} estimates",
        "an.zahl1" to "1 estimate",
        "an.zielkurz" to "Target {0}",
        "an.q.quelle" to "Source {0}",
        "an.q.analysten" to "{0} analysts",
        "an.q.analyst1" to "1 analyst",
        "an.q.haeuser" to "{0} firms",
        "an.q.haus1" to "1 firm",
        "an.q.stand" to "As of {0}",
        "an.q.aus" to "from {0} firms",
        "nz.ort" to "Stays with this security. A note on a single order goes in the order window.",
        "al.weitere" to "Alerts",
        "op.liste" to "Buy and sell warrants",
        "op.maxpain" to "Price at which the options of this expiry would be worth the least in total.",
        "op.seite" to "Bought or sold: the last price was near the ask or near the bid. In between the side stays unclear.",
        "op.tief" to "deep in the money, rarely a directional bet",
        "zg.frei" to "Everything here is optional. The app works without it.",
        "cp.invZeile" to "{0}  {2} positions  {3}",
        "cp.seit" to "Reported portfolio since {0}",
    )
}
