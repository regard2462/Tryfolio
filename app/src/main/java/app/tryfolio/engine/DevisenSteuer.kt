package app.tryfolio.engine

import app.tryfolio.data.Lot
import app.tryfolio.data.TaxState

// Steuer auf den Verkauf von Fremdwaehrung (0.80), je Wohnsitzland.
// Deutschland: privates Veraeusserungsgeschaeft (§ 23 Abs. 1 Satz 1 Nr. 2 EStG). Gewinne aus Waehrungsbestaenden, die laenger
// als ein Jahr gehalten wurden, sind steuerfrei. Verkauft wird nach FIFO (§ 23 Abs. 1 Satz 1 Nr. 2 Satz 3: die zuerst
// angeschafften Betraege gelten als zuerst veraeussert). Gewinne und Verluste des Jahres innerhalb der Frist werden
// summiert (TaxState.devisenGains), ohne Steuerabzug, weil kein Abzug an der Quelle stattfindet; die Freigrenze betraegt seit
// 2024 1.000 Euro im Jahr (§ 23 Abs. 3 Satz 5): darunter bleibt alles steuerfrei, ab 1.000 Euro ist die ganze Summe
// steuerpflichtig und gehoert in die Steuererklaerung. Die Freigrenze gilt fuer alle privaten Veraeusserungsgeschaefte
// zusammen, die App kennt nur Krypto (privateGains) und Devisen daneben und rechnet sie getrennt.
// Andere Laender: Steuerland.Eintrag mit den optionalen Feldern devArt, devFrist, devFreigrenze und devAusnahme. Ohne sie
// gilt das Standardmodell, die Gewinne werden wie Kursgewinne des Landes behandelt (wie vor 0.80 jede Nicht-Aktie).
object DevisenSteuer {

    // Euro-Grenze der Freigrenze in Deutschland
    const val FREIGRENZE_DE = 1_000.0

    fun verkauf(
        state: TaxState, teile: List<Lot>, preis: Double, gebuehr: Double, gewinn: Double, allowance: Double, now: Long,
        regel: Steuerland.Regel = Steuerland.aktiv(),
    ): Tax.Result {
        val menge = teile.sumOf { it.qty }
        if (regel.istDe) {
            val s = Tax.forYear(state, now)
            val kurz = teile.filter { !Trading.ueberEinJahr(it.ts, now) }
            val anteil = if (menge > 0) kurz.sumOf { it.qty } / menge else 0.0
            val privat = kurz.sumOf { it.qty * (preis - it.price) - it.fee } - gebuehr * anteil
            return Tax.Result(s.copy(devisenGains = s.devisenGains + privat), 0.0, gewinn)
        }
        val e = regel.e
        val s = Tax.forYear(state, now, regel)
        val rs = Steuerland.mitSatz(regel, e.devSatz)
        if (e.devArt == "FREI") return Tax.Result(s, 0.0, gewinn)
        // Ausnahme je Geschaeft: ein Gewinn bis zur Grenze bleibt steuerfrei
        if (e.devAusnahme > 0.0 && gewinn in 0.0..Steuerland.inEuro(e.devAusnahme, Steuerland.devWaehrung(regel))) return Tax.Result(s, 0.0, gewinn)
        // Gewinn aus Posten innerhalb der Frist; Posten darueber sind steuerfrei
        var steuerbar = gewinn
        var anteil = if (e.devFrist == null && e.devArt == null && e.devSatz == null) Steuerland.verkaufsanteil(teile, preis, gebuehr, gewinn, false, now, rs) else 1.0
        if (e.devFrist != null && menge > 0 && gewinn > 0.0) {
            val frist = e.devFrist ?: 0
            val innerhalb = teile.filter { !Steuerland.haeltLaenger(it.ts, now, frist) }
            steuerbar = innerhalb.sumOf { it.qty * (preis - it.price) - it.fee } - gebuehr * innerhalb.sumOf { it.qty } / menge
            anteil = if (steuerbar > 0.0) steuerbar / gewinn else 0.0
        }
        // Freigrenze: bleibt die Jahressumme darunter, fallen keine Steuern an; ab der Grenze zaehlt die ganze Summe
        if (e.devFreigrenze > 0.0) {
            val grenze = Steuerland.inEuro(e.devFreigrenze, Steuerland.devWaehrung(regel))
            val vorher = s.devisenGains
            val summe = vorher + steuerbar
            val neu = s.copy(devisenGains = summe)
            val altB = if (vorher >= grenze && vorher > 0.0) vorher else 0.0
            val neuB = if (summe >= grenze && summe > 0.0) summe else 0.0
            val delta = neuB - altB
            if (delta == 0.0) return Tax.Result(neu, 0.0, gewinn)
            val a = art(e)
            if (delta < 0.0 && a == Steuerland.Art.ERTRAG) {
                val u = kotlin.math.min(-delta, neu.taxedGeneral)
                val erstattung = kotlin.math.min(kotlin.math.max(0.0, neu.taxPaid), kotlin.math.round(u * rs.ertragSatz * 100.0) / 100.0)
                return Tax.Result(neu.copy(taxedGeneral = neu.taxedGeneral - u, taxPaid = neu.taxPaid - erstattung), -erstattung, gewinn + erstattung)
            }
            val r = Steuerland.apply(neu, delta, a, now, rs, 1.0)
            return r.copy(net = gewinn - r.tax)
        }
        return Steuerland.apply(s, gewinn, art(e), now, rs, anteil)
    }

    private fun art(e: Steuerland.Eintrag) = if (e.devSatz == null && e.devArt == "ERTRAG") Steuerland.Art.ERTRAG else Steuerland.Art.KURS
}
