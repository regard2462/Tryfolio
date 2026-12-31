package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

// Savings plan review (0.78): two questions about entry, computed on month-end prices.
// 1. An amount all at once or in equal monthly installments, across all start months of the price series.
// 2. Buy every month or collect the installment and only buy at a distance from the high.
// Waiting money earns no interest. Costs as in trading in the app: every purchase at the ask price, a single order
// costs the order fee, the execution of a savings plan nothing.
object EinstiegVergleich {

    // Fewer start months do not give a distribution.
    const val MIN_ZEITRAEUME = 12

    // spreadBps: full spread between bid and ask price in basis points, as in the settings.
    data class Kosten(val spreadBps: Double = 0.0, val order: Double = Trading.FEE, val sparplan: Double = 0.0)

    data class Monat(val t: Long, val kurs: Double)

    // Last closing price per calendar month, sorted by time. A month without a price gets the state of the previous month,
    // so that each step is exactly one month. The current month is at the end with its last price.
    fun monthEnds(daily: List<Candle>, zone: ZoneId = ZoneId.systemDefault()): List<Monat> {
        val aus = ArrayList<Monat>()
        var letzter = Int.MIN_VALUE
        for (c in daily.filter { it.close > 0 && it.close.isFinite() }.sortedBy { it.t }) {
            val ym = YearMonth.from(Instant.ofEpochMilli(c.t).atZone(zone))
            val nr = ym.year * 12 + ym.monthValue
            if (nr == letzter) { aus[aus.size - 1] = Monat(c.t, c.close); continue }
            if (aus.isNotEmpty()) repeat(nr - letzter - 1) { aus += aus.last() }
            aus += Monat(c.t, c.close)
            letzter = nr
        }
        return aus
    }

    // Unit count for an amount: fee up front, purchase at the ask price.
    fun piecesOf(betrag: Double, kurs: Double, gebuehr: Double, spreadBps: Double): Double {
        val brief = Pricing.ask(kurs, spreadBps)
        return if (betrag <= gebuehr || brief <= 0) 0.0 else (betrag - gebuehr) / brief
    }

