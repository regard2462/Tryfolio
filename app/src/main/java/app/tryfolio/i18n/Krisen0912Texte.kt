package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zum Crash-Test (09.12.2026): Ersatz fuer Werte, die in einer Krise noch nicht notiert waren, und die Liste je Position.
// Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object Krisen0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Erklaerung hinter dem Tipp auf die Ueberschrift: wie viele Werte ersetzt oder geschaetzt sind
    fun ersatzInfo(nBranche: Int, nBeta: Int, gesamt: Int): String {
        val teile = ArrayList<String>()
        teile += t("est.kopf", (nBranche + nBeta).toString(), gesamt.toString())
        if (nBranche > 0) teile += t("est.branche", nBranche.toString())
        if (nBeta > 0) teile += t("est.beta", nBeta.toString())
        return teile.joinToString(" ")
    }

    private val DE = mapOf(
        "est.kopf" to "{0} von {1} Werten gab es damals noch nicht.",
        "est.branche" to "{0} sind durch den Sektor-ETF ihrer Branche ersetzt.",
        "est.beta" to "{0} sind über ihr Beta geschätzt.",
        "art.branche" to "Ersatz: Branche, {0}",
        "art.beta" to "Geschätzt über Beta {0}",
        "je.position" to "Je Position",
        "je.positionN" to "Je Position ({0})",
    )

    private val EN = mapOf(
        "est.kopf" to "{0} of {1} holdings didn't exist back then.",
        "est.branche" to "{0} are replaced by the sector ETF of their industry.",
        "est.beta" to "{0} are estimated via their beta.",
        "art.branche" to "Substitute: sector, {0}",
        "art.beta" to "Estimated via beta {0}",
        "je.position" to "By holding",
        "je.positionN" to "By holding ({0})",
    )
}
