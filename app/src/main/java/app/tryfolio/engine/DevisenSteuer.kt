package app.tryfolio.engine

import app.tryfolio.data.Lot
import app.tryfolio.data.TaxState

// Tax on the sale of foreign currency (0.80), per country of residence.
// Germany: private sale transaction (§ 23 Abs. 1 Satz 1 Nr. 2 EStG). Gains from currency holdings held longer
// than one year are tax-free. Sales follow FIFO (§ 23 Abs. 1 Satz 1 Nr. 2 Satz 3: the amounts acquired
// first count as sold first). Gains and losses of the year within the period are
// summed (TaxState.devisenGains), without tax deduction, since there is no deduction at source; the exemption limit (Freigrenze) has been
// 1,000 euros per year since 2024 (§ 23 Abs. 3 Satz 5): below it everything stays tax-free, from 1,000 euros the whole sum is
// taxable and belongs in the tax return. The exemption limit applies to all private sale transactions
// together, the app only knows crypto (privateGains) and currencies besides and calculates them separately.
// Other countries: Steuerland.Eintrag with the optional fields devArt, devFrist, devFreigrenze and devAusnahme. Without them
// the standard model applies, the gains are treated like capital gains of the country (like every non-stock before 0.80).
object DevisenSteuer {

    // Euro limit of the exemption limit in Germany
    const val FREIGRENZE_DE = 1_000.0

    fun saleOf(
        state: TaxState, teile: List<Lot>, preis: Double, gebuehr: Double, gewinn: Double, allowance: Double, now: Long,
        regel: Steuerland.Regel = Steuerland.activeOnes(),
    ): Tax.Result {
        val menge = teile.sumOf { it.qty }
        if (regel.istDe) {
            val s = Tax.forYear(state, now)
            val kurz = teile.filter { !Trading.isOverOneYear(it.ts, now) }
            val anteil = if (menge > 0) kurz.sumOf { it.qty } / menge else 0.0
            val privat = kurz.sumOf { it.qty * (preis - it.price) - it.fee } - gebuehr * anteil
            return Tax.Result(s.copy(devisenGains = s.devisenGains + privat), 0.0, gewinn)
        }
        val e = regel.e
        val s = Tax.forYear(state, now, regel)
        val rs = Steuerland.withTaxRate(regel, e.devSatz)
        if (e.devArt == "FREI") return Tax.Result(s, 0.0, gewinn)
        // Exemption per transaction: a gain up to the limit stays tax-free
        if (e.devAusnahme > 0.0 && gewinn in 0.0..Steuerland.amountInEuro(e.devAusnahme, Steuerland.allowanceCurrency(regel))) return Tax.Result(s, 0.0, gewinn)
        // Gain from items within the period; items beyond it are tax-free
        var steuerbar = gewinn
        var anteil = if (e.devFrist == null && e.devArt == null && e.devSatz == null) Steuerland.saleShare(teile, preis, gebuehr, gewinn, false, now, rs) else 1.0
        if (e.devFrist != null && menge > 0 && gewinn > 0.0) {
            val frist = e.devFrist ?: 0
            val innerhalb = teile.filter { !Steuerland.isHeldLonger(it.ts, now, frist) }
            steuerbar = innerhalb.sumOf { it.qty * (preis - it.price) - it.fee } - gebuehr * innerhalb.sumOf { it.qty } / menge
            anteil = if (steuerbar > 0.0) steuerbar / gewinn else 0.0
        }
        // Exemption limit: if the annual sum stays below it, no taxes are due; from the limit on the whole sum counts
        if (e.devFreigrenze > 0.0) {
            val grenze = Steuerland.amountInEuro(e.devFreigrenze, Steuerland.allowanceCurrency(regel))
            val vorher = s.devisenGains
            val summe = vorher + steuerbar
            val neu = s.copy(devisenGains = summe)
            val altB = if (vorher >= grenze && vorher > 0.0) vorher else 0.0
            val neuB = if (summe >= grenze && summe > 0.0) summe else 0.0
            val delta = neuB - altB
            if (delta == 0.0) return Tax.Result(neu, 0.0, gewinn)
            val a = kindFor(e)
            if (delta < 0.0 && a == Steuerland.Art.ERTRAG) {
                val u = kotlin.math.min(-delta, neu.taxedGeneral)
                val erstattung = kotlin.math.min(kotlin.math.max(0.0, neu.taxPaid), kotlin.math.round(u * rs.ertragSatz * 100.0) / 100.0)
                return Tax.Result(neu.copy(taxedGeneral = neu.taxedGeneral - u, taxPaid = neu.taxPaid - erstattung), -erstattung, gewinn + erstattung)
            }
            val r = Steuerland.apply(neu, delta, a, now, rs, 1.0)
            return r.copy(net = gewinn - r.tax)
        }
        return Steuerland.apply(s, gewinn, kindFor(e), now, rs, anteil)
    }

    private fun kindFor(e: Steuerland.Eintrag) = if (e.devSatz == null && e.devArt == "ERTRAG") Steuerland.Art.ERTRAG else Steuerland.Art.KURS
}
