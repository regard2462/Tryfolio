package app.tryfolio.market

import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.InputStream
import java.util.zip.ZipInputStream

// Form AP of the PCAOB: for every audit report on an issuer, the audit firms report the responsible
// partner and other participating auditors with their share. The PCAOB offers the whole data set as a
// zip with a CSV file for download (renewed daily, about 13 MB). The app reads the file once as a stream and
// keeps only a small index (last four reporting years per issuer, without funds and employee benefit plans);
// fetch only on the user's tap.
object Pcaob {
    const val ADRESSE = "https://assets.pcaobus.org/firm-filings/FirmFilings.zip"
    const val QUELLE = "Public Company Accounting Oversight Board (pcaobus.org)"
    const val QUELLE_ADRESSE = "https://pcaobus.org/resources/auditorsearch"
    private const val JE_EMITTENT = 4

    // Share of another auditor in the audit, lower bound in percent
    data class Anteil(val firma: String, val ab: Int)

    // ende: end of the fiscal year (YYYY-MM-DD)
    data class Eintrag(val ende: String, val firmaId: String, val firma: String, val partnerId: String, val partner: String, val andere: List<Anteil>)

    // newest first
    data class Ergebnis(val eintraege: List<Eintrag>) {
        val aktuell: Eintrag get() = eintraege.first()

        // First reporting year of the series in which partner and firm stay the same (Form AP reaches back no further than the data, from 2017)
        val partnerSeit: Int
            get() {
                var seit = aktuell.ende.take(4).toIntOrNull() ?: 0
                for (e in eintraege.drop(1)) {
                    if (e.partnerId == aktuell.partnerId && e.firmaId == aktuell.firmaId) seit = e.ende.take(4).toIntOrNull() ?: seit else break
                }
                return seit
            }
    }

    class Index(val stand: String, val werte: Map<String, List<Eintrag>>) {
        fun forItem(cik: String): Ergebnis? = werte[cik.trim().trimStart('0')]?.takeIf { it.isNotEmpty() }?.let { Ergebnis(it) }
    }

    // ------------------------------------------------------------ CSV as a stream

    internal class CsvLeser(private val r: Utf8Strom) {
        private var vorgemerkt = -2

        private fun nearestSignal(): Int = r.lies()

        private fun lies(): Int = if (vorgemerkt != -2) vorgemerkt.also { vorgemerkt = -2 } else nearestSignal()

