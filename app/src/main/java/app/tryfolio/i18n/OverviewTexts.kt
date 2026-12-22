package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the overall picture on the security page (ui/OverviewCard.kt). One key per text, placeholders {0}, {1}; the test compares both languages.
internal object OverviewTexts {

    fun text(german: Boolean, key: String, vararg w: String): String {
        var t = (if (german) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun keys(german: Boolean): Set<String> = (if (german) DE else EN).keys

    private val DE = mapOf(
        "title" to "Gesamtbild",
        "pro" to "Dafür spricht",
        "contra" to "Dagegen spricht",
        "risk" to "Größtes Risiko",
        "risk.price" to "Der Kurs verlangt deutlich mehr Wachstum, als der Markt hergibt.",
        "e.SUPPORTED" to "Hilft laut Studien beim Auswählen",
        "e.WEAK" to "Hilft nur schwach oder kurz",
        "e.NONE" to "Half beim Auswählen bisher nicht",
        "e.UNTESTED" to "Nutzen beim Auswählen nicht geprüft",
        "market" to "Marktumfeld",
        "m.size" to "Die {0} größten vergleichbaren Firmen der Branche setzen zusammen {1} im Jahr um.",
        "m.grew" to "Das wuchs in den letzten {0} Jahren um {1} im Jahr.",
        "m.shrank" to "Das schrumpfte in den letzten {0} Jahren um {1} im Jahr.",
        "m.expected" to "Für das nächste Jahr erwarten Analysten {0}.",
        "m.share" to "Diese Firma hält davon {0}.",
        "m.shareBefore" to "Diese Firma hält davon {0}, vor {1} Jahren waren es {2}.",
        "m.none" to "Zu wenige vergleichbare Firmen, um den Markt zu messen.",
        "m.failed" to "Die Zahlen zum Markt sind gerade nicht erreichbar.",
        "m.loading" to "Zahlen zum Markt werden geladen.",
        "priced" to "Was im Kurs steckt",
        "p.factor" to "Der Kurs passt dazu, dass der Gewinn je Aktie in 10 Jahren das {0}-Fache erreicht. Der Markt käme auf das {1}-Fache.",
        "p.factorOver" to "Der Kurs verlangt, dass der Gewinn je Aktie in 10 Jahren mehr als das {0}-Fache erreicht. Der Markt käme auf das {1}-Fache.",
        "p.LESS" to "Das ist weniger, als der Markt hergibt. Die Firma dürfte sogar Anteile verlieren.",
        "p.SAME" to "Das schafft die Firma, wenn sie so schnell wächst wie ihr Markt.",
        "p.MORE" to "Bei gleicher Marge müsste ihr Anteil von {0} auf {1} steigen.",
        "p.MUCH_MORE" to "Bei gleicher Marge müsste ihr Anteil von {0} auf {1} steigen. Das ist viel verlangt.",
        "p.whole" to "Bei gleicher Marge reichte dafür nicht einmal der Umsatz der ganzen Gruppe.",
        "d.GOOD" to "Datenlage gut",
        "d.MEDIUM" to "Datenlage mittel, es fehlt: {0}",
        "d.THIN" to "Datenlage dünn, es fehlt: {0}",
        "b.MODELS" to "eine einheitliche Bewertung der Modelle",
        "b.BALANCE" to "Waage mit genug Punkten",
        "b.MARKET" to "Vergleich mit dem Markt",
        "b.GROWTH" to "messbares Wachstum im Kurs",
        "how" to "So liest du das",
        "how.sub" to "Was gemessen ist und was nicht",
        "how.evidence" to "Ein Punkt kann stimmen und trotzdem nichts darüber sagen, wie der Kurs später läuft. Deshalb steht unter jedem Punkt, ob er beim Auswählen von Aktien geholfen hat: nach Studien und nach den Rückblicken dieser App.",
        "how.market" to "Die Marktgröße ist eine Näherung aus Jahresumsätzen. Private Firmen fehlen, bei Mischkonzernen zählt der ganze Umsatz, und die größten Firmen von heute sind im Rückblick meist stärker gewachsen als die ganze Branche.",
        "how.priced" to "Das Wachstum von Firma und Markt klingt in der Rechnung gleich schnell ab. Höhere Margen und Aktienrückkäufe senken den nötigen Anteil, neue Geschäftsfelder zählen nicht mit.",
        "how.note" to "Eine Zusammenfassung, keine Anlageberatung.",
    )

    private val EN = mapOf(
        "title" to "Overall picture",
        "pro" to "In favor",
        "contra" to "Against",
        "risk" to "Largest risk",
        "risk.price" to "The price asks for clearly more growth than the market offers.",
        "e.SUPPORTED" to "Helps to choose stocks according to studies",
        "e.WEAK" to "Helps only weakly or briefly",
        "e.NONE" to "Has not helped to choose stocks so far",
        "e.UNTESTED" to "Not tested whether it helps to choose stocks",
        "market" to "Market environment",
        "m.size" to "The {0} largest comparable companies of the industry have a combined revenue of {1} a year.",
        "m.grew" to "It grew by {1} a year over the last {0} years.",
        "m.shrank" to "It shrank by {1} a year over the last {0} years.",
        "m.expected" to "Analysts expect {0} for next year.",
        "m.share" to "This company holds {0} of it.",
        "m.shareBefore" to "This company holds {0} of it, {1} years ago it was {2}.",
        "m.none" to "Too few comparable companies to measure the market.",
        "m.failed" to "The market figures are not reachable right now.",
        "m.loading" to "Loading market figures.",
        "priced" to "What the price assumes",
        "p.factor" to "The price fits earnings per share reaching {0} times today's level in 10 years. The market would reach {1} times.",
        "p.factorOver" to "The price asks for earnings per share of more than {0} times today's level in 10 years. The market would reach {1} times.",
        "p.LESS" to "That is less than the market offers. The company could even lose share.",
        "p.SAME" to "The company gets there if it grows as fast as its market.",
        "p.MORE" to "At an unchanged margin its share would have to rise from {0} to {1}.",
        "p.MUCH_MORE" to "At an unchanged margin its share would have to rise from {0} to {1}. That is a lot to ask.",
        "p.whole" to "At an unchanged margin not even the revenue of the whole group would be enough.",
        "d.GOOD" to "Data good",
        "d.MEDIUM" to "Data fair, missing: {0}",
        "d.THIN" to "Data thin, missing: {0}",
        "b.MODELS" to "models that agree on a value",
        "b.BALANCE" to "balance with enough points",
        "b.MARKET" to "comparison with the market",
        "b.GROWTH" to "measurable growth in the price",
        "how" to "How to read this",
        "how.sub" to "What is measured and what is not",
        "how.evidence" to "A point can be true and still say nothing about how the price moves later. That is why each point says whether it helped to choose stocks: according to studies and to the look backs of this app.",
        "how.market" to "The market size is an approximation from annual revenues. Private companies are missing, conglomerates count with all their revenue, and today's largest companies mostly grew faster in the past than the whole industry.",
        "how.priced" to "The growth of company and market fades at the same pace in this calculation. Higher margins and buybacks lower the share needed, new lines of business are not included.",
        "how.note" to "A summary, not investment advice.",
    )
}
