package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Quote

// Never output a non-converted price in a foreign currency as EUR.
object ExchangeRates {
    fun rate(currency: String, rates: Map<String, Double>): Double? {
        val value = when (currency) {
            "EUR" -> 1.0
            "GBp", "GBX" -> rates["GBP"]?.times(100)
            // US cents: Yahoo quotes some agricultural futures in USX
            "USd", "USX" -> rates["USD"]?.times(100)
            // Tel Aviv quotes in agorot, Johannesburg in cents
            "ILA" -> rates["ILS"]?.times(100)
            "ZAc", "ZAC" -> rates["ZAR"]?.times(100)
            else -> rates[currency]
        }
        return value?.takeIf { it.isFinite() && it > 0 }
    }

    // Main currency of a pence listing. Yahoo gives the market capitalization in the main currency (pound, shekel, rand),
    // even if the price is in pence, agorot or cents (SHEL.L: price 3701 GBp, market cap 209.6 bn GBP at 5.66 bn shares).
    fun majorCurrency(currency: String): String = when (currency) {
        "GBp", "GBX" -> "GBP"
        "USd", "USX" -> "USD"
        "ILA" -> "ILS"
        "ZAc", "ZAC" -> "ZAR"
        else -> currency
    }

    // Currency whose pair EUR<Waehrung>=X carries the rate: pence and US cents count as pound and dollar; null for EUR.
    fun baseCurrencyOf(currency: String): String? = if (currency.isEmpty() || currency == "EUR") null else majorCurrency(currency)

    // Bring candles that were converted to euros at today's rate (units per euro: heute) to the exchange rate of the respective
    // day. verlauf: daily closing prices of the pair EUR<Waehrung>=X, ascending. A candle takes the close of the
    // last daily candle up to its time (before the start of the series the first one); from the start of the last one the
    // current rate applies. Without history the candles stay unchanged.
    fun withDailyRate(kerzen: List<Candle>, heute: Double, verlauf: List<Candle>): List<Candle> {
        if (kerzen.isEmpty() || verlauf.size < 2 || !heute.isFinite() || heute <= 0.0) return kerzen
        var i = 0
        return kerzen.map { c ->
            while (i + 1 < verlauf.size && verlauf[i + 1].t <= c.t) i++
            val kurs = verlauf[i].close
            val faktor = if (c.t >= verlauf.last().t || !kurs.isFinite() || kurs <= 0.0) 1.0 else heute / kurs
            if (faktor == 1.0) c else c.copy(open = c.open * faktor, high = c.high * faktor, low = c.low * faktor, close = c.close * faktor)
        }
    }

    // Exchange rate for amounts that Yahoo reports in the main currency (market capitalization), not in the price unit.
    fun majorRate(currency: String, rates: Map<String, Double>): Double? = rate(majorCurrency(currency), rates)

    // Market capitalization of a listing already converted to EUR back into the listing's main currency (price and financial statements are there);
    // without an exchange rate null, so that it is not checked against the price in another currency (Novo B: 165 bn EUR against 281 DKK)
    fun nativeMarketValue(q: Quote?, rates: Map<String, Double>): Double? {
        val mc = q?.marketCap?.takeIf { it.isFinite() && it > 0 } ?: return null
        val r = majorRate(q.nativeCurrency, rates) ?: return null
        return mc * r
    }

    fun toEur(q: Quote, rates: Map<String, Double>): Quote? {
        val rate = rate(q.nativeCurrency, rates) ?: return null
        if (!q.price.isFinite() || q.price <= 0) return null
        val rateCap = majorRate(q.nativeCurrency, rates) ?: rate
        return q.copy(
            price = q.price / rate, prevClose = q.prevClose / rate,
            open = q.open / rate, dayHigh = q.dayHigh / rate, dayLow = q.dayLow / rate,
            weekHigh52 = q.weekHigh52 / rate, weekLow52 = q.weekLow52 / rate,
            marketCap = q.marketCap / rateCap, currency = "EUR", nativePrice = q.price,
        )
    }
}
