package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Beschriftungen der Diagramme (Paket F, 0.81): Legenden, Namen von Baendern, Einheiten. Ein Schluessel je Text,
// Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object DiagrammTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der gewaehlten Sprache
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Rueckblick der Warnzeichen: Balken der Rueckgaenge, Kapitalkurve
        "wr.ab20" to "Rückgang ab 20 %",
        "wr.monate" to "Monate vor dem Hoch",
        "wr.ab10" to "Rückgang ab 10 %",
        "wr.phase" to "Warnphase",
        // Lage: Zinsen, Klima
        "zins.verlauf" to "Erwarteter Leitzins je Monat",
        "enso.nino" to "El Niño",
        "enso.nina" to "La Niña",
        // Unternehmens-Heatmap
        "tm.flaeche" to "Fläche: Börsenwert",
        "tm.heute" to "Heute {0}",
        "tm.kgv" to "Dritte Zeile: KGV",
        // Lange Sicht
        "lang.log" to "log. Skala",
        // Trends
        "bd.titel" to "Aus {0} wären",
        "tr.erw" to "Erwähnungen",
        "tr.kurs" to "Kurs",
        // Eigentuemer und Rechte
        "gat.stimmen" to "Stimmenanteil",
        "hv.zust" to "Zustimmung",
        // Entnahmeplan
        "ep.start" to "Start",
        "ep.jahr" to "Jahr {0}",
        // Lage und Globus
        "lg.ruhig" to "Unauffällig",
        "lg.auff" to "Auffällig",
        "lg.stark" to "Stark auffällig",
        "gl.gesamt" to "Punkte aus fünf Bereichen: Wohlstand, Wachstum, Stabilität, Regierungsführung, Sicherheit.",
        // Spannen und Streifen
        "sp.minmax" to "Schlechtester bis bester Zeitraum",
        "sp.kasten" to "Mittlere Hälfte, Strich: Median",
        "st.band" to "5 bis 95 %",
        "st.kern" to "25 bis 75 %, Strich: Median",
        "st.echt" to "Echter Verlauf",
        // Renditemuster, Optionsrechner
        "an.staerker" to "Danach stärker",
        "an.schwaecher" to "Danach schwächer",
        "gv.verfall" to "Bei Verfall",
        "gv.band" to "Erwartete Spanne",
        // Quartalszahlen, Strategietest
        "eps.titel" to "Gewinn je Aktie gegenüber Schätzung, je Quartal",
        "eps.ueber" to "Übertroffen",
        "eps.verfehlt" to "Verfehlt",
        "hist.achse" to "Rendite pro Jahr",
        // Fed, FDA
        "fed.punkt" to "Teilnehmer",
        "fed.median" to "Median",
        "fda.monate" to "12 Monate",
        "dv.preis" to "Preis",
        "kor.gleich" to "Gleichläufig",
        "kor.gegen" to "Gegenläufig",
        "eng.jetzt" to "Letzte 12 Monate",
        "eng.vorjahr" to "Vorjahr",
        "ph.vor" to "Vorsprung vor Halten",
        "ph.rueck" to "Rückstand",
        "vg.kauf" to "Kauf",
        "vg.halte" to "{0}: Börse seit {1} zu, gestrichelt der letzte Kurs",
        "vg.verkauf" to "Verkauf",
        "vg.teilverkauf" to "Teilverkauf",
        "wf.basis" to "Start {0}, log.",
        // Intraday
        "id.ziel" to "Ziel",
        "id.offen" to "Offen",
        "id.stopp" to "Stopp",
        "id.quote" to "Nötige Quote",
        "id.mitte" to "Mittlerer Pfad",
        "id.band50" to "Hälfte der Pfade",
        "id.band90" to "90 % der Pfade",
        "id.einstieg" to "Einstieg",
    )

    private val EN = mapOf(
        "wr.ab20" to "Decline of 20 % or more",
        "wr.monate" to "Months before the peak",
        "wr.ab10" to "Decline of 10 % or more",
        "wr.phase" to "Warning phase",
        "zins.verlauf" to "Expected policy rate by month",
        "enso.nino" to "El Niño",
        "enso.nina" to "La Niña",
        "tm.flaeche" to "Area: market cap",
        "tm.heute" to "Today {0}",
        "tm.kgv" to "Third line: P/E",
        "lang.log" to "log. scale",
        "bd.titel" to "{0} would have become",
        "tr.erw" to "Mentions",
        "tr.kurs" to "Price",
        "gat.stimmen" to "Voting share",
        "hv.zust" to "Approval",
        "ep.start" to "Start",
        "ep.jahr" to "Year {0}",
        "lg.ruhig" to "Normal",
        "lg.auff" to "Notable",
        "lg.stark" to "Very notable",
        "gl.gesamt" to "Points from five areas: prosperity, growth, stability, governance, security.",
        "sp.minmax" to "Worst to best period",
        "sp.kasten" to "Middle half, line: median",
        "st.band" to "5 to 95 %",
        "st.kern" to "25 to 75 %, line: median",
        "st.echt" to "Actual history",
        "an.staerker" to "Stronger afterwards",
        "an.schwaecher" to "Weaker afterwards",
        "gv.verfall" to "At expiry",
        "gv.band" to "Expected range",
        "eps.titel" to "EPS versus estimate, by quarter",
        "eps.ueber" to "Beat",
        "eps.verfehlt" to "Missed",
        "hist.achse" to "Return per year",
        "fed.punkt" to "Participant",
        "fed.median" to "Median",
        "fda.monate" to "12 months",
        "dv.preis" to "Price",
        "kor.gleich" to "Move together",
        "kor.gegen" to "Move opposite",
        "eng.jetzt" to "Last 12 months",
        "eng.vorjahr" to "Previous year",
        "ph.vor" to "Ahead of buy and hold",
        "ph.rueck" to "Behind",
        "vg.kauf" to "Buy",
        "vg.halte" to "{0}: market closed since {1}, dashed is the last price",
        "vg.verkauf" to "Sell",
        "vg.teilverkauf" to "Partial sale",
        "wf.basis" to "Start {0}, log.",
        "id.ziel" to "Target",
        "id.offen" to "Open",
        "id.stopp" to "Stop",
        "id.quote" to "Required hit rate",
        "id.mitte" to "Median path",
        "id.band50" to "Half of the paths",
        "id.band90" to "90 % of the paths",
        "id.einstieg" to "Entry",
    )
}
