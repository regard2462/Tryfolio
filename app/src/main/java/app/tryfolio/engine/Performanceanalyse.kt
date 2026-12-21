package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

// Return of the whole portfolio as in Portfolio Performance: securities and cash together, after fees and taxes.
// External cash flows are only deposits and withdrawals. Inflows count at the start of a period, outflows at the end:
// return = (value at end + outflows) / (value at start + inflows) - 1.
object Performanceanalyse {

    // Capital statement in euros. Price gains realized and unrealized together.
    data class Bilanz(
        val anfang: Double,
        val einlagen: Double,
        val entnahmen: Double,
        val kursgewinne: Double,
        // Of which realized according to the sales in the period, before taxes.
        val realisiert: Double,
        val dividenden: Double,
        val zinsen: Double,
        val gebuehren: Double,
        val steuern: Double,
        val ende: Double,
    ) {
        // Increase in value without deposits and withdrawals.
        val absolut: Double get() = ende - anfang - einlagen + entnahmen
    }

    data class Ergebnis(
        val von: Long,
        val bis: Long,
        // Time-weighted return (TTWROR) as a fraction, 0.12 = 12 %.
        val ttwror: Double,
        // Per year, null for less than one year.
        val ttwrorJahr: Double?,
        // Internal rate of return per year as a fraction, null without a unique solution.
        val izf: Double?,
        // Whether izf applies per year; under one year it is the rate for the period (not annualized, as GIPS requires).
        val izfProJahr: Boolean = true,
        // Largest drawdown of the time-weighted curve as a positive fraction.
        val maxRueckgang: Double,
        // Longest time in days from a high to the day it was reached again (or until today).
        val rueckgangTage: Long,
        // Highest level of the curve (percent like kurve) and when.
        val hoch: Pair<Long, Double>,
        // Return of the last period, usually of the last trading day; null without a period.
        val letzterTag: Double?,
        // Volatility per year as a fraction, null with too few points.
        val volatilitaet: Double?,
        // Only the downside volatility (semi-volatility) per year. Portfolio Performance shows it for the whole period.
        val semivolatilitaet: Double?,
        // Only the securities at market value, without costs and dividends like the portfolio curve.
        val nurWertpapiere: Double?,
        val bilanz: Bilanz,
        val monate: Map<YearMonth, Double>,
        val jahre: Map<Int, Double>,
        // Time-weighted curve in percent, starts at 0.
        val kurve: List<Pair<Long, Double>>,
        // Start of the sound chain if it is not at the start of the period (denominator too small before); otherwise null.
        val kettenStart: Long? = null,
        // The chain had a too small denominator or an implausible jump with capital flow: the time-weighted return
        // is not meaningful, high-water mark, semi-volatility, return per risk and Sortino are omitted (chain check).
        val unsicher: Boolean = false,
    ) {
        // The page shows high-water mark, semi-volatility, return per risk and Sortino only with a sound chain.
        val risikoZahlenSichtbar: Boolean get() = !unsicher
    }

    private const val TAG = 86_400_000L
    // Year length as in all return calculations of the portfolio: 365.25 days.
    private const val JAHR = PortfolioTools.JAHR_MS.toDouble()

    // External cash flow: deposits and withdrawals, bets, CFD results, positions taken over without money at cost basis.
    fun externalFlow(t: Transaction): Double = when (t.type) {
        TxType.DEPOSIT, TxType.WITHDRAWAL, TxType.BET, TxType.CFD -> t.amount
        TxType.BUY -> if (t.qty > 0 && t.tag != "EXCHANGE_IN" && (t.tag == "TRANSFER_IN" || t.amount == 0.0)) t.qty * t.price else 0.0
        else -> 0.0
    }

    // Position taken over without money (import, opening): shares come into the portfolio without money flowing.
    fun isTransferredHolding(t: Transaction): Boolean =
        t.type == TxType.BUY && t.qty > 0 && t.tag != "EXCHANGE_IN" && (t.tag == "TRANSFER_IN" || t.amount == 0.0)

    // Cash flow for the time-weighted chain: like externalFlow, but a takeover counts at market value on the takeover day
    // (shares times market price) instead of at cost basis. Otherwise the difference between cost basis and market would appear as return of the
    // period in the chain. Capital statement and IRR stay with cost basis (externalFlow).
    fun chainFlow(t: Transaction, marktkurs: ((Transaction) -> Double?)?): Double {
        if (marktkurs != null && isTransferredHolding(t)) marktkurs(t)?.takeIf { it.isFinite() && it > 0 }?.let { return t.qty * it }
        return externalFlow(t)
    }

