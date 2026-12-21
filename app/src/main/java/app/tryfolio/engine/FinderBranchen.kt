package app.tryfolio.engine

// Discover by industry in the stock finder (0.77): the securities of the chosen market grouped by industry, ranked within each industry by
// total score. Small industries with fewer than MIN_WERTE securities together form one group (key
// SAMMEL) if they amount to at least MIN_WERTE, otherwise they are dropped. Pure calculation.
object FinderBranchen {

    const val MIN_WERTE = 5

    // key of the combined small industries.
    const val SAMMEL = ""

    // all securities of the group, best first; staerke is the average of the three best (order of the groups).
    class Gruppe(val branche: String, val werte: List<Aktienfinder.Ergebnis>) {
        val staerke: Double = werte.take(3).map { it.gesamt }.average()
    }

    fun groupsOf(liste: List<Aktienfinder.Ergebnis>): List<Gruppe> {
        val je = liste.filter { it.daten.branche.isNotBlank() }.groupBy { it.daten.branche }
        val (gross, klein) = je.entries.partition { it.value.size >= MIN_WERTE }
        val rest = klein.flatMap { it.value }
        val alle = gross.map { it.key to it.value } + if (rest.size >= MIN_WERTE) listOf(SAMMEL to rest) else emptyList()
        return alle.map { (b, l) -> Gruppe(b, l.sortedWith(compareByDescending<Aktienfinder.Ergebnis> { it.gesamt }.thenBy { it.symbol })) }
            .sortedWith(compareByDescending<Gruppe> { it.staerke }.thenBy { it.branche })
    }

    // the strongest good reason of a security; without a good reason the first one.
    fun groundFor(e: Aktienfinder.Ergebnis): Aktienfinder.Grund? = e.gruende.firstOrNull { it.gut } ?: e.gruende.firstOrNull()
}
