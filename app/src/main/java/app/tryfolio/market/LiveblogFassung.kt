package app.tryfolio.market

import app.tryfolio.engine.Liveblog

// Live blogs on wars in the open edition (0.89). ZDFheute with time, headline and link to the entry; the ZDF terms of use
// require consent for text parts, hence no teaser (same situation as with the ZDF feeds). The Guardian: title and
// link of the blog of the day from the topic feeds that the edition already reads. NZZ and Al Jazeera only as fixed link without fetch
// (Al Jazeera prohibits automated reading). Sources with history other than ZDFheute only on tapping their header, blog links (Guardian) when expanding the tile.
internal object LiveblogFassung {
    const val ANRISS = false

    fun sourcesOf(t: Liveblog.Thema): List<Liveblog.Quelle> = if (t == Liveblog.Thema.BOERSE || t == Liveblog.Thema.ZINSTAG) listOf(
        Liveblog.guardianMarketSource(t),
        Liveblog.ntvMarketSource(),
        Liveblog.cnbcLink(),
    ) else listOfNotNull(
        Liveblog.zdfSource(t),
        Liveblog.guardianSource(t),
        if (t == Liveblog.Thema.UKRAINE) Liveblog.nzzSource() else null,
        Liveblog.aljazeeraLink(t),
    )

    suspend fun loadFrom(q: Liveblog.Quelle): List<Liveblog.Eintrag>? = when (q.art) {
        Liveblog.ART_ZDF -> LiveblogAbruf.zdfSource(q)
        Liveblog.ART_LINK -> Liveblog.linkEntries(q)
        Liveblog.ART_GUARDIAN -> LiveblogAbruf.guardianSource(q)
        Liveblog.ART_NTV_BOERSE -> LiveblogAbruf.text(q.adresse, 600_000, LiveblogAbruf.RSS)?.let { Liveblog.parseNtvMarkets(it) }
        else -> null
    }
}
