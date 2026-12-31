package app.tryfolio.market

import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.util.zip.ZipInputStream

// Details from Form ADV on the managers of copy trading [0.88]: assets under management, number of clients, employees, headquarters and the
// entry in the investment adviser register (IAPD). The source is the monthly file "Information About Registered Investment Advisers
// and Exempt Reporting Advisers" of the SEC (zip with a CSV, about 5 MB, unpacked about 43 MB). The file is read as a stream, only
// the rows of the app's managers are kept; a row belongs to a manager if the CIK matches (column "CIK#") or, without a
// match, the company name. The SEC's page names no terms of use and points out that the information has not been
// verified by the SEC. Fetch only with contact details, at most once a month.
object AdvManager {
    const val SEITE = "https://www.sec.gov/data-research/sec-markets-data/information-about-registered-investment-advisers-exempt-reporting-advisers"
    private const val HOST = "https://www.sec.gov"

    // Managers of the app: CIK of the 13F filing and names under which the company may appear in the register.
    class Ziel(val cik: String, val namen: List<String>)

    // Row of the register. raum: Regulatory Assets under Management (Item 5.F.(2)(c), gross, in dollars); kunden: sum of the
    // client numbers from Item 5.D, 0 if not stated; treffer: "cik" or "name"; tag: date of the latest Form ADV (YYYY-MM-DD).
    @Serializable
    data class Eintrag(
        val cik: String, val crd: String, val sec: String, val name: String,
        val raum: Double = 0.0, val kunden: Int = 0, val mitarbeiter: Int = 0,
        val ort: String = "", val land: String = "", val tag: String = "", val treffer: String = "cik",
    )

