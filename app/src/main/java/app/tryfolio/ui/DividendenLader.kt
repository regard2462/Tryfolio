package app.tryfolio.ui

import app.tryfolio.AppState
import app.tryfolio.engine.PortfolioTools

// Distributions of a holding for the expected dividends (dividend calendar, trading calendar): the ex-dates of the
// last two years and, where the profile names it, the next announced ex-date and payment date.
internal suspend fun dividendSource(state: AppState, key: String, name: String, symbol: String, qty: Double): PortfolioTools.DividendSource {
    val events = app.tryfolio.market.rethrowCancellation { state.dividendForecast(symbol) }.getOrNull().orEmpty()
    val profil = app.tryfolio.market.rethrowCancellation { state.profileFor(symbol) }.getOrNull()
    return PortfolioTools.DividendSource(
        key, name, qty, events.map { it.exDate to it.amount },
        exAngekuendigt = profil?.exDividendDate ?: 0L, zahlungAngekuendigt = profil?.dividendDate ?: 0L,
    )
}
