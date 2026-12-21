package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of the macro regime line at the industry phase (0.86). The line classifies, it recommends nothing.
object RegimeTexte {

    private val DE: Map<String, String> = mapOf(
        "regime.titel" to "Makro-Regime: %s",
        "regime.aufschwung" to "Aufschwung",
        "regime.ueberhitzung" to "Überhitzung",
        "regime.stagflation" to "Stagflation",
        "regime.abschwung" to "Abschwung",
        "regime.wachstumSteigt" to "Wachstum steigt",
        "regime.wachstumFaellt" to "Wachstum fällt",
        "regime.inflationSteigt" to "Inflation steigt",
        "regime.inflationFaellt" to "Inflation fällt",
        "regime.unter" to "%s, %s. Einordnung. Keine Anlageberatung.",
        "regime.erklaerung" to "Zeigt, ob die Wirtschaft Fahrt aufnimmt oder verliert und ob Preise schneller oder langsamer steigen. Grundlage sind der OECD-Frühindikator (Wachstum) und die Verbraucherpreise (Inflation), jeweils gegen vor 6 Monaten. Stand: %s.",
        "regime.inflation" to "Inflation zuletzt",
        "regime.lade" to "Frühere Branchenentwicklung wird berechnet",
        "regime.wenig" to "Für dieses Regime liegen zu wenige frühere Monate vor.",
        "regime.vorn" to "Vorn lagen in früheren Monaten dieses Regimes",
        "regime.hinten" to "Hinten lagen",
        "regime.basis" to "Mittlere Monatsrendite gegen den Schnitt der Branchen, %d Monate dieses Regimes seit %s. Die Vergangenheit sagt wenig über die Zukunft.",
        "regime.proMonat" to "%s pro Monat",
    )

    private val EN: Map<String, String> = mapOf(
        "regime.titel" to "Macro regime: %s",
        "regime.aufschwung" to "Upswing",
        "regime.ueberhitzung" to "Overheating",
        "regime.stagflation" to "Stagflation",
        "regime.abschwung" to "Downturn",
        "regime.wachstumSteigt" to "Growth rising",
        "regime.wachstumFaellt" to "Growth falling",
        "regime.inflationSteigt" to "inflation rising",
        "regime.inflationFaellt" to "inflation falling",
        "regime.unter" to "%s, %s. A classification. Not investment advice.",
        "regime.erklaerung" to "Shows whether the economy is gaining or losing speed and whether prices rise faster or slower. Based on the OECD leading indicator (growth) and consumer prices (inflation), each against 6 months ago. As of: %s.",
        "regime.inflation" to "Inflation latest",
        "regime.lade" to "Calculating past sector results",
        "regime.wenig" to "Too few past months exist for this regime.",
        "regime.vorn" to "Ahead in past months of this regime",
        "regime.hinten" to "Behind",
        "regime.basis" to "Average monthly return against the sector average, %d months of this regime since %s. The past says little about the future.",
        "regime.proMonat" to "%s per month",
    )

    fun t(schluessel: String, vararg args: Any): String {
        val deutsch = I18n.lang == Lang.DE
        val muster = (if (deutsch) DE[schluessel] else EN[schluessel]) ?: DE[schluessel] ?: schluessel
        return if (args.isEmpty()) muster else String.format(if (deutsch) java.util.Locale.GERMAN else java.util.Locale.US, muster, *args)
    }

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys
}
