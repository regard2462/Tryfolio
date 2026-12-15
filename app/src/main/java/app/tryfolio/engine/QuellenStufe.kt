package app.tryfolio.engine

import app.tryfolio.market.Rss

// Stufenansicht im Quellenblatt (0.88): die Quellen nach Rang statt nach Haus. Reine Einteilung nach Anbieter und Gruppe der
// Quelle, ohne Urteil ueber einzelne Beitraege.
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

    // Die Quellen je Stufe in der Reihenfolge der Stufen; leere Stufen fehlen, die Reihenfolge in der Stufe bleibt.
    fun gruppiert(quellen: List<Rss.Quelle>): List<Pair<Stufe, List<Rss.Quelle>>> {
        val je = quellen.groupBy { von(it) }
        return Stufe.entries.mapNotNull { s -> je[s]?.let { s to it } }
    }
}
