package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Wellenzaehlung und der Gewinnlinie im erweiterten Chart. Ein Schluessel je Text, Platzhalter {0}; der Test
// vergleicht beide Sprachen.
internal object ChartZusatzTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "ew.name" to "Elliott-Wellen",
        "ew.hinweis" to "Eigene Deutung, kein Signal. Studien finden keine belastbare Vorhersagekraft.",
        "ew.punkt" to "Tippe Punkt {0} an",
        "ew.punktOpt" to "Tippe Punkt {0} an, optional",
        "ew.regel2" to "Regelverstoß: Welle 2 setzt über den Anfang von Welle 1 hinaus zurück.",
        "ew.regel3" to "Regelverstoß: Welle 3 ist die kürzeste der Wellen 1, 3 und 5.",
        "ew.regel4" to "Regelverstoß: Welle 4 reicht in den Bereich von Welle 1.",
        "gl.name" to "Gewinnlinie",
        "gl.info" to "Zeigt, wo der Kurs läge, wenn der Gewinn je Aktie der letzten 12 Monate mit einem KGV (Kurs-Gewinn-Verhältnis) bewertet würde.",
        "gl.legende" to "Gewinnlinie (KGV {0})",
        "gl.legendeMedian" to "Gewinnlinie (KGV {0}, Median)",
        "gl.fest" to "KGV {0}",
        "gl.median" to "Eigener Median",
        "gl.keinMedian" to "Eigener Median: zu wenige Stichtage",
        "gl.laedt" to "Gewinndaten werden geladen",
        "gl.grund.keine" to "Keine Gewinndaten für diesen Wert",
        "gl.grund.verlust" to "Gewinn je Aktie nie positiv",
        "gl.grund.waehrung" to "Berichtswährung weicht von der Handelswährung ab",
    )

    private val EN = mapOf(
        "ew.name" to "Elliott waves",
        "ew.hinweis" to "Your own reading, not a signal. Studies find no reliable predictive power.",
        "ew.punkt" to "Tap point {0}",
        "ew.punktOpt" to "Tap point {0}, optional",
        "ew.regel2" to "Rule broken: wave 2 retraces beyond the start of wave 1.",
        "ew.regel3" to "Rule broken: wave 3 is the shortest of waves 1, 3 and 5.",
        "ew.regel4" to "Rule broken: wave 4 overlaps the range of wave 1.",
        "gl.name" to "Earnings line",
        "gl.info" to "Shows where the price would sit if the earnings per share of the last 12 months were valued at a P/E (price-to-earnings ratio).",
        "gl.legende" to "Earnings line (P/E {0})",
        "gl.legendeMedian" to "Earnings line (P/E {0}, median)",
        "gl.fest" to "P/E {0}",
        "gl.median" to "Own median",
        "gl.keinMedian" to "Own median: too few data points",
        "gl.laedt" to "Loading earnings data",
        "gl.grund.keine" to "No earnings data for this security",
        "gl.grund.verlust" to "Earnings per share never positive",
        "gl.grund.waehrung" to "Reporting currency differs from the trading currency",
    )
}
