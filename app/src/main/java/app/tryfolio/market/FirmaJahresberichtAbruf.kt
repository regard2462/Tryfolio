package app.tryfolio.market

import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

// Fetch and storage of the details from the latest annual report (auditor, doubt, control weakness, CAM, proceedings).
// The main document is read only if there is a new report for the company (a fetch of the filing list checks
// this); it is read as a stream without storing it, only the small result per company is saved.
object JahresberichtAbruf {
    class Ergebnis(
        val cik: String, val acc: String, val form: String, val eingang: String, val stichtag: String, val datei: String,
        // null: document too large or not readable
        val befund: Jahresbericht.Befund?,
    ) {
        // Address of the document at the SEC
        val adresse: String get() = SecInsider.filingArchiveUrl(cik, acc, datei)
    }

    @Serializable
    private class Stand(
        val acc: String = "", val form: String = "", val eingang: String = "", val stichtag: String = "", val datei: String = "",
        val lesestand: Int = 0, val befund: Jahresbericht.Befund? = null,
    )

    @Serializable
    private class Datei(val werte: Map<String, Stand> = emptyMap())

    // Increment with every change to the reading rules, then it is read anew
    private const val LESE_STAND = 3
    private const val MAX_WERTE = 150
    private const val GUELTIG_MS = 12 * 3_600_000L
    // The size of the list counts the whole filing; the document itself limits the reading (Jahresbericht.MAX_ZEICHEN)
    private const val MAX_DOKUMENT = 400_000_000L

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Ergebnis>>()
    private val stand = HashMap<String, Stand>()
    private var gelesen = false

    fun remembered(cik: String): Ergebnis? = speicher[cik]?.second

    private fun readFromStore(datei: SichereDatei?) {
        if (gelesen || datei == null) return
        gelesen = true
        val d = runCatching { json.decodeFromString(Datei.serializer(), datei.readFrom().decodeToString()) }.getOrNull() ?: return
        stand.putAll(d.werte.filterValues { it.lesestand == LESE_STAND })
    }

    private fun writeOut(datei: SichereDatei?) {
        if (datei == null) return
        while (stand.size > MAX_WERTE) stand.remove(stand.keys.first())
        runCatching { datei.writeOut(json.encodeToString(Datei.serializer(), Datei(stand.toMap())).encodeToByteArray()) }
    }

    // null: no annual report or fetch failed (nothing remembered). heute: current year.
    suspend fun loadFrom(cik: String, kennung: String, heute: Int, jetzt: Long = System.currentTimeMillis(), datei: SichereDatei? = null): Ergebnis? {
        speicher[cik]?.let { if (jetzt - it.first < GUELTIG_MS) return it.second }
        return sperre.withLock {
            speicher[cik]?.let { if (jetzt - it.first < GUELTIG_MS) return@withLock it.second }
            readFromStore(datei)
            try {
                val liste = FirmaSec.buildRequest(SecBericht.submissionsUrl(cik), kennung, max = 6_000_000)
                if (!liste.ok) return@withLock null
                val text = liste.text.orEmpty()
                val jb = SecBericht.latestAnnualReport(text) ?: return@withLock null
                val dok = SecBericht.mainDocument(text, jb.acc) ?: return@withLock null
                val alt = stand[cik]
                val befund: Jahresbericht.Befund? = if (alt != null && alt.acc == jb.acc) alt.befund
                else if (dok.groesse > MAX_DOKUMENT) null
                else {
                    val url = SecBericht.filingArchiveUrl(cik, jb.acc, dok.datei)
                    val t = try {
                        FirmaSec.streamOf(url, kennung) { Jahresbericht.toPlainText(it) } ?: return@withLock null
                    } catch (_: Jahresbericht.ZuGross) { null }
                    // The chapters on proceedings are those of a 10-K; in other forms the same words head tables and other notes
                    t?.let { Jahresbericht.evaluate(it, heute) }?.let { if (jb.form.startsWith("10-K")) it else it.copy(verfahren = emptyList()) }
                }
                stand[cik] = Stand(jb.acc, jb.form, jb.eingang, jb.stichtag, dok.datei, LESE_STAND, befund)
                writeOut(datei)
                val e = Ergebnis(cik, jb.acc, jb.form, jb.eingang, jb.stichtag, dok.datei, befund)
                speicher[cik] = jetzt to e
                e
            } catch (_: FirmaSec.Gesperrt) {
                null
            }
        }
    }
}
