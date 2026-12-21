package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.Qualitaet
import app.tryfolio.engine.Scores090

// Texts of the scores of 0.90: Gross Profitability, Altman EM, Montier C, Mohanram G, QMJ-light and the stock finder's presets
// (Acquirer's Multiple, Value Composite, Lakonishok, Bazin). One key per text, placeholders {0}, {1}; the test compares both languages.
internal object Scores090Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun keyOf(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Presets and fields for S.afTemplate, afTemplateIdea, afTemplateMissing and afField; empty where there is no text.
    fun templateOf(deutsch: Boolean, id: String): String = text(deutsch, "v.$id")
    fun ideaText(deutsch: Boolean, id: String): String = text(deutsch, "i.$id")
    fun missingText(deutsch: Boolean, id: String): String? = text(deutsch, "f.$id").ifEmpty { null }
    fun fieldOf(deutsch: Boolean, id: String): String = text(deutsch, "fe.$id")

    // Short finding for the line of the quality check next to the models; null without a value or for financials.
    fun cFlag(jahre: List<Qualitaet.Jahr>, sektor: String, branche: String): String? {
        if (Qualitaet.isExcludedByTemplate(sektor, branche)) return null
        val c = Scores090.MontierC.computeFrom(jahre) ?: return null
        return t(if (c.auffaellig) "q.c.auffaellig" else "q.c.unauffaellig")
    }

    private val DE = mapOf(
        // Stock finder presets
        "v.EBIT_EV" to "Hohe Gewinnrendite (Acquirer's Multiple)",
        "v.VALUE_COMPOSITE" to "Value Composite (O'Shaughnessy)",
        "v.LAKONISHOK" to "Niedriger Kurs je Cashflow, schwaches Wachstum (LSV)",
        "v.BAZIN" to "Dividendenrendite ab 6 % (Bazin)",
        "i.EBIT_EV" to "Das günstigste Zehntel des gewählten Markts nach EBIT durch Unternehmenswert (Börsenwert plus Schulden minus Kasse), die höchste Gewinnrendite zuerst. Das ist der Kehrwert von EV/EBIT.",
        "i.VALUE_COMPOSITE" to "Werte ab 300 Mio. Börsenwert, die bei KGV, KBV, KUV, EV/EBITDA, Kurs je Cashflow und Aktionärsrendite zusammen am günstigsten stehen. Je Kennzahl zählt der Rang im gewählten Markt, die kleinste Rangsumme steht oben.",
        "i.LAKONISHOK" to "Werte ab 300 Mio. Börsenwert, deren Kurs je Cashflow zu den niedrigsten 30 % des gewählten Markts gehört und deren Umsatz in den letzten Jahren unterdurchschnittlich wuchs, der niedrigste Kurs je Cashflow zuerst.",
        "i.BAZIN" to "Werte ab 300 Mio. Börsenwert, deren mittlere Dividende der letzten Jahre mindestens 6 % des Börsenwerts beträgt, die höchste Rendite zuerst.",
        "f.EBIT_EV" to "Das Zehntel legt die App fest. Das EBIT zählt wie ausgewiesen. Der Vorsprung solcher Kennzahlen schrumpfte nach ihrer Veröffentlichung in Studien etwa um die Hälfte. Banken und Versicherungen fehlen, weil der Finder für sie keine Jahresabschlüsse lädt.",
        "f.VALUE_COMPOSITE" to "Es zählen nur Werte mit allen sechs Kennzahlen, also mit Gewinn, Buchwert, Umsatz, EBITDA und Cashflow im Plus. Aktionärsrendite heißt Dividenden plus Rückkäufe des letzten Geschäftsjahrs durch den Börsenwert. O'Shaughnessy rechnet mit Perzentilen, die App mit Rängen, die Reihenfolge ist gleich. Banken und Versicherungen fehlen, weil der Finder für sie keine Jahresabschlüsse lädt.",
        "f.LAKONISHOK" to "Die Autoren messen das Wachstum über fünf Jahre und mehrere Größen. Yahoo liefert vier Geschäftsjahre, die App nimmt nur den Umsatz. Die Grenzen von 30 % und dem Marktmittel legt die App fest. Banken und Versicherungen fehlen, weil der Finder für sie keine Jahresabschlüsse lädt.",
        "f.BAZIN" to "Bazin nimmt den Schnitt von fünf Jahren, die App den der vorhandenen Jahre, mindestens drei. Gerechnet wird mit der gezahlten Summe durch den heutigen Börsenwert, nicht je Aktie. Die 6 % gehören zu brasilianischen Zinsen und sind hier eine Festlegung der App. Banken und Versicherungen fehlen, weil der Finder für sie keine Jahresabschlüsse lädt.",
        "fe.GP_BILANZ" to "Bruttogewinn je Bilanzsumme",
        "fe.EV_EBITDA" to "EV/EBITDA",
        "fe.SHAREHOLDER_YIELD" to "Aktionärsrendite",
        "fe.BAZIN_RENDITE" to "Mittlere Dividendenrendite",
        "fe.UMSATZ_WACHSTUM" to "Umsatzwachstum pro Jahr",
        // Sort orders and values in the finder (FinderScoreTexte)
        "sort.C_SCORE" to "Bilanzkosmetik (Montier C-Score, wenige Punkte zuerst)",
        "sort.G_SCORE" to "Wachstumswerte (Mohanram G-Score)",
        "sort.QMJ" to "Qualität (QMJ-light)",
        "sort.GROSS_PROFIT" to "Bruttogewinn je Bilanzsumme",
        "sort.GEWINNRENDITE" to "EBIT je Unternehmenswert (Acquirer's Multiple)",
        "wert.C_SCORE" to "Montier C {0} von {1}",
        "wert.G_SCORE" to "Mohanram G {0} von {1}",
        "wert.QMJ" to "QMJ-light {0}",
        "wert.GROSS_PROFIT" to "Bruttogewinn {0} der Bilanzsumme",
        "wert.ALTMAN_EM" to "Altman EM {0} ({1})",
        // Security page
        "q.c.auffaellig" to "Montier C auffällig",
        "q.c.unauffaellig" to "Montier C unauffällig",
        "k.gp.titel" to "Gross Profitability",
        "k.gp.hint" to "Bruttogewinn je Bilanzsumme, {0}",
        "k.em.titel" to "Altman EM-Score",
        "k.em.hint" to "Z'' plus 3,25 für Schwellenländer, {0}. Sicher über 5,85, gefährdet unter 4,35.",
        "k.c.titel" to "Montier C-Score",
        "k.c.wert" to "{0} von {1}",
        "k.c.hint" to "Ein Punkt je Warnsignal, ab {0} auffällig. {1}",
        "k.c.fehlt" to "Zu wenige prüfbare Signale in den Abschlüssen",
        "k.m.titel" to "Beneish M-Score",
        "k.m.fehlt" to "Nicht berechenbar, Abschreibungen oder andere Angaben fehlen",
        "k.c.info" to "Sechs Signale aus zwei Jahresabschlüssen, je ein Punkt: Lücke zwischen Gewinn und operativem Cashflow wächst, Forderungstage steigen, Vorratstage steigen, sonstiges Umlaufvermögen je Umsatz steigt, Abschreibungen je Sachanlagen vor Abschreibung sinken, Bilanzsumme wächst um mehr als 10 %. Ein Hinweis auf geschönte Zahlen, kein Befund. Sind weniger als fünf Signale prüfbar, steht kein Wert da.",
        "k.c.JA" to "ja",
        "k.c.NEIN" to "nein",
        "k.c.NULL" to "nicht prüfbar",
        "k.c.s.ERTRAG_CASHFLOW" to "Lücke zwischen Gewinn und Cashflow wächst",
        "k.c.s.FORDERUNGSTAGE" to "Forderungstage steigen",
        "k.c.s.VORRATSTAGE" to "Vorratstage steigen",
        "k.c.s.SONSTIGES_UMLAUF" to "Sonstiges Umlaufvermögen je Umsatz steigt",
        "k.c.s.ABSCHREIBUNG" to "Abschreibungen je Sachanlagen sinken",
        "k.c.s.VERMOEGENSWACHSTUM" to "Bilanzsumme wächst über 10 %",
    )

    private val EN = mapOf(
        "v.EBIT_EV" to "High earnings yield (Acquirer's Multiple)",
        "v.VALUE_COMPOSITE" to "Value Composite (O'Shaughnessy)",
        "v.LAKONISHOK" to "Low price to cash flow, weak growth (LSV)",
        "v.BAZIN" to "Dividend yield of 6% or more (Bazin)",
        "i.EBIT_EV" to "The cheapest tenth of the selected market by EBIT to enterprise value (market cap plus debt minus cash), highest earnings yield first. This is the inverse of EV/EBIT.",
        "i.VALUE_COMPOSITE" to "Stocks worth at least 300m that rank cheapest together on P/E, P/B, P/S, EV/EBITDA, price to cash flow and shareholder yield. Each measure counts as its rank in the selected market, the smallest rank sum comes first.",
        "i.LAKONISHOK" to "Stocks worth at least 300m whose price to cash flow is in the lowest 30% of the selected market and whose sales grew below average in recent years, lowest price to cash flow first.",
        "i.BAZIN" to "Stocks worth at least 300m whose average dividend of recent years is at least 6% of market cap, highest yield first.",
        "f.EBIT_EV" to "The app sets the tenth. EBIT counts as reported. In studies the edge of such measures shrank by about half after publication. Banks and insurers are missing because the finder loads no annual reports for them.",
        "f.VALUE_COMPOSITE" to "Only stocks with all six measures count, so profit, book value, sales, EBITDA and cash flow must be positive. Shareholder yield means dividends plus buybacks of the last fiscal year over market cap. O'Shaughnessy uses percentiles, the app uses ranks, the order is the same. Banks and insurers are missing because the finder loads no annual reports for them.",
        "f.LAKONISHOK" to "The authors measure growth over five years and several measures. Yahoo supplies four fiscal years and the app uses sales only. The cutoffs of 30% and the market average are set by the app. Banks and insurers are missing because the finder loads no annual reports for them.",
        "f.BAZIN" to "Bazin uses the average of five years, the app uses the years available, at least three. The app divides the total paid by today's market cap, not per share. The 6% belongs to Brazilian interest rates and is a choice of the app here. Banks and insurers are missing because the finder loads no annual reports for them.",
        "fe.GP_BILANZ" to "Gross profit to total assets",
        "fe.EV_EBITDA" to "EV/EBITDA",
        "fe.SHAREHOLDER_YIELD" to "Shareholder yield",
        "fe.BAZIN_RENDITE" to "Average dividend yield",
        "fe.UMSATZ_WACHSTUM" to "Sales growth per year",
        "sort.C_SCORE" to "Accounting red flags (Montier C-Score, few points first)",
        "sort.G_SCORE" to "Growth stocks (Mohanram G-Score)",
        "sort.QMJ" to "Quality (QMJ-light)",
        "sort.GROSS_PROFIT" to "Gross profit to total assets",
        "sort.GEWINNRENDITE" to "EBIT to enterprise value (Acquirer's Multiple)",
        "wert.C_SCORE" to "Montier C {0} of {1}",
        "wert.G_SCORE" to "Mohanram G {0} of {1}",
        "wert.QMJ" to "QMJ-light {0}",
        "wert.GROSS_PROFIT" to "Gross profit {0} of total assets",
        "wert.ALTMAN_EM" to "Altman EM {0} ({1})",
        "q.c.auffaellig" to "Montier C flagged",
        "q.c.unauffaellig" to "Montier C clean",
        "k.gp.titel" to "Gross profitability",
        "k.gp.hint" to "Gross profit to total assets, {0}",
        "k.em.titel" to "Altman EM score",
        "k.em.hint" to "Z'' plus 3.25 for emerging markets, {0}. Safe above 5.85, distressed below 4.35.",
        "k.c.titel" to "Montier C-Score",
        "k.c.wert" to "{0} of {1}",
        "k.c.hint" to "One point per warning sign, flagged from {0}. {1}",
        "k.c.fehlt" to "Too few checkable signals in the statements",
        "k.m.titel" to "Beneish M-Score",
        "k.m.fehlt" to "Not computable, depreciation or other items are missing",
        "k.c.info" to "Six signals from two annual reports, one point each: gap between profit and operating cash flow grows, receivable days rise, inventory days rise, other current assets to sales rise, depreciation to gross fixed assets falls, total assets grow by more than 10%. A hint of flattering numbers, not a finding. With fewer than five testable signals no value is shown.",
        "k.c.JA" to "yes",
        "k.c.NEIN" to "no",
        "k.c.NULL" to "not testable",
        "k.c.s.ERTRAG_CASHFLOW" to "Gap between profit and cash flow grows",
        "k.c.s.FORDERUNGSTAGE" to "Receivable days rise",
        "k.c.s.VORRATSTAGE" to "Inventory days rise",
        "k.c.s.SONSTIGES_UMLAUF" to "Other current assets to sales rise",
        "k.c.s.ABSCHREIBUNG" to "Depreciation to fixed assets falls",
        "k.c.s.VERMOEGENSWACHSTUM" to "Total assets grow over 10%",
    )
}