        // A record (fields in quotation marks may contain line breaks and commas); null at the end
        fun sentenceOrRate(): List<String>? {
            val felder = ArrayList<String>(64)
            val sb = StringBuilder()
            var inAnf = false
            var gelesen = false
            while (true) {
                val c = lies()
                if (c < 0) {
                    if (!gelesen) return null
                    felder.add(sb.toString())
                    return felder
                }
                gelesen = true
                val ch = c.toChar()
                if (inAnf) {
                    if (ch == '"') {
                        val d = lies()
                        if (d == '"'.code) sb.append('"') else { inAnf = false; vorgemerkt = d }
                    } else sb.append(ch)
                } else when (ch) {
                    '"' -> inAnf = true
                    ',' -> { felder.add(sb.toString()); sb.setLength(0) }
                    '\n' -> { felder.add(sb.toString()); return felder }
                    '\r' -> {}
                    else -> sb.append(ch)
                }
            }
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    // "7/20/2017 12:00:00 AM" to "2017-07-20"; "" for an unreadable date
    internal fun dateOf(s: String): String {
        val t = s.trim().substringBefore(' ').split('/')
        if (t.size != 3) return ""
        val m = t[0].toIntOrNull() ?: return ""
        val d = t[1].toIntOrNull() ?: return ""
        val j = t[2].toIntOrNull() ?: return ""
        return j.toString().padStart(4, '0') + "-" + m.toString().padStart(2, '0') + "-" + d.toString().padStart(2, '0')
    }

    private val ZAHL = Regex("\\d+")

    // Other auditors with a share of 5 percent or more from the field „Audit Not Divided Percent Information“ (JSON list)
    internal fun oppositeEnd(feld: String): List<Anteil> {
        if (feld.isBlank()) return emptyList()
        return runCatching {
            json.parseToJsonElement(feld).jsonArray.mapNotNull { e ->
                val o = e.jsonObject
                val name = o["FirmName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().replace(Regex("[\\t\\n,~^]"), " ")
                val ab = ZAHL.find(o["Percentage"]?.jsonPrimitive?.contentOrNull.orEmpty())?.value?.toIntOrNull()
                    ?: o["Range"]?.jsonPrimitive?.contentOrNull?.takeIf { !it.startsWith("Less", true) }?.let { ZAHL.find(it)?.value?.toIntOrNull() }
                if (name.isBlank() || ab == null || ab < 5) null else Anteil(name, ab)
            }.sortedByDescending { it.ab }.take(3)
        }.getOrDefault(emptyList())
    }

    // Index from the zip stream: per issuer (CIK) the last four reporting years, only valid (not replaced) filings
    // of issuers without funds and employee benefit plans.
    fun buildFrom(zip: InputStream, stand: String): Index {
        val z = ZipInputStream(zip)
        var e = z.nextEntry
        while (e != null && !e.name.endsWith(".csv", true)) e = z.nextEntry
        if (e == null) return Index(stand, emptyMap())
        return aus(Utf8Strom(z), stand)
    }

    internal fun aus(leser: Utf8Strom, stand: String): Index {
        val csv = CsvLeser(leser)
        val kopf = csv.sentenceOrRate() ?: return Index(stand, emptyMap())
        fun sp(name: String) = kopf.indexOfFirst { it.trim() == name }
        val iNeu = sp("Latest Form AP Filing"); val iFirmaId = sp("Firm ID"); val iFirma = sp("Firm Name"); val iCik = sp("Issuer CIK")
        val iEnde = sp("Fiscal Period End Date"); val iNach = sp("Engagement Partner Last Name"); val iVor = sp("Engagement Partner First Name")
        val iMitte = sp("Engagement Partner Middle Name"); val iPid = sp("Engagement Partner ID"); val iArt = sp("Audit Report Type")
        val iAndere = sp("Audit Not Divided Percent Information")
        if (listOf(iNeu, iFirmaId, iFirma, iCik, iEnde, iNach, iVor, iPid, iArt).any { it < 0 }) return Index(stand, emptyMap())
        val werte = HashMap<String, MutableList<Eintrag>>()
        while (true) {
            val s = csv.sentenceOrRate() ?: break
            if (s.size != kopf.size || s[iNeu].trim() != "1") continue
            val art = s[iArt]
            // „Issuer, other than Employee Benefit Plan or Investment Company“; funds and pension plans have their own types
            if (!art.startsWith("Issuer")) continue
            val cik = s[iCik].trim().trimStart('0')
            val ende = dateOf(s[iEnde])
            if (cik.isEmpty() || ende.isEmpty()) continue
            val partner = listOf(s[iVor], if (iMitte >= 0) s[iMitte] else "", s[iNach]).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
            val liste = werte.getOrPut(cik) { ArrayList(JE_EMITTENT + 1) }
            liste.removeAll { it.ende == ende }
            liste.add(Eintrag(ende, s[iFirmaId].trim(), s[iFirma].trim(), s[iPid].trim(), partner, if (iAndere >= 0) oppositeEnd(s[iAndere]) else emptyList()))
            if (liste.size > JE_EMITTENT) liste.remove(liste.minBy { it.ende })
        }
        return Index(stand, werte.mapValues { (_, l) -> l.sortedByDescending { it.ende } })
    }

    // ------------------------------------------------------------ Storage (small text file)

    private fun sanitized(s: String) = s.replace(Regex("[\\t\\n\\r|;~^]"), " ")

    // Line per issuer: cik TAB entry TAB entry ...; entry: ende|firmaId|firma|partnerId|partner|firma~ab^firma~ab
    fun writeOut(i: Index): String {
        val sb = StringBuilder("v1\t").append(i.stand).append('\n')
        for ((cik, l) in i.werte) {
            sb.append(cik)
            for (e in l) {
                sb.append('\t').append(e.ende).append('|').append(sanitized(e.firmaId)).append('|').append(sanitized(e.firma)).append('|')
                    .append(sanitized(e.partnerId)).append('|').append(sanitized(e.partner)).append('|')
                    .append(e.andere.joinToString("^") { sanitized(it.firma) + "~" + it.ab })
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    fun readFrom(text: String): Index? {
        val zeilen = text.lineSequence().iterator()
        if (!zeilen.hasNext()) return null
        val kopf = zeilen.next().split('\t')
        if (kopf.size < 2 || kopf[0] != "v1") return null
        val werte = HashMap<String, List<Eintrag>>()
        for (z in zeilen) {
            if (z.isBlank()) continue
            val t = z.split('\t')
            werte[t[0]] = t.drop(1).mapNotNull { x ->
                val f = x.split('|')
                if (f.size < 6) null else Eintrag(
                    f[0], f[1], f[2], f[3], f[4],
                    f[5].split('^').filter { it.contains('~') }.mapNotNull { a -> a.substringAfterLast('~').toIntOrNull()?.let { Anteil(a.substringBeforeLast('~'), it) } },
                )
            }
        }
        return Index(kopf[1], werte)
    }
}

// Fetch and storage of the Form AP index. The index is a small file on the device and is valid until it is older than
// 120 days; it is loaded only on explicit request (over 13 MB, read as a stream, none of it stored).
object PcaobAbruf {
    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    @Volatile private var index: Pcaob.Index? = null
    private var gelesen = false
    const val ALT_TAGE = 120L

    // The fetch runs in a scope of its own, so that it is not cancelled when the card scrolls out of view
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _laeuft = MutableStateFlow(false)
    private val _stand = MutableStateFlow<String?>(null)

    // Whether the index is currently being loaded
    val laeuft: StateFlow<Boolean> = _laeuft.asStateFlow()

    // State of the index (YYYY-MM-DD) as soon as there is one; changes after every load
    val stand: StateFlow<String?> = _stand.asStateFlow()

    // The index without a fetch; null if there is none
    fun isAvailableNow(datei: SichereDatei?): Pcaob.Index? {
        index?.let { return it }
        if (gelesen || datei == null) return index
        gelesen = true
        index = runCatching { Pcaob.readFrom(datei.readFrom().decodeToString()) }.getOrNull()
        _stand.value = index?.stand
        return index
    }

    // Whether the index is missing or too old
    fun isOutdated(datei: SichereDatei?, heute: java.time.LocalDate): Boolean {
        val s = isAvailableNow(datei)?.stand ?: return true
        val d = runCatching { java.time.LocalDate.parse(s) }.getOrNull() ?: return true
        return java.time.temporal.ChronoUnit.DAYS.between(d, heute) > ALT_TAGE
    }

    // Loads the file as a stream and builds the index; null on a network error
    suspend fun loadFrom(datei: SichereDatei?, heute: java.time.LocalDate): Pcaob.Index? = sperre.withLock {
        val neu = runCatching {
            api.streamOf(Pcaob.ADRESSE, mapOf("Accept" to "*/*")) { Pcaob.buildFrom(it, heute.toString()) }
        }.getOrNull() ?: return@withLock null
        if (neu.werte.isEmpty()) return@withLock null
        index = neu
        if (datei != null) runCatching { datei.writeOut(Pcaob.writeOut(neu).encodeToByteArray()) }
        _stand.value = neu.stand
        neu
    }

    // Starts loading in the background (only at the user's request)
    fun startUp(datei: SichereDatei?, heute: java.time.LocalDate) {
        if (!_laeuft.compareAndSet(false, true)) return
        bereich.launch {
            try { loadFrom(datei, heute) } finally { _laeuft.value = false }
        }
    }
}
