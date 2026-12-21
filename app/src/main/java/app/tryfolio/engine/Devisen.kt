package app.tryfolio.engine

import app.tryfolio.data.Quote
import app.tryfolio.market.EzbKurse

// Currencies in the practice portfolio (0.80): pairs against the euro (EURUSD=X and others) are traded as a cash holding. Buying means
// exchanging euros for foreign currency, selling means back. The holding is a normal position: key and symbol are the
// pair, qty is the amount in foreign currency, avgPrice the cost basis in EUR per unit of foreign currency. The rate per unit is
// 1 / nativePrice (EURUSD=X reports dollars per euro). The app is the counterparty, nothing goes to a broker.
object Devisen {

    // Pair against the euro in the form EUR???=X; EURUSD=X yes, USDJPY=X and EUREUR=X no
    fun isForexPair(symbol: String): Boolean = EzbKurse.pairOf(symbol)?.let { (basis, gegen) -> basis == "EUR" && gegen != "EUR" } == true

    // Foreign currency of the pair (USD for EURUSD=X), otherwise empty
    fun currencyOf(symbol: String): String = if (isForexPair(symbol)) EzbKurse.pairOf(symbol)!!.second else ""

    // Total spread in basis points per pair group (Suchgruppen.currencyGroup): major currencies tight as at brokers with
    // just under a pip, minor currencies wider, emerging markets and unknown currencies widest.
    const val SPANNE_HAUPT = 3.0
    const val SPANNE_NEBEN = 10.0
    const val SPANNE_SCHWELLEN = 40.0

    fun spreadBpsFor(symbol: String): Double = when (Suchgruppen.currencyGroup(symbol)) {
        "HAUPT" -> SPANNE_HAUPT
        "NEBEN" -> SPANNE_NEBEN
        else -> SPANNE_SCHWELLEN
    }

    // Series of the pair as value of the holding: euros per unit of foreign currency is 1 / rate, swap high and low.
    fun invertedCandles(kerzen: List<app.tryfolio.data.Candle>): List<app.tryfolio.data.Candle> =
        kerzen.filter { it.close > 0 && it.open > 0 && it.high > 0 && it.low > 0 }
            .map { app.tryfolio.data.Candle(it.t, 1.0 / it.open, 1.0 / it.low, 1.0 / it.high, 1.0 / it.close, it.volume) }

    // Euros per unit of foreign currency per rate (mid rate); 0 without a valid rate
    fun eurPerUnit(q: Quote?): Double {
        val n = q?.nativePrice ?: return 0.0
        return if (n.isFinite() && n > 0.0) 1.0 / n else 0.0
    }

    // Euros per unit of foreign currency at a point of the price series: the series is converted to euros at today's rate
    // (exchange rate of the day divided by today's rate), nativJetzt is today's exchange rate. Without both 0.
    fun unitValue(reihenWert: Double, nativJetzt: Double): Double {
        val k = reihenWert * nativJetzt
        return if (reihenWert.isFinite() && nativJetzt.isFinite() && k > 0.0) 1.0 / k else 0.0
    }

    // The same for the previous day's close; prevClose is already divided by today's rate (conversion to euros), so the
    // previous day's rate in foreign currency per euro is prevClose * nativePrice.
    fun eurPerUnitPrevious(q: Quote?): Double {
        val n = q?.nativePrice ?: return 0.0
        val p = q.prevClose * n
        return if (n > 0.0 && p.isFinite() && p > 0.0) 1.0 / p else 0.0
    }

    // Trading hours: Monday to Friday around the clock (Sunday from 22:00 UTC to Friday 22:00 UTC)
    fun openOnes(now: Long): Boolean {
        val t = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneOffset.UTC)
        return when (t.dayOfWeek) {
            java.time.DayOfWeek.SATURDAY -> false
            java.time.DayOfWeek.SUNDAY -> t.hour >= 22
            java.time.DayOfWeek.FRIDAY -> t.hour < 22
            else -> true
        }
    }
}