    @Serializable
    data class Stand(val datei: String = "", val abgerufen: Long = 0L, val ziele: List<String> = emptyList(), val eintraege: Map<String, Eintrag> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    fun iapdUrl(crd: String) = "https://adviserinfo.sec.gov/firm/summary/" + crd.trim()

    // Address of the file of registered advisers: the first link on the page to an ia*.zip without "exempt".
    fun fileUrlFromPage(html: String): String? {
        val href = Regex("href=\"([^\"]*?/ia\\d+(?:-registered)?\\.zip)\"", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1) ?: return null
        return when {
            href.startsWith("http") -> href
            href.startsWith("/") -> HOST + href
            else -> "$HOST/$href"
        }
    }

    // ------------------------------------------------------------ Reading CSV

    // One record of the CSV (fields in quotation marks may contain commas, line breaks and doubled quotation marks);
    // null at the end of the file.
    internal fun sentenceOrRate(r: Reader): List<String>? {
        val felder = ArrayList<String>()
        val b = StringBuilder()
        var inAnf = false
        var gelesen = false
        while (true) {
            val c = r.read()
            if (c < 0) {
                if (!gelesen) return null
                felder += b.toString()
                return felder
            }
            gelesen = true
            val ch = c.toChar()
            if (inAnf) {
                if (ch == '"') {
                    r.mark(1)
                    val n = r.read()
                    if (n == '"'.code) b.append('"') else { inAnf = false; if (n >= 0) r.reset() }
                } else b.append(ch)
            } else when (ch) {
                '"' -> inAnf = true
                ',' -> { felder += b.toString(); b.setLength(0) }
                '\r' -> {}
                '\n' -> { felder += b.toString(); return felder }
                else -> b.append(ch)
            }
        }
    }

    private fun normal(name: String): String {
        var t = name.lowercase().replace("&", " and ").replace(Regex("[^a-z0-9 ]"), " ")
        val suffix = setOf("llc", "lp", "llp", "inc", "corp", "corporation", "ltd", "limited", "co", "company", "plc", "the", "and")
        // "L.P." and "L.L.C." break down into single letters
        t = t.split(' ').filter { it.isNotEmpty() && it !in suffix && it != "l" && it != "p" && it != "c" }.joinToString("")
        return t
    }

    private fun numberFrom(s: String): Double = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    private fun dayFrom(s: String): String =
        Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(s)?.destructured?.let { (m, d, j) -> "$j-${m.padStart(2, '0')}-${d.padStart(2, '0')}" }.orEmpty()

    private val KUNDEN_SPALTEN = ('a'..'n').map { "5D($it)(1)" }

    // Reads the CSV and returns for each target the row that belongs to it: first the one with the same CIK, otherwise the one with the same name
    // (equal after removing legal form and punctuation, or one name starts with the other, at least ten characters and only
    // one such row in the whole register).
    fun readFrom(csv: Reader, ziele: List<Ziel>): Map<String, Eintrag> {
        val r = if (csv.markSupported()) csv else BufferedReader(csv)
        val kopf = sentenceOrRate(r)?.mapIndexed { i, n -> n.trim().removePrefix("\uFEFF") to i }?.toMap() ?: return emptyMap()
        fun i(n: String) = kopf[n] ?: -1
        val iCik = i("CIK#"); val iCrd = i("Organization CRD#"); val iSec = i("SEC#"); val iPrim = i("Primary Business Name"); val iLegal = i("Legal Name")
        val iOrt = i("Main Office City"); val iStaat = i("Main Office State"); val iLand = i("Main Office Country"); val iTag = i("Latest ADV Filing Date")
        val iMit = i("5A"); val iRaum = i("5F(2)(c)")
        val iKunden = KUNDEN_SPALTEN.map { i(it) }.filter { it >= 0 }
        if (iCik < 0 || iCrd < 0 || iPrim < 0) return emptyMap()
        val nachCik = ziele.associateBy { it.cik.trimStart('0') }
        val nachName = HashMap<String, MutableList<Ziel>>()
        ziele.forEach { z -> z.namen.map { normal(it) }.filter { it.length >= 4 }.forEach { nachName.getOrPut(it) { ArrayList() } += z } }
        val cikTreffer = HashMap<String, Eintrag>()
        val nameTreffer = HashMap<String, MutableList<Eintrag>>()
        while (true) {
            val f = sentenceOrRate(r) ?: break
            if (f.size < kopf.size - 2) continue
            fun fieldOf(k: Int) = if (k in f.indices) f[k].trim() else ""
            val cik = fieldOf(iCik).trimStart('0')
            val prim = fieldOf(iPrim)
            val legal = fieldOf(iLegal)
            val z0 = if (cik.isNotEmpty()) nachCik[cik] else null
            val np = normal(prim); val nl = normal(legal)
            val zName = if (z0 != null) null else (nachName[np] ?: nachName[nl])?.firstOrNull()
                ?: nachName.entries.firstOrNull { (n, _) -> n.length >= 10 && (np.startsWith(n) || n.startsWith(np) && np.length >= 10) }?.value?.firstOrNull()
            val z = z0 ?: zName ?: continue
            val e = Eintrag(
                z.cik.trimStart('0'), fieldOf(iCrd), fieldOf(iSec), prim.ifBlank { legal },
                raum = numberFrom(fieldOf(iRaum)), kunden = iKunden.sumOf { numberFrom(fieldOf(it)).toInt() }, mitarbeiter = numberFrom(fieldOf(iMit)).toInt(),
                ort = fieldOf(iOrt) + fieldOf(iStaat).takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty(), land = fieldOf(iLand), tag = dayFrom(fieldOf(iTag)),
                treffer = if (z0 != null) "cik" else "name",
            )
            if (z0 != null) cikTreffer[z.cik.trimStart('0')] = e else nameTreffer.getOrPut(z.cik.trimStart('0')) { ArrayList() } += e
        }
        // Name matches count only if there is exactly one row
        val aus = HashMap<String, Eintrag>(cikTreffer)
        for ((cik, l) in nameTreffer) if (cik !in aus && l.size == 1) aus[cik] = l.first()
        return aus
    }

    // Rows from the zip file as a stream (first CSV of the file).
    fun parseAdvZip(ins: InputStream, ziele: List<Ziel>): Map<String, Eintrag>? {
        val zip = ZipInputStream(ins)
        while (true) {
            val e = zip.nextEntry ?: return null
            if (e.name.lowercase().endsWith(".csv")) return readFrom(BufferedReader(InputStreamReader(zip, Charsets.ISO_8859_1), 1 shl 16), ziele)
        }
    }

    // ------------------------------------------------------------ Fetch

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    @Volatile private var speicher: Stand? = null
    @Volatile private var versuch = 0L

    private const val MONAT_MS = 32L * 24 * 3_600_000L
    private const val PAUSE_NACH_FEHLER_MS = 6L * 3_600_000L

    fun remembered(): Stand? = speicher

    // State for the targets: from memory or the file, after a month or with new targets anew from the SEC's file.
    // Without an identifier (contact details) or when blocked, the old state remains.
    suspend fun loadFrom(ziele: List<Ziel>, kennung: String?, datei: SichereDatei?, jetzt: Long = System.currentTimeMillis()): Stand? = sperre.withLock {
        val schluessel = ziele.map { it.cik.trimStart('0') }.sorted()
        if (speicher == null && datei != null) {
            speicher = runCatching { json.decodeFromString(Stand.serializer(), datei.readFrom().decodeToString()) }.getOrNull()
        }
        val alt = speicher
        val aktuell = alt != null && jetzt - alt.abgerufen < MONAT_MS && alt.ziele.containsAll(schluessel)
        if (aktuell || kennung == null || jetzt - versuch < PAUSE_NACH_FEHLER_MS || AbrufAblage.isBlocked("q:sec")) return@withLock alt
        versuch = jetzt
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        val seite = runCatching { api.buildRequest(SEITE, kopf).takeIf { it.ok }?.text }.getOrNull() ?: return@withLock alt
        val adresse = fileUrlFromPage(seite) ?: return@withLock alt
        val gefunden = runCatching { api.streamOf(adresse, kopf) { parseAdvZip(it, ziele) } }.getOrNull() ?: return@withLock alt
        val neu = Stand(adresse.substringAfterLast('/'), jetzt, (schluessel + alt?.ziele.orEmpty()).distinct().sorted(), (alt?.eintraege.orEmpty() + gefunden))
        speicher = neu
        if (datei != null) runCatching { datei.writeOut(json.encodeToString(Stand.serializer(), neu).encodeToByteArray()) }
        neu
    }
}
