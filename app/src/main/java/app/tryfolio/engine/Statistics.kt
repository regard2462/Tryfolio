package app.tryfolio.engine

import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.max

// Income, expenses and investments of a period as a tree that the UI expands level by level.
object Statistics {

    // Node in the tree: ID for the label, amount, children. symbol leads to the security page.
    data class Node(
        val id: String,
        val amount: Double,
        val children: List<Node> = emptyList(),
        val symbol: String = "",
        val name: String = "",
        val count: Int = 0,
    )

    sealed class Period {
        data class Month(val ym: YearMonth) : Period()
        data class Year(val year: Int) : Period()
        object All : Period()
    }

    fun inPeriod(ts: Long, p: Period, zone: ZoneId = ZoneId.systemDefault()): Boolean = when (p) {
        is Period.All -> true
        is Period.Year -> Instant.ofEpochMilli(ts).atZone(zone).year == p.year
        is Period.Month -> YearMonth.from(Instant.ofEpochMilli(ts).atZone(zone)) == p.ym
    }

    // Previous period of the same length, for comparison.
    fun previous(p: Period): Period? = when (p) {
        is Period.All -> null
        is Period.Year -> Period.Year(p.year - 1)
        is Period.Month -> Period.Month(p.ym.minusMonths(1))
    }

