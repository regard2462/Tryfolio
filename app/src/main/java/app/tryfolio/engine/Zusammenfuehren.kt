package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.DepotRegeln
import app.tryfolio.data.Einzahlplan
import app.tryfolio.data.Lot
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Position
import app.tryfolio.data.Snapshot
import app.tryfolio.data.TaxState
import app.tryfolio.data.TheseZaehler
import app.tryfolio.data.These

// Merge two portfolios.
// Balance, deposits and withdrawals add up, equal stocks become one position with a
// weighted cost basis, bookings, orders, savings plans, price alerts and bets are added (the same ID only
// once), the watchlist is united and the portfolio history becomes the sum of both histories.
object Zusammenfuehren {

    // If every booking of the new portfolio is already in the old one (the same file again, an older backup), all
    // money and every holding is already in it: balance, deposits and positions are then not added a second time.
    fun isAlreadyContained(alt: Account, neu: Account): Boolean {
        if (neu.transactions.isEmpty()) return false
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        return neu.transactions.all { it.id in ids }
    }

    fun mergedAccounts(alt: Account, neu: Account): Account {
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        val neue = neu.transactions.filter { it.id !in ids }
        // No booking in common: both portfolios add up
        if (neue.size == neu.transactions.size) return totalOf(alt, neu)
        // Everything already there: add nothing, only unite lists such as orders, plans, alerts and notes
        if (neue.isEmpty()) return totalOf(alt, neu).copy(
            cash = alt.cash, deposited = alt.deposited, withdrawn = alt.withdrawn, transferredIn = alt.transferredIn,
            interestAccrued = alt.interestAccrued, positions = alt.positions, history = alt.history, tax = alt.tax,
            theseZaehler = alt.theseZaehler, einzahlplan = alt.einzahlplan, bindungen = alt.bindungen, cfds = alt.cfds,
        )
        // Partial overlap (two backups of the same portfolio at different times): only the new bookings
        // affect balance, deposits and holdings.
        // A split that is already booked here (own ID) is not added a second time. A new one is applied, as in the own run, to
        // holdings, orders, alerts and watchlist; with its ID, so that afterwards it is the same booking on both sides.
        fun split(t: Transaction): Splits.Split {
            val teile = t.subtitle.split(':').mapNotNull { it.toDoubleOrNull() }
            return if (teile.size == 2 && teile.all { it > 0 }) Splits.Split(t.ts, teile[0], teile[1]) else Splits.Split(t.ts, t.extra, 1.0)
        }
        val ts = neue.filterNot { it.type == TxType.SPLIT && Splits.isSplitBooked(alt, it.symbol, split(it)) }.sortedBy { it.ts }
        val bleibt = ts.mapTo(HashSet()) { it.id }
        var stand = alt
        for (t in ts) stand = if (t.type == TxType.SPLIT) Splits.applyTo(stand, t.symbol, t.title, split(t), t.id)
            else stand.copy(positions = bookEntry(stand.positions, t, neu.positions), transactions = stand.transactions + t)
        val pos = stand.positions
        return StillhalterDepot.tidyUp(totalOf(stand, neu.copy(transactions = neu.transactions.filter { it.id in ids || it.id in bleibt })).copy(
            cash = alt.cash + ts.sumOf { it.amount },
            deposited = alt.deposited + ts.filter { it.type == TxType.DEPOSIT }.sumOf { it.amount },
            withdrawn = alt.withdrawn + ts.filter { it.type == TxType.WITHDRAWAL }.sumOf { -it.amount },
            transferredIn = alt.transferredIn + ts.filter { it.type == TxType.BUY && it.tag == "TRANSFER_IN" }.sumOf { it.qty * it.price },
            interestAccrued = alt.interestAccrued, positions = pos,
            history = (alt.history + neu.history).distinctBy { it.ts }.sortedBy { it.ts },
            tax = alt.tax, theseZaehler = alt.theseZaehler, einzahlplan = alt.einzahlplan,
        ))
    }

