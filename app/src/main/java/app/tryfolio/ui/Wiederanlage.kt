package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tryfolio.AppState
import app.tryfolio.data.AssetType
import app.tryfolio.i18n.S
import app.tryfolio.market.Symbols

// Reinvesting dividends (since 5.92).

// Whether a security's dividends can be reinvested: stocks and ETFs.
@Composable
fun isReinvestmentPossible(state: AppState, symbol: String? = null): Boolean {
    if (symbol == null) return true
    val typ = Symbols.typeOf(symbol)
    // An accumulating ETF distributes nothing, there is nothing to invest
    if (typ == AssetType.ETF && app.tryfolio.engine.Runde10a.isAccumulatingFund(Symbols.find(symbol)?.name.orEmpty())) return false
    return typ == AssetType.STOCK || typ == AssetType.ETF
}

// Switch in the savings plan (create and manage). Without an own choice the setting in the profile applies; every
// tap sets an own choice for this security.
@Composable
fun ReinvestmentRow(state: AppState, symbol: String) {
    if (!isReinvestmentPossible(state, symbol)) return
    val account by state.account.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val eigene = account.wiederanlage[symbol]
    ToggleRow(S.wlZeile, eigene ?: settings.divWiederanlage, hint = if (eigene == null) S.wlWieEinstellung else S.wlEigeneWahl) {
        state.setReinvest(symbol, it)
    }
}

// The choice is not saved, the caller only does that when creating the savings plan.
@Composable
fun ReinvestmentRow(state: AppState, symbol: String, gewaehlt: Boolean?, onChange: (Boolean) -> Unit) {
    if (!isReinvestmentPossible(state, symbol)) return
    val account by state.account.collectAsStateWithLifecycle()
    val settings by state.settingsFlow.collectAsStateWithLifecycle()
    val eigene = account.wiederanlage[symbol]
    // Preselection: saved own choice, otherwise the setting in the profile
    ToggleRow(S.wlZeile, gewaehlt ?: eigene ?: settings.divWiederanlage,
        hint = if (gewaehlt == null && eigene == null) S.wlWieEinstellung else S.wlEigeneWahl) { onChange(it) }
}
