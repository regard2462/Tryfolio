package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus dem Nutzertest (0.81). Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Korrektur081Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der gewaehlten Sprache
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Die drei Waehrungsschalter in den Einstellungen: je eine Zeile, wofuer sie gelten
        "w.haupt" to "Für alle Beträge in der App",
        "w.tippen" to "Reihenfolge beim Tippen auf einen Betrag",
        "w.jetzt" to "Aktuelle Anzeige, ein Tipp auf einen Betrag wechselt",
        // Bewertung: ein im Kurs steckendes Wachstum, Fair-Value-Rechner
        "rd.schnitt" to "Gerechnet mit dem KGV auf den Durchschnittsgewinn: {0}",
        "keine" to "Keine Anlageberatung",
        // Depot-Check: graue Hinweise stehen neben den bewerteten Punkten
        "dc.hinweis1" to ", dazu 1 Hinweis",
        "dc.hinweise" to ", dazu {0} Hinweise",
        // Analysten: unter drei Einschaetzungen die Zahl vorn ({0} Zahl, {1} Stufe)
        "an.wenige1" to "1 Einschätzung: {1}",
        "an.wenige" to "{0} Einschätzungen: {1}",
        "an.kaufen" to "Kaufen",
        "an.halten" to "Halten",
        "an.verkaufen" to "Verkaufen",
        // Tagesrueckblick: Zeile in Profil und Mitteilungen nennt den Stand der Mitteilung
        "rb.mit.an" to "Mitteilung an",
        "rb.mit.aus" to "Mitteilung aus",
        // Depot ohne Kaeufe: Guthaben unter dem Depotwert
        "start.guthaben" to "Guthaben {0}",
        // Einrichtung: Grund, wenn Weiter grau ist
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
