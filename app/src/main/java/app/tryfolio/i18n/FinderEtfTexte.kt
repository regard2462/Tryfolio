package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Grundmenge "Bestaende eines ETFs" im Aktienfinder. Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object FinderEtfTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "grund" to "Grundmenge",
        "katalog" to "Katalog",
        "etf" to "Bestände eines ETFs",
        "chip" to "ETF: {0}",
        "entfernen" to "ETF entfernen",
        "blatt.titel" to "ETF wählen",
        "blatt.suche" to "Name, Kürzel oder ISIN",
        "blatt.depot" to "Im Depot",
        "blatt.watch" to "Auf der Watchlist",
        "blatt.treffer" to "Suchergebnis",
        "blatt.katalog" to "Weitere ETFs",
        "blatt.leer" to "Keine ETFs gefunden",
        "blatt.direkt" to "{0} als ETF öffnen",
        "eintritt" to "Bestände im Aktienfinder sortieren",
        "laedt.bestand" to "Bestandsliste wird geladen",
        "laedt.zuordnen" to "Titel werden zugeordnet: {0} von {1}",
        "keiner" to "Zu diesem ETF liegt keine Bestandsliste mit Aktien vor",
        "kopf" to "{0} von {1} Aktien bewertbar, {2} nicht bewertbar ({3} des ETFs)",
        "kopf.alle" to "Alle {0} Aktien bewertbar",
        "kopf.zehn" to "Nur die zehn größten Positionen sind bekannt",
        "kopf.punkte" to "Punkte und Branchenvergleich beziehen sich nur auf die Aktien dieses ETFs",
        "anteil" to "Anteil im ETF {0}",
        "sort" to "Anteil im ETF",
        "fehlt.titel" to "Nicht bewertbar ({0}, {1} des ETFs)",
        "fehlt.grund" to "Kein Kürzel mit Kennzahlen gefunden, daher ohne Punktzahl",
        "fehlt.rest" to "und {0} weitere ({1} des ETFs)",
        "weitere" to "Weitere Titel zuordnen ({0} offen)",
    )

    private val EN = mapOf(
        "grund" to "Stock pool",
        "katalog" to "Catalog",
        "etf" to "Holdings of an ETF",
        "chip" to "ETF: {0}",
        "entfernen" to "Remove ETF",
        "blatt.titel" to "Choose an ETF",
        "blatt.suche" to "Name, symbol or ISIN",
        "blatt.depot" to "In portfolio",
        "blatt.watch" to "On the watchlist",
        "blatt.treffer" to "Search results",
        "blatt.katalog" to "More ETFs",
        "blatt.leer" to "No ETFs found",
        "blatt.direkt" to "Open {0} as ETF",
        "eintritt" to "Sort holdings in stock finder",
        "laedt.bestand" to "Loading holdings",
        "laedt.zuordnen" to "Matching holdings: {0} of {1}",
        "keiner" to "No holdings list with stocks is available for this ETF",
        "kopf" to "{0} of {1} stocks rated, {2} not rated ({3} of the ETF)",
        "kopf.alle" to "All {0} stocks rated",
        "kopf.zehn" to "Only the ten largest holdings are known",
        "kopf.punkte" to "Scores and industry comparison only cover the stocks of this ETF",
        "anteil" to "ETF weight {0}",
        "sort" to "ETF weight",
        "fehlt.titel" to "Not rated ({0}, {1} of the ETF)",
        "fehlt.grund" to "No symbol with key figures found, so no score",
        "fehlt.rest" to "and {0} more ({1} of the ETF)",
        "weitere" to "Match more holdings ({0} left)",
    )
}
