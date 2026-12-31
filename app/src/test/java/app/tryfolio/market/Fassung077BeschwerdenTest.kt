package app.tryfolio.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Version 0.77: link to the CFPB complaint database.
class Fassung077BeschwerdenTest {

    @Test fun urlWithCleanedName() {
        assertEquals(
            "https://www.consumerfinance.gov/data-research/consumer-complaints/search/?searchField=company&searchText=JPMORGAN+CHASE&from=0&size=25",
            Verbraucherbeschwerden.addressFrom("JPMorgan Chase & Co."),
        )
        assertEquals(
            "https://www.consumerfinance.gov/data-research/consumer-complaints/search/?searchField=company&searchText=WELLS+FARGO&from=0&size=25",
            Verbraucherbeschwerden.addressFrom("Wells Fargo & Company"),
        )
        assertNull(Verbraucherbeschwerden.addressFrom("  "))
    }

    @Test fun onlyMatchingIndustries() {
        assertTrue(Verbraucherbeschwerden.affectedOnes("Banks - Diversified"))
        assertTrue(Verbraucherbeschwerden.affectedOnes("Credit Services"))
        assertTrue(Verbraucherbeschwerden.affectedOnes("Mortgage Finance"))
        assertFalse(Verbraucherbeschwerden.affectedOnes("Auto Manufacturers"))
        assertFalse(Verbraucherbeschwerden.affectedOnes("Insurance - Life"))
    }
}
