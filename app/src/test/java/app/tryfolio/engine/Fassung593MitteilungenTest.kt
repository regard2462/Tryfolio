// Version 5.93: fewer notifications by default. Before the marker bells drop out that are also followed
// (key k: or i:); the notification on the review is always off before the first save, after that
// the own choice applies.
package app.tryfolio.engine

import app.tryfolio.data.MITTEILUNG_WICHTIGE
import app.tryfolio.data.Settings
import app.tryfolio.data.readBells
import app.tryfolio.data.readReviewNotification
import org.junit.Assert.assertEquals
import org.junit.Test

class Fassung593MitteilungenTest {

    @Test fun followedKAndIBellsAreRemoved() {
        assertEquals("n:x\nr:y", readBells("k:a|b\ni:12\nn:x\nr:y\nk:z", "k:a|b\ni:12\nk:z", false))
    }

    @Test fun unfollowedBellStays() {
        assertEquals("k:q\nn:x", readBells("k:q\nn:x", "k:a|b", false))
    }

    @Test fun everythingStaysWithMarker() {
        assertEquals("k:a|b\nn:x", readBells("k:a|b\nn:x", "k:a|b", true))
    }

    @Test fun emptyInput() {
        assertEquals("", readBells("", "k:a|b", false))
    }

    @Test fun reviewAlwaysOffBeforeMarker() {
        assertEquals(false, readReviewNotification(true, false))
    }

    @Test fun reviewOffWithoutStoredChoice() {
        assertEquals(false, readReviewNotification(null, true))
    }

    @Test fun storedReviewChoiceApplies() {
        assertEquals(true, readReviewNotification(true, true))
        assertEquals(false, readReviewNotification(false, true))
    }

    @Test fun factoryDefaults() {
        assertEquals(false, Settings().rueckblickMitteilung)
        assertEquals(MITTEILUNG_WICHTIGE, Settings().newsMitteilung)
    }
}
