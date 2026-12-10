package app.tryfolio.i18n

// Texte zum Beneish-M-Score im Blatt „Bilanz“, 0.78. Ein Schluessel je Text, Platzhalter {0}, {1} fuer Werte.
internal object BeneishTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // Alle Schluessel einer Sprache (der Test vergleicht beide Sprachen)
    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "titel" to "Beneish-M-Score",
        "auffaellig" to "auffällig",
        "unauffaellig" to "unauffällig",
        "satz" to "Geschäftsjahr bis {0}. Über {1} auffällig. Statistischer Hinweis, kein Befund.",
        "teile" to "Jahr gegen Vorjahr, 1,00 = unverändert",
        "DSRI" to "Forderungen je Umsatz",
        "GMI" to "Bruttomarge, Vorjahr durch Jahr",
        "AQI" to "Übriges Vermögen je Bilanzsumme",
        "SGI" to "Umsatz",
        "DEPI" to "Abschreibungsquote, Vorjahr durch Jahr",
        "SGAI" to "Vertrieb und Verwaltung je Umsatz",
        "TATA" to "Abgrenzungen je Bilanzsumme",
        "LVGI" to "Schulden je Bilanzsumme",
        "info" to "Der Beneish-M-Score prüft acht Bilanzänderungen zum Vorjahr: Forderungen, Bruttomarge, sonstiges Vermögen, Umsatzwachstum, Abschreibungen, Vertriebs- und Verwaltungskosten, Schulden sowie Buchgewinne ohne Geldfluss.\n• Über {0} ähneln die Zahlen Firmen, die in Beneishs Studie (1999) Gewinne geschönt hatten.\n• Bei −1,78 trafen Beneish und Vorst (2022) 36 % von 313 SEC-Betrugsfällen, markierten aber auch 17 % sauberer Firmen. Auf einen Treffer kamen über 100 falsche Treffer.\n\nGrenzen: Der Wert ist nur ein Frühwarnzeichen, kein Beweis. Starkes Wachstum, Zukäufe oder ein Umbau heben ihn auch regulär. Abschreibungen umfassen hier auch immaterielle Werte. Für Banken, Versicherer und andere Finanzwerte ungeeignet.",
    )

    private val EN = mapOf(
        "titel" to "Beneish M-Score",
        "auffaellig" to "flagged",
        "unauffaellig" to "not flagged",
        "satz" to "Fiscal year to {0}. Flagged above {1}. A statistical hint, not a finding.",
        "teile" to "Year against prior year, 1.00 = unchanged",
        "DSRI" to "Receivables to revenue",
        "GMI" to "Gross margin, prior year over year",
        "AQI" to "Other assets to total assets",
        "SGI" to "Revenue",
        "DEPI" to "Depreciation rate, prior year over year",
        "SGAI" to "Selling and administration to revenue",
        "TATA" to "Accruals to total assets",
        "LVGI" to "Debt to total assets",
        "info" to "The Beneish M-Score checks eight changes in the financials against the prior year: receivables, gross margin, other assets besides current assets and property, revenue growth, depreciation, selling and administrative costs, debt and profit not yet backed by cash.\n• Above {0} the figures resemble firms that inflated their earnings in Beneish's study (1999).\n• At −1.78 Beneish and Vorst (2022) caught 36% of 313 SEC fraud cases but also flagged 17% of clean firm years. For every case found there were over 100 wrong flags.\n\nLimits: the value is only an early warning, not proof. Strong growth, acquisitions or a restructuring raise it even without inflated figures. Depreciation here includes intangibles. Not suited to banks, insurers and other financials.",
    )
}
