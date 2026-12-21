package app.tryfolio.engine

import java.time.LocalDate

// Central clock: everything that depends on the date and is to be tested asks here instead of the system clock. In operation
// this is the system clock; tests move it forward (time travel).
object Uhr {
    @Volatile private var versatzMs = 0L

    fun nowValue(): Long = System.currentTimeMillis() + versatzMs

    // Today's date according to UTC.
    fun heute(): LocalDate = LocalDate.ofEpochDay(Math.floorDiv(nowValue(), 86_400_000L))

    // Only for tests: move the clock forward by tage days (0: system clock).
    internal fun advanceDays(tage: Long) { versatzMs = tage * 86_400_000L }
}
