package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.OrderStatus
import app.tryfolio.data.SavingsPlan
import app.tryfolio.data.TaxState
import app.tryfolio.data.Transaction
import app.tryfolio.data.TxType
import app.tryfolio.data.Wette

// Sync of two states of the same portfolio from different devices (0.88). Builds on Zusammenfuehren and catches what would be wrong there
// for the sync:
// - Two separately set up portfolios each have their own opening booking, Zusammenfuehren would add both balances.
//   An untouched portfolio (only opening booking, nothing bought) therefore adopts the state of the other device; if both have
//   own bookings and none in common, it remains a conflict (no merge, null).
// - A state without own bookings or with only known bookings brings only lists (watchlist, alerts, notes), never money.
// - What every device books itself has a different identifier per device: interest of a month, savings plan purchases of a day and the
//   monthly deposit, likewise the end of a bet, knock-out and expiry of a product, a stock split and an order that both
//   devices have executed. Such bookings count only once by kind, month or day (for savings plan purchases with security and amount in cents).
// - Deposit plan, accrued interest, bets and tax pots follow the adopted bookings, otherwise this device books them again.
// - An order that one device has executed does not stay open on the other; a savings plan adopts the state with the
//   later last run.
// Deleted items do not disappear on sync (union): a removed watchlist or a deleted portfolio comes back.
object AbgleichKonto {

    // Only the opening booking, nothing bought, no orders, CFDs or bets.
    fun isUntouched(a: Account): Boolean =
        a.positions.isEmpty() && a.orders.isEmpty() && a.cfds.isEmpty() && a.wetten.isEmpty() &&
            a.transactions.all { it.tag == "OPENING" }

    private const val TAG_MS = 86_400_000L

