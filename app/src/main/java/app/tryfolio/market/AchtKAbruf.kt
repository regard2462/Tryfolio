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

// Abruf der 8-K-Meldungen eines Emittenten bei der SEC [0.77]: eine Anfrage fuer die Liste, dazu je Aufruf hoechstens
// fuenf Dokumente mit Item 5.02, fuenf mit Item 2.01 oder 1.01 und fuenf weitere fuer die Angaben zu den Warnzeichen
// (150 ms Abstand, nacheinander, SEC-Kennung wie bei den uebrigen SEC-Abrufen). Was aus einer Meldung gelesen ist
// (Rolle, Vereinbarung, Angaben), aendert sich nie und bleibt dauerhaft in einer Datei; ein spaeterer Aufruf liest die
// naechsten. Antwortet die SEC mit 403 oder 429, bricht das Lesen ab. Das Ergebnis je Wert bleibt zwoelf Stunden im
// Speicher.
object AchtKAbruf {
    class Ergebnis(
        val cik: String, val warnzeichen: List<AchtK.Warnzeichen>, val vorgaenge: List<AchtK.Vorgang>, val zusatz: AchtK.Zusatz = AchtK.Zusatz(), val ereignisse: List<AchtK.FormEreignis> = emptyList(),
        // [0912] Einreichungen, deren Text auf ATM-Programme, variable Wandlung und mehr genehmigte Aktien gelesen wird (VerwaesserungAbruf)
        val kandidaten: List<AchtK.Meldung> = emptyList(),
    ) {
        // Warnzeichen ohne Boersenwechsel und Entwarnung (AchtK.zaehlt)
        val anzahl: Int get() = AchtK.anzahl(warnzeichen)
        val leer: Boolean get() = anzahl == 0 && vorgaenge.isEmpty() && ereignisse.isEmpty()
    }

    @Serializable
    private class Gelesen(
        val rollen: Map<String, Rolle> = emptyMap(),
        val deals: Map<String, DealDoc> = emptyMap(),
        val details: Map<String, Detail> = emptyMap(),
        val stand: Int = 0,
    )

    // Stand der Leseregeln: Mit jeder Aenderung am Lesen der Meldungen hochzaehlen, dann wird neu gelesen.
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

    // Zahl der schweren Warnzeichen (Korrektur, Delisting-Hinweis, Insolvenz; ohne Boersenwechsel und Entwarnung) je
    // Wert, sobald dessen Ergebnis geladen ist.
    val schwere: StateFlow<Map<String, Int>> = _schwere.asStateFlow()

    fun gemerkt(symbol: String): Ergebnis? = speicher[symbol]?.second

    private fun lesenVonDatei(datei: SichereDatei?) {
        if (dateiGelesen || datei == null) return
        dateiGelesen = true
        val g = runCatching { json.decodeFromString(Gelesen.serializer(), datei.lesen().decodeToString()) }.getOrNull() ?: return
        if (g.stand != LESE_STAND) return
        g.rollen.forEach { (k, v) -> rollen.putIfAbsent(k, v) }
        g.deals.forEach { (k, v) -> deals.putIfAbsent(k, v) }
        g.details.forEach { (k, v) -> details.putIfAbsent(k, v) }
    }

    private fun schreibenInDatei(datei: SichereDatei?) {
        if (datei == null) return
        val g = Gelesen(rollen.toMap(), deals.toMap(), details.toMap(), LESE_STAND)
        runCatching { datei.schreiben(json.encodeToString(Gelesen.serializer(), g).encodeToByteArray()) }
    }