    // Securities flow for the chain of securities, with the same market value for takeovers.
    private fun securityFlow(t: Transaction, marktkurs: ((Transaction) -> Double?)?): Double {
        if (marktkurs != null && isTransferredHolding(t)) marktkurs(t)?.takeIf { it.isFinite() && it > 0 }?.let { return t.qty * it }
        return Depotzerlegung.flowOf(t)
    }

    // Smallest denominator of a period: 1 euro or 0.5 percent of the largest denominator so far. Below that every
    // price movement produces returns of several hundred percent that stay in the chain forever.
    const val MIN_NENNER_EURO = 1.0
    const val MIN_NENNER_ANTEIL = 0.005
    // Below this share of the largest denominator so far the chain counts as uncertain (self-check).
    const val WARN_NENNER_ANTEIL = 0.01
    // Jump of a period with capital flow from which the chain counts as uncertain (3.0 = 300 percent).
    const val WARN_SPRUNG = 3.0

    // Chaining of the periods with minimum denominator and self-check.
    private class Kette {
        var maxNenner = 0.0
        var gestartet = false
        var start = -1
        var unsicher = false

        // Return of period i = gewinn / nenner; 0 if the denominator is too small. fluss: inflows or outflows occurred in the period.
        fun yieldOf(i: Int, nenner: Double, gewinn: Double, fluss: Boolean): Double {
            val schwelle = maxOf(MIN_NENNER_EURO, MIN_NENNER_ANTEIL * maxNenner)
            if (!(nenner >= schwelle)) {
                // Before the start of the chain only the sound beginning is missing, after that the chain is distorted
                if (gestartet && nenner > 1e-6) unsicher = true
                return 0.0
            }
            if (!gestartet) { gestartet = true; start = i }
            else if (nenner < WARN_NENNER_ANTEIL * maxNenner) unsicher = true
            maxNenner = maxOf(maxNenner, nenner)
            val r = (gewinn / nenner).takeIf { it.isFinite() } ?: return 0.0
            if (r <= -1.0) { unsicher = true; return 0.0 }
            if (fluss && r > WARN_SPRUNG) unsicher = true
            return r
        }
    }

    // Free window from from-day and to-day (days since 1970, as in the period dialog); the holding on the from-day is the start value.
    fun computeDays(
        wertpapiere: List<Pair<Long, Double>>,
        buchungen: List<Transaction>,
        cashJetzt: Double,
        vonTag: Long,
        bisTag: Long,
        jetzt: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        marktkurs: ((Transaction) -> Double?)? = null,
    ): Ergebnis? {
        val (von, bis) = Zeitraum.boundsOf(vonTag, bisTag, jetzt)
        return calculate(wertpapiere, buchungen, cashJetzt, von, bis, zone, marktkurs)
    }

    // wertpapiere: value of the securities per point in time, ascending, in euros, the last point preferably now.
    // cashJetzt is the cash today, older states follow from the bookings after them.
    // null with fewer than two points in the period.
    fun calculate(
        wertpapiere: List<Pair<Long, Double>>,
        buchungen: List<Transaction>,
        cashJetzt: Double,
        von: Long,
        bis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        // Market price of a takeover (booking) on the takeover day in euros per share; null = not known, then cost basis.
        marktkurs: ((Transaction) -> Double?)? = null,
    ): Ergebnis? {
        val reihe = wertpapiere.filter { it.second.isFinite() }.sortedBy { it.first }
        if (reihe.isEmpty()) return null
        // Bookings on the day of the first price point and before it count too (0.77): opening and taken-over positions
        // are then deposits at cost basis and do not stand as starting value at the first price.
        val erster = reihe.first().first
        val davor = buchungen.asSequence().map { it.ts }.filter { it <= erster && it > erster - TAG }.minOrNull()
        val start = maxOf(von, if (davor != null) davor - 1 else erster)
        val raster = buildList {
            add(start)
            reihe.forEach { (t, _) -> if (t > start && t <= bis) add(t) }
            if (last() < bis) add(bis)
        }.distinct()
        if (raster.size < 2) return null

        val txs = buchungen.sortedBy { it.ts }
        val zeiten = LongArray(txs.size) { txs[it].ts }
        val summe = DoubleArray(txs.size + 1).also { s -> txs.forEachIndexed { i, t -> s[i + 1] = s[i] + t.amount } }
        // Cash at time t: today minus all amounts after it.
        fun cashAt(t: Long): Double = cashJetzt - (summe[txs.size] - summe[countThrough(zeiten, t)])
        fun wp(t: Long): Double {
            var lo = 0
            var hi = reihe.size - 1
            if (reihe[0].first > t) return 0.0
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (reihe[mid].first <= t) lo = mid else hi = mid - 1
            }
            return reihe[lo].second
        }

