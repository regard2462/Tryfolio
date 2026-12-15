package app.tryfolio.engine

import kotlin.math.abs

// Kapitalkennzahlen aus dem letzten Geschaeftsjahr: Kurs je operativem Cashflow, Zinsdeckung, ROIC, Owner Earnings
// (Buffett, Erhaltungs-Capex nach Greenwald) und FCF-Rendite. Reine Rechnungen ohne Abruf, Betraege in der Berichtswaehrung, Prozentwerte als Prozent
// (5,0 = 5 %).
object Kapitalkennzahlen {

    data class Ergebnis(val kursCashflow: Double?, val zinsdeckung: Double?, val roic: Double?, val ownerRendite: Double?, val fcfRendite: Double? = null)

    // Boersenwert geteilt durch den operativen Cashflow; nur mit beiden endlichen, positiven Werten
    fun kursCashflow(boersenwert: Double?, cashflow: Double?): Double? {
        if (boersenwert == null || cashflow == null || !boersenwert.isFinite() || !cashflow.isFinite()) return null
        if (!(boersenwert > 0) || !(cashflow > 0)) return null
        return boersenwert / cashflow
    }

    // Gewinn vor Zinsen und Steuern geteilt durch den Zinsaufwand desselben Jahres; ohne Zinsangabe null (Apple etwa
    // meldet den Zinsaufwand seit 2024 nicht mehr)
    fun zinsdeckung(j: Qualitaet.Jahr): Double? {
        val zins = j.zinsaufwand ?: return null
        val ebit = j.ebit ?: return null
        if (!(zins > 0)) return null
        return ebit / zins
    }

    // [Gemini-Pruefung] Die Quelle nennt den Zinsaufwand ausdruecklich mit null und der Gewinn vor Zinsen ist positiv: keine Zinsen zu decken.
    // Fehlt die Angabe ganz (null), ist das keine Aussage.
    fun zinsFrei(j: Qualitaet.Jahr): Boolean = j.zinsaufwand == 0.0 && (j.ebit ?: 0.0) > 0.0

    // [0.90] Investiertes Kapital: die Angabe der Quelle; ist sie nur das Eigenkapital (Nestle: 32,81 Mrd. CHF bei 57,85 Mrd. Schulden, ROIC 28,9 % statt 11 %),
    // gilt Eigenkapital plus Nettofinanzschulden (Schulden minus Kasse, nicht unter null). Das Eigenkapital ist das der Stammaktionaere, sonst Bilanzsumme minus Verbindlichkeiten.
    fun investiertesKapital(j: Qualitaet.Jahr): Double? {
        val quelle = j.investiertesKapital?.takeIf { it.isFinite() && it > 0.0 }
        val ek = j.eigenkapitalStamm?.takeIf { it.isFinite() && it > 0.0 }
            ?: run { val b = j.bilanzsumme; val v = j.verbindlichkeiten; if (b != null && v != null && b > v) b - v else null }
        val schulden = j.gesamtschulden?.takeIf { it.isFinite() && it > 0.0 }
        if (quelle != null && ek != null && schulden != null && schulden > 0.05 * ek && abs(quelle / ek - 1.0) <= 0.05) {
            val netto = (schulden - (j.kasse?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0)).coerceAtLeast(0.0)
            return ek + netto
        }
        return quelle
    }

    // Gewinn vor Zinsen nach Steuern geteilt durch das investierte Kapital, in Prozent
    fun roic(j: Qualitaet.Jahr): Double? {
        val ebit = j.ebit ?: return null
        val satz = j.steuersatz ?: return null
        val kapital = investiertesKapital(j) ?: return null
        if (satz < 0.0 || satz > 1.0) return null
        if (!(kapital > 0)) return null
        return ebit * (1.0 - satz) / kapital * 100.0
    }

    // Freier Cashflow: operativer Cashflow minus Investitionen in Anlagen (capex ist negativ gemeldet, das Vorzeichen egal); ohne capex
    // der freie Cashflow der Quelle. [0.90] Frueher hiess diese Groesse "Owner Earnings", sie ist aber der FCF.
    fun freierCashflow(j: Qualitaet.Jahr): Double? {
        val cf = j.cashflow
        val capex = j.capex
        if (cf != null && capex != null) return cf - abs(capex)
        return j.freierCashflow
    }

    // [0.90] Owner Earnings nach Buffett, mit Erhaltungs-Capex nach Greenwald et al., Value Investing (2001), Kapitel zum Ertragswert (EPV):
    //   Wachstums-Capex = (Sachanlagen / Umsatz, Mittel der Jahre) × Umsatzzuwachs des Jahres
    //   Erhaltungs-Capex = Capex − Wachstums-Capex, begrenzt auf 0 bis Capex
    //   Owner Earnings = Nettogewinn + Abschreibungen − Erhaltungs-Capex
    // Das ist eine Naeherung: Buffett (1986) nennt zusaetzlich Aenderungen des Umlaufvermoegens. Ohne Sachanlagen, Umsatz (zwei Jahre),
    // Capex, Abschreibungen oder Gewinn gibt es keinen Wert. Das letzte Jahr der Liste ist das gerechnete.
    fun ownerEarnings(jahre: List<Qualitaet.Jahr>): Double? {
        val j = jahre.sortedBy { it.ende }
        val l = j.lastOrNull() ?: return null
        val vor = j.getOrNull(j.size - 2) ?: return null
        val umsatz = l.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return null
        val umsatzVor = vor.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return null
        val gewinn = l.nettogewinn?.takeIf { it.isFinite() } ?: return null
        val da = l.abschreibungen?.takeIf { it.isFinite() }?.let { abs(it) } ?: return null
        val capex = l.capex?.takeIf { it.isFinite() }?.let { abs(it) } ?: return null
        val anteile = j.mapNotNull { x ->
            val sa = x.sachanlagen?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            val u = x.umsatz?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            sa / u
        }
        if (l.sachanlagen == null || anteile.isEmpty()) return null
        val wachstumsCapex = anteile.average() * (umsatz - umsatzVor)
        val erhaltung = (capex - wachstumsCapex).coerceIn(0.0, capex)
        return gewinn + da - erhaltung
    }

    // Owner Earnings (oder freier Cashflow) geteilt durch den Boersenwert, in Prozent
    fun ownerRendite(oe: Double?, boersenwert: Double?): Double? {
        if (oe == null || boersenwert == null || !boersenwert.isFinite() || !(boersenwert > 0)) return null
        return oe / boersenwert * 100.0
    }

    // Alle vier Kennzahlen fuer das letzte Jahr; ohne Jahr null. Der Cashflow der letzten zwoelf Monate geht vor dem
    // Jahreswert.
    // [0.90] sbcModus: dieselbe Einstellung wie in den Modellen (Aktienverguetung.AUTO, IMMER, NIE): der freie Cashflow der Rendite zieht die aktienbasierte Verguetung ab
    fun berechne(jahre: List<Qualitaet.Jahr>, boersenwert: Double?, sbcModus: Int = Aktienverguetung.AUTO): Ergebnis? {
        val j = jahre.lastOrNull() ?: return null
        val kc = kursCashflow(boersenwert, j.cashflowLaufend ?: j.cashflow)
        val oe = ownerEarnings(jahre)
        val sbc = Aktienverguetung.abzug(j, Aktienverguetung.abziehen(jahre, sbcModus))
        return Ergebnis(kc, zinsdeckung(j), roic(j), ownerRendite(oe, boersenwert), ownerRendite(freierCashflow(j)?.let { it - sbc }, boersenwert))
    }
}
