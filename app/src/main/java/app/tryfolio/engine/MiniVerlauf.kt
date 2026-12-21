package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Series

// Mini daily chart of a watchlist's tile view (0.89): prepares the daily series as points in the unit square.
// x runs from 0 (left) to 1 (right), y from 0 (top, highest price) to 1 (bottom). vortagY is the height of the previous day's close
// (null if it is unknown or far outside the course, so that the line does not compress it). steigend: last price against
// the previous close, without the close against the first price of the series.
object MiniVerlauf {
    class Daten(val punkte: List<Pair<Float, Float>>, val vortagY: Float?, val steigend: Boolean?)

    const val MAX_PUNKTE = 60

    // The previous close only enters the value range (and the dotted line only appears) if its distance to the nearest
    // daily value is at most this much of the daily range, on rises as well as on crashes. Otherwise the course uses the full height.
    const val VORTAG_ABSTAND = 0.5

    // Distance from which a gap between two prices separates a new trading day
    private const val TAGESLUECKE_MS = 8L * 3_600_000L

    fun prepareSparkline(serie: Series, vortagSchluss: Double): Daten? {
        val alle = serie.candles.filter { it.close.isFinite() && it.close > 0 }
        if (alle.size < 2) return null
        val tag = lastDayOfMonthIndex(alle)
        if (tag.size < 2) return null
        val benutztFenster = serie.fensterPasst && serie.dayEnd > serie.dayStart && tag.first().t >= serie.dayStart && tag.last().t <= serie.dayEnd
        val x0 = if (benutztFenster) serie.dayStart else tag.first().t
        val x1 = if (benutztFenster) serie.dayEnd else tag.last().t
        if (x1 <= x0) return null
        val duenn = downsample(tag)
        val kurse = duenn.map { it.close }
        val lo = kurse.min()
        val hi = kurse.max()
        val vortag = vortagSchluss.takeIf { it.isFinite() && it > 0 }
        val spanne = maxOf(hi - lo, hi * 0.005)
        val vortagImBild = vortag != null && vortag >= lo - spanne * VORTAG_ABSTAND && vortag <= hi + spanne * VORTAG_ABSTAND
        val unten = if (vortagImBild) minOf(lo, vortag!!) else lo
        val oben = if (vortagImBild) maxOf(hi, vortag!!) else hi
        val hoehe = if (oben - unten > 0.0) oben - unten else 1.0
        fun y(v: Double) = (1.0 - (v - unten) / hoehe).toFloat()
        val punkte = duenn.map { ((it.t - x0).toDouble() / (x1 - x0)).toFloat().coerceIn(0f, 1f) to y(it.close) }
        val letzter = tag.last().close
        val bezug = vortag ?: tag.first().close
        val steigend = when {
            letzter > bezug -> true
            letzter < bezug -> false
            else -> null
        }
        return Daten(punkte, if (vortagImBild) y(vortag!!) else null, steigend)
    }

    // The candles of the last trading day: backwards up to the first large gap
    internal fun lastDayOfMonthIndex(kerzen: List<Candle>): List<Candle> {
        var start = kerzen.size - 1
        while (start > 0 && kerzen[start].t - kerzen[start - 1].t < TAGESLUECKE_MS) start--
        return kerzen.subList(start, kerzen.size)
    }

    // At most MAX_PUNKTE points: groups of consecutive candles are averaged (time and price), then a mean of
    // three neighbors smooths the line slightly. First and last point stay the real prices, so that start and end point are correct.
    internal fun downsample(k: List<Candle>): List<Candle> {
        val gruppiert = if (k.size <= MAX_PUNKTE) k else List(MAX_PUNKTE) { i ->
            val von = (i.toLong() * k.size / MAX_PUNKTE).toInt()
            val bis = ((i + 1).toLong() * k.size / MAX_PUNKTE).toInt().coerceAtLeast(von + 1)
            val g = k.subList(von, bis)
            Candle(g.map { it.t }.average().toLong(), 0.0, 0.0, 0.0, g.map { it.close }.average())
        }.let { it.dropLast(1) + k.last() }.let { listOf(k.first()) + it.drop(1) }
        if (gruppiert.size < 3) return gruppiert
        return gruppiert.mapIndexed { i, c ->
            if (i == 0 || i == gruppiert.lastIndex) c
            else c.copy(close = (gruppiert[i - 1].close + c.close + gruppiert[i + 1].close) / 3)
        }
    }
}
