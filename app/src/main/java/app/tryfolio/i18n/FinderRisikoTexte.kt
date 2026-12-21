package app.tryfolio.i18n

// Texts on crises, volatility and diversification in the stock finder's backtest, 0.80. Placeholders {0}, {1} for values.
internal object FinderRisikoTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "top20" to "Top 20",
        "msci" to "MSCI World",
        "spx" to "S&P 500",
        "titel" to "Erklärung",
        // Crises
        "krise.titel" to "In Krisen",
        "krise.kern" to "In {0} Einbrüchen des S&P 500 verlor die Top 20 im Schnitt {1}, der MSCI World {2}, der S&P 500 {3}",
        "krise.kern1" to "Im Einbruch {0} verlor die Top 20 {1}, der MSCI World {2}, der S&P 500 {3}",
        "krise.keine" to "Der S&P 500 fiel im Zeitraum nie um 15 % oder mehr vom Hoch",
        "krise.unter" to "Verlust vom Hoch bis Tief, darunter die Monate bis zum alten Stand",
        "index.offen" to "Die Werte von MSCI World und S&P 500 erscheinen, sobald deren Kursreihen geladen sind.",
        "krise.name" to "Einbruch {0}",
        "krise.zeit" to "{0} bis {1}",
        "krise.monate" to "{0} Mon.",
        "krise.offen" to "offen",
        "richtung.ab" to "Abwärtsanteil",
        "richtung.ab.hint" to "Anteil am Minus des S&P 500, {0} fallende Monate",
        "richtung.auf" to "Aufwärtsanteil",
        "richtung.auf.hint" to "Anteil am Plus des S&P 500, {0} steigende Monate",
        "krise.info" to "Als Krise zählt jeder Rückgang des S&P 500 um mindestens 15 % vom Hoch bis zur vollen Erholung. Gemessen wird für alle drei Reihen an Monatsenden. Darum fallen Verluste milder aus als im Tagestief.\n\n• Verlust: größter Rückgang jeder Reihe im Krisenfenster.\n• Darunter: Monate bis zur Erholung (offen = noch nicht erreicht).\n• Abwärtsanteil: wie stark die Auswahl in schwachen S&P-500-Monaten mitfiel (100 % = gleiches Minus, darüber = mehr Minus).\n• Aufwärtsanteil: wie stark sie in guten Monaten mitzog.\n• Top 20 nach Kosten, monatlich angepasst. Alle Reihen ohne Dividenden.\n\nRückblick, keine Prognose.",
        // Volatility
        "schw.titel" to "Schwankung",
        "schw.kern" to "Pro Jahr schwankte die Top 20 um {0}, der MSCI World um {1}, der S&P 500 um {2}",
        "schw.schwankung" to "Schwankung pro Jahr",
        "schw.rueckgang" to "Größter Rückgang",
        "schw.schlecht" to "Schlechteste 12 Monate",
        "schw.je" to "Rendite je Schwankung",
        "schw.je.hint" to "Rendite pro Jahr geteilt durch Schwankung",
        "schw.info" to "Über {0} Monate, jeden Monat neu umgeschichtet.\n\n• Schwankung: Streuung der Monatsrenditen (Standardabweichung mal Wurzel aus 12, aufs Jahr gerechnet).\n• Größter Rückgang: tiefster Stand unter einem früheren Hoch, über den ganzen Zeitraum.\n• Schlechteste 12 Monate: schwächste Rendite über zwölf Monate in Folge.\n• Rendite je Schwankung: Rendite pro Jahr geteilt durch die Schwankung, ohne Zins.\n• Top 20 nach Kosten. Kurse ohne Dividenden drücken die Renditen aller drei Reihen.\n\nHistorisch, keine Prognose.",
        // Diversification
        "str.titel" to "Streuung",
        "str.kern" to "Im Schnitt {0} Branchen unter den Top 20, die größte Branche hat {1}",
        "str.branchen" to "Branchen im Schnitt",
        "str.anteil" to "Größte Branche im Schnitt",
        "str.anteilMax" to "Größte Branche, Höchstwert",
        "str.vorn" to "Am häufigsten vorn, Top 20",
        "str.vorn.hint" to "an {0} der Stichtage",
        "str.vornSpx" to "Am häufigsten vorn, S&P 500",
        "str.austausch" to "Neue Werte je Monat",
        "str.austausch.hint" to "Anteil der Top 20 gegenüber dem Vormonat",
        "str.info" to "Branchen laut Katalog der App. Bei {0} der Top-20-Werte ist die Branche bekannt, der Rest zählt nicht.\n\n• Vergleich: alle bewerteten Mitglieder des S&P 500 am jeweiligen Stichtag, gleich gewichtet, weil damalige Marktwerte fehlen.\n• Größte Branche: Anteil der Branche mit den meisten Werten, im Schnitt aller {1} Stichtage und im Höchstfall.\n• Am häufigsten vorn: Branche, die an den meisten Stichtagen den größten Anteil hatte.\n• Neue Werte: Anteil der Top 20, der im Vormonat nicht dabei war.\n\nHistorisch, keine Prognose.",
    )

    private val EN = mapOf(
        "top20" to "Top 20",
        "msci" to "MSCI World",
        "spx" to "S&P 500",
        "titel" to "Explanation",
        // Crises
        "krise.titel" to "In crises",
        "krise.kern" to "In {0} drops of the S&P 500 the top 20 lost {1} on average, the MSCI World {2}, the S&P 500 {3}",
        "krise.kern1" to "In the {0} drop the top 20 lost {1}, the MSCI World {2}, the S&P 500 {3}",
        "krise.keine" to "The S&P 500 never fell 15% or more from its high in the period",
        "krise.unter" to "Loss from high to low, below it the months until the old level",
        "index.offen" to "The MSCI World and S&P 500 figures appear once their price histories have loaded.",
        "krise.name" to "Drop {0}",
        "krise.zeit" to "{0} to {1}",
        "krise.monate" to "{0} mo.",
        "krise.offen" to "open",
        "richtung.ab" to "Down share",
        "richtung.ab.hint" to "Share of the S&P 500's loss, {0} falling months",
        "richtung.auf" to "Up share",
        "richtung.auf.hint" to "Share of the S&P 500's gain, {0} rising months",
        "krise.info" to "A crisis is any fall of the S&P 500 by at least 15% from its high until full recovery (daily prices). All three series are measured at month ends, so losses look milder than the daily low.\n\n• Loss: largest fall of each series in the crisis window.\n• Below: months until recovery (open = not reached yet).\n• Down share: average monthly return of the selection in months with a falling S&P 500, divided by that of the S&P 500 (100% = same loss, above = more loss).\n• Up share: the same for months with a rising S&P 500.\n• Top 20 after costs, rebalanced monthly. Prices without dividends, which lowers the returns of all three series.\n\nHistorical, not a forecast.",
        // Volatility
        "schw.titel" to "Volatility",
        "schw.kern" to "Per year the top 20 fluctuated by {0}, the MSCI World by {1}, the S&P 500 by {2}",
        "schw.schwankung" to "Volatility per year",
        "schw.rueckgang" to "Largest drop",
        "schw.schlecht" to "Worst 12 months",
        "schw.je" to "Return per volatility",
        "schw.je.hint" to "Return per year divided by volatility",
        "schw.info" to "Over {0} months, rebalanced every month.\n\n• Volatility: spread of monthly returns (standard deviation times the square root of 12, annualized).\n• Largest drop: lowest level below an earlier high, over the whole period.\n• Worst 12 months: weakest return over twelve months in a row.\n• Return per volatility: return per year divided by volatility, without interest.\n• Top 20 after costs. Prices without dividends lower the returns of all three series.\n\nHistorical, not a forecast.",
        // Diversification
        "str.titel" to "Diversification",
        "str.kern" to "On average {0} industries among the top 20, the largest industry has {1}",
        "str.branchen" to "Industries on average",
        "str.anteil" to "Largest industry on average",
        "str.anteilMax" to "Largest industry, maximum",
        "str.vorn" to "Most often in front, top 20",
        "str.vorn.hint" to "on {0} of the dates",
        "str.vornSpx" to "Most often in front, S&P 500",
        "str.austausch" to "New stocks per month",
        "str.austausch.hint" to "Share of the top 20 versus the prior month",
        "str.info" to "Industries as listed in the app's catalog. For {0} of the top 20 stocks the industry is known, the rest does not count.\n\n• Comparison: all rated members of the S&P 500 on each date, equally weighted because market values of the time are missing.\n• Largest industry: share of the industry with the most stocks, on average over all {1} dates and at its maximum.\n• Most often in front: industry that had the largest share on the most dates.\n• New stocks: share of the top 20 that was not in it the month before.\n\nHistorical, not a forecast.",
    )
}
