package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.AssetType
import app.tryfolio.data.Candle
import app.tryfolio.data.Derivative
import app.tryfolio.data.DerivativeKind
import app.tryfolio.data.Lot
import app.tryfolio.data.Order
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.OrderType
import app.tryfolio.data.PlanInterval
import app.tryfolio.data.Position
import app.tryfolio.data.PriceAlert
import app.tryfolio.data.Quote
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.Side
import app.tryfolio.data.Snapshot
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Validity
import app.tryfolio.data.Valuation
import app.tryfolio.data.ValuedPosition
import app.tryfolio.data.WatchMeta
import app.tryfolio.data.isFactor
import app.tryfolio.data.isKnockout
import app.tryfolio.data.isOption
import app.tryfolio.market.Symbols
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// The UI translates the error codes into the chosen language.
object Err {
    const val INVALID_QTY = "INVALID_QTY"
    const val NO_PRICE = "NO_PRICE"
    const val INVALID_FEE = "INVALID_FEE"
    const val NOT_TRADABLE = "NOT_TRADABLE"
    const val WHOLE_PIECES = "WHOLE_PIECES"
    const val TOO_LARGE = "TOO_LARGE"
    const val NOT_ENOUGH_CASH = "NOT_ENOUGH_CASH"
    const val NOT_IN_DEPOT = "NOT_IN_DEPOT"
    const val NOT_ENOUGH_PIECES = "NOT_ENOUGH_PIECES"
    const val FEE_NOT_COVERED = "FEE_NOT_COVERED"
    const val INVALID_LIMIT = "INVALID_LIMIT"
    const val INVALID_STOP = "INVALID_STOP"
    const val INVALID_TRAIL = "INVALID_TRAIL"
    const val MISSING_SECURITY = "MISSING_SECURITY"
    const val INVALID_AMOUNT = "INVALID_AMOUNT"
    const val ONLY_AVAILABLE = "ONLY_AVAILABLE"      // extra: available amount
    const val EXPIRED = "EXPIRED"
    const val PRODUCT_GONE = "PRODUCT_GONE"
    const val INVALID_DATE = "INVALID_DATE"
    const val ORDER_CLOSED = "ORDER_CLOSED"
    // [0.77] Sold options: cover missing, shares tied by sold calls, no short sale of stocks.
    const val UNGEDECKT = "UNCOVERED"
    const val GEBUNDEN = "SHARES_BOUND"
    const val LEERVERKAUF = "NO_SHORT_STOCK"
}

data class TradeResult(
    val account: Account,
    val error: String? = null,
    val filled: Order? = null,
    // Additional value for the error, e.g. the available amount.
    val extra: Double = 0.0,
) {
    val ok: Boolean get() = error == null
}

// Trading ledger as pure functions on Account, without Android dependencies, so that the calculation stays testable.
// Transactions carry machine-readable fields, the texts are not produced here.
object Trading {

    const val FEE = 1.0

    // Trigger (Transaction.via) of a transaction from a limit, stop or trailing order.
    const val VIA_ORDER = "ORDER"

    // Balance after a transaction: rounding remainders below half a cent (e.g. -0.000000000001 after a purchase of the
    // whole balance) count as zero.
    fun cashPosition(betrag: Double): Double = if (betrag.isFinite() && abs(betrag) < 0.005) 0.0 else betrag

    const val START_CASH = 50_000.0

    const val MAX_HISTORY = 4000

    // After a knock-out the product stays visible for two days, then the issuer pays the residual value.
    const val KO_SETTLE_MS = 2L * 86_400_000L

    // Maximum number of transactions. Measured with 20,000 transactions: 5.8 MB file, saving 0.13 s, loading 0.14 s, performance analysis
    // 0.08 s. The import warns beforehand if a file is above that, so that no history is silently lost.
    const val MAX_BUCHUNGEN = 50_000

    private val seq = java.util.concurrent.atomic.AtomicLong()
    fun newId(prefix: String, now: Long): String = "$prefix-$now-${seq.getAndIncrement()}"

    // Prices

    // Basis points: underlyings tighter, leveraged products wider.
    data class Spread(val stockBps: Double = 20.0, val derivativeBps: Double = 50.0) {
        fun forProduct(derivative: Derivative?): Double = if (derivative == null) stockBps else derivativeBps
    }

    // For underlyings the exchange price, for derivatives the value calculated from the underlying.
    fun priceOf(key: String, symbol: String, derivative: Derivative?, quotes: Map<String, Quote>, now: Long, rate: Double = Pricing.RATE): Double {
        val q = quotes[symbol]
        val spot = q?.price ?: 0.0
        if (!spot.isFinite() || spot <= 0.0) return if (derivative?.isKnockedOut == true) max(Pricing.KO_RESIDUAL, derivative.restwert) else 0.0
        // Currency holding: euros per unit of foreign currency (0.80)
        if (derivative == null && Devisen.isForexPair(symbol)) return Devisen.eurPerUnit(q)
        return if (derivative == null) spot else Pricing.price(derivative, spot, now, q?.fx ?: 1.0, rate)
    }

    // Buying is at the ask price, selling at the bid price. buying null returns the mid price for the portfolio valuation.
    fun tradePrice(
        symbol: String,
        derivative: Derivative?,
        quotes: Map<String, Quote>,
        now: Long,
        spread: Spread,
        buying: Boolean?,
        rate: Double = Pricing.RATE,
    ): Double {
        val mid = priceOf(derivative?.id ?: symbol, symbol, derivative, quotes, now, rate)
        if (mid <= 0.0) return 0.0
        // Government bonds of the app: fixed spread per issuer in percentage points of par value instead of basis points
        if (derivative == null && Symbols.isBondSymbol(symbol)) {
            val a = Anleihen.parse(symbol) ?: return mid
            val halb = Anleihen.halfSpread(a.aussteller, quotes[symbol]?.fx ?: 1.0)
            return when (buying) { true -> mid + halb; false -> (mid - halb).coerceAtLeast(0.0); null -> mid }
        }
        if (derivative == null && Devisen.isForexPair(symbol)) return Pricing.withSpread(mid, Devisen.spreadBpsFor(symbol), buying)
        return Pricing.withSpread(mid, spread.forProduct(derivative), buying)
    }

    private fun prevPriceOf(position: Position, quotes: Map<String, Quote>, now: Long, rate: Double): Double {
        val q = quotes[position.symbol] ?: return 0.0
        if (position.derivative == null && Devisen.isForexPair(position.symbol)) return Devisen.eurPerUnitPrevious(q)
        val d = position.derivative ?: return q.prevClose
        if (d.isKnockedOut) return max(Pricing.KO_RESIDUAL, d.restwert)
        if (q.prevClose <= 0) return 0.0
        return if (d.kind.isFactor) {
            // Factor certificates start each day at their reference level.
            if (d.factorPrice > 0) d.factorPrice else Pricing.price(d, q.prevClose, now, q.fx, rate)
        } else {
            Pricing.price(d, q.prevClose, now, q.fx, rate)
        }
    }

    // The only rule on whether a price counts for a trade (age: Runde12.HANDEL_MAX_ALTER_MS); every order path asks here
    fun isQuoteFresh(quote: Quote?, now: Long): Boolean = quote != null &&
        quote.price.isFinite() && quote.price > 0 && quote.updatedAt > 0 &&
        now - quote.updatedAt in 0L..Runde12.HANDEL_MAX_ALTER_MS

    // Valuation

    fun value(account: Account, quotes: Map<String, Quote>, now: Long = System.currentTimeMillis(), rate: Double = Pricing.RATE): Valuation {
        val tagStart = MarketHours.dayStart(now)
        val valued = account.positions.map { p ->
            val price = when {
                p.isKnockedOut -> max(Pricing.KO_RESIDUAL, p.derivative?.restwert ?: 0.0)
                quotes[p.symbol]?.price?.let { it.isFinite() && it > 0 } == true -> priceOf(p.key, p.symbol, p.derivative, quotes, now, rate).takeIf { it > 0.0 } ?: p.avgPrice
                else -> p.avgPrice
            }
            ValuedPosition(position = p, price = price, prevPrice = prevPriceOf(p, quotes, now, rate), dayStart = tagStart)
        }
        val (verkauft, basis) = soldToday(account, quotes, tagStart)
        return Valuation(
            positions = valued, cash = account.cash, deposited = account.capitalBase, withdrawn = account.withdrawn,
            verkauftHeute = verkauft, verkauftHeuteBasis = basis, buchungen = account.transactions, eingezahlt = account.deposited,
        )
    }

    // Movement of the shares sold today since the previous day's close (sale price minus previous day's close, times units) and
    // their value at the previous day's close. Securities that were also bought today, and derivatives, stay out.
    private fun soldToday(account: Account, quotes: Map<String, Quote>, tagStart: Long): Pair<Double, Double> {
        val heute = account.transactions.filter { it.ts >= tagStart }
        val gekauft = heute.filter { it.type == TxType.BUY }.map { it.posKey }.toSet()
        var aenderung = 0.0
        var basis = 0.0
        for (t in heute) {
            if (t.type != TxType.SELL || t.derivative != null || t.posKey in gekauft) continue
            val q = quotes[t.symbol] ?: continue
            val vortag = if (Devisen.isForexPair(t.symbol)) Devisen.eurPerUnitPrevious(q) else q.prevClose
            if (!(vortag > 0.0) || !(t.price > 0.0)) continue
            aenderung += t.qty * (t.price - vortag)
            basis += t.qty * vortag
        }
        return aenderung to basis
    }