        val werte = raster.map { wp(it) + cashAt(it) }
        // Equity for the chain: securities plus positive cash. A negative cash balance (purchase before the deposit) is a
        // shortfall, not negative wealth; its change counts as a flow, the absolute gain stays the same.
        fun cashShortfall(t: Long): Double = maxOf(0.0, -cashAt(t))
        val werteKette = raster.map { wp(it) + maxOf(0.0, cashAt(it)) }
        val renditen = DoubleArray(raster.size - 1)
        val nurWp = DoubleArray(raster.size - 1)
        val kette = Kette()
        val ketteWp = Kette()
        var j = countThrough(zeiten, start)
        for (i in 1 until raster.size) {
            val t0 = raster[i - 1]
            val t1 = raster[i]
            val laenge = (t1 - t0).toDouble()
            // Flows of the period: time and amount (inflow positive) for the chain, likewise for the securities
            val fl = ArrayList<Pair<Long, Double>>()
            var wpZu = 0.0
            var wpAb = 0.0
            while (j < txs.size && txs[j].ts <= t1) {
                val t = txs[j]
                val f = chainFlow(t, marktkurs)
                if (f != 0.0) fl += t.ts to f
                val g = securityFlow(t, marktkurs)
                if (g > 0) wpZu += g else wpAb -= g
                j++
            }
            // Change of the shortfall: if it grows, that is an inflow at the start (purchase on cash credit); if it shrinks,
            // the deposit is first offset against it (it is then a repayment, not an inflow).
            val delta = cashShortfall(t1) - cashShortfall(t0)
            val eff = ArrayList<Pair<Long, Double>>(fl)
            if (delta > 0) eff += t0 to delta
            else if (delta < 0) {
                var offen = -delta
                for (k in eff.indices) {
                    if (offen <= 0 || eff[k].second <= 0) continue
                    val nimm = minOf(eff[k].second, offen)
                    eff[k] = eff[k].first to eff[k].second - nimm
                    offen -= nimm
                }
                if (offen > 1e-9) eff += t1 to -offen
            }
            eff.removeAll { abs(it.second) < 1e-12 }
            // Several flows in the period: modified Dietz (weight = remaining time of the period). Flows at the interval end t1
            // (such as midnight imports or start-day takeovers) keep weight 1.0 for inflows, so that the denominator does not
            // collapse to 0 or produce artificial TWR jumps.
            var summeFluss = 0.0
            var gewichtet = 0.0
            val dietz = eff.size >= 2 && laenge > 0 && eff.any { it.first < t1 }
            for ((ts, f) in eff) {
                summeFluss += f
                gewichtet += when {
                    dietz && ts < t1 -> f * ((t1 - ts) / laenge).coerceIn(0.0, 1.0)
                    f > 0 -> f
                    else -> 0.0
                }
            }
            val nenner = werteKette[i - 1] + gewichtet
            renditen[i - 1] = kette.yieldOf(i - 1, nenner, werteKette[i] - werteKette[i - 1] - summeFluss, eff.isNotEmpty())
            val wpNenner = wp(t0) + wpZu
            nurWp[i - 1] = ketteWp.yieldOf(i - 1, wpNenner, wp(t1) + wpAb - wpNenner, wpZu != 0.0 || wpAb != 0.0)
        }

