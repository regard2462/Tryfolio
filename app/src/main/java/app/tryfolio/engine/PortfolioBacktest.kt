package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Backtest of a portfolio of several securities with fixed target weights (0.78). Pure calculation without network:
// input are daily closing prices per security in euros (time in ms, price), target weights, a rebalancing rule, start amount
// and payments; output are value series, time-weighted index, trades and metrics.
// Procedure per trading day (each day on which at least one security has a price; missing prices are carried forward from the last
// day): update prices, invest due payments by target weights or withdraw them proportionally, then check whether
// to rebalance. The period is the common one of all securities with weight.
// Costs per buy and sale: half spread of the amount and a fixed fee per order, as in the strategy test.
object PortfolioBacktest {

    const val TAG = 86_400_000L
    private const val JAHR_TAGE = 365.25

    // If a security ends at most this many days before the latest, it counts as ongoing (holidays, other exchanges).
    const val ENDE_TOLERANZ = 8L

    // Rebalancing by calendar: every monate months from the start day, 0 = never.
    enum class Takt(val monate: Int) { NIE(0), JAEHRLICH(12), HALBJAEHRLICH(6), QUARTAL(3), MONATLICH(1) }

    // band: deviation from the target weight as a fraction (0.05 = 5 percentage points) from which the whole portfolio is
    // rebalanced; with a band the interval does not count. Small building blocks have a tighter band, as in Umschichtschwelle.
    data class Regel(val takt: Takt = Takt.JAEHRLICH, val band: Double? = null)

    data class Kosten(val spreadBps: Double = 0.0, val gebuehr: Double = 0.0)

    // betrag positive: deposit, negative: withdrawal.
    data class Zahlung(val t: Long, val betrag: Double)

    data class Eingabe(
        val kurse: List<List<Pair<Long, Double>>>,
        val gewichte: List<Double>,
        val regel: Regel = Regel(),
        val start: Double = 10_000.0,
        val zahlungen: List<Zahlung> = emptyList(),
        val kosten: Kosten = Kosten(),
        // Bounds of the period in ms; without them the whole common period applies.
        val von: Long? = null,
        val bis: Long? = null,
    )

    // wert: position in the input. betrag positive: buy, negative: sale.
    data class Geschaeft(val t: Long, val wert: Int, val betrag: Double, val kosten: Double, val umschichtung: Boolean)

    data class Ergebnis(
        // Portfolio value at the end of each trading day.
        val verlauf: List<Pair<Long, Double>>,
        // Time-weighted index: 1 on the start day before costs; payments do not change it, costs do.
        val index: List<Pair<Long, Double>>,
        val geschaefte: List<Geschaeft>,
        val umschichtungen: Int,
        val kosten: Double,
        // Booked payments including the start amount.
        val zahlungen: List<Zahlung>,
    ) {
        val endwert: Double get() = verlauf.last().second
        val eingezahlt: Double get() = zahlungen.sumOf { it.betrag }
    }

    // Calendar without time zone: days since 1970 from year, month, day and back (proleptic Gregorian).

    fun dateOf(tag: Long): Triple<Int, Int, Int> {
        val z = tag + 719_468L
        val aera = z.floorDiv(146_097L)
        val tagDerAera = (z - aera * 146_097L).toInt()
        val jahrDerAera = (tagDerAera - tagDerAera / 1460 + tagDerAera / 36_524 - tagDerAera / 146_096) / 365
        val tagImJahr = tagDerAera - (365 * jahrDerAera + jahrDerAera / 4 - jahrDerAera / 100)
        val mp = (5 * tagImJahr + 2) / 153
        val d = tagImJahr - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val j = jahrDerAera + aera.toInt() * 400 + if (m <= 2) 1 else 0
        return Triple(j, m, d)
    }

    fun dayFrom(jahr: Int, monat: Int, tag: Int): Long {
        val j = if (monat <= 2) jahr - 1 else jahr
        val aera = j.floorDiv(400)
        val jahrDerAera = j - aera * 400
        val tagImJahr = (153 * (if (monat > 2) monat - 3 else monat + 9) + 2) / 5 + tag - 1
        val tagDerAera = jahrDerAera * 365 + jahrDerAera / 4 - jahrDerAera / 100 + tagImJahr
        return aera * 146_097L + tagDerAera - 719_468L
    }

