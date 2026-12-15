package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte fuer ETF-Ueberschneidung und Options-Volatilitaetskegel (0.84).
// Ein Schluessel je Text, Platzhalter {0}, {1} fuer Werte.
internal object EtfVola084Texte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // ETF-Ueberschneidung
        "ov.einstieg" to "Mit anderem ETF vergleichen",
        "ov.titel" to "ETF-Überschneidung",
        "ov.basis" to "Vergleich mit {0}",
        "ov.suche" to "ETF nach Name, Kürzel oder ISIN suchen",
        "ov.direkt" to "Direkt vergleichen: {0}",
        "ov.vorschlaege" to "ETF zum Vergleich wählen",
        "ov.laden" to "Bestände werden geladen",
        "ov.keineDaten" to "Für diesen Vergleich liegen nicht genügend Bestandsdaten vor.",
        "ov.gewichtet" to "Gewichtete Überschneidung",
        "ov.gemeinsam" to "Gemeinsame Positionen",
        "ov.anteilIn" to "Anteil in {0}",
        "ov.keineTreffer" to "Keine gemeinsamen Positionen gefunden.",
        "ov.groesste" to "Größte gemeinsame Positionen",
        "ov.spalteName" to "Position",
        "ov.spalteUeberlappung" to "Beide",
        "ov.anderer" to "Anderen ETF wählen",
        "ov.quelleNport" to "SEC N-PORT",
        "ov.quelleTop" to "Top 10",
        "ov.quelleBeideTop" to "Nur Top 10 je ETF verglichen, die gesamte Überschneidung liegt meist höher.",
        "ov.quelleBeideNport" to "Datenbasis: vollständige SEC-N-PORT-Bestände beider ETFs.",
        "ov.quelleHinweis" to "Datenbasis: {0} ({1}) und {2} ({3})",
        "ov.alle" to "Alle {0} zeigen",
        "ov.weniger" to "Weniger zeigen",

        // Options-Volatilitaetskegel
        "vk.titel" to "Volatilitätskegel",
        "vk.lage.NIEDRIG" to "IV günstig",
        "vk.lage.NORMAL" to "IV normal",
        "vk.lage.HOCH" to "IV hoch",
        "vk.legendeSpanne" to "Min bis Max",
        "vk.legendeKern" to "25 bis 75 %",
        "vk.legendeMedian" to "Median",
        "vk.legendeRv" to "Aktuelle RV",
        "vk.legendeIv" to "ATM-IV",
        "vk.tage" to "{0}T",
        "vk.spalteFenster" to "Fenster",
        "vk.spalteMin" to "Min",
        "vk.spalteMedian" to "Med.",
        "vk.spalteMax" to "Max",
        "vk.spalteRv" to "RV",
        "vk.spalteIv" to "IV",
        "vk.hinweis" to "Gemessene Schwankung (realisierte Volatilität, {0} Handelstage, aufs Jahr) gegen die Options-Erwartung (implizite Volatilität, ATM-IV).",
    )

    private val EN = mapOf(
        // ETF overlap
        "ov.einstieg" to "Compare with another ETF",
        "ov.titel" to "ETF overlap",
        "ov.basis" to "Comparing with {0}",
        "ov.suche" to "Search ETF by name, ticker or ISIN",
        "ov.direkt" to "Compare directly: {0}",
        "ov.vorschlaege" to "Choose an ETF to compare",
        "ov.laden" to "Loading holdings",
        "ov.keineDaten" to "Not enough holdings data available for this comparison.",
        "ov.gewichtet" to "Weighted overlap",
        "ov.gemeinsam" to "Common holdings",
        "ov.anteilIn" to "Share in {0}",
        "ov.keineTreffer" to "No common holdings found.",
        "ov.groesste" to "Largest common holdings",
        "ov.spalteName" to "Holding",
        "ov.spalteUeberlappung" to "Shared",
        "ov.anderer" to "Choose another ETF",
        "ov.quelleNport" to "SEC N-PORT",
        "ov.quelleTop" to "Top 10",
        "ov.quelleBeideTop" to "Only top 10 holdings per ETF compared, actual overlap is usually higher.",
        "ov.quelleBeideNport" to "Data basis: full SEC N-PORT holdings of both ETFs.",
        "ov.quelleHinweis" to "Data basis: {0} ({1}) and {2} ({3})",
        "ov.alle" to "Show all {0}",
        "ov.weniger" to "Show less",

        // Options volatility cone
        "vk.titel" to "Volatility cone",
        "vk.lage.NIEDRIG" to "IV low",
        "vk.lage.NORMAL" to "IV normal",
        "vk.lage.HOCH" to "IV high",
        "vk.legendeSpanne" to "Min to max",
        "vk.legendeKern" to "25 to 75%",
        "vk.legendeMedian" to "Median",
        "vk.legendeRv" to "Current RV",
        "vk.legendeIv" to "ATM IV",
        "vk.tage" to "{0}D",
        "vk.spalteFenster" to "Window",
        "vk.spalteMin" to "Min",
        "vk.spalteMedian" to "Med.",
        "vk.spalteMax" to "Max",
        "vk.spalteRv" to "RV",
        "vk.spalteIv" to "IV",
        "vk.hinweis" to "Measured swings (realized volatility, annualized, {0} trading days) vs. implied volatility (ATM IV).",
    )
}
