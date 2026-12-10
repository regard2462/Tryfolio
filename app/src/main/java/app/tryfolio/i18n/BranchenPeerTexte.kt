package app.tryfolio.i18n

import app.tryfolio.data.Lang

// [0.87] Texte fuer den Branchenvergleich (Peer-Band, Rangplatz), den Schalter fuer Ausreisser und die Median-Spalte im Aktienvergleich.
// Ein Schluessel je Text, Platzhalter {0}, {1}. Keine Gedankenstriche, keine Semikolons, kein (i)-Symbol.
object BranchenPeerTexte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Peer-Band je Vielfaches
        "peer.median" to "Branchenmedian",
        "peer.band" to "Mittlere Hälfte: {0} bis {1}",
        "peer.lage.ueber" to "Aktie {0} darüber (Branche: Jahr {1})",
        "peer.lage.unter" to "Aktie {0} darunter (Branche: Jahr {1})",
        "peer.lage.gleich" to "Aktie auf dem Median (Branche: Jahr {0})",
        "peer.lage.weit.ueber" to "Aktie weit darüber (Branche: Jahr {0})",
        "peer.lage.weit.unter" to "Aktie weit darunter (Branche: Jahr {0})",
        "peer.linie" to "Median Branche",
        "peer.erkl" to "Median von {0} Firmen der SEC-Branche {1} ({2}). Das Band zeigt die mittlere Hälfte der Firmen, vom 25. bis zum 75. Perzentil. Der Punkt ist das Vielfache der Aktie von heute, wie oben angezeigt. Die Firmen der Branche rechnen mit dem Börsenwert von heute durch die Jahreszahlen {3} bei der SEC.",
        // Rangplatz in der Branche
        "rang.titel" to "Rang in der Branche",
        "rang.hint" to "{0}, {1} Firmen",
        "rang.sic" to "SIC {0}",
        "rang.platz" to "Platz {0} von {1}",
        "rang.eigen" to "Wert {0} (Jahr {1}), {2}",
        "rang.richtung.niedrig" to "Platz 1 = günstigste",
        "rang.richtung.hoch" to "Platz 1 = höchste",
        "rang.roe" to "Eigenkapitalrendite",
        "rang.wachstum" to "Umsatzwachstum",
        "rang.erkl.niedrig" to "Platz 1 hat den niedrigsten Wert der Branche, also die günstigste Bewertung. Verglichen werden Kurse von heute mit den Jahreszahlen {0} der SEC.",
        "rang.erkl.hoch" to "Platz 1 hat den höchsten Wert der Branche. Verglichen werden die Jahreszahlen {0} der SEC.",
        "rang.erkl.titel" to "Die Branche ist der SIC-Code der Firma bei der SEC. Verglichen werden bis zu {0} Firmen mit Kürzel und Berichten in Dollar.",
        // Schalter im eigenen Verlauf
        "aus.schalter" to "Ausreißer ausblenden",
        "aus.hint.1" to "1 auffälliger Bericht",
        "aus.hint.n" to "{0} auffällige Berichte",
        // Median im Aktienvergleich
        "med.kopf" to "Median",
        "med.erkl" to "Mitte der verglichenen Werte je Zeile, ab drei Werten.",
    )

    private val EN = mapOf(
        "peer.median" to "Industry median",
        "peer.band" to "Middle half: {0} to {1}",
        "peer.lage.ueber" to "Stock {0} above (industry: year {1})",
        "peer.lage.unter" to "Stock {0} below (industry: year {1})",
        "peer.lage.gleich" to "Stock at the median (industry: year {0})",
        "peer.lage.weit.ueber" to "Stock far above (industry: year {0})",
        "peer.lage.weit.unter" to "Stock far below (industry: year {0})",
        "peer.linie" to "Industry median",
        "peer.erkl" to "Median of {0} companies in the SEC industry {1} ({2}). The band shows the middle half of the companies, from the 25th to the 75th percentile. The dot is the stock's multiple of today, as shown above. The industry companies use market value today divided by the annual figures {3} at the SEC.",
        "rang.titel" to "Rank in the industry",
        "rang.hint" to "{0}, {1} companies",
        "rang.sic" to "SIC {0}",
        "rang.platz" to "Rank {0} of {1}",
        "rang.eigen" to "Value {0} (year {1}), {2}",
        "rang.richtung.niedrig" to "Rank 1 = cheapest",
        "rang.richtung.hoch" to "Rank 1 = highest",
        "rang.roe" to "Return on equity",
        "rang.wachstum" to "Revenue growth",
        "rang.erkl.niedrig" to "Rank 1 has the lowest value in the industry, so the cheapest valuation. Today's prices are compared with the SEC annual figures {0}.",
        "rang.erkl.hoch" to "Rank 1 has the highest value in the industry. The SEC annual figures {0} are compared.",
        "rang.erkl.titel" to "The industry is the company's SIC code at the SEC. Up to {0} companies with a ticker and reports in dollars are compared.",
        "aus.schalter" to "Hide outliers",
        "aus.hint.1" to "1 unusual report",
        "aus.hint.n" to "{0} unusual reports",
        "med.kopf" to "Median",
        "med.erkl" to "Middle of the compared values in each row, from three values on.",
    )
}
