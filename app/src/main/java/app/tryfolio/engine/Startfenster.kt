package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.max

// Savings plan variant of a rule and evaluation over many starting times (0.78).
object SparplanRegel {

    // Monthly instalment in euros. At 1 euro per order, buying one instalment costs 0.2 %.
    const val RATE = 500.0

    // zins: money-weighted return per year as a fraction (internal rate of return of the instalments), null for under one year.
    // maxRueckgang: largest drawdown of the performance adjusted for deposits. imMarkt: share of days with
    // a holding. verlauf and einzahlungen per trading day; empty in the light calculation.
    class Ergebnis(
        val eingezahlt: Double,
        val endwert: Double,
        val zins: Double?,
        val maxRueckgang: Double,
        val kaeufe: Int,
        val verkaeufe: Int,
        val imMarkt: Double,
        val verlauf: List<Double>,
        val einzahlungen: List<Double>,
    )

    // Month per candle (year times 12 plus month).
    fun monthsOf(kerzen: List<Candle>): IntArray = IntArray(kerzen.size) { i -> StrategieLabor.monthAndYear(kerzen[i].t).let { it.second * 12 + it.first } }

    // On the first trading day of the period and of every further month the instalment flows into the cash account. If the
    // state from the previous day's close counts as invested, all cash is bought at the open (the instalment, after a
    // pause also the accumulated instalments); otherwise the holding is sold at the open and the instalments accumulate.
    // Costs as in the strategy test: spread per side and fee per order. Always invested gives plain saving.
    fun simulate(
        d: StrategieLabor.Daten, ziel: BooleanArray, von: Int, bis: Int, kosten: StrategieLabor.Kosten,
        rate: Double = RATE, leicht: Boolean = false, monate: IntArray = monthsOf(d.kerzen),
    ): Ergebnis? {
        if (von < 0 || bis > d.schluss.size || bis - von < 2 || rate <= 0) return null
        val raten = ArrayList<Pair<Long, Double>>()
        val werte = if (leicht) null else ArrayList<Double>(bis - von)
        val gezahlt = if (leicht) null else ArrayList<Double>(bis - von)
        var bar = 0.0
        var stueck = 0.0
        var eingezahlt = 0.0
        var kaeufe = 0
        var verkaeufe = 0
        var tageDrin = 0
        var vorher = 0.0
        var index = 1.0
        var hoechst = 1.0
        var rueckgang = 0.0
        for (i in von until bis) {
            var zufluss = 0.0
            if (i == von || monate[i] != monate[i - 1]) {
                zufluss = rate
                bar += rate
                eingezahlt += rate
                raten += d.kerzen[i].t to rate
            }
            val soll = if (i == 0) ziel[0] else ziel[i - 1]
            val p = d.openingPrice(i)
            if (soll) {
                val geld = bar - kosten.gebuehr
                val kurs = Pricing.ask(p, kosten.spreadBps)
                if (geld > 0 && kurs > 0) {
                    stueck += geld / kurs
                    bar = 0.0
                    kaeufe++
                }
            } else if (stueck > 0) {
                bar += stueck * Pricing.bid(p, kosten.spreadBps) - kosten.gebuehr
                stueck = 0.0
                verkaeufe++
            }
            if (stueck > 0) tageDrin++
            val wert = bar + stueck * d.schluss[i]
            // Performance without the day's deposit
            val basis = vorher + zufluss
            if (basis > 0) index *= wert / basis
            hoechst = max(hoechst, index)
            rueckgang = max(rueckgang, 1.0 - index / hoechst)
            vorher = wert
            werte?.add(wert)
            gezahlt?.add(eingezahlt)
        }
        val ende = d.kerzen[bis - 1].t
        val jahre = (ende - d.kerzen[von].t) / (365.25 * 86_400_000.0)
        val zins = if (jahre < 1.0) null else Analysis.irr(raten, vorher, ende)?.let { it / 100.0 }
        return Ergebnis(eingezahlt, vorher, zins, rueckgang, kaeufe, verkaeufe, tageDrin.toDouble() / (bis - von), werte ?: emptyList(), gezahlt ?: emptyList())
    }

    // Rule and plain saving over the same period. The exit is always that of the rule.
    fun compareWith(
        kerzen: List<Candle>, ab: Int, kosten: StrategieLabor.Kosten, regel: StrategieLabor.Regel, rate: Double = RATE, taktik: Taktik.Reihen? = null,
    ): Pair<Ergebnis, Ergebnis>? {
        val n = kerzen.size
        // With a tactic the signal security forms the signal; a fallback security counts as cash here
        val d = taktik?.daten(n) ?: StrategieLabor.Daten(kerzen)
        if (ab < 0 || n - ab < 20) return null
        val m = monthsOf(kerzen)
        val r = simulate(d, StrategieLabor.targetOf(d, regel), ab, n, kosten, rate, monate = m) ?: return null
        val s = simulate(d, BooleanArray(n) { true }, ab, n, kosten, rate, monate = m) ?: return null
        return r to s
    }
}

