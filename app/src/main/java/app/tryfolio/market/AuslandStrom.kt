package app.tryfolio.market

import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Ereignisstrom ausländischer Emittenten [0.88]: Firmen, die bei der SEC mit 6-K (laufende Meldungen) und 20-F oder 40-F (Jahresbericht)
// statt mit 8-K und 10-K melden. Ein 6-K hat keine Items, die Liste data.sec.gov/submissions nennt nur "6-K" (Apple-Gegenstueck TSMC:
// 605 Meldungen in der Liste). Deshalb fragt die App die Volltextsuche der SEC (efts.sec.gov) mit den Wendungen der Warnzeichen
// (Zweifel an der Fortfuehrung, Notierungsrisiko, Aktienzusammenlegung, Kapitalmassnahme, Korrektur), je Wert eine Anfrage. Nur die
// Treffer werden gelesen (hoechstens fuenf Dokumente je Aufruf) und nach den Wendungen eingeordnet; was gelesen ist, bleibt in einer
// Datei. Gewoehnliche Meldungen (Ergebnisse, Dividenden) erscheinen nicht.
object AuslandStrom {
    const val TAGE = 180
    const val DOKUMENTE_JE_ABRUF = 5

    // Formulare der Suche
    // Ohne "/A": die Suche kennt Berichtigungen unter dem Hauptformular, mit "6-K/A" in der Liste kommt nichts zurueck (07.12.2026 geprueft)
    const val FORMEN = "6-K,20-F,40-F"

    enum class Art(val warnung: Boolean) { ZWEIFEL(true), NOTIERUNG(true), KORREKTUR(true), ZUSAMMENLEGUNG(false), KAPITAL(false) }

    // Wendungen der Suche (ODER-verknuepft) und der Einordnung je Art. Die Einordnung liest den Klartext des Dokuments.
    private val MUSTER: Map<Art, Regex> = mapOf(
        Art.ZWEIFEL to Regex("(?i)substantial doubt|going concern"),
        Art.NOTIERUNG to Regex("(?i)minimum bid price|delisting|listing rule \\d|continued listing|deficiency notice|notice of non-?compliance"),
        Art.KORREKTUR to Regex("(?i)non-?reliance|restatement|restate (?:its|our|the)|previously issued financial statements"),
        Art.ZUSAMMENLEGUNG to Regex("(?i)reverse (?:share|stock) split|share consolidation|consolidation of (?:its |the |our )?(?:issued )?(?:ordinary |class [ab] )?shares|ADS ratio"),
        Art.KAPITAL to Regex("(?i)registered direct offering|private placement|at-the-market|at the market offering|public offering of"),
    )

    private val SUCHWENDUNGEN = listOf(
        "going concern", "substantial doubt", "minimum bid price", "delisting", "non-reliance", "restatement",
        "reverse share split", "reverse stock split", "share consolidation", "ADS ratio",
        "registered direct offering", "private placement", "at-the-market",
    )

