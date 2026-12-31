package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Candle
import app.tryfolio.data.TxType
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Calculation engine of the tools in Analytics: comparison of the portfolio with a market, wealth building and
// withdrawal plan (Monte Carlo simulation), crash test with historical crises, dividend calendar,
// diversification and rebalancing. All amounts in euros; returns as a fraction (0.05 = 5 %), unless the name
// ends in "Pct" (then percent values: 5.0 = 5 %).
object PortfolioTools {

    private const val DAY = 86_400_000L
    // Year length of all return calculations of the portfolio (unified in 0.78): 365.25 days.
    const val YEAR_DAYS = 365.25
    const val JAHR_MS = 31_557_600_000L

    // Last closing price on or before ts; null if the series only starts afterwards.
    fun closeAt(series: List<Candle>, ts: Long): Double? {
        var lo = 0; var hi = series.size - 1; var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (series[mid].t <= ts) { best = mid; lo = mid + 1 } else hi = mid - 1
        }
        return if (best >= 0) series[best].close else null
    }

    // Market comparison

    // Money movement between account and securities: positive = buy, negative = sale or redemption.
    data class Flow(val t: Long, val amount: Double, val key: String)

    // All money movements of the portfolio from the bookings, at market values without fees and taxes.
    // Taken-over positions count with their cost basis value on the purchase date, knock-out redemptions
    // and maturities like sales.
    fun flows(account: Account): List<Flow> = account.transactions.mapNotNull { tx ->
        when (tx.type) {
            TxType.BUY -> Flow(tx.ts, tx.qty * tx.price, tx.posKey)
            TxType.SELL -> Flow(tx.ts, -tx.qty * tx.price, tx.posKey)
            // Redemption before tax: the amount on the account plus the withheld tax
            TxType.KNOCKOUT, TxType.EXPIRY -> when {
                // Settlement of a sold option at expiry: money into the position as with a buyback
                tx.verkaufteOption -> Flow(tx.ts, tx.qty * tx.price, tx.posKey)
                tx.amount + tx.tax > 0 -> Flow(tx.ts, -(tx.amount + tx.tax), tx.posKey)
                else -> null
            }
            else -> null
        }
    }.filter { it.amount.isFinite() && abs(it.amount) >= 0.005 }.sortedBy { it.t }

    // Sum of the dividends before taxes since since.
    fun dividendsGross(account: Account, since: Long = 0L): Double =
        account.transactions.filter { it.type == TxType.DIVIDEND && it.ts >= since }.sumOf { it.amount + it.tax }

    // Result if the same money movements had flowed into a comparison investment.
    data class Replay(
        // Value of the comparison holding today.
        val value: Double,
        // Sum of what was taken out there on sales.
        val proceeds: Double,
        val invested: Double,
        // The actual movements of the comparison investment (buy positive, sale negative with the amount obtained).
        val flows: List<Flow> = emptyList(),
    ) {
        val total: Double get() = value + proceeds
    }

    // Replays flows in a comparison investment with the daily closing prices daily (EUR, ascending):
    // each buy buys there for the same amount, each sale sells for the same amount,
    // at most the whole holding. Valued with priceNow. null if the price series starts more
    // than one week after the first booking.
    fun replay(flows: List<Flow>, daily: List<Candle>, priceNow: Double): Replay? {
        if (flows.isEmpty() || daily.isEmpty() || !(priceNow > 0.0) || !priceNow.isFinite()) return null
        if (flows.first().t < daily.first().t - 7 * DAY) return null
        var units = 0.0
        var proceeds = 0.0
        var invested = 0.0
        val bewegt = ArrayList<Flow>(flows.size)
        for (f in flows) {
            val p = closeAt(daily, f.t) ?: daily.first().close
            if (!(p > 0.0)) return null
            if (f.amount > 0) {
                units += f.amount / p
                invested += f.amount
                bewegt += f
            } else {
                val sold = min(-f.amount, units * p)
                units = max(0.0, units - sold / p)
                proceeds += sold
                if (sold > 0) bewegt += Flow(f.t, -sold, f.key)
            }
        }
        return Replay(units * priceNow, proceeds, invested, bewegt)
    }

    // The same money movements on an overnight money account with fixed rate ratePct (compounded daily).
    // Sales withdraw at most the available balance.
    fun replayCash(flows: List<Flow>, ratePct: Double, now: Long): Replay? {
        if (flows.isEmpty()) return null
        val daily = ln(1.0 + ratePct / 100.0) / YEAR_DAYS
        var balance = 0.0
        var proceeds = 0.0
        var invested = 0.0
        var t = flows.first().t
        val bewegt = ArrayList<Flow>(flows.size)
        for (f in flows) {
            balance *= exp(daily * (f.t - t) / DAY.toDouble())
            t = f.t
            if (f.amount > 0) { balance += f.amount; invested += f.amount; bewegt += f }
            else {
                val sold = min(-f.amount, balance); balance -= sold; proceeds += sold
                if (sold > 0) bewegt += Flow(f.t, -sold, f.key)
            }
        }
        balance *= exp(daily * (now - t).coerceAtLeast(0L) / DAY.toDouble())
        return Replay(balance, proceeds, invested, bewegt)
    }

    // Money-weighted return per year as a fraction: the rate at which the movements flows (positive =
    // paid in, negative = withdrawn) grow exactly to terminal by at. Bisection between
    // -99 % and +1000 %; null without a unique solution. With periode (milliseconds) the rate applies to this
    // period instead of one year, so a period under one year stays not annualized.
    fun moneyWeighted(flows: List<Flow>, terminal: Double, at: Long, periode: Double = YEAR_DAYS * DAY): Double? {
        if (flows.isEmpty() || !terminal.isFinite() || !(periode > 0)) return null
        fun gap(r: Double) = flows.sumOf { f -> f.amount * (1.0 + r).pow((at - f.t) / periode) } - terminal
        var lo = -0.99
        var hi = 10.0
        val gLo = gap(lo)
        val gHi = gap(hi)
        if (!gLo.isFinite() || !gHi.isFinite() || gLo * gHi > 0) return null
        repeat(200) {
            val mid = (lo + hi) / 2
            if (gap(mid) * gLo > 0) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    private const val MIN_NENNER_ANTEIL = Performanceanalyse.MIN_NENNER_ANTEIL

    // Time-weighted performance per point in percent: buys and sales do not change it,
    // only the price movement counts. values is the portfolio value per point in time (with jumps on buys),
    // flows are the money movements (time, amount; buy positive). The first point is 0 %. As in Portfolio
    // Performance inflows count at the start and outflows at the end of a period.
    fun timeWeighted(values: List<Pair<Long, Double>>, flows: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        val sorted = flows.sortedBy { it.first }
        val out = ArrayList<Pair<Long, Double>>(values.size)
        var index = 1.0
        var prev: Double? = null
        var maxBase = 0.0
        var fi = 0
        for ((t, v) in values) {
            var zu = 0.0
            var ab = 0.0
            while (fi < sorted.size && sorted[fi].first <= t) {
                if (prev != null) { val a = sorted[fi].second; if (a > 0) zu += a else ab -= a }
                fi++
            }
            val base = (prev ?: 0.0) + zu
            // A denominator below 0.5 percent of the largest so far gives returns of several hundred percent: the period does not count
            if (prev != null && base > 1e-9 && base >= MIN_NENNER_ANTEIL * maxBase && v.isFinite() && v >= 0.0) { index *= (v + ab) / base; maxBase = maxOf(maxBase, base) }
            out += t to (index - 1.0) * 100.0
            if (v.isFinite()) prev = v
        }
        return out
    }

    // Comparison curve in percent since the first time of times; null if there is no price there.
    fun indexed(times: List<Long>, series: List<Candle>): List<Pair<Long, Double>>? {
        if (times.isEmpty()) return null
        val base = closeAt(series, times.first()) ?: return null
        if (!(base > 0.0)) return null
        return times.map { t -> t to ((closeAt(series, t) ?: base) / base - 1.0) * 100.0 }
    }

    // Randomness

    // Fast, repeatable randomness (xorshift64*) with normal distribution (polar method).
    class Rng(seed: Long) {
        private var s = if (seed == 0L) -0x61c8864680b583ebL else seed
        private var spare = Double.NaN

        fun nextLong(): Long {
            var x = s
            x = x xor (x ushr 12)
            x = x xor (x shl 25)
            x = x xor (x ushr 27)
            s = x
            return x * 2685821657736338717L
        }

        fun nextDouble(): Double = (nextLong() ushr 11) * (1.0 / (1L shl 53))

        fun gaussian(): Double {
            if (!spare.isNaN()) { val v = spare; spare = Double.NaN; return v }
            var u: Double
            var v: Double
            var q: Double
            do {
                u = nextDouble() * 2.0 - 1.0
                v = nextDouble() * 2.0 - 1.0
                q = u * u + v * v
            } while (q >= 1.0 || q == 0.0)
            val m = sqrt(-2.0 * ln(q) / q)
            spare = v * m
            return u * m
        }
    }

    private fun percentile(sorted: DoubleArray, q: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val pos = q * (sorted.size - 1)
        val i = floor(pos).toInt().coerceIn(0, sorted.size - 1)
        val j = min(i + 1, sorted.size - 1)
        return sorted[i] + (sorted[j] - sorted[i]) * (pos - i)
    }

    private fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    // Wealth building

    // Result of the simulation per year 0 to years: percentiles of the portfolio value and the sum of the
    // deposits. With inflation all values are in today's purchasing power.
    class Projection(
        val years: Int,
        val p10: DoubleArray,
        val p25: DoubleArray,
        val p50: DoubleArray,
        val p75: DoubleArray,
        val p90: DoubleArray,
        val invested: DoubleArray,
        // Share of the paths that reach at least the target at the end (0 to 1); 0 without a target.
        val targetProbability: Double,
        // After how many years half of the paths have reached the target; null = not within the period.
        val targetYears: Double?,
    )

    // Monte Carlo simulation in monthly steps with lognormal returns. returnPct is the return
    // per year in the median path (so a one-off investment grows in the median exactly at this rate),
    // volPct the volatility per year. The rate monthly flows in at month end and rises
    // every year by raisePct. check is called regularly (abort of a running calculation).
    fun project(
        start: Double,
        monthly: Double,
        years: Int,
        returnPct: Double,
        volPct: Double,
        raisePct: Double = 0.0,
        inflationPct: Double = 0.0,
        target: Double = 0.0,
        paths: Int = 1000,
        seed: Long = 42L,
        check: () -> Unit = {},
    ): Projection {
        val y = years.coerceIn(1, 60)
        val months = y * 12
        val mu = ln(1.0 + returnPct / 100.0) / 12.0
        val sd = max(0.0, volPct) / 100.0 / sqrt(12.0)
        val inflation = ln(1.0 + inflationPct / 100.0) / 12.0
        val atYear = Array(y + 1) { DoubleArray(paths) }
        val reached = ArrayList<Double>(paths)
        val rng = Rng(seed)
        for (p in 0 until paths) {
            if (p % 50 == 0) check()
            var v = max(0.0, start)
            var rate = max(0.0, monthly)
            atYear[0][p] = v
            var hit = if (target > 0 && v >= target) 0.0 else Double.NaN
            for (m in 1..months) {
                v = v * exp(mu + sd * rng.gaussian()) + rate
                val real = v * exp(-inflation * m)
                if (hit.isNaN() && target > 0 && real >= target) hit = m / 12.0
                if (m % 12 == 0) {
                    atYear[m / 12][p] = real
                    rate *= 1.0 + raisePct / 100.0
                }
            }
            if (!hit.isNaN()) reached += hit
        }
        val invested = DoubleArray(y + 1)
        run {
            var sum = max(0.0, start)
            var rate = max(0.0, monthly)
            invested[0] = sum
            for (m in 1..months) {
                sum += rate * exp(-inflation * m)
                if (m % 12 == 0) { invested[m / 12] = sum; rate *= 1.0 + raisePct / 100.0 }
            }
        }
        val p10 = DoubleArray(y + 1); val p25 = DoubleArray(y + 1); val p50 = DoubleArray(y + 1)
        val p75 = DoubleArray(y + 1); val p90 = DoubleArray(y + 1)
        for (k in 0..y) {
            val s = atYear[k].sortedArray()
            p10[k] = percentile(s, 0.10); p25[k] = percentile(s, 0.25); p50[k] = percentile(s, 0.50)
            p75[k] = percentile(s, 0.75); p90[k] = percentile(s, 0.90)
        }
        val probability = if (target > 0) atYear[y].count { it >= target }.toDouble() / paths else 0.0
        // Time at which half of all paths have reached the target (median over all, never reached = infinite)
        val need = (paths + 1) / 2
        val half = if (target > 0 && reached.size >= need) reached.sorted()[need - 1] else null
        return Projection(y, p10, p25, p50, p75, p90, invested, probability, half)
    }

    // Own history (0.86): monthly returns from a history index (time in ms, value), per calendar month the last point.
    // The first month only provides the starting value, each further one a return as a fraction (0.02 = 2 %).
    fun monthlyReturns(index: List<Pair<Long, Double>>): DoubleArray {
        val enden = ArrayList<Double>()
        var schluessel = Int.MIN_VALUE
        for ((t, v) in index.sortedBy { it.first }) {
            if (!(v > 0.0) || !v.isFinite()) continue
            val (j, m, _) = PortfolioBacktest.dateOf(t.floorDiv(PortfolioBacktest.TAG))
            val k = j * 12 + m
            if (k == schluessel) enden[enden.size - 1] = v else { enden += v; schluessel = k }
        }
        return DoubleArray((enden.size - 1).coerceAtLeast(0)) { enden[it + 1] / enden[it] - 1.0 }
    }

    // Minimum length of history in monthly returns from which drawing from the own history is offered
    const val MIN_HISTORIE_MONATE = 24

    // Like project, but the monthly returns are drawn with replacement from the own history (bootstrap, each month
    // independently). This keeps skew and outliers of the real months. Same savings rate, inflation, target and
    // output as project; null if the history is shorter than MIN_HISTORIE_MONATE. Same results with the same seed.
    fun projectHistorical(
        start: Double,
        monthly: Double,
        years: Int,
        renditen: DoubleArray,
        raisePct: Double = 0.0,
        inflationPct: Double = 0.0,
        target: Double = 0.0,
        paths: Int = 1000,
        seed: Long = 42L,
        check: () -> Unit = {},
    ): Projection? {
        val ok = renditen.filter { it.isFinite() && it > -1.0 }.toDoubleArray()
        if (ok.size < MIN_HISTORIE_MONATE) return null
        val y = years.coerceIn(1, 60)
        val months = y * 12
        val inflation = ln(1.0 + inflationPct / 100.0) / 12.0
        val atYear = Array(y + 1) { DoubleArray(paths) }
        val reached = ArrayList<Double>(paths)
        val rng = Rng(seed)
        val n = ok.size.toLong()
        for (p in 0 until paths) {
            if (p % 50 == 0) check()
            var v = max(0.0, start)
            var rate = max(0.0, monthly)
            atYear[0][p] = v
            var hit = if (target > 0 && v >= target) 0.0 else Double.NaN
            for (m in 1..months) {
                v = v * (1.0 + ok[((rng.nextLong() ushr 1) % n).toInt()]) + rate
                val real = v * exp(-inflation * m)
                if (hit.isNaN() && target > 0 && real >= target) hit = m / 12.0
                if (m % 12 == 0) {
                    atYear[m / 12][p] = real
                    rate *= 1.0 + raisePct / 100.0
                }
            }
            if (!hit.isNaN()) reached += hit
        }
        val invested = DoubleArray(y + 1)
        run {
            var sum = max(0.0, start)
            var rate = max(0.0, monthly)
            invested[0] = sum
            for (m in 1..months) {
                sum += rate * exp(-inflation * m)
                if (m % 12 == 0) { invested[m / 12] = sum; rate *= 1.0 + raisePct / 100.0 }
            }
        }
        val p10 = DoubleArray(y + 1); val p25 = DoubleArray(y + 1); val p50 = DoubleArray(y + 1)
        val p75 = DoubleArray(y + 1); val p90 = DoubleArray(y + 1)
        for (k in 0..y) {
            val s = atYear[k].sortedArray()
            p10[k] = percentile(s, 0.10); p25[k] = percentile(s, 0.25); p50[k] = percentile(s, 0.50)
            p75[k] = percentile(s, 0.75); p90[k] = percentile(s, 0.90)
        }
        val probability = if (target > 0) atYear[y].count { it >= target }.toDouble() / paths else 0.0
        val need = (paths + 1) / 2
        val half = if (target > 0 && reached.size >= need) reached.sorted()[need - 1] else null
        return Projection(y, p10, p25, p50, p75, p90, invested, probability, half)
    }

    // Risk measures (0.72): value distribution from the same monthly steps as project, without deposits. VaR at
    // confidence level conf: loss that is not exceeded in conf of the paths. Expected shortfall:
    // mean loss of the worst (1 - conf) paths. Both as a fraction of the start value (0.12 = 12 % loss;
    // a negative number means profit even there).
    data class VarEs(val varAnteil: Double, val esAnteil: Double, val medianAnteil: Double, val paths: Int)

    fun varEs(
        start: Double, returnPct: Double, volPct: Double, horizonYears: Int,
        conf: Double = 0.95, paths: Int = 4000, seed: Long = 99L, check: () -> Unit = {},
    ): VarEs? {
        if (!(start > 0) || !start.isFinite()) return null
        val months = horizonYears.coerceIn(1, 60) * 12
        val mu = ln(1.0 + returnPct / 100.0) / 12.0
        val sd = max(0.0, volPct) / 100.0 / sqrt(12.0)
        val ends = DoubleArray(paths)
        val rng = Rng(seed)
        for (p in ends.indices) {
            if (p % 100 == 0) check()
            var v = start
            for (m in 0 until months) v *= exp(mu + sd * rng.gaussian())
            ends[p] = v
        }
        ends.sort()
        val q = (1.0 - conf).coerceIn(0.001, 0.5)
        val grenze = percentile(ends, q)
        val anzahl = (q * paths).toInt().coerceIn(1, paths)
        var summe = 0.0
        for (i in 0 until anzahl) summe += ends[i]
        return VarEs(1.0 - grenze / start, 1.0 - (summe / anzahl) / start, percentile(ends, 0.5) / start - 1.0, paths)
    }

    // Withdrawal plan

    class Withdrawal(
        val years: Int,
        // Remaining wealth per year (10, 50, 90 % point), with inflation in today's purchasing power.
        val p10: DoubleArray,
        val p50: DoubleArray,
        val p90: DoubleArray,
        // Share of the paths in which the money lasts to the end (0 to 1).
        val success: Double,
        // After how many years nothing is left in the median path; null = it lasts.
        val depletionYears: Double?,
        // Highest monthly rate that lasts to the end in 90 % of the paths.
        val safeMonthly: Double,
    )

    // Withdrawal plan: at the start of the month monthly is withdrawn (with indexed raised yearly by
    // inflation), the rest fluctuates as in project. The random numbers are drawn once and used for
    // all rates; so the success rate reliably rises when the rate falls.
    fun withdrawal(
        start: Double,
        monthly: Double,
        years: Int,
        returnPct: Double,
        volPct: Double,
        inflationPct: Double,
        indexed: Boolean,
        paths: Int = 800,
        seed: Long = 7L,
        check: () -> Unit = {},
    ): Withdrawal {
        val y = years.coerceIn(1, 60)
        val months = y * 12
        val mu = ln(1.0 + returnPct / 100.0) / 12.0
        val sd = max(0.0, volPct) / 100.0 / sqrt(12.0)
        val inflation = ln(1.0 + inflationPct / 100.0) / 12.0
        val growth = FloatArray(paths * months)
        val rng = Rng(seed)
        for (i in growth.indices) growth[i] = exp(mu + sd * rng.gaussian()).toFloat()
        check()
        val rates = DoubleArray(months) { m -> if (indexed) exp(inflation * 12.0 * (m / 12)) else 1.0 }

        // Share of the paths that last to the end with rate w.
        fun successFor(w: Double): Double {
            var ok = 0
            for (p in 0 until paths) {
                var v = start
                val base = p * months
                var alive = true
                for (m in 0 until months) {
                    v -= w * rates[m]
                    if (v <= 0.0) { alive = false; break }
                    v *= growth[base + m]
                }
                if (alive) ok++
            }
            return ok.toDouble() / paths
        }

        val atYear = Array(y + 1) { DoubleArray(paths) }
        val empty = ArrayList<Double>()
        var ok = 0
        for (p in 0 until paths) {
            if (p % 100 == 0) check()
            var v = start
            atYear[0][p] = v
            val base = p * months
            var gone = Double.NaN
            for (m in 0 until months) {
                if (gone.isNaN()) {
                    v -= monthly * rates[m]
                    if (v <= 0.0) { v = 0.0; gone = m / 12.0 } else v *= growth[base + m]
                }
                if ((m + 1) % 12 == 0) atYear[(m + 1) / 12][p] = v * exp(-inflation * (m + 1))
            }
            if (gone.isNaN()) ok++ else empty += gone
        }
        val p10 = DoubleArray(y + 1); val p50 = DoubleArray(y + 1); val p90 = DoubleArray(y + 1)
        for (k in 0..y) {
            val s = atYear[k].sortedArray()
            p10[k] = percentile(s, 0.10); p50[k] = percentile(s, 0.50); p90[k] = percentile(s, 0.90)
        }
        // Median of the time until the portfolio is empty over all paths (lasts = infinite)
        val need = (paths + 1) / 2
        val depletion = if (empty.size >= need) empty.sorted()[need - 1] else null
        // Highest rate with 90 % success: bisection between 0 and what would be gone in one month without any return
        var lo = 0.0
        var hi = max(1.0, start)
        var steps = 0
        while (start > 0 && hi - lo > 0.5 && steps++ < 40) {
            check()
            val mid = (lo + hi) / 2
            if (successFor(mid) >= 0.9) lo = mid else hi = mid
        }
        return Withdrawal(y, p10, p50, p90, ok.toDouble() / paths, depletion, if (start > 0) lo else 0.0)
    }

    // Crash test

    // Historical crisis: from the high from to the low to of the S&P 500 (closing prices).
    data class Crash(val key: String, val from: Long, val to: Long)

    // Reference time of a day: 23:00 UTC. The daily candles carry the time of the open (Xetra
    // 7 or 8 UTC, New York 13:30 or 14:30 UTC); so the close of exactly this day counts.
    private fun day(y: Int, m: Int, d: Int): Long = LocalDate.of(y, m, d).atTime(23, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    val CRASHES = listOf(
        Crash("DOTCOM", day(2000, 3, 24), day(2002, 10, 9)),
        Crash("FINANCIAL", day(2007, 10, 9), day(2009, 3, 9)),
        Crash("EURO", day(2011, 4, 29), day(2011, 10, 3)),
        Crash("COVID", day(2020, 2, 19), day(2020, 3, 23)),
        Crash("RATES", day(2022, 1, 3), day(2022, 10, 12)),
        Crash("TARIFFS", day(2025, 2, 19), day(2025, 4, 8)),
    )

    // [0.75] End of the early series of the crash test (ms). The daily series reaches back ten years on a rolling basis; the early
    // series therefore never ends before the end of 2016 and otherwise seven years before today. So the two overlap by three years,
    // longer than the longest crisis (dot-com, two and a half years), and every crisis lies entirely in one of the two.
    private const val FRUEH_BIS_2016 = 1_483_228_800_000L
    private const val UEBERLAPPUNG_JAHRE = 7L

    fun earlyEnd(jetzt: Long): Long = max(FRUEH_BIS_2016, jetzt - UEBERLAPPUNG_JAHRE * 365L * DAY - 2 * DAY)

    // [0.75] Early history up to the start of the daily series, then the daily series: for the recovery after a crisis,
    // which may last beyond the end of the early series. Both in the same currency.
    fun splicedCandles(frueh: List<Candle>, taeglich: List<Candle>): List<Candle> {
        val beginn = taeglich.firstOrNull()?.t ?: return frueh
        return frueh.filter { it.t < beginn } + taeglich
    }

    // Price change (fraction) over a window; null if the series does not cover the window.
    fun windowReturn(series: List<Candle>, from: Long, to: Long): Double? {
        if (series.size < 2 || series.first().t > from + 7 * DAY || series.last().t < to - 7 * DAY) return null
        val a = closeAt(series, from) ?: return null
        val b = closeAt(series, to) ?: return null
        return if (a > 0.0 && b.isFinite()) b / a - 1.0 else null
    }

    // How long it took after the low to until the level of the high from was reached again (days); null = not yet.
    fun recoveryDays(series: List<Candle>, from: Long, to: Long): Long? {
        val peak = closeAt(series, from) ?: return null
        val back = series.firstOrNull { it.t > to && it.close >= peak } ?: return null
        return (back.t - to) / DAY
    }

    // Last close per calendar week since since (key: week number since 1970).
    private fun weekly(series: List<Candle>, since: Long): Map<Long, Double> {
        val out = HashMap<Long, Double>()
        for (c in series) if (c.t >= since && c.close > 0) out[Math.floorDiv(Tagesrueckblick.candleDay(c.t) + 3, 7L)] = c.close
        return out
    }

    // Beta against market from weekly returns since since: how much the security moves along on average
    // when the market moves (1 = equally strong). Weeks even out the different
    // trading hours in Europe and the US. null with fewer than 26 common weeks.
    fun beta(asset: List<Candle>, market: List<Candle>, since: Long): Double? {
        val a = weekly(asset, since)
        val m = weekly(market, since)
        val weeks = a.keys.intersect(m.keys).sorted()
        val ra = ArrayList<Double>()
        val rm = ArrayList<Double>()
        for (i in 1 until weeks.size) {
            if (weeks[i] != weeks[i - 1] + 1) continue
            ra += ln(a[weeks[i]]!! / a[weeks[i - 1]]!!)
            rm += ln(m[weeks[i]]!! / m[weeks[i - 1]]!!)
        }
        if (ra.size < 26) return null
        val ma = ra.average()
        val mm = rm.average()
        var cov = 0.0
        var v = 0.0
        for (i in ra.indices) { cov += (ra[i] - ma) * (rm[i] - mm); v += (rm[i] - mm).pow(2) }
        return if (v > 0) cov / v else null
    }

    // Dividend calendar

    // Expected payment: ex-date in the coming year (date), payment date and amount for the whole holding (EUR, before taxes).
    // Dividend calendar and trading calendar assign the payment to the payment date.
    data class ExpectedDividend(val key: String, val name: String, val date: Long, val amount: Double, val zahltag: Long = date + ZAHLTAG_ABSTAND)

    // Holding for the calendar: key, name, shares and the ex-dates with amount per share (EUR). exAngekuendigt and
    // zahlungAngekuendigt: the next announced ex-date and payment date of the security (ms), 0 if not given.
    data class DividendSource(
        val key: String, val name: String, val qty: Double, val events: List<Pair<Long, Double>>,
        val exAngekuendigt: Long = 0L, val zahlungAngekuendigt: Long = 0L,
    )

    // Estimated gap from ex-date to payment date; the practice portfolio books this way too (Trading.payDividends).
    const val ZAHLTAG_ABSTAND = 3 * DAY

    // Payment date of the next expected payment of a security: the announced date if it is in the future and belongs to
    // this payment (announced ex-date in the future and at most 45 days from the expected one; without an
    // announced ex-date: payment date from 5 days before to 60 days after the expected ex-date). Otherwise the estimate.
    fun payDay(exErwartet: Long, exAngekuendigt: Long, zahlungAngekuendigt: Long, now: Long): Long {
        val schaetzung = exErwartet + ZAHLTAG_ABSTAND
        if (zahlungAngekuendigt <= now) return schaetzung
        val passt = if (exAngekuendigt > 0L) exAngekuendigt > now && abs(exAngekuendigt - exErwartet) <= 45 * DAY && zahlungAngekuendigt >= exAngekuendigt
        else zahlungAngekuendigt >= exErwartet - 5 * DAY && zahlungAngekuendigt <= exErwartet + 60 * DAY
        return if (passt) zahlungAngekuendigt else schaetzung
    }

    // Carries the distributions of the last twelve months forward by one year: the same dates, the same
    // amounts per share, times today's holding. Only dates in the next twelve months.
    // [0.75] With tolerance: a date that was a good year ago still counts as long as this year's payment
    // (one year later, plus/minus tolerance) has not come; it is then shown as due soon on the next day.
    // So the annual dividend is not missing if the ex-date is a few days later than in the previous year. If this year's
    // payment came earlier, only it counts, not the previous year's in addition.
    fun expectedDividends(sources: List<DividendSource>, now: Long): List<ExpectedDividend> =
        sources.flatMap { s ->
            val ev = s.events.filter { (t, a) -> t <= now && a > 0 && a.isFinite() }.sortedBy { it.first }
            val tol = dividendTolerance(ev.map { it.first }, now)
            ev.filter { (t, _) -> t > now - 365 * DAY - tol }
                .filter { (t, _) -> ev.none { (u, _) -> u > t && abs(u - (t + 365 * DAY)) <= tol } }
                .map { (t, a) -> ExpectedDividend(s.key, s.name, max(t + 365 * DAY, now + DAY), a * s.qty) }
                .filter { it.date > now && it.date <= now + 366 * DAY && it.amount >= 0.005 }.sortedBy { it.date }
                // Only the next payment of a security can have an announced payment date
                .mapIndexed { i, e -> if (i == 0) e.copy(zahltag = payDay(e.date, s.exAngekuendigt, s.zahlungAngekuendigt, now)) else e }
        }.sortedBy { it.date }

    // Tolerance for shifted ex-dates (ms): a quarter of the usual gap of the payments of the last two years
    // (median), at least 5, at most 45 days; with only one payment (annual) 45 days. Monthly payers thus get
    // about a week, quarterly payers a good three weeks, annual payers six weeks.
    fun dividendTolerance(termine: List<Long>, now: Long): Long {
        val t = termine.filter { it > now - 2 * 365 * DAY }.sorted()
        if (t.size < 2) return 45 * DAY
        val abstaende = t.zipWithNext { a, b -> b - a }.filter { it > DAY }.sorted()
        if (abstaende.isEmpty()) return 45 * DAY
        val median = abstaende[abstaende.size / 2]
        return (median / 4).coerceIn(5 * DAY, 45 * DAY)
    }

    // [0.75] Volatility per year (fraction) of a holding with today's weights from weekly returns since since,
    // for external portfolios without their own history. werte and reihen in the same order; null without enough common weeks.
    fun holdingsVolatility(werte: List<Double>, reihen: List<List<Candle>>, since: Long): Double? {
        if (werte.isEmpty() || werte.size != reihen.size) return null
        val summe = werte.sum()
        if (!(summe > 0)) return null
        val r = Risikobeitrag.returnsOf(reihen, since) ?: return null
        val cov = Risikobeitrag.covarianceMatrix(r)
        val v = Risikobeitrag.portfolioVariance(DoubleArray(werte.size) { werte[it] / summe }, cov)
        return if (v > 0 && v.isFinite()) sqrt(v) else null
    }

    // Diversification

    data class Concentration(
        // Largest share (0 to 1).
        val largest: Double,
        // Share of the three largest positions.
        val top3: Double,
        // How many equally large positions would have the same diversification (1 / sum of the squared shares).
        val effective: Double,
        // [0.72] Share of the ten largest positions.
        val top10: Double = 0.0,
        // [0.72] Herfindahl index: sum of the squared shares, times 10,000 (10,000 = everything in one position).
        val hhi: Double = 0.0,
    )

    fun concentration(values: List<Double>): Concentration? {
        val v = values.filter { it > 0 && it.isFinite() }
        val total = v.sum()
        if (v.isEmpty() || total <= 0) return null
        val w = v.map { it / total }.sortedDescending()
        val hhi = w.sumOf { it * it }
        return Concentration(w.first(), w.take(3).sum(), 1.0 / hhi, w.take(10).sum(), hhi * 10_000.0)
    }

    // Correlation of the weekly returns of two series since since (last price per calendar week). Weeks instead of days,
    // because exchanges close at different times: what happens in New York after the Xetra close would otherwise only be in
    // the next Xetra day. null with fewer than 26 common weeks.
    fun correlation(a: List<Candle>, b: List<Candle>, since: Long): Double? {
        fun weekOf(t: Long) = Math.floorDiv(Tagesrueckblick.candleDay(t) + 3, 7L)
        val ma = HashMap<Long, Double>()
        for (c in a.sortedBy { it.t }) if (c.t >= since && c.close > 0) ma[weekOf(c.t)] = c.close
        val mb = java.util.TreeMap<Long, Double>()
        for (c in b.sortedBy { it.t }) if (c.t >= since && c.close > 0) mb[weekOf(c.t)] = c.close
        val days = mb.entries.filter { ma.containsKey(it.key) }.map { it.key to it.value }
        if (days.size < 27) return null
        val x = ArrayList<Double>(days.size)
        val y = ArrayList<Double>(days.size)
        for (i in 1 until days.size) {
            val (d0, b0) = days[i - 1]
            val (d1, b1) = days[i]
            x += ln(ma[d1]!! / ma[d0]!!)
            y += ln(b1 / b0)
        }
        val mx = x.average()
        val my = y.average()
        var sxy = 0.0; var sxx = 0.0; var syy = 0.0
        for (i in x.indices) {
            val dx = x[i] - mx; val dy = y[i] - my
            sxy += dx * dy; sxx += dx * dx; syy += dy * dy
        }
        return if (sxx > 0 && syy > 0) (sxy / sqrt(sxx * syy)).coerceIn(-1.0, 1.0) else null
    }

    // [0.75] Withdrawal plan: choice of the start value (0 securities, 1 total assets). -1 means without own choice; then
    // the securities as soon as they are worth at least 1,000 EUR. So the prefill follows a valuation that was still empty
    // on first opening.
    fun withdrawalStart(wahl: Int, wertpapiere: Double): Int = if (wahl >= 0) wahl else if (wertpapiere >= 1_000.0) 0 else 1

    // [0.78] Withdrawal plan, tab Entnahme: without own choice (-1) the target wealth from the tab Ansparen is
    // preselected (2) as long as it is available; otherwise as at the start. A choice once made stays.
    fun withdrawalWealth(wahl: Int, wertpapiere: Double, ziel: Double?): Int =
        if (wahl >= 0) wahl else if (ziel != null && ziel > 0.0) 2 else withdrawalStart(-1, wertpapiere)

    // [0.78] Upper limit of the y-axis for the withdrawal history if the money is already used up in the first years
    // (median from year 2 below 1 % of the start value): then the highest values after the start, so that the course
    // up to depletion stays visible. Otherwise null (axis as usual up to the maximum).
    fun withdrawalAxisMax(median: DoubleArray, oben: DoubleArray): Double? {
        if (median.size < 4 || median[0] <= 0.0) return null
        val schwelle = median[0] * 0.01
        if ((2 until median.size).any { median[it] >= schwelle }) return null
        val nachStart = maxOf(median.drop(1).maxOrNull() ?: 0.0, oben.drop(1).maxOrNull() ?: 0.0)
        return if (nachStart > 0.0 && nachStart < median[0] * 0.5) nachStart else null
    }

    // [0.78] Rough width of a row of selection buttons in dp (characters times 8 plus padding and gaps).
    // If it does not fit into the width of a narrow phone (360 dp minus margin), the buttons wrap into several rows.
    fun isSelectionTooWide(labels: List<String>, verfuegbar: Int = 320): Boolean =
        labels.size in 2..8 && labels.sumOf { it.length * 8 + 32 + 8 } - 8 > verfuegbar

    // Monthly rate of the withdrawal plan: the own choice, otherwise 4 % of the start value per year, rounded to step (wahl -1).
    fun withdrawalRate(wahl: Double, start: Double, step: Double): Double {
        if (wahl >= 0.0) return wahl
        val roh = start * 0.04 / 12.0
        return if (step <= 0.0) roh else Math.round(roh / step) * step
    }

    // Rebalancing

    // [0.75] Key for the remembered target weights: the set of positions, independent of their order.
    fun positionSetKey(keys: List<String>): String = keys.distinct().sorted().joinToString("|")

    // One row of the rebalancing: current value, target value and the order (positive = buy, negative = sell).
    data class Trade(val key: String, val value: Double, val target: Double, val amount: Double)

    // Orders to bring the portfolio to the weights weights (arbitrary non-negative numbers, are scaled to
    // 100 %). With sell it is rebalanced; without it only newMoney is used to buy,
    // namely where most is missing (if the money is not enough, proportionally).
    fun rebalance(values: List<Pair<String, Double>>, weights: List<Double>, newMoney: Double, sell: Boolean): List<Trade> {
        require(values.size == weights.size)
        val sumW = weights.sumOf { max(0.0, it) }
        if (values.isEmpty() || sumW <= 0) return values.map { (k, v) -> Trade(k, v, v, 0.0) }
        val w = weights.map { max(0.0, it) / sumW }
        val money = max(0.0, newMoney)
        val total = values.sumOf { it.second } + money
        val targets = w.map { it * total }
        if (sell) return values.mapIndexed { i, (k, v) -> Trade(k, v, targets[i], targets[i] - v) }
        val need = values.mapIndexed { i, (_, v) -> max(0.0, targets[i] - v) }
        val sumNeed = need.sum()
        val scale = if (sumNeed > money && sumNeed > 0) money / sumNeed else 1.0
        return values.mapIndexed { i, (k, v) -> Trade(k, v, targets[i], need[i] * scale) }
    }

    // Deviation from the target: which share of the portfolio is in the wrong place (0 to 1).
    fun deviation(values: List<Double>, weights: List<Double>): Double {
        val total = values.sum()
        val sumW = weights.sumOf { max(0.0, it) }
        if (total <= 0 || sumW <= 0 || values.size != weights.size) return 0.0
        return values.indices.sumOf { i -> abs(values[i] / total - max(0.0, weights[i]) / sumW) } / 2.0
    }

    // [0.88] Largest remaining deviation after the orders: the security whose share is then furthest from the target.
    // punkte: actual minus target in percentage points (negative = too low). Calculated with what is in the
    // portfolio after the orders (value plus amount); money that was not distributed does not count.
    data class Rest(val key: String, val punkte: Double)

    fun remainingDeviation(values: List<Pair<String, Double>>, weights: List<Double>, trades: List<Trade>): Rest? {
        if (values.isEmpty() || values.size != weights.size || values.size != trades.size) return null
        val sumW = weights.sumOf { max(0.0, it) }
        val nachher = values.mapIndexed { i, (_, v) -> v + trades[i].amount }
        val total = nachher.sum()
        if (!(sumW > 0.0) || !(total > 0.0)) return null
        var beste: Rest? = null
        values.forEachIndexed { i, (k, _) ->
            val d = (nachher[i] / total - max(0.0, weights[i]) / sumW) * 100.0
            if (beste == null || abs(d) > abs(beste!!.punkte)) beste = Rest(k, d)
        }
        return beste
    }
}
