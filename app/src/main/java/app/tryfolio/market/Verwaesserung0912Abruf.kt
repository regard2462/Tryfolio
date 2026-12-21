package app.tryfolio.market

import app.tryfolio.engine.VerwaesserungText
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// [0912, IDEEN-088 item 1] Fetch of the texts from which VerwaesserungText reads ATM programmes, variable conversion prices and proposals for more
// authorised shares: the latest report (10-Q or 10-K), the latest prospectus supplements (424B5), 8-K with Item 1.01 and the
// latest invitation to the annual meeting (DEF 14A). At most six documents per call, one after the other, SEC identifier as for the other
// SEC fetches (FirmaSec: 200 ms spacing, nothing during a block after 403 or 429). What has been read from a document never
// changes and stays permanently in a small file (one entry per filing number). The authorised shares come from the companyfacts,
// which KapitalAbruf fetches anyway (dilutionFromFacts).
object VerwaesserungAbruf {
    // atmBeendet: receipt of the filing that states the ATM programme has been terminated, if it is the latest statement on the ATM (atm is then null)
    class Ergebnis(val atm: VerwaesserungText.Atm?, val wandel: Boolean, val erhoehung: Boolean, val gelesen: Int, val atmBeendet: String? = null)

    @Serializable
    private class Dok(val bits: Int = 0, val betrag: Double = 0.0)

    @Serializable
    private class Datei(val dok: Map<String, Dok> = emptyMap(), val stand: Int = 0)

    // Increment with every change to the reading rules, then it is read anew
    private const val LESE_STAND = 3
    private const val MAX_DOKUMENTE = 6
    private const val MAX_GESPEICHERT = 600
    private const val GUELTIG_MS = 12 * 3_600_000L
    private const val MAX_HTML = 1_200_000

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Ergebnis>>()
    private val gelesen = LinkedHashMap<String, Dok>()
    private var dateiGelesen = false
    private val genehmigtSpeicher = ConcurrentHashMap<String, Pair<Long, VerwaesserungText.Genehmigt?>>()

    private val PERIODISCH = setOf("10-Q", "10-K", "10-KT")
    private val EINLADUNG = setOf("DEF 14A", "PRE 14A")

    // The filings that are read (newest first per type): report, two prospectus supplements, invitation, two 8-K with Item 1.02 (termination of an agreement), two 8-K with Item 1.01
    fun candidatesFor(liste: List<AchtK.Meldung>, heute: LocalDate): List<AchtK.Meldung> {
        val ab12 = heute.minusMonths(12).toString()
        val ab15 = heute.minusMonths(15).toString()
        val neu = liste.sortedByDescending { it.eingang }
        fun f(m: AchtK.Meldung) = m.form.uppercase()
        return listOfNotNull(neu.firstOrNull { f(it) in PERIODISCH && it.eingang >= ab15 }) +
            neu.filter { f(it) == "424B5" && it.eingang >= ab12 }.take(2) +
            neu.filter { f(it) == "8-K" && "1.02" in it.items && it.eingang >= ab12 }.take(2) +
            listOfNotNull(neu.firstOrNull { f(it) in EINLADUNG && it.eingang >= ab12 }) +
            neu.filter { f(it) == "8-K" && "1.01" in it.items && it.eingang >= ab12 }.take(2)
    }

