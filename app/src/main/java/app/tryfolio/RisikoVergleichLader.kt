package app.tryfolio

import app.tryfolio.market.BerichtText
import app.tryfolio.market.FirmenSpeicher
import app.tryfolio.market.MarketApi
import app.tryfolio.market.RisikoAbruf
import app.tryfolio.market.RisikoVergleich
import app.tryfolio.market.RisikoVergleichAbruf
import app.tryfolio.market.SecInsider
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// [0.88] Connection of the risk factor comparison (10-K against previous year) to network, settings and storage. The SEC gets the
// identifier with the contact address under Zugaenge. Fetched only when the row in the sheet of the SEC filings is expanded.

private class RisikoNetz(private val api: MarketApi, private val kennung: () -> String?) : RisikoAbruf {
    override suspend fun sec(url: String): String? {
        val k = kennung() ?: return null
        return runCatching { api.anfrage(url, mapOf("User-Agent" to k, "Accept" to "application/json")).takeIf { it.ok }?.text }.getOrNull()
    }

    // Main document of the 10-K to far beyond the start of Item 1A, so that the section is read completely
    override suspend fun bericht(url: String): String? {
        val k = kennung() ?: return null
        return runCatching {
            api.strom(url, mapOf("User-Agent" to k, "Accept" to "text/html, */*")) { BerichtText.lesenBericht(it, nachRisiko = RISIKO_NACH_BEGINN) }
        }.getOrNull()
    }

    private companion object { const val RISIKO_NACH_BEGINN = 2_000_000 }
}

private class RisikoDateiSpeicher(private val ordner: File) : FirmenSpeicher {
    override fun lesen(name: String): String? = runCatching { SichereDatei(File(ordner, name)).lesen().toString(Charsets.UTF_8) }.getOrNull()

    override fun schreiben(name: String, text: String) {
        SichereDatei(File(ordner, name)).schreiben(text.toByteArray(Charsets.UTF_8))
    }
}

private var risikoAbruf: RisikoVergleichAbruf? = null
private val risikoSchloss = Any()

private fun AppState.risikoVergleichAbruf(): RisikoVergleichAbruf = synchronized(risikoSchloss) {
    risikoAbruf ?: RisikoVergleichAbruf(
        RisikoNetz(MarketApi()) { SecInsider.kennung(settingsFlow.value.secKontakt) },
        RisikoDateiSpeicher(store.ordner),
        { System.currentTimeMillis() },
    ).also { risikoAbruf = it }
}

// Stored comparison without a fetch (null if none has been read yet)
suspend fun AppState.risikoVergleichGespeichert(symbol: String): RisikoVergleich.Ergebnis? = withContext(Dispatchers.IO) {
    runCatching { risikoVergleichAbruf().gespeichert(symbol) }.getOrNull()
}

// Comparison of the risk factors of the latest 10-K with that of the previous year; reads only with a contact address and at most once per week
suspend fun AppState.risikoVergleich(symbol: String, cik: String): RisikoVergleich.Ergebnis = withContext(Dispatchers.IO) {
    val mitSec = SecInsider.kennung(settingsFlow.value.secKontakt) != null
    runCatching { risikoVergleichAbruf().laden(symbol, cik, mitSec) }.getOrDefault(RisikoVergleich.Ergebnis(RisikoVergleich.Status.FEHLER.ordinal))
}
