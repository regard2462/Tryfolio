package app.tryfolio.market

import app.tryfolio.market.AchtK.DealDoc
import app.tryfolio.market.AchtK.Detail
import app.tryfolio.market.AchtK.Rolle
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Fetch of an issuer's 8-K filings from the SEC [0.77]: one request for the list, plus per call at most
// five documents with item 5.02, five with item 2.01 or 1.01 and five more for the details on the warning signs
// (150 ms apart, one after another, SEC identifier as with the other SEC fetches). What has been read from a filing
// (role, agreement, details) never changes and stays permanently in a file; a later call reads the
// next ones. If the SEC answers with 403 or 429, reading stops. The result per security stays in
// memory for twelve hours.
object AchtKAbruf {
    class Ergebnis(
        val cik: String, val warnzeichen: List<AchtK.Warnzeichen>, val vorgaenge: List<AchtK.Vorgang>, val zusatz: AchtK.Zusatz = AchtK.Zusatz(), val ereignisse: List<AchtK.FormEreignis> = emptyList(),
        // [0912] Filings whose text is read for ATM programs, variable conversion and more authorized shares (VerwaesserungAbruf)
        val kandidaten: List<AchtK.Meldung> = emptyList(),
    ) {
        // Warning signs without change of exchange and all-clear (AchtK.zaehlt)
        val anzahl: Int get() = AchtK.countOf(warnzeichen)
        val leer: Boolean get() = anzahl == 0 && vorgaenge.isEmpty() && ereignisse.isEmpty()
    }

    @Serializable
    private class Gelesen(
        val rollen: Map<String, Rolle> = emptyMap(),
        val deals: Map<String, DealDoc> = emptyMap(),
        val details: Map<String, Detail> = emptyMap(),
        val stand: Int = 0,
    )

    // Version of the reading rules: increment with every change to how filings are read, then they are read again.
    private const val LESE_STAND = 4

    private const val STUNDE = 3_600_000L
    private const val DOKUMENTE_JE_ART = 5
    private const val BERICHTE_JE_AUFRUF = 3

    private val api by lazy { MarketApi() }
    private val json = Json { ignoreUnknownKeys = true }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Ergebnis>>()
    private val rollen = ConcurrentHashMap<String, Rolle>()
    private val deals = ConcurrentHashMap<String, DealDoc>()
    private val details = ConcurrentHashMap<String, Detail>()
    private var kuerzelText: String? = null
    private var dateiGelesen = false

    private val _schwere = MutableStateFlow<Map<String, Int>>(emptyMap())

    // Number of severe warning signs (restatement, delisting notice, bankruptcy; without change of exchange and all-clear) per
    // security, as soon as its result has been loaded.
    val schwere: StateFlow<Map<String, Int>> = _schwere.asStateFlow()

    fun remembered(symbol: String): Ergebnis? = speicher[symbol]?.second

    private fun readFromStore(datei: SichereDatei?) {
        if (dateiGelesen || datei == null) return
        dateiGelesen = true
        val g = runCatching { json.decodeFromString(Gelesen.serializer(), datei.readFrom().decodeToString()) }.getOrNull() ?: return
        if (g.stand != LESE_STAND) return
        g.rollen.forEach { (k, v) -> rollen.putIfAbsent(k, v) }
        g.deals.forEach { (k, v) -> deals.putIfAbsent(k, v) }
        g.details.forEach { (k, v) -> details.putIfAbsent(k, v) }
    }

    private fun writeToStore(datei: SichereDatei?) {
        if (datei == null) return
        val g = Gelesen(rollen.toMap(), deals.toMap(), details.toMap(), LESE_STAND)
        runCatching { datei.writeOut(json.encodeToString(Gelesen.serializer(), g).encodeToByteArray()) }
    }