    private fun kodiert(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    fun adresse(cik: String, ab: String, bis: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + kodiert(SUCHWENDUNGEN.joinToString(" OR ") { "\"$it\"" }) +
            "&forms=" + kodiert(FORMEN) + "&ciks=" + cik.trimStart('0').padStart(10, '0') + "&dateRange=custom&startdt=$ab&enddt=$bis"

    // Arten, die der Klartext nennt (Reihenfolge der Art).
    fun arten(klartext: String): Set<Art> = Art.entries.filter { MUSTER.getValue(it).containsMatchIn(klartext) }.toSet()

    // Eine gelesene Einreichung: Formular, Tag, Hauptdatei des Treffers, Arten (Namen); leer = gelesen ohne Wendung.
    @Serializable
    data class Eintrag(val accession: String, val form: String, val tag: String, val datei: String, val arten: List<String> = emptyList())

    fun artenVon(e: Eintrag): List<Art> = e.arten.mapNotNull { n -> Art.entries.firstOrNull { it.name == n } }.sortedBy { it.ordinal }

    // Zeilen fuer die Anzeige: gelesene Einreichungen der letzten 180 Tage mit mindestens einer Art, neueste zuerst.
    fun zeilen(liste: Collection<Eintrag>, heute: LocalDate): List<Eintrag> {
        val ab = heute.minusDays(TAGE.toLong()).toString()
        return liste.filter { it.tag >= ab && it.arten.isNotEmpty() }.sortedByDescending { it.tag + it.accession }
    }

    // Eine schwere Zeile: Zweifel an der Fortfuehrung, Notierungsrisiko oder Korrektur.
    fun schwer(e: Eintrag): Boolean = artenVon(e).any { it.warnung }

    // Welche Treffer zu lesen sind: noch nicht gelesen, aus dem Zeitraum, neueste zuerst.
    fun zuLesen(treffer: List<Volltextwecker.Treffer>, schon: Set<String>, heute: LocalDate, hoechstens: Int): List<Volltextwecker.Treffer> {
        val ab = heute.minusDays(TAGE.toLong()).toString()
        return treffer.filter { it.tag >= ab && it.adsh !in schon }.sortedByDescending { it.schluessel }.take(hoechstens)
    }

    // ------------------------------------------------------------ Abruf

    class Ergebnis(val cik: String, val zeilen: List<Eintrag>)

    @Serializable
    private class Datei(val eintraege: Map<String, Eintrag> = emptyMap(), val leerBis: Map<String, Long> = emptyMap(), val stand: Int = 0)

    private const val LESE_STAND = 1
    private const val STUNDE = 3_600_000L
    private const val TAG_MS = 24 * STUNDE

    // Eine Firma ohne Treffer in diesem Zeitraum wird erst nach so langer Zeit wieder gefragt (Firmen mit 8-K haben nie welche).
    private const val LEER_PAUSE_MS = 3 * TAG_MS

    private val api by lazy { MarketApi() }
    private val json = Json { ignoreUnknownKeys = true }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Ergebnis>>()
    private val gelesen = ConcurrentHashMap<String, Eintrag>()
    private val leerBis = ConcurrentHashMap<String, Long>()
    private var dateiGelesen = false

    fun gemerkt(symbol: String): Ergebnis? = speicher[symbol]?.second

    private fun lesenVonDatei(datei: SichereDatei?) {
        if (dateiGelesen || datei == null) return
        dateiGelesen = true
        val d = runCatching { json.decodeFromString(Datei.serializer(), datei.lesen().decodeToString()) }.getOrNull() ?: return
        if (d.stand != LESE_STAND) return
        d.eintraege.forEach { (k, v) -> gelesen.putIfAbsent(k, v) }
        d.leerBis.forEach { (k, v) -> leerBis.putIfAbsent(k, v) }
    }

    private fun schreibenInDatei(datei: SichereDatei?, heute: LocalDate) {
        if (datei == null) return
        // Alte Eintraege fallen weg
        val ab = heute.minusDays(TAGE.toLong() + 30).toString()
        val d = Datei(gelesen.filterValues { it.tag >= ab }, leerBis.toMap(), LESE_STAND)
        runCatching { datei.schreiben(json.encodeToString(Datei.serializer(), d).encodeToByteArray()) }
    }

    // Ergebnis fuer eine Firma (CIK); null, wenn die Suche nicht moeglich war (gesperrt oder ohne Antwort). Hoechstens ein Lauf zugleich,
    // Antwort zwoelf Stunden im Speicher, eine Firma ohne Treffer drei Tage lang nicht erneut.
    suspend fun laden(symbol: String, cik: String, kennung: String, heute: LocalDate, datei: SichereDatei? = null): Ergebnis? {
        frisch(symbol)?.let { return it }
        return sperre.withLock {
            frisch(symbol)?.let { return@withLock it }
            lesenVonDatei(datei)
            val jetzt = System.currentTimeMillis()
            val k = cik.trimStart('0')
            if ((leerBis[k] ?: 0L) > jetzt) return@withLock Ergebnis(k, emptyList()).also { speicher[symbol] = jetzt to it }
            val kopf = mapOf("User-Agent" to kennung, "Accept" to "*/*")
            var gesperrt = false
            suspend fun holen(url: String, max: Int): String? {
                if (AbrufAblage.gesperrt("q:sec")) { gesperrt = true; return null }
                delay(150)
                val a = runCatching { api.anfrage(url, kopf, max = max) }.getOrNull() ?: return null
                if (a.code == 403 || a.code == 429) gesperrt = true
                return if (a.ok) a.text else null
            }
            val antwort = holen(adresse(k, heute.minusDays(TAGE.toLong()).toString(), heute.toString()), 600_000) ?: return@withLock null
            val treffer = Volltextwecker.treffer(antwort)
            if (treffer.isEmpty()) {
                leerBis[k] = jetzt + LEER_PAUSE_MS
                schreibenInDatei(datei, heute)
                return@withLock Ergebnis(k, emptyList()).also { speicher[symbol] = jetzt to it }
            }
            var geaendert = false
            for (t in zuLesen(treffer, gelesen.keys, heute, DOKUMENTE_JE_ABRUF)) {
                if (gesperrt) break
                val html = holen(SecInsider.archivAdresse(k, t.adsh, t.datei), 600_000) ?: continue
                gelesen[t.adsh] = Eintrag(t.adsh, t.form, t.tag, t.datei, arten(AchtK.klartext(html)).map { it.name })
                geaendert = true
            }
            if (geaendert) schreibenInDatei(datei, heute)
            val eigene = treffer.map { it.adsh }.toSet()
            val erg = Ergebnis(k, zeilen(gelesen.values.filter { it.accession in eigene }, heute))
            if (erg.zeilen.isNotEmpty()) leerBis.remove(k)
            speicher[symbol] = jetzt to erg
            erg
        }
    }

    private fun frisch(symbol: String): Ergebnis? =
        speicher[symbol]?.takeIf { System.currentTimeMillis() - it.first < 12 * STUNDE }?.second
}
