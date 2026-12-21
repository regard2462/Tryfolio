package app.tryfolio

import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.KursUmsatz
import app.tryfolio.engine.Phasenzaehler
import app.tryfolio.engine.Rhythmus16
import app.tryfolio.market.Ersatzabrufe
import app.tryfolio.market.FredAbruf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

// Fetches for phase counter, price and volume and the 16-week rhythm (0.78). Yields via FRED, prices via the
// app's price source. What does not respond is missing from the calculation.
internal object MarktzeichenSpeicher {
    const val ZWOELF_STUNDEN = 12 * 3_600_000L
    @Volatile var phasen: Pair<Long, Phasenzaehler.Ergebnis>? = null

    // Yields of ten-year and one-year US government bonds (FRED)
    const val RENDITE10 = "DGS10"
    const val RENDITE1 = "DGS1"
    const val EURO_DOLLAR = "EURUSD=X"
    const val OEL = "CL=F"
    // Commodity basket: oil, gas, gold, copper, wheat, corn, sugar
    val KORB = listOf(OEL, "NG=F", "GC=F", "HG=F", "ZW=F", "ZC=F", "SB=F")
    // Indices for price and volume
    val INDIZES = listOf("^GSPC" to "S&P 500", "^GDAXI" to "DAX")
    const val RHYTHMUS_INDEX = "^GDAXI"
}

// FRED daily series over three years as (day since 1970, value); empty without a response.
// FRED forbids caching: no storage, concurrent requests share the fetch.
private suspend fun fredThreeYears(id: String): List<Pair<Long, Double>> = runCatching {
    FredAbruf.geteilt("fred3:$id") {
        HistorieSpeicher.netz.buildRequest(
            Fruehindikatoren.fredUrl(LocalDate.now(ZoneOffset.UTC).minusYears(3), id),
            mapOf("Accept" to "text/csv", "User-Agent" to Ersatzabrufe.KENNUNG), max = 1_000_000,
        ).takeIf { it.ok }?.text?.let(Fruehindikatoren::parseFredSeries)
    }
}.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull().orEmpty()

// Phase counter from yields, dollar, commodity basket and oil; stored for twelve hours. null without enough quantities.
internal suspend fun AppState.phaseCounter(): Phasenzaehler.Ergebnis? = coroutineScope {
    val sp = MarktzeichenSpeicher
    val jetzt = System.currentTimeMillis()
    sp.phasen?.takeIf { jetzt - it.first in 0 until sp.ZWOELF_STUNDEN }?.let { return@coroutineScope it.second }
    val r10 = async { fredThreeYears(sp.RENDITE10) }
    val r1 = async { fredThreeYears(sp.RENDITE1) }
    val kurse = async { closingPrices((sp.KORB + sp.EURO_DOLLAR).distinct(), "5y") }
    val k = kurse.await()
    fun seriesOf(s: String) = k[s].orEmpty().filter { it.close.isFinite() && it.close > 0 }.map { Math.floorDiv(it.t, 86_400_000L) to it.close }
    val e = withContext(Dispatchers.Default) {
        Phasenzaehler.evaluate(
            Phasenzaehler.Eingaben(
                r10.await(), r1.await(), seriesOf(sp.EURO_DOLLAR), sp.KORB.map { seriesOf(it) }, seriesOf(sp.OEL),
                LocalDate.now(ZoneOffset.UTC).toEpochDay(),
            ),
        )
    }
    if (e != null) sp.phasen = jetzt to e
    e ?: sp.phasen?.second
}

// Price and volume per index (name, result); indices without volume data are missing.
internal suspend fun AppState.priceVolume(): List<Pair<String, KursUmsatz.Ergebnis>> {
    val heute = LocalDate.now(ZoneOffset.UTC).toEpochDay()
    return MarktzeichenSpeicher.INDIZES.mapNotNull { (symbol, name) ->
        val kerzen = nativePrices(symbol)
        withContext(Dispatchers.Default) { KursUmsatz.evaluate(kerzen, heute) }?.let { name to it }
    }
}

// 16-week rhythm on the DAX over the whole price series; null without enough prices.
internal suspend fun AppState.rhythm16(): Rhythmus16.Ergebnis? {
    val kerzen = totalReturnHistory(MarktzeichenSpeicher.RHYTHMUS_INDEX)
    return withContext(Dispatchers.Default) {
        Rhythmus16.evaluate(kerzen.map { Math.floorDiv(it.t, 86_400_000L) to it.close }, LocalDate.now(ZoneOffset.UTC).toEpochDay())
    }
}
