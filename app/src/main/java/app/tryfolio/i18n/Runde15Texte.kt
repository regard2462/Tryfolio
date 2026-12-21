package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of round 15 (trading without a current price in the buy sheet, metrics with a source switched off, ETF holdings, failure of the options page).
// One key per text, placeholders {0}; the test compares both languages.
internal object Runde15Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "lim.ohneKurs" to "Ohne aktuellen Kurs wird die Order erst mit einem Kurs geprüft und ausgeführt.",
        "lim.keinKurs" to "Ohne aktuellen Kurs gibt es keine Warnung zum Limit.",
        "ticket.keinKurs" to "Ohne aktuellen Kurs kann nicht gehandelt werden.",
        "kz.luecke" to "Kennzahlen unvollständig.",
        "kz.keinUrteil" to "Kennzahlen unvollständig, ohne {0} kein Urteil.",
        "term.luecke" to "Termine unvollständig.",
        "etf.gewicht" to "Anteil am Fonds",
        "etf.aenderung" to "Heute",
        "etf.gewicht" to "Gewicht",
        "hm.quelleAus" to "Größte Positionen ohne aktuelle Kurse, {0} ist abgeschaltet",
        "af.aus" to "Der Markt braucht Kennzahlen von {0}.",
        "news.feedsAus" to "{0} ist abgeschaltet, diese Feeds liefern nichts.",
    )

    private val EN = mapOf(
        "lim.ohneKurs" to "Without a current price the order is checked and executed only once a price is available.",
        "lim.keinKurs" to "Without a current price there is no limit warning.",
        "ticket.keinKurs" to "Trading needs a current price.",
        "kz.luecke" to "Key figures incomplete.",
        "kz.keinUrteil" to "Key figures incomplete, no verdict without {0}.",
        "term.luecke" to "Dates incomplete.",
        "etf.gewicht" to "Share of fund",
        "etf.aenderung" to "Today",
        "etf.gewicht" to "Weight",
        "hm.quelleAus" to "Largest holdings without current prices, {0} is switched off",
        "af.aus" to "The market needs key figures from {0}.",
        "news.feedsAus" to "{0} is switched off, these feeds deliver nothing.",
    )
}
