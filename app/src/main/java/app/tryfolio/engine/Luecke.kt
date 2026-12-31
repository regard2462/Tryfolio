package app.tryfolio.engine

import java.time.LocalDate

// Gaps in snapshots (insider transactions of the SEC, BaFin and the EU registers): the stored state reaches up to
// one day (stand). If the app later only fetches the last weeks, a hole remains between the state and the start of the fetched
// period. Instead of concealing it, the app remembers the span and shows "Daten bis TT.MM.JJJJ" including the gap.
object Luecke {

    // Span without data: von is the last day with data before the hole, bis the first day of the fetched data.
    data class Spanne(val von: String, val bis: String) {
        val leer: Boolean get() = von.isEmpty() || bis.isEmpty()
    }

    // How many days between the state and the start of the fetch count as gapless (weekends, filing deadlines).
    const val TOLERANZ_TAGE = 4

    private fun dayOf(s: String): Long? = runCatching { LocalDate.parse(s).toEpochDay() }.getOrNull()

    // Result of a fetch that reaches without gaps from abdeckungAb to today: the new state (today) and the gap.
    // If the fetch starts later than stand + Toleranz, a gap from stand to abdeckungAb arises (or grows).
    // A fetch that reaches back before the start of the old gap closes it.
    fun rangeAfterFetch(stand: String, alt: Spanne?, abdeckungAb: String, heute: String): Pair<String, Spanne?> {
        val s = dayOf(stand)
        val ab = dayOf(abdeckungAb) ?: return heute to alt?.takeIf { !it.leer }
        var luecke: Spanne? = alt?.takeIf { !it.leer }
        // Without a readable state no gap can be quantified
        if (s != null && ab - s > TOLERANZ_TAGE) {
            luecke = if (luecke == null) Spanne(stand, abdeckungAb)
            else Spanne(minOf(luecke.von, stand), maxOf(luecke.bis, abdeckungAb))
        }
        // If the fetch reaches back before the old gap, it is filled
        luecke?.let { l -> val lv = dayOf(l.von); if (lv != null && ab <= lv + TOLERANZ_TAGE) luecke = null }
        return heute to luecke
    }

    // Start of the period a fetch gets: from the state (three days buffer), at most maxTage back; if the state lies
    // further back, the fetch starts maxTage before today and a gap arises.
    fun fetchStart(stand: String, heute: String, maxTage: Int, ohneStand: Int): String {
        val h = dayOf(heute) ?: return heute
        val s = dayOf(stand)
        val frueh = h - maxTage
        val von = if (s == null) h - ohneStand else maxOf(s - 3, frueh)
        return LocalDate.ofEpochDay(von).toString()
    }

    // What the page shows: date of the data and, if present, the gap (data until, gap from to).
    class Anzeige(val bis: String, val luecke: Spanne?)

    fun displayOf(stand: String, luecke: Spanne?): Anzeige? =
        if (dayOf(stand) == null) null else Anzeige(stand, luecke?.takeIf { !it.leer })
}
