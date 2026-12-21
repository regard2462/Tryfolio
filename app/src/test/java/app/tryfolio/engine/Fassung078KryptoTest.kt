package app.tryfolio.engine

import app.tryfolio.i18n.KryptoHgTexte
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Background of the crypto assets (0.78): readers for funding rate, open interest, stablecoins and locked
// capital. The excerpts under resources/krypto have the structure of the responses, the values are invented.
class Fassung078KryptoTest {

    private fun fileOf(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("krypto/$name")!!.readBytes().toString(Charsets.UTF_8)

    private val tag = 86_400_000L

    @Test
    fun baseAssetFromSymbol() {
        assertEquals("BTC", KryptoHintergrund.basisOf("BTC-EUR"))
        assertEquals("UNI", KryptoHintergrund.basisOf("UNI7083-EUR"))
        assertEquals("POL", KryptoHintergrund.basisOf("pol28321-eur"))
        assertNull(KryptoHintergrund.basisOf("AAPL"))
        assertNull(KryptoHintergrund.basisOf("BRK-B"))
        assertNull(KryptoHintergrund.basisOf("^GDAXI"))
    }

    @Test
    fun contractsAndAddresses() {
        assertEquals("PF_XBTUSD", KryptoHintergrund.krakenContract("BTC"))
        assertEquals("PF_SOLUSD", KryptoHintergrund.krakenContract("SOL"))
        assertEquals("ETH-PERPETUAL", KryptoHintergrund.deribitContract("ETH"))
        assertEquals("SOL_USDC-PERPETUAL", KryptoHintergrund.deribitContract("SOL"))
        assertTrue(KryptoHintergrund.krakenStateUrl("BTC").endsWith("/v3/tickers/PF_XBTUSD"))
        assertTrue(KryptoHintergrund.deribitHistoryUrl("BTC", 1, 2).endsWith("instrument_name=BTC-PERPETUAL&start_timestamp=1&end_timestamp=2"))
    }

    @Test
    fun parseKrakenState() {
        val s = KryptoHintergrund.parseKrakenState(fileOf("kraken_stand.json"))!!
        assertEquals(0.0000125, s.jeStunde, 1e-12)
        assertEquals(2000.0 * 50000.5, s.offenDollar!!, 1e-3)
        assertEquals(0.01, KryptoHintergrund.rate8h(s.jeStunde), 1e-9)
        assertEquals(10.95, KryptoHintergrund.yearFor(s.jeStunde), 1e-9)
        // Contracts with an expiry have no funding rate
        assertNull(KryptoHintergrund.parseKrakenState(fileOf("kraken_termin.json")))
        assertNull(KryptoHintergrund.parseKrakenState("{\"result\":\"error\",\"error\":\"contractNotFound\"}"))
        assertNull(KryptoHintergrund.parseKrakenState("kein json"))
    }

    @Test
    fun krakenHistoryAsDailyAverage() {
        val stunden = KryptoHintergrund.parseKrakenHistory(fileOf("kraken_verlauf.json"))
        assertEquals(37, stunden.size)
        val t = KryptoHintergrund.dailyAverages(stunden)
        // The December value lies outside the six weeks
        assertEquals(2, t.size)
        assertEquals(8.76, t[0].second, 1e-9)
        assertEquals(17.52, t[1].second, 1e-9)
        assertEquals(tag, t[1].first - t[0].first)
        assertTrue(KryptoHintergrund.dailyAverages(emptyList()).isEmpty())
    }

    @Test
    fun deribitStateAndHistory() {
        val btc = KryptoHintergrund.parseDeribitState(fileOf("deribit_stand.json"), "BTC")!!
        assertEquals(0.00001, btc.jeStunde, 1e-12)
        assertEquals(600_000_000.0, btc.offenDollar!!, 1e-3)
        val sol = KryptoHintergrund.parseDeribitState(fileOf("deribit_stand_usdc.json"), "SOL")!!
        assertEquals(-0.000005, sol.jeStunde, 1e-12)
        assertEquals(8_000_000.0, sol.offenDollar!!, 1e-3)
        assertNull(KryptoHintergrund.parseDeribitState("{\"error\":{\"code\":-32602}}", "BTC"))
        val f = KryptoHintergrund.fundingData(KryptoHintergrund.DERIBIT, btc, KryptoHintergrund.parseDeribitHistory(fileOf("deribit_verlauf.json")))
        assertEquals(0.008, f.satz8h, 1e-9)
        assertEquals(8.76, f.jahr, 1e-9)
        assertEquals(1, f.verlauf.size)
        assertEquals(17.52, f.verlauf[0].second, 1e-9)
    }

    @Test
    fun stablecoinsAndLockedCapital() {
        val s = KryptoHintergrund.parseStablecoins(fileOf("stable.json"))
        assertEquals(listOf(120.0, 132.0), s.map { it.second })
        assertEquals(1_770_000_000_000L, s[0].first)
        assertEquals(10.0, KryptoHintergrund.changeBetween(s)!!, 1e-9)
        val t = KryptoHintergrund.parseTvl(fileOf("tvl.json"))
        assertEquals(listOf(200.0, 250.0), t.map { it.second })
        assertEquals(25.0, KryptoHintergrund.changeBetween(t)!!, 1e-9)
        // Without a value 30 days ago no change
        assertNull(KryptoHintergrund.changeBetween(t.takeLast(1)))
        assertNull(KryptoHintergrund.changeBetween(t, 60))
        assertTrue(KryptoHintergrund.parseStablecoins("{}").isEmpty())
        assertTrue(KryptoHintergrund.parseTvl("kaputt").isEmpty())
        assertEquals(1, KryptoHintergrund.parseTvl(fileOf("tvl.json"), tage = 1).size)
    }

    @Test
    fun chainOnlyForAssetsWithOwnChain() {
        assertEquals("Ethereum", KryptoHintergrund.chainOf("ETH"))
        assertEquals("BSC", KryptoHintergrund.chainOf("BNB"))
        assertNull(KryptoHintergrund.chainOf("LINK"))
        assertNull(KryptoHintergrund.chainOf(null))
        assertEquals("https://api.llama.fi/v2/historicalChainTvl/Solana", KryptoHintergrund.tvlUrl("Solana"))
    }

    @Test
    fun textsInBothLanguages() {
        assertEquals(KryptoHgTexte.keyOf(true), KryptoHgTexte.keyOf(false))
        for (k in KryptoHgTexte.keyOf(true)) {
            assertTrue(k, KryptoHgTexte.text(true, k).isNotBlank() && KryptoHgTexte.text(false, k).isNotBlank())
        }
        assertEquals("+0,010 % je 8 Std.", KryptoHgTexte.text(true, "fin.satz8h", listOf("+0,010 %")))
    }
}
