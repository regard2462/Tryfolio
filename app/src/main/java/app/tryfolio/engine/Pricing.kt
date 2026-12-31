package app.tryfolio.engine

import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

// Valuation of the leveraged products from the live price of the underlying. Knock-out: intrinsic value divided by ratio,
// factor certificate: daily leverage effect, warrant: Black-Scholes with implied volatility.
// Strike and barrier in trading currency, fx is EUR per unit of this currency, spot always in EUR.
object Pricing {

    // Interest rate for financing and discounting if no current rate is passed.
    const val RATE = 0.025

    const val MIN_PRICE = 0.001

    // Residual value per unit after a knock-out, as the issuer pays it back.
    const val KO_RESIDUAL = 0.001

    private const val DAY_MS = 86_400_000.0
    private const val YEAR_MS = 365.0 * DAY_MS

    // ------------------------------------------------------------ Normal distribution

    // Standard normal distribution via erf after Abramowitz/Stegun 7.1.26, error for Phi < 7.5e-8.
    fun normCdf(x: Double): Double {
        val a1 = 0.254829592; val a2 = -0.284496736; val a3 = 1.421413741
        val a4 = -1.453152027; val a5 = 1.061405429; val p = 0.3275911
        val sign = if (x < 0) -1.0 else 1.0
        val z = abs(x) / sqrt(2.0)
        val t = 1.0 / (1.0 + p * z)
        val y = 1.0 - (((((a5 * t + a4) * t) + a3) * t + a2) * t + a1) * t * exp(-z * z)
        return 0.5 * (1.0 + sign * y)
    }

    private fun normPdf(x: Double): Double = exp(-x * x / 2.0) / sqrt(2.0 * Math.PI)

    // ------------------------------------------------------------ Black-Scholes

    data class Greeks(val price: Double, val delta: Double, val gamma: Double, val vega: Double, val theta: Double)

    // s price of the underlying, k strike, t remaining term in years,
    // vol volatility p. a., call true = call, r risk-free rate, q dividend yield as a fraction (Merton, 0 = none).
    fun blackScholes(s: Double, k: Double, t: Double, vol: Double, call: Boolean, r: Double = RATE, q: Double = 0.0): Greeks {
        if (s <= 0 || k <= 0) return Greeks(0.0, 0.0, 0.0, 0.0, 0.0)
        // Expired: only intrinsic value left
        if (t <= 0.0 || vol <= 0.0) {
            val intrinsic = if (call) max(0.0, s - k) else max(0.0, k - s)
            val delta = if (call) (if (s > k) 1.0 else 0.0) else (if (s < k) -1.0 else 0.0)
            return Greeks(intrinsic, delta, 0.0, 0.0, 0.0)
        }
        val sqrtT = sqrt(t)
        val d1 = (ln(s / k) + (r - q + vol * vol / 2.0) * t) / (vol * sqrtT)
        val d2 = d1 - vol * sqrtT
        val disc = exp(-r * t)
        // Deduction of the dividends up to expiry from the price
        val fq = exp(-q * t)
        val price: Double
        val delta: Double
        val theta: Double
        if (call) {
            price = s * fq * normCdf(d1) - k * disc * normCdf(d2)
            delta = fq * normCdf(d1)
            theta = (-s * fq * normPdf(d1) * vol / (2 * sqrtT) + q * s * fq * normCdf(d1) - r * k * disc * normCdf(d2)) / 365.0
        } else {
            price = k * disc * normCdf(-d2) - s * fq * normCdf(-d1)
            delta = fq * (normCdf(d1) - 1.0)
            theta = (-s * fq * normPdf(d1) * vol / (2 * sqrtT) - q * s * fq * normCdf(-d1) + r * k * disc * normCdf(-d2)) / 365.0
        }
        val gamma = fq * normPdf(d1) / (s * vol * sqrtT)
        val vega = s * fq * normPdf(d1) * sqrtT / 100.0
        return Greeks(max(0.0, price), delta, gamma, vega, theta)
    }

    // Volatility smile: strikes far out of the money are valued with slightly higher
    // volatility, puts below the price additionally (hedging demand).
    fun smileVol(base: Double, spot: Double, strike: Double, call: Boolean): Double {
        if (spot <= 0 || strike <= 0) return base
        val m = ln(strike / spot)
        val skew = if (!call && m < 0) 0.25 * abs(m) else 0.0
        return (base * (1.0 + 0.12 * abs(m)) + base * skew).coerceIn(0.05, 3.0)
    }

    // ------------------------------------------------------------ Product price