    fun monthLength(jahr: Int, monat: Int): Int = when (monat) {
        2 -> if (jahr % 4 == 0 && (jahr % 100 != 0 || jahr % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    // Full months from start to tag; the month is full on the same day of the month, in shorter months on the last.
    fun monthsSince(start: Long, tag: Long): Int {
        val (j0, m0, d0) = dateOf(start)
        val (j, m, d) = dateOf(tag)
        val voll = d >= min(d0, monthLength(j, m))
        return (j - j0) * 12 + (m - m0) - if (voll) 0 else 1
    }

    // Monthly payments: from one month after von on the same day of the month, up to and including bis.
    fun savingsContributions(von: Long, bis: Long, betrag: Double): List<Zahlung> {
        if (!(betrag > 0) || bis <= von) return emptyList()
        val (j0, m0, d0) = dateOf(von.floorDiv(TAG))
        val aus = ArrayList<Zahlung>()
        var n = 1
        while (true) {
            val monate = j0 * 12 + (m0 - 1) + n
            val j = monate.floorDiv(12)
            val m = monate - j * 12 + 1
            val t = dayFrom(j, m, min(d0, monthLength(j, m))) * TAG
            if (t > bis) break
            aus += Zahlung(t, betrag)
            n++
        }
        return aus
    }

    // Prices of a security as days and closing prices, ascending, per day the last valid price.
    private class Kursreihe(val tage: LongArray, val kurse: DoubleArray)

    private fun priceSeries(reihe: List<Pair<Long, Double>>): Kursreihe {
        val sauber = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        val tage = ArrayList<Long>(sauber.size)
        val kurse = ArrayList<Double>(sauber.size)
        for ((t, k) in sauber) {
            val d = t.floorDiv(TAG)
            if (tage.isNotEmpty() && tage.last() == d) kurse[kurse.lastIndex] = k else { tage += d; kurse += k }
        }
        return Kursreihe(tage.toLongArray(), kurse.toDoubleArray())
    }

    // Common period of several price series in ms (first and last day); null if one is empty or nothing
    // common remains.
    fun periodFor(kurse: List<List<Pair<Long, Double>>>): Pair<Long, Long>? = boundsOf(kurse.map { priceSeries(it) })?.let { it.first * TAG to it.second * TAG }

    private fun boundsOf(reihen: List<Kursreihe>): Pair<Long, Long>? {
        if (reihen.isEmpty() || reihen.any { it.tage.isEmpty() }) return null
        val anfang = reihen.maxOf { it.tage.first() }
        val spaet = reihen.maxOf { it.tage.last() }
        val frueh = reihen.minOf { it.tage.last() }
        val ende = if (spaet - frueh <= ENDE_TOLERANZ) spaet else frueh
        return if (ende > anfang) anfang to ende else null
    }

    // Permitted deviation of a building block with a band: the band, for small building blocks at most the fraction
    // RELATIV of its target (like Umschichtschwelle.schwelle for the fixed band of 10 points).
    fun allowed(ziel: Double, band: Double): Double =
        if (ziel <= Umschichtschwelle.KLEIN_BIS) min(band, ziel * Umschichtschwelle.RELATIV) else band

    // Null for unsuitable input, without a common period or with fewer than two trading days.
    fun calculateIt(e: Eingabe): Ergebnis? {
        if (e.kurse.isEmpty() || e.kurse.size != e.gewichte.size || !(e.start > 0) || !e.start.isFinite()) return null
        if (e.gewichte.any { !it.isFinite() || it < 0 }) return null
        val summe = e.gewichte.sum()
        if (!(summe > 0)) return null
        // Only securities with weight count, their position in the input is kept for the trades
        val stellen = e.gewichte.indices.filter { e.gewichte[it] > 0 }
        val n = stellen.size
        val w = DoubleArray(n) { e.gewichte[stellen[it]] / summe }
        val reihen = stellen.map { priceSeries(e.kurse[it]) }
        val (gemeinsamAb, gemeinsamBis) = boundsOf(reihen) ?: return null
        val anfang = maxOf(gemeinsamAb, e.von?.floorDiv(TAG) ?: Long.MIN_VALUE)
        val ende = minOf(gemeinsamBis, e.bis?.floorDiv(TAG) ?: Long.MAX_VALUE)
        if (ende <= anfang) return null
        val tage = reihen.flatMap { r -> r.tage.filter { it in anfang..ende } }.distinct().sorted()
        if (tage.size < 2) return null

        val halb = e.kosten.spreadBps / 20_000.0
        val gebuehr = e.kosten.gebuehr
        val zeiger = IntArray(n) { i -> reihen[i].tage.indexOfLast { it <= tage.first() }.coerceAtLeast(0) }
        val kurs = DoubleArray(n)
        val stueck = DoubleArray(n)
        val geschaefte = ArrayList<Geschaeft>()
        val gebucht = ArrayList<Zahlung>()
        var kostenSumme = 0.0
        var umschichtungen = 0
        fun valueFor(): Double { var s = 0.0; for (i in 0 until n) s += stueck[i] * kurs[i]; return s }

        // Invest amount by target weights
        fun kaufen(t: Long, betrag: Double) {
            for (i in 0 until n) {
                val b = betrag * w[i]
                if (b <= 0) continue
                val k = min(b, b * halb + gebuehr)
                stueck[i] += (b - k) / kurs[i]
                kostenSumme += k
                geschaefte += Geschaeft(t, stellen[i], b, k, false)
            }
        }

        // Take amount proportionally from all securities; the costs of the sale reduce the payout, not the portfolio.
        // Returns the withdrawn amount (at most the whole portfolio).
        fun withdrawAmount(t: Long, betrag: Double): Double {
            val gesamt = valueFor()
            if (gesamt <= 0) return 0.0
            val anteil = min(1.0, betrag / gesamt)
            for (i in 0 until n) {
                val b = stueck[i] * kurs[i] * anteil
                if (b <= 0) continue
                val k = min(b, b * halb + gebuehr)
                stueck[i] *= 1 - anteil
                kostenSumme += k
                geschaefte += Geschaeft(t, stellen[i], -b, k, false)
            }
            return gesamt * anteil
        }

        // Set everything to the target weights; the costs are deducted from the portfolio value. Without a necessary trade nothing happens.
        fun rebalanceCard(t: Long) {
            val gesamt = valueFor()
            if (gesamt <= 0) return
            val schwelle = gesamt * 1e-7
            var k = 0.0
            var noetig = false
            val kostenJe = DoubleArray(n)
            val bewegt = BooleanArray(n)
            for (i in 0 until n) {
                val delta = gesamt * w[i] - stueck[i] * kurs[i]
                if (abs(delta) <= schwelle) continue
                noetig = true
                bewegt[i] = true
                kostenJe[i] = abs(delta) * halb + gebuehr
                k += kostenJe[i]
            }
            if (!noetig) return
            val rest = maxOf(0.0, gesamt - k)
            // [Gemini review] The amount in the log is the actually traded one (target value after costs), not the one before costs
            val neu = ArrayList<Geschaeft>(n)
            for (i in 0 until n) if (bewegt[i]) neu += Geschaeft(t, stellen[i], rest * w[i] - stueck[i] * kurs[i], kostenJe[i], true)
            for (i in 0 until n) stueck[i] = rest * w[i] / kurs[i]
            kostenSumme += min(k, gesamt)
            geschaefte += neu
            umschichtungen++
        }

        val zahlungen = e.zahlungen.filter { it.betrag.isFinite() && it.betrag != 0.0 }.sortedBy { it.t }
        // Payments up to the start day do not belong to the period
        var z = zahlungen.indexOfFirst { it.t.floorDiv(TAG) > tage.first() }.let { if (it < 0) zahlungen.size else it }
        val verlauf = ArrayList<Pair<Long, Double>>(tage.size)
        val indexReihe = ArrayList<Pair<Long, Double>>(tage.size)
        var index = 1.0
        var vorher = 0.0
        // Costs of a day take effect in the index on the next day, so that it starts at 1 on the start day
        var uebertrag = 1.0
        var periode = 0
        val band = e.regel.band?.takeIf { it.isFinite() && it >= 0 }

        for ((k, d) in tage.withIndex()) {
            for (i in 0 until n) {
                val r = reihen[i]
                while (zeiger[i] + 1 < r.tage.size && r.tage[zeiger[i] + 1] <= d) zeiger[i]++
                kurs[i] = r.kurse[zeiger[i]]
            }
            val t = d * TAG
            val offen = valueFor()
            var fluss = 0.0
            if (k == 0) {
                kaufen(t, e.start)
                gebucht += Zahlung(t, e.start)
                fluss = e.start
            } else {
                if (vorher > 0) index *= uebertrag * offen / vorher
                uebertrag = 1.0
                while (z < zahlungen.size && zahlungen[z].t.floorDiv(TAG) <= d) {
                    val b = zahlungen[z++].betrag
                    if (b > 0) { kaufen(t, b); gebucht += Zahlung(t, b); fluss += b }
                    else {
                        val raus = withdrawAmount(t, -b)
                        if (raus > 0) { gebucht += Zahlung(t, -raus); fluss -= raus }
                    }
                }
                val gesamt = valueFor()
                if (gesamt > 0) {
                    val faellig = if (band != null) {
                        (0 until n).any { i -> abs(stueck[i] * kurs[i] / gesamt - w[i]) > allowed(w[i], band) + 1e-12 }
                    } else if (e.regel.takt.monate > 0) {
                        val p = monthsSince(tage.first(), d) / e.regel.takt.monate
                        if (p > periode) { periode = p; true } else false
                    } else false
                    if (faellig) rebalanceCard(t)
                }
            }
            val schluss = valueFor()
            val brutto = offen + fluss
            if (brutto > 0) uebertrag *= schluss / brutto
            vorher = schluss
            verlauf += t to schluss
            indexReihe += t to index
        }
        // Costs of the last day still belong in the index
        if (uebertrag != 1.0 && indexReihe.size > 1) indexReihe[indexReihe.lastIndex] = indexReihe.last().first to index * uebertrag
        return Ergebnis(verlauf, indexReihe, geschaefte, umschichtungen, kostenSumme, gebucht)
    }

    // In purchasing power of the start day: values, index and payments divided by the price increase since the start.
    // preis: price index at the time (ms); null if it is missing at the start or at a point.
    fun realValue(e: Ergebnis, preis: (Long) -> Double?): Ergebnis? {
        val p0 = preis(e.verlauf.first().first)?.takeIf { it > 0 } ?: return null
        fun factorOf(t: Long): Double? = preis(t)?.takeIf { it > 0 }?.let { p0 / it }
        val verlauf = e.verlauf.map { (t, v) -> t to v * (factorOf(t) ?: return null) }
        val index = e.index.map { (t, v) -> t to v * (factorOf(t) ?: return null) }
        val zahlungen = e.zahlungen.map { it.copy(betrag = it.betrag * (factorOf(it.t) ?: return null)) }
        return e.copy(verlauf = verlauf, index = index, zahlungen = zahlungen)
    }

    // Largest drawdown from the high: tiefe negative as a fraction, von = day of the high, tief = day of the low, bis = day
    // on which the high was reached again (null if not yet), tage = duration from the high until then or to the end.
    data class Rueckgang(val tiefe: Double, val von: Long, val tief: Long, val bis: Long?, val tage: Long)

    fun declineOf(reihe: List<Pair<Long, Double>>): Rueckgang? {
        if (reihe.size < 2) return null
        var hoch = reihe.first().second
        var hochZeit = reihe.first().first
        var tiefe = 0.0
        var von = hochZeit
        var tief = hochZeit
        var hochDesTiefs = hoch
        for ((t, v) in reihe) {
            if (v >= hoch) { hoch = v; hochZeit = t }
            val dd = if (hoch > 0) v / hoch - 1 else 0.0
            if (dd < tiefe) { tiefe = dd; von = hochZeit; tief = t; hochDesTiefs = hoch }
        }
        if (tiefe >= 0) return Rueckgang(0.0, von, von, von, 0)
        val bis = reihe.firstOrNull { it.first > tief && it.second >= hochDesTiefs }?.first
        return Rueckgang(tiefe, von, tief, bis, ((bis ?: reihe.last().first) - von) / TAG)
    }

    // Distance to the previous high per point (0 or negative, as a fraction).
    fun drawdownSeries(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        var hoch = 0.0
        return reihe.map { (t, v) ->
            if (v > hoch) hoch = v
            t to if (hoch > 0) v / hoch - 1 else 0.0
        }
    }

    data class Kennzahlen(
        val endwert: Double,
        val eingezahlt: Double,
        val jahre: Double,
        // Change of the index over the whole period.
        val gesamt: Double,
        // Time-weighted return per year; null under one year.
        val zeitgewichtet: Double?,
        // Internal rate of return of all payments per year; null under one year or without a unique solution.
        val geldgewichtet: Double?,
        val schwankung: Double?,
        val rueckgang: Rueckgang?,
        val sharpe: Double?,
        val sortino: Double?,
    )

    // zins: risk-free rate per year as a fraction for Sharpe and Sortino (Risiko.kennzahlen).
    fun metricsFor(e: Ergebnis, zins: Double = 0.0): Kennzahlen {
        val index = e.index
        val jahre = (index.last().first - index.first().first) / (JAHR_TAGE * TAG)
        val gesamt = index.last().second / index.first().second - 1
        val lang = jahre >= 0.95
        val r = Risiko.dailyReturns(index)
        val schwankung = if (r.size >= 20 && jahre > 0) {
            val m = r.average()
            sqrt(r.sumOf { (it - m) * (it - m) } / (r.size - 1)) * sqrt(r.size / jahre)
        } else null
        val risiko = Risiko.metricsFor(index, zins)
        val geld = if (lang) PortfolioTools.moneyWeighted(e.zahlungen.map { PortfolioTools.Flow(it.t, it.betrag, "") }, e.endwert, e.verlauf.last().first) else null
        return Kennzahlen(
            endwert = e.endwert,
            eingezahlt = e.eingezahlt,
            jahre = jahre,
            gesamt = gesamt,
            zeitgewichtet = if (lang && gesamt > -1) (1 + gesamt).pow(1 / jahre) - 1 else null,
            geldgewichtet = geld,
            schwankung = schwankung,
            rueckgang = declineOf(index),
            sharpe = risiko?.sharpe,
            sortino = risiko?.sortino,
        )
    }

    // Return per holding period

    val HALTEDAUERN = listOf(1, 3, 5, 10, 15, 20)

    // A holding period needs at least this many start days (about one year of starting points).
    const val MIN_FENSTER = 250

    // Distribution of the return per year over all start days whose holding period fits into the series. The windows
    // overlap. verlust: share of the windows with negative return.
    data class Haltedauer(
        val jahre: Int, val fenster: Int, val min: Double, val q1: Double, val median: Double, val q3: Double, val max: Double, val verlust: Double,
    )

    fun holdingPeriodStats(reihe: List<Pair<Long, Double>>, jahre: Int, minFenster: Int = MIN_FENSTER): Haltedauer? {
        if (jahre <= 0 || reihe.size < 2) return null
        val dauer = (jahre * JAHR_TAGE * TAG).toLong()
        val renditen = ArrayList<Double>()
        var j = 0
        for (i in reihe.indices) {
            val (t0, v0) = reihe[i]
            val ziel = t0 + dauer
            if (ziel > reihe.last().first) break
            while (reihe[j].first < ziel) j++
            val (t1, v1) = reihe[j]
            if (v0 > 0 && v1 > 0 && t1 > t0) renditen += (v1 / v0).pow(JAHR_TAGE * TAG / (t1 - t0)) - 1
        }
        if (renditen.size < minFenster) return null
        val s = renditen.sorted()
        return Haltedauer(
            jahre, s.size, s.first(), Risiko.quantileOfSorted(s, 0.25), Risiko.quantileOfSorted(s, 0.5), Risiko.quantileOfSorted(s, 0.75), s.last(),
            s.count { it < 0 }.toDouble() / s.size,
        )
    }

    // All holding periods for which the series yields enough windows.
    fun holdingPeriods(reihe: List<Pair<Long, Double>>, minFenster: Int = MIN_FENSTER): List<Haltedauer> =
        HALTEDAUERN.mapNotNull { holdingPeriodStats(reihe, it, minFenster) }

    // The same mix with several rebalancing rules side by side: never, yearly, quarterly and the band.
    fun compareRules(e: Eingabe, band: Double): List<Pair<Regel, Ergebnis>> =
        listOf(Regel(Takt.NIE), Regel(Takt.JAEHRLICH), Regel(Takt.QUARTAL), Regel(Takt.JAEHRLICH, band))
            .mapNotNull { r -> calculateIt(e.copy(regel = r))?.let { r to it } }
}
