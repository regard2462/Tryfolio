package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Range

// Small history charts in Maerkte (Markets): how many points are needed for a line, which price resolution suits
// which period, how posts are counted into buckets and how a price is related to the previous day's close.
// Purely computational, without network.
object Verlaufsdarstellung {

    // Below this number of points a line is none; then there are bars, one per point.
    const val MIN_LINIE = 10

    enum class Art { LINIE, BALKEN, KEINE }

    fun kindFor(punkte: Int): Art = when {
        punkte >= MIN_LINIE -> Art.LINIE
        punkte >= 1 -> Art.BALKEN
        else -> Art.KEINE
    }

    private const val STUNDE = 3_600_000L
    private const val TAG = 24 * STUNDE

    // Price resolution per period in days: day in 2-minute steps, week in 15 minutes, month in 30 minutes, longer
    // daily (see Range).
    fun rangeForDays(tage: Int): Range = when {
        tage <= 1 -> Range.D1
        tage <= 7 -> Range.W1
        tage <= 31 -> Range.M1
        tage <= 92 -> Range.M3
        tage <= 183 -> Range.M6
        else -> Range.Y1
    }

    // Width of a bucket for counts: hourly for the day, six-hourly for the week, otherwise daily.
    fun bucketWidth(tage: Int): Long = when {
        tage <= 1 -> STUNDE
        tage <= 7 -> 6 * STUNDE
        else -> TAG
    }

    // Number of buckets for the period
    fun bucketCount(tage: Int): Int = ((tage * TAG) / bucketWidth(tage)).toInt()

    // Counts zeiten (milliseconds) into anzahl buckets of width breite, the last ends at ende; oldest bucket first.
    // Times outside are dropped.
    fun bucketIndices(zeiten: List<Long>, ende: Long, anzahl: Int, breite: Long): List<Int> {
        val aus = IntArray(anzahl)
        val start = ende - anzahl * breite
        for (t in zeiten) {
            if (t < start || t >= ende) continue
            aus[((t - start) / breite).toInt().coerceIn(0, anzahl - 1)]++
        }
        return aus.toList()
    }

    // Round starting amount for "Aus ... waeren" (... would have turned into) in the display currency: 1,000, for currencies with a small value per unit
    // (more than 20 units per euro, e.g. yen) 100,000. Without a rate 1,000.
    fun startAmount(jeEuro: Double): Double = if (jeEuro.isFinite() && jeEuro > 20.0) 100_000.0 else 1000.0

    // Price as the value of an amount (start) invested at the reference price: oldest candle first, only the period from
    // ab (milliseconds). bezug null: the first candle of the period. Empty without candles in the period.
    fun historyOf(kerzen: List<Candle>, ab: Long, bezug: Double?, start: Double = 1000.0): List<Pair<Long, Double>> {
        val k = kerzen.filter { it.close.isFinite() && it.close > 0 && it.t >= ab }.sortedBy { it.t }
        if (k.isEmpty()) return emptyList()
        val basis = bezug?.takeIf { it.isFinite() && it > 0 } ?: k.first().close
        return k.map { it.t to it.close / basis * start }
    }

    // Previous day's close in the currency of the daily candles of the intraday series: ratio of the last two daily closes
    // (daily, same source) transferred to the last price of the intraday series. Null without two daily closes.
    fun previousDayClose(taeglich: List<Candle>, letzterKurs: Double): Double? {
        val k = taeglich.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }
        if (k.size < 2 || !letzterKurs.isFinite() || letzterKurs <= 0) return null
        return letzterKurs * k[k.size - 2].close / k.last().close
    }

    // Bucket into which the time t falls (buckets from start, each breite milliseconds, n of them); null outside.
    fun bucketOf(t: Long, start: Long, breite: Long, n: Int): Int? =
        if (t < start || breite <= 0 || t >= start + n * breite) null else ((t - start) / breite).toInt()

    // Index of the point closest to t; null for an empty list.
    fun nextOne(zeiten: List<Long>, t: Long): Int? = zeiten.indices.minByOrNull { kotlin.math.abs(zeiten[it] - t) }

    // Start of the period in milliseconds: for the day the start of the latest trading session of the series, otherwise days before the
    // last point.
    fun startOf(kerzen: List<Candle>, tage: Int): Long {
        val letzte = kerzen.maxOfOrNull { it.t } ?: return 0L
        if (tage > 1) return letzte - tage * TAG
        // Session: all candles that are no more than ten hours before the latest and have no gap of over six hours
        val t = kerzen.map { it.t }.sortedDescending()
        var ab = t.first()
        for (i in 1 until t.size) { if (ab - t[i] > 6 * STUNDE) break; ab = t[i] }
        return ab
    }
}
