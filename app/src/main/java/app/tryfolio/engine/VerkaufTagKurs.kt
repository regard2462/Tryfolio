package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Lot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType

// [0.90] Sale proceeds, realised gain, deposits, withdrawals and dividends in the display currency with the exchange rate
// of the respective day. The app books in euros; tax and FIFO stay in euros. Only the display in a foreign currency calculates this way:
//   realised gain = proceeds times rate on the sale day minus purchase value times rate on the purchase day, per sold lot.
// All rates come from KaufTagKurs.priceForPurchase (one mapping to the trading day). If date or history is missing, today's rate applies.
//
// All values here are euro equivalents at today's rate: display value divided by today's rate. The UI formats
// them as before with Fmt.money, which converts back with today's rate. So all display paths stay unchanged.
object VerkaufTagKurs {

    // A sale: proceeds and purchase value of the sold lots (euro equivalents at today's rate).
    data class Verkauf(val erloes: Double, val kosten: Double) {
        val realisiert: Double get() = erloes - kosten
    }

    // Deposits, adopted holdings and withdrawals as euro equivalents at today's rate.
    data class Zahlungen(val eingezahlt: Double, val uebernommen: Double, val ausgezahlt: Double)

    // Transactions of the account; the UI sets them (always the current state). Without a source today's rate applies.
    @Volatile var quelle: () -> List<Transaction> = { emptyList() }

    private class Zwischen(val liste: List<Transaction>, val waehrung: String, val heute: Double, val stand: Int, val karte: Map<String, Verkauf>)
    @Volatile private var zwischen: Zwischen? = null

    private fun tolerance(v: Double) = maxOf(0.02, kotlin.math.abs(v) * 1e-4)

    // The sales of the transaction list. The lots are replayed from the buys (order of time, splits, the
    // cost basis method that matches the booked costs). If no history matches the booked costs (transactions truncated,
    // merge), the sale has no entry and counts with today's rate.
    fun calculateIt(txs: List<Transaction>, waehrung: String, heute: Double): Map<String, Verkauf> {
        if (waehrung == "EUR" || waehrung.isEmpty() || !heute.isFinite() || heute <= 0.0 || !KaufTagKurs.hasEntry(waehrung)) return emptyMap()
        val aus = HashMap<String, Verkauf>()
        val bestand = HashMap<String, List<Lot>>()
        for (t in txs.sortedBy { it.ts }) {
            if (t.derivative != null) continue
            val k = t.posKey
            when {
                t.type == TxType.BUY && t.qty > 0.0 && t.price > 0.0 && t.qty.isFinite() && t.price.isFinite() ->
                    bestand[k] = (bestand[k].orEmpty() + Lot(t.qty, t.price, t.ts)).sortedBy { it.ts }
                t.type == TxType.SPLIT && t.extra > 0.0 && t.extra.isFinite() ->
                    bestand[k] = Posten.split(bestand[k].orEmpty(), t.extra, t.ts)
                t.type == TxType.SELL && t.qty > 0.0 && t.price > 0.0 && t.qty.isFinite() && t.price.isFinite() -> {
                    val lots = bestand[k].orEmpty()
                    val erloes = t.qty * t.price
                    val gebucht = erloes - t.realized
                    var treffer: Posten.Abgang? = null
                    for (m in KostenbasisMethode.entries) {
                        val ab = Posten.lotRemoval(lots, t.qty, m)
                        if (kotlin.math.abs(ab.kosten - gebucht) <= tolerance(gebucht)) { treffer = ab; break }
                    }
                    val ab = treffer ?: Posten.lotRemoval(lots, t.qty, KostenbasisMethode.FIFO)
                    bestand[k] = ab.rest
                    if (treffer != null) aus[t.id] = saleOf(t.ts, erloes, treffer.teile, waehrung, heute)
                }
            }
        }
        return aus
    }

    // Proceeds with the rate of the sale day, purchase value per lot with the rate of its purchase day; result as a euro equivalent.
    fun saleOf(ts: Long, erloes: Double, teile: List<Lot>, waehrung: String, heute: Double): Verkauf {
        val e = erloes * KaufTagKurs.priceForPurchase(waehrung, ts, heute)
        val c = teile.sumOf { it.qty * it.price * KaufTagKurs.priceForPurchase(waehrung, it.ts, heute) }
        return Verkauf(e / heute, c / heute)
    }

    // Preview of a sale now (not yet booked): lots according to the cost basis, proceeds with today's rate. Null if the
    // lots do not match the costs or the display is in euros.
    fun previewOf(teile: List<Lot>, erloes: Double, kosten: Double, ts: Long): Verkauf? {
        val (w, heute) = KaufTagKurs.anzeige()
        if (w == "EUR" || !KaufTagKurs.hasEntry(w) || !heute.isFinite() || heute <= 0.0) return null
        if (teile.isEmpty() || kotlin.math.abs(teile.sumOf { it.qty * it.price } - kosten) > tolerance(kosten)) return null
        return saleOf(ts, erloes, teile, w, heute)
    }

