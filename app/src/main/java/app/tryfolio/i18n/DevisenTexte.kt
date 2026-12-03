package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte der Devisen und der Steuerklassen (0.80). Ein Schluessel je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen.
internal object DevisenTexte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    // In der gewaehlten Sprache
    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "devisen" to "Devisen",
        "dev.steuer" to "Devisen im ersten Jahr (§ 23, ohne Abzug)",
        "dev.freigrenze" to "Freigrenze 1.000 € im Jahr",
        "dev.zu" to "Devisen",
        "dev.standard" to "Für Devisen gilt das Standardmodell wie für Kursgewinne.",
        "st.dev" to "Devisen",
        "st.anl" to "Staatsanleihen",
        "st.frei" to "Steuerfrei",
        "st.kurs" to "Wie Kursgewinne",
        "st.ertrag" to "Wie Zinsen",
        "st.termin" to "Termingeschäft",
        "st.fristfrei" to "steuerfrei nach {0} Monaten",
        "st.grenze" to "Freigrenze {0} im Jahr",
        "st.ausnahme" to "frei bis {0} je Geschäft",
        "st.kupon" to "Kupon: {0}",
        "st.kursgewinn" to "Kursgewinn: {0}",
        "st.nur" to "{0} nur für {1}",
        "st.stueck" to "Gezahlte Stückzinsen nicht abziehbar",
        "dev.de" to "Devisen: Gewinne nach mehr als einem Jahr steuerfrei, davor unter 1.000 € im Jahr steuerfrei.",
    )

    private val EN = mapOf(
        "devisen" to "Currencies",
        "dev.steuer" to "Currencies in the first year (§ 23, not withheld)",
        "dev.freigrenze" to "Exemption limit 1,000 € a year",
        "dev.zu" to "Currencies",
        "dev.standard" to "Currencies use the standard model, like capital gains.",
        "st.dev" to "Currencies",
        "st.anl" to "Government bonds",
        "st.frei" to "Tax free",
        "st.kurs" to "Like capital gains",
        "st.ertrag" to "Like interest",
        "st.termin" to "Derivatives income",
        "st.fristfrei" to "tax free after {0} months",
        "st.grenze" to "Exemption limit {0} a year",
        "st.ausnahme" to "free up to {0} per trade",
        "st.kupon" to "Coupon: {0}",
        "st.kursgewinn" to "Price gain: {0}",
        "st.nur" to "{0} only for {1}",
        "st.stueck" to "Accrued interest paid not deductible",
        "dev.de" to "Currencies: gains tax free after more than a year, before that tax free under 1,000 € a year.",
    )
}
