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

// Angaben aus Form ADV zu den Verwaltern des Copytradings [0.88]: verwaltetes Vermoegen, Zahl der Kunden, Mitarbeiter, Sitz und der
// Eintrag im Verzeichnis der Anlageberater (IAPD). Quelle ist die monatliche Datei "Information About Registered Investment Advisers
// and Exempt Reporting Advisers" der SEC (Zip mit einer CSV, rund 5 MB, entpackt rund 43 MB). Die Datei wird als Strom gelesen, behalten
// werden nur die Zeilen der Verwalter der App; die Zeile eines Verwalters gehoert zu ihm, wenn die CIK stimmt (Spalte "CIK#") oder, ohne
// Treffer, der Name der Firma. Die Seite der SEC nennt keine Nutzungsbedingungen und weist darauf hin, dass die Angaben nicht von der SEC
// geprueft sind. Abruf nur mit Kontaktangabe, hoechstens einmal im Monat.
object AdvManager {
    const val SEITE = "https://www.sec.gov/data-research/sec-markets-data/information-about-registered-investment-advisers-exempt-reporting-advisers"
    private const val HOST = "https://www.sec.gov"

    // Verwalter der App: CIK der 13F-Meldung und Namen, unter denen die Firma im Verzeichnis stehen kann.
    class Ziel(val cik: String, val namen: List<String>)

    // Zeile des Verzeichnisses. raum: Regulatory Assets under Management (Item 5.F.(2)(c), brutto, in Dollar); kunden: Summe der
    // Kundenzahlen aus Item 5.D, 0 ohne Angabe; treffer: "cik" oder "name"; tag: Tag der letzten Form ADV (JJJJ-MM-TT).
    @Serializable
    data class Eintrag(
        val cik: String, val crd: String, val sec: String, val name: String,
        val raum: Double = 0.0, val kunden: Int = 0, val mitarbeiter: Int = 0,
        val ort: String = "", val land: String = "", val tag: String = "", val treffer: String = "cik",
    )

