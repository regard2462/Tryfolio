package app.tryfolio

import app.tryfolio.engine.Derivatives
import app.tryfolio.engine.Optionsanalyse
import app.tryfolio.engine.Optionsrechner
import app.tryfolio.engine.OptionsrechnerPlan
import app.tryfolio.engine.StillhalterDepot
import app.tryfolio.engine.Trading
import app.tryfolio.i18n.I18n
import app.tryfolio.i18n.S
import app.tryfolio.ui.Fmt

// Roll a sold put (0.78): buy back the position completely (ask price) and sell the same number of the contract anew
// to open (bid price), with the same checks as buyback and opening individually. If a
// step fails, nothing is booked. spot: price of the underlying from the option chain at which the new price applies.
fun AppState.rollOption(key: String, neu: Optionsanalyse.Kontrakt, spot: Double): Boolean {
    val pos = account.value.positions.firstOrNull { it.key == key && it.verkauft }
    val alt = pos?.derivative
    if (pos == null || alt == null) { showToast(S.error("NOT_IN_DEPOT", "")); return false }
    val jetzt = System.currentTimeMillis()
    if (!Trading.isQuoteFresh(quotes.value[pos.symbol], jetzt)) { showToast(S.refreshFirst); return false }
    if (!marketOpen(pos.symbol, alt)) { showToast(S.marketClosedOrders); return false }
    val stueck = -pos.qty
    val gruppe = OptionsrechnerPlan.groupFor(jetzt)
    val teil = OptionsrechnerPlan.Teil(Optionsrechner.Art.PUT, -stueck.toInt(), neu.strike, neu.verfall, neu.iv, neu.mitte)
    val schein = OptionsrechnerPlan.warrantFrom(pos.symbol, alt.underlyingName, alt.ccy, teil, jetzt, spot, gruppe)
    registerDerivatives(listOf(alt, schein))
    val kauf = Trading.tradePrice(pos.symbol, alt, quotes.value, jetzt, spread, true, riskFree)
    val verkauf = Trading.tradePrice(pos.symbol, schein, quotes.value, jetzt, spread, false, riskFree)
    val fx = quotes.value[pos.symbol]?.fx ?: 1.0
    val freibetrag = settingsFlow.value.allowance
    var msg = ""
    var ok = false
    store.update { acc ->
        val zurueck = StillhalterDepot.buyBackOption(acc, key, stueck, kauf, jetzt, allowance = freibetrag)
        val r = if (!zurueck.ok) zurueck else StillhalterDepot.openStrategy(
            zurueck.account, listOf(StillhalterDepot.Bein(schein.id, Derivatives.label(schein, I18n.locale), pos.symbol, -stueck, schein, verkauf)),
            gruppe, fx, jetzt, allowance = freibetrag,
        )
        ok = r.ok
        msg = r.error?.let { S.error(it, if (r.extra != 0.0) Fmt.parseEuroAmount(r.extra) else "") } ?: S.rhGerollt
        if (r.ok) r.account else acc
    }
    showToast(msg)
    return ok
}
