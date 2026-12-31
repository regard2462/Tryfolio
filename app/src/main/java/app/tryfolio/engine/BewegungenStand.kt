package app.tryfolio.engine

import app.tryfolio.data.Quote

// Status of the percentages in the lists „Größte Bewegungen“ (0.86). The percentages are the same as in the watchlist and on the
// security page (Quote.changePct). This calculation only says which period they refer to, so that the list can name it
// when it is not today's trading day.
object BewegungenStand {
    enum class Art { HEUTE, VORBOERSLICH, LETZTE_SITZUNG }

    // zeit: exchange time of the latest price of the last session, otherwise 0
    class Stand(val art: Art, val zeit: Long)

    private const val TAG_MS = 86_400_000L
    private const val NEW_YORK_MS = 5 * 3_600_000L

    // A price older than this span counts in no list (weekends and holidays included).
    const val MAX_ALTER_MS = 5 * TAG_MS

    // Freshness rule (0.88): a movement is current if its price is at most 16 hours old. A Friday price remains valid over the weekend
    // and on Monday until 4 a.m. New York time (at most 68 hours), until the next session begins. A price from the
    // future (more than five minutes) is never current. frisch (five days) remains the outer frame of the lists, so that they are not
    // empty on holidays; aktuell says whether the movement is still that of now.
    const val AKTUELL_MS = 16 * 3_600_000L
    const val UEBERTRAG_MS = 68 * 3_600_000L
    private const val ZUKUNFT_MS = 5 * 60_000L

    fun currentOne(zeit: Long, jetzt: Long): Boolean {
        if (zeit <= 0L) return false
        val alter = jetzt - zeit
        if (alter < -ZUKUNFT_MS) return false
        if (alter <= AKTUELL_MS) return true
        if (alter > UEBERTRAG_MS) return false
        val ny = java.time.ZoneId.of("America/New_York")
        val kurs = java.time.Instant.ofEpochMilli(zeit).atZone(ny)
        val nun = java.time.Instant.ofEpochMilli(jetzt).atZone(ny)
        if (kurs.dayOfWeek != java.time.DayOfWeek.FRIDAY) return false
        return when (nun.dayOfWeek) {
            java.time.DayOfWeek.SATURDAY, java.time.DayOfWeek.SUNDAY -> true
            java.time.DayOfWeek.MONDAY -> nun.hour < 4
            else -> false
        }
    }

    fun freshOne(q: Quote, jetzt: Long): Boolean = q.marketTime <= 0L || jetzt - q.marketTime <= MAX_ALTER_MS

    private fun timeOf(q: Quote): Long = q.marketTime.takeIf { it > 0L } ?: q.updatedAt

    private fun dayOf(ms: Long): Long = (ms - NEW_YORK_MS).floorDiv(TAG_MS)

    fun kindFor(q: Quote, jetzt: Long): Art {
        if (q.marketState.equals("PRE", true) && q.secondaryExchange.isEmpty()) return if (q.letzteSitzung) Art.LETZTE_SITZUNG else Art.VORBOERSLICH
        if (q.isOpen) return Art.HEUTE
        val z = timeOf(q)
        return if (z <= 0L || dayOf(z) == dayOf(jetzt)) Art.HEUTE else Art.LETZTE_SITZUNG
    }

    // Status of the displayed list: it applies if more than half of the entries share it, otherwise „heute“ applies.
    fun stateOf(kurse: List<Quote>, jetzt: Long): Stand {
        if (kurse.isEmpty()) return Stand(Art.HEUTE, 0L)
        val arten = kurse.map { kindFor(it, jetzt) }
        for (a in listOf(Art.VORBOERSLICH, Art.LETZTE_SITZUNG)) {
            if (arten.count { it == a } * 2 > arten.size) {
                val z = if (a == Art.LETZTE_SITZUNG) kurse.filterIndexed { i, _ -> arten[i] == a }.maxOf { timeOf(it) } else 0L
                return Stand(a, z)
            }
        }
        return Stand(Art.HEUTE, 0L)
    }
}