    @Serializable
    data class Stand(val datei: String = "", val abgerufen: Long = 0L, val ziele: List<String> = emptyList(), val eintraege: Map<String, Eintrag> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    fun iapdAdresse(crd: String) = "https://adviserinfo.sec.gov/firm/summary/" + crd.trim()

    // Adresse der Datei der registrierten Berater: der erste Verweis der Seite auf eine ia*.zip ohne "exempt".
    fun dateiAdresse(html: String): String? {
        val href = Regex("href=\"([^\"]*?/ia\\d+(?:-registered)?\\.zip)\"", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1) ?: return null
        return when {
            href.startsWith("http") -> href
            href.startsWith("/") -> HOST + href
            else -> "$HOST/$href"
        }
    }

    // ------------------------------------------------------------ CSV lesen

    // Ein Satz der CSV (Felder in Anfuehrungszeichen duerfen Kommas, Zeilenumbrueche und doppelte Anfuehrungszeichen enthalten);
    // null am Ende der Datei.
    internal fun satz(r: Reader): List<String>? {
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
        // "L.P." und "L.L.C." zerfallen in einzelne Buchstaben
        t = t.split(' ').filter { it.isNotEmpty() && it !in suffix && it != "l" && it != "p" && it != "c" }.joinToString("")
        return t
    }

    private fun zahl(s: String): Double = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    private fun tagVon(s: String): String =
        Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})").find(s)?.destructured?.let { (m, d, j) -> "$j-${m.padStart(2, '0')}-${d.padStart(2, '0')}" }.orEmpty()

    private val KUNDEN_SPALTEN = ('a'..'n').map { "5D($it)(1)" }

    // Liest die CSV und gibt je Ziel die Zeile zurueck, die zu ihm gehoert: zuerst die mit gleicher CIK, sonst die mit gleichem Namen
    // (gleich nach Entfernen von Rechtsform und Satzzeichen, oder der eine Name beginnt mit dem anderen, mindestens zehn Zeichen und nur
    // eine solche Zeile im ganzen Verzeichnis).
    fun lesen(csv: Reader, ziele: List<Ziel>): Map<String, Eintrag> {
        val r = if (csv.markSupported()) csv else BufferedReader(csv)
        val kopf = satz(r)?.mapIndexed { i, n -> n.trim().removePrefix("\uFEFF") to i }?.toMap() ?: return emptyMap()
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
            val f = satz(r) ?: break
            if (f.size < kopf.size - 2) continue
            fun feld(k: Int) = if (k in f.indices) f[k].trim() else ""
            val cik = feld(iCik).trimStart('0')
            val prim = feld(iPrim)
            val legal = feld(iLegal)
            val z0 = if (cik.isNotEmpty()) nachCik[cik] else null
            val np = normal(prim); val nl = normal(legal)
            val zName = if (z0 != null) null else (nachName[np] ?: nachName[nl])?.firstOrNull()
                ?: nachName.entries.firstOrNull { (n, _) -> n.length >= 10 && (np.startsWith(n) || n.startsWith(np) && np.length >= 10) }?.value?.firstOrNull()
            val z = z0 ?: zName ?: continue
            val e = Eintrag(
                z.cik.trimStart('0'), feld(iCrd), feld(iSec), prim.ifBlank { legal },
                raum = zahl(feld(iRaum)), kunden = iKunden.sumOf { zahl(feld(it)).toInt() }, mitarbeiter = zahl(feld(iMit)).toInt(),
                ort = feld(iOrt) + feld(iStaat).takeIf { it.isNotBlank() }?.let { ", $it" }.orEmpty(), land = feld(iLand), tag = tagVon(feld(iTag)),
                treffer = if (z0 != null) "cik" else "name",
            )
            if (z0 != null) cikTreffer[z.cik.trimStart('0')] = e else nameTreffer.getOrPut(z.cik.trimStart('0')) { ArrayList() } += e
        }
        // Namenstreffer gelten nur, wenn es genau eine Zeile gibt
        val aus = HashMap<String, Eintrag>(cikTreffer)
        for ((cik, l) in nameTreffer) if (cik !in aus && l.size == 1) aus[cik] = l.first()
        return aus
    }

    // Zeilen aus der Zip-Datei als Strom (erste CSV der Datei).
    fun lesenZip(ins: InputStream, ziele: List<Ziel>): Map<String, Eintrag>? {
        val zip = ZipInputStream(ins)
        while (true) {
            val e = zip.nextEntry ?: return null
            if (e.name.lowercase().endsWith(".csv")) return lesen(BufferedReader(InputStreamReader(zip, Charsets.ISO_8859_1), 1 shl 16), ziele)
        }
    }

    // ------------------------------------------------------------ Abruf

    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    @Volatile private var speicher: Stand? = null
    @Volatile private var versuch = 0L

    private const val MONAT_MS = 32L * 24 * 3_600_000L
    private const val PAUSE_NACH_FEHLER_MS = 6L * 3_600_000L

    fun gemerkt(): Stand? = speicher

    // Stand fuer die Ziele: aus dem Speicher oder der Datei, nach einem Monat oder bei neuen Zielen neu aus der Datei der SEC.
    // Ohne Kennung (Kontaktangabe) oder bei Sperre bleibt der alte Stand.
    suspend fun laden(ziele: List<Ziel>, kennung: String?, datei: SichereDatei?, jetzt: Long = System.currentTimeMillis()): Stand? = sperre.withLock {
        val schluessel = ziele.map { it.cik.trimStart('0') }.sorted()
        if (speicher == null && datei != null) {
            speicher = runCatching { json.decodeFromString(Stand.serializer(), datei.lesen().decodeToString()) }.getOrNull()
        }
        val alt = speicher
        val aktuell = alt != null && jetzt - alt.abgerufen < MONAT_MS && alt.ziele.containsAll(schluessel)
        if (aktuell || kennung == null || jetzt - versuch < PAUSE_NACH_FEHLER_MS || AbrufAblage.gesperrt("q:sec")) return@withLock alt
        versuch = jetzt
        val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
        val seite = runCatching { api.anfrage(SEITE, kopf).takeIf { it.ok }?.text }.getOrNull() ?: return@withLock alt
        val adresse = dateiAdresse(seite) ?: return@withLock alt
        val gefunden = runCatching { api.strom(adresse, kopf) { lesenZip(it, ziele) } }.getOrNull() ?: return@withLock alt
        val neu = Stand(adresse.substringAfterLast('/'), jetzt, (schluessel + alt?.ziele.orEmpty()).distinct().sorted(), (alt?.eintraege.orEmpty() + gefunden))
        speicher = neu
        if (datei != null) runCatching { datei.schreiben(json.encodeToString(Stand.serializer(), neu).encodeToByteArray()) }
        neu
    }
}
