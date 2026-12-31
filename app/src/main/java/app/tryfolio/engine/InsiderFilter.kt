package app.tryfolio.engine

import app.tryfolio.market.SecInsider

// Filters for the list of insider transactions (since 5.92): direction, role, size, period, sector, country and
// cluster buys. Sector and country come from the app's catalogue and are passed as functions, so that the
// calculation stays testable without the catalogue.
object InsiderFilter {

    enum class Richtung { ALLE, KAEUFE, VERKAEUFE }

    // Size tiers in US dollars.
    val GROESSEN = listOf(0.0, 100_000.0, 1_000_000.0, 10_000_000.0)

    // Periods in days, 0 = all (the data go back 18 months).
    val ZEITRAEUME = listOf(7, 30, 90, 0)

    data class Auswahl(
        val richtung: Richtung = Richtung.ALLE,
        val rollen: Set<InsiderTrend.Rolle> = emptySet(),
        val mindestens: Double = 0.0,
        val tage: Int = 0,
        val branche: String? = null,
        val land: String? = null,
        val nurCluster: Boolean = false,
        // Hide sales from pre-arranged plans (Rule 10b5-1).
        val ohnePlan: Boolean = false,
    ) {
        // Number of set filters other than the direction, for the badge on the filter button.
        val aktiv: Int
            get() = listOf(rollen.isNotEmpty(), mindestens > 0, tage > 0, branche != null, land != null, nurCluster, ohnePlan).count { it }
    }

    // Transactions matching the selection. heute as JJJJ-MM-TT; cluster are the symbols with a cluster buy.
    fun filterItems(
        liste: List<SecInsider.Geschaeft>,
        a: Auswahl,
        heute: String,
        branche: (String) -> String?,
        land: (String) -> String?,
        cluster: Set<String>,
    ): List<SecInsider.Geschaeft> {
        val ab = if (a.tage > 0) java.time.LocalDate.parse(heute).minusDays(a.tage.toLong()).toString() else ""
        return liste.filter { g ->
            (a.richtung == Richtung.ALLE || (a.richtung == Richtung.KAEUFE) == g.kauf) &&
                (a.rollen.isEmpty() || g.rolle in a.rollen) &&
                g.wert >= a.mindestens &&
                g.d >= ab &&
                (a.branche == null || branche(g.k) == a.branche) &&
                (a.land == null || (land(g.k) ?: "US") == a.land) &&
                (!a.nurCluster || g.k in cluster) &&
                (!a.ohnePlan || !g.plan)
        }
    }

    // Sectors and countries that occur in the list, most frequent first: only they are offered for selection.
    fun mostFrequent(liste: List<SecInsider.Geschaeft>, schluessel: (String) -> String?): List<String> =
        liste.mapNotNull { schluessel(it.k) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
}
