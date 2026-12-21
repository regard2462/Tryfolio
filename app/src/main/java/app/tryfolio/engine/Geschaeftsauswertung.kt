package app.tryfolio.engine

import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// Evaluation of your own closed trades (0.78): holding period per trade, result by holding period and by
// trigger of the sale, longest losing streak. Counting is as in the sales record (every closing booking with
// its realized result before fees and taxes); the holding period comes from the FIFO matching of the
// investor profile and is missing if the purchase is not in the bookings.
object Geschaeftsauswertung {

    enum class Dauer { WOCHE, MONAT, LAENGER }

    // HAND: sold yourself. STOPP, LIMIT, TRAILING: type of the executed order; ORDER if the order is no longer in
    // the list. ENDE: knock-out, expiry or settlement of a sold option.
    enum class Ausloeser { HAND, STOPP, LIMIT, TRAILING, ORDER, ENDE }

    data class Geschaeft(val id: String, val ts: Long, val name: String, val euro: Double, val tage: Double?, val ausloeser: Ausloeser)

    data class Gruppe(val anzahl: Int, val gewinne: Int, val summe: Double) {
        val trefferquote: Double get() = if (anzahl > 0) gewinne.toDouble() / anzahl else 0.0
    }

    // dauer and ausloeser contain only classes with at least one trade. mittelTage: mean holding period of the
    // trades with a known purchase.
    data class Auswertung(
        val geschaefte: List<Geschaeft>, val dauer: Map<Dauer, Gruppe>, val ausloeser: Map<Ausloeser, Gruppe>,
        val verlustserie: Int, val mittelTage: Double?,
    )

    // under one week, up to one month (31 days), longer.
    fun durationClass(tage: Double): Dauer = when {
        tage < 7.0 -> Dauer.WOCHE
        tage <= 31.0 -> Dauer.MONAT
        else -> Dauer.LAENGER
    }

    fun tradeTrigger(tx: Transaction, orders: List<Order>): Ausloeser {
        if (tx.type == TxType.KNOCKOUT || tx.type == TxType.EXPIRY) return Ausloeser.ENDE
        if (tx.via.isBlank()) return Ausloeser.HAND
        if (tx.via != Trading.VIA_ORDER) return Ausloeser.ENDE
        val o = orders.firstOrNull { it.status == OrderStatus.FILLED && it.executedAt == tx.ts && it.key == tx.posKey }
        return when (o?.type) {
            OrderType.STOP -> Ausloeser.STOPP
            OrderType.LIMIT -> Ausloeser.LIMIT
            OrderType.TRAILING_STOP -> Ausloeser.TRAILING
            else -> Ausloeser.ORDER
        }
    }

    // all counting trades with result, in chronological order.
    fun tradesOf(txs: List<Transaction>, orders: List<Order>): List<Geschaeft> {
        val tage = Anlegerprofil.salesOf(txs).filter { it.id.isNotEmpty() }.associate { it.id to it.tage }
        // result as in the sales record: in a foreign currency at the rates of the days (VerkaufTagKurs)
        return txs.filter { Verkaufsbilanz.countsMetric(it) }.map { it to VerkaufTagKurs.realizedVolatility(it) }
            .filter { (_, e) -> Verkaufsbilanz.profitOf(e) || Verkaufsbilanz.bookLoss(e) }
            .sortedBy { it.first.ts }
            .map { (t, e) -> Geschaeft(t.id, t.ts, t.title, e, tage[t.id], tradeTrigger(t, orders)) }
    }

    // longest run of consecutive losses (results in chronological order).
    fun losingStreak(ergebnisse: List<Double>): Int {
        var laengste = 0
        var lauf = 0
        for (e in ergebnisse) {
            if (Verkaufsbilanz.bookLoss(e)) { lauf++; if (lauf > laengste) laengste = lauf }
            else if (Verkaufsbilanz.profitOf(e)) lauf = 0
        }
        return laengste
    }

    private fun groupFor(l: List<Geschaeft>) = Gruppe(l.size, l.count { Verkaufsbilanz.profitOf(it.euro) }, l.sumOf { it.euro })

    // null below Verkaufsbilanz.MIN_VERKAEUFE trades with a result.
    fun evaluate(txs: List<Transaction>, orders: List<Order>): Auswertung? {
        val g = tradesOf(txs, orders)
        if (g.size < Verkaufsbilanz.MIN_VERKAEUFE) return null
        val mitDauer = g.filter { it.tage != null }
        return Auswertung(
            geschaefte = g,
            dauer = Dauer.entries.mapNotNull { d -> mitDauer.filter { durationClass(it.tage!!) == d }.takeIf { it.isNotEmpty() }?.let { d to groupFor(it) } }.toMap(),
            ausloeser = Ausloeser.entries.mapNotNull { a -> g.filter { it.ausloeser == a }.takeIf { it.isNotEmpty() }?.let { a to groupFor(it) } }.toMap(),
            verlustserie = losingStreak(g.map { it.euro }),
            mittelTage = mitDauer.takeIf { it.isNotEmpty() }?.map { it.tage!! }?.average(),
        )
    }
}
