package app.tryfolio

import app.tryfolio.engine.GdpNow
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.market.Ersatzabrufe
import app.tryfolio.market.FredAbruf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

// GDPNow (0.78): first the table of the Atlanta Fed (one file, history of the current quarter), without a response the
// series at FRED (two fetches of the states). Nothing is kept beyond the open view and nothing is on
// the device, FRED forbids caching; concurrent requests share one fetch (FredAbruf).
// After a failure of both sources the fetch rests for one hour (only the time is remembered).
internal object GdpNowSpeicher {
    @Volatile var fehler = 0L
}

suspend fun AppState.gdpNow(): GdpNow.Stand? = FredAbruf.geteilt("gdpnow") {
    val sp = GdpNowSpeicher
    val jetzt = System.currentTimeMillis()
    if (jetzt - sp.fehler in 0 until HistorieSpeicher.STUNDE_MS) return@geteilt null
    val kopf = mapOf("User-Agent" to Ersatzabrufe.KENNUNG)
    val atlanta = runCatching {
        HistorieSpeicher.netz.fileOf(GdpNowAtlanta.DATEI, GdpNowAtlanta.MAX_BYTES, kopf)
            ?.let { b -> withContext(Dispatchers.Default) { GdpNowAtlanta.readFrom(b) } }
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    if (atlanta != null) return@geteilt atlanta
    val heute = LocalDate.now(ZoneId.of("America/New_York"))
    val csvKopf = mapOf("Accept" to "text/csv", "User-Agent" to Ersatzabrufe.KENNUNG)
    suspend fun fileOf(tage: List<LocalDate>): String? =
        runCatching { HistorieSpeicher.netz.buildRequest(GdpNow.addressFrom(tage), csvKopf, max = 500_000).takeIf { it.ok }?.text }
            .onFailure { if (it is CancellationException) throw it }.getOrNull()
    val dateien = coroutineScope {
        val nah = async { fileOf(GdpNow.nearTermDays(heute)) }
        val fern = async { fileOf(GdpNow.farTermDays(heute)) }
        listOfNotNull(fern.await(), nah.await())
    }
    val neu = withContext(Dispatchers.Default) { GdpNow.readFrom(dateien) }
    if (neu == null) sp.fehler = jetzt
    neu
}
