package app.tryfolio.engine

// Numbers for notifications. Android replaces a notification with the same number; a counter that starts at the same
// value in every new process would let new notifications overwrite older unread ones. So the
// count starts at the current second and rises by one per notification.
object Mitteilungsnummer {

    private const val OBERGRENZE = 2_000_000_000L

    // Next number after letzte (0 = none yet in this process), jetztSek: seconds since 1970.
    fun nextAfter(letzte: Int, jetztSek: Long): Int {
        val basis = jetztSek.coerceAtLeast(1L) % OBERGRENZE
        val weiter = letzte.toLong() + 1
        return (if (weiter > basis && weiter < OBERGRENZE) weiter else basis).toInt()
    }
}
