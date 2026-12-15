package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Nacharbeit vom 30.11.2026 (Offene Punkte). Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Offene3011Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Politikerseite: Erklaerung beim Antippen der Meldeverzug-Kennzahlen
        "mv.spaetInfo" to "Anteil der Geschäfte der letzten zwölf Monate, die später als 45 Tage nach dem Geschäft gemeldet wurden. Der STOCK Act schreibt die Meldung binnen 45 Tagen vor. Je höher der Anteil, desto älter sind die Informationen, wenn sie öffentlich werden.",
        // Bewertungsmodelle: Rueckfall auf den Jahresabschluss statt der letzten zwoelf Monate
        "bm.abschlussStatt" to "letzter Jahresabschluss, Werte der letzten 12 Monate fehlen (bis zu 12 Monate älter)",
        // Export: Depots, die sich nicht lesen liessen
        "ex.depotsFehlen" to "Achtung: Diese Depots ließen sich nicht lesen und fehlen in der Sicherung: {0}",
        // Export ETF: Nachbildung des Index
        "fonds.replikation" to "Nachbildung",
        "fonds.replikPhys" to "Physisch",
        "fonds.replikSwap" to "Swap (synthetisch)",
        // Anleihenblatt: Antippen der Kennzahl
        "an.stueckInfo" to "Der Teil des nächsten Kupons, der seit dem letzten Zahltag aufgelaufen ist. Wer die Anleihe kauft, zahlt ihn zum Kurs dazu und bekommt ihn mit dem Kupon zurück. Angegeben in Prozent des Nennwerts.",
        "an.durationInfo" to "Misst, wie stark der Kurs auf Zinsänderungen reagiert. Eine Duration von 2 Jahren heißt: Steigt die Rendite um 1 Prozentpunkt, fällt der Kurs um etwa 2 Prozent. Je länger die Laufzeit, desto höher der Wert.",
        "an.anstiegInfo" to "Gerechneter Kursverlust oder Kursgewinn, wenn die Rendite der Laufzeit sofort um 1 Prozentpunkt steigt. Der Wert folgt aus Kupon, Laufzeit und Zinskurve und ist genauer als die Duration allein.",
        "bm.abschlussExport" to "Basis Jahresabschluss statt letzter 12 Monate",
        "mv.medianInfo" to "Mittlere Zahl der Tage vom Geschäft bis zur veröffentlichten Meldung, über alle Geschäfte der letzten zwölf Monate. Die Hälfte der Geschäfte wurde schneller gemeldet, die andere Hälfte langsamer.",
    )

    private val EN = mapOf(
        "mv.spaetInfo" to "Share of the trades of the last twelve months that were reported more than 45 days after the trade. The STOCK Act requires filing within 45 days. The higher the share, the older the information is when it becomes public.",
        "bm.abschlussStatt" to "latest annual report, figures for the last 12 months are missing (up to 12 months older)",
        "ex.depotsFehlen" to "Warning: These portfolios could not be read and are missing from the backup: {0}",
        "fonds.replikation" to "Replication",
        "fonds.replikPhys" to "Physical",
        "fonds.replikSwap" to "Swap (synthetic)",
        "an.stueckInfo" to "The part of the next coupon that has built up since the last payment date. Whoever buys the bond pays it on top of the price and gets it back with the coupon. Shown as a percentage of face value.",
        "an.durationInfo" to "Measures how strongly the price reacts to interest rate changes. A duration of 2 years means: if the yield rises by 1 percentage point, the price falls by about 2 percent. The longer the maturity, the higher the value.",
        "an.anstiegInfo" to "Calculated price loss or gain if the yield for the maturity rises by 1 percentage point at once. The value follows from coupon, maturity and yield curve and is more precise than duration alone.",
        "bm.abschlussExport" to "Based on the annual report instead of the last 12 months",
        "mv.medianInfo" to "Typical number of days from the trade to the published filing, across all trades of the last twelve months. Half of the trades were reported faster, the other half slower.",
    )
}
