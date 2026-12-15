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

// [0.88] Anbindung der Quartalszahlen je Segment (market/QuartalsAbruf.kt) an Netz, Einstellungen und Speicher der App. Die SEC
// bekommt die Kennung mit der Kontaktadresse unter Zugaenge, nichts sonst. Die CIK kommt vom gespeicherten Jahresbericht des Werts.

private class QuartalsNetz(private val api: MarketApi, private val kennung: () -> String?) : QuartalsAbruf.Netz {
    override suspend fun text(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.anfrage(url, mapOf("User-Agent" to k, "Accept" to "application/json"), max = 6_000_000).takeIf { it.ok }?.text }.getOrNull()
    }

    override suspend fun instanz(url: String): String? {
        val k = kennung() ?: return null
        return runCatching {
            api.strom(url, mapOf("User-Agent" to k, "Accept" to "application/xml, text/xml, */*")) { ein ->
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
    override fun lesen(name: String): String? = runCatching { SichereDatei(File(ordner, name)).lesen().toString(Charsets.UTF_8) }.getOrNull()

    override fun schreiben(name: String, text: String) {
        SichereDatei(File(ordner, name)).schreiben(text.toByteArray(Charsets.UTF_8))
    }
}

private var quartalsAbruf: QuartalsAbruf? = null

private fun AppState.quartalsAbruf(): QuartalsAbruf = synchronized(AppState::class.java) {
    quartalsAbruf ?: QuartalsAbruf(
        QuartalsNetz(MarketApi()) { SecInsider.kennung(settingsFlow.value.secKontakt) }, QuartalsSpeicher(store.ordner), { System.currentTimeMillis() },
    ).also { quartalsAbruf = it }
}

// Quartalszahlen des Werts; ohne gespeicherten Jahresbericht (keine CIK) oder ohne Kontaktadresse null
suspend fun AppState.quartalsZahlen(symbol: String): QuartalsAbruf.Ergebnis? = withContext(Dispatchers.IO) {
    if (SecInsider.kennung(settingsFlow.value.secKontakt) == null) return@withContext quartalsAbruf().gespeichert(symbol)
    val cik = runCatching { firmenberichte.einreichung(symbol)?.first }.getOrNull() ?: return@withContext quartalsAbruf().gespeichert(symbol)
    runCatching { quartalsAbruf().laden(symbol, cik) }.getOrNull()
}
