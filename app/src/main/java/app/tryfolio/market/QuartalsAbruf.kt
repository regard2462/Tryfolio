package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// [0.88] Abruf und Speicher der Quartalszahlen je Segment und der Betriebskennzahlen (market/QuartalsXbrl.kt). Je Wert hoechstens
// einmal pro Woche eine Nachfrage bei der SEC (Liste der Einreichungen), die Instanz nur, wenn ein neuer 10-Q vorliegt. Der Takt
// fuer alle SEC-Abrufe steht in SecTakt; dazu liegen die Abrufe dieser Klasse mindestens PAUSE_MS auseinander.
class QuartalsAbruf(
    private val netz: Netz,
    private val speicher: FirmenSpeicher,
    private val jetzt: () -> Long,
    private val warte: suspend (Long) -> Unit = { delay(it) },
) {
    interface Netz {
        // Antworttext der SEC; null bei Fehler
        suspend fun text(url: String): String?

        // Instanz als Text, hoechstens QuartalsXbrl.MAX_BYTES entpackt; null bei Fehler oder zu gross
        suspend fun instanz(url: String): String?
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

    private fun werte(): MutableMap<String, Eintrag> =
        stand ?: (speicher.lesen(DATEI)?.let { runCatching { json.decodeFromString(Datei.serializer(), it) }.getOrNull() }?.werte?.toMutableMap() ?: HashMap()).also { stand = it }

    private fun ablegen(symbol: String, e: Eintrag): Ergebnis {
        val m = werte()
        m[symbol] = e
        if (m.size > MAX_WERTE) m.entries.sortedBy { it.value.abgerufen }.take(m.size - MAX_WERTE).forEach { m.remove(it.key) }
        runCatching { speicher.schreiben(DATEI, json.encodeToString(Datei.serializer(), Datei(m))) }
        return Ergebnis(Status.entries.getOrElse(e.status) { Status.FEHLER }, e.auswertung)
    }

    private fun ergebnis(e: Eintrag) = Ergebnis(Status.entries.getOrElse(e.status) { Status.FEHLER }, e.auswertung)

    private fun aktuell(e: Eintrag) = e.auswertung == null || e.auswertung.format >= QuartalsXbrl.FORMAT

    // Gespeicherter Stand ohne Abruf; null ohne Eintrag
    suspend fun gespeichert(symbol: String): Ergebnis? = sperre.withLock { werte()[symbol]?.let { ergebnis(it) } }

    suspend fun laden(symbol: String, cik: String): Ergebnis = sperre.withLock {
        val alt = werte()[symbol]
        val t = jetzt()
        if (alt != null && t - alt.abgerufen < WOCHE_MS && alt.status != Status.FEHLER.ordinal && aktuell(alt)) return@withLock ergebnis(alt)
        val liste = netz.text(SecBericht.submissionsAdresse(cik)) ?: return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.FEHLER)
        val neu = QuartalsXbrl.juengsterBericht(liste) ?: return@withLock ablegen(symbol, Eintrag(t, "", Status.KEIN_BERICHT.ordinal))
        if (alt != null && alt.acc == neu.acc && alt.status == Status.OK.ordinal && aktuell(alt)) return@withLock ablegen(symbol, Eintrag(t, alt.acc, alt.status, alt.auswertung))
        warte(PAUSE_MS)
        val index = netz.text(SecBericht.verzeichnisAdresse(cik, neu.acc)) ?: return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.FEHLER)
        val inst = SecBericht.instanzDatei(index)?.takeIf { it.groesse <= QuartalsXbrl.MAX_BYTES } ?: return@withLock ablegen(symbol, Eintrag(t, neu.acc, Status.KEIN_BERICHT.ordinal))
        warte(PAUSE_MS)
        val xml = netz.instanz(SecBericht.archivAdresse(cik, neu.acc, inst.datei)) ?: return@withLock alt?.let { ergebnis(it) } ?: Ergebnis(Status.FEHLER)
        val a = runCatching { QuartalsXbrl.auswerten(xml) }.getOrNull()
            ?: return@withLock ablegen(symbol, Eintrag(t, neu.acc, Status.KEIN_BERICHT.ordinal))
        ablegen(symbol, Eintrag(t, neu.acc, Status.OK.ordinal, a))
    }
}