    // Saving happens no more often than every 60 s.
    fun snapshot(account: Account, total: Double, now: Long, minGapMs: Long = 60_000L): Account {
        if (!total.isFinite() || total < 0.0) return account
        val last = account.history.lastOrNull()
        // Do not move the timestamp of the last point forward, otherwise with continuous ticks a new point would never arise.
        if (last != null && now - last.ts < minGapMs) return account
        val point = Snapshot(now, total, total - account.cash, total + account.withdrawn - account.capitalBase)
        val all = account.history + point
        val history = if (all.size <= MAX_HISTORY) all else {
            val split = all.size / 2
            all.take(split).filterIndexed { index, _ -> index % 2 == 0 } + all.drop(split)
        }
        return account.copy(history = history)
    }

    // Holdings in the past

    // Backwards from the transactions: today's holdings minus later buys plus later sales. So sold securities also count
    // for the time they were held. Derivatives no longer held only count if their
    // transactions carry the product. Unit counts remain in today's units: transactions before a split count with
    // the split ratio, because Yahoo's old prices are also converted to the new share count.
    // extern: splits per ticker from the exchange (Splits.Split), for adopted portfolios whose transactions still carry the share count before
    // the split unadjusted; a split with its own SPLIT transaction on the same day counts only once. The
    // broker's transactions for the split itself (CORPORATE, EXCHANGE_IN/OUT on the split day) are then dropped.
    fun holdingsAt(account: Account, at: Long, extern: Map<String, List<Splits.Split>> = emptyMap()): Map<String, Position> {
        val qty = HashMap<String, Double>()
        val info = HashMap<String, Position>()
        for (p in account.positions) { qty[p.key] = p.qty; info[p.key] = p }
        val produkte = derivativeProducts(account)
        val tag = 86_400_000L
        val gebucht = account.transactions.filter { it.type == TxType.SPLIT && it.extra > 0 }.map { Triple(it.posKey, it.ts, it.extra) }
        val fremd = extern.flatMap { (k, l) ->
            l.filter { s -> s.verhaeltnis > 0 && gebucht.none { it.first == k && it.second / tag == s.t / tag } }.map { s -> Triple(k, s.t, s.verhaeltnis) }
        }
        val splits = gebucht + fremd
        for (t in account.transactions) {
            if (t.ts <= at) continue
            val key = t.posKey
            // Units of the split booked by the broker are already in the adjusted unit count
            if (extern.isNotEmpty() && t.tag in SPLIT_TAGS && extern[key].orEmpty().any { it.t / tag == t.ts / tag }) continue
            val faktor = if (splits.isEmpty()) 1.0 else splits.filter { it.first == key && it.second > t.ts }.fold(1.0) { f, s -> f * s.third }
            val delta = faktor * t.bestandsDelta
            if (delta == 0.0 || key.isBlank()) continue
            if (info[key] == null) {
                val produkt = if (t.key.isNotBlank() && t.key != t.symbol) produkte[key] ?: continue else null   // Derivative without known product
                info[key] = Position(key, t.title, t.symbol.ifBlank { key }, 0.0, t.price / faktor, t.ts, produkt)
            }
            qty[key] = (qty[key] ?: 0.0) - delta
        }
        // Sold options have a negative holding
        return info.filter { (k, _) -> abs(qty[k] ?: 0.0) > 1e-9 }.mapValues { (k, p) -> p.copy(qty = qty[k]!!) }
    }

    internal val SPLIT_TAGS = setOf("CORPORATE", "EXCHANGE_IN", "EXCHANGE_OUT")

    // Per portfolio key the last booked state.
    fun derivativeProducts(account: Account): Map<String, Derivative> {
        val m = HashMap<String, Derivative>()
        for (t in account.transactions) t.derivative?.let { m[t.posKey] = it }
        return m
    }

    // Limit to MAX_BUCHUNGEN, dividend transactions stay: bookDividends would credit a missing one again at the next
    // tick. First the oldest transactions that do not carry holdings and capital flows are dropped
    // (alarms, failed plans, fees), only then the oldest remaining ones: if early buys or
    // deposits are missing, holdings and balance of early points in time are no longer correct.
    fun trimDown(tx: List<Transaction>): List<Transaction> {
        val sortiert = tx.sortedBy { it.ts }
        var ueber = sortiert.size - MAX_BUCHUNGEN
        if (ueber <= 0) return sortiert
        val weg = BooleanArray(sortiert.size)
        for ((i, t) in sortiert.withIndex()) {
            if (ueber <= 0) break
            if (t.type == TxType.ALERT || t.type == TxType.PLAN || t.type == TxType.FEE) { weg[i] = true; ueber-- }
        }
        for ((i, t) in sortiert.withIndex()) {
            if (ueber <= 0) break
            if (!weg[i] && t.type != TxType.DIVIDEND) { weg[i] = true; ueber-- }
        }
        return sortiert.filterIndexed { i, _ -> !weg[i] }
    }