    // Preview of a sale of the position now: lots according to the cost basis method, transaction tx from Trading.sell.
    fun previewOf(pos: app.tryfolio.data.Position, tx: Transaction, methode: KostenbasisMethode): Verkauf? {
        val erloes = tx.qty * tx.price
        val ab = Posten.lotRemoval(Posten.von(pos), tx.qty, methode)
        return previewOf(ab.teile, erloes, erloes - tx.realized, tx.ts)
    }

    private fun cardOf(): Map<String, Verkauf> {
        val (w, heute) = KaufTagKurs.anzeige()
        if (w == "EUR") return emptyMap()
        val liste = quelle()
        val z = zwischen
        val stand = KaufTagKurs.stand
        if (z != null && z.liste === liste && z.waehrung == w && z.heute == heute && z.stand == stand) return z.karte
        val k = calculateIt(liste, w, heute)
        zwischen = Zwischen(liste, w, heute, stand, k)
        return k
    }

    // Realised gain of a transaction (euro equivalent at today's rate); without an entry the booked value.
    fun realizedVolatility(tx: Transaction): Double = cardOf()[tx.id]?.realisiert ?: tx.realized

    // Sale proceeds (units times price) like realisiert; without an entry the euro value.
    fun saleProceeds(tx: Transaction): Double = cardOf()[tx.id]?.erloes ?: (tx.qty * tx.price)

    // Purchase value of the sold lots; without an entry proceeds minus gain, as in the transaction.
    fun saleCostValue(tx: Transaction): Double? = cardOf()[tx.id]?.kosten

    // Difference from the booked euro result (currency effect), for the tax overview.
    fun fxEffect(tx: Transaction): Double = realizedVolatility(tx) - tx.realized

    // Factor of a transaction day: rate on day ts divided by today's rate. A euro amount times this factor is the euro equivalent at
    // today's rate, which Fmt.money converts back with today's rate, so that the display shows the amount times the rate of the transaction day.
    // 1 in the euro display, without history or without date. All displays of booked amounts use this one factor.
    fun factorOn(ts: Long): Double {
        val (w, heute) = KaufTagKurs.anzeige()
        return factorOn(w, heute, ts)
    }

    fun factorOn(waehrung: String, heute: Double, ts: Long): Double {
        if (waehrung == "EUR" || !KaufTagKurs.hasEntry(waehrung) || !heute.isFinite() || heute <= 0.0) return 1.0
        return (KaufTagKurs.priceForPurchase(waehrung, ts, heute) / heute).takeIf { it.isFinite() && it > 0.0 } ?: 1.0
    }

    // Dividend: factor with which the euro amount is shown at the rate of the credit day instead of today.
    fun dividendFactor(tx: Transaction): Double = factorOn(tx.ts)

    // Booked euro amount of a transaction as a euro equivalent at the rate of the transaction day.
    fun amountFor(tx: Transaction, euro: Double): Double = euro * factorOn(tx.ts)

    // Deposits and withdrawals with the rate of the transaction day. What is not in the transactions (truncated, merge,
    // import without transactions) counts with today's rate. If the transactions do not match the totals, everything applies with today.
    fun expectedPayments(txs: List<Transaction>, eingezahlt: Double, uebernommen: Double, ausgezahlt: Double, waehrung: String, heute: Double): Zahlungen {
        val euro = Zahlungen(eingezahlt, uebernommen, ausgezahlt)
        if (waehrung == "EUR" || !KaufTagKurs.hasEntry(waehrung) || !heute.isFinite() || heute <= 0.0) return euro
        fun f(ts: Long) = KaufTagKurs.priceForPurchase(waehrung, ts, heute) / heute
        var dBuch = 0.0; var dEq = 0.0
        var uBuch = 0.0; var uEq = 0.0
        var aBuch = 0.0; var aEq = 0.0
        for (t in txs) {
            when {
                t.type == TxType.DEPOSIT && t.amount > 0.0 -> { dBuch += t.amount; dEq += t.amount * f(t.ts) }
                t.type == TxType.WITHDRAWAL && t.amount < 0.0 -> { aBuch -= t.amount; aEq -= t.amount * f(t.ts) }
                t.type == TxType.BUY && t.tag == "TRANSFER_IN" && t.qty > 0.0 && t.price > 0.0 -> { val c = t.qty * t.price; uBuch += c; uEq += c * f(t.ts) }
            }
        }
        fun partOf(gesamt: Double, buch: Double, eq: Double): Double =
            if (!eq.isFinite() || buch > gesamt + tolerance(gesamt)) gesamt else eq + (gesamt - buch).coerceAtLeast(0.0)
        return Zahlungen(partOf(eingezahlt, dBuch, dEq), partOf(uebernommen, uBuch, uEq), partOf(ausgezahlt, aBuch, aEq))
    }

