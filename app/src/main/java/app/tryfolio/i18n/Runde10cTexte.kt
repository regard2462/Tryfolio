package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 10, Teil c (Verhalten ohne Netz, Nachtests). Ein Schluessel je Text, Platzhalter {0}, {1};
// der Test vergleicht beide Sprachen.
internal object Runde10cTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "of.keineVerbindung" to "Keine Verbindung. Zu diesem Wert sind noch keine Kurse gemerkt.",
        "of.keinKurs" to "Gerade kein Kurs erreichbar.",
        "of.verlaufOffline" to "Keine Verbindung. Der Verlauf ist noch nicht gemerkt.",
        "tk.ohneKurs" to "Ohne aktuellen Kurs kann nicht gehandelt werden.",
        "tk.ohneKursStand" to "Ohne aktuellen Kurs kann nicht gehandelt werden. {0}",
        "tk.letzter" to "Letzter gemerkter Kurs {0}, {1}.",
        "of.gemerkt" to "Keine Verbindung. Gemerkter Stand der Liste.",
        "of.kalender" to "Keine Verbindung. Termine und Zahlen vom letzten Abruf.",
        "rot.basis" to "Stärke der letzten 30 Tage gegen den Schnitt aller Branchen, in Prozentpunkten (Pkt.)",
        "rd.basis" to "Prozent: Erwähnungen gegenüber dem Zeitraum davor. Platz: Rang nach Erwähnungen.",
        "bt.wischen" to "Weitere Spalten rechts, seitlich wischen",
        "pm.ergebnisVerkauf" to "Ergebnis beim Verkauf",
        "gw.legende" to "Grün: Kauf. Rot: Verkauf. Betrag der Wette in Dollar.",
        "qz.keineErwartung" to "Keine Erwartung",
        "qz.andereEinheit" to "Erwartung nicht vergleichbar",
        "rb.bezug" to "gegen den Vortag",
        "trump.wo" to "Wo seine Beiträge stehen",
        "inv.faellig" to "Die Meldungen für {1} sind fällig. Bei {0} Fonds fehlen sie noch im mitgelieferten Stand. Die Suche unten zeigt den neuen Stand.",
        "inv.gesamtAlt" to "Alle Fonds im Quartal zeigt noch {0}. Die Liste aller Melder wird mit einer neuen App-Version aktualisiert.",
    )

    private val EN = mapOf(
        "of.keineVerbindung" to "No connection. No prices saved for this asset yet.",
        "of.keinKurs" to "No price available right now.",
        "of.verlaufOffline" to "No connection. The price history is not saved yet.",
        "tk.ohneKurs" to "Trading needs a current price.",
        "tk.ohneKursStand" to "Trading needs a current price. {0}",
        "tk.letzter" to "Last saved price {0}, {1}.",
        "of.gemerkt" to "No connection. Showing the saved list.",
        "of.kalender" to "No connection. Dates and figures from the last update.",
        "rot.basis" to "Strength over the last 30 days against the average of all industries, in percentage points (pts)",
        "rd.basis" to "Percent: mentions against the period before. Rank: by number of mentions.",
        "bt.wischen" to "More columns to the right, swipe sideways",
        "pm.ergebnisVerkauf" to "Result of the sale",
        "gw.legende" to "Green: buy. Red: sell. Size of the bet in dollars.",
        "qz.keineErwartung" to "No estimate",
        "qz.andereEinheit" to "Estimate not comparable",
        "rb.bezug" to "against the day before",
        "trump.wo" to "Where his posts appear",
        "inv.faellig" to "Filings for {1} are due. {0} funds are still missing them in the bundled data. The search below shows the new filing.",
        "inv.gesamtAlt" to "All funds in the quarter still shows {0}. The list of all filers is updated with a new app version.",
    )
}
