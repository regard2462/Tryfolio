package app.tryfolio.engine

import app.tryfolio.market.Rss

// For which headlines the list computes type and named stock (with price line): the latest GRENZE and all from extra
// (leads of the Wichtigste tab, Depot tab, older headlines of one type). It used to be only the latest 200: with about
// 3000 reports a day they covered a good hour, older leads in the Wichtigste tab had neither symbol nor price line.
object NewsInfoAuswahl {
    const val GRENZE = 1000

    fun selectItems(eintraege: List<Rss.Eintrag>, extra: List<Rss.Eintrag>, grenze: Int = GRENZE): List<Rss.Eintrag> =
        (eintraege.sortedByDescending { it.zeit }.take(grenze) + extra).distinctBy { it.id }
}
