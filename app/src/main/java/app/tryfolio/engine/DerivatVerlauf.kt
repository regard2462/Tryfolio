package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Derivative
import app.tryfolio.data.isFactor
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max

// Price history of a leveraged product from the history of the underlying, also for knocked-out products and factor products.
object DerivatVerlauf {

    // Knock-out or warrant. For a knocked-out product the line ends with a point at the knock-out
    // with the residual value, later prices are dropped.
    fun valuedCandles(d: Derivative, candles: List<Candle>, fx: Double, rate: Double): List<Candle> {
        if (!d.isKnockedOut) return candles.map { c -> pointOf(c.t, Pricing.price(d, c.close, c.t, fx, rate)) }
        val lebend = d.copy(knockedOutAt = 0L)
        val davor = candles.filter { it.t < d.knockedOutAt }.map { c -> pointOf(c.t, Pricing.price(lebend, c.close, c.t, fx, rate)) }
        if (davor.isEmpty()) return emptyList()
        return davor + pointOf(d.knockedOutAt, kotlin.math.max(Pricing.KO_RESIDUAL, d.restwert))
    }

    // Factor certificate, computed backwards from today's price. The factor acts on the return of the underlying
    // since the previous day's close, at every day change the financing acts as in Pricing.rollFactor.
    // A daily loss of 85 % or more counts as a reset with 15 % residual value. If vortagesschluss is missing, the
    // first day starts at its first price. With daily and weekly candles each candle counts as one day.
    fun factorOf(d: Derivative, candles: List<Candle>, heute: Double, zone: ZoneId, vortagesschluss: Double = 0.0, rate: Double = Pricing.RATE): List<Candle> {
        if (!d.kind.isFactor || candles.isEmpty() || d.factor == 0.0) return emptyList()
        val f = d.factor
        val kosten = Pricing.dailyFinancing(f, rate)
        fun dayOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        val tage = ArrayList<List<Candle>>()
        var aktuell = ArrayList<Candle>()
        var aktuellerTag: LocalDate? = null
        for (c in candles) {
            val t = dayOf(c.t)
            if (aktuellerTag != null && t != aktuellerTag) { tage += aktuell; aktuell = ArrayList() }
            aktuellerTag = t
            aktuell += c
        }
        tage += aktuell
        // The reference is the previous day's close, for the first day vortagesschluss.
        val bezug = DoubleArray(tage.size) { k ->
            if (k > 0) tage[k - 1].last().close else if (vortagesschluss > 0) vortagesschluss else tage[0].first().close
        }
        fun leverageOf(kurs: Double, ref: Double): Double = Pricing.leverageOf(f, kurs / ref - 1.0)
        // State at the end of each day: V_end(k) = V_end(k-1) * Kosten * Hebel(Schluss_k)
        val ende = DoubleArray(tage.size)
        val letzterTag = tage.lastIndex
        val startWert = heute.takeIf { it > 0 } ?: 1.0
        // Start value such that the last price gives exactly today's price.
        var vorher = startWert / ((if (letzterTag > 0) kosten else 1.0) * leverageOf(tage[letzterTag].last().close, bezug[letzterTag]))
        ende[letzterTag] = startWert
        for (k in letzterTag - 1 downTo 0) {
            ende[k] = vorher
            // On the first day only the leverage acts on its movement, no financing.
            vorher = if (k > 0) vorher / (kosten * leverageOf(tage[k].last().close, bezug[k])) else vorher / leverageOf(tage[0].last().close, bezug[0])
        }
        val out = ArrayList<Candle>(candles.size)
        for (k in tage.indices) {
            val basis = (if (k == 0) vorher else ende[k - 1]) * (if (k > 0) kosten else 1.0)
            for (c in tage[k]) out += pointOf(c.t, max(Pricing.MIN_PRICE, basis * leverageOf(c.close, bezug[k])))
        }
        return out
    }

    private fun pointOf(t: Long, p: Double) = Candle(t, p, p, p, p)
}
