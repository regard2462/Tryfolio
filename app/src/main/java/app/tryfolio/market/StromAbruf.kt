package app.tryfolio.market

import app.tryfolio.engine.StromMarkt
import app.tryfolio.engine.Uhr
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// Fetches for electricity in Europe. Prices: ENTSO-E Transparency Platform, only with the person's token, one request per country
// with the last 30 days. Generation and consumption: SMARD of the Bundesnetzagentur without a key, hourly values of the last
// week. Both are kept on the device as last fetched and are only refetched after three hours and only when needed.
// A rejection (401, 403, 429) or a network error never deletes or replaces the stored state: the display stays
// on the last data and states the reason. The block after 403 and 429 is held by the source "strom" (Quellen.abfang).
class StromAbruf(
    private val api: MarketApi,
    private val ordner: File?,
    private val kontingent: Abrufkontingent? = null,
    private val jetzt: () -> Long = { Uhr.nowValue() },
) {
    enum class Meldung { SCHLUESSEL, ABGELEHNT, LIMIT, KEINE_DATEN, NETZ }

    // ec: the prices come from Energy-Charts (without token), otherwise from ENTSO-E
    class Preise(val tage: List<StromMarkt.Tag>, val stand: Long, val meldung: Meldung?, val ec: Boolean = false)
    class Erzeugung(val reihen: Map<String, List<Pair<Long, Double>>>, val stand: Long, val meldung: Meldung?)

    companion object {
        const val QUELLE = "strom"
        // Energy-Charts has its own block and counting (source bundle "stromec"), so that a rejection there does not stop ENTSO-E and SMARD
        const val QUELLE_EC = "stromec"
        const val FRISCH_MS = 3 * 3_600_000L
        // After an attempt, successful or not, no second one before this time has passed
        const val PAUSE_MS = 10 * 60_000L
        // Last days of the SMARD series that are stored
        const val SMARD_TAGE = 8
        private val KOPF = mapOf("User-Agent" to Ersatzabrufe.KENNUNG)
    }

    private val sperren = ConcurrentHashMap<String, Mutex>()
    private val versuche = ConcurrentHashMap<String, Long>()
    private val preisSpeicher = ConcurrentHashMap<String, Pair<Long, List<StromMarkt.Tag>>>()
    @Volatile private var smardSpeicher: Pair<Long, Map<String, List<Pair<Long, Double>>>>? = null

    private fun readFrom(f: File): String? = runCatching { if (f.exists()) SichereDatei(f).readFrom().toString(Charsets.UTF_8) else null }.getOrNull()

    private fun writeOut(f: File, text: String) {
        runCatching { f.parentFile?.mkdirs(); SichereDatei(f).writeOut(text.toByteArray(Charsets.UTF_8)) }
    }

    private fun powerPriceFile(a2: String, ec: Boolean = false) = ordner?.let { File(it, (if (ec) "preise-ec-" else "preise-") + a2.lowercase() + ".txt") }
    private fun smardFile() = ordner?.let { File(it, "smard.txt") }

    // First line "stand=<Millisekunden>", then the content
    private fun splitTimestamp(text: String?): Pair<Long, String>? {
        if (text == null || !text.startsWith("stand=")) return null
        val ende = text.indexOf('\n').let { if (it < 0) text.length else it }
        val stand = text.substring(6, ende).trim().toLongOrNull() ?: return null
        return stand to text.substring(minOf(ende + 1, text.length))
    }

    // Stored state of a country without a fetch (for immediate display)
    fun storedPowerPrices(a2: String, ec: Boolean = false): Preise? {
        val s = preisSpeicher[(if (ec) "EC:" else "") + a2] ?: powerPriceFile(a2, ec)?.let { readFrom(it) }?.let { splitTimestamp(it) }?.let { (t, x) -> t to StromMarkt.deserializeDays(x) }?.takeIf { it.second.isNotEmpty() }
        return s?.let { Preise(it.second, it.first, null, ec) }
    }

    fun storedGeneration(): Erzeugung? {
        val s = smardSpeicher ?: smardFile()?.let { readFrom(it) }?.let { splitTimestamp(it) }?.let { (t, x) -> t to StromMarkt.deserializeSmard(x) }?.takeIf { it.second.isNotEmpty() }
        return s?.let { Erzeugung(it.second, it.first, null) }
    }

    // Daily prices of a country; null without a zone, or without a valid token if Energy-Charts does not offer the country freely.
    // With a token the prices come from ENTSO-E, without one from Energy-Charts. Without a fresh state, a fetch; if it fails,
    // the stored state is returned with the message, without a stored state an empty list with the message.
    suspend fun pricesFor(a2: String, token: String, neu: Boolean = false): Preise? {
        val zone = StromMarkt.zone(a2) ?: return null
        val ecZone = if (StromMarkt.isTokenValid(token)) null else (StromMarkt.energyChartsZone(a2) ?: return null)
        val ec = ecZone != null
        val schluessel = a2.uppercase()
        val ablage = (if (ec) "EC:" else "") + schluessel
        return sperren.getOrPut(ablage) { Mutex() }.withLock {
            val bisher = storedPowerPrices(schluessel, ec)
            val nun = jetzt()
            val heute = Math.floorDiv(nun, 86_400_000L)
            val frisch = bisher != null && nun - bisher.stand < FRISCH_MS && bisher.tage.any { it.tag >= heute }
            val zuletzt = versuche[ablage]
            if (!neu && (frisch || (zuletzt != null && nun - zuletzt < PAUSE_MS))) return@withLock bisher
            versuche[ablage] = nun
            val ergebnis = if (ecZone != null) fetchPowerPricesEc(ecZone) else fetchPowerPrices(zone, token.trim())
            val tage = ergebnis.first
            if (tage.isNotEmpty()) {
                val alle = StromMarkt.mergeEntries(bisher?.tage.orEmpty(), tage)
                preisSpeicher[ablage] = nun to alle
                powerPriceFile(schluessel, ec)?.let { writeOut(it, "stand=$nun\n" + StromMarkt.serializeDays(alle)) }
                Preise(alle, nun, null, ec)
            } else Preise(bisher?.tage.orEmpty(), bisher?.stand ?: 0L, ergebnis.second ?: Meldung.KEINE_DATEN, ec)
        }
    }

    private suspend fun fetchPowerPrices(zone: StromMarkt.Zone, token: String): Pair<List<StromMarkt.Tag>, Meldung?> {
        val k = kontingent
        if (k != null) {
            if (!k.allowed(Abrufkontingent.ENTSOE)) return emptyList<StromMarkt.Tag>() to Meldung.LIMIT
            val warten = k.waitTimeFor(Abrufkontingent.ENTSOE)
            if (warten > 0) delay(warten)
            k.bookEntry(Abrufkontingent.ENTSOE)
        }
        val heute = Uhr.heute()
        val url = StromMarkt.powerPriceUrl(zone, heute.minusDays(31), heute.plusDays(2), token)
        val a = api.buildRequest(url, KOPF + ("Accept" to "application/xml"), max = 6_000_000)
        val text = a.text.orEmpty()
        return when {
            a.code == 401 -> emptyList<StromMarkt.Tag>() to Meldung.SCHLUESSEL
            a.code == 429 -> emptyList<StromMarkt.Tag>() to Meldung.LIMIT
            a.code == 403 -> emptyList<StromMarkt.Tag>() to Meldung.ABGELEHNT
            StromMarkt.rejectionReason(text) != null -> emptyList<StromMarkt.Tag>() to Meldung.KEINE_DATEN
            !a.ok -> emptyList<StromMarkt.Tag>() to Meldung.NETZ
            else -> {
                val tage = StromMarkt.parsePowerPrices(text)
                // A successful response without readable prices counts as an unexpected form of the source
                if (tage.isEmpty()) runCatching { Quellen.failUnexpected(QUELLE, "entsoe preise") }
                tage to if (tage.isEmpty()) Meldung.KEINE_DATEN else null
            }
        }
    }

    // Energy-Charts (Fraunhofer ISE), without token: the local delivery days of the last 31 days up to tomorrow. A rejection
    // (403, 429) blocks the source "stromec" via the app's fetch block (Quellen.abfang), later attempts end there.
    private suspend fun fetchPowerPricesEc(zone: StromMarkt.EcZone): Pair<List<StromMarkt.Tag>, Meldung?> {
        val heute = Uhr.heute()
        val a = api.buildRequest(StromMarkt.energyChartsUrl(zone, heute.minusDays(31), heute.plusDays(1)), KOPF + ("Accept" to "application/json"), max = 3_000_000)
        return when {
            a.code == 429 -> emptyList<StromMarkt.Tag>() to Meldung.LIMIT
            a.code == 403 -> emptyList<StromMarkt.Tag>() to Meldung.ABGELEHNT
            a.code == 404 -> emptyList<StromMarkt.Tag>() to Meldung.KEINE_DATEN
            !a.ok -> emptyList<StromMarkt.Tag>() to Meldung.NETZ
            else -> {
                val tage = StromMarkt.parseEnergyCharts(a.text.orEmpty(), zone)
                // A successful response without readable prices (or without a free licence statement) counts as an unexpected form
                if (tage.isEmpty()) runCatching { Quellen.failUnexpected(QUELLE_EC, "energycharts preise") }
                tage to if (tage.isEmpty()) Meldung.KEINE_DATEN else null
            }
        }
    }

    // Generation and consumption in Germany from SMARD. Same behaviour as for the prices.
    suspend fun powerGeneration(neu: Boolean = false): Erzeugung? = sperren.getOrPut("smard") { Mutex() }.withLock {
        val bisher = storedGeneration()
        val nun = jetzt()
        val zuletzt = versuche["smard"]
        if (!neu && ((bisher != null && nun - bisher.stand < FRISCH_MS) || (zuletzt != null && nun - zuletzt < PAUSE_MS))) return@withLock bisher
        versuche["smard"] = nun
        val (reihen, meldung) = fetchGeneration()
        // Only a complete set replaces the stored one; otherwise the old one stays
        if (meldung == null && StromMarkt.mix(reihen) != null) {
            smardSpeicher = nun to reihen
            smardFile()?.let { writeOut(it, "stand=$nun\n" + StromMarkt.serializeSmard(reihen)) }
            Erzeugung(reihen, nun, null)
        } else Erzeugung(bisher?.reihen.orEmpty(), bisher?.stand ?: 0L, meldung ?: Meldung.KEINE_DATEN)
    }

    private fun errorMessageForCode(code: Int): Meldung = when (code) {
        401, 403 -> Meldung.ABGELEHNT
        429 -> Meldung.LIMIT
        else -> Meldung.NETZ
    }

    private suspend fun fetchGeneration(): Pair<Map<String, List<Pair<Long, Double>>>, Meldung?> {
        val index = api.buildRequest(StromMarkt.smardIndexUrl(StromMarkt.ERZEUGER.first().filter), KOPF)
        if (!index.ok) return emptyMap<String, List<Pair<Long, Double>>>() to errorMessageForCode(index.code)
        val wochen = StromMarkt.smardIndex(index.text.orEmpty())
        val letzte = wochen.lastOrNull() ?: return emptyMap<String, List<Pair<Long, Double>>>() to Meldung.KEINE_DATEN
        val filter = StromMarkt.ERZEUGER.map { it.schluessel to it.filter } + ("last" to StromMarkt.VERBRAUCH)
        val schranke = Semaphore(3)
        var abgelehnt: Meldung? = null

        suspend fun block(f: Int, start: Long): List<Pair<Long, Double>> = schranke.withPermit {
            val a = api.buildRequest(StromMarkt.smardBlockUrl(f, start), KOPF)
            // Note a refusal by the source; a single missing block (404) leaves only this series empty
            if (!a.ok && a.code != 404) abgelehnt = errorMessageForCode(a.code)
            if (a.ok) StromMarkt.smardSeries(a.text.orEmpty()) else emptyList()
        }

        val neu = coroutineScope { filter.map { (k, f) -> async { k to block(f, letzte) } }.awaitAll() }.toMap()
        // If a new week is just starting, the latest block is not enough for 24 hours: the one before it is added
        val dazu = wochen.getOrNull(wochen.size - 2)
        val wenig = (neu["pv"]?.size ?: 0) < 48
        val voll = if (wenig && dazu != null) {
            val alt = coroutineScope { filter.map { (k, f) -> async { k to block(f, dazu) } }.awaitAll() }.toMap()
            neu.mapValues { (k, v) -> (alt[k].orEmpty() + v).distinctBy { it.first }.sortedBy { it.first } }
        } else neu
        val grenze = (voll.values.maxOfOrNull { r -> r.lastOrNull()?.first ?: 0L } ?: 0L) - SMARD_TAGE * 24L * 3_600_000L
        val gekuerzt = voll.mapValues { (_, v) -> v.filter { it.first > grenze } }
        return gekuerzt to abgelehnt
    }
}