    fun strikeEur(d: Derivative, fx: Double): Double = d.strike * fx

    fun barrierEur(d: Derivative, fx: Double): Double = d.barrier * fx

    // Price at underlying price spot in EUR. Factor certificates need the carried-forward state from d.
    // A knocked-out product quotes at the residual value until it is paid back.
    fun price(d: Derivative, spot: Double, now: Long = System.currentTimeMillis(), fx: Double = 1.0, rate: Double = RATE): Double {
        if (d.isKnockedOut) return max(KO_RESIDUAL, d.restwert)
        if (spot <= 0.0) return 0.0
        return when {
            d.kind.isKnockout -> {
                if (isKnockedOut(d, spot, fx)) residualValue(d, spot, fx)
                else {
                    val k = strikeEur(d, fx)
                    val inner = if (d.kind == DerivativeKind.KO_LONG) spot - k else k - spot
                    max(KO_RESIDUAL, inner / d.ratio)
                }
            }
            d.kind.isFactor -> factorPrice(d, spot)
            d.kind.isOption -> {
                val t = if (d.expiry <= 0L) 1.0 else max(0.0, (d.expiry - now) / YEAR_MS)
                blackScholes(spot, strikeEur(d, fx), t, d.vol, d.kind == DerivativeKind.CALL, rate).price / d.ratio
            }
            else -> 0.0
        }
    }

    fun greeks(d: Derivative, spot: Double, now: Long = System.currentTimeMillis(), fx: Double = 1.0, rate: Double = RATE): Greeks? {
        if (!d.kind.isOption || spot <= 0) return null
        val t = if (d.expiry <= 0L) 1.0 else max(0.0, (d.expiry - now) / YEAR_MS)
        val g = blackScholes(spot, strikeEur(d, fx), t, d.vol, d.kind == DerivativeKind.CALL, rate)
        return g.copy(price = g.price / d.ratio, vega = g.vega / d.ratio, theta = g.theta / d.ratio)
    }

    fun isKnockedOut(d: Derivative, spot: Double, fx: Double = 1.0): Boolean = when (d.kind) {
        DerivativeKind.KO_LONG -> spot <= barrierEur(d, fx)
        DerivativeKind.KO_SHORT -> spot >= barrierEur(d, fx)
        else -> false
    }

    // Whether the day low (long) or day high (short) touched the barrier, even if the last price is above it again.
    fun knockedOutToday(d: Derivative, dayLow: Double, dayHigh: Double, fx: Double = 1.0): Boolean = when (d.kind) {
        DerivativeKind.KO_LONG -> dayLow > 0 && dayLow <= barrierEur(d, fx)
        DerivativeKind.KO_SHORT -> dayHigh > 0 && dayHigh >= barrierEur(d, fx)
        else -> false
    }

    // Residual value of a mini future after the stop-loss: intrinsic value at the stop-loss price, at most at the barrier.
    // On a price gap through the strike only the minimum value remains.
    fun residualValue(d: Derivative, spot: Double, fx: Double = 1.0): Double {
        val b = barrierEur(d, fx)
        val kurs = when (d.kind) {
            DerivativeKind.KO_LONG -> kotlin.math.min(spot, b)
            DerivativeKind.KO_SHORT -> max(spot, b)
            else -> return KO_RESIDUAL
        }
        return max(KO_RESIDUAL, intrinsic(d, kurs, fx))
    }

    // The leverage is applied daily to the daily return. factorRef is the reference price of the day,
    // factorPrice the level at this price.
    fun factorPrice(d: Derivative, spot: Double): Double {
        val ref = if (d.factorRef > 0) d.factorRef else spot
        val base = if (d.factorPrice > 0) d.factorPrice else 1.0
        val ret = spot / ref - 1.0
        return max(MIN_PRICE, base * leverageOf(d.factor, ret))
    }

    // Residual value after a reset: if the level falls by 85 % or more in one day, 15 % remain.
    const val RESET_REST = 0.15

    // Annual fee of the factor certificates.
    const val FAKTOR_GEBUEHR = 0.005

    // Leverage on the return since the reference price, with reset. Applies equally to live price and history.
    fun leverageOf(factor: Double, ret: Double): Double = max(RESET_REST, 1.0 + factor * ret)

    // Carry-forward per day: long pays interest on the borrowed part (factor - 1), short receives interest on the stake
    // and short sale proceeds (factor + 1). Both pay the fee.
    fun dailyFinancing(factor: Double, rate: Double): Double {
        val zins = if (factor > 0) -(factor - 1.0) * rate else (abs(factor) + 1.0) * rate
        return 1.0 + (zins - FAKTOR_GEBUEHR) / 365.0
    }

