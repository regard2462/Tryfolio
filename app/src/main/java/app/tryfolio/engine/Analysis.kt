package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.market.MarketApi
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

// Calculation engine of the tools on the security page. All functions work on daily closing
// prices in euros and are calculated without costs, taxes and dividends, unless noted
// otherwise. Results in percent are percent values (12.5 = 12.5 %).
object Analysis {

    private const val DAY = 86_400_000L
    private const val YEAR_DAYS = 365.25

    // First daily close on or after ts.
    fun closeFrom(daily: List<Candle>, ts: Long): Candle? {
        var lo = 0; var hi = daily.size - 1; var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (daily[mid].t >= ts) { best = mid; hi = mid - 1 } else lo = mid + 1
        }
        return if (best >= 0) daily[best] else null
    }

    // Total return series: dividends are reinvested at the closing price on the first trading day from the ex-date.
    // The result is candles with adjusted close (open/high/low with the same factor).
    // Ex-dates before the first candle do not count.
    fun accumulating(daily: List<Candle>, events: List<MarketApi.DividendEvent>): List<Candle> {
        if (daily.isEmpty() || events.isEmpty()) return daily
        val sorted = events.filter { it.amount > 0 && it.amount.isFinite() }.sortedBy { it.exDate }
        var next = 0
        var faktor = 1.0
        return daily.map { c ->
            // invest several ex-dates up to this candle one after another
            while (next < sorted.size && sorted[next].exDate <= c.t) {
                if (c.close > 0 && sorted[next].exDate >= daily.first().t) faktor *= 1.0 + sorted[next].amount / c.close
                next++
            }
            if (faktor == 1.0) c else c.copy(open = c.open * faktor, high = c.high * faktor, low = c.low * faktor, close = c.close * faktor)
        }
    }

    // Largest drop from the respective high in percent (negative or 0).
    fun maxDrawdown(values: List<Double>): Double {
        var peak = Double.NEGATIVE_INFINITY
        var worst = 0.0
        for (v in values) {
            if (v > peak) peak = v
            if (peak > 0) worst = minOf(worst, (v / peak - 1.0) * 100.0)
        }
        return worst
    }

    // Lump-sum investment

    data class LumpSum(
        val start: Candle,
        val units: Double,
        val value: Double,
        val gain: Double,
        val pct: Double,
        // Return per year in percent; null for less than one year.
        val perYear: Double?,
        val maxDrawdown: Double,
        val path: List<Pair<Long, Double>>,
    )

    fun lumpSum(daily: List<Candle>, amount: Double, from: Long, priceNow: Double? = null, now: Long = System.currentTimeMillis()): LumpSum? {
        if (amount <= 0 || daily.isEmpty()) return null
        val start = closeFrom(daily, from) ?: return null
        if (start.close <= 0) return null
        val units = amount / start.close
        val tail = daily.filter { it.t >= start.t }
        val last = priceNow?.takeIf { it > 0 && it.isFinite() } ?: tail.last().close
        val value = units * last
        val years = (now - start.t) / (YEAR_DAYS * DAY)
        val perYear = if (years >= 1.0) ((value / amount).pow(1.0 / years) - 1.0) * 100.0 else null
        return LumpSum(
            start = start, units = units, value = value, gain = value - amount,
            pct = (value / amount - 1.0) * 100.0, perYear = perYear,
            maxDrawdown = maxDrawdown(tail.map { it.close }),
            path = tail.map { it.t to units * it.close } + (now to value),
        )
    }

    // Savings plan

    data class Plan(
        val invested: Double,
        val units: Double,
        val value: Double,
        val gain: Double,
        val pct: Double,
        val averageCost: Double,
        val executions: Int,
        // Money-weighted return per year in percent; null for less than one year.
        val perYear: Double?,
        val path: List<Pair<Long, Double>>,
        val investedPath: List<Pair<Long, Double>>,
        // Units acquired on purchase at the real closing prices (without reinvested dividends), 0 without raw prices
        val kaufStueck: Double = 0.0,
    )

    // Monthly execution on the first trading day of each month from from.
    fun savingsPlan(
        daily: List<Candle>,
        monthly: Double,
        from: Long,
        priceNow: Double? = null,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        // Series of the real closing prices if daily is the total return series: the average purchase price is calculated with it
        roh: List<Candle>? = null,
    ): Plan? {
        if (monthly <= 0 || daily.isEmpty()) return null
        val first = closeFrom(daily, from) ?: return null
        var month = YearMonth.from(Instant.ofEpochMilli(first.t).atZone(zone))
        val end = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
        val buys = mutableListOf<Candle>()
        while (!month.isAfter(end)) {
            val ts = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val c = closeFrom(daily, maxOf(ts, first.t))
            if (c != null && buys.none { it.t == c.t } && c.t <= now) buys += c
            month = month.plusMonths(1)
        }
        if (buys.isEmpty()) return null
        var units = 0.0
        var kaufStueck = 0.0
        val rohKurs = roh?.associate { it.t to it.close }
        var invested = 0.0
        val path = mutableListOf<Pair<Long, Double>>()
        val investedPath = mutableListOf<Pair<Long, Double>>()
        var next = 0
        for (c in daily) {
            if (c.t < buys.first().t) continue
            while (next < buys.size && buys[next].t <= c.t) {
                units += monthly / buys[next].close
                rohKurs?.get(buys[next].t)?.takeIf { it > 0 }?.let { kaufStueck += monthly / it }
                invested += monthly
                next++
            }
            path += c.t to units * c.close
            investedPath += c.t to invested
        }
        val last = priceNow?.takeIf { it > 0 && it.isFinite() } ?: daily.last().close
        val value = units * last
        path += now to value
        investedPath += now to invested
        val years = (now - buys.first().t) / (YEAR_DAYS * DAY)
        val perYear = if (years >= 1.0) irr(buys.map { it.t to monthly }, value, now) else null
        return Plan(
            invested = invested, units = units, value = value, gain = value - invested,
            pct = if (invested > 0) (value / invested - 1.0) * 100.0 else 0.0,
            averageCost = if (kaufStueck > 0) invested / kaufStueck else if (units > 0) invested / units else 0.0,
            executions = buys.size, perYear = perYear, path = path, investedPath = investedPath, kaufStueck = kaufStueck,
        )
    }

    // Savings plan with reinvested distributions (0.78), the same calculation for the savings plan review of the portfolio
    // as for the savings plan in the comparison per security: total return series (accumulating), purchase on the first trading day of the
    // month (savingsPlan). live: current price, it gets the factor of the last candle. beginn: first purchase day, also
    // if the series starts later than from. einmal: the whole paid-in amount invested on the first purchase day.
    data class PlanMitErtraegen(val plan: Plan, val beginn: Long, val einmal: Double)

    fun savingsPlanWithIncome(
        daily: List<Candle>,
        events: List<MarketApi.DividendEvent>,
        monthly: Double,
        from: Long,
        live: Double? = null,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): PlanMitErtraegen? {
        val gueltig = daily.filter { it.close > 0 && it.close.isFinite() && it.t <= now }
        if (gueltig.isEmpty()) return null
        val ang = accumulating(gueltig, events)
        val faktor = ang.last().close / gueltig.last().close
        val kurs = live?.takeIf { it > 0 && it.isFinite() }?.let { it * faktor }
        val plan = savingsPlan(ang, monthly, from, kurs, now, zone) ?: return null
        val erster = closeFrom(ang, from) ?: return null
        return PlanMitErtraegen(plan, erster.t, plan.invested / erster.close * (kurs ?: ang.last().close))
    }

    // Money-weighted return per year in percent: the interest rate at which the deposits flows
    // up to at grow exactly to value. Bisection between -99 % and +1000 %.
    fun irr(flows: List<Pair<Long, Double>>, value: Double, at: Long): Double? {
        if (flows.isEmpty() || value <= 0) return null
        fun fv(r: Double) = flows.sumOf { (t, a) -> a * (1.0 + r).pow((at - t) / (YEAR_DAYS * DAY)) }
        var lo = -0.99; var hi = 10.0
        if (fv(lo) > value || fv(hi) < value) return null
        repeat(200) {
            val mid = (lo + hi) / 2
            if (fv(mid) < value) lo = mid else hi = mid
        }
        return (lo + hi) / 2 * 100.0
    }

    // Volatility and drawdowns

    data class Risk(
        // Volatility per year (annualized standard deviation of the daily returns) in percent.
        val volatility: Double,
        val maxDrawdown: Double,
        val peakAt: Long,
        val troughAt: Long,
        // Day on which the old high was reached again; null = not yet recovered.
        val recoveredAt: Long?,
        val worstDay: Pair<Long, Double>?,
        val bestDay: Pair<Long, Double>?,
        // Share of days with a price gain in percent.
        val upDays: Double,
        val drawdownPath: List<Pair<Long, Double>>,
    )

    fun risk(daily: List<Candle>, from: Long, tradingDays: Int = 252): Risk? {
        val slice = daily.filter { it.t >= from && it.close > 0 }
        if (slice.size < 20) return null
        val returns = slice.zipWithNext { a, b -> b.t to ln(b.close / a.close) }
        val mean = returns.sumOf { it.second } / returns.size
        val variance = returns.sumOf { (it.second - mean).pow(2) } / (returns.size - 1).coerceAtLeast(1)
        val vol = sqrt(variance) * sqrt(tradingDays.toDouble()) * 100.0
        var peak = slice.first(); var peakAt = peak.t
        var worst = 0.0; var worstPeakAt = peak.t; var worstTroughAt = peak.t
        val dd = mutableListOf<Pair<Long, Double>>()
        for (c in slice) {
            if (c.close > peak.close) { peak = c; peakAt = c.t }
            val d = (c.close / peak.close - 1.0) * 100.0
            dd += c.t to d
            if (d < worst) { worst = d; worstPeakAt = peakAt; worstTroughAt = c.t }
        }
        val peakLevel = slice.first { it.t == worstPeakAt }.close
        val recovered = slice.firstOrNull { it.t > worstTroughAt && it.close >= peakLevel }?.t
        val simple = slice.zipWithNext { a, b -> b.t to (b.close / a.close - 1.0) * 100.0 }
        return Risk(
            volatility = vol, maxDrawdown = worst, peakAt = worstPeakAt, troughAt = worstTroughAt,
            recoveredAt = if (worst < 0) recovered else null,
            worstDay = simple.minByOrNull { it.second }, bestDay = simple.maxByOrNull { it.second },
            upDays = simple.count { it.second > 0 } * 100.0 / simple.size,
            drawdownPath = dd,
        )
    }

    // Dividends

    data class Dividends(
        // Sum per share of the last 12 months in EUR.
        val trailing: Double,
        // Number of payments of the last 12 months.
        val payments: Int,
        // Sum per calendar year, ascending.
        val byYear: List<Pair<Int, Double>>,
        // Growth per year of the full annual sums over up to five years in percent.
        val growth: Double?,
    )

    fun dividends(events: List<MarketApi.DividendEvent>, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Dividends {
        val trailing = events.filter { it.exDate > now - 365 * DAY && it.exDate <= now }
        val byYear = events.groupBy { Instant.ofEpochMilli(it.exDate).atZone(zone).year }
            .mapValues { (_, v) -> v.sumOf { it.amount } }.toSortedMap().toList()
        val thisYear = Instant.ofEpochMilli(now).atZone(zone).year
        val full = byYear.filter { it.first < thisYear }
        val growth = if (full.size >= 2) {
            val window = full.takeLast(6)
            val a = window.first(); val b = window.last()
            val n = b.first - a.first
            if (a.second > 0 && n > 0) ((b.second / a.second).pow(1.0 / n) - 1.0) * 100.0 else null
        } else null
        return Dividends(trailing.sumOf { it.amount }, trailing.size, byYear, growth)
    }

    // Tax on capital income for gross, as far as it exceeds the remaining allowance.
    fun taxOn(gross: Double, allowanceLeft: Double): Double =
        (gross - allowanceLeft.coerceAtLeast(0.0)).coerceAtLeast(0.0) * Tax.RATE

    // Fair value

    data class FairValue(
        val peNow: Double,
        val epsFuture: Double,
        val priceFuture: Double,
        // Today's value: price in years years, discounted with the required return.
        val fair: Double,
        // Distance of the current price from the fair value in percent (positive = price is above it).
        val premium: Double,
        // Return per year when buying at the current price, if the assumptions come true.
        val impliedReturn: Double,
        // Sum of the expected dividends per share over the period (0 without dividend yield)
        val dividenden: Double = 0.0,
    )

    // All values in the same currency; growth, required and dividendYield (today's dividend divided by price) in percent.
    // [Gemini-Pruefung] The dividend grows with the earnings (same payout ratio) and is paid at the end of the year: d_t = price * yield * (1 + g)^t.
    // Fair value = discounted price at the end plus discounted dividends, the return solves price = sum d_t / (1 + i)^t + final price / (1 + i)^n.
    fun fairValue(eps: Double, price: Double, growth: Double, years: Int, exitPe: Double, required: Double, dividendYield: Double = 0.0): FairValue? {
        if (eps <= 0 || price <= 0 || years <= 0 || exitPe <= 0) return null
        val epsFuture = eps * (1.0 + growth / 100.0).pow(years)
        val priceFuture = epsFuture * exitPe
        val y = dividendYield.takeIf { it.isFinite() && it > 0 } ?: 0.0
        val d0 = price * y / 100.0
        fun dividendOf(t: Int) = d0 * (1.0 + growth / 100.0).pow(t)
        fun presentValueAt(zins: Double) = priceFuture / (1.0 + zins).pow(years) + (1..years).sumOf { dividendOf(it) / (1.0 + zins).pow(it) }
        val fair = presentValueAt(required / 100.0)
        val implied = if (y == 0.0) ((priceFuture / price).pow(1.0 / years) - 1.0) * 100.0 else {
            var lo = -0.99
            var hi = 10.0
            repeat(100) { val m = (lo + hi) / 2; if (presentValueAt(m) > price) lo = m else hi = m }
            (lo + hi) / 2 * 100.0
        }
        return FairValue(
            peNow = price / eps, epsFuture = epsFuture, priceFuture = priceFuture, fair = fair,
            premium = (price / fair - 1.0) * 100.0,
            impliedReturn = implied,
            dividenden = (1..years).sumOf { dividendOf(it) },
        )
    }

    // Position size

    data class PositionSize(
        val stopPrice: Double,
        val lossPerUnit: Double,
        val maxLoss: Double,
        val units: Double,
        val capital: Double,
        // Share of the invested capital in the portfolio value in percent.
        val shareOfDepot: Double,
    ) {
        // [0.75] Even one unit risks more than allowed (lossPerUnit above maxLoss): result 0 units.
        val einStueckZuViel: Boolean get() = units <= 0.0
    }

    // riskPct and stopPct in percent; wholeUnits rounds down to whole units.
    fun positionSize(depot: Double, price: Double, riskPct: Double, stopPct: Double, wholeUnits: Boolean): PositionSize? {
        if (depot <= 0 || price <= 0 || riskPct <= 0 || stopPct <= 0 || stopPct >= 100) return null
        val stop = price * (1.0 - stopPct / 100.0)
        val lossPerUnit = price - stop
        val maxLoss = depot * riskPct / 100.0
        val raw = maxLoss / lossPerUnit
        val units = if (wholeUnits) floor(raw) else floor(raw * 10_000.0) / 10_000.0
        val capital = units * price
        return PositionSize(stop, lossPerUnit, maxLoss, units, capital, capital / depot * 100.0)
    }

    // Change from from to to in percent.
    fun change(from: Double, to: Double): Double = if (abs(from) < 1e-12) 0.0 else (to / from - 1.0) * 100.0
}
