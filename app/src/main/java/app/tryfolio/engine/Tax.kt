package app.tryfolio.engine

import app.tryfolio.data.TaxState
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Abgeltungsteuer: 25 % Kapitalertragsteuer plus 5,5 % Soli darauf, zusammen 26,375 %. Vorher werden die
// Verlusttoepfe und der Freistellungsauftrag (1.000 EUR im Jahr, zusammen veranlagte Ehepaare 2.000 EUR) angerechnet.
// Verluste aus Aktienverkaeufen mindern nur Aktiengewinne, alle anderen Verluste alle Ertraege
// einschliesslich Zinsen und Dividenden. Ein Verlust wird zuerst mit den Ertraegen des laufenden Jahres verrechnet,
// die schon gezahlte Steuer kommt zurueck (§ 43a Abs. 3 EStG). Kirchensteuer wird nicht nachgebildet.
// Fuer jedes andere Wohnsitzland rechnet Steuerland (steuerlaender.json); apply, forYear und yearOf waehlen nach dem Land des Nutzers.
object Tax {

    // Werte des laufenden Jahres aus den Steuerwerten (steuerwerte.json), fuer Jahre ohne Eintrag die des juengsten davor.
    val RATE: Double get() = Steuerwerte.jetzt().satz
    val MAX_ALLOWANCE: Double get() = Steuerwerte.jetzt().pauschbetrag
    val MAX_ALLOWANCE_JOINT: Double get() = Steuerwerte.jetzt().pauschbetragPaar

    // Entscheidet ueber den Verlusttopf. ERTRAG sind Dividenden und Zinsen: in Deutschland wie GENERAL, in anderen Laendern
    // mit eigenem Satz und Freibetrag.
    enum class Kind { STOCK, GENERAL, ERTRAG }

    // tax ist bei einer Erstattung negativ.
    data class Result(val state: TaxState, val tax: Double, val net: Double)

    // Zum Jahreswechsel werden Freibetrag und Summen genullt, die Verlusttoepfe bleiben.
    fun forYear(state: TaxState, now: Long, regel: Steuerland.Regel = Steuerland.aktiv()): TaxState {
        val year = Steuerland.jahrVon(now, regel)
        if (year <= state.year) return state
        if (!regel.istDe) return Steuerland.neuesJahr(state, year, regel)
        return TaxState(
            year = year,
            lossPotStocks = state.lossPotStocks,
            lossPotGeneral = state.lossPotGeneral,
        )
    }

    // Verbucht einen Kapitalertrag (positiv) oder Verlust (negativ) und liefert den Steuerabzug.
    // allowance ist der eingerichtete Freistellungsauftrag in EUR (0 = keiner). Fuer andere Laender als Deutschland gilt der
    // Freibetrag des Landes; anteil gewichtet einen Gewinn nach Haltedauer (nur dort).
    fun apply(
        state: TaxState, amount: Double, kind: Kind, allowance: Double, now: Long,
        regel: Steuerland.Regel = Steuerland.aktiv(), anteil: Double = 1.0,
    ): Result {
        if (!regel.istDe) return Steuerland.apply(state, amount, if (kind == Kind.ERTRAG) Steuerland.Art.ERTRAG else Steuerland.Art.KURS, now, regel, anteil)
        var s = forYear(state, now, regel)
        if (!amount.isFinite() || amount == 0.0) return Result(s, 0.0, amount)
        if (amount < 0) return verlust(s, -amount, kind)

        var taxable = amount
        // Aktiengewinne duerfen beide Toepfe nutzen, sonstige Ertraege nur den allgemeinen.
        if (kind == Kind.STOCK && s.lossPotStocks > 0) {
            val use = min(s.lossPotStocks, taxable)
            s = s.copy(lossPotStocks = s.lossPotStocks - use)
            taxable -= use
        }
        if (taxable > 0 && s.lossPotGeneral > 0) {
            val use = min(s.lossPotGeneral, taxable)
            s = s.copy(lossPotGeneral = s.lossPotGeneral - use)
            taxable -= use
        }
        val werte = Steuerwerte.fuer(s.year)
        val allowanceLeft = max(0.0, min(allowance, werte.pauschbetragPaar) - s.allowanceUsed)
        if (taxable > 0 && allowanceLeft > 0) {
            val use = min(allowanceLeft, taxable)
            s = if (kind == Kind.STOCK) s.copy(allowanceUsed = s.allowanceUsed + use, allowanceStocks = s.allowanceStocks + use)
            else s.copy(allowanceUsed = s.allowanceUsed + use, allowanceGeneral = s.allowanceGeneral + use)
            taxable -= use
        }
        val tax = steuer(taxable, werte)
        s = s.copy(
            taxPaid = s.taxPaid + tax,
            gainsStocks = if (kind == Kind.STOCK) s.gainsStocks + amount else s.gainsStocks,
            gainsGeneral = if (kind != Kind.STOCK) s.gainsGeneral + amount else s.gainsGeneral,
            taxedStocks = if (kind == Kind.STOCK) s.taxedStocks + taxable else s.taxedStocks,
            taxedGeneral = if (kind != Kind.STOCK) s.taxedGeneral + taxable else s.taxedGeneral,
        )
        return Result(s, tax, amount - tax)
    }

