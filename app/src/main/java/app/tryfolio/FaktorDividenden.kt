package app.tryfolio

// Payments of a security for the dividend grades: ex-date in milliseconds and amount per share, all payments since the start of the listing
// in the trading currency (the grades only compute with ratios). Weekly grid of the candles: the same dates with less data.
internal suspend fun AppState.faktorZahlungen(symbol: String): List<Pair<Long, Double>> =
    market.gesamtDividendenNativ(symbol, "1wk").map { it.exDate to it.amount }
