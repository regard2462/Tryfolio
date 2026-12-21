package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the corrections from round 6 of the user test (0.81). One key per text, placeholders {0}, {1};
// the test compares both languages.
internal object Runde6Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "bestens.abw" to "Ausführung zum Kurs im Moment der Order, er kann leicht abweichen",
        "steuer.ohneFrei" to "{0} auf langfristige Gewinne, kein Freibetrag",
        "steuer.ohneFreiUS" to "{0} auf langfristige Gewinne, der Höchstsatz (je nach Einkommen 0, 15 oder 20 %), kein Freibetrag",
        "sort.nach" to "Sortiert nach {0}",
        // Politicians: trading day against filing day
        "mt.titel" to "Nachbilden nach der Meldung",
        "mt.handel" to "Ab Handelstag",
        "mt.melde" to "Ab Meldetag",
        "mt.abstand" to "Abstand",
        "mt.punkte" to "{0} Pkt.",
        "mt.erkl" to "Seit {0}. Ab Meldetag heißt: Kauf und Verkauf erst am Tag der Meldung. Je kleiner der Abstand, desto besser lässt sich das Depot nach der Meldung nachbilden.",
        // Amount booked in euros, converted in the display
        "rot.bias" to "Rückschau: Die Werte stehen erst heute fest, das Ergebnis fällt dadurch zu gut aus. Kein Plan für die Zukunft.",
        "stufen.neu" to "Neue Einträge geladen, antippen zum Anzeigen",
        "haus.duenn" to "unter {0}, ohne Rang",
        "ak.quelle" to "Nur Werte aus Depot und Watchlist, nicht der ganze Markt. Kontrakte weiter als 50 % vom Kurs entfernt fehlen.",
        "risiko.verkauf" to "Hebelprodukte können zum Totalverlust des Einsatzes führen. Die Kosten dieses Verkaufs stehen in dieser Übersicht.",
        "fifo.zeile" to "Reihenfolge",
        "fifo.wert" to "Älteste zuerst (FIFO)",
        "fifo.hint" to "Bei einem Teilverkauf ändert sich der Kaufkurs des Rests",
        "nach.gebuehr" to "Die Gebühren sind {0} des Betrags. Bei kleinen Beträgen fressen feste Gebühren viel auf. Weniger Werte oder ein größerer Betrag helfen.",
        "steuer.topf" to "Nur Aktien. Der Handelskalender zählt alle Geschäfte. Derivate und Devisen stehen in anderen Töpfen.",
        "steuer.hinweise" to "Hinweise zur Steuerberechnung",
        // Links on events of a stock
        "ev.ir" to "Zur Übertragung (Investor-Relations-Seite)",
        "ev.firma" to "Zur Firmenwebseite, dort die Übertragung suchen",
        "ev.sec" to "Meldungen der Firma bei der SEC",
        "gebucht" to "In Euro gebucht: {0}, umgerechnet zum Kurs des Buchungstags",
        // 402: return figures measure different things
        "rendite.unter" to "Die Renditen im Depot messen Verschiedenes: Startseite die Bewegung von heute, Analytics das Ergebnis gegen den Kaufpreis der offenen Positionen, Depotverlauf und Rendite die zeitgewichteten Kurse der Wertpapiere ohne Cash.",
        "ergebnis.einstand" to "gegen den Kaufpreis",
    )

    private val EN = mapOf(
        "bestens.abw" to "Executed at the price at the moment of the order, it can differ slightly",
        "steuer.ohneFrei" to "{0} on long term gains, no allowance",
        "steuer.ohneFreiUS" to "{0} on long term gains, the top rate (0, 15 or 20 % depending on income), no allowance",
        "sort.nach" to "Sorted by {0}",
        "mt.titel" to "Copying after the filing",
        "mt.handel" to "From trade date",
        "mt.melde" to "From filing date",
        "mt.abstand" to "Gap",
        "mt.punkte" to "{0} pts",
        "mt.erkl" to "Since {0}. From filing date means buying and selling only on the day of the filing. The smaller the gap, the better the portfolio can be copied after the filing.",
        "rot.bias" to "Hindsight: the stocks are only known today, so the result is too good. Not a plan for the future.",
        "stufen.neu" to "New entries loaded, tap to show",
        "haus.duenn" to "under {0}, unranked",
        "ak.quelle" to "Only stocks from your portfolio and watchlist, not the whole market. Contracts more than 50 % away from the price are left out.",
        "risiko.verkauf" to "Leveraged products can lose the whole stake. The costs of this sale are shown in this overview.",
        "fifo.zeile" to "Order of sale",
        "fifo.wert" to "Oldest first (FIFO)",
        "fifo.hint" to "After a partial sale the cost price of the rest changes",
        "nach.gebuehr" to "Fees are {0} of the amount. With small amounts fixed fees eat a lot. Fewer stocks or a larger amount help.",
        "steuer.topf" to "Stocks only. The trading calendar counts all trades. Derivatives and currencies sit in other pots.",
        "steuer.hinweise" to "Notes on the tax calculation",
        "ev.ir" to "To the broadcast (investor relations page)",
        "ev.firma" to "To the company website, look for the broadcast there",
        "ev.sec" to "Company filings at the SEC",
        "gebucht" to "Booked in euros: {0}, converted at the rate of the booking day",
        "rendite.unter" to "The returns in the portfolio measure different things: the home page today's move, Analytics the result against the cost of open positions, portfolio history and returns the time-weighted prices of the securities without cash.",
        "ergebnis.einstand" to "vs. cost basis",
    )
}