    // Ein Verlust mindert zuerst die versteuerten Ertraege des Jahres (Steuer zurueck), dann den genutzten
    // Freibetrag, der Rest geht in den Topf. Aktienverluste nur gegen Aktiengewinne, sonstige Verluste zuerst
    // gegen sonstige Ertraege, dann gegen Aktiengewinne.
    private fun verlust(start: TaxState, loss: Double, kind: Kind): Result {
        var s = start
        val werte = Steuerwerte.fuer(start.year)
        var rest = loss
        var verrechnet = 0.0
        if (kind != Kind.STOCK) {
            val u = min(rest, s.taxedGeneral)
            s = s.copy(taxedGeneral = s.taxedGeneral - u); rest -= u; verrechnet += u
        }
        run {
            val u = min(rest, s.taxedStocks)
            s = s.copy(taxedStocks = s.taxedStocks - u); rest -= u; verrechnet += u
        }
        if (kind != Kind.STOCK) {
            val u = min(rest, s.allowanceGeneral)
            s = s.copy(allowanceGeneral = s.allowanceGeneral - u, allowanceUsed = max(0.0, s.allowanceUsed - u)); rest -= u
        }
        run {
            val u = min(rest, s.allowanceStocks)
            s = s.copy(allowanceStocks = s.allowanceStocks - u, allowanceUsed = max(0.0, s.allowanceUsed - u)); rest -= u
        }
        val erstattung = min(max(0.0, s.taxPaid), steuer(verrechnet, werte))
        s = s.copy(taxPaid = s.taxPaid - erstattung)
        if (rest > 0) {
            s = if (kind == Kind.STOCK) s.copy(lossPotStocks = s.lossPotStocks + rest)
            else s.copy(lossPotGeneral = s.lossPotGeneral + rest)
        }
        return Result(s, -erstattung, -loss + erstattung)
    }

    // Kapitalertragsteuer und Soli je fuer sich auf volle Cent abgerundet (§ 4 SolZG).
    fun steuer(base: Double, werte: Steuerwerte.Jahr = Steuerwerte.jetzt()): Double {
        if (!base.isFinite() || base <= 0.0) return 0.0
        val kest = abrunden(base * werte.abgeltung / 100.0)
        return kest + abrunden(kest * werte.soli / 100.0)
    }

    // Steuerjahr nach dem Land des Nutzers (meist das Kalenderjahr)
    fun yearOf(ts: Long): Int = Steuerland.jahrVon(ts)

    private fun abrunden(v: Double): Double = floor(v * 100.0 + 1e-7) / 100.0
}
