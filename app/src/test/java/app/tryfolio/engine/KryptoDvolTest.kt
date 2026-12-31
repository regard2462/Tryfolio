package app.tryfolio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp

// DVOL in the crypto background (0.88): reader with responses from Deribit of 07.12.2026, realized volatility recalculated.
class KryptoDvolTest {

    private val dvolJson = """{"jsonrpc":"2.0","result":{"data":[[1796515200000,102.36,102.85,83.19,88.81],[1796601600000,88.82,91.22,74.82,77.42]],"continuation":null},"usIn":1,"usOut":2,"usDiff":1,"testnet":false}"""
    private val kursJson = """{"result":{"ticks":[1796457600000,1796544000000,1796630400000],"status":"ok","close":[43939.0,47829.5,47684.5]}}"""

    @Test
    fun testReader() {
        assertEquals(listOf(1796515200000L to 88.81, 1796601600000L to 77.42), KryptoDvol.parseDvol(dvolJson))
        assertEquals(3, KryptoDvol.parseCryptoPrices(kursJson).size)
        assertEquals(47684.5, KryptoDvol.parseCryptoPrices(kursJson).last().second, 1e-9)
        assertTrue(KryptoDvol.parseDvol("kaputt").isEmpty())
        assertTrue(KryptoDvol.parseCryptoPrices("{}").isEmpty())
    }

    @Test
    fun onlyBitcoinAndEther() {
        assertEquals("BTC", KryptoDvol.currencyOf(KryptoHintergrund.basisOf("BTC-EUR")))
        assertEquals("ETH", KryptoDvol.currencyOf(KryptoHintergrund.basisOf("ETH-USD")))
        assertNull(KryptoDvol.currencyOf(KryptoHintergrund.basisOf("SOL-EUR")))
        assertTrue(KryptoDvol.dvolUrl("BTC", 1, 2).startsWith("https://www.deribit.com/api/v2/public/get_volatility_index_data?currency=BTC&resolution=86400"))
    }

    // Returns alternating plus and minus r: mean zero, variance 30 r^2 / 29, annualized with root of 365
    @Test
    fun realizedFluctuation() {
        var k = 100.0
        val kurse = (0..30).map { i -> if (i > 0) k *= exp(if (i % 2 == 1) 0.01 else -0.01); i * 86_400_000L to k }
        assertEquals(19.4316, KryptoDvol.realizedVolatility(kurse)!!, 1e-3)
        assertNull(KryptoDvol.realizedVolatility(kurse.take(15)))
        assertEquals(0.0, KryptoDvol.realizedVolatility((0..30).map { it * 86_400_000L to 100.0 })!!, 1e-9)
        assertEquals(88.81, KryptoDvol.stateOf(KryptoDvol.parseDvol(dvolJson).take(1), emptyList())!!.dvol, 1e-9)
        assertNull(KryptoDvol.stateOf(emptyList(), kurse))
    }
}