        val kurve = ArrayList<Pair<Long, Double>>(raster.size)
        var index = 1.0
        var hoch = 1.0
        var hochZeit = raster[0]
        var rueckgang = 0.0
        var dauer = 0L
        kurve += raster[0] to 0.0
        renditen.forEachIndexed { i, r ->
            index *= 1 + r
            val t = raster[i + 1]
            // A new high ends the time below the old one
            if (index >= hoch) { dauer = maxOf(dauer, t - hochZeit); hoch = index; hochZeit = t }
            if (hoch > 0) rueckgang = maxOf(rueckgang, 1 - index / hoch)
            kurve += t to (index - 1) * 100
        }
        dauer = maxOf(dauer, raster.last() - hochZeit)
        val hochPunkt = kurve.maxByOrNull { it.second } ?: kurve.first()
        val ttwror = index - 1
        val jahre = (raster.last() - raster.first()) / JAHR
        val ttwrorJahr = if (jahre >= 1.0 - 1e-3 && index > 0) index.pow(1 / jahre) - 1 else null
        // For the volatility from four weeks one value per calendar day (UTC): partial periods of the same day are
        // chained. Securities on several exchanges otherwise give several periods per day, and the volatility would be too small.
        val schwankRenditen: List<Double> = if (raster.last() - raster.first() < 28 * TAG) renditen.toList() else buildList {
            var tagNr = Long.MIN_VALUE
            var f = 1.0
            for (i in renditen.indices) {
                val d = Math.floorDiv(raster[i + 1], TAG)
                if (d != tagNr && tagNr != Long.MIN_VALUE) { add(f - 1); f = 1.0 }
                tagNr = d
                f *= 1 + renditen[i]
            }
            if (tagNr != Long.MIN_VALUE) add(f - 1)
        }
        val volatilitaet = if (schwankRenditen.size >= 10 && jahre > 0) {
            val l = schwankRenditen.filter { it > -1 }.map { ln(1 + it) }
            val m = l.average()
            val varianz = l.sumOf { (it - m) * (it - m) } / (l.size - 1).coerceAtLeast(1)
            sqrt(varianz * (schwankRenditen.size / jahre))
        } else null
        // Deviations below the mean, divided by all periods
        val semivolatilitaet = if (schwankRenditen.size >= 10 && jahre > 0) {
            val l = schwankRenditen.filter { it > -1 }.map { ln(1 + it) }
            val m = l.average()
            sqrt(l.sumOf { if (it < m) (it - m) * (it - m) else 0.0 } / (l.size - 1).coerceAtLeast(1) * (schwankRenditen.size / jahre))
        } else null
        val nurWertpapiere = nurWp.fold(1.0) { a, r -> a * (1 + r) } - 1

        // Start value as a deposit at the beginning, then the external flows, the end value as the rest.
        val fluesse = buildList {
            if (werte.first() != 0.0) add(PortfolioTools.Flow(raster.first(), werte.first(), ""))
            txs.filter { it.ts > raster.first() && it.ts <= raster.last() }.forEach { t ->
                externalFlow(t).takeIf { it != 0.0 }?.let { add(PortfolioTools.Flow(t.ts, it, "")) }
            }
        }
        val izfProJahr = jahre >= 1.0 - 1e-3
        val izf = if (fluesse.none { it.amount > 0 }) null
        else if (izfProJahr) PortfolioTools.moneyWeighted(fluesse, werte.last(), raster.last())
        else PortfolioTools.moneyWeighted(fluesse, werte.last(), raster.last(), (raster.last() - raster.first()).toDouble())

        // Months and years by the month in which a period ends.
        val monate = LinkedHashMap<YearMonth, Double>()
        val jahresIndex = LinkedHashMap<Int, Double>()
        renditen.forEachIndexed { i, r ->
            val ym = YearMonth.from(Instant.ofEpochMilli(raster[i + 1]).atZone(zone))
            monate[ym] = ((1 + (monate[ym] ?: 0.0)) * (1 + r)) - 1
            jahresIndex[ym.year] = ((1 + (jahresIndex[ym.year] ?: 0.0)) * (1 + r)) - 1
        }

