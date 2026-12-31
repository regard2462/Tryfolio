package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.FaktQuelle
import app.tryfolio.engine.Rechnungslegung

// Texts on source and version of the report values (0.86): form, period and filing of a value from the SEC data, the type
// (diluted, GAAP or IFRS), the applicable version (first or last reported), the marker of the accounting standard in the
// comparison and the operation of the valuation history. One key per text, placeholders {0}, {1}; the test compares both languages.
internal object Quelle086Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun keyOf(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    fun standardSelection(deutsch: Boolean, s: Rechnungslegung.Standard): String = text(deutsch, "rl." + s.name)

    // "Quartal bis 30.09.2026", "Jahr bis 31.12.2025", "Stand 31.12.2025"
    fun periodLabel(deutsch: Boolean, q: FaktQuelle, datum: (Long) -> String): String = text(deutsch, "q.p." + q.periode.name, datum(q.ende))

    // "Formular 10-Q, Quartal bis 30.09.2026, eingereicht 31.10.2026"
    fun filingSourceText(deutsch: Boolean, q: FaktQuelle, datum: (Long) -> String): String =
        text(deutsch, "q.einreichung", q.form.ifBlank { "–" }, periodLabel(deutsch, q, datum), datum(q.eingereicht))

    // "Gewinn je Aktie, verwässert, US-GAAP" without type: only the label and the accounting standard
    fun headerOf(deutsch: Boolean, rolle: String, art: String?, s: Rechnungslegung.Standard): String {
        val r = text(deutsch, "q.rolle.$rolle")
        val st = if (s == Rechnungslegung.Standard.UNBEKANNT) null else standardSelection(deutsch, s)
        return listOfNotNull(r, art?.let { text(deutsch, "q.art.$it") }, st).joinToString(", ")
    }

    private val DE = mapOf(
        "q.einreichung" to "Formular {0}, {1}, eingereicht {2}",
        "q.p.STICHTAG" to "Stand {0}",
        "q.p.QUARTAL" to "Quartal bis {0}",
        "q.p.HALBJAHR" to "Halbjahr bis {0}",
        "q.p.NEUN_MONATE" to "neun Monate bis {0}",
        "q.p.JAHR" to "Jahr bis {0}",
        "q.p.ANDERE" to "Zeitraum bis {0}",
        "q.rolle.eps" to "Gewinn je Aktie",
        "q.rolle.umsatz" to "Umsatz",
        "q.rolle.cashflow" to "Operativer Cashflow",
        "q.rolle.ebit" to "Betriebsergebnis",
        "q.rolle.aktien" to "Aktienzahl",
        "q.rolle.rueckkauf" to "Aktienrückkäufe",
        "q.rolle.verguetung" to "Aktienvergütung",
        "q.rolle.betrieb" to "Operativer Cashflow",
        "q.rolle.invest" to "Investitionen in Sachanlagen",
        "q.rolle.faellig" to "Fälligkeiten der Schulden",
        "q.rolle.eigenkapital" to "Eigenkapital",
        "q.art.verwaessert" to "verwässert",
        "q.yahoo" to "Quelle: Yahoo Finance, Zahlen aus Quartals- und Jahresberichten als Summe der letzten zwölf Monate",
        "q.yahooSecAus" to "Quelle: Yahoo Finance, die Berichte der SEC waren nicht erreichbar. Zahlen aus Quartals- und Jahresberichten als Summe der letzten zwölf Monate",
        "q.kgvSeite" to "KGV heute: Wert der Kennzahlenseite, Quelle Yahoo Finance",
        "q.jahre" to "Quelle: Jahresabschlüsse. Die Zahlen gelten ab 60 Tage nach Jahresende",
        "q.fx" to "Kurse je Tag zum Wechselkurs in {0} umgerechnet",
        "rl.US_GAAP" to "US-GAAP",
        "rl.IFRS" to "IFRS",
        "rl.UNBEKANNT" to "unbekannt",
        "fassung.zuerst" to "Es gilt der zuerst gemeldete Wert, spätere Korrekturen zählen nicht",
        "fassung.zuletzt" to "Es gilt der zuletzt gemeldete Wert mit allen Anpassungen",
        "ifrs.hinweis" to "Gleiche Firma, andere Zahlen: Nach IFRS (internationaler Standard) steht Leasing im Finanzierungs-Cashflow. EBITDA und operativer Cashflow fallen höher aus als nach US-GAAP",
        "v.berichtet" to "Je Bericht",
        "v.rollend" to "Geglättet",
        "v.geglaettet" to "Durchschnitt der letzten 26 Wochen (ein halbes Jahr), gleicht Sprünge an Berichtstagen aus.",
        "v.auffaellig" to "Auffällige Berichte",
        "v.ausgeblendet.1" to "1 Bericht ausgeblendet, Median und Spanne ohne ihn",
        "v.ausgeblendet.n" to "{0} Berichte ausgeblendet, Median und Spanne ohne sie",
        "v.median" to "Median",
        "v.branche" to "Branche",
        "v.raster" to "Eine Zahl je Woche: Schlusskurs gegen die Zahlen des zuletzt eingereichten Berichts. Ausgeblendete Berichte fehlen in der Linie.",
        "v.brancheQuelle" to "Branche: KGV der US-Branche zum Jahresende laut Damodaran",
        "v.verlauf" to "Verlauf seit {0}",
        "v.alle" to "Alle",
        "v.p10" to "10 %",
        "v.p90" to "90 %",
        "v.erkl.heute" to "Zeigt, wie teuer die Aktie heute im Vergleich zu früher ist. Der Punkt ist der heutige Wert, der Strich der mittlere Wert der Vergangenheit (Median). Die Fläche zeigt, wo die Werte in 8 von 10 Wochen lagen.",
        "v.erkl.band" to "In 8 von 10 Wochen lag der Wert in diesem Bereich. Die 10 % niedrigsten und die 10 % höchsten Wochen bleiben außen vor (10. bis 90. Perzentil).",
        "v.erkl.rang" to "Vergleich mit den Wochen des gewählten Zeitraums. Hoher Anteil bei „teurer als“: Die Aktie ist im Vergleich zu früher teuer. Bei „günstiger als“ war sie in so vielen Wochen teurer (Perzentilrang).",
    )

    private val EN = mapOf(
        "q.einreichung" to "Form {0}, {1}, filed {2}",
        "q.p.STICHTAG" to "as of {0}",
        "q.p.QUARTAL" to "quarter to {0}",
        "q.p.HALBJAHR" to "half year to {0}",
        "q.p.NEUN_MONATE" to "nine months to {0}",
        "q.p.JAHR" to "year to {0}",
        "q.p.ANDERE" to "period to {0}",
        "q.rolle.eps" to "Earnings per share",
        "q.rolle.umsatz" to "Revenue",
        "q.rolle.cashflow" to "Operating cash flow",
        "q.rolle.ebit" to "Operating income",
        "q.rolle.aktien" to "Share count",
        "q.rolle.rueckkauf" to "Share buybacks",
        "q.rolle.verguetung" to "Share-based pay",
        "q.rolle.betrieb" to "Operating cash flow",
        "q.rolle.invest" to "Capital expenditure",
        "q.rolle.faellig" to "Debt maturities",
        "q.rolle.eigenkapital" to "Shareholders' equity",
        "q.art.verwaessert" to "diluted",
        "q.yahoo" to "Source: Yahoo Finance, figures from quarterly and annual reports as the sum of the last twelve months",
        "q.yahooSecAus" to "Source: Yahoo Finance, the SEC filings could not be reached. Figures from quarterly and annual reports as the sum of the last twelve months",
        "q.kgvSeite" to "P/E today: value of the key figures page, source Yahoo Finance",
        "q.jahre" to "Source: annual reports. The figures count from 60 days after the balance sheet date",
        "q.fx" to "Prices converted to {0} at each day's exchange rate",
        "rl.US_GAAP" to "US GAAP",
        "rl.IFRS" to "IFRS",
        "rl.UNBEKANNT" to "unknown",
        "fassung.zuerst" to "The first reported value counts, later restatements do not",
        "fassung.zuletzt" to "The last reported value counts, with all restatements",
        "ifrs.hinweis" to "Same company, different numbers: under IFRS (international standard) lease payments sit in financing cash flow. EBITDA and operating cash flow come out higher than under US GAAP",
        "v.berichtet" to "As reported",
        "v.rollend" to "Smoothed",
        "v.geglaettet" to "Average of the last 26 weeks (half a year), evens out jumps on reporting days.",
        "v.auffaellig" to "Unusual reports",
        "v.ausgeblendet.1" to "1 report hidden, median and range without it",
        "v.ausgeblendet.n" to "{0} reports hidden, median and range without them",
        "v.median" to "Median",
        "v.branche" to "Industry",
        "v.raster" to "One value per week: closing price against the figures of the latest filed report. Hidden reports are missing from the line.",
        "v.brancheQuelle" to "Industry: P/E of the US industry at year end per Damodaran",
        "v.verlauf" to "History since {0}",
        "v.alle" to "All",
        "v.p10" to "10%",
        "v.p90" to "90%",
        "v.erkl.heute" to "Shows how expensive the stock is today compared with the past. The dot is today's value, the line the middle value of the past (median). The bar shows where the values lay in 8 of 10 weeks.",
        "v.erkl.band" to "In 8 of 10 weeks the value lay in this range. The 10% lowest and the 10% highest weeks are left out (10th to 90th percentile).",
        "v.erkl.rang" to "Comparison with the weeks of the chosen period. A high share for \"more expensive\" means the stock is pricey compared with the past. For \"cheaper\" it was more expensive in that share of weeks (percentile rank).",
    )
}
