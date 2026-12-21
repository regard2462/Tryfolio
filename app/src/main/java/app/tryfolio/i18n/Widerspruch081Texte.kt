package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.Widerspruch

// Texts on contradictions on the security page (0.81): special situation, growth in two readings, reasons of the
// finances line, balance sheet line, separation of models and analysts, periods, Altman, options trading. One key per
// text, placeholders {0}, {1}; the test compares both languages.
internal object Widerspruch081Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Sentence on the special situation at the top of the assessments block; unterMedian as a fully formatted percentage.
    fun sondersatz(deutsch: Boolean, s: Widerspruch.Sonder, unterMedian: String): String {
        val grund = when {
            s.abschreibungen -> text(deutsch, "s.abschr")
            s.betriebsgewinn -> text(deutsch, "s.betrieb")
            else -> ""
        }
        return if (s.verlust) text(deutsch, "s.verlust", s.jahr.toString(), grund)
        else text(
            deutsch, "s.einbruch", s.jahr.toString(), grund, unterMedian,
            if (s.vorjahre > 1) text(deutsch, "s.vorjahre", s.vorjahre.toString()) else text(deutsch, "s.vorjahre.alle"),
        )
    }

    private val DE = mapOf(
        // Special situation
        "s.verlust" to "Nach Gewinnjahren gab es {0} einen Verlust{1}. Darum gehen die Urteile auseinander:\n• Kennzahlen auf Basis des letzten Jahres werten den Verlust streng\n• Mehrjahres-Modelle und Analysten mit Blick nach vorn sehen ihn kaum",
        "s.einbruch" to "Gewinn {0} um {2} unter dem Median {3}{1}. Darum gehen die Urteile auseinander:\n• Kennzahlen und Modelle mit dem letzten Jahr sehen den Einbruch und urteilen streng\n• Mehrjahres-Modelle und Analysten mit Blick nach vorn sehen ihn kaum",
        "s.vorjahre" to "der {0} Vorjahre",
        "s.vorjahre.alle" to "der Vorjahre",
        "s.abschr" to " (hohe Abschreibungen)",
        "s.betrieb" to " (Betriebsergebnis positiv, Sonderposten darunter)",
        // Models and analysts separate, with source
        "w.modelle" to "Bewertungsmodelle",
        "w.modelle.n" to "{0} Modelle, Median {1}",
        "w.analysten" to "Analystenkonsens",
        "w.an.n1" to "Meinung von 1 Analyst, Yahoo Finance",
        "w.an.n" to "Meinung von {0} Analysten, Yahoo Finance",
        "w.modAn" to "Eigene Modelle rechnen mit den Abschlüssen der Firma, Analysten schätzen die Zukunft. Beide Urteile können auseinanderliegen.",
        "w.kern.modelle" to "Eigene Modelle: {0}",
        "w.kern.analysten" to "Analysten: {0}",
        "w.stufe" to "Einstufung (Modelle und Waage)",
        // Finances line: reason of the traffic light
        "g.grund" to "Grund: {0}",
        "g.umsatz.faellt" to "Umsatz fällt um {0}",
        "g.umsatz.flach" to "Umsatz wächst kaum ({0})",
        "g.verlust" to "Verlust im Geschäftsjahr nach Gewinn im Vorjahr",
        "g.gewinn.faellt" to "Gewinn fällt um {0}",
        "g.gewinn.minus" to "Gewinn leicht rückläufig ({0})",
        "g.gewinn.minus2" to "Gewinn rückläufig ({0})",
        "g.ausreisser" to "Ausreißerjahr {0}. Wachstum pro Jahr ohne {0}: {1}, mit {0}: {2}. Median der übrigen Jahre: {3}",
        "g.ausreisser.median" to "Ausreißerjahr {0}. Median der Vorjahre: {1}",
        "g.na" to "nicht berechenbar",
        "g.titel" to "Finanzen\n(Jahreswerte)",
        "g.titelJahr" to "Finanzen\n(Geschäftsjahr {0}, zum Vorjahr)",
        // Balance sheet line: what is measured
        "b.titel" to "Bilanz (Geschäftsjahr {0})",
        "b.pio" to "Entwicklung: Piotroski {0} von {1}, {2}",
        "b.pio.ohne" to "Entwicklung: Piotroski {0} von {1}",
        "b.alt" to "Stand: Altman {0}",
        "b.schulden" to "Schulden kritisch",
        "b.stufe.STARK" to "stark",
        "b.stufe.MITTEL" to "mittel",
        "b.stufe.SCHWACH" to "schwach",
        "b.zone.SICHER" to "sicher",
        "b.zone.GRAU" to "Grauzone",
        "b.zone.GEFAEHRDET" to "gefährdet",
        // Periods
        "z.bewertung" to "Bewertung (letzte 12 Monate)",
        "z.bewertung.schnitt" to "Bewertung (Gewinn Ø bis 5 Jahre)",
        // Altman
        "a.nichtAnw" to "Altman-Z gilt für Immobilienfirmen nicht und wird nicht berechnet.",
        // Options trading
        "o.zuWenig" to "Zu wenig Handel für eine Aussage",
    )

    private val EN = mapOf(
        "s.verlust" to "After profitable years, {0} brought a loss{1}. That is why the verdicts diverge:\n• Figures based on the last year judge the loss harshly\n• Multi-year models and forward-looking analysts barely see it",
        "s.einbruch" to "Earnings in {0} are {2} below the median {3}{1}. That is why the verdicts diverge:\n• Figures and models using the last year see the slump and judge it harshly\n• Multi-year models and forward-looking analysts barely see it",
        "s.vorjahre" to "of the {0} prior years",
        "s.vorjahre.alle" to "of the prior years",
        "s.abschr" to " (large write-downs)",
        "s.betrieb" to " (operating result positive, one-off items below it)",
        "w.modelle" to "Valuation models",
        "w.modelle.n" to "{0} models, median {1}",
        "w.analysten" to "Analyst consensus",
        "w.an.n1" to "Opinion of 1 analyst, Yahoo Finance",
        "w.an.n" to "Opinion of {0} analysts, Yahoo Finance",
        "w.modAn" to "Own models calculate from the company's statements, analysts estimate the future. The two verdicts can differ.",
        "w.kern.modelle" to "Own models: {0}",
        "w.kern.analysten" to "Analysts: {0}",
        "w.stufe" to "Rating (models and net score)",
        "g.grund" to "Reason: {0}",
        "g.umsatz.faellt" to "Revenue falls by {0}",
        "g.umsatz.flach" to "Revenue barely grows ({0})",
        "g.verlust" to "Loss in the fiscal year after a profit the year before",
        "g.gewinn.faellt" to "Earnings fall by {0}",
        "g.gewinn.minus" to "Earnings slightly down ({0})",
        "g.gewinn.minus2" to "Earnings down ({0})",
        "g.ausreisser" to "Outlier year {0}. Growth per year without {0}: {1}, with {0}: {2}. Median of the other years: {3}",
        "g.ausreisser.median" to "Outlier year {0}. Median of the prior years: {1}",
        "g.na" to "not calculable",
        "g.titel" to "Financials\n(annual figures)",
        "g.titelJahr" to "Financials\n(fiscal year {0}, vs prior year)",
        "b.titel" to "Balance sheet (fiscal year {0})",
        "b.pio" to "Trend: Piotroski {0} of {1}, {2}",
        "b.pio.ohne" to "Trend: Piotroski {0} of {1}",
        "b.alt" to "Level: Altman {0}",
        "b.schulden" to "Debt critical",
        "b.stufe.STARK" to "strong",
        "b.stufe.MITTEL" to "medium",
        "b.stufe.SCHWACH" to "weak",
        "b.zone.SICHER" to "safe",
        "b.zone.GRAU" to "grey zone",
        "b.zone.GEFAEHRDET" to "distressed",
        "z.bewertung" to "Valuation (last 12 months)",
        "z.bewertung.schnitt" to "Valuation (earnings avg. up to 5 years)",
        "a.nichtAnw" to "Altman Z does not apply to real estate companies and is not calculated.",
        "o.zuWenig" to "Too little trading for a conclusion",
    )
}
