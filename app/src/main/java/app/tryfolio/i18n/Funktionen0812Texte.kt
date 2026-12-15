package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte vom 08.12.2026 (0.88): Futures-Leiste, Kurse in der Mitteilungsleiste, Termine und Gewinner im Abendbericht.
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht die Schluessel beider Sprachen.
internal object Funktionen0812Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Futures-Leiste in Märkte, Bewegungen
        "fut.titel" to "Futures",
        "fut.vor" to "Vorbörse",
        "fut.leer" to "Keine Kurse",
        // Kurse in der Mitteilungsleiste
        "kurs.titel" to "Kurse in der Mitteilungsleiste",
        "kurs.hinweis" to "Zeigt bis zu 3 Werte mit Kurs und Tagesänderung dauerhaft in der Mitteilungsleiste. Der Stand wird etwa alle 15 Minuten nachgezogen, bei geöffneter App öfter. Das kostet etwas Akku.",
        "kurs.wahl" to "Werte, bis zu 3",
        "kurs.leer" to "Depot und Merkliste sind leer. Füge zuerst Werte hinzu.",
        "kurs.erlaubnis" to "Mitteilungen sind für Tryfolio ausgeschaltet.",
        "kurs.einstellungen" to "Systemeinstellungen öffnen",
        "kurs.kanal" to "Kurse in der Leiste",
        "kurs.mitteilung" to "Kurse",
        "kurs.stand" to "Stand {0}",
        // Abendbericht, Zeilen unter dem Fazit des Tagesrückblicks
        "bericht.gewinner" to "Größter Gewinner: {0} {1}",
        "bericht.verlierer" to "Größter Verlierer: {0} {1}",
        "bericht.morgen" to "Morgen: {0}",
        "bericht.montag" to "Montag: {0}",
        "bericht.fed" to "Fed-Zinsentscheid",
        "bericht.ezb" to "EZB-Zinsentscheid",
        "bericht.cpi" to "US-Inflation (CPI)",
        "bericht.boe" to "BoE-Zinsentscheid",
        "bericht.boj" to "BoJ-Zinsentscheid",
        "bericht.snb" to "SNB-Zinsentscheid",
        "bericht.zahlen" to "Zahlen von {0}",
    )

    private val EN = mapOf(
        "fut.titel" to "Futures",
        "fut.vor" to "Pre-market",
        "fut.leer" to "No prices",
        "kurs.titel" to "Prices in the notification bar",
        "kurs.hinweis" to "Keeps up to 3 values with price and daily change in the notification bar. The data refreshes about every 15 minutes, more often while the app is open. This uses some battery.",
        "kurs.wahl" to "Values, up to 3",
        "kurs.leer" to "Portfolio and watchlist are empty. Add values first.",
        "kurs.erlaubnis" to "Notifications are turned off for Tryfolio.",
        "kurs.einstellungen" to "Open system settings",
        "kurs.kanal" to "Prices in the bar",
        "kurs.mitteilung" to "Prices",
        "kurs.stand" to "As of {0}",
        "bericht.gewinner" to "Biggest winner: {0} {1}",
        "bericht.verlierer" to "Biggest loser: {0} {1}",
        "bericht.morgen" to "Tomorrow: {0}",
        "bericht.montag" to "Monday: {0}",
        "bericht.fed" to "Fed rate decision",
        "bericht.ezb" to "ECB rate decision",
        "bericht.cpi" to "US inflation (CPI)",
        "bericht.boe" to "BoE rate decision",
        "bericht.boj" to "BoJ rate decision",
        "bericht.snb" to "SNB rate decision",
        "bericht.zahlen" to "Earnings of {0}",
    )
}