    fun median(werte: List<Double>): Double {
        val s = werte.sorted()
        return if (s.isEmpty()) 0.0 else if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // 1. Lump sum against installments

    // start: index of the start month. vorsprung: final value of the lump sum against that of the installments in percent.
    // rueckgang: largest drawdown of the path from its own high in percent (negative or 0), cash counts.
    data class Fall(
        val start: Int, val einmal: Double, val raten: Double, val vorsprung: Double,
        val rueckgangEinmal: Double, val rueckgangRaten: Double,
    )

    data class Verteilung(
        val faelle: List<Fall>, val vorn: Int, val mittel: Double, val median: Double,
        val schlechtester: Fall, val bester: Fall, val rueckgangEinmal: Double, val rueckgangRaten: Double,
    ) {
        val anteil: Double get() = vorn * 100.0 / faelle.size
    }

    // betrag all at once (one order) or in raten equal parts in the months start to start + raten - 1
    // (savings plan). The state in month start + horizont is compared, horizont at least raten. One case per
    // start month; null with fewer than MIN_ZEITRAEUME cases.
    fun lumpSumVsInstallments(kurse: List<Double>, betrag: Double, raten: Int, horizont: Int = raten, kosten: Kosten = Kosten()): Verteilung? {
        if (betrag <= 0 || raten < 1 || horizont < raten) return null
        val anzahl = kurse.size - horizont
        if (anzahl < MIN_ZEITRAEUME) return null
        val teil = betrag / raten
        val faelle = ArrayList<Fall>(anzahl)
        val wegEinmal = DoubleArray(horizont + 1)
        val wegRaten = DoubleArray(horizont + 1)
        for (s in 0 until anzahl) {
            val einmalStueck = piecesOf(betrag, kurse[s], kosten.order, kosten.spreadBps)
            var ratenStueck = 0.0
            var bar = betrag
            for (m in 0..horizont) {
                val k = kurse[s + m]
                if (m < raten) { ratenStueck += piecesOf(teil, k, kosten.sparplan, kosten.spreadBps); bar -= teil }
                wegEinmal[m] = einmalStueck * k
                wegRaten[m] = ratenStueck * k + if (m < raten - 1) bar else 0.0
            }
            val e = wegEinmal[horizont]
            val r = wegRaten[horizont]
            if (e <= 0 || r <= 0) continue
            faelle += Fall(s, e, r, (e / r - 1.0) * 100.0, Analysis.maxDrawdown(wegEinmal.asList()), Analysis.maxDrawdown(wegRaten.asList()))
        }
        if (faelle.size < MIN_ZEITRAEUME) return null
        val v = faelle.map { it.vorsprung }
        return Verteilung(
            faelle = faelle, vorn = faelle.count { it.vorsprung > 0 }, mittel = v.average(), median = median(v),
            schlechtester = faelle.minBy { it.vorsprung }, bester = faelle.maxBy { it.vorsprung },
            rueckgangEinmal = median(faelle.map { it.rueckgangEinmal }), rueckgangRaten = median(faelle.map { it.rueckgangRaten }),
        )
    }

    // Classes of equal width for the distribution; the limits are on multiples of the width, so zero is always
    // a limit. von: lower limit of the class.
    data class Klasse(val von: Double, val anzahl: Int)

    data class Histogramm(val breite: Double, val klassen: List<Klasse>)

    fun histogram(werte: List<Double>, zielKlassen: Int = 16): Histogramm? {
        val gut = werte.filter { it.isFinite() }
        if (gut.isEmpty()) return null
        // If all values are nearly equal, a minimum span applies
        val spanne = maxOf(gut.max() - gut.min(), 0.1)
        val roh = spanne / zielKlassen
        val zehner = 10.0.pow(floor(log10(roh)))
        val breite = listOf(1.0, 2.0, 5.0, 10.0).map { it * zehner }.first { it >= roh }
        val erste = floor(gut.min() / breite).toInt()
        val letzte = floor(gut.max() / breite).toInt()
        val zahl = IntArray(letzte - erste + 1)
        gut.forEach { zahl[(floor(it / breite).toInt() - erste).coerceIn(0, zahl.size - 1)]++ }
        return Histogramm(breite, zahl.mapIndexed { i, n -> Klasse((erste + i) * breite, n) })
    }

    // 2. Buying dips against plain saving

    // Highest price up to and including each month.
    fun runningHighs(kurse: List<Double>): List<Double> {
        var h = 0.0
        return kurse.map { if (it > h) h = it; h }
    }

    // stur: buys every installment immediately (savings plan). warten: collects and buys everything at once (order). verlauf and bargeld
    // per month von..bis (empty without mitVerlauf). wartenMittel, wartenLaengste: months an installment sat in the account
    // between deposit and purchase; installments not invested at the end count up to the last month.
    data class Lauf(
        val von: Int, val bis: Int, val eingezahlt: Double, val endStur: Double, val endWarten: Double,
        val kaeufe: Int, val wartenMittel: Double, val wartenLaengste: Int, val restBar: Double,
        val verlaufStur: List<Double>, val verlaufWarten: List<Double>, val bargeld: List<Double>,
    ) {
        // Final value of the waiter against that of the plain saver in percent
        val vorsprung: Double get() = if (endStur > 0) (endWarten / endStur - 1.0) * 100.0 else 0.0
    }

    // Both pay in the same installment in the months von to bis - 1, valuation is in month bis. The waiter buys
    // when the price is at least schwelle (0,1 = 10 %) below the high of the whole series up to then, otherwise as soon as
    // the oldest installment has been lying for hoechstWarten months (null = never).
    fun dipBuying(
        kurse: List<Double>, hoch: List<Double>, rate: Double, schwelle: Double, hoechstWarten: Int?, kosten: Kosten = Kosten(),
        von: Int = 0, bis: Int = kurse.size - 1, mitVerlauf: Boolean = true,
    ): Lauf? {
        if (rate <= 0 || von < 0 || bis >= kurse.size || bis <= von || hoch.size != kurse.size) return null
        var stur = 0.0
        var stk = 0.0
        var bar = 0.0
        var liegen = 0
        var kaeufe = 0
        var summe = 0L
        var laengste = 0
        val vs = ArrayList<Double>(); val vw = ArrayList<Double>(); val vb = ArrayList<Double>()
        for (m in von until bis) {
            val k = kurse[m]
            stur += piecesOf(rate, k, kosten.sparplan, kosten.spreadBps)
            bar += rate
            liegen++
            val tief = k <= hoch[m] * (1.0 - schwelle)
            if (tief || (hoechstWarten != null && liegen - 1 >= hoechstWarten)) {
                stk += piecesOf(bar, k, kosten.order, kosten.spreadBps)
                bar = 0.0
                kaeufe++
                summe += liegen.toLong() * (liegen - 1) / 2
                laengste = maxOf(laengste, liegen - 1)
                liegen = 0
            }
            if (mitVerlauf) { vs += stur * k; vw += stk * k + bar; vb += bar }
        }
        if (liegen > 0) {
            summe += liegen.toLong() * (liegen + 1) / 2
            laengste = maxOf(laengste, liegen)
        }
        val ende = kurse[bis]
        if (mitVerlauf) { vs += stur * ende; vw += stk * ende + bar; vb += bar }
        val monate = bis - von
        return Lauf(von, bis, rate * monate, stur * ende, stk * ende + bar, kaeufe, summe.toDouble() / monate, laengste, bar, vs, vw, vb)
    }

    data class Rollierend(val horizont: Int, val zeitraeume: Int, val vorn: Int, val mittel: Double, val median: Double) {
        val anteil: Double get() = vorn * 100.0 / zeitraeume
    }

    // The same comparison for every start month over horizont months; null with fewer than MIN_ZEITRAEUME starts.
    fun rollingDipBuying(
        kurse: List<Double>, rate: Double, schwelle: Double, hoechstWarten: Int?, horizont: Int, kosten: Kosten = Kosten(),
    ): Rollierend? {
        val anzahl = kurse.size - horizont
        if (horizont < 1 || anzahl < MIN_ZEITRAEUME) return null
        val hoch = runningHighs(kurse)
        val v = (0 until anzahl).mapNotNull { s -> dipBuying(kurse, hoch, rate, schwelle, hoechstWarten, kosten, s, s + horizont, false)?.vorsprung }
        if (v.size < MIN_ZEITRAEUME) return null
        return Rollierend(horizont, v.size, v.count { it > 1e-9 }, v.average(), median(v))
    }

    // Longest of the horizons (in months) for which the series yields MIN_ZEITRAEUME start months.
    fun bestHorizon(monate: Int, wahl: List<Int> = listOf(120, 60, 36)): Int? = wahl.sortedDescending().firstOrNull { monate - it >= MIN_ZEITRAEUME }
}