    // Apply a booking to the positions: a purchase increases the holding at the weighted cost basis, sale, knock-out and
    // expiry reduce it. Derivatives bring their product along from the new portfolio. Sold options (0.77): the sale
    // opens a position with a negative holding, buyback and expiry bring it back to zero.
    private fun bookEntry(pos: List<Position>, t: Transaction, neuePos: List<Position>): List<Position> {
        if (t.qty <= 0 || t.type != TxType.BUY && t.type != TxType.SELL && t.type != TxType.KNOCKOUT && t.type != TxType.EXPIRY) return pos
        val key = t.posKey
        val i = pos.indexOfFirst { it.key == key }
        if (t.verkaufteOption) {
            val lot = Lot(-t.qty, t.price, t.ts, t.fee)
            if (t.type == TxType.SELL) {
                if (i < 0) return pos + Position(key, t.title, t.symbol.ifBlank { key }, -t.qty, t.price, t.ts, t.derivative, lots = listOf(lot))
                val p = pos[i]
                val menge = p.qty - t.qty
                return pos.toMutableList().also { it[i] = p.copy(qty = menge, avgPrice = (p.invested - t.qty * t.price) / menge, lots = Posten.addToIt(p, lot)) }
            }
            if (i < 0) return pos
            val p = pos[i]
            val rest = -p.qty - t.qty
            if (rest <= 1e-9) return pos.filterIndexed { k, _ -> k != i }
            val ab = Posten.lotRemoval(Posten.von(p).map { it.copy(qty = -it.qty) }, t.qty)
            return pos.toMutableList().also { it[i] = p.copy(qty = -rest, avgPrice = Posten.lotCostBasis(ab.rest), lots = ab.rest.map { l -> l.copy(qty = -l.qty) }) }
        }
        if (t.type == TxType.BUY) {
            if (i < 0) {
                val vorlage = neuePos.firstOrNull { it.key == key }
                return pos + (vorlage?.copy(qty = t.qty, avgPrice = t.price, openedAt = t.ts, lots = listOf(Lot(t.qty, t.price, t.ts, t.fee)))
                    ?: Position(key, t.title, t.symbol.ifBlank { key }, t.qty, t.price, t.ts, t.derivative, t.importedAt, listOf(Lot(t.qty, t.price, t.ts, t.fee))))
            }
            val p = pos[i]
            val menge = p.qty + t.qty
            return pos.toMutableList().also { it[i] = p.copy(qty = menge, avgPrice = (p.invested + t.qty * t.price) / menge, openedAt = minOf(p.openedAt, t.ts), lots = Posten.addToIt(p, Lot(t.qty, t.price, t.ts, t.fee))) }
        }
        if (i < 0) return pos
        val p = pos[i]
        val rest = p.qty - t.qty
        if (rest <= 1e-9) return pos.filterIndexed { k, _ -> k != i }
        val ab = Posten.lotRemoval(Posten.von(p), t.qty)
        return pos.toMutableList().also { it[i] = p.copy(qty = rest, avgPrice = Posten.lotCostBasis(ab.rest), lots = ab.rest) }
    }

