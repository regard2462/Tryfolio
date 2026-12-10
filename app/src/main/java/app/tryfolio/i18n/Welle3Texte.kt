package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte von Welle 3 (0.88, 08.12.2026): ESEF-Herkunft, Rueckblick der Signale (Trefferquote) und
// "Dossier kopieren". Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht die Schluessel beider Sprachen.
// Die Hinweise zu Urteilen (tq.hinweis, do.fuss) stehen nur in der offenen Fassung.
internal object Welle3Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // ESEF-Abschluesse
        "esef.herkunft.wert" to "ESEF-Abschlüsse, filings.xbrl.org",
        "esef.erklaerung" to "Yahoo hat diese Zahlen nicht geliefert. Die App hat sie aus dem letzten Jahresabschluss der Firma übernommen, den die Firma im europäischen Einheitsformat ESEF veröffentlicht hat (Sammlung filings.xbrl.org von XBRL International).\n\n" +
            "Die Firma wird über ihre LEI gefunden. Übernommen werden nur leere Felder: Umsatz, Gewinn, Eigenkapital und Schulden. Schulden sind verzinsliche Verbindlichkeiten ohne Leasing, soweit die Firma sie so ausweist.",
        // Rueckblick der Signale
        "tq.titel" to "Rückblick der Signale",
        "tq.kern" to "{0} Arten",
        "tq.kern1" to "1 Art",
        "tq.art.INSIDER_KAUF" to "Insiderkäufe",
        "tq.art.INSIDER_VERKAUF" to "Insiderverkäufe",
        "tq.art.ACHTK" to "8-K-Warnzeichen",
        "tq.zeile" to "{0}, {1} Monate",
        "tq.wert" to "{0} von {1}",
        "tq.hoeher" to "Kurs danach höher",
        "tq.tiefer" to "Kurs danach tiefer",
        "tq.vergleich" to "Alle Tage {0}",
        "tq.info" to "Zählt bei diesem Wert, wie oft der Kurs nach einem früheren Signal in die gezeigte Richtung lief, drei und sechs Monate nach dem Tag der Meldung. Daneben steht, wie oft der Kurs an einem beliebigen Tag in dieser Richtung lief.\n\n" +
            "Gezeigt wird ab drei Fällen. Signale im Abstand von weniger als 30 Tagen zählen einmal. Kleine Zahlen sind oft Zufall, der Rückblick sagt nichts über die Zukunft.",
        "tq.hinweis" to "Keine Anlageberatung.",
        // Dossier kopieren
        "do.menue" to "Dossier kopieren",
        "do.menue.hint" to "Kennzahlen, Signale und Quellen als Text",
        "do.kopiert" to "Dossier kopiert",
        "do.fehler" to "Dossier konnte nicht erstellt werden",
        "do.stand" to "Stand {0}",
        "do.kurs" to "Kurs",
        "do.aenderung" to "Veränderung zum Vortag",
        "do.kennzahlen" to "Kennzahlen",
        "do.kgv" to "KGV",
        "do.kgvErw" to "Erwartetes KGV",
        "do.kbv" to "KBV",
        "do.kuv" to "KUV",
        "do.evEbitda" to "EV/EBITDA",
        "do.boersenwert" to "Börsenwert",
        "do.unternehmenswert" to "Unternehmenswert",
        "do.gewinnJeAktie" to "Gewinn je Aktie",
        "do.jahr" to "Geschäftsjahr {0}",
        "do.umsatz" to "Umsatz",
        "do.nettogewinn" to "Nettogewinn",
        "do.bilanzsumme" to "Bilanzsumme",
        "do.piotroski" to "Piotroski-Wert",
        "do.altman" to "Altman Z-Wert",
        "do.bewertung" to "Bewertung",
        "do.urteil" to "{0}, Kursziel {1}, Sicherheitsmarge {2}",
        "do.modelle" to "Modelle",
        "do.analysten" to "Analysten",
        "do.analystenZeile" to "{0} Analysten, Note {1} (1 bis 5, 1 am besten)",
        "do.ziele" to "Kursziel {0} bis {1}, Mittel {2}",
        "do.insider" to "Insider",
        "do.kauf" to "Kauf",
        "do.verkauf" to "Verkauf",
        "do.waage" to "Für und Wider",
        "do.dafuer" to "Dafür",
        "do.dagegen" to "Dagegen",
        "do.halter" to "Größte Halter",
        "do.news" to "Nachrichten",
        "do.quellen" to "Quellen",
        "do.fuss" to "Keine Anlageberatung. Einstufungen sind Rechenergebnisse nach festen Regeln.",
    )

    private val EN = mapOf(
        "esef.herkunft.wert" to "ESEF reports, filings.xbrl.org",
        "esef.erklaerung" to "Yahoo did not provide these figures. The app took them from the company's latest annual report, which the company published in the European single format ESEF (collection filings.xbrl.org by XBRL International).\n\n" +
            "The company is found through its LEI. Only empty fields are filled: revenue, profit, equity and debt. Debt means interest-bearing liabilities without leases, as far as the company reports them that way.",
        "tq.titel" to "Signal track record",
        "tq.kern" to "{0} types",
        "tq.kern1" to "1 type",
        "tq.art.INSIDER_KAUF" to "Insider purchases",
        "tq.art.INSIDER_VERKAUF" to "Insider sales",
        "tq.art.ACHTK" to "8-K warning signs",
        "tq.zeile" to "{0}, {1} months",
        "tq.wert" to "{0} of {1}",
        "tq.hoeher" to "Price higher afterwards",
        "tq.tiefer" to "Price lower afterwards",
        "tq.vergleich" to "All days {0}",
        "tq.info" to "Counts for this stock how often the price moved in the shown direction three and six months after an earlier signal, measured from the day of the filing. Next to it: how often the price moved in that direction from any day.\n\n" +
            "Shown from three cases. Signals less than 30 days apart count once. Small numbers are often chance, the look back says nothing about the future.",
        "tq.hinweis" to "Not investment advice.",
        "do.menue" to "Copy dossier",
        "do.menue.hint" to "Key figures, signals and sources as text",
        "do.kopiert" to "Dossier copied",
        "do.fehler" to "Dossier could not be created",
        "do.stand" to "As of {0}",
        "do.kurs" to "Price",
        "do.aenderung" to "Change since previous close",
        "do.kennzahlen" to "Key figures",
        "do.kgv" to "P/E",
        "do.kgvErw" to "Forward P/E",
        "do.kbv" to "P/B",
        "do.kuv" to "P/S",
        "do.evEbitda" to "EV/EBITDA",
        "do.boersenwert" to "Market cap",
        "do.unternehmenswert" to "Enterprise value",
        "do.gewinnJeAktie" to "Earnings per share",
        "do.jahr" to "Fiscal year {0}",
        "do.umsatz" to "Revenue",
        "do.nettogewinn" to "Net income",
        "do.bilanzsumme" to "Total assets",
        "do.piotroski" to "Piotroski score",
        "do.altman" to "Altman Z-score",
        "do.bewertung" to "Valuation",
        "do.urteil" to "{0}, price target {1}, margin of safety {2}",
        "do.modelle" to "Models",
        "do.analysten" to "Analysts",
        "do.analystenZeile" to "{0} analysts, rating {1} (1 to 5, 1 is best)",
        "do.ziele" to "Price target {0} to {1}, mean {2}",
        "do.insider" to "Insiders",
        "do.kauf" to "Purchase",
        "do.verkauf" to "Sale",
        "do.waage" to "Pros and cons",
        "do.dafuer" to "Pro",
        "do.dagegen" to "Con",
        "do.halter" to "Largest holders",
        "do.news" to "News",
        "do.quellen" to "Sources",
        "do.fuss" to "Not investment advice. Ratings are results of fixed rules.",
    )
}
