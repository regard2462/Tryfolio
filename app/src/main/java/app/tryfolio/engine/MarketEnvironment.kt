package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.pow

// The market around a company: how large it is, how fast it grew, what share the company holds, and what share it would need so that the growth in the price
// comes true. Nobody publishes reliable market sizes for free, so the "market" is the revenue of the largest listed companies of the industry (UmsatzAnteil):
// private companies are missing and a conglomerate counts with all its revenue. The companies are today's largest ones, which makes past growth look somewhat
// better than it was for the whole industry. The texts say so.
// Pure calculation; revenues in one currency.
object MarketEnvironment {

    // Annual revenues of a company, oldest first: end of the fiscal year (yyyy-MM-dd) and amount
    class Company(val symbol: String, val name: String, val revenues: List<Pair<String, Double>>)

    // size: latest annual revenue of all companies together; share: the company's part of it (fraction). years, growth (percent a year) and shareBefore: from the
    // companies that have a value for that many years ago, null if they are too few.
    class Market(val companies: Int, val size: Double, val share: Double, val years: Int?, val growth: Double?, val shareBefore: Double?)

    const val MIN_COMPANIES = UMSATZ_MIN
    const val YEARS = 10

    // The look back covers at least MIN_YEARS and at most MAX_YEARS years, with companies that make up MIN_COVER of today's revenue
    private const val MIN_YEARS = 2
    private const val MAX_YEARS = 4
    private const val MIN_COVER = 0.8
    private const val MAX_AGE_MONTHS = 14
    private const val TOLERANCE_MONTHS = 2

    private fun month(end: String): Int? {
        val y = end.take(4).toIntOrNull() ?: return null
        val m = end.drop(5).take(2).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        return y * 12 + m
    }

    private fun valueBefore(c: Company, years: Int): Double? {
        val last = month(c.revenues.last().first) ?: return null
        return c.revenues.firstOrNull { r -> month(r.first)?.let { abs(last - it - years * 12) <= TOLERANCE_MONTHS } == true }?.second
    }

    // null with too few comparable companies or if the company alone is nearly the whole group (same limits as the revenue share in the report)
    fun market(self: Company, others: List<Company>): Market? {
        fun clean(c: Company) = Company(c.symbol, c.name, c.revenues.filter { it.second > 0.0 && it.second.isFinite() && month(it.first) != null }.sortedBy { it.first })
        val own = clean(self).takeIf { it.revenues.isNotEmpty() } ?: return null
        val rest = others.map(::clean).filter { it.revenues.isNotEmpty() && it.symbol != own.symbol }
        val newest = (rest + own).maxOf { month(it.revenues.last().first)!! }
        val group = ArrayList<Company>()
        group += own
        for (c in rest) {
            if (newest - month(c.revenues.last().first)!! > MAX_AGE_MONTHS) continue
            // Two share classes of the same company count once
            if (group.none { it.revenues.last() == c.revenues.last() }) group += c
        }
        if (newest - month(own.revenues.last().first)!! > MAX_AGE_MONTHS || group.size < MIN_COMPANIES) return null
        fun now(c: Company) = c.revenues.last().second
        val size = group.sumOf(::now)
        if (!app.tryfolio.market.UmsatzAnteil.isMeaningfulRatio(now(own) / size, group.map { now(it) / size })) return null
        for (years in MAX_YEARS downTo MIN_YEARS) {
            val ownBefore = valueBefore(own, years) ?: continue
            val both = group.mapNotNull { c -> valueBefore(c, years)?.let { c to it } }
            val covered = both.sumOf { now(it.first) }
            if (both.size < MIN_COMPANIES || covered < MIN_COVER * size) continue
            val before = both.sumOf { it.second }
            // The share then against the share now is compared within the same companies
            val shift = ownBefore / before - now(own) / covered
            return Market(group.size, size, now(own) / size, years, ((covered / before).pow(1.0 / years) - 1.0) * 100.0, (now(own) / size + shift).coerceIn(0.0, 1.0))
        }
        return Market(group.size, size, now(own) / size, null, null, null)
    }

    // What analysts expect for the next year, weighted by revenue: percent and number of companies. Pairs of revenue and expected growth (null: no estimate).
    // null if the companies with an estimate make up less than half of the revenue or are fewer than three.
    fun expected(rows: List<Pair<Double, Double?>>): Pair<Double, Int>? {
        val known = rows.filter { it.first > 0.0 && it.second?.isFinite() == true }
        val sum = known.sumOf { it.first }
        if (known.size < MIN_COMPANIES || sum < rows.sumOf { it.first } * 0.5) return null
        return known.sumOf { it.first * it.second!! } / sum to known.size
    }

    // Growth of the market over YEARS years: starts at the past growth and fades like the company's growth in GrowthFade, so that both are treated alike.
    // Hand calculation: at LONG_GROWTH (2.5 %) nothing fades: 1.025^10 = 1.28.
    fun marketFactor(growth: Double): Double {
        var g = growth.coerceIn(GrowthFade.GROWTH_MIN, GrowthFade.GROWTH_MAX)
        var f = 1.0
        repeat(YEARS) { g = GrowthFade.LONG_GROWTH + (g - GrowthFade.LONG_GROWTH) * (1.0 - GrowthFade.GROWTH_FADE_RATE); f *= 1.0 + g / 100.0 }
        return f
    }

    // LESS: the price asks for less growth than the market offers; SAME: about as much; MORE: the company must win share; MUCH_MORE: at least twice its share
    // or more than half of the whole group on top of today
    enum class Demand { LESS, SAME, MORE, MUCH_MORE }

    // earnings and market: factor over YEARS years; share: revenue share the company would need at an unchanged margin (fraction, can exceed 1);
    // atLeast: the price asks for more growth than the model can express
    class Required(val earnings: Double, val market: Double, val share: Double, val demand: Demand, val atLeast: Boolean)

    fun required(share: Double, marketGrowth: Double, input: Bewertungsmodelle.Eingabe): Required? {
        val implied = GrowthFade.implied(input) ?: return null
        val i = GrowthFade.inputs(input).first ?: return null
        val earnings = GrowthFade.earningsFactor(implied.growth, i.returnNow, i.rate.eigenkapital, i.persistence, YEARS)
        return required(share, marketGrowth, earnings, implied.bound == 1)
    }

    fun required(share: Double, marketGrowth: Double, earnings: Double, atLeast: Boolean = false): Required? {
        if (!(share > 0.0) || !(earnings > 0.0) || !marketGrowth.isFinite()) return null
        val market = marketFactor(marketGrowth)
        val ratio = earnings / market
        val need = share * ratio
        val demand = when {
            ratio < 0.9 -> Demand.LESS
            ratio <= 1.15 -> Demand.SAME
            ratio >= 2.0 || need - share > 0.5 || need > 1.0 -> Demand.MUCH_MORE
            else -> Demand.MORE
        }
        return Required(earnings, market, need, demand, atLeast)
    }
}

private const val UMSATZ_MIN = app.tryfolio.market.UmsatzAnteil.MIN_FIRMEN
