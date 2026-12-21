package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.data.Lot
import app.tryfolio.data.Position
import app.tryfolio.market.Portfolioverlauf
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

// [0.90] Purchase value in the display currency at the exchange rate of the purchase day.
// The app books in euros: avgPrice and lots are in euros at the rate of the purchase. If the app shows a different currency, it previously
// used today's rate for the purchase value too. Then the currency effect is missing from the result: a euro stock, bought at
// 1.05 dollars per euro and today at 1.15 dollars per euro, showed 0 percent in dollars, although the dollar value has risen.
// Here: purchase value in display currency = sum (units x euro purchase price x rate on the purchase day). Separately per purchase (lot), rate on the
// purchase day or last trading day before. If trading and display currency are the same, this gives exactly the purchase price in that currency.
// So that all displays (portfolio list, position, sum, widgets) keep calculating in euros without rework and are converted with today's rate,
// faktor returns the quotient of the rate on the purchase day by the rate today: purchase value in euros times faktor, then times today's rate,
// gives the purchase value in the display currency. If the history is missing (offline, not yet loaded), the factor is 1 (today's rate).
object KaufTagKurs {
    // Display currency and its rate per euro (today); the UI sets them. Euro and default: no intervention.
    @Volatile var anzeige: () -> Pair<String, Double> = { "EUR" to 1.0 }

    // Daily closing rates per currency (units per euro), day since 1970 -> rate
    @Volatile private var reihen: Map<String, TreeMap<Long, Double>> = emptyMap()
    private val zwischen = ConcurrentHashMap<String, Double>()

    // State of the history; the UI reads it along so that displays recalculate after loading.
    @Volatile var stand: Int = 0
        private set

    fun hasEntry(waehrung: String): Boolean = reihen[waehrung]?.isNotEmpty() == true

    // Remember the history of the pair EUR<waehrung>=X (ascending); empty or too short is not remembered.
    fun setTo(waehrung: String, verlauf: List<Candle>) {
        val karte = tradingDayMap(verlauf)
        if (karte.isEmpty()) return
        reihen = reihen + (waehrung to karte)
        zwischen.clear()
        stand++
    }

    // [0.90] Trading day of a daily candle. Yahoo stamps daily currency candles at 00:00 London time, in summer therefore 23:00 UTC of the
    // previous day (candle stamped 20.07. 23:00 UTC = trading day 21.07.); in winter 00:00 UTC. Simply taking the UTC date assigns
    // the rate to the previous day in summer, and a purchase on Monday gets Tuesday's rate. Everything from 21:00 UTC belongs to the
    // next day (also exchanges ahead of UTC such as Sydney); otherwise the UTC date stays.
    private const val TAGESBEGINN_VERSCHIEBUNG_MS = 3 * 3_600_000L
    fun tradingDay(t: Long): Long = Portfolioverlauf.dayOf(t + TAGESBEGINN_VERSCHIEBUNG_MS)

    fun tradingDayMap(kerzen: List<Candle>): TreeMap<Long, Double> = TreeMap<Long, Double>().apply {
        kerzen.sortedBy { it.t }.forEach { if (it.close.isFinite() && it.close > 0) put(tradingDay(it.t), it.close) }
    }

    // [0.90] Currency candles with the stamp set to their trading day (00:00 UTC of the trading day), for assignments by day
    // (portfolio history, leverage conversion, reporting currency). One candle per trading day, ascending.
    fun tradingDayCandles(kerzen: List<Candle>): List<Candle> {
        val m = TreeMap<Long, Candle>()
        kerzen.sortedBy { it.t }.forEach { val t = Portfolioverlauf.ms(tradingDay(it.t)); m[t] = it.copy(t = t) }
        return m.values.toList()
    }

    // Reset (tests)
    fun clearAll() { reihen = emptyMap(); zwischen.clear(); stand++; anzeige = { "EUR" to 1.0 } }

    // Rate per euro at the time ts: close of the day or of the last trading day before; before the start of the series the first one.
    // Null without a time or without a series.
    fun priceOnDay(karte: TreeMap<Long, Double>?, ts: Long): Double? {
        if (karte == null || karte.isEmpty() || ts <= 0L) return null
        return (Portfolioverlauf.priceOnDay(karte, Portfolioverlauf.dayOf(ts)) ?: karte.firstEntry().value).takeIf { it.isFinite() && it > 0 }
    }

    fun itemOf(p: Position): List<Lot> = p.lots.ifEmpty { listOf(Lot(p.qty, p.avgPrice, p.openedAt)) }

