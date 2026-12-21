package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts on the SEC sources of 07.12.2026: full-text waker, 6-K and 20-F in the event stream, initial filings (Form 3), holdings of a
// company, who is buying now, money market funds (N-MFP) and Form ADV of the managers. One key per text, placeholders {0}, {1}; the test
// compares both languages.
internal object Sec0712Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Pause of the app at the SEC (pause after a block), shown where SEC lines otherwise appear
        "ruht" to "SEC gerade nicht erreichbar, nächster Versuch {0}",
        // Full-text waker
        "ft.art" to "Stichwort „{0}“",
        "ft.meldung" to "Stichwort „{0}“ in {1} vom {2}",
        "ft.meldung.n" to "Stichwort „{0}“ in {3} neuen Meldungen, zuletzt {1} vom {2}",
        "ft.kopf" to "Stichwörter in SEC-Meldungen",
        "ft.label" to "Stichwort, z. B. going concern",
        "ft.neu" to "Stichwort hinzufügen",
        "ft.hinweis" to "Die App prüft die EDGAR-Volltextsuche einmal am Tag.",
        // 6-K and 20-F of foreign issuers
        "ausl.titel" to "6-K und 20-F: Hinweise ({0})",
        "ausl.info" to "Firmen aus dem Ausland melden bei der SEC mit 6-K und 20-F statt mit 8-K und 10-K. Ein 6-K hat keine Item-Nummern. Die App sucht in den Meldungen der letzten 180 Tage nach Wendungen zu Zweifel an der Fortführung, gefährdeter Notierung, Aktienzusammenlegung, Kapitalmaßnahmen und Korrektur von Abschlüssen. Ein Treffer heißt, dass die Wendung im Text steht. Ob sie die Firma betrifft, zeigt das Dokument.",
        "ausl.art.ZWEIFEL" to "Zweifel an der Fortführung",
        "ausl.art.NOTIERUNG" to "Notierung gefährdet",
        "ausl.art.KORREKTUR" to "Korrektur von Abschlüssen",
        "ausl.art.ZUSAMMENLEGUNG" to "Aktienzusammenlegung",
        "ausl.art.KAPITAL" to "Kapitalmaßnahme",
        // Initial filings (Form 3)
        "erst.kopf" to "Neue Insider (Form 3)",
        "erst.rolle.S" to "Spitze",
        "erst.rolle.F" to "Führung",
        "erst.rolle.A" to "Aufsicht",
        "erst.rolle.N" to "Eigner über 10 %",
        "erst.stueck" to "hält {0} Stück",
        "erst.marke" to "Erstmeldung am {0} (Form 3)",
        // Who is buying now
        "kauft.kopf" to "Wer kauft gerade (90 Tage)",
        "kauft.insider" to "Insider: {0}",
        "kauft.aktiv" to "13D-Melder: {0}",
        "kauft.mehr" to "und {0} weitere",
        // Holdings of a company
        "beteil.quelle" to "SEC Schedule 13D/13G, {0}",
        // Money market funds
        "mmf.label" to "Geldmarktfonds",
        "mmf.repo" to "davon Repo",
        "mmf.treasury" to "davon Treasuries",
        "mmf.vor" to "{0} Mrd. zum Vormonat",
        "mmf.info" to "Geldmarktfonds legen das Geld von Haushalten und Firmen kurzfristig an, vor allem in Staatsanleihen und Repo-Geschäften (Kredite gegen Wertpapiere). Wächst ihr Vermögen, liegt mehr Geld im Dollar-Geldmarkt. Monatsdaten aus Form N-MFP der SEC.",
        "mmf.quelle" to "Geldmarktfonds: OFR (US-Finanzministerium) aus Form N-MFP der SEC",
        // Form ADV of the managers
        "adv.raum" to "Verwaltetes Vermögen (ADV)",
        "adv.kunden" to "Kunden (ADV)",
        "adv.mitarbeiter" to "Mitarbeiter (ADV)",
        "adv.sitz" to "Sitz (ADV)",
        "adv.eintrag" to "ADV-Eintrag",
        "adv.link" to "Form ADV bei IAPD",
        "adv.quelle" to "Form ADV laut SEC, Stand {0}. Die SEC prüft die Angaben nicht.",
        "adv.info" to "Anlageberater melden ihr Geschäft mit Form ADV. Das verwaltete Vermögen ist der Bruttobetrag nach Item 5.F, die Kundenzahl die Summe der Kundenarten in Item 5.D. Berkshire Hathaway, Stiftungen und Staatsfonds sind keine Anlageberater und stehen nicht im Verzeichnis.",
    )

    private val EN = mapOf(
        "ruht" to "SEC not reachable right now, next try {0}",
        "ft.art" to "Keyword “{0}”",
        "ft.meldung" to "Keyword “{0}” in {1} dated {2}",
        "ft.meldung.n" to "Keyword “{0}” in {3} new filings, latest {1} dated {2}",
        "ft.kopf" to "Keywords in SEC filings",
        "ft.label" to "Keyword, e.g. going concern",
        "ft.neu" to "Add keyword",
        "ft.hinweis" to "The app checks EDGAR full-text search once a day.",
        "ausl.titel" to "6-K and 20-F: flags ({0})",
        "ausl.info" to "Foreign companies file with the SEC on 6-K and 20-F instead of 8-K and 10-K. A 6-K has no item numbers. The app searches the filings of the last 180 days for phrases on going concern doubt, listing at risk, reverse splits, capital raises and restated financials. A hit means the phrase appears in the text. The document shows whether it applies to the company.",
        "ausl.art.ZWEIFEL" to "Going concern doubt",
        "ausl.art.NOTIERUNG" to "Listing at risk",
        "ausl.art.KORREKTUR" to "Restated financials",
        "ausl.art.ZUSAMMENLEGUNG" to "Reverse split",
        "ausl.art.KAPITAL" to "Capital raise",
        "erst.kopf" to "New insiders (Form 3)",
        "erst.rolle.S" to "Top executive",
        "erst.rolle.F" to "Officer",
        "erst.rolle.A" to "Director",
        "erst.rolle.N" to "Owner of over 10 %",
        "erst.stueck" to "holds {0} shares",
        "erst.marke" to "First filing {0} (Form 3)",
        "kauft.kopf" to "Who is buying (90 days)",
        "kauft.insider" to "Insiders: {0}",
        "kauft.aktiv" to "13D filers: {0}",
        "kauft.mehr" to "and {0} more",
        "beteil.quelle" to "SEC Schedule 13D/13G, {0}",
        "mmf.label" to "Money market funds",
        "mmf.repo" to "of which repo",
        "mmf.treasury" to "of which Treasuries",
        "mmf.vor" to "{0} bn vs. prior month",
        "mmf.info" to "Money market funds invest the short-term cash of households and companies, mostly in Treasuries and repo (loans against securities). When their assets grow, more cash sits in the dollar money market. Monthly data from SEC Form N-MFP.",
        "mmf.quelle" to "Money market funds: OFR (US Treasury) from SEC Form N-MFP",
        "adv.raum" to "Regulatory assets (ADV)",
        "adv.kunden" to "Clients (ADV)",
        "adv.mitarbeiter" to "Employees (ADV)",
        "adv.sitz" to "Based in (ADV)",
        "adv.eintrag" to "ADV entry",
        "adv.link" to "Form ADV at IAPD",
        "adv.quelle" to "Form ADV per SEC, as of {0}. The SEC does not verify the data.",
        "adv.info" to "Investment advisers report their business on Form ADV. Regulatory assets are the gross amount from Item 5.F, the client count is the sum of the client types in Item 5.D. Berkshire Hathaway, foundations and sovereign funds are not investment advisers and are not in the directory.",
    )
}
