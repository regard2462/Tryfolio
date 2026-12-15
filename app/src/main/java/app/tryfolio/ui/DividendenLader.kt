package app.tryfolio.ui

import app.tryfolio.AppState
import app.tryfolio.engine.PortfolioTools

// Ausschuettungen eines Bestands fuer die erwarteten Dividenden (Dividendenkalender, Handelskalender): die Ex-Tage der
// letzten zwei Jahre und, wo das Profil sie nennt, der naechste angekuendigte Ex-Tag und Zahltag.
internal suspend fun dividendenQuelle(state: AppState, key: String, name: String, symbol: String, qty: Double): PortfolioTools.DividendSource {
    val events = app.tryfolio.market.ohneAbbruch { state.dividendenPrognose(symbol) }.getOrNull().orEmpty()
    val profil = app.tryfolio.market.ohneAbbruch { state.profileFor(symbol) }.getOrNull()
    return PortfolioTools.DividendSource(
        key, name, qty, events.map { it.exDate to it.amount },
        exAngekuendigt = profil?.exDividendDate ?: 0L, zahlungAngekuendigt = profil?.dividendDate ?: 0L,
    )
}
