package app.tryfolio.market

import app.tryfolio.engine.Eingepreist
import app.tryfolio.engine.Ersatzquellen
import app.tryfolio.engine.Fruehindikatoren
import app.tryfolio.engine.Fruehindikatoren.Signal
import app.tryfolio.engine.XlsLeser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneOffset

// Fetches of the early signals (since 5.92). A separate cache per source, so that the oil page loads only the
// EIA and that of an airline only the TSA. The data appears weekly (Drought Monitor, EIA,
// initial claims) or daily (TSA, AGSI); twelve hours are enough. Whatever does not answer keeps the last state.
class FruehSignale(private val api: MarketApi) {

    private class Speicher<T>(val dauer: Long) {
        val sperre = Mutex()
        @Volatile var stand: Pair<Long, T>? = null
    }

    private val eia = Speicher<Map<String, Signal>>(12 * 3_600_000L)
    private val flug = Speicher<Signal?>(12 * 3_600_000L)
    private val duerre = Speicher<Signal?>(24 * 3_600_000L)
    private val gasEu = Speicher<Signal?>(6 * 3_600_000L)
    @Volatile private var gasEuSchluessel = ""

    // Take the stored state as long as it is fresh; otherwise load. An empty result keeps the last state.
    private suspend fun <T> fetchOrGet(s: Speicher<T>, neu: Boolean, leer: (T) -> Boolean, laden: suspend () -> T): T? = s.sperre.withLock {
        val now = System.currentTimeMillis()
        s.stand?.takeIf { !neu && now - it.first < s.dauer }?.let { return@withLock it.second }
        val wert = runCatching { laden() }.getOrNull()
        if (wert != null && !leer(wert)) { s.stand = now to wert; wert } else s.stand?.second ?: wert
    }

    private fun heute() = LocalDate.now(ZoneOffset.UTC)

    // Signals for the keys from Fruehindikatoren; GAS_EU only with a key for AGSI+.
    suspend fun signalsOf(schluessel: Collection<String>, agsiSchluessel: String, neu: Boolean = false): Map<String, Signal> = coroutineScope {
        val teile = ArrayList<kotlinx.coroutines.Deferred<Map<String, Signal>>>()
        if (schluessel.any { it in Fruehindikatoren.EIA }) teile += async { eiaStorageSignals(neu).orEmpty().filterKeys { it in schluessel } }
        if (Fruehindikatoren.ERSTANTRAEGE in schluessel) teile += async { listOfNotNull(initialClaimsSignal(neu)).associateBy { it.schluessel } }
        if (Fruehindikatoren.FLUGGAESTE in schluessel) teile += async { listOfNotNull(airPassengerSignal(neu)).associateBy { it.schluessel } }
        if (Fruehindikatoren.DUERRE in schluessel) teile += async { listOfNotNull(droughtSignal(neu)).associateBy { it.schluessel } }
        if (Fruehindikatoren.GAS_EU in schluessel && agsiSchluessel.isNotBlank()) teile += async { listOfNotNull(euGasSignal(agsiSchluessel, neu)).associateBy { it.schluessel } }
        teile.awaitAll().fold(emptyMap()) { a, b -> a + b }
    }

    // Storage series of the last query, for „Im Preis?“.
    private val eiaReihen = java.util.concurrent.ConcurrentHashMap<String, List<Pair<Long, Double>>>()

