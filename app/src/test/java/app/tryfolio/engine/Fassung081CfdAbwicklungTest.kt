package app.tryfolio.engine

import app.tryfolio.data.Account
import app.tryfolio.data.CfdPosition
import app.tryfolio.data.Quote
import app.tryfolio.data.TxType
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

// CFDs are removed from the app: open positions from old states are closed out on the first run.
class Fassung081CfdAbwicklungTest {
    private val pos = CfdPosition(id = "c1", symbol = "ABC", name = "Abc", long = true, qty = 10.0, openNative = 100.0, sicherheit = 200.0)

    @Test fun everythingStaysWithoutCfds() {
        val a = Account(cash = 500.0)
        assertEquals(a, Cfd.settleCfds(a, emptyMap(), 0L))
    }

    @Test fun withPriceProfitGoesToCash() {
        val a = Account(cash = 500.0, cfds = listOf(pos))
        val r = Cfd.settleCfds(a, mapOf("ABC" to Quote(symbol = "ABC", price = 110.0)), 1_000L)
        assertTrue(r.cfds.isEmpty())
        assertEquals(600.0, r.cash, 1e-6)
        assertEquals(TxType.CFD, r.transactions.last().type)
        assertEquals(100.0, r.transactions.last().realized, 1e-6)
    }

    @Test fun noPriceNoResult() {
        val a = Account(cash = 500.0, cfds = listOf(pos))
        val r = Cfd.settleCfds(a, emptyMap(), 1_000L)
        assertTrue(r.cfds.isEmpty())
        assertEquals(500.0, r.cash, 1e-6)
    }

    @Test fun shortLossNeverMakesCashNegative() {
        val a = Account(cash = 50.0, cfds = listOf(pos.copy(long = false)))
        val r = Cfd.settleCfds(a, mapOf("ABC" to Quote(symbol = "ABC", price = 200.0)), 1_000L)
        assertEquals(0.0, r.cash, 1e-6)
    }
}
