package app.tryfolio.engine

import app.tryfolio.engine.ValuationBacktest.Observation
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sign

// Statistics of the look back at the valuation models (ValuationBacktest): did stocks that looked cheap do better afterwards than those that looked expensive?
//
//  - Rank correlation per day: order of the stocks by "fair value divided by price" against the order by later return. 1 would be a perfect order, 0 is
//    chance. Averaged over all days, with a standard error that respects the overlap of the periods (Newey-West).
//  - The fair value competes with two simple things: the plain median of the models as before the families, and the earnings yield (the inverted P/E). A
//    calculation from twenty models that is no better than the P/E alone is not worth much.
//  - By rating: how the stocks with the rating "buy", "hold" and "sell" did compared with the middle stock of the same day.
// Only the metrics go into the app (assets/indikatoren/valuation_backtest.json).
object ValuationBacktestStats {

    const val FILE = "indikatoren/valuation_backtest.json"

    // Months of the later return
    val HORIZONS = listOf(12, 36, 60)

    // The days are split here to see whether a result holds in both parts. Same year as in the look back at the stock finder.
    const val SPLIT_YEAR = FinderRueckblickMessung.PRUEF_AB

    // A day counts only with this many stocks, a group (rating, uncertainty) with this many
    const val MIN_STOCKS = 30
    const val MIN_GROUP = 5
    // A result needs this many days
    const val MIN_DAYS = 24
    // Distance from zero in standard errors from which a result counts as proven (chance of 5 % for a result that is none), by the number of periods that do not
    // overlap: monthly days with a return over five years contain hardly more than two independent periods in twelve years, and with so few the standard error
    // itself is uncertain. Values of the t distribution with periods minus one degrees of freedom; index 0 stands for one degree.
    private val T_LIMITS = doubleArrayOf(12.71, 4.30, 3.18, 2.78, 2.57, 2.45, 2.36, 2.31, 2.26, 2.23, 2.20, 2.18, 2.16, 2.14, 2.13)

    fun provenFrom(days: Int, months: Int): Double {
        val free = days / months - 1
        return if (free < 1) Double.POSITIVE_INFINITY else T_LIMITS[minOf(free, T_LIMITS.size) - 1]
    }

    const val FAIR = "FAIR"
    const val PLAIN = "PLAIN"
    const val EARNINGS_YIELD = "EARNINGS_YIELD"
    // Difference FAIR minus one of the others on the same stocks and days
    const val FAIR_VS_PLAIN = "FAIR_VS_PLAIN"
    const val FAIR_VS_EARNINGS_YIELD = "FAIR_VS_EARNINGS_YIELD"

    class Day(val day: Long, val members: Int, val stocks: List<Observation>) {
        val year: Int get() = LocalDate.ofEpochDay(day).year
    }

    // PROVEN: at least provenFrom standard errors from zero and the same sign before and from SPLIT_YEAR on
    enum class Evidence { PROVEN, UNPROVEN }

    // correlation: mean rank correlation; before and since: the same in the two parts; positive: share of the days above zero; stocks: mean per day;
    // spread: yearly return of the fifth that looked cheapest minus the fifth that looked most expensive (0.05 = 5 percentage points)
    @Serializable
    data class Signal(
        val name: String, val months: Int, val correlation: Double, val error: Double, val days: Int, val stocks: Int, val positive: Double,
        val before: Double? = null, val since: Double? = null, val spread: Double? = null,
    ) {
        val evidence: Evidence get() = evidenceOf(correlation, error, before, since, days, months)
    }

    // group: rating or uncertainty; excess: yearly return above the average of all measured stocks of the day; ahead: share that did better than the middle
    // stock of the day (chance: 0.5)
    @Serializable
    data class Group(
        val name: String, val months: Int, val excess: Double, val error: Double, val ahead: Double, val days: Int, val stocks: Int,
        val before: Double? = null, val since: Double? = null,
    ) {
        val evidence: Evidence get() = evidenceOf(excess, error, before, since, days, months)
    }

    // Report of the measurement. shares: share of every rating among all verdicts; level: median of fair value divided by price over all stocks and days (1 = on average as the market)
    @Serializable
    data class Report(
        val created: String = "", val from: String = "", val to: String = "", val days: Int = 0,
        val members: Int = 0, val measured: Int = 0, val valued: Int = 0, val level: Double? = null, val shares: Map<String, Double> = emptyMap(),
        val signals: List<Signal> = emptyList(), val models: List<Signal> = emptyList(), val ratings: List<Group> = emptyList(),
        val uncertainty: List<Signal> = emptyList(),
    ) {
        fun signal(name: String, months: Int): Signal? = signals.firstOrNull { it.name == name && it.months == months }
        fun rating(name: String, months: Int): Group? = ratings.firstOrNull { it.name == name && it.months == months }
    }

