package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte des Abschnitts "Mit Kredit und Margin-Call" im Portfolio-Backtest (0.88). Ein Schluessel je Text, Platzhalter {0}, {1};
// der Test vergleicht beide Sprachen.
internal object MarginTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Mit Kredit und Margin-Call",
        "kern.ab" to "Margin-Call ab einem Rückgang des Korbs von",
        "kern.unter" to "vom Einstieg, vor Zinsen. Hebel {0}, Mindestdeckung {1}.",
        "kern.sofort" to "Jeder Rückgang",
        "kern.sofort.unter" to "Die Deckung liegt am Start genau auf der Mindestdeckung von {0}. Hebel {1}.",
        "kern.keinKredit" to "Kein Kredit",
        "kern.keinKredit.unter" to "Bei Hebel 1 gibt es keinen Margin-Call.",
        "kern.unterdeckt" to "Mindestdeckung zu hoch",
        "kern.unterdeckt.unter" to "Bei Hebel {0} startet die Deckung bei {1}, unter der Mindestdeckung von {2}. Der Margin-Call käme am ersten Tag.",
        "info.titel" to "Rückgang bis zum Margin-Call",
        "info" to "Mit Hebel L ist das Vermögen das L-Fache des Eigenkapitals, der Kredit L minus 1. Die Deckung ist Eigenkapital durch Vermögen und startet bei 1 durch L. " +
            "Fällt sie unter die Mindestdeckung m, kommt der Margin-Call. Der Korb darf bis dahin um 1 − (L − 1) / (L × (1 − m)) fallen. " +
            "Beispiel Hebel 2 und m = 25 %: 1 − 1 / 1,5 = 33,3 %. Der Kredit wächst mit dem Zins, deshalb steigt die Schwelle im Lauf der Zeit.",
        "hebel" to "Hebel",
        "deckung" to "Mindestdeckung",
        "zeitraum" to "Im Zeitraum",
        "call" to "Margin-Call",
        "call.kein" to "Keiner",
        "korb" to "Korb seit Einstieg",
        "deckung.tag" to "Deckung an dem Tag",
        "nachschuss" to "Nachschuss zum Ausgleichen",
        "verkauf" to "Oder Zwangsverkauf",
        "weitere" to "Weitere Margin-Calls",
        "total" to "Totalverlust",
        "total.kein" to "Keiner",
        "fehlbetrag" to "Fehlbetrag über das Eigenkapital hinaus",
        "tiefste" to "Tiefste Deckung",
        "tab.mit" to "Mit {0} Hebel",
        "tab.ohne" to "Ohne Hebel",
        "endwert" to "Endwert",
        "rendite" to "Rendite gesamt",
        "cagr" to "Rendite p. a.",
        "sharpe" to "Sharpe-Quote",
        "rueckgang" to "Maximaler Rückgang",
        "zinsen" to "Kreditzinsen",
        "verlauf.titel" to "Eigenkapital im Verlauf",
        "verlauf.unter" to "{0} Hebel gegen ohne Hebel",
        "laedt" to "Zinsreihe wird geladen",
        "zuKurz" to "Für den Margin-Backtest reichen die Kurstage nicht.",
        "hinweis" to "Der Korb ist die gewählte Mischung mit ihrer Umschichtregel, ohne Sparrate und ohne Handelskosten. Der Kredit kostet {1} plus {0} Aufschlag, " +
            "gerechnet in Kalendertagen durch 360. Fällt die Deckung unter die Mindestdeckung, wird so viel zum Schlusskurs verkauft, dass sie wieder genau erreicht ist, ohne Kosten und Steuern. " +
            "Reicht das Vermögen nicht mehr für den Kredit, ist das Eigenkapital verloren. Broker handeln im Tagesverlauf und verlangen oft mehr Puffer, die Rechnung nutzt nur Tagesschlusskurse.",
        "zins.fest" to "Ohne Zinsreihe gilt ein fester Zins von {0}.",
        "zins.USD" to "den Dollar-Tagesgeldsatz (Federal Funds Rate, FRED)",
        "zins.EUR" to "den Euro-Tagesgeldsatz (EONIA, ab 2021 €STR)",
        "zins.andere" to "den Leitzins der Währung {0} (BIZ)",
    )

    private val EN = mapOf(
        "titel" to "On credit with margin call",
        "kern.ab" to "Margin call once the basket has fallen by",
        "kern.unter" to "from entry, before interest. Leverage {0}, minimum margin {1}.",
        "kern.sofort" to "Any decline",
        "kern.sofort.unter" to "The margin ratio starts exactly at the minimum margin of {0}. Leverage {1}.",
        "kern.keinKredit" to "No credit",
        "kern.keinKredit.unter" to "With leverage 1 there is no margin call.",
        "kern.unterdeckt" to "Minimum margin too high",
        "kern.unterdeckt.unter" to "At leverage {0} the margin ratio starts at {1}, below the minimum margin of {2}. The margin call would come on the first day.",
        "info.titel" to "Decline until the margin call",
        "info" to "With leverage L the assets are L times the equity and the loan is L minus 1. The margin ratio is equity divided by assets and starts at 1 divided by L. " +
            "If it falls below the minimum margin m, the margin call comes. Until then the basket may fall by 1 − (L − 1) / (L × (1 − m)). " +
            "Example leverage 2 and m = 25%: 1 − 1 / 1.5 = 33.3%. The loan grows with interest, so the threshold rises over time.",
        "hebel" to "Leverage",
        "deckung" to "Minimum margin",
        "zeitraum" to "In the period",
        "call" to "Margin call",
        "call.kein" to "None",
        "korb" to "Basket since entry",
        "deckung.tag" to "Margin ratio that day",
        "nachschuss" to "Deposit to cure",
        "verkauf" to "Or forced sale",
        "weitere" to "Further margin calls",
        "total" to "Total loss",
        "total.kein" to "None",
        "fehlbetrag" to "Shortfall beyond the equity",
        "tiefste" to "Lowest margin ratio",
        "tab.mit" to "With {0} leverage",
        "tab.ohne" to "Without leverage",
        "endwert" to "End value",
        "rendite" to "Total return",
        "cagr" to "Return p.a.",
        "sharpe" to "Sharpe ratio",
        "rueckgang" to "Maximum drawdown",
        "zinsen" to "Loan interest",
        "verlauf.titel" to "Equity over time",
        "verlauf.unter" to "{0} leverage against none",
        "laedt" to "Loading interest rates",
        "zuKurz" to "Not enough trading days for the margin backtest.",
        "hinweis" to "The basket is the chosen mix with its rebalancing rule, without savings plan and without trading costs. The loan costs {1} plus {0} markup, " +
            "counted in calendar days divided by 360. If the margin ratio falls below the minimum margin, enough is sold at the closing price to reach it exactly again, without costs and taxes. " +
            "If the assets no longer cover the loan, the equity is lost. Brokers trade during the day and often require more of a buffer, the calculation only uses daily closing prices.",
        "zins.fest" to "Without an interest series a fixed rate of {0} applies.",
        "zins.USD" to "the dollar overnight rate (federal funds rate, FRED)",
        "zins.EUR" to "the euro overnight rate (EONIA, from 2021 €STR)",
        "zins.andere" to "the policy rate of the {0} currency (BIS)",
    )
}
