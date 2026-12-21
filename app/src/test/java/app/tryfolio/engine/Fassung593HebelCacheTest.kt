package app.tryfolio.engine

import app.tryfolio.market.MarketApi
import app.tryfolio.market.MarketRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Version 5.93: synchronous read access to the options store of the derivatives card. Without fetch only the
// cache is read, hence testable without network. No entry means null (still loading), securities without
// US options count immediately as known without data.
class Fassung593HebelCacheTest {

    private val repo = MarketRepository(MarketApi(), CoroutineScope(Job()))

    @Test fun usWertOhneEintragLiefertNichts() {
        assertNull(repo.optionVolumesCached("AAPL"))
        assertNull(repo.optionVolumesCached("NVDA"))
    }

    // Since 5.94 stocks without a US ticker look for their US listing; before this search it says still loading.
    @Test fun auslandsaktieWartetAufUsNotierung() {
        assertNull(repo.optionVolumesCached("SAP.DE"))
    }

    @Test fun wertOhneUsOptionenGiltAlsBekanntOhneDaten() {
        assertEquals(Pair(true, null), repo.optionVolumesCached("^GDAXI"))
        assertEquals(Pair(true, null), repo.optionVolumesCached("BTC-EUR"))
    }
}
