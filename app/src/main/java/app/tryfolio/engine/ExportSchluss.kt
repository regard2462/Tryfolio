package app.tryfolio.engine

import app.tryfolio.data.Candle

// [0.83] price series of the export: closing prices up to the last completed trading day, after that (if trading is still running or the
// trading day is not finished) the current price as its own point. The current price is not a closing price: it does not count in
// "hoechster" and "tiefster Schlusskurs" and not as the high for the distance to the 52-week high.
object ExportSchluss {
    private const val TAG_MS = 86_400_000L

    // a price counts as running for at most this long: if older, it cannot be the state of a trading day that is not yet finished
    private const val LAUFEND_MS = 18 * 3_600_000L

    // kerzen: all points of the series (the last is the current price if letzterAktuell applies)
    class Reihe(val kerzen: List<Candle>, val letzterAktuell: Boolean) {
        // closing prices only: without the current price
        val schluss: List<Candle> get() = if (letzterAktuell && kerzen.size > 1) kerzen.dropLast(1) else kerzen
    }

    // k: daily candles (oldest first), kurs: current price in trading currency, ms: exchange time of the price, zustand: session state of the
    // source (REGULAR, PRE, POST, CLOSED ...; empty = unknown), jetzt: time of the export.
    // Trading day finished (closing price): the exchange reports CLOSED or POSTPOST, or the price is older than 18 hours.
    // After hours (POST): the regular session is over, its close remains, the after-hours price follows as the current point.
    fun seriesOf(k: List<Candle>, kurs: Double?, ms: Long, zustand: String, jetzt: Long): Reihe {
        val letzte = k.lastOrNull() ?: return Reihe(k, false)
        if (kurs == null || !(kurs > 0.0) || ms <= 0L) return Reihe(k, false)
        val tagNeu = ms.floorDiv(TAG_MS)
        val tagLetzte = letzte.t.floorDiv(TAG_MS)
        if (tagNeu < tagLetzte) return Reihe(k, false)
        val z = zustand.uppercase()
        val veraltet = jetzt - ms > LAUFEND_MS
        val geschlossen = z == "CLOSED" || z == "POSTPOST" || veraltet
        val gleicherTag = tagNeu == tagLetzte
        if (kurs == letzte.close) return Reihe(k, gleicherTag && !geschlossen)
        if (gleicherTag && z == "POST" && !veraltet) return Reihe(k + letzte.copy(t = ms, close = kurs), true)
        val kerzen = if (gleicherTag) k.dropLast(1) + letzte.copy(close = kurs) else k + letzte.copy(t = ms, close = kurs)
        return Reihe(kerzen, !geschlossen)
    }

    // highest and lowest closing price with index in the list of closing prices; null without prices
    class Spanne(val hoch: Double, val iHoch: Int, val tief: Double, val iTief: Int)

    fun spreadOf(schluss: List<Double>): Spanne? {
        if (schluss.isEmpty()) return null
        val hoch = schluss.max()
        val tief = schluss.min()
        return Spanne(hoch, schluss.indexOf(hoch), tief, schluss.indexOf(tief))
    }

    // distance of the current price from the highest closing price as a fraction (negative = below); null without prices
    fun distanceToHigh(schluss: List<Double>, aktuell: Double): Double? {
        val hoch = schluss.maxOrNull()?.takeIf { it > 0.0 } ?: return null
        return if (aktuell > 0.0) aktuell / hoch - 1.0 else null
    }
}
