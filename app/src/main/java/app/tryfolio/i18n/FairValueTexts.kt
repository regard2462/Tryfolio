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
        "head.above" to "Modelle: {0}. Der Kurs liegt {1} darüber.",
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
        "chart" to "Kurs {0}, Modelle {1}, mittlere Hälfte {2} bis {3}",
    )

    private val EN = mapOf(
        "title" to "What is the stock worth?",
        "head.below" to "Models: {0}. The price is {1} below.",
        "head.above" to "Models: {0}. The price is {1} above.",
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
        "chart" to "Price {0}, models {1}, middle half {2} to {3}",
    )
}
