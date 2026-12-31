package app.tryfolio.market

// [Chart fallback 0.73] Previous close from Yahoo's chart answer (range=5d, interval=1d). The candle of the current day
// often has no close yet (null); it does not count. What matters is the day of the last candle with a close compared with the day
// of the market time (in the exchange's time, gmtoffset): if the last candle is on the day of the price, it is the current
// or last trading day and the previous day is the candle before it; if it is earlier, it is itself the previous day. With only one candle
// chartPreviousClose applies, which is then the true previous close.
object ChartVortag {
    fun priorDayClose(
        zeiten: List<Long>?, schluesse: List<Double?>?, marktzeit: Long?, versatz: Long?,
        previousClose: Double?, chartPreviousClose: Double?, preis: Double,
    ): Double {
        previousClose?.takeIf { it > 0.0 }?.let { return it }
        val basis = chartPreviousClose?.takeIf { it > 0.0 } ?: preis
        val reihe = ArrayList<Pair<Long, Double>>()
        if (schluesse != null) for (i in schluesse.indices) {
            val c = schluesse[i]?.takeIf { it > 0.0 } ?: continue
            reihe += (zeiten?.getOrNull(i) ?: continue) to c
        }
        if (reihe.isEmpty()) return basis
        if (marktzeit == null || marktzeit <= 0L) return if (reihe.size >= 2) reihe[reihe.size - 2].second else basis
        val off = versatz ?: 0L
        fun dayOf(t: Long) = (t + off).floorDiv(86_400L)
        val letzte = reihe.last()
        return if (dayOf(letzte.first) >= dayOf(marktzeit)) {
            if (reihe.size >= 2) reihe[reihe.size - 2].second else basis
        } else letzte.second
    }
}
