package app.tryfolio.engine

import app.tryfolio.engine.NewsThemen.Thema
import app.tryfolio.engine.WichtigThemen.Kat

// Topic filter of the news (0.88): the pills above the list. One pill per topic of the list, the most frequent first,
// the selected topic always visible (even if the list currently has no report for it). In the tab "Wichtigste" the
// categories of the topics are added (WichtigThemen.Kat). Pure calculation.
object NewsFilterPillen {

    // Topics with at least one report, by count descending, on a tie in the order of the topics
    fun themen(zaehlung: Map<Thema, Int>, gewaehlt: Thema?): List<Thema> {
        val sortiert = Thema.entries.filter { (zaehlung[it] ?: 0) > 0 }
            .sortedWith(compareByDescending<Thema> { zaehlung[it] ?: 0 }.thenBy { it.ordinal })
        return if (gewaehlt != null && gewaehlt !in sortiert) listOf(gewaehlt) + sortiert else sortiert
    }

    // How often each topic occurs in the reports (a report counts for each of its tags)
    fun zaehlen(marken: List<List<Thema>>): Map<Thema, Int> {
        val m = HashMap<Thema, Int>()
        for (l in marken) for (t in l) m[t] = (m[t] ?: 0) + 1
        return m
    }

    // Categories with at least one topic, in the order of the categories; the selected one stays visible
    fun kategorien(vorhanden: Collection<Kat>, gewaehlt: Kat?): List<Kat> {
        val l = Kat.entries.filter { it in vorhanden }
        return if (gewaehlt != null && gewaehlt !in l) listOf(gewaehlt) + l else l
    }

    // Only the topics of the category; null = all
    fun nachKategorie(liste: List<WichtigThemen.Thema>, kat: Kat?): List<WichtigThemen.Thema> =
        if (kat == null) liste else liste.filter { it.kat == kat }

    fun katVon(name: String?): Kat? = name?.let { n -> Kat.entries.firstOrNull { it.name == n } }
}