// Many starting times: rule and buy and hold from every month start of the price history for fixed holding periods,
// each start with fresh capital. The windows overlap.
object Startfenster {

    val DAUERN = listOf(3, 5, 10, 20)

    // A holding period counts from this many starting months.
    const val MIN_FENSTER = 12

    private const val JAHR_MS = 365.25 * 86_400_000.0

    // Smallest value, quartiles, median and largest value.
    class Spanne(val min: Double, val q1: Double, val median: Double, val q3: Double, val max: Double)

    fun spreadOf(werte: List<Double>): Spanne {
        val s = werte.toDoubleArray().also { it.sort() }
        return Spanne(s.first(), Zufallspfade.quantileOfSorted(s, 0.25), Zufallspfade.quantileOfSorted(s, 0.5), Zufallspfade.quantileOfSorted(s, 0.75), s.last())
    }

    // vorn: starts at which the rule had more value at the end than buy and hold. Return per year and
    // largest drawdown as a fraction; in the savings plan the return is money-weighted.
    class Dauer(
        val jahre: Int,
        val fenster: Int,
        val vorn: Int,
        val regelRendite: Spanne,
        val haltenRendite: Spanne,
        val regelRueckgang: Spanne,
        val haltenRueckgang: Spanne,
    )

    // Starting points: first trading day of every month, at the earliest after StrategieLabor.EINSCHWINGEN trading days (if the
    // series is shorter than twice that, from the second candle). A window reaches to the first candle that lies
    // jahre years after the start; starts whose window goes beyond the end of the series are dropped. The exit
    // only applies to the lump-sum investment. Holding periods with fewer than MIN_FENSTER starts are missing from the result.
    fun calculateIt(
        kerzen: List<Candle>, kosten: StrategieLabor.Kosten, regel: StrategieLabor.Regel,
        ausstieg: StrategieLabor.Ausstieg = StrategieLabor.REGELAUSSTIEG, sparplan: Boolean = false,
        dauern: List<Int> = DAUERN, abbruch: () -> Unit = {}, taktik: Taktik.Reihen? = null,
    ): List<Dauer> {
        val n = kerzen.size
        if (n < 2) return emptyList()
        // Like the main calculation: with a tactic the signal security and fallback security count (on common days), per window
        // cut via von and bis. In the savings plan the fallback security counts as cash.
        val d = taktik?.daten(n) ?: StrategieLabor.Daten(kerzen)
        val ziel = StrategieLabor.targetOf(d, regel)
        val immer = BooleanArray(n) { true }
        val monate = SparplanRegel.monthsOf(kerzen)
        val erster = if (n >= 2 * StrategieLabor.EINSCHWINGEN) StrategieLabor.EINSCHWINGEN else 1
        val starts = (erster until n).filter { monate[it] != monate[it - 1] }
        val letzte = kerzen.last().t
        return dauern.mapNotNull { jahre ->
            val ms = (jahre * JAHR_MS).toLong()
            val rr = ArrayList<Double>()
            val hr = ArrayList<Double>()
            val rd = ArrayList<Double>()
            val hd = ArrayList<Double>()
            var vorn = 0
            var ende = 0
            for (von in starts) {
                val bisZeit = kerzen[von].t + ms
                if (bisZeit > letzte) break
                abbruch()
                while (ende < n && kerzen[ende].t < bisZeit) ende++
                val bis = minOf(ende + 1, n)
                if (sparplan) {
                    val r = SparplanRegel.simulate(d, ziel, von, bis, kosten, leicht = true, monate = monate) ?: continue
                    val h = SparplanRegel.simulate(d, immer, von, bis, kosten, leicht = true, monate = monate) ?: continue
                    rr += r.zins ?: continue
                    hr += h.zins ?: run { rr.removeAt(rr.size - 1); continue }
                    rd += r.maxRueckgang
                    hd += h.maxRueckgang
                    if (r.endwert > h.endwert) vorn++
                } else {
                    val r = StrategieLabor.simulate(d, ziel, von, bis, kosten, leicht = true, ausstieg = ausstieg) ?: continue
                    val h = StrategieLabor.simulate(d, immer, von, bis, kosten, leicht = true) ?: continue
                    rr += r.renditeJahr ?: continue
                    hr += h.renditeJahr ?: run { rr.removeAt(rr.size - 1); continue }
                    rd += r.maxRueckgang
                    hd += h.maxRueckgang
                    if (r.endwert > h.endwert) vorn++
                }
            }
            if (rr.size < MIN_FENSTER) null else Dauer(jahre, rr.size, vorn, spreadOf(rr), spreadOf(hr), spreadOf(rd), spreadOf(hd))
        }
    }
}
