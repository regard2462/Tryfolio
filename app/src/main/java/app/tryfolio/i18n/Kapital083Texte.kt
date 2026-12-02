package app.tryfolio.i18n

import app.tryfolio.data.Lang
import app.tryfolio.engine.Kapitalverwendung

// Texte zur Kapitalverwendung und zu den Schuldenfaelligkeiten (0.83) in den Finanzen der Wertpapierseite und im Bericht. Ein Schluessel
// je Text, Platzhalter {0}, {1}; der Test vergleicht beide Sprachen. Schluessel mit p. gehoeren zum Bericht.
internal object Kapital083Texte {

    fun text(deutsch: Boolean, key: String, vararg w: String): String {
        var t = (if (deutsch) DE else EN)[key] ?: return ""
        w.forEachIndexed { i, v -> t = t.replace("{$i}", v) }
        return t
    }

    fun t(key: String, vararg w: String): String = text(I18n.lang == Lang.DE, key, *w)

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Der Satz zur Kapitalverwendung, etwa "Aktienzahl in 5 Jahren −8 %, Rückkäufe 12 Mrd. $ je Jahr". Nur Fakten der Rechnung, keine Wertung.
    // pct bekommt die Veraenderung in Prozent und liefert den Text mit Vorzeichen, geld einen Betrag in Dollar.
    fun satz(deutsch: Boolean, s: Kapitalverwendung.Satz, pct: (Double) -> String, geld: (Double) -> String): String? {
        val a = s.aktienPct
        val r = s.rueckkaufSchnitt
        return when {
            a != null && r != null -> text(deutsch, "k.satz.beide", s.jahreAktien.toString(), pct(a), geld(r))
            a != null -> text(deutsch, "k.satz.aktien", s.jahreAktien.toString(), pct(a))
            r != null -> text(deutsch, "k.satz.rueck", s.jahreRueck.toString(), geld(r))
            else -> null
        }
    }

    private val DE = mapOf(
        "k.titel" to "Kapitalverwendung",
        "k.titelJahr" to "Kapitalverwendung {0}",
        "k.satz.beide" to "Aktienzahl in {0} Jahren {1}, Rückkäufe {2} je Jahr",
        "k.satz.aktien" to "Aktienzahl in {0} Jahren {1}",
        "k.satz.rueck" to "Rückkäufe {1} je Jahr in {0} Jahren",
        "k.aktien" to "Aktienzahl, verwässert",
        "k.aktien.hint" to "{0} Aktien",
        "k.aktien.erkl" to "Durchschnittliche Aktienzahl des Geschäftsjahrs samt Aktien, die aus Optionen und Aktienvergütung entstehen können. Die Veränderung steht gegen das Vorjahr, Aktienteilungen sind herausgerechnet. Sinkt die Zahl, kauft die Firma mehr Aktien zurück, als sie ausgibt. Quelle: SEC, Jahresberichte.",
        "k.verg" to "Aktienvergütung, Anteil am Umsatz",
        "k.verg.erkl" to "Vergütung in Aktien und Optionen, im Geschäftsjahr als Aufwand verbucht, ohne dass Geld fließt. Sie verwässert die Aktionäre, solange die Firma keine Aktien zurückkauft. Der Anteil bezieht sich auf den Umsatz desselben Jahres.",
        "k.fcf" to "Free Cashflow nach Aktienvergütung",
        "k.fcf.hint" to "Free Cashflow {0}",
        "k.fcf.erkl" to "Operativer Cashflow minus Investitionen in Sachanlagen minus Aktienvergütung. Zeigt, was übrig bleibt, wenn die Vergütung in Aktien wie eine Barzahlung zählt.",
        "k.verlauf" to "Verlauf je Jahr",
        "k.kopf.aktien" to "Aktien",
        "k.kopf.verg" to "Vergütung",
        "k.kopf.fcf" to "FCF nach Vergütung",
        "k.verlauf.erkl" to "Aktien: Veränderung gegen das Vorjahr. Vergütung: Aktienvergütung in Prozent vom Umsatz. FCF nach Vergütung: Free Cashflow minus Aktienvergütung in Dollar.",
        "f.titel" to "Schulden fällig in 5 Jahren",
        "f.danach" to "danach {0}",
        "f.erkl" to "Rückzahlung von Anleihen und Krediten laut Anhang zum Jahresabschluss, gerechnet ab dem Bilanzstichtag {0}. Die Balken zeigen die ersten fünf Jahre, dahinter steht der Rest. Nur Kapital, ohne Zinsen. Quelle: SEC, Jahresbericht.",
        "f.deckung" to "Deckung der Fälligkeiten in 2 Jahren",
        "f.deckung.wert" to "{0}×",
        "f.deckung.keine" to "nichts fällig",
        "f.deckung.hint" to "Kasse und Free Cashflow {0} gegen {1}",
        "f.deckung.erkl" to "Kasse samt kurzfristigen Anlagen am Stichtag plus der Free Cashflow eines Jahres, geteilt durch die Schulden, die in den nächsten zwei Jahren fällig werden. Ab 1,0× reichen beide zusammen für die Rückzahlung. Anleihen werden oft neu aufgelegt. Die Zahl zeigt nur die Reserve.",
        "p.titel" to "Kapitalverwendung",
        "p.quelle" to "Quelle: SEC, Jahresberichte (XBRL), Geschäftsjahr bis {0}, Beträge in US-Dollar. Die Aktienzahl ist die verwässerte Durchschnittszahl, Aktienteilungen sind herausgerechnet.",
        "p.jahr" to "Geschäftsjahr",
        "p.aktien" to "Aktienzahl, verwässert (Mrd.)",
        "p.aktienPct" to "Veränderung zum Vorjahr",
        "p.verg" to "Aktienvergütung (Anteil am Umsatz)",
        "p.fcf" to "Free Cashflow nach Aktienvergütung",
        "p.faellig" to "Fällige Schulden",
        "p.faellig.quelle" to "Rückzahlung von Anleihen und Krediten ab dem Bilanzstichtag {0}, nur Kapital, in US-Dollar. Quelle: SEC, Jahresbericht.",
        "p.faellig.summe" to "Fällig in 5 Jahren",
        "p.faellig.danach" to "Danach",
        "p.faellig.kasse" to "Kasse und kurzfristige Anlagen",
        "p.faellig.fcf" to "Free Cashflow des Jahres",
        "p.faellig.mittel" to "Kasse plus Free Cashflow",
        "p.faellig.zwei" to "Fällig in 2 Jahren",
        "p.faellig.deckung" to "Deckung (Kasse plus Free Cashflow gegen die Fälligkeiten in 2 Jahren)",
    )

