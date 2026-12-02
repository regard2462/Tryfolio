package app.tryfolio.i18n

import app.tryfolio.data.Lang

// [0.84] Texte fuer DuPont-Zerlegung, Common-Size/YoY-Umschalter und historische Bewertungsbaender.
// Ein Schluessel je Text, Platzhalter {0}, {1}. Keine Gedankenstriche, keine Semikolons, kein (i)-Symbol.
object Finanz084Texte {

    fun text(deutsch: Boolean, key: String, w: List<String> = emptyList()): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, w.toList())

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Modus-Umschaltung (Absolut, Common-Size, YoY)
        "modus.absolut" to "Absolut",
        "modus.common" to "%",
        "modus.yoy" to "YoY",
        "modus.leer" to "–",
        "fcf.zwoelf" to "Freier Cashflow (12 Monate)",
        "adr.verhaeltnis" to "1 ADR entspricht {0} Aktien.",
        "ev.letztesQuartal" to "Letztes Quartal",

        // DuPont-Zerlegung
        "dupont.titel" to "DuPont-Zerlegung (ROE)",
        "dupont.jahr" to "Geschäftsjahr {0}, oben: 12 Monate",
        "dupont.roe" to "DuPont-ROE (Jahresabschluss)",
        "dupont.marge" to "Nettomarge",
        "dupont.umschlag" to "Kapitalumschlag",
        "dupont.hebel" to "Finanzhebel",
        "dupont.verlauf" to "Verlauf über {0} Jahre",
        "dupont.kopf.marge" to "Marge",
        "dupont.kopf.umschlag" to "Umschlag",
        "dupont.kopf.hebel" to "Hebel",
        "dupont.kopf.roe" to "ROE",
        "dupont.erkl.roe" to "Die DuPont-ROE ist das Produkt aus Nettomarge, Kapitalumschlag und Finanzhebel, gerechnet aus dem Jahresabschluss. Die 12-Monats-Eigenkapitalrendite darüber beruht auf den letzten vier Quartalen und kann abweichen. Die Eigenkapitalrendite in den Kennzahlen der App teilt ebenfalls den Jahresgewinn durch das Eigenkapital der letzten Bilanz und nimmt die vier Quartale nur ohne Abschluss.",
        "dupont.erkl.marge" to "Gewinn geteilt durch Umsatz. Zeigt, wie viel Prozent vom Umsatz am Ende als Nettogewinn bleiben.",
        "dupont.erkl.umschlag" to "Umsatz geteilt durch Bilanzsumme. Zeigt, wie viel Umsatz jeder Euro Vermögen erzeugt.",
        "dupont.erkl.hebel" to "Bilanzsumme geteilt durch Eigenkapital. Ein höherer Wert bedeutet mehr Fremdkapital und verstärkt Gewinne wie Verluste.",

        // Historische Bewertungsbaender (Aufrufstelle im Finanzen-Blatt, Karte in Historie078Karten)
        "band.titel" to "Historische Bewertungsbänder",
        "band.untertitel" to "KGV, KUV, KCV, EV/EBITDA und KBV im Zeitverlauf",
        "band.aktuellKeine" to "Derzeit nicht bewertbar",
        "band.rang.teurer" to "Heute teurer als in",
        "band.rang.guenstiger" to "Heute günstiger als in",
        "band.rang.wert" to "{0} der Wochen",
    )

    private val EN = mapOf(
        // Mode switcher (Absolute, Common-Size, YoY)
        "modus.absolut" to "Absolute",
        "modus.common" to "%",
        "modus.yoy" to "YoY",
        "modus.leer" to "–",
        "fcf.zwoelf" to "Free cash flow (12 months)",
        "adr.verhaeltnis" to "1 ADR equals {0} shares.",
        "ev.letztesQuartal" to "Last quarter",

        // DuPont decomposition
        "dupont.titel" to "DuPont Decomposition (ROE)",
        "dupont.jahr" to "Fiscal year {0}, above: 12 months",
        "dupont.roe" to "DuPont ROE (Annual Report)",
        "dupont.marge" to "Net Margin",
        "dupont.umschlag" to "Asset Turnover",
        "dupont.hebel" to "Financial Leverage",
        "dupont.verlauf" to "History over {0} years",
        "dupont.kopf.marge" to "Margin",
        "dupont.kopf.umschlag" to "Turnover",
        "dupont.kopf.hebel" to "Leverage",
        "dupont.kopf.roe" to "ROE",
        "dupont.erkl.roe" to "DuPont ROE is the product of net margin, asset turnover and financial leverage, calculated from the annual report. The trailing 12-month return on equity above is based on the last four quarters and can differ. The return on equity in the app's key figures also divides annual profit by equity from the latest balance sheet and uses the last four quarters only without an annual report.",
        "dupont.erkl.marge" to "Net income divided by revenue. Shows what share of revenue remains as profit.",
        "dupont.erkl.umschlag" to "Revenue divided by total assets. Shows how much revenue the assets generate.",
        "dupont.erkl.hebel" to "Total assets divided by shareholders equity. A higher value indicates more debt and amplifies both gains and losses.",

        // Historical valuation bands (entry in the financials sheet, card in Historie078Karten)
        "band.titel" to "Historical Valuation Bands",
        "band.untertitel" to "P/E, P/S, P/CF, EV/EBITDA and P/B over time",
        "band.aktuellKeine" to "Not measurable right now",
        "band.rang.teurer" to "More expensive today than in",
        "band.rang.guenstiger" to "Cheaper today than in",
        "band.rang.wert" to "{0} of weeks",
    )
}
