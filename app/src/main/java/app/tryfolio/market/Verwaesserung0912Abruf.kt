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

// [0912, IDEEN-088 Punkt 1] Abruf der Texte, aus denen VerwaesserungText ATM-Programme, variable Wandlungspreise und Antraege auf mehr
// genehmigte Aktien liest: der juengste Bericht (10-Q oder 10-K), die juengsten Prospektergaenzungen (424B5), 8-K mit Item 1.01 und die
// juengste Einladung zur Hauptversammlung (DEF 14A). Hoechstens sechs Dokumente je Aufruf, nacheinander, SEC-Kennung wie bei den uebrigen
// SEC-Abrufen (FirmaSec: 200 ms Abstand, nichts waehrend einer Sperre nach 403 oder 429). Was aus einem Dokument gelesen ist, aendert sich
// nie und bleibt dauerhaft in einer kleinen Datei (je Einreichungsnummer ein Eintrag). Die genehmigten Aktien kommen aus den companyfacts,
// die KapitalAbruf ohnehin holt (ausFacts).
object VerwaesserungAbruf {
    // atmBeendet: Eingang der Meldung, die das ATM-Programm als beendet nennt, wenn sie die juengste Aussage zum ATM ist (atm ist dann null)
    class Ergebnis(val atm: VerwaesserungText.Atm?, val wandel: Boolean, val erhoehung: Boolean, val gelesen: Int, val atmBeendet: String? = null)

    @Serializable
    private class Dok(val bits: Int = 0, val betrag: Double = 0.0)

    @Serializable
    private class Datei(val dok: Map<String, Dok> = emptyMap(), val stand: Int = 0)

    // Mit jeder Aenderung an den Leseregeln hochzaehlen, dann wird neu gelesen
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

    // Die Einreichungen, die gelesen werden (neueste zuerst je Art): Bericht, zwei Prospektergaenzungen, Einladung, zwei 8-K mit Item 1.02 (Beendigung eines Vertrags), zwei 8-K mit Item 1.01
    fun kandidaten(liste: List<AchtK.Meldung>, heute: LocalDate): List<AchtK.Meldung> {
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

    fun gemerkt(symbol: String): Ergebnis? = speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < GUELTIG_MS }?.second

    private fun lesenVonDatei(datei: SichereDatei?) {
        if (dateiGelesen || datei == null) return
        dateiGelesen = true
        val d = runCatching { json.decodeFromString(Datei.serializer(), datei.lesen().decodeToString()) }.getOrNull() ?: return
        if (d.stand == LESE_STAND) gelesen.putAll(d.dok)
    }

    private fun schreiben(datei: SichereDatei?) {
        if (datei == null) return
        while (gelesen.size > MAX_GESPEICHERT) gelesen.remove(gelesen.keys.first())
        runCatching { datei.schreiben(json.encodeToString(Datei.serializer(), Datei(gelesen.toMap(), LESE_STAND)).encodeToByteArray()) }
    }

    // Ein Dokument lesen und auswerten; null bei Netzfehler (spaeter erneut), ein leerer Fund bei zu grossem oder unlesbarem Dokument
    private suspend fun lesenDok(form: String, url: String, kennung: String, achtKBeendigung: Boolean = false): Dok? {
        val f = form.uppercase()
        val text: String = if (f in PERIODISCH) {
            try {
                FirmaSec.strom(url, kennung) { Jahresbericht.klartext(it) } ?: return null
            } catch (_: Jahresbericht.ZuGross) {
                return Dok()
            }
        } else {
            val roh = FirmaSec.strom(url, kennung) { Antwortgrenze.lesenBis(it, MAX_HTML) } ?: return null
            AchtK.klartext(String(roh, Charsets.UTF_8))
        }
        return withContext(Dispatchers.Default) {
            val klar = text.replace(Regex("[\\u0001-\\u0003]"), " ")
            if (f in EINLADUNG) {
                Dok(if (VerwaesserungText.erhoehungGenehmigt(klar)) VerwaesserungText.ERHOEHUNG else 0)
            } else {
                val atm = VerwaesserungText.atm(klar)
                val wandel = VerwaesserungText.variableWandlung(klar)
                val beendet = (atm != null || achtKBeendigung) && VerwaesserungText.atmBeendet(klar, streng = !achtKBeendigung)
                Dok(
                    (if (atm != null) VerwaesserungText.ATM else 0) or (if (wandel) VerwaesserungText.WANDEL else 0) or (if (beendet) VerwaesserungText.BEENDET else 0),
                    atm?.betrag ?: 0.0,
                )
            }
        }
    }

