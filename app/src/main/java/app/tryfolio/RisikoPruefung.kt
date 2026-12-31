package app.tryfolio

import app.tryfolio.engine.Risikoregeln

// Warnings of the own risk rules for a purchase (0.78): price and share count of the order, stop and target in euros
// (0 = not set). Daily loss and number of trades come from today's bookings.
fun AppState.riskWarnings(kurs: Double, stueck: Double, stopp: Double, ziel: Double): List<Risikoregeln.Befund> {
    val konto = account.value
    if (!konto.depotRegeln.risikoAktiv) return emptyList()
    val v = valuation.value
    val tag = Risikoregeln.todaysTradeStats(konto.transactions, System.currentTimeMillis())
    return Risikoregeln.checkPurchase(konto.depotRegeln, v.securities + v.cash, kurs, stueck, stopp, ziel, tag)
}