    // Result for the symbol; null if the list could not be fetched (nothing remembered). cikHinweis: CIK from the
    // insider data, otherwise from the SEC's ticker list. datei: permanent storage of the filings read.
    suspend fun loadFrom(symbol: String, kennung: String, cikHinweis: String?, heute: LocalDate, datei: SichereDatei? = null): Ergebnis? {
        freshOne(symbol)?.let { return it }
        return sperre.withLock {
            freshOne(symbol)?.let { return@withLock it }
            readFromStore(datei)
            val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
            var gesperrt = false
            suspend fun fetchOrGet(url: String): Pair<Int, String?> {
                // The SEC has refused (403/429, also in an earlier run): no fetch until the block ends
                if (AbrufAblage.isBlocked("q:sec")) { gesperrt = true; return 0 to null }
                delay(150)
                val a = runCatching { api.buildRequest(url, kopf, max = 3_000_000) }.getOrNull() ?: return 0 to null
                if (a.code == 403 || a.code == 429) gesperrt = true
                return a.code to (if (a.ok) a.text else null)
            }
            val cik = cikHinweis?.trimStart('0')?.takeIf { it.isNotBlank() }
                ?: (kuerzelText ?: fetchOrGet(SecFormen.KUERZEL).second?.also { kuerzelText = it })?.let { SecFormen.cikFromTickers(it, symbol) }
                ?: return@withLock null
            val text = fetchOrGet(AchtK.submissionsUrl(cik)).second ?: return@withLock null
            val liste = AchtK.messagesOf(text)
            val emittent = AchtK.name(text).orEmpty()
            var geaendert = false

            // Documents with item 5.02: role of the departure and details on it
            val lokal = HashMap<String, Rolle>()
            for (m in AchtK.managementCandidates(liste, heute, rollen.keys, DOKUMENTE_JE_ART)) {
                if (gesperrt) break
                val html = fetchOrGet(SecInsider.filingArchiveUrl(cik, m.accession, m.datei)).second
                if (html == null) { lokal[m.accession] = Rolle.UNBEKANNT; continue }
                val r = AchtK.parseRole(html, emittent)
                rollen[m.accession] = r
                if (r != Rolle.KEINE && r != Rolle.UNBEKANNT) details[AchtK.detailKey(m.accession, AchtK.Art.FUEHRUNG)] = AchtKDetail.parseManagementChange(html, emittent)
                geaendert = true
            }
            // Documents with item 2.01 or 1.01: completion and agreement
            for (m in AchtK.dealCandidates(liste, heute, deals.keys, DOKUMENTE_JE_ART)) {
                if (gesperrt) break
                val html = fetchOrGet(SecInsider.filingArchiveUrl(cik, m.accession, m.datei)).second ?: continue
                deals[m.accession] = AchtK.parseDeal(html, if ("2.01" in m.items) "2.01" else "1.01", emittent)
                geaendert = true
            }
            // Details on the other warning signs from the text of the filing, newest first, each filing once
            val alle = rollen + lokal
            // [0.88] Only types with a readable document (the forms of the list need no fetch)
            val offen = AchtK.warningFlagsCard(liste, heute, alle, details).filter { it.detail == null && it.art != AchtK.Art.FUEHRUNG && it.art in AchtK.LESBAR }
                .distinctBy { it.accession }.take(DOKUMENTE_JE_ART)
            for (w in offen) {
                if (gesperrt) break
                val html = fetchOrGet(SecInsider.filingArchiveUrl(cik, w.accession, w.datei)).second ?: continue
                // All types of the filing at once: one document, one fetch
                liste.firstOrNull { it.accession == w.accession }?.let { m ->
                    AchtK.kindsOf(m).filter { it != AchtK.Art.FUEHRUNG && it in AchtK.LESBAR }.forEach { art ->
                        AchtKDetail.readFrom(art, html, emittent)?.let { details[AchtK.detailKey(w.accession, art)] = it }
                    }
                }
                geaendert = true
            }
            // [0912] Cover page of the latest annual reports: boxes "error correction" and "recovery analysis" (XBRL dei), only up to just past the boxes
            for (m in AchtK.reportCandidates(liste, heute, details.keys, BERICHTE_JE_AUFRUF)) {
                if (gesperrt) break
                val deckblatt = try {
                    FirmaSec.streamOf(SecInsider.filingArchiveUrl(cik, m.accession, m.datei), kennung) { parseCoverPage(it) }
                } catch (_: FirmaSec.Gesperrt) { gesperrt = true; null } ?: continue
                val kopf = String(deckblatt.bytes, Charsets.UTF_8)
                val bits = app.tryfolio.engine.BerichtKorrektur.readFrom(kopf)
                // Cut off before the boxes appeared: remember nothing, otherwise the report would count as without boxes forever
                if (bits == 0 && deckblatt.abgeschnitten) continue
                details[AchtK.detailKey(m.accession, AchtK.Art.BERICHT_KORREKTUR)] =
                    if (bits == 0) Detail(form = m.form.uppercase(), routine = true)
                    else Detail(form = m.form.uppercase(), ernst = bits and app.tryfolio.engine.BerichtKorrektur.RUECKFORDERUNG != 0)
                geaendert = true
            }
            if (geaendert) writeToStore(datei)
            val erg = Ergebnis(cik, AchtK.warningFlagsCard(liste, heute, alle, details), AchtK.dealProceedings(liste, deals, heute), AchtK.extrasOf(liste, heute), AchtK.formEvents(liste, heute), VerwaesserungAbruf.candidatesFor(liste, heute))
            speicher[symbol] = System.currentTimeMillis() to erg
            _schwere.value = _schwere.value + (symbol to AchtK.severeCount(erg.warnzeichen))
            erg
        }
    }

