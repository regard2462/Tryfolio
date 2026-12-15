package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Stichwortsuche in den SEC-Meldungen einer Firma (0.86). Ein Schluessel je Text, Platzhalter {0}, {1}.
internal object PrimaerTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "pq.zeile" to "Stichwortsuche in SEC-Meldungen",
        "pq.unter" to "Letzte 5 Jahre",
        "pq.feld" to "Stichwort",
        "pq.suchen" to "Suchen",
        "pq.keine" to "Keine Treffer",
        "pq.web" to "Volltextsuche der SEC im Browser",
        "pq.gesamt" to "{0} Treffer insgesamt, {1} stehen hier",
        "pq.mehr" to "Mehr",
        "pq.ohneKontakt" to "Kontaktadresse unter Zugänge eintragen, dann läuft die Suche in den SEC-Meldungen",
        "pq.zuViele" to "Die SEC bremst die Abrufe gerade. Später erneut suchen",
        "pq.fehler" to "Keine Antwort der SEC",
        "pq.quelle" to "Quelle: SEC EDGAR, Volltextsuche (öffentliche Meldungen seit 2001)",
    )

    private val EN = mapOf(
        "pq.zeile" to "Keyword search in SEC filings",
        "pq.unter" to "Last 5 years",
        "pq.feld" to "Keyword",
        "pq.suchen" to "Search",
        "pq.keine" to "No matches",
        "pq.web" to "SEC full-text search in the browser",
        "pq.gesamt" to "{0} matches in total, {1} are shown",
        "pq.mehr" to "More",
        "pq.ohneKontakt" to "Enter a contact address under Access keys and the search in SEC filings runs",
        "pq.zuViele" to "The SEC is slowing requests right now. Search again later",
        "pq.fehler" to "No answer from the SEC",
        "pq.quelle" to "Source: SEC EDGAR full-text search (public filings since 2001)",
    )
}