    private fun totalOf(alt: Account, neu: Account): Account = Watchlisten.mergeAccounts(alt, neu).copy(
        cash = alt.cash + neu.cash,
        deposited = alt.deposited + neu.deposited,
        withdrawn = alt.withdrawn + neu.withdrawn,
        transferredIn = alt.transferredIn + neu.transferredIn,
        interestAccrued = alt.interestAccrued + neu.interestAccrued,
        positions = copyPositions(alt.positions, neu.positions),
        orders = mergedMembers(alt.orders, neu.orders) { it.id },
        bindungen = mergedMembers(alt.bindungen, neu.bindungen) { it.gruppe },
        cfds = mergedMembers(alt.cfds, neu.cfds) { it.id },
        transactions = mergedMembers(alt.transactions, neu.transactions) { it.id }.sortedBy { it.ts },
        plans = mergedMembers(alt.plans, neu.plans) { it.id },
        alerts = mergedMembers(alt.alerts, neu.alerts) { it.id },
        wetten = mergedMembers(alt.wetten, neu.wetten) { it.id },
        watchMeta = neu.watchMeta + alt.watchMeta,
        notizen = mergedNotes(alt.notizen, neu.notizen),
        thesen = mergedTheses(alt.thesen, neu.thesen),
        ownChecks = OwnChecks.merge(alt.ownChecks, neu.ownChecks),
        depotRegeln = mergedRules(alt.depotRegeln, neu.depotRegeln),
        theseZaehler = TheseZaehler(
            alt.theseZaehler.kaeufe + neu.theseZaehler.kaeufe, alt.theseZaehler.mitThese + neu.theseZaehler.mitThese,
            alt.theseZaehler.bestaetigt + neu.theseZaehler.bestaetigt, alt.theseZaehler.erwogen + neu.theseZaehler.erwogen,
            alt.theseZaehler.regelbrueche + neu.theseZaehler.regelbrueche,
        ),
        einzahlplan = mergedDepositPlan(alt.einzahlplan, neu.einzahlplan),
        wiederanlage = neu.wiederanlage + alt.wiederanlage,
        herkunftWahl = neu.herkunftWahl + alt.herkunftWahl,
        history = historyOf(alt.history, neu.history),
        tax = taxOf(alt.tax, neu.tax),
        createdAt = listOf(alt.createdAt, neu.createdAt).filter { it > 0 }.minOrNull() ?: 0L,
    )

    private fun <T> mergedMembers(a: List<T>, b: List<T>, id: (T) -> String): List<T> {
        val da = a.map(id).toHashSet()
        return a + b.filter { id(it) !in da }
    }

    // Same position (same key, also for derivatives): shares added, cost basis weighted by shares.
    // For a derivative, the state of the product that has progressed further applies (knocked out before alive).
    fun copyPositions(a: List<Position>, b: List<Position>): List<Position> {
        val aus = a.toMutableList()
        for (p in b) {
            val i = aus.indexOfFirst { it.key == p.key }
            if (i < 0) { aus += p; continue }
            val q = aus[i]
            val produkt = when {
                q.derivative == null -> p.derivative
                p.derivative == null -> q.derivative
                q.derivative.isKnockedOut || !p.derivative.isKnockedOut -> q.derivative
                else -> p.derivative
            }
            val stueck = q.qty + p.qty
            aus[i] = q.copy(
                qty = stueck,
                avgPrice = if (stueck != 0.0) (q.qty * q.avgPrice + p.qty * p.avgPrice) / stueck else q.avgPrice,
                openedAt = minOf(q.openedAt, p.openedAt),
                importedAt = listOf(q.importedAt, p.importedAt).filter { it > 0 }.minOrNull() ?: 0L,
                lots = Posten.joinTogether(q, p),
                derivative = produkt,
            )
        }
        return aus
    }

    // Notes on the same security: both texts stay, separated by a blank line.
    private fun mergedNotes(a: Map<String, String>, b: Map<String, String>): Map<String, String> {
        val aus = LinkedHashMap(b)
        for ((k, t) in a) {
            val andere = b[k]
            aus[k] = if (andere.isNullOrBlank() || andere.trim() == t.trim()) t else if (t.isBlank()) andere else t.trimEnd() + "\n\n" + andere.trim()
        }
        return aus
    }

    // Theses on the same security: exit conditions of both stay, the stricter upper limit and the earlier date apply.
    private fun mergedTheses(a: Map<String, These>, b: Map<String, These>): Map<String, These> {
        val aus = LinkedHashMap(b)
        for ((k, t) in a) {
            val n = b[k]
            aus[k] = if (n == null) t else t.copy(
                ausstieg = if (n.ausstieg.isBlank() || n.ausstieg.trim() == t.ausstieg.trim()) t.ausstieg
                    else if (t.ausstieg.isBlank()) n.ausstieg else t.ausstieg.trimEnd() + "\n" + n.ausstieg.trim(),
                obergrenze = listOf(t.obergrenze, n.obergrenze).filter { it > 0 }.minOrNull() ?: 0.0,
                pruefAm = listOf(t.pruefAm, n.pruefAm).filter { it > 0 }.minOrNull() ?: 0L,
                seit = listOf(t.seit, n.seit).filter { it > 0 }.minOrNull() ?: 0L,
                gemeldetAm = maxOf(t.gemeldetAm, n.gemeldetAm),
            )
        }
        return aus
    }

