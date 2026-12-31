package app.tryfolio.engine

// Explanation under the trends of a security (5.97): one clause per visible source, in the order of the rows.
// Plus when Hacker News appears.
object TrendsErklaerung {
    enum class Teil { REDDIT, REDDIT_DEUTSCH, VERLAUF, BEITRAEGE, YAHOO, WIKIPEDIA, HACKER_NEWS, MASTODON, BLUESKY, NAMEN }

    // Which rows of the trends card currently have data
    data class Sichtbar(
        val redditApewisdom: Boolean = false, val redditDeutsch: Boolean = false, val redditBeitraege: Boolean = false,
        val yahoo: Boolean = false, val wikipedia: Boolean = false, val hackerNews: Boolean = false,
        val mastodon: Boolean = false, val bluesky: Boolean = false,
    )

    // Only the visible parts, in the order of the rows on the card
    fun partsOf(s: Sichtbar): List<Teil> = buildList {
        if (s.redditApewisdom) add(Teil.REDDIT)
        if (s.redditDeutsch) add(Teil.REDDIT_DEUTSCH)
        if (s.redditApewisdom || s.redditDeutsch) add(Teil.VERLAUF)
        if (s.redditBeitraege) add(Teil.BEITRAEGE)
        if (s.yahoo) add(Teil.YAHOO)
        if (s.wikipedia) add(Teil.WIKIPEDIA)
        if (s.hackerNews) add(Teil.HACKER_NEWS)
        if (s.mastodon) add(Teil.MASTODON)
        if (s.bluesky) add(Teil.BLUESKY)
        if (s.hackerNews || s.mastodon || s.bluesky) add(Teil.NAMEN)
    }

    // Sentences per part, joined by spaces; empty ones are left out
    fun text(teile: List<Teil>, satz: (Teil) -> String): String = teile.map(satz).filter { it.isNotBlank() }.joinToString(" ")

    val TECHNIK_SEKTOREN = setOf("Technology", "Communication Services")
    const val HN_MINDESTENS = 3

    // Posts of the last five weeks: this week plus four weeks' average before
    // Hacker News is a forum about technology; for other securities it counts almost only words of the same name
    fun shouldShowHackerNews(sektor: String?, woche: Int, schnittVorher: Double): Boolean =
        sektor in TECHNIK_SEKTOREN && (woche + schnittVorher * 4) >= HN_MINDESTENS

    // On the IPO page only for AI and software companies
    fun showsHackerNewsForIpo(branche: IpoBewertung.Branche?): Boolean =
        branche == IpoBewertung.Branche.KI || branche == IpoBewertung.Branche.SOFTWARE
}
