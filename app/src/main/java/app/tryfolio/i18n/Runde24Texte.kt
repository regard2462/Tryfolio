package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Runde 24 (Wünsche vom 22.11.2026): kurze Erklärungen, die nur beim Antippen aufklappen.
// Ein Schlüssel je Text, Platzhalter {0}, {1}.
internal object Runde24Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "lev.frage" to "Was bedeuten die Punkte?",
        "lev.erkl" to "Levermann vergibt Punkte für Qualität, Kursverlauf und Stimmung und ergibt keinen fairen Preis. Die Bewertungsmodelle rechnen je einen fairen Preis, aus denen der Median entsteht. Jedes Kriterium bringt +1, 0 oder −1 Punkt. Die Summe wägt Plus- und Minuspunkte ab. Rechts der Markierung im Balken sieht die Methode ein Kaufsignal. Keine Anlageberatung.",
        "pz.erkl" to "Zählt, wie viele Konjunkturzeichen positiv stehen. Über zwei Drittel positiv: Aktien voll gewichten. Ab der Hälfte: teilweise. Über zwei Drittel negativ: nicht investiert. Nach festen Regeln, keine Empfehlung.",
        "info.mehr" to "Mehr",
        "info.weniger" to "Weniger",
        "ev.uebertragung" to "Zur Übertragung (Webcast)",
        "au.kopf" to "Ausblick des Managements",
        "au.quelle" to "SEC-Pressemitteilung vom {0}",
        "tp.zeile" to "Protokoll der Telefonkonferenz",
        "tp.quelle.sec" to "SEC, Anlage zur 8-K",
        "tp.quelle.hf" to "Yahoo Finance, Datensatz defeatbeta",
        "tp.ende.sec" to "Quelle: SEC, Anlage zur 8-K vom {0}",
        "tp.ende.hf" to "Quelle: Yahoo Finance über den Datensatz defeatbeta/yahoo-finance-data (Hugging Face, Lizenz ODC-By), Stand {1}",
        "tp.quelle.eigen" to "Eigene Datei",
        "tp.ende.eigen" to "Quelle: eigene Datei vom {0}",
        "tp.vorbereitet" to "Vorbereitete Aussagen",
        "tp.fragen" to "Fragen und Antworten",
        "tp.mehr" to "Mehr",
        "tw.knopf" to "Top 20 als Watchlist anlegen",
        "tw.name" to "Top 20 {0}",
        "tw.fertig" to "Watchlist „{0}“ mit {1} Werten angelegt",
        "cw.knopf" to "Als Watchlist importieren",
        "wl.analyse" to "Als Portfolio analysieren",
        "wl.analyseUnter" to "Jeder Wert mit gleichem Betrag oder nach Gewicht, mit den Werkzeugen von Analytics, die für Listen rechnen",
        "wl.analyseLaedt" to "Kurse werden geladen …",
        "br.zeile" to "Sektor: {0}",
        "br.firmen" to "Größte Werte im US-Sektor, Anteil am Sektor",
        "br.firmenBranche" to "Größte Werte der US-Branche, Anteil an der Branche",
        "br.unter" to "Branchen im US-Sektor, Anteil am Sektor",
        "br.etfs" to "Größte ETFs",
        "br.fonds" to "Größte Fonds",
        "br.leer" to "Keine Daten zur Branche",
    )

    private val EN = mapOf(
        "lev.frage" to "What do the points mean?",
        "lev.erkl" to "Levermann awards points for quality, price trend and sentiment and gives no fair price. The valuation models each calculate a fair price, and their median is built from them. Each criterion gives +1, 0 or −1 point. The sum weighs the pluses against the minuses. Right of the mark in the bar the method signals a buy. Not investment advice.",
        "pz.erkl" to "Counts how many economic signs are positive. Over two thirds positive: fully invested. From half: partly. Over two thirds negative: not invested. Fixed rules, not a recommendation.",
        "info.mehr" to "More",
        "info.weniger" to "Less",
        "ev.uebertragung" to "To the webcast",
        "au.kopf" to "Management outlook",
        "au.quelle" to "SEC press release of {0}",
        "tp.zeile" to "Conference call transcript",
        "tp.quelle.sec" to "SEC, exhibit to the 8-K",
        "tp.quelle.hf" to "Yahoo Finance, defeatbeta dataset",
        "tp.ende.sec" to "Source: SEC, exhibit to the 8-K of {0}",
        "tp.ende.hf" to "Source: Yahoo Finance via the dataset defeatbeta/yahoo-finance-data (Hugging Face, license ODC-By), as of {1}",
        "tp.quelle.eigen" to "Own file",
        "tp.ende.eigen" to "Source: own file of {0}",
        "tp.vorbereitet" to "Prepared remarks",
        "tp.fragen" to "Questions and answers",
        "tp.mehr" to "More",
        "tw.knopf" to "Save top 20 as watchlist",
        "tw.name" to "Top 20 {0}",
        "tw.fertig" to "Watchlist “{0}” created with {1} stocks",
        "cw.knopf" to "Import as watchlist",
        "wl.analyse" to "Analyze as portfolio",
        "wl.analyseUnter" to "Every stock with the same amount or by weight, with the Analytics tools that work on lists",
        "wl.analyseLaedt" to "Loading prices …",
        "br.zeile" to "Sector: {0}",
        "br.firmen" to "Largest companies in the US sector, share of the sector",
        "br.firmenBranche" to "Largest companies in the US industry, share of the industry",
        "br.unter" to "Industries in the US sector, share of the sector",
        "br.etfs" to "Largest ETFs",
        "br.fonds" to "Largest funds",
        "br.leer" to "No industry data",
    )
}