    // [0912, 0.89] Reads the report only up to shortly after the error correction boxes (cover page, depending on the company at 25 KB up to over 2.5 MB, because
    // the header part ix:header carries all contexts), at most up to BerichtKorrektur.LESE_BYTES. Only a window stays in memory: the last
    // 4 KB before the match (the element starts there) and 8 KB after it, never the whole report. Without a match up to the end the window stays empty
    // (not tagged); without a match up to the limit, abgeschnitten is set, then nothing is remembered.
    class Deckblatt(val bytes: ByteArray, val abgeschnitten: Boolean)

    internal fun parseCoverPage(s: java.io.InputStream): Deckblatt {
        val max = app.tryfolio.engine.BerichtKorrektur.LESE_BYTES
        val zurueck = 4_096
        val danach = 8_000
        val buf = ByteArray(16_384)
        var rest = ByteArray(0)
        var gelesen = 0L
        val out = java.io.ByteArrayOutputStream(16_384)
        var gefunden = false
        var nachTreffer = 0
        while (gelesen < max) {
            val n = s.read(buf, 0, buf.size)
            if (n < 0) break
            gelesen += n
            if (!gefunden) {
                // Search together with the end of the previous chunk: the name may lie on the boundary between two chunks
                val fenster = rest + buf.copyOf(n)
                val text = String(fenster, Charsets.ISO_8859_1)
                if (app.tryfolio.engine.BerichtKorrektur.isTagged(text)) {
                    gefunden = true
                    val ab = maxOf(0, text.indexOf("DocumentFinStmtErrorCorrectionFlag") - zurueck)
                    out.write(fenster, ab, fenster.size - ab)
                    nachTreffer = fenster.size - text.indexOf("DocumentFinStmtErrorCorrectionFlag")
                } else rest = fenster.copyOfRange(maxOf(0, fenster.size - zurueck - 64), fenster.size)
            } else {
                out.write(buf, 0, n)
                nachTreffer += n
            }
            if (gefunden && nachTreffer >= danach) break
        }
        return Deckblatt(out.toByteArray(), abgeschnitten = !gefunden && gelesen >= max)
    }

    private fun freshOne(symbol: String): Ergebnis? =
        speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * STUNDE }?.second
}
