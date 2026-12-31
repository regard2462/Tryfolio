package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// [0.88] Fetch and storage of the quarterly figures per segment and of the operating metrics (market/QuartalsXbrl.kt). Per security at most
// one query per week to the SEC (list of submissions), the instance only if there is a new 10-Q. The pacing
// for all SEC fetches is in SecTakt; in addition the fetches of this class are at least PAUSE_MS apart.
class QuartalsAbruf(
    private val netz: Netz,
    private val speicher: FirmenSpeicher,
    private val jetzt: () -> Long,
    private val warte: suspend (Long) -> Unit = { delay(it) },
) {
    interface Netz {
        // Response text of the SEC; null on error
        suspend fun text(url: String): String?

        // Instance as text, at most QuartalsXbrl.MAX_BYTES unpacked; null on error or if too large
        suspend fun fetchInstance(url: String): String?
    }

    companion object {
        const val DATEI = "sec_quartal.json"
        const val WOCHE_MS = 7 * 86_400_000L
        const val PAUSE_MS = 500L
        private const val MAX_WERTE = 200
    }

    enum class Status { OK, KEIN_BERICHT, FEHLER }

    @Serializable
    class Eintrag(val abgerufen: Long = 0L, val acc: String = "", val status: Int = Status.OK.ordinal, val auswertung: QuartalsXbrl.Auswertung? = null)

    @Serializable
    class Datei(val werte: Map<String, Eintrag> = emptyMap())

    class Ergebnis(val status: Status, val auswertung: QuartalsXbrl.Auswertung? = null)

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val sperre = Mutex()
    private var stand: MutableMap<String, Eintrag>? = null

    private fun valuesOf(): MutableMap<String, Eintrag> =
        stand ?: (speicher.readFrom(DATEI)?.let { runCatching { json.decodeFromString(Datei.serializer(), it) }.getOrNull() }?.werte?.toMutableMap() ?: HashMap()).also { stand = it }

    private fun putAway(symbol: String, e: Eintrag): Ergebnis {
        val m = valuesOf()
        m[symbol] = e
        if (m.size > MAX_WERTE) m.entries.sortedBy { it.value.abgerufen }.take(m.size - MAX_WERTE).forEach { m.remove(it.key) }
        runCatching { speicher.writeOut(DATEI, json.encodeToString(Datei.serializer(), Datei(m))) }
        return Ergebnis(Status.entries.getOrElse(e.status) { Status.FEHLER }, e.auswertung)
    }

    private fun resultOf(e: Eintrag) = Ergebnis(Status.entries.getOrElse(e.status) { Status.FEHLER }, e.auswertung)

    private fun currentOne(e: Eintrag) = e.auswertung == null || e.auswertung.format >= QuartalsXbrl.FORMAT

    // Stored state without fetch; null without entry
    suspend fun storedValue(symbol: String): Ergebnis? = sperre.withLock { valuesOf()[symbol]?.let { resultOf(it) } }

    suspend fun loadFrom(symbol: String, cik: String): Ergebnis = sperre.withLock {
        val alt = valuesOf()[symbol]
        val t = jetzt()
        if (alt != null && t - alt.abgerufen < WOCHE_MS && alt.status != Status.FEHLER.ordinal && currentOne(alt)) return@withLock resultOf(alt)
        val liste = netz.text(SecBericht.submissionsUrl(cik)) ?: return@withLock alt?.let { resultOf(it) } ?: Ergebnis(Status.FEHLER)
        val neu = QuartalsXbrl.latestPeriodicReport(liste) ?: return@withLock putAway(symbol, Eintrag(t, "", Status.KEIN_BERICHT.ordinal))
        if (alt != null && alt.acc == neu.acc && alt.status == Status.OK.ordinal && currentOne(alt)) return@withLock putAway(symbol, Eintrag(t, alt.acc, alt.status, alt.auswertung))
        warte(PAUSE_MS)
        val index = netz.text(SecBericht.filingDirectoryUrl(cik, neu.acc)) ?: return@withLock alt?.let { resultOf(it) } ?: Ergebnis(Status.FEHLER)
        val inst = SecBericht.instanceFile(index)?.takeIf { it.groesse <= QuartalsXbrl.MAX_BYTES } ?: return@withLock putAway(symbol, Eintrag(t, neu.acc, Status.KEIN_BERICHT.ordinal))
        warte(PAUSE_MS)
        val xml = netz.fetchInstance(SecBericht.filingArchiveUrl(cik, neu.acc, inst.datei)) ?: return@withLock alt?.let { resultOf(it) } ?: Ergebnis(Status.FEHLER)
        val a = runCatching { QuartalsXbrl.evaluate(xml) }.getOrNull()
            ?: return@withLock putAway(symbol, Eintrag(t, neu.acc, Status.KEIN_BERICHT.ordinal))
        putAway(symbol, Eintrag(t, neu.acc, Status.OK.ordinal, a))
    }
}
