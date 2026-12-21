package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.Einzahlplan
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

// Monthly virtual deposit (since 5.91). Booked like a normal deposit, with via = "PLAN".
// The scheduler calls ausfuehren before the savings plans so that the money is already available to them on the same day.
// Missed months (app not opened for a long time) are caught up, each month exactly once.
object Einzahlplaene {

    // At most this many months are caught up at once.
    const val MAX_NACHHOLEN = 24

    private fun datum(ts: Long): LocalDate = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

    // Month as year x 12 + month, consecutive months differ by 1.
    fun monat(ts: Long): Int = datum(ts).let { it.year * 12 + it.monthValue }

    private fun monat(d: LocalDate): Int = d.year * 12 + d.monthValue

    // Execution day in month m; in short months the last day.
    private fun faelligTag(tag: Int, m: Int): Int {
        val jahr = (m - 1) / 12
        val mon = (m - 1) % 12 + 1
        return minOf(tag.coerceIn(1, 31), YearMonth.of(jahr, mon).lengthOfMonth())
    }

    // Last month that counts as done when creating or resuming: if the day in this month has already been
    // reached or passed, it starts next month, otherwise still in this one.
    fun startMonat(tag: Int, now: Long): Int {
        val d = datum(now)
        val m = monat(d)
        return if (d.dayOfMonth < faelligTag(tag, m)) m - 1 else m
    }

    fun neu(betrag: Double, tag: Int, now: Long): Einzahlplan =
        Einzahlplan(betrag = betrag, tag = tag.coerceIn(1, 31), letzterMonat = startMonat(tag, now), erstellt = now)

    // After a pause: the months of the pause are not caught up.
    fun fortsetzen(plan: Einzahlplan, now: Long): Einzahlplan =
        plan.copy(pausiert = false, letzterMonat = maxOf(plan.letzterMonat, startMonat(plan.tag, now)))

    // Change amount or day; months already booked stay booked.
    fun aendern(plan: Einzahlplan, betrag: Double, tag: Int, now: Long): Einzahlplan =
        plan.copy(betrag = betrag, tag = tag.coerceIn(1, 31), letzterMonat = maxOf(plan.letzterMonat, startMonat(tag, now)))

    // Months to be booked at time now, ascending. Empty when paused or with an invalid amount.
    fun faelligeMonate(plan: Einzahlplan, now: Long): List<Int> {
        if (plan.pausiert || !plan.betrag.isFinite() || plan.betrag <= 0) return emptyList()
        val d = datum(now)
        val jetzt = monat(d)
        val bis = if (d.dayOfMonth >= faelligTag(plan.tag, jetzt)) jetzt else jetzt - 1
        if (bis <= plan.letzterMonat) return emptyList()
        return (maxOf(plan.letzterMonat + 1, bis - MAX_NACHHOLEN + 1)..bis).toList()
    }

    // Next execution day (midnight, local time); 0 when paused.
    fun naechste(plan: Einzahlplan, now: Long): Long {
        if (plan.pausiert) return 0L
        val m = maxOf(plan.letzterMonat + 1, monat(now))
        val jahr = (m - 1) / 12
        val mon = (m - 1) % 12 + 1
        return LocalDate.of(jahr, mon, faelligTag(plan.tag, m)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    // Start of the execution day in month m (local time).
    fun termin(tag: Int, m: Int): Long =
        LocalDate.of((m - 1) / 12, (m - 1) % 12 + 1, faelligTag(tag, m)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    // Books exactly month m with timestamp ts: for months that were due during a pause of the app and are caught up with
    // their date.
    fun buchen(account: Account, m: Int, ts: Long): Account {
        val plan = account.einzahlplan ?: return account
        if (plan.pausiert || m <= plan.letzterMonat || !plan.betrag.isFinite() || plan.betrag <= 0) return account
        val a = Trading.deposit(account, plan.betrag, ts, via = "PLAN")
        if (a === account) return account
        return a.copy(einzahlplan = plan.copy(letzterMonat = m, ausfuehrungen = plan.ausfuehrungen + 1, summe = plan.summe + plan.betrag))
    }

    // Books all due months as deposits.
    fun ausfuehren(account: Account, now: Long): Account {
        val plan = account.einzahlplan ?: return account
        val monate = faelligeMonate(plan, now)
        if (monate.isEmpty()) return account
        var a = account
        for (m in monate) a = Trading.deposit(a, plan.betrag, now, via = "PLAN")
        return a.copy(
            einzahlplan = plan.copy(
                letzterMonat = monate.last(),
                ausfuehrungen = plan.ausfuehrungen + monate.size,
                summe = plan.summe + plan.betrag * monate.size,
            ),
        )
    }
}
