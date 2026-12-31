package app.tryfolio.engine

import app.tryfolio.ui.captionText
import org.junit.Assert.assertEquals
import org.junit.Test

// Tests on the polish (5.96): labels keep number and unit together.
class Fassung596FeinschliffTest {

    private val nbsp = "\u00A0"

    // Number and following word as well as „S&P 500“ are joined with a non-breaking space, otherwise everything stays the same
    @Test
    fun captionFor() {
        assertEquals("Meldungen (12${nbsp}Monate)", captionText("Meldungen (12 Monate)"))
        assertEquals("Filings (12${nbsp}months)", captionText("Filings (12 months)"))
        assertEquals("besser als S&P${nbsp}500", captionText("besser als S&P 500"))
        assertEquals("in 3${nbsp}Monaten", captionText("in 3 Monaten"))
        assertEquals("Käufe (geschätzt)", captionText("Käufe (geschätzt)"))
        // Number before a percent sign or punctuation mark stays separable
        assertEquals("3 % mehr", captionText("3 % mehr"))
        assertEquals("", captionText(""))
    }
}
