package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texte zu Gewinn je Segment, Ertragsqualitaet und Deckung der Ausschuettung (0.83). Ein Schluessel je Text,
// Platzhalter {0}, {1}. Die Seite nimmt t(), der Bericht text() mit der Sprache des Berichts.
internal object Qualitaet083Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        // Gewinn je Segment
        "seg.titel" to "Gewinn je Segment",
        "seg.marge" to "Marge {0}",
        "seg.anteil" to "Gewinnanteil {0}",
        "seg.nichtZugeordnet" to "Nicht zugeordnet",
        "seg.konzern" to "Konzern gesamt",
        "seg.kopfGewinn" to "Gewinn",
        "seg.kopfMarge" to "Marge",
        "seg.kopfAnteil" to "Anteil",
        "seg.info" to "Operativer Gewinn je Segment aus dem Jahresbericht der Firma (SEC, XBRL). Marge: Segmentgewinn durch Segmentumsatz. Gewinnanteil: Segmentgewinn durch operativen Gewinn des Konzerns, bei Konzernverlust ohne Anteil. Konzernkosten und Eliminierungen liegen außerhalb der Segmente. Die Zeile Nicht zugeordnet zeigt den Unterschied zum Konzerngewinn. Meldet die Firma keinen Gewinn je Segment, steht nichts da.",
        // Ertragsqualität
        "eq.titel" to "Ertragsqualität",
        "eq.conv" to "Cash-Conversion",
        "eq.convHint" to "{0} Jahre bis {1}",
        "eq.accrHint" to "Accruals-Verhältnis {0} ({1})",
        "eq.accr" to "Accruals-Verhältnis",
        "eq.kopfConv" to "Conversion",
        "eq.kopfAccr" to "Accruals",
        "eq.info" to "Cash-Conversion: operativer Cashflow geteilt durch Nettogewinn, Summe über die letzten bis zu fünf Geschäftsjahre. Über 100 % heißt, der Gewinn kam als Geld an. Accruals-Verhältnis: Gewinn ohne Geldeingang im Verhältnis zur durchschnittlichen Bilanzsumme (Nettogewinn minus operativer Cashflow). Hohe positive Werte sind ein Warnsignal. Bei Verlust oder fehlenden Jahren entfallen einzelne Werte. Für Banken und Versicherer nicht berechnet.",
        // Deckung der Ausschüttung
        "dk.label" to "Ausschüttung zu FCF",
        "dk.wert" to "{0} · {1}",
        "dk.fcfNegativ" to "FCF negativ · nicht gedeckt",
        "dk.stufe.GUT" to "gut gedeckt",
        "dk.stufe.KNAPP" to "knapp",
        "dk.stufe.NICHT" to "nicht gedeckt",
        "dk.hint" to "Rechenergebnis, keine Anlageberatung",
        "dk.jahre" to "{0} Jahre bis {1}",
        "dk.detail" to "Dividenden {0}, Rückkäufe {1}, FCF {2}",
        "dk.detailOhneRueckkauf" to "Dividenden {0}, FCF {1}",
        "dk.info" to "Ausschüttung gesamt (Dividenden plus Aktienrückkäufe) geteilt durch den Free Cashflow, Summe über die letzten bis zu fünf Geschäftsjahre. Bis 60 % gut gedeckt, bis 100 % knapp, darüber nicht gedeckt. Bei negativem Free Cashflow nicht gedeckt. Rückkäufe fehlen, wenn der Datenanbieter sie nicht meldet. Rechenergebnis, keine Anlageberatung.",
    )

    private val EN = mapOf(
        "seg.titel" to "Profit by segment",
        "seg.marge" to "Margin {0}",
        "seg.anteil" to "Profit share {0}",
        "seg.nichtZugeordnet" to "Unallocated",
        "seg.konzern" to "Group total",
        "seg.kopfGewinn" to "Profit",
        "seg.kopfMarge" to "Margin",
        "seg.kopfAnteil" to "Share",
        "seg.info" to "Operating profit by segment from the company's annual report (SEC, XBRL). Margin: segment profit divided by segment revenue. Profit share: segment profit divided by the group's operating profit, no share when the group has a loss. Corporate costs and eliminations sit outside the segments. The Unallocated row shows the difference to group profit. If the company does not report profit by segment, nothing is shown.",
        "eq.titel" to "Earnings quality",
        "eq.conv" to "Cash conversion",
        "eq.convHint" to "{0} years to {1}",
        "eq.accrHint" to "Accruals ratio {0} ({1})",
        "eq.accr" to "Accruals ratio",
        "eq.kopfConv" to "Conversion",
        "eq.kopfAccr" to "Accruals",
        "eq.info" to "Cash conversion: operating cash flow divided by net income, summed over the last up to five fiscal years. Above 100% means the profit arrived as cash. Accruals ratio: profit without cash inflow relative to average total assets (net income minus operating cash flow). High positive values are a warning sign. With a loss or missing years single values are left out. Not calculated for banks and insurers.",
        "dk.label" to "Payout to FCF",
        "dk.wert" to "{0} · {1}",
        "dk.fcfNegativ" to "FCF negative · not covered",
        "dk.stufe.GUT" to "well covered",
        "dk.stufe.KNAPP" to "tight",
        "dk.stufe.NICHT" to "not covered",
        "dk.hint" to "Calculated result, not investment advice",
        "dk.jahre" to "{0} years to {1}",
        "dk.detail" to "Dividends {0}, buybacks {1}, FCF {2}",
        "dk.detailOhneRueckkauf" to "Dividends {0}, FCF {1}",
        "dk.info" to "Total payout (dividends plus share buybacks) divided by free cash flow, summed over the last up to five fiscal years. Up to 60% well covered, up to 100% tight, above that not covered. With negative free cash flow not covered. Buybacks are missing when the data provider does not report them. Calculated result, not investment advice.",
    )
}
