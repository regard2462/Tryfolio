package app.tryfolio.i18n

import app.tryfolio.data.Lang

// Texts of 09.12.2026 (G5): free amount and remaining deviation when buying more (rebalancing), dividends in 5, 10 and 20 years
// (dividend calendar), return after stock-based compensation and net shareholder yield (capital allocation).
// One key per text, placeholders {0}, {1}, {2}; the test compares both languages.
internal object Zusatz0912Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String? {
        var t = (if (deutsch) DE else EN)[key] ?: return null
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w).orEmpty()

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    private val DE = mapOf(
        "um.betrag" to "Eigener Betrag",
        "um.rest" to "Größte Restabweichung",
        "um.rest.tief" to "{0} Punkte zu niedrig",
        "um.rest.hoch" to "{0} Punkte zu hoch",
        "um.rest.ok" to "alle auf Ziel",
        "sb.titel" to "Dividenden in 5, 10 und 20 Jahren",
        "sb.unter" to "Fortschreibung mit Dividendenwachstum",
        "sb.jahre" to "{0} Jahre",
        "sb.ohne" to "Jahresdividende ohne Wiederanlage",
        "sb.mit" to "Jahresdividende mit Wiederanlage",
        "sb.info.titel" to "Annahmen der Fortschreibung",
        "sb.info" to "Jede Dividende wächst so schnell wie in den letzten Jahren, höchstens 15 % im Jahr.\n" +
            "Über 80 % Ausschüttungsquote wächst sie nicht schneller als der Gewinn, ohne Angabe dazu gar nicht.\n" +
            "Mit Wiederanlage kauft die Dividende nach Steuern weitere Stücke, der Kurs wächst dafür wie die Dividende.\n" +
            "Beträge vor Steuern, Rendite auf den heutigen Kaufpreis. Keine Kursprognose.",
        "sb.begrenzt" to "Bei {0} von {1} Werten begrenzt eine Regel das Wachstum.",
        "k.rend" to "Rendite nach Aktienvergütung",
        "k.rend.hint" to "Free Cashflow nach Vergütung durch Börsenwert",
        "k.rend.erkl" to "Free Cashflow nach Aktienvergütung geteilt durch den Börsenwert.\n" +
            "Zeigt, was nach Abzug der Vergütung in Aktien für die Eigentümer bleibt.",
        "k.netto" to "Netto-Aktionärsrendite",
        "k.netto.hint" to "Dividende {0} plus Rückkauf {1} minus Vergütung {2}",
        "k.netto.erkl" to "Dividendenrendite plus Rückkaufrendite minus die Aktienvergütung, alles durch den Börsenwert.\n" +
            "Die Vergütung in Aktien verwässert die Eigentümer, der Rückkauf gleicht das nur zum Teil aus.\n" +
            "Negativ heißt: Die Verwässerung ist größer als Dividende und Rückkauf zusammen.",
    )

    private val EN = mapOf(
        "um.betrag" to "Own amount",
        "um.rest" to "Largest remaining gap",
        "um.rest.tief" to "{0} points too low",
        "um.rest.hoch" to "{0} points too high",
        "um.rest.ok" to "all on target",
        "sb.titel" to "Dividends in 5, 10 and 20 years",
        "sb.unter" to "Projected with dividend growth",
        "sb.jahre" to "{0} years",
        "sb.ohne" to "Annual dividend without reinvesting",
        "sb.mit" to "Annual dividend with reinvesting",
        "sb.info.titel" to "Assumptions of the projection",
        "sb.info" to "Each dividend grows as fast as in recent years, at most 15% a year.\n" +
            "Above an 80% payout ratio it grows no faster than earnings, without that figure not at all.\n" +
            "With reinvesting, the dividend after tax buys more shares, and the price grows like the dividend.\n" +
            "Amounts before tax, yield on today's purchase price. No price forecast.",
        "sb.begrenzt" to "A rule limits the growth for {0} of {1} holdings.",
        "k.rend" to "Yield after stock compensation",
        "k.rend.hint" to "Free cash flow after compensation over market cap",
        "k.rend.erkl" to "Free cash flow after stock compensation divided by market cap.\n" +
            "Shows what is left for the owners once compensation in shares is deducted.",
        "k.netto" to "Net shareholder yield",
        "k.netto.hint" to "Dividend {0} plus buyback {1} minus compensation {2}",
        "k.netto.erkl" to "Dividend yield plus buyback yield minus stock compensation, all over market cap.\n" +
            "Compensation in shares dilutes the owners, and buybacks offset that only in part.\n" +
            "Negative means dilution is larger than dividend and buyback together.",
    )
}
