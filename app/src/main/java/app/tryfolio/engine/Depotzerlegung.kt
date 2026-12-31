package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.LocalDate
import kotlin.math.abs

// Where gains and losses of the portfolio come from. Per day and position the result without the cash flows of purchase
// and sale: value at end of day minus value at end of previous day minus net purchase of the day (purchase positive; sale,
// knock-out and expiry negative). Fees, taxes, interest and dividends do not count, as in the portfolio curve.
object Depotzerlegung {

    const val TAG = 86_400_000L

    // Result of one day (start in ms, UTC) per portfolio key, plus the value of the securities at the end of the previous day and
    // the purchases of the day (inflows, without sales).
    // wert: value per key at the end of the day, only non-zero holdings.
    data class Tag(val beginn: Long, val je: Map<String, Double>, val wertVorher: Double, val zufluss: Double = 0.0, val wert: Map<String, Double> = emptyMap())

    // A section of one or several days with the result per key.
    data class Abschnitt(val beginn: Long, val ende: Long, val je: Map<String, Double>, val wertVorher: Double, val zufluss: Double = 0.0) {
        val summe: Double get() = je.values.sum()

        // Result in percent of the value at the start plus the purchases in the section (inflows count at the start as in the
        // performance analysis); null without holdings and without purchases.
        val prozent: Double? get() = (wertVorher + zufluss).takeIf { it > 1.0 }?.let { summe / it * 100.0 }
    }

    enum class Raster { TAG, WOCHE, MONAT, QUARTAL, JAHR }

    fun utcDayStart(t: Long): Long = Math.floorDiv(t, TAG) * TAG

    private fun directionOf(type: TxType): Double = when (type) {
        TxType.BUY -> 1.0
        TxType.SELL, TxType.KNOCKOUT, TxType.EXPIRY -> -1.0
        else -> 0.0
    }

    // Bookings that bring units into the portfolio or take them out; their amount is a cash flow of the portfolio curve.
    fun affectsPortfolio(type: TxType): Boolean = directionOf(type) != 0.0

    // Units times price; purchase positive, sale, knock-out and expiry negative. Sold options: sale to open
    // negative, buyback and settlement at expiry positive (Transaction.bestandsDelta).
    fun flowOf(t: Transaction): Double = t.bestandsDelta * t.price

    // Net purchases per key and start of day: units times price, purchase positive, sale negative.
    fun inflows(account: Account): Map<Pair<String, Long>, Double> {
        val m = HashMap<Pair<String, Long>, Double>()
        for (t in account.transactions) {
            val k = t.posKey
            if (directionOf(t.type) == 0.0 || k.isBlank()) continue
            val schluessel = k to utcDayStart(t.ts)
            m[schluessel] = (m[schluessel] ?: 0.0) + flowOf(t)
        }
        return m
    }

    // Unit count per key at time at from today's holding and the later bookings (also without product).
    // Like Trading.holdingsAt in today's units: bookings before a split count with the split ratio.
    // extern: splits of imported portfolios as in Trading.holdingsAt (the broker's bookings for the split on the split day are dropped).
    fun holdingOf(account: Account, at: Long, extern: Map<String, List<Splits.Split>> = emptyMap()): Map<String, Double> {
        val q = HashMap<String, Double>()
        for (p in account.positions) q[p.key] = p.qty
        val gebucht = account.transactions.filter { it.type == TxType.SPLIT && it.extra > 0 }.map { Triple(it.posKey, it.ts, it.extra) }
        val fremd = extern.flatMap { (k, l) ->
            l.filter { s -> s.verhaeltnis > 0 && gebucht.none { it.first == k && it.second / TAG == s.t / TAG } }.map { s -> Triple(k, s.t, s.verhaeltnis) }
        }
        val splits = gebucht + fremd
        for (t in account.transactions) {
            if (t.ts <= at) continue
            val k = t.posKey
            if (directionOf(t.type) == 0.0 || k.isBlank()) continue
            if (extern.isNotEmpty() && t.tag in Trading.SPLIT_TAGS && extern[k].orEmpty().any { it.t / TAG == t.ts / TAG }) continue
            val faktor = if (splits.isEmpty()) 1.0 else splits.filter { it.first == k && it.second > t.ts }.fold(1.0) { f, s -> f * s.third }
            q[k] = (q[k] ?: 0.0) - t.bestandsDelta * faktor
        }
        // Sold options have a negative holding
        return q.filterValues { abs(it) > 1e-9 }
    }

