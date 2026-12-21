package app.tryfolio.engine

import app.tryfolio.ui.beschriftungsText
import org.junit.Assert.assertEquals
import org.junit.Test

// Tests on the polish (5.96): labels keep number and unit together.
class Fassung596FeinschliffTest {

    private val nbsp = "\u00A0"

    // Number and following word as well as „S&P 500“ are joined with a non-breaking space, otherwise everything stays the same
    @Test
    fun beschriftung() {
        assertEquals("Meldungen (12${nbsp}Monate)", beschriftungsText("Meldungen (12 Monate)"))
        assertEquals("Filings (12${nbsp}months)", beschriftungsText("Filings (12 months)"))
        assertEquals("besser als S&P${nbsp}500", beschriftungsText("besser als S&P 500"))
        assertEquals("in 3${nbsp}Monaten", beschriftungsText("in 3 Monaten"))
        assertEquals("Käufe (geschätzt)", beschriftungsText("Käufe (geschätzt)"))
        // Number before a percent sign or punctuation mark stays separable
        assertEquals("3 % mehr", beschriftungsText("3 % mehr"))
        assertEquals("", beschriftungsText(""))
    }
}
