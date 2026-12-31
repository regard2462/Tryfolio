package app.tryfolio.engine

import app.tryfolio.engine.QuellenFragen.Frage
import org.junit.Assert.assertEquals
import org.junit.Test

// Order of the one-time questions, also after skipping the quick start guide
class Fassung087QuellenFragenTest {
    @Test fun yahooComesFirstAfterSkipping() {
        // Quick start guide skipped: set up, no question answered
        assertEquals(Frage.YAHOO, QuellenFragen.nextAfter(true, false, false, false))
    }

    @Test fun thenTheLogoQuestion() {
        assertEquals(Frage.LOGOS, QuellenFragen.nextAfter(true, true, false, false))
    }

    @Test fun neverTwoAtOnceAndNotBeforeSetup() {
        assertEquals(Frage.KEINE, QuellenFragen.nextAfter(false, false, false, false))
        for (y in listOf(false, true)) for (l in listOf(false, true)) for (e in listOf(false, true)) {
            val f = QuellenFragen.nextAfter(true, y, l, e)
            if (!y) assertEquals(Frage.YAHOO, f)
        }
    }

    @Test fun quietOnceAnswered() {
        assertEquals(Frage.KEINE, QuellenFragen.nextAfter(true, true, true, false))
        assertEquals(Frage.KEINE, QuellenFragen.nextAfter(true, true, false, true))
    }
}