    // Available months: from the first booking month until today, at most 24.
    fun months(transactions: List<Transaction>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<YearMonth> {
        val current = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
        val first = transactions.minOfOrNull { it.ts }?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(zone)) } ?: current
        val out = mutableListOf<YearMonth>()
        var m = current
        while (m >= first && out.size < 24) { out += m; m = m.minusMonths(1) }
        return out.reversed()
    }

    // INCOME: SALES per security, DEPOSITS, EARNINGS (DIVIDENDS and INTEREST), REFUNDS
    // EXPENSES: FEES, TAXES, WITHDRAWALS
    // INVESTMENTS: PURCHASES and PLANS per security
    fun tree(transactions: List<Transaction>, period: Period, zone: ZoneId = ZoneId.systemDefault()): Node {
        // [0.90] In a foreign currency every booking counts at the rate of its day (VerkaufTagKurs.factorOn); euro display unchanged.
        val txs = transactions.filter { inPeriod(it.ts, period, zone) }.map { t ->
            val k = VerkaufTagKurs.factorOn(t.ts)
            if (k == 1.0) t else t.copy(amount = t.amount * k, tax = t.tax * k)
        }

        fun bySecurity(id: String, list: List<Transaction>, amountOf: (Transaction) -> Double): Node {
            val groups = list.groupBy { it.symbol.ifBlank { it.title } }
            val children = groups.map { (sym, l) ->
                Node("SEC:$sym", l.sumOf(amountOf), symbol = l.first().symbol, name = l.first().title, count = l.size)
            }.filter { it.amount > 0 }.sortedByDescending { it.amount }
            return Node(id, children.sumOf { it.amount }, children, count = list.size)
        }

        val sales = bySecurity("SALES", txs.filter { it.type == TxType.SELL }) { it.amount + it.tax }
        val deposits = txs.filter { it.type == TxType.DEPOSIT }.let { Node("DEPOSITS", it.sumOf { t -> t.amount }, count = it.size) }
        val dividends = bySecurity("DIVIDENDS", txs.filter { it.type == TxType.DIVIDEND }) { it.amount + it.tax }
        val interest = txs.filter { it.type == TxType.INTEREST }.let { Node("INTEREST", it.sumOf { t -> t.amount + t.tax }, count = it.size) }
        val earnings = Node("EARNINGS", dividends.amount + interest.amount, listOf(dividends, interest).filter { it.amount > 0 }, count = dividends.count + interest.count)
        // Repayments before taxes like sales; the tax is under TAXES (a refund reduces it there).
        val refunds = bySecurity("REFUNDS", txs.filter { (it.type == TxType.KNOCKOUT || it.type == TxType.EXPIRY) && it.amount + it.tax > 0 }) { it.amount + it.tax }
        // Tax: tax paid under expenses, refunds under income; this way no item stays negative
        val taxRefunds = Node("TAX_REFUNDS", txs.sumOf { max(0.0, -it.tax) }, count = txs.count { it.tax < 0 })
        val income = Node("INCOME", sales.amount + deposits.amount + earnings.amount + refunds.amount + taxRefunds.amount,
            listOf(sales, deposits, earnings, refunds, taxRefunds).filter { it.amount > 0 })

        val fees = txs.filter { it.type == TxType.FEE }.let { Node("FEES", -it.sumOf { t -> t.amount }, count = it.size) }
        val taxes = Node("TAXES", txs.sumOf { max(0.0, it.tax) }, count = txs.count { it.tax > 0 })
        val withdrawals = txs.filter { it.type == TxType.WITHDRAWAL }.let { Node("WITHDRAWALS", -it.sumOf { t -> t.amount }, count = it.size) }
        val expenses = Node("EXPENSES", fees.amount + taxes.amount + withdrawals.amount, listOf(fees, taxes, withdrawals).filter { it.amount > 0 })

        // Transferred positions are not a cash flow and do not count here. Buyback and settlement of sold
        // options at expiry count like purchases, before taxes (a refund is under income).
        val buys = txs.filter { it.type == TxType.BUY && it.tag != "TRANSFER_IN" } +
            txs.filter { it.type == TxType.EXPIRY && it.verkaufteOption && it.amount + it.tax < 0 }
        val plans = bySecurity("PLANS", buys.filter { it.via == "PLAN" || it.subtitle.startsWith("Sparplan") }) { -(it.amount + it.tax) }
        val purchases = bySecurity("PURCHASES", buys.filter { !(it.via == "PLAN" || it.subtitle.startsWith("Sparplan")) }) { -(it.amount + it.tax) }
        val investments = Node("INVESTMENTS", purchases.amount + plans.amount, listOf(purchases, plans).filter { it.amount > 0 })

        return Node("ROOT", income.amount + expenses.amount + investments.amount, listOf(income, expenses, investments).filter { it.amount > 0 })
    }

    fun net(root: Node): Double =
        (root.children.firstOrNull { it.id == "INCOME" }?.amount ?: 0.0) -
            (root.children.firstOrNull { it.id == "EXPENSES" }?.amount ?: 0.0) -
            (root.children.firstOrNull { it.id == "INVESTMENTS" }?.amount ?: 0.0)

    // Savings rate in percent of income.
    fun investRate(root: Node): Double {
        val income = root.children.firstOrNull { it.id == "INCOME" }?.amount ?: 0.0
        val inv = root.children.firstOrNull { it.id == "INVESTMENTS" }?.amount ?: 0.0
        return if (income > 0) inv / income * 100.0 else 0.0
    }

    fun find(root: Node, id: String): Node? {
        if (root.id == id) return root
        for (c in root.children) find(c, id)?.let { return it }
        return null
    }

    // Circle packing: the largest bubble in the middle, the others on a spiral at the first free spot.
    // The area is proportional to the amount, with a minimum radius for the label.
    // Result in units that the caller scales to its area.
    data class Bubble(val node: Node, val x: Double, val y: Double, val r: Double)

    // reihenfolge: IDs of the previous packing (in its placement order). Known IDs are placed first and in
    // this order, new ones after that by amount. So the layout stays similar when the period changes and the
    // circles glide a short way instead of jumping. Without it: largest bubble in the middle.
    fun pack(nodes: List<Node>, minR: Double = 0.22, maxR: Double = 1.0, reihenfolge: List<String> = emptyList()): List<Bubble> {
        val nachBetrag = nodes.filter { it.amount > 0 }.sortedByDescending { it.amount }
        if (nachBetrag.isEmpty()) return emptyList()
        val maxAmount = nachBetrag.first().amount
        val rang = reihenfolge.withIndex().associate { (i, id) -> id to i }
        val sorted = if (rang.isEmpty()) nachBetrag else nachBetrag.sortedBy { rang[it.id] ?: Int.MAX_VALUE }
        val radii = sorted.map { n -> (Math.sqrt(n.amount / maxAmount) * maxR).coerceAtLeast(minR) }
        val placed = mutableListOf<Bubble>()
        placed += Bubble(sorted[0], 0.0, 0.0, radii[0])
        for (i in 1 until sorted.size) {
            val r = radii[i]
            var best: Bubble? = null
            var angle = 0.0
            var dist = 0.0
            while (best == null && dist < 20) {
                val x = Math.cos(angle) * dist
                val y = Math.sin(angle) * dist
                val free = placed.all { b -> Math.hypot(b.x - x, b.y - y) >= b.r + r + 0.03 }
                if (free) best = Bubble(sorted[i], x, y, r)
                angle += 0.25
                dist += 0.012
            }
            placed += best ?: Bubble(sorted[i], dist, 0.0, r)
        }
        // Center of gravity to the origin
        val cx = placed.sumOf { it.x } / placed.size
        val cy = placed.sumOf { it.y } / placed.size
        return placed.map { it.copy(x = it.x - cx, y = it.y - cy) }
    }

    // Period change by swiping: richtung +1 = next, -1 = previous period. At the edges the index stays.
    // Since 0.84 several steps are possible (long swipe), the index stays between the first and last period.
    fun changeOver(index: Int, richtung: Int, anzahl: Int): Int =
        if (anzahl <= 0) 0 else (index + richtung).coerceIn(0, anzahl - 1)

    // State of the swipe gesture: shown period and remainder of the offset (between -1 and 1).
    data class Zug(val index: Int, val versatz: Double)

    // Swiping over several periods (0.84): when the offset reaches 1 (or -1), the period moves on by one in the middle of the
    // gesture and the remainder of the offset stays. At the first and last period the offset toward
    // the edge stays at zero.
    fun dragTarget(index: Int, versatz: Double, anzahl: Int): Zug {
        if (anzahl <= 0) return Zug(0, 0.0)
        var i = index.coerceIn(0, anzahl - 1)
        var v = versatz
        while (v >= 1.0 && i < anzahl - 1) { i++; v -= 1.0 }
        while (v <= -1.0 && i > 0) { i--; v += 1.0 }
        if (v > 0 && i >= anzahl - 1) v = 0.0
        if (v < 0 && i <= 0) v = 0.0
        return Zug(i, v)
    }

    // On release: number of periods that distance and momentum still add (positive = forward), so
    // that the movement snaps into the next period. From 0.3 of the next distance it counts, capped at the edge.
    fun swipeSteps(versatz: Double, tempo: Double, index: Int, anzahl: Int): Int {
        if (anzahl <= 0) return 0
        val p = versatz + tempo * 0.12
        val a = Math.abs(p)
        val ganz = Math.floor(a).toInt()
        val n = ganz + if (a - ganz >= 0.3) 1 else 0
        val s = if (p >= 0) n else -n
        return changeOver(index, s, anzahl) - index
    }

    // Enclosing rectangle of a packing in packing units
    data class Huelle(val minX: Double, val maxX: Double, val minY: Double, val maxY: Double) {
        val breite: Double get() = (maxX - minX).coerceAtLeast(0.1)
        val hoehe: Double get() = (maxY - minY).coerceAtLeast(0.1)
        val mitteX: Double get() = (minX + maxX) / 2
        val mitteY: Double get() = (minY + maxY) / 2
    }

    fun bubbleBounds(b: List<Bubble>): Huelle? =
        if (b.isEmpty()) null else Huelle(b.minOf { it.x - it.r }, b.maxOf { it.x + it.r }, b.minOf { it.y - it.r }, b.maxOf { it.y + it.r })

    fun interpolateBounds(a: Huelle, b: Huelle, t: Double) = Huelle(
        a.minX + (b.minX - a.minX) * t, a.maxX + (b.maxX - a.maxX) * t,
        a.minY + (b.minY - a.minY) * t, a.maxY + (b.maxY - a.maxY) * t,
    )

    // Matching of old and new circles via the ID: von and nach set = glides, only nach = grows from 0,
    // only von = shrinks to 0 and disappears. New and remaining ones come before the disappearing ones.
    data class Uebergang(val id: String, val von: Bubble?, val nach: Bubble?) {
        // State at progress t (0 = old, 1 = new); radius never negative, even if a spring overshoots
        fun bei(t: Double): Bubble {
            val a = von; val b = nach
            return when {
                a != null && b != null -> Bubble(b.node, a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, (a.r + (b.r - a.r) * t).coerceAtLeast(0.0))
                b != null -> Bubble(b.node, b.x, b.y, (b.r * t).coerceAtLeast(0.0))
                else -> Bubble(a!!.node, a.x, a.y, (a.r * (1 - t)).coerceAtLeast(0.0))
            }
        }
    }

    // Intermediate state while swiping (0.81): basis is the circle in the shown period, ziel the same circle in the
    // neighboring period, s the fraction of the swipe distance (0 to 1). Both there: position and radius blend into each other.
    // Only ziel: grows from zero. Only basis: shrinks to zero. Neither of the two: null.
    fun shiftedSeries(basis: Bubble?, ziel: Bubble?, s: Double): Bubble? {
        val k = s.coerceIn(0.0, 1.0)
        return when {
            basis != null && ziel != null ->
                Bubble(ziel.node, basis.x + (ziel.x - basis.x) * k, basis.y + (ziel.y - basis.y) * k, (basis.r + (ziel.r - basis.r) * k).coerceAtLeast(0.0))
            ziel != null -> Bubble(ziel.node, ziel.x, ziel.y, ziel.r * k)
            basis != null -> Bubble(basis.node, basis.x, basis.y, basis.r * (1 - k))
            else -> null
        }
    }

    // Offset of the swipe gesture as a fraction of the width: positive = toward the next period, negative = previous.
    // Without a neighbor on this side the offset stays at zero.
    fun limited(versatz: Double, hatVorigen: Boolean, hatNaechsten: Boolean): Double = when {
        versatz > 0 -> if (hatNaechsten) versatz.coerceAtMost(1.0) else 0.0
        versatz < 0 -> if (hatVorigen) versatz.coerceAtLeast(-1.0) else 0.0
        else -> 0.0
    }

    // Where the movement goes on release: +1 next, -1 previous period, 0 back. As with a pager,
    // distance plus some momentum counts (tempo in widths per second, positive = toward next); from a
    // third of the way it switches.
    fun swipeDestination(versatz: Double, tempo: Double, hatVorigen: Boolean, hatNaechsten: Boolean): Int {
        val projiziert = versatz + tempo * 0.12
        return when {
            projiziert >= 0.3 && hatNaechsten -> 1
            projiziert <= -0.3 && hatVorigen -> -1
            else -> 0
        }
    }

    fun isTickerTransition(alt: List<Bubble>, neu: List<Bubble>): List<Uebergang> {
        val altNachId = alt.associateBy { it.node.id }
        val neuIds = neu.mapTo(HashSet()) { it.node.id }
        return neu.map { Uebergang(it.node.id, altNachId[it.node.id], it) } +
            alt.filter { it.node.id !in neuIds }.map { Uebergang(it.node.id, it, null) }
    }
}

