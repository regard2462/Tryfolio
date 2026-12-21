package app.tryfolio.market

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Test

// Fetch of the provider lists: without a recognized provider or without a valid ISIN no fetch goes out.
class EtfAnbieterAbrufTest {

    @Test
    fun noFetchForOtherProvidersOrInvalidIsin() = runBlocking {
        val a = EtfAnbieterAbruf(MarketApi())
        assertNull(a.holdingOf("IE00B3RBWM25", "Vanguard FTSE All-World UCITS ETF"))
        assertNull(a.holdingOf("IE00B3XXRP09", "Xtrackers S&P 500 UCITS ETF", "Xtrackers"))
        assertNull(a.holdingOf("", "iShares Core MSCI World UCITS ETF"))
        assertNull(a.holdingOf("kaputt", "Invesco EQQQ NASDAQ-100 UCITS ETF"))
    }
}
