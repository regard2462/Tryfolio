package app.tryfolio.engine

import org.junit.Assert.*
import org.junit.Test

// Explanation of the trends per visible source and Hacker News only for tech stocks (5.97)
class Fassung597TrendsTest {
    @Test
    fun wikipediaOnlyWithoutReddit() {
        // Novo Nordisk: no Reddit row, so no Reddit sentence
        assertEquals(listOf(TrendsErklaerung.Teil.WIKIPEDIA), TrendsErklaerung.partsOf(TrendsErklaerung.Sichtbar(wikipedia = true)))
    }

    @Test
    fun redditWithHistory() {
        assertEquals(
            listOf(TrendsErklaerung.Teil.REDDIT, TrendsErklaerung.Teil.VERLAUF),
            TrendsErklaerung.partsOf(TrendsErklaerung.Sichtbar(redditApewisdom = true)),
        )
        assertEquals(
            listOf(TrendsErklaerung.Teil.REDDIT_DEUTSCH, TrendsErklaerung.Teil.VERLAUF),
            TrendsErklaerung.partsOf(TrendsErklaerung.Sichtbar(redditDeutsch = true)),
        )
        assertEquals(
            listOf(TrendsErklaerung.Teil.REDDIT, TrendsErklaerung.Teil.REDDIT_DEUTSCH, TrendsErklaerung.Teil.VERLAUF),
            TrendsErklaerung.partsOf(TrendsErklaerung.Sichtbar(redditApewisdom = true, redditDeutsch = true)),
        )
    }

    @Test
    fun namesSentenceOnlyWithOnlineSources() {
        assertEquals(
            listOf(TrendsErklaerung.Teil.MASTODON, TrendsErklaerung.Teil.NAMEN),
            TrendsErklaerung.partsOf(TrendsErklaerung.Sichtbar(mastodon = true)),
        )
        assertFalse(TrendsErklaerung.partsOf(TrendsErklaerung.Sichtbar(wikipedia = true, yahoo = true)).contains(TrendsErklaerung.Teil.NAMEN))
    }

    @Test
    fun allInRowOrder() {
        assertEquals(
            listOf(
                TrendsErklaerung.Teil.REDDIT,
                TrendsErklaerung.Teil.REDDIT_DEUTSCH,
                TrendsErklaerung.Teil.VERLAUF,
                TrendsErklaerung.Teil.BEITRAEGE,
                TrendsErklaerung.Teil.YAHOO,
                TrendsErklaerung.Teil.WIKIPEDIA,
                TrendsErklaerung.Teil.HACKER_NEWS,
                TrendsErklaerung.Teil.MASTODON,
                TrendsErklaerung.Teil.BLUESKY,
                TrendsErklaerung.Teil.NAMEN,
            ),
            TrendsErklaerung.partsOf(
                TrendsErklaerung.Sichtbar(
                    redditApewisdom = true, redditDeutsch = true, redditBeitraege = true,
                    yahoo = true, wikipedia = true, hackerNews = true, mastodon = true, bluesky = true,
                ),
            ),
        )
    }

    @Test
    fun emptyWhenNothingVisible() {
        assertTrue(TrendsErklaerung.partsOf(TrendsErklaerung.Sichtbar()).isEmpty())
    }

    @Test
    fun textWithoutEmptyParts() {
        assertEquals(
            "REDDIT WIKIPEDIA",
            TrendsErklaerung.text(listOf(TrendsErklaerung.Teil.REDDIT, TrendsErklaerung.Teil.VERLAUF, TrendsErklaerung.Teil.WIKIPEDIA)) {
                if (it == TrendsErklaerung.Teil.VERLAUF) "" else it.name
            },
        )
    }

    @Test
    fun hackerNewsOnlyForTech() {
        assertFalse(TrendsErklaerung.shouldShowHackerNews("Healthcare", 10, 5.0))
        // 0 posts, previously 0.3 per week: too few for a row
        assertFalse(TrendsErklaerung.shouldShowHackerNews("Technology", 0, 0.3))
        assertTrue(TrendsErklaerung.shouldShowHackerNews("Technology", 2, 1.0))
        assertTrue(TrendsErklaerung.shouldShowHackerNews("Communication Services", 3, 0.0))
        assertFalse(TrendsErklaerung.shouldShowHackerNews(null, 10, 5.0))
        assertFalse(TrendsErklaerung.shouldShowHackerNews("", 10, 5.0))
    }

    @Test
    fun showsHackerNewsForIpo() {
        assertTrue(TrendsErklaerung.showsHackerNewsForIpo(IpoBewertung.Branche.KI))
        assertTrue(TrendsErklaerung.showsHackerNewsForIpo(IpoBewertung.Branche.SOFTWARE))
        assertFalse(TrendsErklaerung.showsHackerNewsForIpo(IpoBewertung.Branche.BIOTECH))
        assertFalse(TrendsErklaerung.showsHackerNewsForIpo(null))
    }
}