    // EIA storage from the Excel files of the weekly series (without a key), all six at the same time.
    private suspend fun eiaStorageSignals(neu: Boolean): Map<String, Signal>? = fetchOrGet(eia, neu, { it.size < 2 }) {
        coroutineScope {
            Fruehindikatoren.EIA.map { (k, id) ->
                async {
                    runCatching {
                        val bytes = api.fileOf(Fruehindikatoren.eiaUrl(id), 4_000_000) ?: return@async null
                        val reihe = withContext(Dispatchers.Default) { XlsLeser.seriesOf(bytes) }
                        if (reihe.isEmpty()) Quellen.failUnexpected("fruehsignale", "eia $id") else eiaReihen[k] = reihe
                        Fruehindikatoren.storageOf(k, reihe, nachWoche = true)
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull().associateBy { it.schluessel }
        }
    }

    // Initial claims via FRED, two years, with the app's public identifier.
    // FRED forbids caching: no storage, only simultaneous requests share the fetch.
    private suspend fun initialClaimsSignal(neu: Boolean): Signal? = runCatching {
        FredAbruf.geteilt("erstantraege") {
            val a = api.buildRequest(
                Fruehindikatoren.fredUrl(heute().minusYears(2)),
                mapOf("Accept" to "text/csv", "User-Agent" to Ersatzabrufe.KENNUNG),
            )
            a.takeIf { it.ok }?.text?.let { Fruehindikatoren.initialClaimsSignal(Fruehindikatoren.parseFredSeries(it)) }
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()

    // Air passengers: page of the current and the previous year (for the comparison over 364 days).
    private suspend fun airPassengerSignal(neu: Boolean): Signal? = fetchOrGet(flug, neu, { it == null }) {
        val jahr = heute().year
        val seiten = coroutineScope {
            listOf(null, jahr - 1).map { j -> async { api.buildRequest(Fruehindikatoren.tsaUrl(j), mapOf("Accept" to "text/html"), max = 3_000_000).takeIf { it.ok }?.text } }.awaitAll()
        }
        if (seiten.any { it == null }) return@fetchOrGet null
        val tage = seiten.filterNotNull().flatMap(Fruehindikatoren::parseTsaPassengers)
        if (tage.isEmpty()) Quellen.failUnexpected("fruehsignale", "tsa")
        Fruehindikatoren.airPassengerSignal(tage)
    }

    // Drought: five years and two weeks, so that the same week of every previous year is included.
    private suspend fun droughtSignal(neu: Boolean): Signal? = fetchOrGet(duerre, neu, { it == null }) {
        val bis = heute()
        val a = api.buildRequest(Fruehindikatoren.droughtUrl(bis.minusYears(5).minusDays(14), bis), mapOf("Accept" to "text/csv"))
        a.takeIf { it.ok }?.text?.let { Fruehindikatoren.storageOf(Fruehindikatoren.DUERRE, Fruehindikatoren.parseDrought(it), punkte = true, nurHoch = true) }
    }

    // EU gas storage: the last 30 gas days and the same day in the five previous years, with one's own key
    // in the header x-key. A new key loads anew.
    private suspend fun euGasSignal(schluessel: String, neu: Boolean): Signal? = fetchOrGet(gasEu, neu || schluessel != gasEuSchluessel, { it == null }) {
        gasEuSchluessel = schluessel
        val kopf = mapOf("x-key" to schluessel)
        val jetzt = api.buildRequest(Fruehindikatoren.agsiUrl(), kopf).takeIf { it.ok }?.text?.let(Fruehindikatoren::parseAgsi).orEmpty()
        val letzter = jetzt.lastOrNull() ?: return@fetchOrGet null
        val tag = LocalDate.ofEpochDay(letzter.first)
        val frueher = coroutineScope {
            (1..5).map { j ->
                async { api.buildRequest(Fruehindikatoren.agsiUrl(tag.minusYears(j.toLong())), kopf).takeIf { it.ok }?.text?.let(Fruehindikatoren::parseAgsi).orEmpty() }
            }.awaitAll().flatten()
        }
        Fruehindikatoren.euGasSignal((jetzt + frueher).distinctBy { it.first }.sortedBy { it.first })
    }

    // ------------------------------------------------------------ Priced in (5.92)

    // EIA futures tables per file and sheet. The series end in April 2024 and no longer change: cached for one
    // week. Classifications with today's prices for twelve hours.
    private val terminTabellen = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Pair<Long, DoubleArray>>>>()
    private val terminSperre = Mutex()
    private val imPreisSpeicher = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Fruehindikatoren.ImPreis>>()
    private val reihenSpeicher = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Pair<Long, Double>>>>()
    private val reihenSperren = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    private suspend fun futuresTable(t: Fruehindikatoren.Termin): List<Pair<Long, DoubleArray>>? = terminSperre.withLock {
        val k = t.datei + "#" + t.blatt
        val jetzt = System.currentTimeMillis()
        terminTabellen[k]?.takeIf { jetzt - it.first < 7 * 24 * 3_600_000L }?.let { return@withLock it.second }
        val bytes = runCatching { api.fileOf(t.datei, 6_000_000) }.getOrNull()
        val tab = bytes?.let { b -> withContext(Dispatchers.Default) { XlsLeser.tableOf(b, t.blatt) } }.orEmpty()
        if (tab.isNotEmpty() && Fruehindikatoren.isFuturesContractPlausible(t, tab)) {
            terminTabellen[k] = jetzt to tab
            tab
        } else {
            if (bytes != null) Quellen.failUnexpected("fruehsignale", "eia futures ${t.wurzel}")
            terminTabellen[k]?.second
        }
    }

    // Load a series via laden, cached for twelve hours; empty keeps the last state.
    private suspend fun seriesOf(name: String, laden: suspend () -> List<Pair<Long, Double>>): List<Pair<Long, Double>> =
        reihenSperren.getOrPut(name) { Mutex() }.withLock {
            val jetzt = System.currentTimeMillis()
            reihenSpeicher[name]?.takeIf { jetzt - it.first < 12 * 3_600_000L }?.let { return@withLock it.second }
            val r = runCatching { laden() }.getOrNull().orEmpty()
            if (r.isNotEmpty()) reihenSpeicher[name] = jetzt to r
            r.ifEmpty { reihenSpeicher[name]?.second.orEmpty() }
        }

    // Weekly closes at Yahoo since von (day since 1970, close).
    private suspend fun groupByWeek(symbol: String, von: LocalDate): List<Pair<Long, Double>> = seriesOf("y:$symbol") {
        val s = api.candlesBetween(symbol, von.toEpochDay() * 86_400L, System.currentTimeMillis() / 1000 + 86_400L, "1wk")
        s.candles.filter { it.close.isFinite() && it.close > 0 }.map { Math.floorDiv(it.t, 86_400_000L) to it.close }
    }

    // Series from FRED; as with the initial claims with the app's public identifier.
    // FRED forbids caching: no storage (deduplication of simultaneous requests in FredAbruf).
    private suspend fun fetchFredSeries(id: String, von: LocalDate): List<Pair<Long, Double>> = runCatching {
        FredAbruf.geteilt("fred:$id:$von") {
            val a = api.buildRequest(
                Fruehindikatoren.fredUrl(von, id), mapOf("Accept" to "text/csv", "User-Agent" to Ersatzabrufe.KENNUNG), max = 2_000_000,
            )
            a.takeIf { it.ok }?.text?.let(Fruehindikatoren::parseFredSeries).orEmpty()
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptyList())

    // Classification „Im Preis?“ for the requested signals. getreide: ticker at Yahoo for the drought (corn, wheat
    // or soybeans), without a value corn. What does not work is missing from the card.
    suspend fun pricedInSignals(schluessel: Collection<String>, agsiSchluessel: String, getreide: String? = null, neu: Boolean = false): Map<String, Fruehindikatoren.ImPreis> = coroutineScope {
        val korn = Fruehindikatoren.grainKey(getreide)
        schluessel.distinct().map { k ->
            async {
                val name = if (k == Fruehindikatoren.DUERRE) "$k:$korn" else k
                val jetzt = System.currentTimeMillis()
                val ausFred = isFredDependent(k)
                imPreisSpeicher[name]?.takeIf { !ausFred && !neu && jetzt - it.first < 12 * 3_600_000L }?.let { return@async k to it.second }
                val e = runCatching {
                    when (k) {
                        in Fruehindikatoren.TERMIN -> inventoryPricedIn(k, neu)
                        Fruehindikatoren.DUERRE -> droughtPricedIn(korn)
                        Fruehindikatoren.FLUGGAESTE -> flightsPricedIn()
                        Fruehindikatoren.ERSTANTRAEGE -> claimsPricedIn()
                        Fruehindikatoren.GAS_EU -> if (agsiSchluessel.isBlank()) null else euGasPricedIn(agsiSchluessel)
                        in Fruehindikatoren.ERSATZ_MARKT -> fallbackPricedIn(k)
                        else -> null
                    }
                }.getOrNull()
                if (e != null && !ausFred) imPreisSpeicher[name] = jetzt to e
                k to (e ?: imPreisSpeicher[name]?.second)
            }
        }.awaitAll().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    }

    // Classifications that contain a FRED series are not stored (FRED's terms)
    private fun isFredDependent(k: String): Boolean =
        k == Fruehindikatoren.ERSTANTRAEGE || (k in Fruehindikatoren.ERSATZ_MARKT && k != Ersatzquellen.LIEFERKETTEN)

    // Storage against the forward curve: EIA storage series, EIA futures table, today's contracts at Yahoo.
    private suspend fun inventoryPricedIn(k: String, neu: Boolean): Fruehindikatoren.ImPreis? {
        val t = Fruehindikatoren.TERMIN[k] ?: return null
        if (eiaReihen[k] == null || neu) eiaStorageSignals(neu)
        val lager = eiaReihen[k] ?: return null
        val tab = futuresTable(t) ?: return null
        val h = heute()
        val kandidaten = Eingepreist.futuresContracts(t.wurzel, t.boerse, h.year, h.monthValue)
        val kurve = Eingepreist.curveFor(kandidaten, api.closingPrices(kandidaten.map { it.symbol }, "5d"))
        return withContext(Dispatchers.Default) { Fruehindikatoren.rankInPriceAndStorage(k, lager, tab, kurve, h.toEpochDay()) }
    }

    // Drought against the grain price (distance to the annual average), both since 2000.
    private suspend fun droughtPricedIn(korn: String): Fruehindikatoren.ImPreis? {
        val von = LocalDate.of(2000, 1, 1)
        val duerre = seriesOf("duerre") {
            val a = api.buildRequest(Fruehindikatoren.droughtUrl(von, heute()), mapOf("Accept" to "text/csv"), max = 3_000_000)
            a.takeIf { it.ok }?.text?.let(Fruehindikatoren::parseDrought).orEmpty()
        }
        val preis = groupByWeek(korn, von)
        if (duerre.isEmpty() || preis.isEmpty()) return null
        return withContext(Dispatchers.Default) {
            Fruehindikatoren.classificationFromSeries(Eingepreist.deviationsFromAverage(duerre, punkte = true), Eingepreist.versusAverage(preis), 1, saison = true)
                ?.let { Fruehindikatoren.ImPreis(Fruehindikatoren.DUERRE, Fruehindikatoren.Mass.PREIS, it, markt = korn) }
        }
    }

    // Fallback sources against their sector (5.94): the GSCPI as a level, freight and chip production against the
    // same month of the previous year; transport or chip stocks against the S&P 500 over one year.
    private suspend fun fallbackPricedIn(k: String): Fruehindikatoren.ImPreis? {
        val markt = Fruehindikatoren.ERSATZ_MARKT[k] ?: return null
        val x = if (k == Ersatzquellen.LIEFERKETTEN) {
            seriesOf("gscpi") {
                val bytes = api.fileOf(Ersatzquellen.GSCPI_DATEI, 4_000_000, mapOf("User-Agent" to Ersatzabrufe.KENNUNG)) ?: return@seriesOf emptyList()
                withContext(Dispatchers.Default) { Ersatzquellen.parseGscpi(bytes, heute()) }
            }
        } else {
            Eingepreist.monthlyYearOnYear(fetchFredSeries(Ersatzquellen.FRED_SIGNALE[k] ?: return null, LocalDate.of(1997, 1, 1)))
        }
        val von = LocalDate.of(1999, 1, 1)
        val branche = groupByWeek(markt, von)
        val spy = groupByWeek(Fruehindikatoren.BREITER_MARKT, von)
        if (x.isEmpty() || branche.isEmpty() || spy.isEmpty()) return null
        return withContext(Dispatchers.Default) {
            Fruehindikatoren.classificationFromSeries(
                x, Eingepreist.relativeToMean(branche, spy, 364), Fruehindikatoren.ERSATZ_VORZEICHEN[k] ?: 0, saison = false,
                abstand = Fruehindikatoren.ERSATZ_ABSTAND,
            )?.let { Fruehindikatoren.ImPreis(k, Fruehindikatoren.Mass.BRANCHE, it, markt = markt) }
        }
    }

    // Air passengers against airline stocks: TSA pages from the year before FLUG_AB, JETS against SPY over one year.
    private suspend fun flightsPricedIn(): Fruehindikatoren.ImPreis? {
        val jahr = heute().year
        val tage = seriesOf("tsa") {
            val jahre: List<Int?> = (Fruehindikatoren.FLUG_AB.year - 1 until jahr).toList() + listOf(null)
            val seiten = coroutineScope {
                jahre.map { j -> async { api.buildRequest(Fruehindikatoren.tsaUrl(j), mapOf("Accept" to "text/html"), max = 3_000_000).takeIf { it.ok }?.text } }.awaitAll()
            }
            if (seiten.any { it == null }) emptyList() else seiten.filterNotNull().flatMap(Fruehindikatoren::parseTsaPassengers).distinctBy { it.first }.sortedBy { it.first }
        }
        val von = Fruehindikatoren.FLUG_AB.minusYears(2)
        val jets = groupByWeek(Fruehindikatoren.AIRLINES, von)
        val spy = groupByWeek(Fruehindikatoren.BREITER_MARKT, von)
        if (tage.isEmpty() || jets.isEmpty() || spy.isEmpty()) return null
        return withContext(Dispatchers.Default) {
            Fruehindikatoren.classificationFromSeries(
                Eingepreist.yearOverYearChanges(tage), Eingepreist.relativeToMean(jets, spy, 364), 1, saison = false, ab = Fruehindikatoren.FLUG_AB.toEpochDay(),
            )?.let { Fruehindikatoren.ImPreis(Fruehindikatoren.FLUGGAESTE, Fruehindikatoren.Mass.AIRLINES, it, markt = Fruehindikatoren.AIRLINES) }
        }
    }

    // Initial claims against the two-year yield (distance to the yearly high), plus cyclical against defensive stocks
    // over half a year.
    private suspend fun claimsPricedIn(): Fruehindikatoren.ImPreis? {
        val antraege = fetchFredSeries("ICSA", LocalDate.of(1967, 1, 1))
        val zins = fetchFredSeries(Fruehindikatoren.ZWEI_JAHRE, LocalDate.of(1976, 1, 1))
        if (antraege.isEmpty() || zins.isEmpty()) return null
        val von = LocalDate.of(1999, 1, 1)
        val zyk = groupByWeek(Fruehindikatoren.ZYKLISCH, von)
        val def = groupByWeek(Fruehindikatoren.DEFENSIV, von)
        return withContext(Dispatchers.Default) {
            val x = Eingepreist.increases(antraege)
            val haupt = Fruehindikatoren.classificationFromSeries(x, Eingepreist.belowHigh(zins), -1, saison = false) ?: return@withContext null
            val zusatz = if (zyk.isEmpty() || def.isEmpty()) null else Fruehindikatoren.classificationFromSeries(x, Eingepreist.relativeToMean(zyk, def, 182), -1, saison = false)
            Fruehindikatoren.ImPreis(Fruehindikatoren.ERSTANTRAEGE, Fruehindikatoren.Mass.ZINS, haupt, zusatz, markt = Fruehindikatoren.ZWEI_JAHRE)
        }
    }

    // EU gas storage against the TTF price (distance to the annual average), storage since 2016 in pages of 300 days.
    private suspend fun euGasPricedIn(schluessel: String): Fruehindikatoren.ImPreis? {
        val von = LocalDate.of(2016, 1, 1)
        val bis = heute()
        val speicher = seriesOf("agsi") {
            val kopf = mapOf("x-key" to schluessel)
            val aus = ArrayList<Pair<Long, Double>>()
            var seite = 1
            var letzte = 1
            while (seite <= letzte && seite <= 30) {
                val a = api.buildRequest(Fruehindikatoren.agsiRangeUrl(von, bis, seite), kopf).takeIf { it.ok }?.text ?: return@seriesOf emptyList()
                if (seite == 1) letzte = Fruehindikatoren.agsiPageCount(a)
                aus += Fruehindikatoren.parseAgsi(a)
                seite++
            }
            aus.distinctBy { it.first }.sortedBy { it.first }
        }
        val preis = groupByWeek(Fruehindikatoren.TTF, von)
        if (speicher.isEmpty() || preis.isEmpty()) return null
        return withContext(Dispatchers.Default) {
            // Daily storage level, for the estimate every seventh day backwards from the last one
            val woechentlich = speicher.filterIndexed { i, _ -> (speicher.size - 1 - i) % 7 == 0 }
            Fruehindikatoren.classificationFromSeries(Eingepreist.deviationsFromAverage(woechentlich, punkte = true), Eingepreist.versusAverage(preis), -1, saison = true)
                ?.let { Fruehindikatoren.ImPreis(Fruehindikatoren.GAS_EU, Fruehindikatoren.Mass.PREIS, it, markt = Fruehindikatoren.TTF) }
        }
    }
}