    // Day change or intraday reset. Without a reset the value could become negative on strong moves,
    // as with real factor certificates a loss of 85 % triggers a reset.
    fun rollFactor(d: Derivative, spot: Double, dayChanged: Boolean, rate: Double = RATE): Derivative {
        if (!d.kind.isFactor || spot <= 0) return d
        val ref = if (d.factorRef > 0) d.factorRef else spot
        val base = if (d.factorPrice > 0) d.factorPrice else 1.0
        val ret = spot / ref - 1.0
        val levered = d.factor * ret
        val resetNeeded = levered <= -0.85
        if (!resetNeeded && !dayChanged) return d
        var p = max(MIN_PRICE, base * leverageOf(d.factor, ret))
        if (dayChanged) p = max(MIN_PRICE, p * dailyFinancing(d.factor, rate))
        return d.copy(factorPrice = p, factorRef = spot)
    }

    // Effective leverage (omega) at the current price.
    fun leverage(d: Derivative, spot: Double, now: Long = System.currentTimeMillis(), fx: Double = 1.0, rate: Double = RATE): Double {
        if (spot <= 0 || d.isKnockedOut) return 0.0
        return when {
            d.kind.isFactor -> abs(d.factor)
            d.kind.isKnockout -> {
                val p = price(d, spot, now, fx, rate)
                if (p <= KO_RESIDUAL) 0.0 else spot / (p * d.ratio)
            }
            d.kind.isOption -> {
                val g = greeks(d, spot, now, fx, rate) ?: return 0.0
                if (g.price <= 0) 0.0 else abs(g.delta) * spot / (g.price * d.ratio)
            }
            else -> 0.0
        }
    }

    // Premium of a warrant in percent: what the underlying must move by maturity.
    fun premiumPct(d: Derivative, spot: Double, now: Long, fx: Double = 1.0, rate: Double = RATE): Double {
        if (!d.kind.isOption || spot <= 0) return 0.0
        val p = price(d, spot, now, fx, rate) * d.ratio
        val k = strikeEur(d, fx)
        val breakEven = if (d.kind == DerivativeKind.CALL) k + p else k - p
        return (if (d.kind == DerivativeKind.CALL) breakEven / spot - 1.0 else 1.0 - breakEven / spot) * 100.0
    }

    // Intrinsic value per unit in EUR.
    fun intrinsic(d: Derivative, spot: Double, fx: Double = 1.0): Double {
        val k = strikeEur(d, fx)
        return when (d.kind) {
            DerivativeKind.CALL, DerivativeKind.KO_LONG -> max(0.0, spot - k) / d.ratio
            DerivativeKind.PUT, DerivativeKind.KO_SHORT -> max(0.0, k - spot) / d.ratio
            else -> 0.0
        }
    }

    // The spread lies symmetrically around the mid price, bps is the total spread in basis points (100 bp = 1 %).
    fun bid(mid: Double, bps: Double): Double = max(0.0, mid * (1.0 - bps / 20_000.0))

    fun ask(mid: Double, bps: Double): Double = max(0.0, mid * (1.0 + bps / 20_000.0))

    // Buy at the ask, sell at the bid, otherwise mid price.
    fun withSpread(mid: Double, bps: Double, buying: Boolean?): Double = when (buying) {
        true -> ask(mid, bps)
        false -> bid(mid, bps)
        null -> mid
    }

    // Distance to the knock-out barrier in percent.
    fun distanceToBarrier(d: Derivative, spot: Double, fx: Double = 1.0): Double {
        if (!d.kind.isKnockout || spot <= 0 || d.barrier <= 0) return 0.0
        return abs(spot - barrierEur(d, fx)) / spot * 100.0
    }

    // Rough annualized volatility from closing prices, fallback with too little data. tageProJahr: 252 trading days,
    // for crypto assets 365, because they also trade at the weekend.
    fun historicalVol(closes: List<Double>, fallback: Double = 0.30, tageProJahr: Double = 252.0): Double {
        // Only invalid pairs are dropped, days without a price change count.
        val rets = closes.zipWithNext().filter { (a, b) -> a > 0 && b > 0 }.map { (a, b) -> ln(b / a) }
        if (rets.size < 20) return fallback
        val mean = rets.average()
        val variance = rets.sumOf { (it - mean).pow(2) } / (rets.size - 1)
        val daily = sqrt(variance)
        return (daily * sqrt(tageProJahr)).coerceIn(0.05, 2.5)
    }
}
