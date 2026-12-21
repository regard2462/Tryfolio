package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the corrections from the user test (0.81). One key per text, placeholders {0}, {1}; the test compares both languages.
internal object Korrektur081Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In the chosen language
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // The three currency switches in the settings: one line each on what they apply to
        "w.haupt" to "Für alle Beträge in der App",
        "w.tippen" to "Reihenfolge beim Tippen auf einen Betrag",
        "w.jetzt" to "Aktuelle Anzeige, ein Tipp auf einen Betrag wechselt",
        // Valuation: growth priced in, fair value calculator
        "rd.schnitt" to "Gerechnet mit dem KGV auf den Durchschnittsgewinn: {0}",
        "keine" to "Keine Anlageberatung",
        // Portfolio check: grey notes are shown next to the rated points
        "dc.hinweis1" to ", dazu 1 Hinweis",
        "dc.hinweise" to ", dazu {0} Hinweise",
        // Analysts: below three assessments the number comes first ({0} number, {1} level)
        "an.wenige1" to "1 Einschätzung: {1}",
        "an.wenige" to "{0} Einschätzungen: {1}",
        "an.kaufen" to "Kaufen",
        "an.halten" to "Halten",
        "an.verkaufen" to "Verkaufen",
        // Daily review: the line in profile and notifications names the time of the notification
        "rb.mit.an" to "Mitteilung an",
        "rb.mit.aus" to "Mitteilung aus",
        // Portfolio without purchases: balance below the portfolio value
        "start.guthaben" to "Guthaben {0}",
        // Setup: reason when Continue is grey
        "ob.name" to "Erst den Namen eingeben",
    )

    private val EN = mapOf(
        "w.haupt" to "For all amounts in the app",
        "w.tippen" to "Order when tapping an amount",
        "w.jetzt" to "Current display, tapping an amount switches it",
        "rd.schnitt" to "Calculated with the P/E on average earnings: {0}",
        "keine" to "Not investment advice",
        "dc.hinweis1" to ", plus 1 note",
        "dc.hinweise" to ", plus {0} notes",
        "an.wenige1" to "1 estimate: {1}",
        "an.wenige" to "{0} estimates: {1}",
        "an.kaufen" to "Buy",
        "an.halten" to "Hold",
        "an.verkaufen" to "Sell",
        "rb.mit.an" to "Notification on",
        "rb.mit.aus" to "Notification off",
        "start.guthaben" to "Cash {0}",
        "ob.name" to "Enter your name first",
    )
}