    // Portfolio rules: the stricter limit applies, a switch that is set stays set.
    private fun mergedRules(a: DepotRegeln, b: DepotRegeln) = DepotRegeln(
        maxPosition = listOf(a.maxPosition, b.maxPosition).filter { it > 0 }.minOrNull() ?: 0.0,
        keineHebel = a.keineHebel || b.keineHebel,
        minBargeld = maxOf(a.minBargeld, b.minBargeld),
        maxVerlustGeschaeft = listOf(a.maxVerlustGeschaeft, b.maxVerlustGeschaeft).filter { it > 0 }.minOrNull() ?: 0.0,
        maxVerlustTag = listOf(a.maxVerlustTag, b.maxVerlustTag).filter { it > 0 }.minOrNull() ?: 0.0,
        maxGeschaefteTag = listOf(a.maxGeschaefteTag, b.maxGeschaefteTag).filter { it > 0 }.minOrNull() ?: 0,
        minChanceRisiko = maxOf(a.minChanceRisiko, b.minChanceRisiko),
    )

    // Deposit plans: one plan stays as it is; with two plans the amount of both continues (only non-paused
    // ones count), the day of the first applies.
    private fun mergedDepositPlan(a: Einzahlplan?, b: Einzahlplan?): Einzahlplan? {
        if (a == null || b == null) return a ?: b
        val laufend = listOf(a, b).filter { !it.pausiert }
        val betrag = (laufend.ifEmpty { listOf(a, b) }).sumOf { it.betrag }
        return a.copy(
            betrag = betrag,
            pausiert = a.pausiert && b.pausiert,
            letzterMonat = maxOf(a.letzterMonat, b.letzterMonat),
            erstellt = listOf(a.erstellt, b.erstellt).filter { it > 0 }.minOrNull() ?: 0L,
            ausfuehrungen = a.ausfuehrungen + b.ausfuehrungen,
            summe = a.summe + b.summe,
        )
    }

    // Sum of two portfolio histories: at each point in time the last value of both portfolios (before the first: 0).
    fun historyOf(a: List<Snapshot>, b: List<Snapshot>): List<Snapshot> {
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val x = a.sortedBy { it.ts }
        val y = b.sortedBy { it.ts }
        val aus = ArrayList<Snapshot>(x.size + y.size)
        var i = 0
        var j = 0
        var la: Snapshot? = null
        var lb: Snapshot? = null
        while (i < x.size || j < y.size) {
            val t = minOf(x.getOrNull(i)?.ts ?: Long.MAX_VALUE, y.getOrNull(j)?.ts ?: Long.MAX_VALUE)
            while (i < x.size && x[i].ts == t) la = x[i++]
            while (j < y.size && y[j].ts == t) lb = y[j++]
            fun totalOf(f: (Snapshot) -> Double?): Double? {
                val u = la?.let(f)
                val v = lb?.let(f)
                return if ((la != null && u == null) || (lb != null && v == null)) null else (u ?: 0.0) + (v ?: 0.0)
            }
            aus += Snapshot(t, (la?.value ?: 0.0) + (lb?.value ?: 0.0), totalOf { it.securities }, totalOf { it.profit })
        }
        return aus
    }

    // Add tax loss pots of the same year; otherwise the state of the more recent year applies.
    fun taxOf(a: TaxState, b: TaxState): TaxState = when {
        a.year == b.year -> TaxState(
            a.year, a.allowanceUsed + b.allowanceUsed, a.lossPotStocks + b.lossPotStocks, a.lossPotGeneral + b.lossPotGeneral,
            a.taxPaid + b.taxPaid, a.gainsStocks + b.gainsStocks, a.gainsGeneral + b.gainsGeneral,
            a.taxedStocks + b.taxedStocks, a.taxedGeneral + b.taxedGeneral,
            a.allowanceStocks + b.allowanceStocks, a.allowanceGeneral + b.allowanceGeneral,
            a.privateGains + b.privateGains, a.devisenGains + b.devisenGains,
        )
        b.year > a.year -> b
        else -> a
    }
}
