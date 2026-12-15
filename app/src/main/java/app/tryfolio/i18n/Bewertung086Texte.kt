package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Durchsicht 0.86 zu Bewertung und Kennzahlen: Zeile Bewertung der Wertpapierseite, Spanne der Modelle,
// Lynch-Typ bei Basiseffekt, Branchen-KGV ohne Urteil, Hinweise zu Kennzahlen mit zwei Quellen. Ein Schluessel je Text,
// Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Bewertung086Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Zeile Bewertung: dieselben zwei Zahlen wie im Blatt (im Kurs steckendes Wachstum, bisheriges oder erwartetes)
        "z.wachstum.bisher" to "Im Kurs stecken {0} Gewinnwachstum pro Jahr, bisher {1}",
        "z.wachstum.bisherJahre" to "Im Kurs stecken {0} Gewinnwachstum pro Jahr, bisher {1} ({2} bis {3})",
        "z.wachstum.erwartet" to "Im Kurs stecken {0} Gewinnwachstum pro Jahr, erwartet {1}",
        "z.wachstum.nur" to "Im Kurs stecken {0} Gewinnwachstum pro Jahr",
        "z.ueber" to "über {0}",
        "z.unter" to "unter {0}",
        // Spanne der Modelle: Band der mittleren Hälfte, Enden des Balkens
        "kern.haelfte" to "Mittlere Hälfte {0} bis {1}",
        "lage.UNTER_SPANNE" to "Kurs unter der mittleren Hälfte",
        "lage.IN_SPANNE" to "Kurs in der mittleren Hälfte",
        "lage.UEBER_SPANNE" to "Kurs über der mittleren Hälfte",
        "bal.tief" to "Niedrigster {0}",
        "bal.hoch" to "Höchster {0}",
        "zeile.mal" to "{0}×",
        "herl.spanne.ueber" to "Alle {0} Modellwerte liegen unter dem Kurs, und der Kurs liegt mindestens {1} über dem Median. Dann gilt Überbewertet.",
        "herl.spanne.unter" to "Alle {0} Modellwerte liegen über dem Kurs, und der Kurs liegt mindestens {1} unter dem Median. Dann gilt Unterbewertet.",
        "regel.spanne" to "Liegt der Kurs über allen Modellwerten und mindestens {0} über dem Median, gilt Überbewertet.",
        "ein.uneinheitlich" to "Uneinheitlich",
        "set.titel" to "Bewertungsmodelle",
        "set.erp.titel" to "Risikoprämie nach Damodaran",
        "set.erp.unter" to "Aus: fest 5 %. An: implizite Prämie des S&P 500 (letztes Jahresende).",
        "set.omega.titel" to "Überrendite bleibt je Jahr",
        "set.omega.unter" to "Residualeinkommen: 90 % ist Standard, 100 % lässt sie nicht abklingen.",
        "unsicher.NORMAL" to "Unsicherheit normal, {0} Modelle",
        "unsicher.ERHOEHT" to "Unsicherheit erhöht, {0} Modelle",
        "grenze.uneinheitlich" to "Uneinheitlich heißt: die Modelle widersprechen sich",
        "regel.uneinheitlich" to "Liegen die Modellwerte weit auseinander, zeigt die App Uneinheitlich. Es zählt das Verhältnis von oberem zu unterem Viertel (mehr als {1}-mal). So kippt ein einzelner Ausreißer das Urteil nicht. Ein Median allein wäre dann irreführend.",
        // Lynch-Typ: das Gewinnwachstum kommt aus einem niedrigen Startjahr
        "ly.basis" to "Gewinn {0} pro Jahr nach einem niedrigen Startjahr, Umsatz {1}",
        // Branchen-KGV ohne Urteil
        "b.neutral.ausreisser" to "Ausreißerwert, kein Vergleich",
        "b.neutral.land" to "Branche in den USA, kein Vergleich",
        // Bewertungsband: wenige Berichte
        "d3.duenn" to "Wenige Berichte, der Median trägt nur begrenzt",
        // Kennzahlen mit zweitem Wert in einem Blatt
        "kz.leerTage.hint" to "Wert der Quelle, das Blatt Leerverkäufe nennt ihn je Meldetag",
        "kz.evEbitda.hint" to "Aus Daten der Quelle (12 Monate), das Blatt Bewertung rechnet aus den Abschlüssen",
        "kz.forwardPe.hint" to "geschätzt",
    )

    private val EN = mapOf(
        "z.wachstum.bisher" to "The price implies {0} earnings growth per year, so far {1}",
        "z.wachstum.bisherJahre" to "The price implies {0} earnings growth per year, so far {1} ({2} to {3})",
        "z.wachstum.erwartet" to "The price implies {0} earnings growth per year, expected {1}",
        "z.wachstum.nur" to "The price implies {0} earnings growth per year",
        "z.ueber" to "above {0}",
        "z.unter" to "below {0}",
        "kern.haelfte" to "Middle half {0} to {1}",
        "lage.UNTER_SPANNE" to "Price below the middle half",
        "lage.IN_SPANNE" to "Price within the middle half",
        "lage.UEBER_SPANNE" to "Price above the middle half",
        "bal.tief" to "Lowest {0}",
        "bal.hoch" to "Highest {0}",
        "zeile.mal" to "{0}×",
        "herl.spanne.ueber" to "All {0} model values are below the price, and the price is at least {1} above the median. Then Overvalued applies.",
        "herl.spanne.unter" to "All {0} model values are above the price, and the price is at least {1} below the median. Then Undervalued applies.",
        "regel.spanne" to "If the price is above all model values and at least {0} above the median, the rating is Overvalued.",
        "ein.uneinheitlich" to "Mixed",
        "set.titel" to "Valuation models",
        "set.erp.titel" to "Risk premium after Damodaran",
        "set.erp.unter" to "Off: fixed 5%. On: implied premium of the S&P 500 (latest year end).",
        "set.omega.titel" to "Excess return kept per year",
        "set.omega.unter" to "Residual income: 90% is standard, 100% does not let it fade.",
        "unsicher.NORMAL" to "Uncertainty normal, {0} models",
        "unsicher.ERHOEHT" to "Uncertainty elevated, {0} models",
        "grenze.uneinheitlich" to "Mixed means the models contradict each other",
        "regel.uneinheitlich" to "If the model values are far apart, the app shows Mixed. The ratio of upper to lower quartile counts (more than {1} times). A single outlier then does not flip the verdict. A median alone would be misleading then.",
        "ly.basis" to "Earnings {0} per year after a low starting year, revenue {1}",
        "b.neutral.ausreisser" to "Outlier value, no comparison",
        "b.neutral.land" to "US industry, no comparison",
        "d3.duenn" to "Few reports, the median is only a rough guide",
        "kz.leerTage.hint" to "Value of the data provider, the short interest sheet lists it per reporting date",
        "kz.evEbitda.hint" to "From provider data (12 months), the valuation sheet calculates from the filings",
        "kz.forwardPe.hint" to "estimated",
    )
}
