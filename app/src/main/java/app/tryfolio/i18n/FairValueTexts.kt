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
        "implied" to "Der Kurs passt zu {0} Gewinnwachstum im Jahr, das danach abklingt.",
        "implied.over" to "Der Kurs setzt mehr als {0} Gewinnwachstum im Jahr voraus.",
        "implied.under" to "Der Kurs verlangt kein Wachstum: Er passt auch zu schrumpfenden Gewinnen.",
        "implied.expected" to "Analysten erwarten {0} für das nächste Jahr.",
        "implied.usual" to "Üblich waren {0}.",
        "u.NORMAL" to "Unsicherheit normal: {0} Modelle aus {1} Gruppen",
        "u.ELEVATED" to "Unsicherheit erhöht: {0} Modelle aus {1} Gruppen",
        "u.HIGH" to "Unsicherheit hoch: {0} Modelle aus {1} Gruppen, sie tragen wenig oder widersprechen sich",
        "edge.1" to "1 weiteres Modell liegt mehr als fünfmal vom Kurs entfernt und zählt am Rand der Spanne.",
        "edge.n" to "{0} weitere Modelle liegen mehr als fünfmal vom Kurs entfernt und zählen am Rand der Spanne.",
        "note" to "Rechnung auf Annahmen, keine Anlageberatung",
        "b.title" to "Traf die Bewertung früher zu?",
        "b.sub.USEFUL" to "Ja, der Modellwert half bei der Auswahl",
        "b.sub.NONE" to "Kein verlässlicher Vorsprung",
        "b.sub.REVERSED" to "Nein, eher umgekehrt",
        "b.method" to "Wir haben große US-Aktien an {0} Monatsenden von {1} bis {2} bewertet, nur mit dem Wissen von damals.",
        "b.USEFUL" to "Aktien, die günstig aussahen, liefen später im Schnitt besser als teure.",
        "b.NONE" to "Ob eine Aktie günstig oder teuer aussah, sagte nicht verlässlich voraus, wie sie später lief.",
        "b.REVERSED" to "Aktien, die günstig aussahen, liefen später im Schnitt schlechter als teure.",
        "b.table" to "So viele Aktien liefen danach besser als die mittlere Aktie. Zufall wären 50 %.",
        "b.after" to "nach {0} Jahr / {1} Jahren",
        "b.level" to "Der Kurs lag im Mittel {0} über dem Modellwert. Daran misst die App: {1} galten als unterbewertet, {2} als fair, {3} als überbewertet.",
        "b.limits" to "Im Schnitt {0} von {1} Aktien im S&P 500 gemessen, verschwundene Firmen fehlen zum Teil. Rendite mit Dividenden, ohne Analystenschätzungen. Stand {2}.",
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
        "implied" to "The price fits earnings growth of {0} a year that fades afterwards.",
        "implied.over" to "The price assumes earnings growth of more than {0} a year.",
        "implied.under" to "The price asks for no growth: it even fits shrinking earnings.",
        "implied.expected" to "Analysts expect {0} for next year.",
        "implied.usual" to "Usual so far was {0}.",
        "u.NORMAL" to "Uncertainty normal: {0} models from {1} groups",
        "u.ELEVATED" to "Uncertainty elevated: {0} models from {1} groups",
        "u.HIGH" to "Uncertainty high: {0} models from {1} groups, they carry little or contradict each other",
        "edge.1" to "1 more model is over five times away from the price and counts at the edge of the band.",
        "edge.n" to "{0} more models are over five times away from the price and count at the edge of the band.",
        "note" to "Calculation on assumptions, not investment advice",
        "b.title" to "Was the valuation right in the past?",
        "b.sub.USEFUL" to "Yes, the model value helped to choose",
        "b.sub.NONE" to "No reliable advantage",
        "b.sub.REVERSED" to "No, rather the opposite",
        "b.method" to "We valued large US stocks at {0} month ends from {1} to {2}, only with what was known then.",
        "b.USEFUL" to "Stocks that looked cheap did better later on average than expensive ones.",
        "b.NONE" to "Whether a stock looked cheap or expensive did not reliably predict how it did later.",
        "b.REVERSED" to "Stocks that looked cheap did worse later on average than expensive ones.",
        "b.table" to "Share of stocks that did better afterwards than the middle stock. Chance would be 50%.",
        "b.after" to "after {0} year / {1} years",
        "b.level" to "The price was {0} above the model value on average. The app measures against that: {1} counted as undervalued, {2} as fair, {3} as overvalued.",
        "b.limits" to "On average {0} of {1} stocks in the S&P 500 measured, some companies that disappeared are missing. Return with dividends, without analyst estimates. As of {2}.",
        "chart" to "Price {0}, models {1}, middle half {2} to {3}",
    )
}
