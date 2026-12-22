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
        "m.size" to "Umsatz im Jahr",
        "m.size.sub" to "Die {0} größten der Branche",
        "m.grew" to "Wachstum im Jahr",
        "m.grew.sub" to "Letzte {0} Jahre",
        "m.expected" to "Erwartetes Wachstum",
        "m.expected.sub" to "Analysten, nächstes Jahr",
        "m.share" to "Anteil dieser Firma",
        "m.share.sub" to "Vor {0} Jahren {1}",
        "m.none" to "Zu wenige vergleichbare Firmen für einen Vergleich.",
        "m.failed" to "Die Zahlen zum Markt laden gerade nicht.",
        "m.loading" to "Zahlen zum Markt werden geladen.",
        "priced" to "Was im Kurs steckt",
        "p.earnings" to "Gewinn je Aktie in 10 Jahren",
        "p.earnings.sub" to "Steckt im Kurs",
        "p.pace" to "Mit dem Tempo des Marktes",
        "p.pace.sub" to "Gewinn je Aktie in 10 Jahren",
        "p.need" to "Nötiger Marktanteil",
        "p.need.sub" to "Heute {0}, bei gleicher Marge",
        "p.times" to "{0}-fach",
        "p.over" to "über {0}",
        "p.LESS" to "Gut: Die Firma darf langsamer wachsen als ihr Markt.",
        "p.SAME" to "Neutral: Die Firma muss so schnell wachsen wie ihr Markt.",
        "p.MORE" to "Eher schlecht: Die Firma muss Marktanteile gewinnen.",
        "p.MUCH_MORE" to "Schlecht: Die Firma muss ihren Marktanteil stark ausbauen.",
        "p.whole" to "Schlecht: Dafür reicht selbst der Umsatz aller verglichenen Firmen nicht.",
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
        "m.size" to "Revenue a year",
        "m.size.sub" to "The {0} largest in the industry",
        "m.grew" to "Growth a year",
        "m.grew.sub" to "Last {0} years",
        "m.expected" to "Expected growth",
        "m.expected.sub" to "Analysts, next year",
        "m.share" to "Share of this company",
        "m.share.sub" to "{0} years ago {1}",
        "m.none" to "Too few comparable companies for a comparison.",
        "m.failed" to "The market figures are not loading right now.",
        "m.loading" to "Loading market figures.",
        "priced" to "What the price includes",
        "p.earnings" to "Earnings per share in 10 years",
        "p.earnings.sub" to "Included in the price",
        "p.pace" to "At the pace of the market",
        "p.pace.sub" to "Earnings per share in 10 years",
        "p.need" to "Market share needed",
        "p.need.sub" to "Today {0}, at the same margin",
        "p.times" to "{0} times",
        "p.over" to "over {0}",
        "p.LESS" to "Good: the company may grow more slowly than its market.",
        "p.SAME" to "Neutral: the company has to grow as fast as its market.",
        "p.MORE" to "Rather bad: the company has to win market share.",
        "p.MUCH_MORE" to "Bad: the company has to win a lot of market share.",
        "p.whole" to "Bad: even the revenue of all compared companies is not enough for that.",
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