    private class ZwZahlen(val liste: List<Transaction>, val d: Double, val u: Double, val a: Double, val w: String, val heute: Double, val stand: Int, val z: Zahlungen)
    @Volatile private var zwZahlen: ZwZahlen? = null

    // Like zahlungen, with the display currency of KaufTagKurs; cached for the same list and the same state.
    fun expectedPayments(txs: List<Transaction>, eingezahlt: Double, uebernommen: Double, ausgezahlt: Double): Zahlungen {
        val (w, heute) = KaufTagKurs.anzeige()
        if (w == "EUR") return Zahlungen(eingezahlt, uebernommen, ausgezahlt)
        val s = KaufTagKurs.stand
        val c = zwZahlen
        if (c != null && c.liste === txs && c.d == eingezahlt && c.u == uebernommen && c.a == ausgezahlt && c.w == w && c.heute == heute && c.stand == s) return c.z
        val z = expectedPayments(txs, eingezahlt, uebernommen, ausgezahlt, w, heute)
        zwZahlen = ZwZahlen(txs, eingezahlt, uebernommen, ausgezahlt, w, heute, s, z)
        return z
    }

    fun expectedPayments(konto: Account): Zahlungen = expectedPayments(konto.transactions, konto.deposited, konto.transferredIn, konto.withdrawn)

    // Gains of the year in the tax overview: booked euro state of the gain row, which sums only gains (losses go
    // into the loss pot), and per sale the difference between the gain in the display currency (rate of the sale day minus
    // rate of the purchase days) and the booked one. A sale with a gain in euros and a loss in dollars does not count in dollars, and
    // vice versa. filter selects the sales the row counts (Germany: stocks, other countries: all sales).
    fun displayGains(gebucht: Double, txs: List<Transaction>, filter: (Transaction) -> Boolean): Double =
        gebucht + txs.filter { it.type == TxType.SELL && it.derivative == null && filter(it) }
            .sumOf { maxOf(realizedVolatility(it), 0.0) - maxOf(it.realized, 0.0) }

    // Loss pot in the display currency: booked euro state, plus per sale of the year the difference between the result in the
    // display currency and the booked one. The sales run in time order through the same pot as in Tax: a loss fills it, a
    // gain empties it down to zero. The opening state (carry-forward from earlier years) follows from the booked state. Same in euros.
    fun displayLossPot(gebucht: Double, txs: List<Transaction>, filter: (Transaction) -> Boolean): Double {
        val s = txs.filter { it.type == TxType.SELL && it.derivative == null && filter(it) }.sortedBy { it.ts }
        if (s.isEmpty() || s.all { realizedVolatility(it) == it.realized }) return gebucht
        fun runOnce(p0: Double, w: (Transaction) -> Double): Double {
            var p = p0
            for (t in s) { val v = w(t); p = if (v < 0.0) p - v else p - minOf(p, v) }
            return p
        }
        val p0 = maxOf(0.0, gebucht - runOnce(0.0) { it.realized })
        return maxOf(0.0, gebucht + runOnce(p0) { realizedVolatility(it) } - runOnce(p0) { it.realized })
    }

    // Germany: pot of the stocks (stock sales of the year) and of the other sales.
    fun displayStockPot(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double =
        displayLossPot(gebucht, txs) { imJahr(it.ts) && app.tryfolio.market.Symbols.typeOf(it.symbol) == app.tryfolio.data.AssetType.STOCK }

    fun displayOtherPot(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double =
        displayLossPot(gebucht, txs) { imJahr(it.ts) && app.tryfolio.market.Symbols.typeOf(it.symbol) != app.tryfolio.data.AssetType.STOCK }

    // Germany: only stocks of the year.
    fun displayStockGains(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double =
        displayGains(gebucht, txs) { imJahr(it.ts) && app.tryfolio.market.Symbols.typeOf(it.symbol) == app.tryfolio.data.AssetType.STOCK }

    // Income of the year (dividends, interest): booked state times the mean factor of the credit days weighted by gross amount.
    fun displayIncome(gebucht: Double, txs: List<Transaction>, imJahr: (Long) -> Boolean): Double {
        var brutto = 0.0; var gewichtet = 0.0
        for (t in txs) {
            if ((t.type != TxType.DIVIDEND && t.type != TxType.INTEREST) || !imJahr(t.ts)) continue
            val b = t.amount + t.tax
            if (b <= 0.0 || !b.isFinite()) continue
            brutto += b; gewichtet += b * factorOn(t.ts)
        }
        return if (brutto > 0.0) gebucht * (gewichtet / brutto) else gebucht
    }

    // Withheld taxes of the year's transactions, each with the rate of its day.
    fun displayTaxes(txs: List<Transaction>, imJahr: (Long) -> Boolean): Double = txs.filter { imJahr(it.ts) }.sumOf { it.tax * factorOn(it.ts) }
}
