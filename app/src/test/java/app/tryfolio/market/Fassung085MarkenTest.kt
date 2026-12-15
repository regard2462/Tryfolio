package app.tryfolio.market

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085MarkenTest {
    @Test fun alphabetWirdAuchUnterGoogleGesucht() {
        val namen = FirmaName.namenDerSeite("ZZZTEST", "Alphabet", "Alphabet Inc.")
        assertTrue("Google" in namen)
        val schluessel = FirmaName.schluessel(namen)
        assertTrue(FirmaName.passt("GOOGLE PUBLIC SECTOR LLC", schluessel))
        assertTrue(FirmaName.passt("GOOGLE LLC", schluessel))
        assertFalse(FirmaName.passt("ALPHABET LANDSCAPING AND MAINTENANCE, LLC", schluessel))
    }

    @Test fun andereFirmenBekommenKeineMarke() {
        assertTrue(FirmaName.namenDerSeite("ZZZTEST", "Apple", "Apple Inc.").none { it == "Google" || it == "Facebook" })
    }
}