    class Auswahl(val eingang: String, val bits: Int, val betrag: Double)

    // Funde aus den gelesenen Dokumenten (Eingang, Bits, Betrag). Die juengste Aussage zum ATM-Programm gilt: nennt das neueste Dokument
    // mit ATM-Bezug das Programm als beendet, ist es kein aktiver Fund; ein neueres Programm nach der Beendigung zaehlt wieder.
    // Bei gleichem Eingang gewinnt die Beendigung (eine Meldung, die beides nennt, hat das Programm nicht ersetzt).
    internal fun auswerten(docs: List<Auswahl>): Ergebnis {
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

    // Funde der Dokumente der Liste, soweit gelesen. null, wenn kein Dokument zu lesen war oder die SEC sperrt und nichts Gemerktes da ist.
    suspend fun laden(symbol: String, kennung: String, cik: String, kandidaten: List<AchtK.Meldung>, datei: SichereDatei? = null): Ergebnis? {
        gemerkt(symbol)?.let { return it }
        if (kandidaten.isEmpty()) return null
        return sperre.withLock {
            gemerkt(symbol)?.let { return@withLock it }
            lesenVonDatei(datei)
            var geaendert = false
            var gelesenJetzt = 0
            var luecke = false
            for (m in kandidaten) {
                if (gelesen[m.accession] != null) continue
                if (gelesenJetzt >= MAX_DOKUMENTE) break
                val d = try {
                    lesenDok(m.form, SecInsider.archivAdresse(cik, m.accession, m.datei), kennung, "1.02" in m.items)
                } catch (_: FirmaSec.Gesperrt) {
                    luecke = true
                    break
                }
                if (d == null) { luecke = true; continue }
                gelesen[m.accession] = d
                geaendert = true
                gelesenJetzt++
            }
            if (geaendert) schreiben(datei)
            val docs = kandidaten.mapNotNull { m -> gelesen[m.accession]?.let { m to it } }
            if (docs.isEmpty()) return@withLock null
            val erg = auswerten(docs.map { (m, d) -> Auswahl(m.eingang, d.bits, d.betrag) })
            // Fehlt ein Dokument (Sperre, Netz), kann gerade die Beendigung eines Programms ungelesen sein: anzeigen, nicht merken
            if (!luecke) speicher[symbol] = System.currentTimeMillis() to erg
            erg
        }
    }

    // ------------------------------------------------------------ Genehmigte Aktien aus den companyfacts

    private fun cikSchluessel(cik: String) = cik.trimStart('0')

    // Von KapitalAbruf aufgerufen, sobald die companyfacts einer Firma geladen sind: kein eigener Abruf
    fun ausFacts(cik: String, text: String, jetzt: Long = System.currentTimeMillis()) {
        val heute = LocalDate.ofEpochDay(Math.floorDiv(jetzt, 86_400_000L)).toString()
        genehmigtSpeicher[cikSchluessel(cik)] = jetzt to VerwaesserungText.genehmigt(text, heute)
    }

    fun genehmigtGemerkt(cik: String, jetzt: Long = System.currentTimeMillis()): VerwaesserungText.Genehmigt? =
        genehmigtSpeicher[cikSchluessel(cik)]?.takeIf { jetzt - it.first < GUELTIG_MS }?.second
}
