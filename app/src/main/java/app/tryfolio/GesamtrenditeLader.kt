package app.tryfolio

import app.tryfolio.data.Candle
import app.tryfolio.engine.Gesamtrendite
import app.tryfolio.engine.Kaufkraft
import app.tryfolio.market.Symbols

// Long total return of a security (since the start of its listing, dividends reinvested on the ex-date) with the trading currency, for
// drawdown and rolling returns in the metric comparison. The prices are in trading currency, so the returns are those
// of the currency in which the security is listed. Without long history the series of the last ten years applies (without conversion to trading currency,
// but with the same return, because only a fixed factor lies in between).
internal class LangeGesamtreihe(val kerzen: List<Candle>, val waehrung: String?)

// Fetch paths of the view; the screenshot tests set substitutes without network
internal object Gesamtreihen {
    var reihe: suspend (AppState, String) -> LangeGesamtreihe = { s, sym -> s.fetchLongTotalReturn(sym) }
    var preiseUsa: suspend (AppState) -> List<Kaufkraft.Monat> = { it.usConsumerPrices() }
    var preiseEuro: suspend (AppState) -> List<Kaufkraft.Monat> = { it.euroConsumerPrices() }
}

internal suspend fun AppState.fetchLongTotalReturn(symbol: String): LangeGesamtreihe {
    val waehrung = runCatching { market.tradingCurrency(symbol) }.getOrNull()
    val roh = totalReturnHistory(symbol)
    if (roh.size < 300) return LangeGesamtreihe(dailyTotalReturn(symbol), waehrung)
    val divs = if (Gesamtrendite.paysDividends(Symbols.typeOf(symbol))) {
        runCatching { market.fullDividendsNative(symbol) }.getOrDefault(emptyList()).map { it.exDate to it.amount }
    } else emptyList()
    return LangeGesamtreihe(Gesamtrendite.seriesOf(roh, divs), waehrung)
}
