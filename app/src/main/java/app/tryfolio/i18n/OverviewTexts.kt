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
        "risk.price" to "Im Kurs steckt deutlich mehr Wachstum, als der Markt erwarten lässt.",
        "e.SUPPORTED" to "Aussagekraft: durch Studien belegt",
        "e.WEAK" to "Aussagekraft: schwach oder nur kurz",
        "e.NONE" to "Aussagekraft: bisher keine",
        "e.UNTESTED" to "Aussagekraft: nicht geprüft",
        "market" to "Marktumfeld",
        "m.size" to "Die {0} größten vergleichbaren Firmen machen zusammen {1} Umsatz im Jahr.",
        "m.grew" to "In den letzten {0} Jahren wuchs er um {1} im Jahr.",
        "m.shrank" to "In den letzten {0} Jahren sank er um {1} im Jahr.",
        "m.expected" to "Analysten erwarten {0} für nächstes Jahr.",
        "m.share" to "Anteil dieser Firma: {0}.",
        "m.shareBefore" to "Anteil dieser Firma: {0}, vor {1} Jahren {2}.",
        "m.none" to "Zu wenige vergleichbare Firmen für einen Vergleich.",
        "m.failed" to "Die Zahlen zum Markt laden gerade nicht.",
        "m.loading" to "Zahlen zum Markt werden geladen.",
        "priced" to "Was im Kurs steckt",
        "p.factor" to "Im Kurs steckt in 10 Jahren das {0}-Fache des heutigen Gewinns je Aktie. Mit dem Tempo des Marktes wird es das {1}-Fache.",
        "p.factorOver" to "Im Kurs steckt in 10 Jahren mehr als das {0}-Fache des heutigen Gewinns je Aktie. Mit dem Tempo des Marktes wird es das {1}-Fache.",
        "p.LESS" to "Gut: Die Firma darf langsamer wachsen als ihr Markt.",
        "p.SAME" to "Neutral: Die Firma muss so schnell wachsen wie ihr Markt.",
        "p.MORE" to "Eher schlecht: Der Marktanteil muss bei gleicher Marge von {0} auf {1} steigen.",
        "p.MUCH_MORE" to "Schlecht: Der Marktanteil muss bei gleicher Marge von {0} auf {1} steigen.",
        "p.whole" to "Schlecht: Bei gleicher Marge reicht dafür selbst der Umsatz aller verglichenen Firmen nicht.",
        "d.GOOD" to "Datenlage gut",
        "d.MEDIUM" to "Datenlage mittel, es fehlt: {0}",
        "d.THIN" to "Datenlage dünn, es fehlt: {0}",
        "b.MODELS" to "Modelle, die sich einig sind",
        "b.BALANCE" to "genug Punkte dafür und dagegen",
        "b.MARKET" to "Vergleich mit dem Markt",
        "b.GROWTH" to "Wachstum, das im Kurs steckt",
        "how" to "So liest du das",
        "how.sub" to "Woher die Angaben kommen",
        "how.evidence" to "Aussagekraft zeigt, ob der Punkt früher half, gute Aktien zu finden. Grundlage sind Studien und Rückblicke der App. Auch ein Punkt, der stimmt, sagt oft wenig über den späteren Kurs.",
        "how.market" to "Die Größe des Marktes ist geschätzt, aus den Umsätzen der Firmen. Private Firmen fehlen, Mischkonzerne zählen ganz. Das frühere Wachstum ist eher zu hoch, weil nur die heute größten Firmen zählen.",
        "how.priced" to "Die App nimmt an, dass Firma und Markt mit den Jahren langsamer wachsen, beide im gleichen Tempo. Steigt die Marge oder kauft die Firma Aktien zurück, reicht ein kleinerer Marktanteil. Neue Geschäftsfelder fehlen in der Rechnung.",
        "how.note" to "Keine Anlageberatung.",
    )

    private val EN = mapOf(
        "title" to "Overall picture",
        "pro" to "In favor",
        "contra" to "Against",
        "risk" to "Largest risk",
        "risk.price" to "The price includes clearly more growth than the market suggests.",
        "e.SUPPORTED" to "Predictive value: supported by studies",
        "e.WEAK" to "Predictive value: weak or only brief",
        "e.NONE" to "Predictive value: none so far",
        "e.UNTESTED" to "Predictive value: not tested",
        "market" to "Market environment",
        "m.size" to "The {0} largest comparable companies make {1} in revenue a year combined.",
        "m.grew" to "It grew by {1} a year over the last {0} years.",
        "m.shrank" to "It fell by {1} a year over the last {0} years.",
        "m.expected" to "Analysts expect {0} for next year.",
        "m.share" to "Share of this company: {0}.",
        "m.shareBefore" to "Share of this company: {0}, {1} years ago {2}.",
        "m.none" to "Too few comparable companies for a comparison.",
        "m.failed" to "The market figures are not loading right now.",
        "m.loading" to "Loading market figures.",
        "priced" to "What the price includes",
        "p.factor" to "The price includes {0} times today's earnings per share in 10 years. At the pace of the market it becomes {1} times.",
        "p.factorOver" to "The price includes more than {0} times today's earnings per share in 10 years. At the pace of the market it becomes {1} times.",
        "p.LESS" to "Good: the company may grow more slowly than its market.",
        "p.SAME" to "Neutral: the company has to grow as fast as its market.",
        "p.MORE" to "Rather bad: at the same margin the market share has to rise from {0} to {1}.",
        "p.MUCH_MORE" to "Bad: at the same margin the market share has to rise from {0} to {1}.",
        "p.whole" to "Bad: at the same margin even the revenue of all compared companies is not enough.",
        "d.GOOD" to "Data good",
        "d.MEDIUM" to "Data fair, missing: {0}",
        "d.THIN" to "Data thin, missing: {0}",
        "b.MODELS" to "models that agree",
        "b.BALANCE" to "enough points for and against",
        "b.MARKET" to "comparison with the market",
        "b.GROWTH" to "growth included in the price",
        "how" to "How to read this",
        "how.sub" to "Where the figures come from",
        "how.evidence" to "Predictive value shows whether the point helped to find good stocks in the past. It is based on studies and look backs of the app. Even a point that is true often says little about the later price.",
        "how.market" to "The size of the market is estimated from the revenues of the companies. Private companies are missing, conglomerates count in full. Past growth is rather too high because only today's largest companies count.",
        "how.priced" to "The app assumes that company and market grow more slowly over the years, both at the same pace. If the margin rises or the company buys back shares, a smaller market share is enough. New lines of business are missing in the calculation.",
        "how.note" to "Not investment advice.",
    )
}