    // Makes a value curve independent of buys and sales: to each point the later net inflows are
    // added (flows: time to amount, buy positive). The last point remains the real value, the first is the net
    // invested amount. If the start would fall to or below zero, the curve stays unchanged.
    fun flowNeutral(candles: List<Candle>, flows: List<Pair<Long, Double>>): List<Candle> {
        if (candles.isEmpty() || flows.isEmpty()) return candles
        // Inflows sorted by time and summed from the back: afterFrom k is the sum from the k-th on.
        val sorted = flows.sortedBy { it.first }
        val times = LongArray(sorted.size) { sorted[it].first }
        val afterFrom = DoubleArray(sorted.size + 1)
        for (k in sorted.indices.reversed()) afterFrom[k] = afterFrom[k + 1] + sorted[k].second
        val adjusted = candles.map { c ->
            // First inflow after the time of the point.
            var lo = 0
            var hi = times.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (times[mid] <= c.t) lo = mid + 1 else hi = mid
            }
            val after = afterFrom[lo]
            if (after == 0.0) c else c.copy(open = c.open + after, high = c.high + after, low = c.low + after, close = c.close + after)
        }
        return if (adjusted.first().close > 0.0) adjusted else candles
    }

    // First buy that led to the current or earlier holding. 0 = never bought.
    fun firstPurchase(account: Account): Long {
        val firstTx = account.transactions.filter { it.type == TxType.BUY }.minOfOrNull { it.ts } ?: 0L
        val firstPos = account.positions.minOfOrNull { it.openedAt } ?: 0L
        return listOf(firstTx, firstPos).filter { it > 0 }.minOrNull() ?: 0L
    }

    // Trading

    fun buy(
        account: Account,
        key: String,
        name: String,
        symbol: String,
        qty: Double,
        price: Double,
        derivative: Derivative? = null,
        now: Long = System.currentTimeMillis(),
        fee: Double = FEE,
        via: String = "",
        note: String = "",
        // Own ID of the transaction, e.g. for a reinvested dividend; empty = new ID.
        txId: String = "",
    ): TradeResult {
        if (!qty.isFinite() || qty <= 0.0) return TradeResult(account, Err.INVALID_QTY)
        if (!price.isFinite() || price <= 0.0) return TradeResult(account, Err.NO_PRICE)
        if (!fee.isFinite() || fee < 0) return TradeResult(account, Err.INVALID_FEE)
        if (derivative != null && !Derivatives.tradable(derivative, now)) return TradeResult(account, Err.NOT_TRADABLE)
        if (derivative != null && qty != kotlin.math.floor(qty)) return TradeResult(account, Err.WHOLE_PIECES)
        val cost = qty * price + fee
        if (!cost.isFinite()) return TradeResult(account, Err.TOO_LARGE)
        // Balance that open buy orders claim is not available to another buy; the order itself
        // may use it. Balance that sold options tie up is not available to any buy.
        val frei = (if (via == VIA_ORDER) account.cash else account.cash - account.reserved) - account.gebunden
        if (cost > frei + 1e-9) return TradeResult(account, Err.NOT_ENOUGH_CASH)

        val existing = account.positions.firstOrNull { it.key == key }
        // Sold options are opened and bought back via StillhalterDepot
        if (derivative?.verkauft == true || existing?.verkauft == true) return TradeResult(account, Err.NOT_TRADABLE)
        val positions = if (existing == null) {
            account.positions + Position(key, name, symbol, qty, price, now, derivative, lots = listOf(Lot(qty, price, now, fee)),
                art = if (derivative == null) kindOf(symbol) else "")
        } else {
            val newQty = existing.qty + qty
            val newAvg = (existing.invested + qty * price) / newQty
            account.positions.map {
                if (it.key == key) it.copy(qty = newQty, avgPrice = newAvg, derivative = it.derivative ?: derivative, lots = Posten.addToIt(it, Lot(qty, price, now, fee)),
                    art = it.art.ifBlank { if (derivative == null) kindOf(symbol) else "" })
                else it
            }
        }
        val tx = Transaction(
            id = txId.ifBlank { newId("tx", now) }, ts = now, type = TxType.BUY,
            title = name, amount = -(qty * price), qty = qty, price = price, symbol = symbol, fee = fee, note = note,
            key = key, tag = "BUY", via = via, derivative = derivative,
        )
        // addFee books the fee, here only the pure counter value.
        var acc = account.copy(cash = cashPosition(account.cash - qty * price), positions = positions, transactions = trimDown(account.transactions + tx))
        if (fee > 0) acc = addFee(acc, fee, now, name, symbol)
        // A further bought leg of a group at most lowers its tie-up
        derivative?.gruppe?.takeIf { it.isNotBlank() && StillhalterDepot.averageLink(acc, it) != null }?.let { g -> acc = StillhalterDepot.rebindGroup(acc, g) ?: acc }
        return TradeResult(acc)
    }

    // Import of a security bought elsewhere. No money flows, the cost value raises the reference base
    // for the result. The transaction carries the purchase date, so that history and „seit Kauf“ (since purchase) calculate from there.
    // Dividends only start from the takeover.
    fun importPosition(
        account: Account,
        symbol: String,
        name: String,
        qty: Double,
        price: Double,
        purchasedAt: Long,
        now: Long = System.currentTimeMillis(),
    ): TradeResult {
        if (symbol.isBlank()) return TradeResult(account, Err.MISSING_SECURITY)
        if (!qty.isFinite() || qty <= 0.0) return TradeResult(account, Err.INVALID_QTY)
        if (!price.isFinite() || price <= 0.0) return TradeResult(account, Err.NO_PRICE)
        if (purchasedAt <= 0L || purchasedAt > now) return TradeResult(account, Err.INVALID_DATE)
        val cost = qty * price
        if (!cost.isFinite()) return TradeResult(account, Err.TOO_LARGE)
        val existing = account.positions.firstOrNull { it.key == symbol }
        if (existing?.derivative != null) return TradeResult(account, Err.NOT_TRADABLE)
        val positions = if (existing == null) {
            account.positions + Position(symbol, name, symbol, qty, price, purchasedAt, null, importedAt = now, lots = listOf(Lot(qty, price, purchasedAt)),
                art = Symbols.knownAssetType(symbol)?.name.orEmpty())
        } else {
            val newQty = existing.qty + qty
            account.positions.map {
                if (it.key == symbol) it.copy(
                    qty = newQty,
                    avgPrice = (existing.invested + cost) / newQty,
                    openedAt = minOf(existing.openedAt, purchasedAt),
                    importedAt = now,
                    lots = Posten.addToIt(existing, Lot(qty, price, purchasedAt)),
                    art = it.art.ifBlank { Symbols.knownAssetType(symbol)?.name.orEmpty() },
                ) else it
            }
        }
        val tx = Transaction(
            id = newId("tx", now), ts = purchasedAt, type = TxType.BUY,
            title = name, amount = 0.0, qty = qty, price = price, symbol = symbol, fee = 0.0,
            key = symbol, tag = "TRANSFER_IN", via = "IMPORT", importedAt = now,
        )
        return TradeResult(account.copy(
            positions = positions,
            transactions = trimDown(account.transactions + tx),
            transferredIn = account.transferredIn + cost,
        ))
    }

    fun sell(
        account: Account,
        key: String,
        qty: Double,
        price: Double,
        now: Long = System.currentTimeMillis(),
        fee: Double = FEE,
        allowance: Double = 0.0,
        note: String = "",
        via: String = "",
        kostenbasis: KostenbasisMethode = KostenbasisMethode.FIFO,
    ): TradeResult {
        val pos = account.positions.firstOrNull { it.key == key }
            ?: return TradeResult(account, Err.NOT_IN_DEPOT)
        if (!qty.isFinite() || qty <= 0.0) return TradeResult(account, Err.INVALID_QTY)
        if (qty > pos.qty + 1e-9) return TradeResult(account, Err.NOT_ENOUGH_PIECES)
        if (!price.isFinite() || price <= 0.0) return TradeResult(account, Err.NO_PRICE)
        if (pos.isKnockedOut || pos.verkauft) return TradeResult(account, Err.NOT_TRADABLE)
        // Shares that cover sold calls remain in the portfolio until those end
        if (pos.derivative == null && qty > pos.qty - account.boundShares(pos.symbol) + 1e-9) return TradeResult(account, Err.GEBUNDEN)

        if (!fee.isFinite() || fee < 0) return TradeResult(account, Err.INVALID_FEE)
        val proceeds = qty * price
        if (!proceeds.isFinite()) return TradeResult(account, Err.TOO_LARGE)
        if (account.cash + proceeds < fee) return TradeResult(account, Err.FEE_NOT_COVERED)
        val rest = pos.qty - qty
        // Cost basis by the chosen method (default FIFO); the cost price of the position is then the average of the rest.
        val ab = Posten.lotRemoval(Posten.von(pos), qty, kostenbasis)
        val positions = if (rest <= 1e-9) account.positions.filter { it.key != key }
        else account.positions.map {
            if (it.key == key) it.copy(qty = rest, avgPrice = Posten.lotCostBasis(ab.rest).takeIf { e -> e > 0 } ?: it.avgPrice, lots = ab.rest) else it
        }

        val realized = proceeds - ab.kosten
        // Flat withholding tax on the gain after fees. A loss reclaims tax of the year, the rest goes into the pot.
        val taxed = saleTax(account.tax, pos, ab, price, fee, allowance, now)
        val tx = Transaction(
            id = newId("tx", now), ts = now, type = TxType.SELL,
            title = pos.name, amount = proceeds - taxed.tax, qty = qty, price = price, symbol = pos.symbol,
            tax = taxed.tax, realized = realized, fee = fee, note = note,
            key = key, tag = "SELL", via = via, derivative = pos.derivative,
        )
        var acc = account.copy(
            cash = cashPosition(account.cash + proceeds - taxed.tax),
            positions = positions,
            transactions = trimDown(account.transactions + tx),
            tax = taxed.state,
        )
        if (fee > 0) acc = addFee(acc, fee, now, pos.name, pos.symbol)
        // A bought leg that covers a sold option of its group only goes if the group remains covered
        pos.derivative?.gruppe?.takeIf { it.isNotBlank() }?.let { g ->
            acc = StillhalterDepot.rebindGroup(acc, g) ?: return TradeResult(account, Err.UNGEDECKT)
        }
        return TradeResult(acc)
    }

    // Stock losses may only be offset with stock gains, everything else is other.
    fun taxKind(pos: Position): Tax.Kind =
        if (pos.derivative == null && artOf(pos) == AssetType.STOCK) Tax.Kind.STOCK
        else Tax.Kind.GENERAL

    // Kind of a position: the one stored at purchase, otherwise the one from catalogue, hints and symbol patterns.
    fun artOf(pos: Position): AssetType = pos.artOderNull ?: Symbols.typeOf(pos.symbol)

    // Positions without a stored kind get it, as far as catalogue or price response know it; stored kinds
    // are remembered for trading hours and orders. Older states otherwise remain unchanged.
    fun redetermineAssetType(account: Account): Account {
        var geaendert = false
        val positionen = account.positions.map { p ->
            if (p.derivative != null) return@map p
            val gespeichert = p.artOderNull
            if (gespeichert != null) { Symbols.rememberAssetType(p.symbol, gespeichert); return@map p }
            val bekannt = Symbols.knownAssetType(p.symbol) ?: return@map p
            geaendert = true
            p.copy(art = bekannt.name)
        }
        return if (geaendert) account.copy(positions = positionen) else account
    }

    // Tax on a sale: gain by FIFO less purchase and sale fees (§ 20 Abs. 4 EStG). For
    // equity ETFs part is tax-free (Teilfreistellung, § 20 InvStG). Crypto is a private
    // sale transaction (§ 23 EStG): no tax deduction, tax-free after more than one year, otherwise the
    // gain belongs in the tax return and is only noted.
    private fun saleTax(state: TaxState, pos: Position, ab: Posten.Abgang, preis: Double, gebuehr: Double, allowance: Double, now: Long): Tax.Result {
        val menge = ab.teile.sumOf { it.qty }
        val gewinn = menge * preis - ab.kosten - ab.gebuehren - gebuehr
        // Government bonds: price gain including accrued interest by the bond rules of the country (Anleihen.saleTax)
        if (pos.derivative == null && Symbols.isBondSymbol(pos.symbol)) return Anleihen.saleTax(state, pos.key, gewinn, allowance, now)
        // Other countries: rate, allowance, holding period and crypto according to Steuerland, without partial exemption
        val regel = Steuerland.activeOnes()
        // Foreign currency: Germany private sale transaction (§ 23 EStG), other countries according to Steuerland (DevisenSteuer)
        if (isForexPosition(pos)) return DevisenSteuer.saleOf(state, ab.teile, preis, gebuehr, gewinn, allowance, now, regel)
        if (!regel.istDe) {
            val anteil = Steuerland.saleShare(ab.teile, preis, gebuehr, gewinn, isCryptoPosition(pos), now, regel)
            return Tax.apply(state, gewinn, taxKind(pos), allowance, now, regel, anteil)
        }
        if (isCryptoPosition(pos)) {
            val s = Tax.forYear(state, now)
            val kurz = ab.teile.filter { !isOverOneYear(it.ts, now) }
            val anteil = if (menge > 0) kurz.sumOf { it.qty } / menge else 0.0
            val privat = kurz.sumOf { it.qty * (preis - it.price) - it.fee } - gebuehr * anteil
            return Tax.Result(s.copy(privateGains = s.privateGains + privat), 0.0, gewinn)
        }
        val quote = if (pos.derivative == null) partialExemption(pos.symbol, pos.name, artOf(pos)) else 0.0
        return Tax.apply(state, gewinn * (1.0 - quote), taxKind(pos), allowance, now)
    }

    // Kind for the position on purchase: known kind, for currency pairs CURRENCY
    private fun kindOf(symbol: String): String = Symbols.knownAssetType(symbol)?.name ?: if (Devisen.isForexPair(symbol)) AssetType.CURRENCY.name else ""

    fun isForexPosition(pos: Position): Boolean = pos.derivative == null && Devisen.isForexPair(pos.symbol)

    fun isCryptoPosition(pos: Position): Boolean = pos.derivative == null && artOf(pos) == AssetType.CRYPTO

    // Held longer than one year: sold after the anniversary of the purchase. The period only ends at the end of the
    // anniversary (§ 188 Abs. 2 BGB), on the anniversary itself the sale still counts as within one year.
    fun isOverOneYear(kauf: Long, verkauf: Long): Boolean {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        val letzterTag = java.time.Instant.ofEpochMilli(kauf).atZone(zone).toLocalDate().plusYears(1)
        return java.time.Instant.ofEpochMilli(verkauf).atZone(zone).toLocalDate().isAfter(letzterTag)
    }

    // Tax-free share of fund income (Teilfreistellung): equity ETFs 30 %, mixed funds 15 %, bond, money market
    // and commodity ETFs as well as ETCs nothing. The fund type is not in the catalogue, it is read from the name.
    fun partialExemption(symbol: String, name: String, art: AssetType? = null): Double {
        if (!Steuerland.activeOnes().istDe) return 0.0
        if ((art ?: Symbols.typeOf(symbol)) != AssetType.ETF) return 0.0
        val n = " " + name.lowercase() + " "
        return when {
            OHNE_TEILFREISTELLUNG.any { it in n } -> 0.0
            MISCHFONDS.any { it in n } -> 0.15
            else -> 0.30
        }
    }

    private val OHNE_TEILFREISTELLUNG = listOf(
        "bond", "anleihe", "renten", "treasur", "govt", "government", "aggregate", "corporate", "money market", "geldmarkt",
        "overnight", "€str", "estr", "inflation", "gold", "silver", "silber", "commodit", "rohstoff", "bitcoin", "ethereum",
        "crypto", "krypto", " etc ",
    )
    private val MISCHFONDS = listOf("multi-asset", "multi asset", "mischfonds", "allocation", "portfolio")

    internal fun addFee(account: Account, fee: Double, now: Long, what: String, symbol: String): Account {
        val tx = Transaction(
            id = newId("fee", now), ts = now, type = TxType.FEE,
            title = what, subtitle = "", amount = -fee, tag = "FEE", symbol = "",
            note = symbol,
        )
        return account.copy(cash = cashPosition(account.cash - fee), transactions = trimDown(account.transactions + tx))
    }

    // Orders

    // kurs: current price of the security in euros (0 = unknown). A stop sell belongs below, a stop buy above the
    // price; on the wrong side it would trigger immediately.
    fun orderError(order: Order, kurs: Double = 0.0): String? = when {
        !order.qty.isFinite() || order.qty <= 0 -> Err.INVALID_QTY
        order.type == OrderType.TRAILING_STOP && (!order.trailPct.isFinite() || order.trailPct <= 0 || order.trailPct > 50) -> Err.INVALID_TRAIL
        order.type != OrderType.MARKET && (!order.limitPrice.isFinite() || order.limitPrice <= 0) -> Err.INVALID_LIMIT
        order.key.isBlank() || order.symbol.isBlank() -> Err.MISSING_SECURITY
        order.type == OrderType.STOP && kurs > 0 && isStopOnWrongSide(order, kurs) -> Err.INVALID_STOP
        else -> null
    }

    // Stop sell with a level from the price or stop buy with a level up to the price.
    fun isStopOnWrongSide(order: Order, kurs: Double): Boolean =
        if (order.side == Side.SELL) order.limitPrice >= kurs else order.limitPrice <= kurs

    fun placeOrder(account: Account, order: Order): Account {
        if (orderError(order) != null || account.orders.any { it.id == order.id }) return account
        val expires = if (order.expiresAt > 0) order.expiresAt else expiryFor(order)
        return account.copy(orders = account.orders + order.copy(expiresAt = expires))
    }

    // Stop price from current price and distance.
    fun trailingStop(order: Order, currentPrice: Double): Order {
        val stop = if (order.side == Side.SELL) currentPrice * (1.0 - order.trailPct / 100.0) else currentPrice * (1.0 + order.trailPct / 100.0)
        return order.copy(type = OrderType.TRAILING_STOP, trailRef = currentPrice, limitPrice = stop)
    }

    // Day-valid ends with the trading day, otherwise after 360 days. If the order is placed while the exchange is closed
    // (evenings, weekends, holidays), it is valid until the close of the next trading day.
    fun expiryFor(order: Order): Long {
        val window = MarketHours.windowFor(Symbols.typeOf(order.symbol), order.derivative != null)
        return when (order.validity) {
            Validity.DAY -> if (window != null) MarketHours.tradingDayClose(window, order.createdAt)
                else order.createdAt + 86_400_000L
            Validity.GTC -> order.createdAt + 360L * 86_400_000L
        }
    }

    fun expireOrders(account: Account, now: Long = System.currentTimeMillis()): Account {
        if (account.orders.none { it.status == OrderStatus.OPEN && it.expiresAt in 1..now }) return account
        return account.copy(orders = account.orders.map {
            if (it.status == OrderStatus.OPEN && it.expiresAt in 1..now)
                it.copy(status = OrderStatus.EXPIRED, executedAt = now, reason = Err.EXPIRED)
            else it
        })
    }

    // A trailing stop recalculates its stop price with the new distance from the previous highest or lowest price.
    // A changed validity runs from now. Kind, direction and value stay.
    fun modifyOrder(account: Account, id: String, qty: Double, limitPrice: Double, trailPct: Double, validity: Validity, now: Long, kurs: Double = 0.0): TradeResult {
        val alt = account.orders.firstOrNull { it.id == id && it.status == OrderStatus.OPEN } ?: return TradeResult(account, Err.ORDER_CLOSED)
        var neu = when (alt.type) {
            OrderType.TRAILING_STOP -> alt.copy(
                qty = qty, trailPct = trailPct,
                limitPrice = if (alt.side == Side.SELL) alt.trailRef * (1.0 - trailPct / 100.0) else alt.trailRef * (1.0 + trailPct / 100.0),
            )
            OrderType.MARKET -> alt.copy(qty = qty)
            else -> alt.copy(qty = qty, limitPrice = limitPrice,
                limitAnzeige = if (limitPrice == alt.limitPrice) alt.limitAnzeige else 0.0, limitWaehrung = if (limitPrice == alt.limitPrice) alt.limitWaehrung else "")
        }.copy(validity = validity)
        orderError(neu, kurs)?.let { return TradeResult(account, it) }
        if (validity != alt.validity) neu = neu.copy(expiresAt = expiryFor(neu.copy(createdAt = now)))
        return TradeResult(OrderPaar.alignQuantity(account.copy(orders = account.orders.map { if (it.id == id) neu else it }), id))
    }

    fun cancelOrder(account: Account, id: String, now: Long = System.currentTimeMillis()): Account =
        account.copy(orders = account.orders.map {
            if (it.id == id && it.status == OrderStatus.OPEN) it.copy(status = OrderStatus.CANCELLED, executedAt = now) else it
        })

    // Executes open limit, stop and trailing orders if the prices allow. Market orders run immediately
    // when placed, not here. Trailing stops move their stop price on each run.
    fun runOrders(
        account: Account,
        quotes: Map<String, Quote>,
        now: Long = System.currentTimeMillis(),
        spread: Spread = Spread(),
        allowance: Double = 0.0,
        respectHours: Boolean = true,
        rate: Double = Pricing.RATE,
        kostenbasis: KostenbasisMethode = KostenbasisMethode.FIFO,
    ): Account {
        var acc = expireOrders(account, now)
        val open = acc.orders.filter { it.status == OrderStatus.OPEN }
        for (o in open) {
            // Cancelled in the same run as the counter order of a pair
            if (o.paar.isNotEmpty() && acc.orders.none { it.id == o.id && it.status == OrderStatus.OPEN }) continue
            val q = quotes[o.symbol]
            if (!isQuoteFresh(q, now)) continue
            val derivative = o.derivative
            if (derivative != null && (derivative.isKnockedOut ||
                    (derivative.expiry > 0 && derivative.expiry <= now) ||
                    (derivative.kind.isKnockout && Pricing.isKnockedOut(derivative, q!!.price, q.fx)) ||
                    acc.positions.firstOrNull { it.key == o.key }?.isKnockedOut == true)) {
                acc = acc.copy(orders = acc.orders.map {
                    if (it.id == o.id) it.copy(status = OrderStatus.CANCELLED, executedAt = now, reason = Err.PRODUCT_GONE) else it
                })
                continue
            }
            // Price and stop price are also updated outside trading hours, execution only during them.
            // For held leveraged products the current day's state of the position counts, not that at order placement.
            val deriv = acc.positions.firstOrNull { it.key == o.key }?.derivative ?: o.derivative
            val price = priceOf(o.key, o.symbol, deriv, quotes, now, rate)
            if (!price.isFinite() || price <= 0.0) continue
            var order = o
            if (o.type == OrderType.TRAILING_STOP) {
                val ref = when {
                    o.trailRef <= 0 -> price
                    o.side == Side.SELL -> max(o.trailRef, price)
                    else -> min(o.trailRef, price)
                }
                val stop = if (o.side == Side.SELL) ref * (1.0 - o.trailPct / 100.0) else ref * (1.0 + o.trailPct / 100.0)
                if (ref != o.trailRef || abs(stop - o.limitPrice) > 1e-9) {
                    order = o.copy(trailRef = ref, limitPrice = stop)
                    acc = acc.copy(orders = acc.orders.map { if (it.id == o.id) order else it })
                }
            }
            if (respectHours && !MarketHours.isOpen(Symbols.typeOf(o.symbol), deriv != null, now)) continue
            // The limit applies to the executable bid or ask price, spread included.
            val fillPrice = Pricing.withSpread(price, spread.forProduct(deriv), o.side == Side.BUY)
            val triggered = when (order.type) {
                OrderType.LIMIT -> if (order.side == Side.BUY) fillPrice <= order.limitPrice else fillPrice >= order.limitPrice
                OrderType.STOP, OrderType.TRAILING_STOP -> if (order.side == Side.BUY) price >= order.limitPrice else price <= order.limitPrice
                OrderType.MARKET -> true
            }
            if (!triggered) continue

            val res = if (order.side == Side.BUY)
                buy(acc, order.key, order.name, order.symbol, order.qty, fillPrice, deriv, now, note = order.note, via = VIA_ORDER)
            else
                sell(acc, order.key, order.qty, fillPrice, now, allowance = allowance, note = order.note, via = VIA_ORDER, kostenbasis = kostenbasis)

            acc = if (res.ok) {
                OrderPaar.cancelPartnerOrder(res.account.copy(orders = res.account.orders.map {
                    if (it.id == o.id) it.copy(status = OrderStatus.FILLED, executedAt = now, executedPrice = fillPrice) else it
                }), o.id, now)
            } else {
                acc.copy(orders = acc.orders.map {
                    if (it.id == o.id) it.copy(status = OrderStatus.REJECTED, executedAt = now, reason = res.error ?: "") else it
                })
            }
        }
        return acc
    }

    // Knock-outs, factor roll, expiry

    // Minimum age of a knock-out from which daily low and high of the underlying also count as a touch.
    const val EXTREM_AB_MS = 4L * 86_400_000L

    // Rolls factor certificates forward, detects knock-outs and books out due products. A knock-out first stays
    // visible with its residual value (at least 0.001 EUR), so that the loss is visible. After KO_SETTLE_MS the
    // issuer pays the residual value and the position disappears. dayChanged: the trading day has changed.
    // schluesse: daily closing prices of the underlyings (EUR, ascending), as far as they are needed for days without a running app:
    // missed factor day changes, knock-outs on days in between and the price of a warrant on the expiry day.
    fun maintain(
        account: Account,
        quotes: Map<String, Quote>,
        now: Long = System.currentTimeMillis(),
        dayChanged: Boolean = false,
        allowance: Double = 0.0,
        rate: Double = Pricing.RATE,
        schluesse: Map<String, List<Candle>> = emptyMap(),
        spread: Spread = Spread(),
        kostenbasis: KostenbasisMethode = KostenbasisMethode.FIFO,
    ): Account {
        // Tie-ups of sold options follow the exchange rate
        var acc = StillhalterDepot.updateFxRates(account) { s -> quotes[s]?.takeIf { isQuoteFresh(it, now) }?.fx }
        val settle = mutableListOf<Position>()
        val updated = mutableListOf<Position>()
        val heuteTag = now / DAY_MS

        for (p in acc.positions) {
            val d0 = p.derivative ?: continue
            if (d0.isKnockedOut) {
                if (now - d0.knockedOutAt >= KO_SETTLE_MS) settle += p
                continue
            }
            // Factor certificates without their own day counter (states from earlier): the day change of this run applies once.
            val d = if (d0.kind.isFactor && d0.factorRefTag == 0L) d0.copy(factorRefTag = if (dayChanged) heuteTag - 1 else heuteTag) else d0
            val q = quotes[p.symbol]
            if (!isQuoteFresh(q, now)) { if (d !== d0) updated += p.copy(derivative = d); continue }
            val spot = q!!.price
            if (!spot.isFinite() || spot <= 0) { if (d !== d0) updated += p.copy(derivative = d); continue }

            // Knock-out on a full trading day between two runs of the app, detected from the daily close history.
            if (d.kind.isKnockout) {
                val beruehrt = candleKnockout(d, schluesse[p.symbol].orEmpty(), maxOf(p.openedAt, (acc.lastMaintainDay - 1) * DAY_MS), now, q.fx)
                if (beruehrt != null) { updated += p.copy(derivative = beruehrt); continue }
            }

            // Daily low or high only count for products that have existed for a few days, so that no extreme from before the purchase applies.
            val tagesextrem = d.createdAt in 1 until now - EXTREM_AB_MS && Pricing.knockedOutToday(d, q.dayLow, q.dayHigh, q.fx)
            if (d.kind.isKnockout && (Pricing.isKnockedOut(d, spot, q.fx) || tagesextrem)) {
                updated += p.copy(derivative = d.copy(knockedOutAt = now, restwert = Pricing.residualValue(d, spot, q.fx)))
                continue
            }
            if (d.kind.isOption && d.expiry > 0L && d.expiry <= now) {
                settle += p
                continue
            }
            if (d.kind.isFactor) {
                val rolled = carryFactorForward(d, spot, heuteTag, schluesse[p.symbol].orEmpty(), rate)
                if (rolled !== d0) updated += p.copy(derivative = rolled)
            }
        }

        if (updated.isNotEmpty()) {
            acc = acc.copy(positions = acc.positions.map { p -> updated.firstOrNull { it.key == p.key } ?: p })
            // Open orders on a knocked-out product expire immediately.
            val gone = updated.filter { it.isKnockedOut }.map { it.key }.toSet()
            if (gone.isNotEmpty()) acc = acc.copy(orders = acc.orders.map {
                if (it.key in gone && it.status == OrderStatus.OPEN) it.copy(status = OrderStatus.CANCELLED, executedAt = now, reason = Err.PRODUCT_GONE) else it
            })
        }

        // Bought legs before the sold ones: their payout is then available for the settlement
        for (p in settle.sortedBy { it.verkauft }) acc = settlePosition(acc, p, quotes, now, allowance, schluesse, spread, kostenbasis)
        return acc
    }

    private const val DAY_MS = 86_400_000L

    // Underlyings whose daily closing prices maintain needs: factor certificates with missed days, knock-outs after
    // days without a run and warrants that expired some time ago.
    fun neededCloses(account: Account, now: Long): List<String> {
        val heute = now / DAY_MS
        return account.positions.mapNotNull { p ->
            val d = p.derivative ?: return@mapNotNull null
            if (d.isKnockedOut) return@mapNotNull null
            val noetig = (d.kind.isFactor && d.factorRefTag in 1 until heute - 1) ||
                (d.kind.isKnockout && account.lastMaintainDay in 1 until heute - 1) ||
                (d.kind.isOption && d.expiry in 1 until now - 3_600_000L)
            if (noetig) p.symbol else null
        }.distinct()
    }

    // Bring the factor certificate to day heuteTag. For each missed day change (after days without the app or without a fresh
    // price) leverage and financing apply once, with the previous day's closing price; without daily closes only one
    // change with the current price counts.
    private fun carryFactorForward(d: Derivative, spot: Double, heuteTag: Long, kerzen: List<Candle>, rate: Double): Derivative {
        val verpasst = heuteTag - d.factorRefTag
        var cur = d
        if (verpasst >= 1) {
            var gerollt = false
            if (verpasst >= 2 && kerzen.isNotEmpty()) {
                for (k in d.factorRefTag + 1..heuteTag) {
                    val schluss = kerzen.lastOrNull { it.t < k * DAY_MS }?.close?.takeIf { it > 0 } ?: continue
                    cur = Pricing.rollFactor(cur, schluss, true, rate)
                    gerollt = true
                }
            }
            if (!gerollt) cur = Pricing.rollFactor(cur, spot, true, rate)
            // Intraday reset against the new reference price
            cur = Pricing.rollFactor(cur, spot, false, rate)
        } else cur = Pricing.rollFactor(cur, spot, false, rate)
        return if (cur === d && d.factorRefTag == heuteTag) d else cur.copy(factorRefTag = heuteTag)
    }

    // First full trading day after seit on which the daily low (long) or daily high (short) touched the threshold. The product
    // counts as knocked out from the candle time, the residual value follows from the threshold (for a price gap from the
    // open). Today is left to the live price.
    internal fun candleKnockout(d: Derivative, kerzen: List<Candle>, seit: Long, now: Long, fx: Double): Derivative? {
        if (!d.kind.isKnockout || kerzen.isEmpty()) return null
        val b = Pricing.barrierEur(d, fx)
        val heute = now / DAY_MS
        val long = d.kind == DerivativeKind.KO_LONG
        val c = kerzen.firstOrNull { k ->
            k.t / DAY_MS > seit / DAY_MS && k.t / DAY_MS < heute &&
                (if (long) k.low > 0 && k.low <= b else k.high > 0 && k.high >= b)
        } ?: return null
        val kurs = if (long) minOf(c.open, b) else maxOf(c.open, b)
        return d.copy(knockedOutAt = minOf(c.t, now - 1), restwert = Pricing.residualValue(d, kurs, fx))
    }

    // Books out immediately, without waiting for the two days until redemption.
    // Only for knocked-out products and expired warrants.
    fun settle(account: Account, key: String, quotes: Map<String, Quote>, now: Long = System.currentTimeMillis(), allowance: Double = 0.0, schluesse: Map<String, List<Candle>> = emptyMap(), kostenbasis: KostenbasisMethode = KostenbasisMethode.FIFO): TradeResult {
        val pos = account.positions.firstOrNull { it.key == key } ?: return TradeResult(account, Err.NOT_IN_DEPOT)
        val d = pos.derivative ?: return TradeResult(account, Err.NOT_TRADABLE)
        val faellig = d.isKnockedOut || (d.kind.isOption && d.expiry > 0L && d.expiry <= now)
        if (!faellig) return TradeResult(account, Err.NOT_TRADABLE)
        return TradeResult(settlePosition(account, pos, quotes, now, allowance, schluesse, kostenbasis = kostenbasis))
    }

    // Residual or intrinsic value, tax, open orders cancelled. A sold option settles the same way, only with
    // reversed sign: in the money the seller pays the intrinsic value, expiring worthless releases the tie-up.
    private fun settlePosition(
        account: Account, p: Position, quotes: Map<String, Quote>, now: Long, allowance: Double,
        schluesse: Map<String, List<Candle>> = emptyMap(), spread: Spread = Spread(),
        kostenbasis: KostenbasisMethode = KostenbasisMethode.FIFO,
    ): Account {
        val d = p.derivative!!
        val q = quotes[p.symbol]
        val isKo = d.kind.isKnockout
        // An expired warrant counts with the daily close of the expiry day (otherwise the last one before), not with
        // the price the app sees when opened later.
        val amVerfall = if (!isKo && d.expiry in 1 until now)
            schluesse[p.symbol]?.lastOrNull { it.t <= d.expiry && it.close > 0 }?.close else null
        val spot = amVerfall ?: q?.price ?: 0.0
        // Warrant: intrinsic value on the expiry day. Knock-out: residual value.
        val payout = if (isKo) d.restwert.takeIf { it > Pricing.KO_RESIDUAL } ?: Pricing.KO_RESIDUAL else max(0.0, Pricing.intrinsic(d, spot, q?.fx ?: 1.0))
        // Sold option: qty negative, proceeds is the payment (negative), realized premium minus payment
        val proceeds = payout * p.qty
        val realized = proceeds - p.invested
        // Purchase fees reduce the taxable gain. For sold options the premium is already taxed,
        // the payment at expiry is a negative income.
        val taxed = if (p.verkauft) Tax.apply(account.tax, proceeds, Tax.Kind.GENERAL, allowance, now)
            else Tax.apply(account.tax, realized - Posten.von(p).sumOf { it.fee }, Tax.Kind.GENERAL, allowance, now)
        val tx = Transaction(
            id = newId("ko", now), ts = now,
            type = if (isKo) TxType.KNOCKOUT else TxType.EXPIRY,
            title = p.name,
            amount = proceeds - taxed.tax, qty = abs(p.qty), price = payout, symbol = p.symbol,
            tax = taxed.tax, realized = realized, key = p.key, derivative = d,
            tag = if (isKo) "KO_SETTLE" else (if (p.verkauft) "EXPIRY_SOLD" else "EXPIRY") + if (payout > 0) "" else "_WORTHLESS",
            // For the trading calendar: ends with the knock-out or on the expiry day.
            closedAt = (if (isKo) d.knockedOutAt else d.expiry).takeIf { it in 1 until now } ?: 0L,
        )
        var acc = account.copy(
            cash = account.cash + proceeds - taxed.tax,
            positions = account.positions.filter { it.key != p.key },
            transactions = trimDown(account.transactions + tx),
            tax = taxed.state,
            orders = account.orders.map {
                if (it.key == p.key && it.status == OrderStatus.OPEN)
                    it.copy(status = OrderStatus.CANCELLED, executedAt = now, reason = Err.PRODUCT_GONE)
                else it
            },
        )
        if (d.gruppe.isNotBlank()) acc = StillhalterDepot.rebindGroup(acc, d.gruppe) ?: acc
        if (p.verkauft && acc.cash < 0.0) {
            val mid = q?.price ?: spot
            acc = StillhalterDepot.settleStrategy(acc, p.symbol, Pricing.withSpread(mid, spread.stockBps, false), now, allowance, kostenbasis)
        }
        return acc
    }

    // Savings plans

    // Monthly and quarterly on the set day (2nd or 16th), every two weeks on the 2nd and 16th,
    // weekly every seven days. With a time only from that time on, a missed date immediately.
    fun planDue(plan: SavingsPlan, now: Long): Boolean {
        if (!isPlanDue(plan, now)) return false
        val u = plan.uhrzeit
        if (u !in 0 until 24 * 60) return true
        if (minuteAt(now) >= u) return true
        // Before the time only if the date was already earlier, e.g. after days without the app.
        return isPlanDue(plan, startOfDay(now) - 1)
    }

    // Only by the date, without time.
    private fun isPlanDue(plan: SavingsPlan, now: Long): Boolean {
        if (plan.paused) return false
        if (!plan.amount.isFinite() || plan.amount <= 0) return false
        if (now < plan.createdAt) return false
        val date = dateAt(now)
        val day = date.dayOfMonth
        // A new plan only runs at the next date. Until the first execution the creation day counts as the reference.
        val ref = if (plan.lastRun > 0) plan.lastRun else plan.createdAt
        val fresh = plan.lastRun == 0L
        return when (plan.interval) {
            PlanInterval.WEEKLY -> dayNumber(now) - dayNumber(ref) >= 7
            PlanInterval.BIWEEKLY -> {
                val slot = if (day >= 16) 16 else if (day >= 2) 2 else return false
                val refSlot = if (fresh && dateAt(ref).dayOfMonth < 2) 0 else slotOf(ref)
                monthKey(ref) < monthKey(now) || (monthKey(ref) == monthKey(now) && refSlot < slot)
            }
            PlanInterval.MONTHLY -> {
                val dueDay = minOf(plan.dayOfMonth.coerceIn(1, 31), date.lengthOfMonth())
                day >= dueDay && (monthKey(ref) < monthKey(now) ||
                    (fresh && monthKey(ref) == monthKey(now) && dateAt(ref).dayOfMonth < dueDay))
            }
            PlanInterval.QUARTERLY -> {
                val dueDay = minOf(plan.dayOfMonth.coerceIn(1, 31), date.lengthOfMonth())
                day >= dueDay && (if (fresh) (monthKey(ref) < monthKey(now) || (monthKey(ref) == monthKey(now) && dateAt(ref).dayOfMonth < dueDay))
                    else monthKey(now) - monthKey(ref) >= 3)
            }
        }
    }

    // First point in time up to bis at which the plan is due: start of the date's day, with a time that time. 0 = none.
    // A date that was already open before the last execution is correspondingly early.
    fun planDate(plan: SavingsPlan, bis: Long): Long {
        if (plan.paused) return 0L
        val zone = java.time.ZoneId.systemDefault()
        var tag = dateAt(if (plan.lastRun > 0) plan.lastRun else plan.createdAt)
        val ende = dateAt(bis)
        var n = 0
        while (!tag.isAfter(ende) && n++ < 800) {
            val beginn = tag.atStartOfDay(zone).toInstant().toEpochMilli()
            val schluss = tag.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
            if (isPlanDue(plan, schluss)) {
                val u = plan.uhrzeit
                val t = maxOf(if (u in 0 until 24 * 60) beginn + u * 60_000L else beginn, plan.createdAt)
                return if (t <= bis) t else 0L
            }
            tag = tag.plusDays(1)
        }
        return 0L
    }

    // Resume a plan after a pause: dates of the pause are not caught up. If the plan were due now, the date counts
    // as done and the next regular one gets its turn (as with the deposit plan).
    fun resumePlan(plan: SavingsPlan, now: Long): SavingsPlan {
        val offen = plan.copy(paused = false)
        return if (isPlanDue(offen, now)) offen.copy(lastRun = now) else offen
    }

    // Dates that were due for the plan since the last execution and are not caught up individually: a run
    // executes only one date, the ones before it count here (at most 60).
    fun missedDates(plan: SavingsPlan, now: Long): Int {
        if (plan.lastRun <= 0L) return 0
        var cursor = plan.lastRun
        var n = 0
        var t = startOfDay(cursor) + 86_400_000L
        while (t <= now && n < 60) {
            if (isPlanDue(plan.copy(lastRun = cursor, paused = false), t)) { n++; cursor = t }
            t += 86_400_000L
        }
        return maxOf(0, n - 1)
    }

    fun nextExecution(plan: SavingsPlan, now: Long): Long {
        if (plan.paused) return 0L
        var t = now
        val limit = now + 400L * 86_400_000L
        // Run ahead day by day until the plan is due. Second precision is unnecessary.
        val probe = plan.copy(lastRun = if (plan.lastRun == 0L) 0L else plan.lastRun)
        while (t < limit) {
            if (isPlanDue(probe, t) && (plan.lastRun == 0L || dayNumber(t) > dayNumber(plan.lastRun))) {
                // With a time on this day at that time, if it has already passed today, immediately.
                if (plan.uhrzeit !in 0 until 24 * 60) return t
                return maxOf(now, startOfDay(t) + plan.uhrzeit * 60_000L)
            }
            t += 86_400_000L
        }
        return 0L
    }

    private fun slotOf(ts: Long): Int = if (dateAt(ts).dayOfMonth >= 16) 16 else 2

    private fun dayNumber(ts: Long): Long = dateAt(ts).toEpochDay()

    // Without a flat third-party cost charge.
    // Run for a non-active portfolio in the background: first the monthly deposit (as in the active portfolio), then the savings plans,
    // a failure per date noted only once.
    fun runBackgroundPlans(account: Account, quotes: Map<String, Quote>, now: Long, spread: Spread = Spread()): Account =
        runPlans(Einzahlplaene.executePlan(account, now), quotes, now, spread, einmalJeTermin = true)

    // einmalJeTermin: a failure is noted only once per date (not again the next day), as long as the plan has not
    // run since. Applies to the non-active portfolios that run in the background and can ask nobody.
    fun runPlans(
        account: Account,
        quotes: Map<String, Quote>,
        now: Long = System.currentTimeMillis(),
        spread: Spread = Spread(),
        einmalJeTermin: Boolean = false,
    ): Account {
        var acc = account
        for (plan in acc.plans) {
            if (!planDue(plan, now)) continue
            if (!isQuoteFresh(quotes[plan.symbol], now)) continue
            val mid = quotes[plan.symbol]?.price ?: continue
            if (!mid.isFinite() || mid <= 0) continue
            val price = Pricing.ask(mid, spread.stockBps)
            val qty = plan.amount / price
            val res = buy(acc, plan.symbol, plan.name, plan.symbol, qty, price, null, now, fee = 0.0, via = "PLAN")
            acc = if (res.ok) {
                val uebersprungen = missedDates(plan, now)
                val vermerk = if (uebersprungen > 0) listOf(Transaction(
                    id = newId("planskip", now), ts = now, type = TxType.PLAN,
                    title = plan.name, symbol = plan.symbol, tag = "PLAN_SKIPPED", extra = uebersprungen.toDouble(),
                )) else emptyList()
                res.account.copy(
                    plans = res.account.plans.map {
                        if (it.id == plan.id) it.copy(lastRun = now, invested = it.invested + plan.amount, executions = it.executions + 1, lastFailed = 0L) else it
                    },
                    transactions = trimDown(res.account.transactions + vermerk),
                )
            } else {
                // Note a failure at most once a day. The plan stays due and is repeated.
                if (plan.lastFailed > 0 && (dayNumber(plan.lastFailed) == dayNumber(now) || (einmalJeTermin && plan.lastFailed > plan.lastRun))) acc
                else {
                    val tx = Transaction(
                        id = newId("plan", now), ts = now, type = TxType.PLAN,
                        title = plan.name, symbol = plan.symbol, tag = "PLAN_FAILED", note = res.error ?: Err.NOT_ENOUGH_CASH,
                        extra = plan.amount,
                    )
                    acc.copy(
                        plans = acc.plans.map { if (it.id == plan.id) it.copy(lastFailed = now) else it },
                        transactions = trimDown(acc.transactions + tx),
                    )
                }
            }
        }
        return acc
    }

    // Account

    // via: "PLAN" for the monthly deposit (since 5.91), otherwise empty.
    fun deposit(account: Account, amount: Double, now: Long = System.currentTimeMillis(), opening: Boolean = false, via: String = ""): Account {
        if (!amount.isFinite() || amount <= 0 || !(account.cash + amount).isFinite() || !(account.deposited + amount).isFinite()) return account
        val tx = Transaction(id = newId("dep", now), ts = now, type = TxType.DEPOSIT, title = "", amount = amount, tag = if (opening) "OPENING" else "DEPOSIT", via = via)
        return account.copy(
            cash = account.cash + amount,
            deposited = account.deposited + amount,
            transactions = trimDown(account.transactions + tx),
        )
    }

    // Balance that open buy orders claim or sold options tie up remains in the portfolio.
    fun withdraw(account: Account, amount: Double, now: Long = System.currentTimeMillis()): TradeResult {
        if (!amount.isFinite() || amount <= 0) return TradeResult(account, Err.INVALID_AMOUNT)
        val available = account.frei
        if (amount > available + 1e-9) return TradeResult(account, Err.ONLY_AVAILABLE, extra = max(0.0, available))
        val tx = Transaction(id = newId("wd", now), ts = now, type = TxType.WITHDRAWAL, title = "", amount = -amount, tag = "WITHDRAWAL")
        return TradeResult(account.copy(
            cash = cashPosition(account.cash - amount),
            withdrawn = account.withdrawn + amount,
            transactions = trimDown(account.transactions + tx),
        ))
    }

    // Accumulate interest daily, booked once a month.
    fun accrueInterest(account: Account, ratePct: Double, days: Int): Account {
        if (!ratePct.isFinite() || ratePct <= 0 || account.cash <= 0 || days <= 0) return account
        val amount = account.cash * (ratePct / 100.0) * days / 365.0
        if (!amount.isFinite() || amount <= 0) return account
        return account.copy(interestAccrued = account.interestAccrued + amount)
    }

    // Month end: credit accrued interest, withhold flat tax.
    fun creditInterest(account: Account, ratePct: Double, now: Long, allowance: Double = 0.0): Account {
        val gross = kotlin.math.round(account.interestAccrued * 100.0) / 100.0
        if (gross < 0.01) return account.copy(interestAccrued = 0.0)
        val taxed = Tax.apply(account.tax, gross, Tax.Kind.ERTRAG, allowance, now)
        val tx = Transaction(
            id = newId("int", now), ts = now, type = TxType.INTEREST,
            title = "", amount = gross - taxed.tax, tax = taxed.tax, tag = "INTEREST", extra = ratePct,
        )
        return account.copy(
            cash = account.cash + gross - taxed.tax,
            interestAccrued = 0.0,
            tax = taxed.state,
            transactions = trimDown(account.transactions + tx),
        )
    }

    data class Dividend(val symbol: String, val exDate: Long, val perShare: Double)

    // For every held stock or ETF whose ex-day is after the purchase and before now. Paid shortly
    // after the ex-day. The transaction carries the ex-day in its ID, so that it is only created once.
    fun bookDividends(
        account: Account,
        dividends: List<Dividend>,
        now: Long = System.currentTimeMillis(),
        allowance: Double = 0.0,
        payDelayMs: Long = 3L * 86_400_000L,
        // Setting „Dividenden wiederanlegen“ (reinvest dividends); per position the own choice (Account.wiederanlage) takes precedence.
        wiederanlageGlobal: Boolean = false,
    ): Account {
        var acc = account
        val known = acc.transactions.asSequence().filter { it.type == TxType.DIVIDEND }.map { it.id }.toHashSet()
        for (d in dividends) {
            if (d.exDate + payDelayMs > now || d.perShare <= 0 || !d.perShare.isFinite()) continue
            val id = "div-${d.symbol}-${d.exDate / 86_400_000L}"
            if (id in known) continue
            // Yahoo stamps the ex-day with the exchange's open; whoever buys on the ex-day has no entitlement anymore.
            val exTag = d.exDate / 86_400_000L * 86_400_000L
            val heute = acc.positions.firstOrNull { it.key == d.symbol && it.derivative == null }
            val hatBuchungen = acc.transactions.any { it.posKey == d.symbol && it.bestandsDelta != 0.0 }
            if (!hatBuchungen && heute != null && exTag <= maxOf(heute.openedAt, heute.importedAt)) continue
            // Entitled is the holding on the evening before the ex-day (even if sold in the meantime), without units that were
            // only taken over from the ex-day on.
            val pos = holdingsAt(acc, exTag - 1)[d.symbol]?.takeIf { it.derivative == null } ?: continue
            val splits = acc.transactions.filter { it.type == TxType.SPLIT && it.posKey == d.symbol && it.extra > 0 }
            val nachImport = acc.transactions.filter { t ->
                val imp = if (t.importedAt > 0L) t.importedAt else heute?.importedAt ?: 0L
                t.posKey == d.symbol && t.tag == "TRANSFER_IN" && t.ts <= exTag - 1 && imp >= exTag
            }.sumOf { t ->
                val faktor = splits.filter { it.ts > t.ts }.fold(1.0) { f, s -> f * s.extra }
                t.qty * faktor
            }
            val qty = (pos.qty - nachImport).coerceAtLeast(0.0)
            val gross = kotlin.math.round(qty * d.perShare * 100.0) / 100.0
            if (gross < 0.01) continue
            // The tax year is the year of payment, as long as it is still open in the portfolio. For ETFs the partial exemption applies.
            val zufluss = d.exDate + payDelayMs
            val wann = if (Tax.yearOf(zufluss) >= acc.tax.year) zufluss else now
            val taxed = Tax.apply(acc.tax, gross * (1.0 - partialExemption(pos.symbol, pos.name, acc.positions.firstOrNull { it.key == pos.key }?.artOderNull)), Tax.Kind.ERTRAG, allowance, wann)
            val tx = Transaction(
                id = id, ts = d.exDate + payDelayMs, type = TxType.DIVIDEND,
                title = pos.name, amount = gross - taxed.tax, qty = qty, price = d.perShare,
                symbol = pos.symbol, tax = taxed.tax, key = pos.key, tag = "DIVIDEND",
                via = if (isReinvestEnabled(acc, pos.symbol, wiederanlageGlobal)) WIEDERANLAGE else "",
            )
            acc = acc.copy(
                cash = acc.cash + gross - taxed.tax,
                tax = taxed.state,
                transactions = trimDown(acc.transactions + tx),
            )
            known += id
        }
        return acc
    }

    // Reinvest dividends (since 5.92)

    // Marking of a dividend that is to be reinvested, and trigger of the purchase with it.
    const val WIEDERANLAGE = "REINVEST"
    const val VIA_DIVIDENDE = "DIVIDEND"

    // This long after the payment a marked dividend waits for a fresh price.
    const val WIEDERANLAGE_FRIST_MS = 30L * 86_400_000L

    fun reinvestmentId(dividendeId: String): String = "reinv-$dividendeId"

    // Whether the dividends of symbol are reinvested: own choice of the position, otherwise the setting.
    fun isReinvestEnabled(account: Account, symbol: String, global: Boolean): Boolean = account.wiederanlage[symbol] ?: global

    // Invest marked dividends in fractional shares of the same stock: net amount after tax, without order fee, at the
    // ask price with spread as for the savings plan and only with a fresh price. Without a fresh price the dividend waits until the
    // next run, at most WIEDERANLAGE_FRIST_MS. Whoever has meanwhile switched the toggle off or sold the position
    // keeps the money as balance.
    fun reinvestDividends(
        account: Account,
        quotes: Map<String, Quote>,
        now: Long = System.currentTimeMillis(),
        spread: Spread = Spread(),
        global: Boolean = false,
    ): Account {
        val offen = account.transactions.filter {
            it.type == TxType.DIVIDEND && it.via == WIEDERANLAGE && now - it.ts in 0L..WIEDERANLAGE_FRIST_MS
        }
        if (offen.isEmpty()) return account
        val erledigt = account.transactions.asSequence().filter { it.type == TxType.BUY && it.via == VIA_DIVIDENDE }.map { it.id }.toHashSet()
        var acc = account
        for (d in offen) {
            val id = reinvestmentId(d.id)
            if (id in erledigt || !isReinvestEnabled(acc, d.symbol, global)) continue
            val pos = acc.positions.firstOrNull { it.key == d.key.ifBlank { d.symbol } && it.derivative == null } ?: continue
            val q = quotes[pos.symbol]
            if (!isQuoteFresh(q, now)) continue
            val price = Pricing.ask(q!!.price, spread.stockBps)
            val betrag = minOf(d.amount, acc.frei).coerceAtLeast(0.0)
            if (betrag < 0.01 || !price.isFinite() || price <= 0) continue
            val res = buy(acc, pos.key, pos.name, pos.symbol, betrag / price, price, null, now, fee = 0.0, via = VIA_DIVIDENDE, txId = id)
            if (res.ok) { acc = res.account; erledigt += id }
        }
        return acc
    }

    // Check price alarms and note every report as an event. Price levels report once and remain as „ausgeloest“ (triggered).
    // Daily alarms (tagesProzent) report at most once per trading day and remain; they only count with a price
    // from today's trading day, otherwise the previous day's movement would come a second time in the morning.
    // Paused alarms and snoozed or muted securities (einst) do not report and remain. A daily alarm with a
    // cooldown reports again on the same day if the movement has grown further since the last report.
    fun checkAlerts(
        account: Account, quotes: Map<String, Quote>, now: Long = System.currentTimeMillis(),
        einst: AlarmEinstellung = AlarmEinstellung(),
    ): Pair<Account, List<PriceAlert>> {
        if (account.alerts.isEmpty()) return account to emptyList()
        val heute = tradingDay(now)
        val fired = account.alerts.filter { a ->
            if (a.art.isNotEmpty()) return@filter false
            if (a.ausgeloestAm > 0 && a.tagesProzent <= 0) return@filter false
            if (AlarmAktionen.isSilenced(a, einst, now)) return@filter false
            val q = quotes[a.symbol] ?: return@filter false
            if (!isQuoteFresh(q, now)) return@filter false
            if (a.tagesProzent > 0) {
                q.prevClose > 0 && q.marketTime > 0 && tradingDay(q.marketTime) == heute && abs(q.changePct) >= a.tagesProzent &&
                    SigmaAlarm.isRepeatDue(a.abkuehlMin, a.letzteMeldung, a.gemeldetAm, heute, now, a.merk.toDoubleOrNull(), q.changePct, a.tagesProzent)
            } else if (a.above) q.price >= a.target else q.price <= a.target
        }
        if (fired.isEmpty()) return account to emptyList()
        val txs = fired.map { a ->
            val q = quotes[a.symbol]
            val price = q?.price ?: a.target
            if (a.tagesProzent > 0) Transaction(
                id = newId("alert", now), ts = now, type = TxType.ALERT,
                title = a.name, symbol = a.symbol, price = price, extra = q?.changePct ?: 0.0, tag = "ALERT_MOVE",
            ) else Transaction(
                id = newId("alert", now), ts = now, type = TxType.ALERT,
                title = a.name, symbol = a.symbol, price = price, extra = a.target,
                tag = if (a.above) "ALERT_ABOVE" else "ALERT_BELOW",
            )
        }
        val ids = fired.map { it.id }.toSet()
        return account.copy(
            alerts = account.alerts.map { a ->
                when {
                    a.id !in ids -> a
                    a.tagesProzent > 0 -> a.copy(gemeldetAm = heute, letzteMeldung = now, merk = (quotes[a.symbol]?.changePct ?: 0.0).toString())
                    else -> a.copy(ausgeloestAm = now, letzteMeldung = now)
                }
            },
            transactions = trimDown(account.transactions + txs),
        ) to fired
    }

    // Work in the results of the further alarm kinds (Alarmarten.pruefen): state and report day per alarm, each report
    // as an event. Alarms that no longer exist in the meantime are skipped. The alarms remain.
    fun reportAlertKinds(
        account: Account, ergebnisse: Map<String, Alarmarten.Ergebnis>, kurse: Map<String, Quote>, now: Long = System.currentTimeMillis(),
    ): Pair<Account, List<PriceAlert>> {
        if (ergebnisse.isEmpty()) return account to emptyList()
        val gemeldet = ArrayList<PriceAlert>()
        val txs = ArrayList<Transaction>()
        val neu = account.alerts.map { a ->
            val e = ergebnisse[a.id] ?: return@map a
            val n = a.copy(zustand = e.neu.zustand, gemeldetAm = e.neu.gemeldetAm, merk = e.neu.merk, letzteMeldung = e.neu.letzteMeldung)
            if (e.gemeldet) {
                gemeldet += n
                txs += Transaction(
                    id = newId("alert", now), ts = now, type = TxType.ALERT, title = a.name, symbol = a.symbol,
                    price = kurse[a.symbol]?.price ?: 0.0, extra = e.extra, tag = e.tag, subtitle = e.text,
                )
            }
            n
        }
        if (neu == account.alerts && txs.isEmpty()) return account to emptyList()
        return account.copy(alerts = neu, transactions = if (txs.isEmpty()) account.transactions else trimDown(account.transactions + txs)) to gemeldet
    }

    // Note reports without a user's alarm (radar, reminders of IPOs and macro dates) as events; the notification
    // arises from the new transaction as with the alarms.
    fun bookNotifications(account: Account, meldungen: List<Transaction>): Account =
        if (meldungen.isEmpty()) account else account.copy(transactions = trimDown(account.transactions + meldungen))

    // Trading day of a point in time: days since 1970 in the exchange's time zone.
    fun tradingDay(t: Long): Long = java.time.Instant.ofEpochMilli(t).atZone(MarketHours.zone).toLocalDate().toEpochDay()

    // Watchlist

    // The first addition stays preserved in WatchMeta, for „seit erstem Hinzufuegen“ (since first added).
    // Time and price of the last addition are set anew.
    // liste: index of the list (0 = first). If the security is already on another list, its reference point stays.
    fun watch(account: Account, symbol: String, price: Double, now: Long, liste: Int = 0): Account {
        val l = liste.coerceIn(0, account.weitereListen.size)
        val ziel = account.watchlisten[l].symbole
        if (symbol in ziel) return account
        val alt = account.watchMeta[symbol]
        val meta = if (symbol in account.watchlist) account.watchMeta else if (price > 0) {
            account.watchMeta + (symbol to WatchMeta(now, price, firstAddedAt = alt?.ersterZeitpunkt ?: now, firstPrice = alt?.ersterKurs ?: price))
        } else account.watchMeta
        return Watchlisten.setValueOf(account, l, ziel + symbol).copy(watchMeta = meta)
    }

    // The entry in watchMeta stays, so that a new addition knows the first one. liste null = from all lists.
    fun unwatch(account: Account, symbol: String, liste: Int? = null): Account {
        var r = account
        for (i in account.watchlisten.indices) {
            if (liste != null && liste != i) continue
            r = Watchlisten.setValueOf(r, i, r.watchlisten[i].symbole - symbol)
        }
        return r
    }

    // Entries from older versions get their reference point with the first price.
    fun backfillWatchMeta(account: Account, quotes: Map<String, Quote>, now: Long): Account {
        val missing = account.watchlist.filter { it !in account.watchMeta && (quotes[it]?.price ?: 0.0) > 0 }
        if (missing.isEmpty()) return account
        return account.copy(watchMeta = account.watchMeta + missing.associateWith { WatchMeta(now, quotes[it]!!.price) })
    }

    private fun dateAt(ts: Long): java.time.LocalDate =
        java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

    private fun monthKey(ts: Long): Int = dateAt(ts).let { it.year * 12 + it.monthValue }

    private fun minuteAt(ts: Long): Int =
        java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).let { it.hour * 60 + it.minute }

    private fun startOfDay(ts: Long): Long =
        dateAt(ts).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    // Starting balance of the portfolio in euros: the opening transaction of the setup, otherwise the default. A reset brings
    // the portfolio to this state (not to 50,000 euros if someone started with 60,000 dollars).
    fun startingCapital(account: Account): Double =
        account.transactions.firstOrNull { it.tag == "OPENING" && it.amount.isFinite() && it.amount > 0 }?.amount ?: START_CASH

    fun fresh(now: Long = System.currentTimeMillis(), capital: Double = START_CASH): Account =
        deposit(
            Account(
                createdAt = now,
                lastMaintainDay = now / 86_400_000L,
                lastInterestDay = now / 86_400_000L,
                tax = TaxState(year = Tax.yearOf(now)),
            ),
            capital, now, opening = true,
        )
}
