package app.tryfolio.engine

import app.tryfolio.market.Zweitnotiz
import app.tryfolio.market.Zweitnotiz.Kandidat
import org.junit.Assert.assertEquals
import org.junit.Test

// Assignment of the German secondary listing: a thinly traded venue (Hanover, Hamburg) does not stick for 30 days.
// Example SK Hynix (000660.KS): HY9H.HA has four trades a day, HY9H.F hundreds.
class Fassung077ZweitnotizTest {
    private val tag = 86_400_000L

    @Test fun frankfurtIsValid30DaysOthersOne() {
        assertEquals(30 * tag, Zweitnotiz.deadlineForListing("HY9H.F"))
        assertEquals(tag, Zweitnotiz.deadlineForListing("HY9H.HA"))
        assertEquals(tag, Zweitnotiz.deadlineForListing("HY9H.HM"))
        assertEquals(tag, Zweitnotiz.deadlineForListing("HY9H.SG"))
        assertEquals(tag, Zweitnotiz.deadlineForListing(""))
    }

    @Test fun newSearchWithoutHitKeepsOldMapping() {
        assertEquals("HY9H.HA", Zweitnotiz.keepPreviousListing("HY9H.HA", ""))
        assertEquals("HY9H.F", Zweitnotiz.keepPreviousListing("HY9H.HA", "HY9H.F"))
        assertEquals("", Zweitnotiz.keepPreviousListing("", ""))
    }

    // Lookup of 11.11.2026 (prices in EUR, shortened): at a home price of 868 EUR (1,277,000 KRW) Frankfurt fits.
    private val treffer = listOf(
        Kandidat("HY9H.F", "FRA", 878.0), Kandidat("HY9H.SG", "STU", 878.0), Kandidat("HY9H.MU", "MUN", 888.0),
        Kandidat("HY9H.DU", "DUS", 884.0), Kandidat("HY9H.HM", "HAM", 844.0), Kandidat("HY9H.HA", "HAN", 870.0),
        Kandidat("HY9.F", "FRA", 130.0),
    )

    @Test fun frankfurtBeforeHanoverWhenBothMatch() {
        assertEquals("HY9H.F", Zweitnotiz.chooseListing(treffer, 868.0))
    }

    @Test fun nextVenueFollowsWhenFrankfurtDoesNotMatch() {
        // Frankfurt (878) and Stuttgart (878) deviate by more than 3 %, Hanover (870) does not
        val l = listOf(Kandidat("HY9H.F", "FRA", 878.0), Kandidat("HY9H.SG", "STU", 878.0), Kandidat("HY9H.HA", "HAN", 870.0))
        assertEquals("HY9H.HA", Zweitnotiz.chooseListing(l, 845.0))
        // on the next day with a matching home price the assignment is improved to Frankfurt
        assertEquals("HY9H.F", Zweitnotiz.keepPreviousListing("HY9H.HA", Zweitnotiz.chooseListing(l, 868.0).orEmpty()))
    }
}
