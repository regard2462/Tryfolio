package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the fair value card on the security page (ui/FairValueCard.kt). One key per text, placeholders {0}, {1}; the test compares both languages.
internal object FairValueTexts {

    fun text(german: Boolean, key: String, vararg w: String): String {
        var t = (if (german) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun keys(german: Boolean): Set<String> = (if (german) DE else EN).keys

    private val DE = mapOf(
        "title" to "Was ist die Aktie wert?",
        "head.below" to "Modelle: {0}. Der Kurs liegt {1} darunter.",
        "head.above" to "Modelle: {0}. Der Kurs liegt {1} darüber, üblich sind rund {2}.",
        "head.at" to "Modelle: {0}. Der Kurs liegt gleichauf.",
        "band" to "Mittlere Hälfte: {0} bis {1}",
        "price" to "Kurs",
        "models" to "Modelle",
        "analysts" to "Analysten",
        "analysts.row" to "Kursziel der Analysten",
        "analysts.hint" to "Mittel aus {0} Schätzungen, {1} bis {2}",
        "analysts.hintShort" to "Mittel aus {0} Schätzungen",
        "f.EARNINGS" to "Gewinn",
        "f.ENTERPRISE" to "Firmenwert",
        "f.CASH_FLOW" to "Cashflow",
        "f.RETURNS" to "Kapitalrendite",
        "f.SALES" to "Umsatz",
        "f.DIVIDEND" to "Dividende",
        "n.1" to "1 Modell",
        "n.n" to "{0} Modelle",
        "implied" to "Im Kurs stecken {0} Gewinnwachstum im Jahr, das mit der Zeit nachlässt.",
        "implied.over" to "Im Kurs stecken mehr als {0} Gewinnwachstum im Jahr.",
        "implied.under" to "Im Kurs steckt kein Wachstum. Der Gewinn könnte sogar sinken.",
        "implied.expected" to "Analysten erwarten {0} für nächstes Jahr.",
        "implied.usual" to "Bisher üblich: {0}.",
        "u.NORMAL" to "Unsicherheit normal: {0} Modelle aus {1} Gruppen",
        "u.ELEVATED" to "Unsicherheit erhöht: {0} Modelle aus {1} Gruppen",
        "u.HIGH" to "Unsicherheit hoch: {0} Modelle aus {1} Gruppen, zu wenig oder zu verschieden",
        "edge.1" to "1 weiteres Modell weicht mehr als fünfmal vom Kurs ab und zählt nur begrenzt.",
        "edge.n" to "{0} weitere Modelle weichen mehr als fünfmal vom Kurs ab und zählen nur begrenzt.",
        "note" to "Rechnung mit Annahmen, keine Anlageberatung",
        "b.title" to "Lagen die Modelle früher richtig?",
        "b.sub.USEFUL" to "Ja, sie halfen bei der Auswahl",
        "b.sub.NONE" to "Kein verlässlicher Vorteil",
        "b.sub.REVERSED" to "Nein, eher umgekehrt",
        "b.method" to "Getestet mit großen US-Aktien an {0} Monatsenden von {1} bis {2}, nur mit dem Wissen von damals.",
        "b.USEFUL" to "Günstige Aktien liefen danach im Schnitt besser als teure.",
        "b.NONE" to "Günstige Aktien liefen danach nicht verlässlich besser als teure.",
        "b.REVERSED" to "Günstige Aktien liefen danach im Schnitt schlechter als teure.",
        "b.table" to "Anteil der Aktien, die danach besser liefen als die mittlere Aktie. 50 % wären Zufall.",
        "b.after" to "nach {0} Jahr / {1} Jahren",
        "b.level" to "Im Mittel lag der Kurs {0} über dem Modellwert. Daran gemessen waren {1} unterbewertet, {2} fair und {3} überbewertet.",
        "b.limits" to "Im Schnitt {0} von {1} Aktien aus dem S&P 500, einige verschwundene Firmen fehlen. Mit Dividenden, ohne Schätzungen von Analysten. Stand {2}.",
        "chart" to "Kurs {0}, Modelle {1}, mittlere Hälfte {2} bis {3}",
    )

    private val EN = mapOf(
        "title" to "What is the stock worth?",
        "head.below" to "Models: {0}. The price is {1} below.",
        "head.above" to "Models: {0}. The price is {1} above, about {2} is usual.",
        "head.at" to "Models: {0}. The price is level with it.",
        "band" to "Middle half: {0} to {1}",
        "price" to "Price",
        "models" to "Models",
        "analysts" to "Analysts",
        "analysts.row" to "Analyst price target",
        "analysts.hint" to "Average of {0} estimates, {1} to {2}",
        "analysts.hintShort" to "Average of {0} estimates",
        "f.EARNINGS" to "Earnings",
        "f.ENTERPRISE" to "Company value",
        "f.CASH_FLOW" to "Cash flow",
        "f.RETURNS" to "Return on capital",
        "f.SALES" to "Revenue",
        "f.DIVIDEND" to "Dividend",
        "n.1" to "1 model",
        "n.n" to "{0} models",
        "implied" to "The price includes earnings growth of {0} a year that slows over time.",
        "implied.over" to "The price includes earnings growth of more than {0} a year.",
        "implied.under" to "The price includes no growth. Earnings could even fall.",
        "implied.expected" to "Analysts expect {0} for next year.",
        "implied.usual" to "Usual so far: {0}.",
        "u.NORMAL" to "Uncertainty normal: {0} models from {1} groups",
        "u.ELEVATED" to "Uncertainty elevated: {0} models from {1} groups",
        "u.HIGH" to "Uncertainty high: {0} models from {1} groups, too few or too different",
        "edge.1" to "1 more model is over five times away from the price and counts only to a limit.",
        "edge.n" to "{0} more models are over five times away from the price and count only to a limit.",
        "note" to "Based on assumptions, not investment advice",
        "b.title" to "Were the models right in the past?",
        "b.sub.USEFUL" to "Yes, they helped to choose",
        "b.sub.NONE" to "No reliable advantage",
        "b.sub.REVERSED" to "No, rather the opposite",
        "b.method" to "Tested with large US stocks at {0} month ends from {1} to {2}, only with what was known then.",
        "b.USEFUL" to "Cheap stocks did better afterwards on average than expensive ones.",
        "b.NONE" to "Cheap stocks did not reliably do better afterwards than expensive ones.",
        "b.REVERSED" to "Cheap stocks did worse afterwards on average than expensive ones.",
        "b.table" to "Share of stocks that did better afterwards than the middle stock. 50% would be chance.",
        "b.after" to "after {0} year / {1} years",
        "b.level" to "On average the price was {0} above the model value. Measured against that, {1} were undervalued, {2} fair and {3} overvalued.",
        "b.limits" to "On average {0} of {1} stocks in the S&P 500, some companies that disappeared are missing. With dividends, without analyst estimates. As of {2}.",
        "chart" to "Price {0}, models {1}, middle half {2} to {3}",
    )
}
