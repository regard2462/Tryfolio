package app.tryfolio

import app.tryfolio.data.PriceAlert
import app.tryfolio.market.AbrufAblage
import app.tryfolio.market.MarketApi
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Volltextwecker
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneOffset

// Fetch for the full-text alarm (market/Volltextwecker.kt): one request to the SEC's full-text search per keyword alert, at most
// once per trading day (AppState.alertData only calls when gemeldetAm != today). null: not tried today (no contact details or
// the SEC has refused, 403 or 429), then the alert stays unchanged and the next cycle tries again. Empty: queried
// without a hit or without a response; the alert counts as checked for today, so that an error does not burden the SEC every half hour.
private val volltextApi by lazy { MarketApi() }

internal suspend fun AppState.fullTextHits(a: PriceAlert): List<Volltextwecker.Treffer>? {
    val wort = Volltextwecker.wordFor(a.art) ?: return emptyList()
    val kennung = SecInsider.identifierOf(settingsFlow.value.secKontakt) ?: return null
    if (AbrufAblage.isBlocked("q:sec")) return null
    val cik = sec.value?.geschaefte?.firstOrNull { it.k.equals(a.symbol, true) }?.c?.ifBlank { null }
        ?: runCatching { ipoCik(a.symbol) }.getOrNull()
        ?: return emptyList()
    val heute = LocalDate.now(ZoneOffset.UTC).toString()
    delay(150)
    val antwort = runCatching {
        volltextApi.buildRequest(Volltextwecker.addressFrom(cik, wort, Volltextwecker.fromDay(a), heute), mapOf("User-Agent" to kennung, "Accept" to "*/*"), max = 600_000)
    }.getOrNull() ?: return emptyList()
    if (antwort.code == 403 || antwort.code == 429) return null
    return if (antwort.ok) Volltextwecker.matchFor(antwort.text.orEmpty()) else emptyList()
}