    // Did the fair value order the stocks correctly? USEFUL or REVERSED only if one horizon proves it and none proves the opposite
    enum class Verdict { USEFUL, NONE, REVERSED }

    fun verdict(r: Report): Verdict {
        val proven = r.signals.filter { it.name == FAIR && it.evidence == Evidence.PROVEN }
        return when {
            proven.isEmpty() -> Verdict.NONE
            proven.all { it.correlation > 0.0 } -> Verdict.USEFUL
            proven.all { it.correlation < 0.0 } -> Verdict.REVERSED
            else -> Verdict.NONE
        }
    }

    fun evidenceOf(value: Double, error: Double, before: Double?, since: Double?, days: Int, months: Int): Evidence =
        if (error > 0.0 && abs(value) / error >= provenFrom(days, months) && before != null && since != null && sign(before) == sign(value) && sign(since) == sign(value)) Evidence.PROVEN
        else Evidence.UNPROVEN

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    fun read(text: String): Report? = runCatching { json.decodeFromString(Report.serializer(), text) }.getOrNull()?.takeIf { it.days > 0 }
    fun write(r: Report): String = json.encodeToString(Report.serializer(), r)

    // Return per year from the return over the whole period
    fun perYear(total: Double, months: Int): Double = Math.pow(maxOf(1.0 + total, 0.0), 12.0 / months) - 1.0

    // ------------------------------------------------------------ Measures of one day

    // Order of the stocks by the value of a signal against the order by later return
    fun correlationOn(stocks: List<Observation>, months: Int, signal: (Observation) -> Double?): Double? {
        val l = stocks.mapNotNull { s -> s.returns[months]?.let { r -> signal(s)?.let { it to r } } }
        return FinderRueckblickMessung.spearman(l.map { it.first }, l.map { it.second }, MIN_STOCKS)
    }

    // Yearly return of the fifth with the highest signal minus that of the fifth with the lowest
    fun spreadOn(stocks: List<Observation>, months: Int, signal: (Observation) -> Double?): Double? {
        val l = stocks.mapNotNull { s -> s.returns[months]?.let { r -> signal(s)?.let { it to r } } }.sortedByDescending { it.first }
        if (l.size < MIN_STOCKS) return null
        val n = l.size / 5
        return perYear(l.take(n).map { it.second }.average(), months) - perYear(l.takeLast(n).map { it.second }.average(), months)
    }

    private fun ratio(value: Double?, price: Double): Double? = value?.takeIf { it > 0.0 && price > 0.0 }?.let { it / price }

    private val fair: (Observation) -> Double? = { ratio(it.fair, it.price) }
    private val plain: (Observation) -> Double? = { ratio(it.plainMedian, it.price) }
    private val earnings: (Observation) -> Double? = { it.earningsYield }

    // ------------------------------------------------------------ Over all days

    private class Point(val year: Int, val value: Double, val stocks: Int)

    // mean, error, mean before and since SPLIT_YEAR; null with too few days
    private class Mean(val value: Double, val error: Double, val before: Double?, val since: Double?)

    private fun meanOf(points: List<Point>, months: Int): Mean? {
        if (points.size < MIN_DAYS) return null
        val (m, e) = FinderRueckblickMessung.meanAndStandardError(points.map { it.value }, months) ?: return null
        fun part(l: List<Point>) = l.map { it.value }.takeIf { it.size >= MIN_DAYS / 2 }?.average()
        return Mean(m, e, part(points.filter { it.year < SPLIT_YEAR }), part(points.filter { it.year >= SPLIT_YEAR }))
    }

    private fun signalOf(name: String, days: List<Day>, months: Int, stocksOf: (Day) -> List<Observation>, value: (List<Observation>) -> Double?, spread: (List<Observation>) -> Double?): Signal? {
        val points = ArrayList<Point>()
        val spreads = ArrayList<Double>()
        for (d in days) {
            val l = stocksOf(d)
            points += Point(d.year, value(l) ?: continue, l.count { it.returns[months] != null })
            spread(l)?.let { spreads += it }
        }
        val m = meanOf(points, months) ?: return null
        return Signal(
            name, months, m.value, m.error, points.size, points.sumOf { it.stocks } / points.size, points.count { it.value > 0.0 }.toDouble() / points.size,
            m.before, m.since, spreads.takeIf { it.isNotEmpty() }?.average(),
        )
    }