        return Ergebnis(
            von = raster.first(), bis = raster.last(), ttwror = ttwror, ttwrorJahr = ttwrorJahr, izf = izf, izfProJahr = izfProJahr,
            maxRueckgang = rueckgang, rueckgangTage = dauer / TAG, hoch = hochPunkt, letzterTag = renditen.lastOrNull(),
            volatilitaet = volatilitaet, semivolatilitaet = semivolatilitaet, nurWertpapiere = nurWertpapiere,
            bilanz = balanceOf(txs, raster.first(), raster.last(), werte.first(), werte.last()),
            monate = monate, jahre = jahresIndex, kurve = kurve,
            kettenStart = if (kette.gestartet && kette.start > 0) raster[kette.start] else null,
            unsicher = kette.unsicher,
        )
    }

    // Largest drawdown of the total assets in percent (negative, 0 without a drawdown), time-weighted: deposits and
    // withdrawals (fluesse: time, amount, deposit positive) do not shift the curve, an early loss stays
    // related to the capital of that time. verlauf: total assets per point in time, ascending.
    fun maxDrawdownPercent(verlauf: List<Pair<Long, Double>>, fluesse: List<Pair<Long, Double>>): Double {
        val kurve = PortfolioTools.timeWeighted(verlauf.sortedBy { it.first }, fluesse)
        var hoch = Double.NEGATIVE_INFINITY
        var schlimmster = 0.0
        for ((_, pct) in kurve) {
            val index = 1.0 + pct / 100.0
            if (index > hoch) hoch = index
            if (hoch > 0) schlimmster = minOf(schlimmster, index / hoch - 1.0)
        }
        return schlimmster * 100.0
    }

    // Time below the high-water mark and mean drawdown, both weighted by time.
    // anteilUnterHoch: share of the time (0 to 1) in which the curve was below its previous high.
    // mittlerer: mean distance to the previous high over the whole period as a positive fraction.
    data class Rueckgaenge(val anteilUnterHoch: Double, val mittlerer: Double)

    // index: time and level of the curve (about 1.0 at the start), ascending. Each period counts with its duration and the
    // level at its end. null with fewer than two points or without duration.
    fun drawdowns(index: List<Pair<Long, Double>>): Rueckgaenge? {
        val punkte = index.filter { it.second.isFinite() && it.second > 0 }
        if (punkte.size < 2) return null
        val gesamt = (punkte.last().first - punkte.first().first).toDouble()
        if (gesamt <= 0) return null
        var hoch = punkte.first().second
        var unter = 0.0
        var summe = 0.0
        for (i in 1 until punkte.size) {
            val dauer = (punkte[i].first - punkte[i - 1].first).toDouble()
            val stand = punkte[i].second
            if (stand >= hoch) { hoch = stand; continue }
            val abstand = 1 - stand / hoch
            // Rounding remainders do not count as drawdown
            if (abstand < 1e-9) continue
            unter += dauer
            summe += abstand * dauer
        }
        return Rueckgaenge(unter / gesamt, summe / gesamt)
    }

    // Number of bookings up to and including t, i.e. index of the first one after.
    private fun countThrough(zeiten: LongArray, t: Long): Int {
        var lo = 0
        var hi = zeiten.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (zeiten[mid] <= t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    // Bookings after von up to and including bis. The price gains result as the remainder.
    // [0.90] factorOf(ts): rate on day ts divided by today's rate (VerkaufTagKurs.factorOn), 1 in the euro display. In a foreign currency
    // each booking counts at the rate of its day, the start value at the rate of the start day, the end value at that of the end day; the
    // price gains as remainder then also contain the currency effect on the assets. The statement stays consistent in itself.
    fun balanceOf(
        txs: List<Transaction>, von: Long, bis: Long, anfang: Double, ende: Double,
        faktor: (Long) -> Double = VerkaufTagKurs::factorOn,
    ): Bilanz {
        var einlagen = 0.0
        var entnahmen = 0.0
        var realisiert = 0.0
        var dividenden = 0.0
        var zinsen = 0.0
        var gebuehren = 0.0
        var steuern = 0.0
        for (t in txs) {
            if (t.ts <= von || t.ts > bis) continue
            val k = faktor(t.ts)
            val f = externalFlow(t) * k
            if (f > 0) einlagen += f else entnahmen -= f
            when (t.type) {
                TxType.DIVIDEND -> { dividenden += (t.amount + t.tax) * k; steuern += t.tax * k }
                TxType.INTEREST -> { zinsen += (t.amount + t.tax) * k; steuern += t.tax * k }
                TxType.SELL, TxType.KNOCKOUT, TxType.EXPIRY -> { realisiert += VerkaufTagKurs.realizedVolatility(t); steuern += t.tax * k }
                // Buyback of a sold option: result and tax as with a sale
                TxType.BUY -> { realisiert += VerkaufTagKurs.realizedVolatility(t); steuern += t.tax * k }
                TxType.TAX -> steuern -= t.amount * k
                TxType.FEE -> gebuehren -= t.amount * k
                else -> Unit
            }
        }
        val anfangAnz = anfang * faktor(von)
        val endeAnz = ende * faktor(bis)
        val kursgewinne = endeAnz - anfangAnz - einlagen + entnahmen - dividenden - zinsen + gebuehren + steuern
        return Bilanz(anfangAnz, einlagen, entnahmen, kursgewinne, realisiert, dividenden, zinsen, gebuehren, steuern, endeAnz)
    }
}