    // Trade prices per key, sorted by time.
    fun tradePrices(account: Account): Map<String, List<Pair<Long, Double>>> =
        account.transactions.filter { it.price > 0 && directionOf(it.type) != 0.0 && it.posKey.isNotBlank() }
            .groupBy { it.posKey }.mapValues { (_, l) -> l.sortedBy { it.ts }.map { it.ts to it.price } }

    // Last trade price up to at; null without a trade.
    fun priceUpTo(preise: List<Pair<Long, Double>>?, at: Long): Double? = preise?.lastOrNull { it.first <= at }?.second

    // wert returns the value of a key at end of day (units times price, 0 without holding) or null without a price;
    // then the last known value applies. wert is called day by day in ascending order.
    fun daysOf(
        von: Long,
        bis: Long,
        schluessel: Collection<String>,
        zufluesse: Map<Pair<String, Long>, Double>,
        wert: (String, Long) -> Double?,
    ): List<Tag> {
        val aus = ArrayList<Tag>()
        var vorher = HashMap<String, Double>()
        var t = utcDayStart(von)
        val ende = utcDayStart(bis)
        while (t <= ende) {
            val jetzt = HashMap<String, Double>(schluessel.size * 2)
            val je = HashMap<String, Double>()
            var zufluss = 0.0
            for (k in schluessel) {
                val alt = vorher[k] ?: 0.0
                val w = wert(k, t) ?: alt
                if (w != 0.0) jetzt[k] = w
                val fluss = zufluesse[k to t] ?: 0.0
                if (fluss > 0.0) zufluss += fluss
                val e = w - alt - fluss
                if (abs(e) >= 0.005) je[k] = e
            }
            aus += Tag(t, je, vorher.values.sum(), zufluss, jetzt)
            vorher = jetzt
            t += TAG
        }
        return aus
    }

    // Weeks begin on Monday.
    fun comexSections(tage: List<Tag>, raster: Raster): List<Abschnitt> {
        if (tage.isEmpty()) return emptyList()
        val gruppen = LinkedHashMap<Long, MutableList<Tag>>()
        for (t in tage) {
            val nr = t.beginn / TAG
            val k = when (raster) {
                Raster.TAG -> nr
                Raster.WOCHE -> Math.floorDiv(nr + 3, 7L)
                Raster.MONAT -> LocalDate.ofEpochDay(nr).let { it.year * 12L + it.monthValue }
                Raster.QUARTAL -> LocalDate.ofEpochDay(nr).let { it.year * 4L + (it.monthValue - 1) / 3 }
                Raster.JAHR -> LocalDate.ofEpochDay(nr).year.toLong()
            }
            gruppen.getOrPut(k) { ArrayList() } += t
        }
        return gruppen.values.map { l ->
            val je = HashMap<String, Double>()
            for (t in l) for ((k, v) in t.je) je[k] = (je[k] ?: 0.0) + v
            Abschnitt(l.first().beginn, l.last().beginn + TAG - 1, je.filterValues { abs(it) >= 0.005 }, l.first().wertVorher, l.sumOf { it.zufluss })
        }
    }

    // The n largest rises (or falls) by amount, largest first.
    fun largestSegments(abschnitte: List<Abschnitt>, n: Int, anstieg: Boolean): List<Abschnitt> =
        abschnitte.filter { if (anstieg) it.summe >= 0.01 else it.summe <= -0.01 }
            .sortedBy { if (anstieg) -it.summe else it.summe }
            .take(n)

    // Result per key over all days, largest amount first.
    fun totalOf(tage: List<Tag>): List<Pair<String, Double>> {
        val m = HashMap<String, Double>()
        for (t in tage) for ((k, v) in t.je) m[k] = (m[k] ?: 0.0) + v
        return m.filterValues { abs(it) >= 0.01 }.entries.sortedByDescending { abs(it.value) }.map { it.key to it.value }
    }

    // Positions that carried a section: in the direction of its result, largest first.
    fun crashCauses(a: Abschnitt): List<Pair<String, Double>> {
        val vorzeichen = if (a.summe >= 0) 1.0 else -1.0
        return a.je.entries.sortedByDescending { it.value * vorzeichen }.map { it.key to it.value }
    }
}
