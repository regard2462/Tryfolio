package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Rueckfaelle hinter Yahoo (SEC-Kennzahlen, Halter aus 13D und 13G, geschaetztes KGV). Ein
// Schluessel je Text, Platzhalter {0}, {1} fuer Werte.
object RueckfallTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der Sprache der App
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    fun alle(deutsch: Boolean): Map<String, String> = if (deutsch) DE else EN

    private val DE = mapOf(
        // Kennzahlen aus den SEC-Abschlüssen
        "herkunft" to "Ergänzte Werte",
        "herkunft.wert" to "SEC, eigene Rechnung",
        "herkunft.erklaerung" to "Yahoo hat diese Zahlen nicht geliefert. Die App hat sie aus den Abschlüssen der US-Börsenaufsicht SEC selbst gerechnet.\n\n" +
            "• KGV: Kurs geteilt durch den Gewinn je Aktie der letzten zwölf Monate\n" +
            "• KBV: Börsenwert geteilt durch das Eigenkapital\n" +
            "• Börsenwert: Kurs mal Zahl der Aktien laut Deckblatt\n" +
            "• Margen: Gewinn geteilt durch Umsatz\n" +
            "• Gerechnet sind nur Felder, die bei Yahoo leer sind",
        "halter.meldungen" to "Anteile laut Meldungen bei der SEC (Schedule 13D und 13G), weil Yahoo keine Halter nennt. Gemeldet wird ab 5 Prozent.",
        // Geschätztes erwartetes KGV
        "kgvS.zusatz" to "geschätzt",
        "kgvS.kopf" to "Eigene Schätzung der App, kein Wert von Yahoo und keine Prognose der Analysten für das KGV. Yahoo nennt für diese Aktie kein erwartetes KGV.",
        "kgvS.ANALYSTENGEWINN" to "• Erwarteter Gewinn je Aktie laut Analysten: {0}\n• Kurs {1} geteilt durch {0}: KGV {2}",
        "kgvS.ANALYSTENWACHSTUM" to "• Gewinn je Aktie der letzten zwölf Monate: {3}\n• Erwartetes Gewinnwachstum laut Analysten: {4}\n" +
            "• Erwarteter Gewinn je Aktie: {3} mal (1 plus {4}) = {0}\n• Kurs {1} geteilt durch {0}: KGV {2}",
        "kgvS.EIGENER_TREND" to "• Gewinn je Aktie der letzten zwölf Monate: {3}\n• Mittleres Gewinnwachstum der Jahresgewinne (Median aus {5} Jahreswerten): {4}\n" +
            "• Erwarteter Gewinn je Aktie: {3} mal (1 plus {4}) = {0}\n• Kurs {1} geteilt durch {0}: KGV {2}",
        "kgvS.UMSATZ_MARGE" to "• Umsatz der letzten zwölf Monate: {6}\n• Erwartetes Umsatzwachstum laut Analysten: {4}\n• Nettomarge: {7}\n• Aktien: {8}\n" +
            "• Erwarteter Gewinn je Aktie: Umsatz mal (1 plus {4}) mal Marge geteilt durch Aktien = {0}\n• Kurs {1} geteilt durch {0}: KGV {2}",
        "kgvS.deckel" to "Das Wachstum ist auf höchstens plus 40 und mindestens minus 40 Prozent im Jahr begrenzt.",
    )

    private val EN = mapOf(
        "herkunft" to "Supplemented values",
        "herkunft.wert" to "SEC, own calculation",
        "herkunft.erklaerung" to "Yahoo did not provide these figures. The app calculated them itself from the filings with the US regulator SEC.\n\n" +
            "• P/E: price divided by earnings per share of the last twelve months\n" +
            "• P/B: market cap divided by equity\n" +
            "• Market cap: price times the number of shares on the cover page\n" +
            "• Margins: profit divided by revenue\n" +
            "• Only fields that are empty at Yahoo are calculated",
        "halter.meldungen" to "Stakes from SEC filings (Schedule 13D and 13G) because Yahoo lists no holders. Filings start at 5 percent.",
        "kgvS.zusatz" to "estimated",
        "kgvS.kopf" to "The app's own estimate, not a value from Yahoo and not an analyst forecast of the P/E. Yahoo gives no expected P/E for this stock.",
        "kgvS.ANALYSTENGEWINN" to "• Expected earnings per share according to analysts: {0}\n• Price {1} divided by {0}: P/E {2}",
        "kgvS.ANALYSTENWACHSTUM" to "• Earnings per share of the last twelve months: {3}\n• Expected earnings growth according to analysts: {4}\n" +
            "• Expected earnings per share: {3} times (1 plus {4}) = {0}\n• Price {1} divided by {0}: P/E {2}",
        "kgvS.EIGENER_TREND" to "• Earnings per share of the last twelve months: {3}\n• Average growth of annual earnings (median of {5} yearly figures): {4}\n" +
            "• Expected earnings per share: {3} times (1 plus {4}) = {0}\n• Price {1} divided by {0}: P/E {2}",
        "kgvS.UMSATZ_MARGE" to "• Revenue of the last twelve months: {6}\n• Expected revenue growth according to analysts: {4}\n• Net margin: {7}\n• Shares: {8}\n" +
            "• Expected earnings per share: revenue times (1 plus {4}) times margin divided by shares = {0}\n• Price {1} divided by {0}: P/E {2}",
        "kgvS.deckel" to "Growth is capped at plus 40 and minus 40 percent a year.",
    )
}
