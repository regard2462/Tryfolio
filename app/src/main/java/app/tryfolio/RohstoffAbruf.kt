package app.tryfolio

import app.tryfolio.engine.Eingepreist
import app.tryfolio.engine.Enso
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.OelWelt
import app.tryfolio.engine.RezessionNyFed
import app.tryfolio.engine.RohstoffHandel
import app.tryfolio.engine.RohstoffWaage
import app.tryfolio.engine.RohstoffWaage.Treiber
import app.tryfolio.market.Ersatzabrufe
import app.tryfolio.market.FredAbruf
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

// Fetches for pros and cons, signals and futures curve of the commodities (0.78). Loaded is only what the drivers of the
// commodity need; each source has its own cache (here or in AppState). What does not respond is missing.
internal object RohstoffSpeicher {
    const val ZWOELF_STUNDEN = 12 * 3_600_000L
    val kurven = ConcurrentHashMap<String, Pair<Long, List<Pair<Eingepreist.Kontrakt, Double>>>>()

    // Federal Reserve series via FRED
    const val REALZINS = "DFII10"
    const val INFLATION = "T10YIE"
    const val DOLLAR = "DX-Y.NYB"
}

// FRED daily series over two years as (day since 1970, value); empty without a response. FRED forbids
// caching: no storage, concurrent requests share the fetch.
internal suspend fun fredDailySeries(id: String): List<Pair<Long, Double>> {
    val von = LocalDate.now(ZoneOffset.UTC).minusYears(2)
    return runCatching {
        FredAbruf.geteilt("fred2:$id") {
            HistorieSpeicher.netz.buildRequest(
                Fruehindikatoren.fredUrl(von, id), mapOf("Accept" to "text/csv", "User-Agent" to Ersatzabrufe.KENNUNG), max = 1_000_000,
            ).takeIf { it.ok }?.text?.let(Fruehindikatoren::parseFredSeries)
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull().orEmpty()
}

// Traded futures contracts with last closing price, nearest first, stored for twelve hours.
internal suspend fun AppState.futuresCurve(t: RohstoffHandel.Termin, anzahl: Int = 4): List<Pair<Eingepreist.Kontrakt, Double>> {
    val sp = RohstoffSpeicher
    val name = t.wurzel + "." + t.boerse + "/" + anzahl
    val jetzt = System.currentTimeMillis()
    sp.kurven[name]?.takeIf { jetzt - it.first < sp.ZWOELF_STUNDEN }?.let { return it.second }
    val h = LocalDate.now(ZoneOffset.UTC)
    val kandidaten = Eingepreist.futuresContracts(t.wurzel, t.boerse, h.year, h.monthValue, RohstoffHandel.KANDIDATEN)
    val k = Eingepreist.curveFor(kandidaten, closingPrices(kandidaten.map { it.symbol }, "5d"), anzahl)
    if (k.isNotEmpty()) sp.kurven[name] = jetzt to k
    return k.ifEmpty { sp.kurven[name]?.second.orEmpty() }
}

// All measurements for the scale of a commodity. symbol: symbol of the page (for the own prices).
internal suspend fun AppState.commodityInputs(symbol: String, schluessel: String): RohstoffWaage.Eingaben = coroutineScope {
    val treiber = RohstoffWaage.widgetDrivers(schluessel)
    fun <T> asyncIfDriver(t: Treiber, laden: suspend () -> T?) = if (t in treiber) async { runCatching { laden() }.getOrNull() } else null

    val realzins = asyncIfDriver(Treiber.REALZINS) { fredDailySeries(RohstoffSpeicher.REALZINS) }
    val inflation = asyncIfDriver(Treiber.INFLATION) { fredDailySeries(RohstoffSpeicher.INFLATION) }
    val dollar = asyncIfDriver(Treiber.DOLLAR) {
        closingPrices(listOf(RohstoffSpeicher.DOLLAR), "6mo")[RohstoffSpeicher.DOLLAR].orEmpty()
            .filter { it.close.isFinite() && it.close > 0 }.map { Math.floorDiv(it.t, 86_400_000L) to it.close }
    }
    val kurse = if (Treiber.TREND in treiber || Treiber.SAISON in treiber) async {
        runCatching { totalReturnHistory(symbol).map { Math.floorDiv(it.t, 86_400_000L) to it.close } }.getOrNull()
    } else null
    val position = asyncIfDriver(Treiber.POSITIONIERUNG) {
        RohstoffWaage.cotMarket(schluessel)?.let { m -> positioningData(nur = setOf(m)).firstOrNull { it.schluessel == m } }
    }
    val lager = asyncIfDriver(Treiber.LAGER) {
        val k = if (schluessel == "GAS") Fruehindikatoren.GAS_US else Fruehindikatoren.ROHOEL
        earlySignals(listOf(k))[k]
    }
    val boersenlager = asyncIfDriver(Treiber.BOERSENLAGER) { copperStocks() }
    val kurve = asyncIfDriver(Treiber.TERMINKURVE) { RohstoffHandel.futureFor(schluessel)?.let { futuresCurve(it) } }
    val enso = asyncIfDriver(Treiber.ENSO) { ensoStatus() }
    val ensoIndex = asyncIfDriver(Treiber.ENSO) { ensoIndex() }
    val rezession = asyncIfDriver(Treiber.KONJUNKTUR) { nyFedRecession() ?: knownNyFedRecession() }

    val pos = position?.await()
    val lag = lager?.await()
    val bl = boersenlager?.await()
    val kv = kurve?.await().orEmpty()
    val en = enso?.await()
    val rez = rezession?.await()?.let { r -> RezessionNyFed.currentOne(r) }
    val oel = if (Treiber.OPEC in treiber || Treiber.WELTLAGER in treiber) OelWelt.datei else null
    fun measurementOf(reihe: List<Double?>, d: OelWelt.Datei): RohstoffWaage.Messung? {
        val w = OelWelt.valueFor(reihe) ?: return null
        return RohstoffWaage.Messung(w.jetzt, w.aenderung ?: return null, OelWelt.ms(d.abMonat + w.platz))
    }
    RohstoffWaage.Eingaben(
        realzins = realzins?.await().orEmpty(), inflation = inflation?.await().orEmpty(), dollar = dollar?.await().orEmpty(),
        kurse = kurse?.await().orEmpty(),
        positionRang = pos?.index, positionAnteil = pos?.anteil, positionStand = pos?.stand ?: 0L,
        lagerAbweichung = lag?.abweichung, lagerTag = lag?.stand ?: 0L,
        boersenlagerAenderung = bl?.second, boersenlager = bl?.first ?: 0.0, boersenlagerTag = bl?.third ?: 0L,
        kurvenSpanne = RohstoffHandel.spreadOf(kv), kurveStand = System.currentTimeMillis(),
        ensoPhase = en?.let { Enso.phase(it.zustand) }, ensoIndex = ensoIndex?.await()?.punkte?.lastOrNull()?.wert, ensoStand = en?.abgerufen ?: 0L,
        rezession = rez?.second, rezessionStand = rez?.let { RezessionNyFed.ms(it.first - RezessionNyFed.VORLAUF) } ?: 0L,
        opecPlus = oel?.let { measurementOf(it.rohoel.opecplus, it) }, oecdLager = oel?.let { measurementOf(it.lager.oecd, it) },
        heute = LocalDate.now(ZoneOffset.UTC).toEpochDay(),
    )
}

// Copper stocks of the metal exchanges: stock, change against the previous month in percent, day. First the LME (only where its files
// are on the device), otherwise the COMEX from self-loaded reports.
private suspend fun AppState.copperStocks(): Triple<Double, Double, Long>? {
    lmeStockState()?.tage?.let { app.tryfolio.engine.LmeLager.evaluate(it) }?.metalle?.firstOrNull { it.kuerzel == "CA" }?.let { m ->
        OelWelt.versusPreviousMonth(m.verlauf)?.let { a -> return Triple(m.tonnen, a, m.verlauf.last().first) }
    }
    comexStockState()?.metalle?.firstOrNull { it.schluessel == "KUPFER" }?.let { m ->
        OelWelt.versusPreviousMonth(m.verlauf)?.let { a -> return Triple(m.letzter.gesamt, a, m.letzter.tag) }
    }
    return null
}
