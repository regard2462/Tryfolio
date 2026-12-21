package app.tryfolio.market

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Fassung085MarkenTest {
    @Test fun alphabetAlsoSearchedUnderGoogle() {
        val namen = FirmaName.pageCompanyNames("ZZZTEST", "Alphabet", "Alphabet Inc.")
        assertTrue("Google" in namen)
        val schluessel = FirmaName.keyOf(namen)
        assertTrue(FirmaName.fitsTo("GOOGLE PUBLIC SECTOR LLC", schluessel))
        assertTrue(FirmaName.fitsTo("GOOGLE LLC", schluessel))
        assertFalse(FirmaName.fitsTo("ALPHABET LANDSCAPING AND MAINTENANCE, LLC", schluessel))
    }

    @Test fun otherCompaniesGetNoBrand() {
        assertTrue(FirmaName.pageCompanyNames("ZZZTEST", "Apple", "Apple Inc.").none { it == "Google" || it == "Facebook" })
    }
}