    private fun monthOf(ts: Long): Long {
        val d = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneOffset.UTC)
        return d.year * 12L + d.monthValue
    }

    // Bookings that every device creates itself: kind, month or day and security. null: ordinary booking (only the identifier counts).
    private fun selfBookedKey(t: Transaction): String? = when {
        t.type == TxType.INTEREST -> "zins|" + monthOf(t.ts)
        t.via == "PLAN" && t.type == TxType.DEPOSIT -> "einz|" + monthOf(t.ts)
        // With the amount in cents: two savings plans on the same security on the same day with different amounts are two bookings.
        // The day comes last (isAlreadyBooked checks the neighboring days).
        t.via == "PLAN" && t.type == TxType.BUY -> "plan|" + t.symbol + "|" + Math.round(kotlin.math.abs(t.amount) * 100.0) + "|" + (t.ts / TAG_MS)
        // A bet ends once (sold, won, lost, resolved), so does a product
        t.type == TxType.BET && t.tag != "BET_BUY" && t.key.isNotBlank() -> "wette|" + t.key
        t.type == TxType.KNOCKOUT || t.type == TxType.EXPIRY -> "ende|" + t.posKey
        t.type == TxType.SPLIT -> "split|" + t.symbol + "|" + (t.ts / TAG_MS)
        else -> null
    }

    // Like selfBookedKey, for savings plan purchases also the neighboring day (time zones)
    private fun isAlreadyBooked(t: Transaction, bekannt: Set<String>): Boolean {
        val k = selfBookedKey(t) ?: return false
        if (k in bekannt) return true
        if (k.startsWith("plan|")) {
            val tag = k.substringAfterLast('|').toLong()
            val kopf = k.substringBeforeLast('|')
            return "$kopf|${tag - 1}" in bekannt || "$kopf|${tag + 1}" in bekannt
        }
        return false
    }

    // The bookings of the other device without those that are already here (by identifier or as self-booked).
    private fun foreignBookings(alt: Account, neu: Account): List<Transaction> {
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        val bekannt = alt.transactions.mapNotNull { selfBookedKey(it) }.toHashSet()
        // At the edge of the limit, oldest bookings are missing: what is older than the oldest one known here was truncated there, not newly booked
        val grenze = if (alt.transactions.size >= Trading.MAX_BUCHUNGEN) alt.transactions.minOf { it.ts } else Long.MIN_VALUE
        // The same order executed on both devices: the bookings of the other one (purchase or sale including fee) are not added
        val hierAusgefuehrt = alt.orders.filter { it.status == OrderStatus.FILLED }.mapTo(HashSet()) { it.id }
        val doppelt = neu.orders.filter { it.status == OrderStatus.FILLED && it.id in hierAusgefuehrt }
        fun fromDuplicateOrder(t: Transaction) = doppelt.any { o ->
            t.ts == o.executedAt && (t.via == Trading.VIA_ORDER && t.posKey == o.key || t.type == TxType.FEE && t.note == o.symbol)
        }
        val aus = ArrayList<Transaction>()
        for (t in neu.transactions) {
            if (t.id in ids) { aus += t; continue }
            if (t.ts < grenze) continue
            if (isAlreadyBooked(t, bekannt) || fromDuplicateOrder(t)) continue
            aus += t
        }
        return aus
    }

    // Merge the state of neu into the portfolio alt. null: cannot be joined (no common booking, both with own bookings).
    // The result equals alt if neu brings nothing new.
    fun reconcile(alt: Account, neu: Account): Account? {
        if (alt == neu) return alt
        val gefiltert = neu.copy(transactions = foreignBookings(alt, neu))
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        val gemeinsam = gefiltert.transactions.any { it.id in ids }
        val fremdNeu = gefiltert.transactions.any { it.id !in ids }
        val ergebnis: Account = when {
            // Nothing booked by the other device (empty or everything already here): only lists
            neu.transactions.isEmpty() || !fremdNeu -> listsOnly(alt, gefiltert)
            // Nothing here yet: money, holdings and bookings come from there, lists from both
            alt.transactions.isEmpty() -> listsOnly(neu, alt.copy(transactions = emptyList())).let { it.copy(transactions = neu.transactions) }
            gemeinsam -> Zusammenfuehren.mergedAccounts(alt, gefiltert)
            isUntouched(neu) -> listsOnly(alt, gefiltert)
            isUntouched(alt) -> listsOnly(neu, alt)
            else -> return null
        }
        return reconciled(ergebnis, alt, neu)
    }

    // Lists (watchlist, alerts, notes, plans ...) of both, money, holdings, history and bookings from geld.
    // Zusammenfuehren.konten treats a state whose bookings are all known exactly like that; for this it is given a known booking.
    private fun listsOnly(geld: Account, andere: Account): Account {
        val bekannt = geld.transactions.firstOrNull()
            ?: return geld.copy(alerts = geld.alerts + andere.alerts.filter { a -> geld.alerts.none { it.id == a.id } })
        return Zusammenfuehren.mergedAccounts(geld, andere.copy(transactions = listOf(bekannt)))
    }

    // Reconcile orders and plans of both states (Zusammenfuehren keeps the local entry for equal identifiers)
    private fun reconciled(ergebnis: Account, alt: Account, neu: Account): Account {
        val alle = alt.orders + neu.orders
        // The state of an order that is further along: executed, cancelled or expired takes precedence over open
        val orders = ergebnis.orders.map { o ->
            if (o.status != OrderStatus.OPEN) o
            else alle.firstOrNull { it.id == o.id && it.status != OrderStatus.OPEN } ?: o
        }
        val plaene = ergebnis.plans.map { p -> laterPlan(p, neu.plans.firstOrNull { it.id == p.id }, alt.plans.firstOrNull { it.id == p.id }) }
        val ids = alt.transactions.mapTo(HashSet()) { it.id }
        val fremd = neu.transactions.mapTo(HashSet()) { it.id }.let { von -> ergebnis.transactions.filter { it.id !in ids && it.id in von } }
        // The deposit plan that is further along: its months are in the result as bookings
        val einzahlplan = listOfNotNull(ergebnis.einzahlplan, alt.einzahlplan, neu.einzahlplan).maxByOrNull { it.letzterMonat }
        // Interest that the other device has credited is no longer open here
        val zinsenVonDort = fremd.any { it.type == TxType.INTEREST } && neu.lastInterestDay >= alt.lastInterestDay
        return ergebnis.copy(
            orders = orders, plans = plaene, einzahlplan = einzahlplan,
            wetten = ergebnis.wetten.map { w -> betOf(w, alt, neu, fremd) },
            interestAccrued = if (zinsenVonDort) neu.interestAccrued else ergebnis.interestAccrued,
            lastInterestDay = if (zinsenVonDort) neu.lastInterestDay else ergebnis.lastInterestDay,
            tax = taxOf(ergebnis, alt, neu, fremd),
        )
    }

    // A bet open here: if ended on the other device, the end applies; if increased there, the shares are added
    private fun betOf(w: Wette, alt: Account, neu: Account, fremd: List<Transaction>): Wette {
        if (!w.offen || alt.wetten.none { it.id == w.id }) return w
        val dort = neu.wetten.firstOrNull { it.id == w.id } ?: return w
        if (!dort.offen) return dort
        val dazu = fremd.filter { it.type == TxType.BET && it.tag == "BET_BUY" && it.key == "pm:" + w.id }
        val anteile = w.anteile + dazu.sumOf { it.qty }
        if (dazu.isEmpty() || anteile <= 0.0) return w
        return w.copy(anteile = anteile, einstand = (w.einsatz - dazu.sumOf { it.amount }) / anteile)
    }

    // Tax pots cannot be recalculated exactly from the bookings. If only one device has taxed bookings that the other one
    // does not know, its state applies; if both do, that of the later year, otherwise the one with more such bookings.
    private fun taxOf(ergebnis: Account, alt: Account, neu: Account, fremd: List<Transaction>): TaxState {
        fun taxedCount(l: List<Transaction>) = l.count { it.realized != 0.0 || it.tax != 0.0 || it.type == TxType.DIVIDEND || it.type == TxType.INTEREST }
        val dort = taxedCount(fremd)
        if (dort == 0) return ergebnis.tax
        val ids = neu.transactions.mapTo(HashSet()) { it.id }
        val hier = taxedCount(alt.transactions.filter { it.id !in ids })
        return when {
            hier == 0 -> if (neu.tax.year >= alt.tax.year) neu.tax else alt.tax
            neu.tax.year != alt.tax.year -> if (neu.tax.year > alt.tax.year) neu.tax else alt.tax
            else -> if (dort > hier) neu.tax else alt.tax
        }
    }

    private fun laterPlan(p: SavingsPlan, a: SavingsPlan?, b: SavingsPlan?): SavingsPlan =
        listOfNotNull(p, a, b).maxByOrNull { it.lastRun } ?: p
}
