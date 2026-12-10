package app.tryfolio.engine

import app.tryfolio.market.Rss

// Für welche Schlagzeilen die Liste Art und genannte Aktie (mit Kurszeile) rechnet: die jüngsten GRENZE und alle aus extra
// (Köpfe des Reiters Wichtigste, Reiter Depot, ältere Schlagzeilen einer Art). Früher waren es nur die jüngsten 200: bei etwa
// 3000 Meldungen am Tag deckten sie gut eine Stunde ab, ältere Köpfe im Reiter Wichtigste hatten weder Symbol noch Kurszeile.
object NewsInfoAuswahl {
    const val GRENZE = 1000

    fun auswaehlen(eintraege: List<Rss.Eintrag>, extra: List<Rss.Eintrag>, grenze: Int = GRENZE): List<Rss.Eintrag> =
        (eintraege.sortedByDescending { it.zeit }.take(grenze) + extra).distinctBy { it.id }
}