    // Purchase value of the lots in euros times the rate on the purchase day (per lot), i.e. in the currency of the card. Lots without a purchase day or
    // without a rate count with today's.
    fun purchaseValueInDisplayCurrency(posten: List<Lot>, karte: TreeMap<Long, Double>?, heute: Double): Double =
        posten.sumOf { it.qty * it.price * quoteFor(karte, it.ts, heute) }

    // Rate for a purchase: that of the purchase day; a purchase on the last day of the series or after it (today) applies with today's rate.
    private fun quoteFor(karte: TreeMap<Long, Double>?, ts: Long, heute: Double): Double {
        if (karte == null || karte.isEmpty() || ts <= 0L || Portfolioverlauf.dayOf(ts) >= karte.lastKey()) return heute
        return priceOnDay(karte, ts) ?: heute
    }

    // [0.90] Rate per euro at which a purchase at the time ts is booked and displayed in the currency: the same as for the purchase value
    // (daily close of the purchase day or last trading day before; today and without a history, today's rate).
    fun priceForPurchase(waehrung: String, ts: Long, heute: Double): Double {
        if (waehrung == "EUR" || waehrung.isEmpty() || !heute.isFinite() || heute <= 0.0) return heute
        return quoteFor(reihen[waehrung], ts, heute)
    }

    // [0.90] Rate per euro with which the display of a security in its own trading currency calculates: if the app shows the currency in which
    // the security is listed, the position detail calculates with the rate of the listing itself (nativePrice divided by price), not with the
    // rate of the display currency. Booking (import) and display take this one rate, otherwise the display deviates from the input
    // by the difference between the two price sources. Null: no such case, the rate of the display currency applies.
    fun nativeUnitPrice(anzeige: String, nativWaehrung: String, nativFaktor: Double): Double? =
        if (anzeige != "EUR" && anzeige.isNotEmpty() && anzeige == nativWaehrung && nativFaktor.isFinite() && nativFaktor > 0.0) nativFaktor else null

    // Typed purchase price in the display currency as the euro price of the booking: rate of the purchase day, so that the display (euros times rate of the
    // purchase day) shows exactly the input. Not rounded, the display rounds to cents.
    fun inputToEuro(eingabe: Double, waehrung: String, heute: Double, ts: Long): Double =
        Eingabegeld.amountInEuro(eingabe, priceForPurchase(waehrung, ts, heute))

    // Euro price of a purchase at the time ts in the display currency (prefill of the input field, e.g. the closing price of the day).
    fun euroToInput(euro: Double, waehrung: String, heute: Double, ts: Long): Double =
        Eingabegeld.toDisplayMoney(euro, priceForPurchase(waehrung, ts, heute))

    // [0.90] Closing price of the purchase day (euros, the app's daily history: listing converted at today's rate) as a suggestion in the
    // display currency. If the security is listed in the display currency (nativ), it is the real closing price in it, euros times today's rate,
    // as the line "Schlusskurs" (closing price) names it; otherwise the euro price at the rate of the purchase day (euro stock in dollars).
    fun suggestionFor(euro: Double, waehrung: String, heute: Double, ts: Long, nativ: Boolean): Double =
        if (nativ) Eingabegeld.toDisplayMoney(euro, heute) else euroToInput(euro, waehrung, heute, ts)

    // Quotient of purchase value in display currency by (purchase value in euros times today's rate); 1 if there is nothing to do.
    fun factorOf(posten: List<Lot>, karte: TreeMap<Long, Double>?, heute: Double): Double {
        if (karte == null || !heute.isFinite() || heute <= 0.0) return 1.0
        val euro = posten.sumOf { it.qty * it.price }
        if (!euro.isFinite() || euro == 0.0) return 1.0
        val f = purchaseValueInDisplayCurrency(posten, karte, heute) / (euro * heute)
        return if (f.isFinite() && f > 0.0) f else 1.0
    }

    // Factor of a position for the currency (heute: its rate per euro). Cached per position and state of the history.
    fun factorOf(p: Position, waehrung: String, heute: Double): Double {
        if (waehrung == "EUR" || waehrung.isEmpty()) return 1.0
        val karte = reihen[waehrung] ?: return 1.0
        val schluessel = "$waehrung|${p.key}|${p.qty}|${p.avgPrice}|${p.openedAt}|${p.lots.size}|${p.lots.lastOrNull()?.ts}|$heute"
        if (zwischen.size > 4000) zwischen.clear()
        return zwischen.getOrPut(schluessel) { factorOf(itemOf(p), karte, heute) }
    }

    // Factor of a position for the display currency currently shown.
    fun factorOf(p: Position): Double {
        val (w, heute) = anzeige()
        return factorOf(p, w, heute)
    }
}
