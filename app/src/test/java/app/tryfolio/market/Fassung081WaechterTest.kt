package app.tryfolio.market

import app.tryfolio.engine.Runde10c
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The connection guard counts operators, not individual host names: if only Yahoo fails, the fallback sources get through.
class Fassung081WaechterTest {
    private fun betreiber(url: String): String = Runde10c.betreiber(url.toHttpUrl().host)

    private val yahoo = listOf(
        "https://query1.finance.yahoo.com/v7/finance/quote", "https://query2.finance.yahoo.com/v8/finance/chart/X",
        "https://finance.yahoo.com/", "https://fc.yahoo.com/",
    )
    private val rueckfall = listOf(
        "https://api.kraken.com/0/public/Ticker", "https://data-api.binance.vision/api/v3/ticker/24hr",
        "https://api.frankfurter.dev/v1/latest", "https://finnhub.io/api/v1/quote",
    )

    @Test fun yahooHostsGeltenAlsEinBetreiber() {
        assertEquals(1, yahoo.map { betreiber(it) }.distinct().size)
        assertEquals(4, rueckfall.map { betreiber(it) }.distinct().size)
    }

    @Test fun ausfallNurVonYahooLoestDenWaechterNichtAus() {
        val w = Runde10c.Waechter()
        for (i in 0 until 12) w.fehlgeschlagen(1_000L + i, betreiber(yahoo[i % yahoo.size]))
        assertFalse(w.ohneNetz(2_000L))
        // the fallback sources run without block and without waiting time
        for (u in rueckfall) assertFalse(w.sperren(2_000L))
    }

    @Test fun ausfallVonYahooUndEinerRueckfallquelleLoestNichtAus() {
        val w = Runde10c.Waechter()
        for (u in yahoo) w.fehlgeschlagen(1_000L, betreiber(u))
        w.fehlgeschlagen(1_100L, betreiber(rueckfall[0]))
        assertFalse(w.ohneNetz(1_200L))
    }

    @Test fun ausfallVonDreiBetreibernLoestAusUndEineAntwortHebtAuf() {
        val w = Runde10c.Waechter()
        w.fehlgeschlagen(1_000L, betreiber(yahoo[0]))
        w.fehlgeschlagen(1_001L, betreiber(rueckfall[0]))
        w.fehlgeschlagen(1_002L, betreiber(rueckfall[1]))
        assertTrue(w.ohneNetz(1_100L))
        w.antwort(1_200L)
        assertFalse(w.ohneNetz(1_300L))
    }

    @Test fun vorrangMarkeLaeuftAnDerSchleuseVorbei() {
        val schleuse = HostSchleuse(neben = 1)
        val ergebnis = kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withContext(AbrufVorrangMarke) { schleuse.durch("api.kraken.com") { 7 } }
        }
        assertEquals(7, ergebnis)
        assertEquals(0, schleuse.spitze("api.kraken.com"))
    }
}