    fun remembered(symbol: String): Ergebnis? = speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < GUELTIG_MS }?.second

    private fun readFromStore(datei: SichereDatei?) {
        if (dateiGelesen || datei == null) return
        dateiGelesen = true
        val d = runCatching { json.decodeFromString(Datei.serializer(), datei.readFrom().decodeToString()) }.getOrNull() ?: return
        if (d.stand == LESE_STAND) gelesen.putAll(d.dok)
    }

    private fun writeOut(datei: SichereDatei?) {
        if (datei == null) return
        while (gelesen.size > MAX_GESPEICHERT) gelesen.remove(gelesen.keys.first())
        runCatching { datei.writeOut(json.encodeToString(Datei.serializer(), Datei(gelesen.toMap(), LESE_STAND)).encodeToByteArray()) }
    }

    // Read and evaluate a document; null on network error (later again), an empty finding for a too large or unreadable document
    private suspend fun readDilutionDoc(form: String, url: String, kennung: String, achtKBeendigung: Boolean = false): Dok? {
        val f = form.uppercase()
        val text: String = if (f in PERIODISCH) {
            try {
                FirmaSec.streamOf(url, kennung) { Jahresbericht.toPlainText(it) } ?: return null
            } catch (_: Jahresbericht.ZuGross) {
                return Dok()
            }
        } else {
            val roh = FirmaSec.streamOf(url, kennung) { Antwortgrenze.readUntil(it, MAX_HTML) } ?: return null
            AchtK.toPlainText(String(roh, Charsets.UTF_8))
        }
        return withContext(Dispatchers.Default) {
            val klar = text.replace(Regex("[\\u0001-\\u0003]"), " ")
            if (f in EINLADUNG) {
                Dok(if (VerwaesserungText.isIncreaseApproved(klar)) VerwaesserungText.ERHOEHUNG else 0)
            } else {
                val atm = VerwaesserungText.detectAtmProgram(klar)
                val wandel = VerwaesserungText.isVariableConversion(klar)
                val beendet = (atm != null || achtKBeendigung) && VerwaesserungText.isAtmEnded(klar, streng = !achtKBeendigung)
                Dok(
                    (if (atm != null) VerwaesserungText.ATM else 0) or (if (wandel) VerwaesserungText.WANDEL else 0) or (if (beendet) VerwaesserungText.BEENDET else 0),
                    atm?.betrag ?: 0.0,
                )
            }
        }
    }

    class Auswahl(val eingang: String, val bits: Int, val betrag: Double)

    // Findings from the documents read (receipt, bits, amount). The latest statement on the ATM programme applies: if the newest document
    // referring to the ATM states the programme is terminated, it is not an active finding; a newer programme after the termination counts again.
    // On equal receipt the termination wins (a filing that states both has not replaced the programme).
    internal fun evaluate(docs: List<Auswahl>): Ergebnis {
        val atmDocs = docs.filter { it.bits and (VerwaesserungText.ATM or VerwaesserungText.BEENDET) != 0 }
        val juengster = atmDocs.maxWithOrNull(compareBy<Auswahl> { it.eingang }.thenBy { it.bits and VerwaesserungText.BEENDET })
        val beendet = juengster != null && juengster.bits and VerwaesserungText.BEENDET != 0
        val aktiv = if (beendet) emptyList() else atmDocs.filter { it.bits and VerwaesserungText.ATM != 0 && it.eingang >= (atmDocs.filter { d -> d.bits and VerwaesserungText.BEENDET != 0 }.maxOfOrNull { d -> d.eingang } ?: "") }
        return Ergebnis(
            atm = if (aktiv.isEmpty()) null else VerwaesserungText.Atm(aktiv.maxOf { it.betrag }.takeIf { it > 0.0 }),
            wandel = docs.any { it.bits and VerwaesserungText.WANDEL != 0 },
            erhoehung = docs.any { it.bits and VerwaesserungText.ERHOEHUNG != 0 },
            gelesen = docs.size,
            atmBeendet = if (beendet) juengster!!.eingang else null,
        )
    }

    // Findings of the documents in the list, as far as read. null if no document could be read or the SEC is blocking and nothing remembered exists.
    suspend fun loadFrom(symbol: String, kennung: String, cik: String, kandidaten: List<AchtK.Meldung>, datei: SichereDatei? = null): Ergebnis? {
        remembered(symbol)?.let { return it }
        if (kandidaten.isEmpty()) return null
        return sperre.withLock {
            remembered(symbol)?.let { return@withLock it }
            readFromStore(datei)
            var geaendert = false
            var gelesenJetzt = 0
            var luecke = false
            for (m in kandidaten) {
                if (gelesen[m.accession] != null) continue
                if (gelesenJetzt >= MAX_DOKUMENTE) break
                val d = try {
                    readDilutionDoc(m.form, SecInsider.filingArchiveUrl(cik, m.accession, m.datei), kennung, "1.02" in m.items)
                } catch (_: FirmaSec.Gesperrt) {
                    luecke = true
                    break
                }
                if (d == null) { luecke = true; continue }
                gelesen[m.accession] = d
                geaendert = true
                gelesenJetzt++
            }
            if (geaendert) writeOut(datei)
            val docs = kandidaten.mapNotNull { m -> gelesen[m.accession]?.let { m to it } }
            if (docs.isEmpty()) return@withLock null
            val erg = evaluate(docs.map { (m, d) -> Auswahl(m.eingang, d.bits, d.betrag) })
            // If a document is missing (block, network), the very termination of a programme may be unread: show, do not remember
            if (!luecke) speicher[symbol] = System.currentTimeMillis() to erg
            erg
        }
    }

    // ------------------------------------------------------------ Authorised shares from the companyfacts

    private fun cikKey(cik: String) = cik.trimStart('0')

    // Called by KapitalAbruf as soon as a company's companyfacts are loaded: no fetch of its own
    fun dilutionFromFacts(cik: String, text: String, jetzt: Long = System.currentTimeMillis()) {
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L)).toString()
        genehmigtSpeicher[cikKey(cik)] = jetzt to VerwaesserungText.authorizedShares(text, heute)
    }

    fun cachedAuthorizedShares(cik: String, jetzt: Long = System.currentTimeMillis()): VerwaesserungText.Genehmigt? =
        genehmigtSpeicher[cikKey(cik)]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second
}