    // Ergebnis fuer das Symbol; null, wenn die Liste nicht abrufbar war (nichts gemerkt). cikHinweis: CIK aus den
    // Insiderdaten, sonst aus der Kuerzelliste der SEC. datei: dauerhafter Speicher der gelesenen Meldungen.
    suspend fun laden(symbol: String, kennung: String, cikHinweis: String?, heute: LocalDate, datei: SichereDatei? = null): Ergebnis? {
        frisch(symbol)?.let { return it }
        return sperre.withLock {
            frisch(symbol)?.let { return@withLock it }
            lesenVonDatei(datei)
            val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
            var gesperrt = false
            suspend fun holen(url: String): Pair<Int, String?> {
                // Die SEC hat abgelehnt (403/429, auch in einem frueheren Lauf): kein Abruf bis zum Ende der Sperre
                if (AbrufAblage.gesperrt("q:sec")) { gesperrt = true; return 0 to null }
                delay(150)
                val a = runCatching { api.anfrage(url, kopf, max = 3_000_000) }.getOrNull() ?: return 0 to null
                if (a.code == 403 || a.code == 429) gesperrt = true
                return a.code to (if (a.ok) a.text else null)
            }
            val cik = cikHinweis?.trimStart('0')?.takeIf { it.isNotBlank() }
                ?: (kuerzelText ?: holen(SecFormen.KUERZEL).second?.also { kuerzelText = it })?.let { SecFormen.cikAusKuerzeln(it, symbol) }
                ?: return@withLock null
            val text = holen(AchtK.submissionsAdresse(cik)).second ?: return@withLock null
            val liste = AchtK.meldungen(text)
            val emittent = AchtK.name(text).orEmpty()
            var geaendert = false

            // Dokumente mit Item 5.02: Rolle des Abgangs und Angaben dazu
            val lokal = HashMap<String, Rolle>()
            for (m in AchtK.fuehrungsKandidaten(liste, heute, rollen.keys, DOKUMENTE_JE_ART)) {
                if (gesperrt) break
                val html = holen(SecInsider.archivAdresse(cik, m.accession, m.datei)).second
                if (html == null) { lokal[m.accession] = Rolle.UNBEKANNT; continue }
                val r = AchtK.rolleLesen(html, emittent)
                rollen[m.accession] = r
                if (r != Rolle.KEINE && r != Rolle.UNBEKANNT) details[AchtK.detailKey(m.accession, AchtK.Art.FUEHRUNG)] = AchtKDetail.fuehrung(html, emittent)
                geaendert = true
            }
            // Dokumente mit Item 2.01 oder 1.01: Vollzug und Vereinbarung
            for (m in AchtK.dealKandidaten(liste, heute, deals.keys, DOKUMENTE_JE_ART)) {
                if (gesperrt) break
                val html = holen(SecInsider.archivAdresse(cik, m.accession, m.datei)).second ?: continue
                deals[m.accession] = AchtK.dealLesen(html, if ("2.01" in m.items) "2.01" else "1.01", emittent)
                geaendert = true
            }
            // Angaben zu den uebrigen Warnzeichen aus dem Text der Meldung, neueste zuerst, je Meldung einmal
            val alle = rollen + lokal
            // [0.88] Nur Arten mit lesbarem Dokument (die Formulare der Liste brauchen keinen Abruf)
            val offen = AchtK.warnzeichen(liste, heute, alle, details).filter { it.detail == null && it.art != AchtK.Art.FUEHRUNG && it.art in AchtK.LESBAR }
                .distinctBy { it.accession }.take(DOKUMENTE_JE_ART)
            for (w in offen) {
                if (gesperrt) break
                val html = holen(SecInsider.archivAdresse(cik, w.accession, w.datei)).second ?: continue
                // Alle Arten der Meldung auf einmal: ein Dokument, ein Abruf
                liste.firstOrNull { it.accession == w.accession }?.let { m ->
                    AchtK.arten(m).filter { it != AchtK.Art.FUEHRUNG && it in AchtK.LESBAR }.forEach { art ->
                        AchtKDetail.lesen(art, html, emittent)?.let { details[AchtK.detailKey(w.accession, art)] = it }
                    }
                }
                geaendert = true
            }
            // [0912] Deckblatt der juengsten Jahresberichte: Haken "Fehlerkorrektur" und "Rueckforderungsanalyse" (XBRL dei), nur bis hinter die Haken
            for (m in AchtK.berichtKandidaten(liste, heute, details.keys, BERICHTE_JE_AUFRUF)) {
                if (gesperrt) break
                val deckblatt = try {
                    FirmaSec.strom(SecInsider.archivAdresse(cik, m.accession, m.datei), kennung) { deckblattLesen(it) }
                } catch (_: FirmaSec.Gesperrt) { gesperrt = true; null } ?: continue
                val kopf = String(deckblatt.bytes, Charsets.UTF_8)
                val bits = app.tryfolio.engine.BerichtKorrektur.lesen(kopf)
                // Abgeschnitten, bevor die Haken kamen: nichts merken, sonst gilt der Bericht fuer immer als ohne Haken
                if (bits == 0 && deckblatt.abgeschnitten) continue
                details[AchtK.detailKey(m.accession, AchtK.Art.BERICHT_KORREKTUR)] =
                    if (bits == 0) Detail(form = m.form.uppercase(), routine = true)
                    else Detail(form = m.form.uppercase(), ernst = bits and app.tryfolio.engine.BerichtKorrektur.RUECKFORDERUNG != 0)
                geaendert = true
            }
            if (geaendert) schreibenInDatei(datei)
            val erg = Ergebnis(cik, AchtK.warnzeichen(liste, heute, alle, details), AchtK.vorgaenge(liste, deals, heute), AchtK.zusatz(liste, heute), AchtK.formEreignisse(liste, heute), VerwaesserungAbruf.kandidaten(liste, heute))
            speicher[symbol] = System.currentTimeMillis() to erg
            _schwere.value = _schwere.value + (symbol to AchtK.schwereAnzahl(erg.warnzeichen))
            erg
        }
    }

    // [0912, 0.89] Liest den Bericht nur bis kurz hinter die Haken der Fehlerkorrektur (Deckblatt, je nach Firma bei 25 KB bis ueber 2,5 MB, weil
    // der Kopfteil ix:header alle Kontexte traegt), hoechstens bis BerichtKorrektur.LESE_BYTES. Im Speicher bleibt nur ein Fenster: die letzten
    // 4 KB vor dem Treffer (dort beginnt das Element) und 8 KB danach, nie der ganze Bericht. Ohne Treffer bis zum Ende bleibt das Fenster leer
    // (nicht getaggt); ohne Treffer bis zur Grenze ist abgeschnitten gesetzt, dann wird nichts gemerkt.
    class Deckblatt(val bytes: ByteArray, val abgeschnitten: Boolean)

    internal fun deckblattLesen(s: java.io.InputStream): Deckblatt {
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
                // Mit dem Ende des vorigen Stuecks zusammen suchen: Der Name kann an der Grenze zweier Stuecke stehen
                val fenster = rest + buf.copyOf(n)
                val text = String(fenster, Charsets.ISO_8859_1)
                if (app.tryfolio.engine.BerichtKorrektur.getaggt(text)) {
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

    private fun frisch(symbol: String): Ergebnis? =
        speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * STUNDE }?.second
}