    private val EN = mapOf(
        "k.titel" to "Capital use",
        "k.titelJahr" to "Capital use {0}",
        "k.satz.beide" to "Share count {1} over {0} years, buybacks {2} a year",
        "k.satz.aktien" to "Share count {1} over {0} years",
        "k.satz.rueck" to "Buybacks {1} a year over {0} years",
        "k.aktien" to "Share count, diluted",
        "k.aktien.hint" to "{0} shares",
        "k.aktien.erkl" to "Average share count of the fiscal year including shares that can arise from options and stock compensation. The change is against the prior year with stock splits adjusted out. A falling count means the company buys back more shares than it issues. Source: SEC annual reports.",
        "k.verg" to "Stock compensation, share of revenue",
        "k.verg.erkl" to "Pay in shares and options, booked as an expense in the fiscal year without cash leaving. It dilutes shareholders as long as the company does not buy shares back. The share refers to revenue of the same year.",
        "k.fcf" to "Free cash flow after stock compensation",
        "k.fcf.hint" to "Free cash flow {0}",
        "k.fcf.erkl" to "Operating cash flow minus capital spending minus stock compensation. Shows what is left when pay in shares counts like a cash payment.",
        "k.verlauf" to "Year by year",
        "k.kopf.aktien" to "Shares",
        "k.kopf.verg" to "Comp.",
        "k.kopf.fcf" to "FCF after comp.",
        "k.verlauf.erkl" to "Shares: change against the prior year. Comp.: stock compensation in percent of revenue. FCF after comp.: free cash flow minus stock compensation in dollars.",
        "f.titel" to "Debt due in 5 years",
        "f.danach" to "{0} after that",
        "f.erkl" to "Repayment of bonds and loans from the notes to the annual accounts, counted from the balance sheet date {0}. The bars show the first five years, the rest stands behind them. Principal only, without interest. Source: SEC annual report.",
        "f.deckung" to "Coverage of debt due in 2 years",
        "f.deckung.wert" to "{0}×",
        "f.deckung.keine" to "nothing due",
        "f.deckung.hint" to "Cash and free cash flow {0} against {1}",
        "f.deckung.erkl" to "Cash including short-term investments at the balance sheet date plus one year of free cash flow, divided by the debt that falls due in the next two years. From 1.0× on, both together cover the repayment. Bonds are often refinanced. The figure only shows the reserve.",
        "p.titel" to "Capital use",
        "p.quelle" to "Source: SEC annual reports (XBRL), fiscal year to {0}, amounts in US dollars. Share count is the diluted average, stock splits are adjusted out.",
        "p.jahr" to "Fiscal year",
        "p.aktien" to "Diluted share count (bn)",
        "p.aktienPct" to "Change against prior year",
        "p.verg" to "Stock compensation (share of revenue)",
        "p.fcf" to "Free cash flow after stock compensation",
        "p.faellig" to "Debt due",
        "p.faellig.quelle" to "Repayment of bonds and loans from the balance sheet date {0}, principal only, in US dollars. Source: SEC annual report.",
        "p.faellig.summe" to "Due in 5 years",
        "p.faellig.danach" to "After that",
        "p.faellig.kasse" to "Cash and short-term investments",
        "p.faellig.fcf" to "Free cash flow of the year",
        "p.faellig.mittel" to "Cash plus free cash flow",
        "p.faellig.zwei" to "Due in 2 years",
        "p.faellig.deckung" to "Coverage (cash plus free cash flow against debt due in 2 years)",
    )
}
