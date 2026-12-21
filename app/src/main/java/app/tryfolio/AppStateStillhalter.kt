package app.tryfolio

import app.tryfolio.data.Account
import app.tryfolio.engine.StillhalterDepot
import app.tryfolio.engine.TradeResult
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt

// Sold options and strategies from the options calculator (0.77): opening, preview, buyback and closing of a
// group, with the same checks, trading hours and spreads as a single trade.

private fun tradeErrorText(code: String?, extra: Double): String? = code?.let { S.error(it, if (extra != 0.0) Fmt.parseEuroAmount(extra) else "") }

// Open a strategy in one go: bought parts at the ask price, sold options at the bid price. If cover or
// cash is missing, nothing is booked (StillhalterDepot.eroeffnen).
fun AppState.createStrategy(teile: List<AppState.KaufTeil>, gruppe: String): Boolean {
    val jetzt = System.currentTimeMillis()
    for (t in teile) {
        if (!Trading.isQuoteFresh(quotes.value[t.symbol], jetzt)) { showToast(S.refreshFirst); return false }
        if (!marketOpen(t.symbol, t.derivative)) { showToast(S.marketClosedOrders); return false }
    }
    registerDerivatives(teile.mapNotNull { it.derivative })
    var msg = ""
    var ok = false
    store.update { acc ->
        val r = computeStrategy(acc, teile, gruppe, jetzt)
        ok = r.ok
        msg = tradeErrorText(r.error, r.extra) ?: S.orGekauft
        r.account
    }
    showToast(msg)
    return ok
}

// The same calculation without booking, for the preview in the sheet: commitment, bought stocks, missing cover.
fun AppState.previewStrategy(teile: List<AppState.KaufTeil>, gruppe: String): TradeResult =
    computeStrategy(account.value, teile, gruppe, System.currentTimeMillis())

private fun AppState.computeStrategy(acc: Account, teile: List<AppState.KaufTeil>, gruppe: String, jetzt: Long): TradeResult {
    val beine = teile.map { t ->
        StillhalterDepot.Bein(t.key, t.name, t.symbol, t.qty, t.derivative,
            Trading.tradePrice(t.symbol, t.derivative, quotes.value, jetzt, spread, t.qty > 0, riskFree))
    }
    val fx = quotes.value[teile.firstOrNull()?.symbol.orEmpty()]?.fx ?: 1.0
    return StillhalterDepot.openStrategy(acc, beine, gruppe, fx, jetzt, allowance = settingsFlow.value.allowance)
}

// Buy back a sold option completely, at the ask price and at the trading hours as for a purchase.
fun AppState.buyBackOption(key: String): Boolean {
    val pos = account.value.positions.firstOrNull { it.key == key && it.verkauft } ?: run {
        showToast(S.error("NOT_IN_DEPOT", "")); return false
    }
    val jetzt = System.currentTimeMillis()
    if (!Trading.isQuoteFresh(quotes.value[pos.symbol], jetzt)) { showToast(S.refreshFirst); return false }
    if (!marketOpen(pos.symbol, pos.derivative)) { showToast(S.marketClosedOrders); return false }
    val preis = Trading.tradePrice(pos.symbol, pos.derivative, quotes.value, jetzt, spread, true, riskFree)
    registerDerivatives(listOfNotNull(pos.derivative))
    var msg = ""
    var ok = false
    store.update { acc ->
        val r = StillhalterDepot.buyBackOption(acc, key, -pos.qty, preis, jetzt, allowance = settingsFlow.value.allowance)
        ok = r.ok
        msg = tradeErrorText(r.error, r.extra) ?: S.shBuybackDone(Fmt.qty(-pos.qty), Fmt.priceEuro(preis))
        r.account
    }
    showToast(msg)
    return ok
}

// Close all legs of a group in one go: sold ones at the ask price, bought ones at the bid price.
fun AppState.closeGroup(gruppe: String): Boolean {
    val beine = StillhalterDepot.groupFor(account.value, gruppe)
    if (beine.isEmpty()) { showToast(S.error("NOT_IN_DEPOT", "")); return false }
    val jetzt = System.currentTimeMillis()
    for (p in beine) {
        if (!Trading.isQuoteFresh(quotes.value[p.symbol], jetzt)) { showToast(S.refreshFirst); return false }
        if (!marketOpen(p.symbol, p.derivative)) { showToast(S.marketClosedOrders); return false }
    }
    registerDerivatives(beine.mapNotNull { it.derivative })
    var msg = ""
    var ok = false
    store.update { acc ->
        val r = StillhalterDepot.closeGroup(acc, gruppe, { p ->
            Trading.tradePrice(p.symbol, p.derivative, quotes.value, jetzt, spread, p.verkauft, riskFree)
        }, jetzt, allowance = settingsFlow.value.allowance)
        ok = r.ok
        msg = tradeErrorText(r.error, r.extra) ?: S.shGruppeGeschlossen
        r.account
    }
    showToast(msg)
    return ok
}