    // Fair value, plain median and earnings yield on the same stocks, so that the comparison is fair
    fun signals(days: List<Day>): List<Signal> = HORIZONS.flatMap { h ->
        val common = { d: Day -> d.stocks.filter { fair(it) != null && plain(it) != null && earnings(it) != null } }
        fun one(name: String, f: (Observation) -> Double?) = signalOf(name, days, h, common, { correlationOn(it, h, f) }, { spreadOn(it, h, f) })
        fun difference(name: String, f: (Observation) -> Double?) = signalOf(
            name, days, h, common,
            { l -> correlationOn(l, h, fair)?.let { a -> correlationOn(l, h, f)?.let { a - it } } },
            { l -> spreadOn(l, h, fair)?.let { a -> spreadOn(l, h, f)?.let { a - it } } },
        )
        listOfNotNull(
            one(FAIR, fair), one(PLAIN, plain), one(EARNINGS_YIELD, earnings),
            difference(FAIR_VS_PLAIN, plain), difference(FAIR_VS_EARNINGS_YIELD, earnings),
        )
    }

    // Every single model on the stocks for which it has a value
    fun models(days: List<Day>): List<Signal> {
        val names = days.flatMap { d -> d.stocks.flatMap { it.models.keys } }.toSortedSet()
        return HORIZONS.flatMap { h ->
            names.mapNotNull { n ->
                val f = { o: Observation -> ratio(o.models[n], o.price) }
                signalOf(n, days, h, { d -> d.stocks.filter { f(it) != null } }, { correlationOn(it, h, f) }, { spreadOn(it, h, f) })
            }
        }
    }

    // Does the fair value order the stocks better where the page calls it more certain?
    fun uncertainty(days: List<Day>): List<Signal> = HORIZONS.flatMap { h ->
        ValuationFamilies.Uncertainty.entries.mapNotNull { u ->
            signalOf(u.name, days, h, { d -> d.stocks.filter { it.uncertainty == u } }, { correlationOn(it, h, fair) }, { spreadOn(it, h, fair) })
        }
    }

    // Later return of the stocks with a rating against all stocks of the same day that had a verdict
    fun ratings(days: List<Day>): List<Group> = HORIZONS.flatMap { h ->
        Bewertungsmodelle.Einstufung.entries.mapNotNull { rating ->
            val points = ArrayList<Point>()
            var ahead = 0
            var total = 0
            for (d in days) {
                val all = d.stocks.filter { it.rating != null && it.returns[h] != null }
                val group = all.filter { it.rating == rating }.map { it.returns.getValue(h)!! }
                if (all.size < MIN_STOCKS || group.size < MIN_GROUP) continue
                val returns = all.map { it.returns.getValue(h)!! }
                val middle = Bewertungsmodelle.median(returns) ?: continue
                points += Point(d.year, perYear(group.average(), h) - perYear(returns.average(), h), group.size)
                ahead += group.count { it > middle }
                total += group.size
            }
            val m = meanOf(points, h) ?: return@mapNotNull null
            Group(rating.name, h, m.value, m.error, ahead.toDouble() / total, points.size, total / points.size, m.before, m.since)
        }
    }

    fun report(days: List<Day>, created: String): Report {
        val sorted = days.filter { it.stocks.isNotEmpty() }.sortedBy { it.day }
        if (sorted.isEmpty()) return Report()
        // Median of the ratio, so single extreme values do not matter
        val level = Bewertungsmodelle.median(sorted.flatMap { d -> d.stocks.mapNotNull { fair(it) } })
        val verdicts = sorted.flatMap { d -> d.stocks.mapNotNull { it.rating } }
        val shares = Bewertungsmodelle.Einstufung.entries.filter { verdicts.isNotEmpty() }.associate { r -> r.name to verdicts.count { it == r }.toDouble() / verdicts.size }
        return Report(
            created, FinderRueckblick.dateOf(sorted.first().day), FinderRueckblick.dateOf(sorted.last().day), sorted.size,
            sorted.sumOf { it.members } / sorted.size, sorted.sumOf { it.stocks.size } / sorted.size, sorted.sumOf { d -> d.stocks.count { it.fair != null } } / sorted.size, level, shares,
            signals(sorted), models(sorted), ratings(sorted), uncertainty(sorted),
        )
    }
}
