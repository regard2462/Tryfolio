package app.tryfolio

import app.tryfolio.data.Range
import app.tryfolio.engine.BewegungsDeutung
import app.tryfolio.engine.Tagesrueckblick
import kotlin.math.abs

// Multiple of the usual daily volatility (BewegungsDeutung.sigma) for the strongest movements in the portfolio, from the daily closes of the
// last six months. The last candle is that of the day and does not count toward the usual volatility. Without enough data the value is missing.
internal suspend fun AppState.rueckblickSigmen(positionen: List<Tagesrueckblick.Position>): Map<String, Double> {
    val aus = HashMap<String, Double>()
    val staerkste = positionen.filter { abs(it.prozent) >= Tagesrueckblick.MIN_PROZENT && it.wert > 0 }
        .sortedByDescending { abs(it.aenderung) }.take(Tagesrueckblick.BEWEGUNGEN)
    for (p in staerkste) {
        val schluesse = runCatching { market.candles(p.symbol, Range.M6) }.getOrDefault(emptyList()).map { it.close }.filter { it > 0.0 }
        val s = BewegungsDeutung.sigma(p.prozent, BewegungsDeutung.veraenderungen(schluesse.dropLast(1))) ?: continue
        aus[p.symbol] = s
    }
    return aus
}
