package app.tryfolio.engine

import app.tryfolio.market.Rss

// Level view in the source sheet (0.88): the sources by rank instead of by house. Pure classification by provider and group of the
// source, without judgment about individual posts.
object QuellenStufe {
    enum class Stufe { FLAGGSCHIFF, AMTLICH, PRESSE, ANALYSEN, PORTALE }

    private val FLAGGSCHIFFE = setOf("ft", "wsj", "bloomberg", "economist", "reuters", "nyt", "ap")

    fun von(q: Rss.Quelle): Stufe = when {
        q.anbieter == Rss.Anbieter.AGENTUREN || q.gruppe in FLAGGSCHIFFE -> Stufe.FLAGGSCHIFF
        q.anbieter == Rss.Anbieter.NOTENBANKEN || q.anbieter == Rss.Anbieter.BEHOERDEN || q.anbieter == Rss.Anbieter.MITTEILUNGEN -> Stufe.AMTLICH
        q.anbieter == Rss.Anbieter.BRIEFE || q.kategorie == Rss.Kategorie.BLOGS || q.kategorie == Rss.Kategorie.BRIEFE -> Stufe.ANALYSEN
        q.anbieter in setOf(
            Rss.Anbieter.PRESSE, Rss.Anbieter.WELTPRESSE, Rss.Anbieter.SENDER, Rss.Anbieter.TAGESSCHAU, Rss.Anbieter.CNBC,
            Rss.Anbieter.GUARDIAN, Rss.Anbieter.TECHNIK, Rss.Anbieter.KRIEG, Rss.Anbieter.MARKETWATCH,
        ) -> Stufe.PRESSE
        else -> Stufe.PORTALE
    }

    // The sources per level in the order of the levels; empty levels are missing, the order within the level stays.
    fun gruppiert(quellen: List<Rss.Quelle>): List<Pair<Stufe, List<Rss.Quelle>>> {
        val je = quellen.groupBy { von(it) }
        return Stufe.entries.mapNotNull { s -> je[s]?.let { s to it } }
    }
}
