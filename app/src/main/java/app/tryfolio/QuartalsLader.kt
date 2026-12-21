package app.tryfolio

import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.MarketApi
import app.tryfolio.market.QuartalsAbruf
import app.tryfolio.market.QuartalsXbrl
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

// [0.88] Connection of the quarterly figures per segment (market/QuartalsAbruf.kt) to network, settings and storage of the app. The SEC
// gets the identifier with the contact address under Zugaenge, nothing else. The CIK comes from the stored annual report of the security.

private class QuartalsNetz(private val api: MarketApi, private val kennung: () -> String?) : QuartalsAbruf.Netz {
    override suspend fun text(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.buildRequest(url, mapOf("User-Agent" to k, "Accept" to "application/json"), max = 6_000_000).takeIf { it.ok }?.text }.getOrNull()
    }

    override suspend fun fetchInstance(url: String): String? {
        val k = kennung() ?: return null
        return runCatching {
            api.streamOf(url, mapOf("User-Agent" to k, "Accept" to "application/xml, text/xml, */*")) { ein ->
                val aus = ByteArrayOutputStream()
                val puffer = ByteArray(65_536)
                var ok = true
                while (true) {
                    val n = ein.read(puffer)
                    if (n < 0) break
                    aus.write(puffer, 0, n)
                    if (aus.size() > QuartalsXbrl.MAX_BYTES) { ok = false; break }
                }
                if (ok) aus.toByteArray().decodeToString() else null
            }
        }.getOrNull()
    }
}

private class QuartalsSpeicher(private val ordner: File) : FirmenSpeicher {
    override fun readFrom(name: String): String? = runCatching { SichereDatei(File(ordner, name)).readFrom().toString(Charsets.UTF_8) }.getOrNull()

    override fun writeOut(name: String, text: String) {
        SichereDatei(File(ordner, name)).writeOut(text.toByteArray(Charsets.UTF_8))
    }
}

private var quartalsAbruf: QuartalsAbruf? = null

private fun AppState.quarterlyFetcher(): QuartalsAbruf = synchronized(AppState::class.java) {
    quartalsAbruf ?: QuartalsAbruf(
        QuartalsNetz(MarketApi()) { SecInsider.identifierOf(settingsFlow.value.secKontakt) }, QuartalsSpeicher(store.ordner), { System.currentTimeMillis() },
    ).also { quartalsAbruf = it }
}

// Quarterly figures of the security; null without a stored annual report (no CIK) or without a contact address
suspend fun AppState.quarterlyResults(symbol: String): QuartalsAbruf.Ergebnis? = withContext(Dispatchers.IO) {
    if (SecInsider.identifierOf(settingsFlow.value.secKontakt) == null) return@withContext quarterlyFetcher().storedValue(symbol)
    val cik = runCatching { firmenberichte.filingSourceText(symbol)?.first }.getOrNull() ?: return@withContext quarterlyFetcher().storedValue(symbol)
    runCatching { quarterlyFetcher().loadFrom(symbol, cik) }.getOrNull()
}
