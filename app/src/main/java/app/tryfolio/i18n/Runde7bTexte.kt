package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Korrekturen aus Runde 7b des Nutzertests (0.81): Wertpapierseite, Bewertung, Optionen, News, Copytrading, Termine, Chart,
// ETF-Heatmap, Depot und Handel. Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Runde7bTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Heatmap
        "hm.sonstigeAb" to "{0} Positionen ab Rang {1}, zusammen {2}",
        "hm.laedt" to "Die zehn größten Positionen. Der vollständige Bestand wird geladen.",
        // Bewertung, Einschätzungen im Überblick, Finanzen
        "a.verlust.kleiner" to "Verlust {0} kleiner",
        "a.verlust.groesser" to "Verlust {0} größer",
        "a.ausreisser.mitte" to "Ausreißerjahr {0} liegt zwischen erstem und letztem Jahr, das Wachstum pro Jahr ({1}) bleibt gleich. Median der übrigen Jahre: {2}",
        "a.hinweis.erholung" to "Verlust {0}, danach wieder Gewinn. Wachstum und Mehrjahresschnitt sind davon verzerrt, die Einschätzungen können deshalb auseinanderlaufen.",
        "a.hinweis.ausreisser" to "Ausreißerjahr {0}. Wachstum und Mehrjahresschnitt sind davon verzerrt, die Einschätzungen können deshalb auseinanderlaufen.",
        "a.hinweis.ohneModelle" to "Die Firma macht Verlust. Darum rechnen die eigenen Modelle nicht. Analysten schätzen die Zukunft.",
        "a.hinweis.duenn" to "Dünne Datenbasis: {0}. Die Einschätzungen sind wenig belastbar.",
        "a.duenn.analyst1" to "1 Analyst",
        "a.duenn.analysten" to "{0} Analysten",
        "a.duenn.modelle" to "{0} Modelle",
        "a.duenn.und" to "{0} und {1}",
        "a.modelle.n.duenn" to "Nur {0} Modelle, Median {1}",
        "a.stufe.duenn" to "Nur {0} Modelle, die Einstufung ist wenig belastbar.",
        // @@A-DE
        "b.news.buendelInfo" to "Fügt Quellen zu Chips und KI hinzu: IEEE Spectrum, BBC, CNBC, The Guardian. Die Marke Chips und KI steht auch ohne das Bündel an jeder passenden Meldung.",
        "b.news.farbigInfo" to "Die Kategorie an wichtigen Meldungen (Politik, Notenbanken, Märkte und andere) steht in eigener Farbe statt in Grau.",
        "b.chart.vergleichLinie" to "Im Vergleich zeigt der Chart Linien in Prozent.",
        // @@B-DE
        "c.fehlt1" to "1 Position fehlt, nicht handelbar: {0}",
        "c.fehltN" to "{0} Positionen fehlen, nicht handelbar: {1}",
        "c.umgerechnet" to "Anteile auf diese {0} Werte umgerechnet, Summe 100 %",
        "c.nennwert" to "Nennwert",
        "c.keineMeldung" to "Keine neuen Meldungen seit {0}",
        "c.invGekappt" to "Meldung {0}, Stand {1} · die {2} größten Positionen · {3}",
        "c.keineRendite" to "Keine Rendite",
        "c.keineRenditeInfo" to "Für diesen Investor liegt kein berechneter Verlauf aus den Meldungen vor. Bei Listen mit den 300 größten Positionen fehlt der Rest des Depots, weshalb sich keine Rendite des ganzen Depots bilden lässt.",
        "c.xetraEuro" to "Xetra, Kurs in Euro",
        // @@C-DE
        "d.fxKostet" to "kostet {0}",
        "d.dcKritisch" to "{0} kritisch",
        "d.dcAchtung" to "{0} Achtung",
        "d.dcHinweis1" to "1 Hinweis",
        "d.dcHinweise" to "{0} Hinweise",
        "d.dcDazu" to ", dazu {0}",
        // @@D-DE
    )

    private val EN = mapOf(
        // Heatmap
        "hm.sonstigeAb" to "{0} holdings from rank {1}, together {2}",
        "hm.laedt" to "The ten largest holdings. The full list is loading.",
        // Valuation, assessments overview, financials
        "a.verlust.kleiner" to "Loss {0} smaller",
        "a.verlust.groesser" to "Loss {0} larger",
        "a.ausreisser.mitte" to "Outlier year {0} lies between the first and last year, growth per year ({1}) stays the same. Median of the other years: {2}",
        "a.hinweis.erholung" to "Loss in {0}, profit again after that. Growth and the multi-year average are skewed by it, so the assessments can diverge.",
        "a.hinweis.ausreisser" to "Outlier year {0}. Growth and the multi-year average are skewed by it, so the assessments can diverge.",
        "a.hinweis.ohneModelle" to "The company makes a loss, so the own models do not calculate. Analysts estimate the future.",
        "a.hinweis.duenn" to "Thin data: {0}. The assessments are not very reliable.",
        "a.duenn.analyst1" to "1 analyst",
        "a.duenn.analysten" to "{0} analysts",
        "a.duenn.modelle" to "{0} models",
        "a.duenn.und" to "{0} and {1}",
        "a.modelle.n.duenn" to "Only {0} models, median {1}",
        "a.stufe.duenn" to "Only {0} models, the rating is not very reliable.",
        // @@A-EN
        "b.news.buendelInfo" to "Adds sources on chips and AI: IEEE Spectrum, BBC, CNBC, The Guardian. The Chips and AI tag appears on every matching story even without the bundle.",
        "b.news.farbigInfo" to "The category on important stories (politics, central banks, markets and others) appears in its own color instead of gray.",
        "b.chart.vergleichLinie" to "In a comparison the chart shows lines in percent.",
        // @@B-EN
        "c.fehlt1" to "1 holding is missing, not tradable: {0}",
        "c.fehltN" to "{0} holdings are missing, not tradable: {1}",
        "c.umgerechnet" to "Weights rescaled to these {0} holdings, total 100%",
        "c.nennwert" to "Notional",
        "c.keineMeldung" to "No new filings since {0}",
        "c.invGekappt" to "Filing {0}, as of {1} · the {2} largest positions · {3}",
        "c.keineRendite" to "No return",
        "c.keineRenditeInfo" to "There is no return series calculated from the filings for this investor. Lists with the 300 largest positions miss the rest of the portfolio, so no return for the whole portfolio can be built from them.",
        "c.xetraEuro" to "Xetra, priced in euros",
        // @@C-EN
        "d.fxKostet" to "costs {0}",
        "d.dcKritisch" to "{0} critical",
        "d.dcAchtung" to "{0} caution",
        "d.dcHinweis1" to "1 note",
        "d.dcHinweise" to "{0} notes",
        "d.dcDazu" to ", plus {0}",
        // @@D-EN
    )
}
