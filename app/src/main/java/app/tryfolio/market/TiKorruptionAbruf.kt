package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.engine.Ranglisten
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.LocalDate
import app.tryfolio.engine.findAllSparsam

// Corruption Perceptions Index (Transparency International, CC BY-ND 4.0), zur Laufzeit von der Seite der Quelle geladen und
// im Ordner der App gespeichert. Die Seite des Index verlinkt die Excel-Datei der Ausgabe (CPI<Jahr>_Results.xlsx). Punkte und
// Rang werden Zeile fuer Zeile unveraendert uebernommen, nur das Dateiformat wechselt (JSON statt Excel) in den Aufbau, den
// Ranglisten.lesen liest. Nichts wird umgerechnet, gerundet oder neu gezaehlt.
object TiKorruptionAbruf {

    const val SEITE = "https://www.transparency.org/en/cpi/"
    private const val DATEI_URL = "https://images.transparencycdn.org/images/CPI%d_Results.xlsx"
    private const val MAX_SEITE = 5_000_000
    private const val MAX_XLSX = 10_000_000
    private const val MAX_BLATT = 40_000_000

    // Erste Ausgabe, die die App kennt; weniger Laender gelten als fehlerhafte Datei
    const val ERSTE_AUSGABE = 2025
    const val MIN_LAENDER = 100

    // Neue Ausgaben erscheinen einmal im Jahr (Februar); neuer Abruf nach so vielen Tagen, nach einem Fehlschlag nach so vielen Stunden
    const val FRISCH_TAGE = 30
    const val RETRY_STUNDEN = 12

    private val VERWEIS = Regex("""https?://[^\s"'<>]*CPI(\d{4})_Results\.xlsx""", RegexOption.IGNORE_CASE)

    // Adresse der Excel-Datei auf der Seite der Ausgabe; null ohne Verweis
    fun adresse(html: String, jahr: Int): String? =
        VERWEIS.findAllSparsam(html).firstOrNull { it.groupValues[1].toIntOrNull() == jahr }?.value

    private fun a3(s: String?) = s?.takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } }

    // Text der Datei im Aufbau von ranglisten-ti.json aus den Bytes der Excel-Datei; null, wenn sie nicht lesbar ist oder nicht passt
    fun ausXlsx(xlsx: ByteArray, jahr: Int, stand: String, minLaender: Int = MIN_LAENDER): String? = runCatching {
        val e = ZipLeser.lesen(xlsx, MAX_BLATT) { n -> n == "xl/workbook.xml" || n == "xl/_rels/workbook.xml.rels" || n == "xl/sharedStrings.xml" || n.startsWith("xl/worksheets/") }
            ?: return null
        fun text(n: String) = e[n]?.toString(Charsets.UTF_8)
        val pfade = GdpNowAtlanta.blattPfade(text("xl/workbook.xml") ?: "", text("xl/_rels/workbook.xml.rels") ?: "")
        val pfad = pfade["CPI$jahr"] ?: return null
        val texte = GdpNowAtlanta.texte(text("xl/sharedStrings.xml") ?: return null)
        val zeilen = GdpNowAtlanta.zeilen(text(pfad) ?: return null, texte)
        // Kopfzeile: Spalte B ISO3, Spalte D Punkte, Spalte E Rang
        val kopf = zeilen.indexOfFirst { it[1].equals("ISO3", true) }.takeIf { it >= 0 } ?: return null
        val aus = LinkedHashMap<String, Triple<Int, Int, Int>>()
        for (z in zeilen.drop(kopf + 1)) {
            val land = a3(z[1]) ?: continue
            val punkte = z[3]?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 && it == Math.rint(it) }?.toInt() ?: continue
            val rang = z[4]?.toDoubleOrNull()?.takeIf { it >= 1.0 && it == Math.rint(it) }?.toInt() ?: continue
            aus[land] = Triple(jahr, punkte, rang)
        }
        if (aus.size < minLaender) return null
        val quelle = "Transparency International, Corruption Perceptions Index $jahr (${SEITE}$jahr), CC BY-ND 4.0 " +
            "(https://creativecommons.org/licenses/by-nd/4.0/); Punkte und Rang unveraendert wie veroeffentlicht"
        val einheit = "i: je Index und Land [Jahr der Ausgabe, Punkte 0 bis 100 (hoeher ist sauberer), Rang wie von TI veroeffentlicht]"
        val land = aus.entries.joinToString(",") { (k, v) -> "\"$k\":[${v.first},${v.second},${v.third}]" }
        "{\"stand\":" + JsonPrimitive(stand) + ",\"schema\":1,\"quelle\":" + JsonPrimitive(quelle) +
            ",\"einheit\":" + JsonPrimitive(einheit) + ",\"i\":{\"korr\":{" + land + "}}}"
    }.getOrNull()?.takeIf { Ranglisten.lesen(it) != null }

    // Seite und Excel-Datei nacheinander (zwei Sekunden Pause, Browserkennung, kein Konto), die neueste Ausgabe zuerst. Eine
    // Seite ohne Antwort (nicht vorhanden, Ablehnung, zu viele Anfragen, Pruefseite) bricht die Suche nach dieser Ausgabe ab,
    // es wird nichts umgangen; null, wenn nichts passt.
    suspend fun holen(api: MarketApi, heute: LocalDate): String? {
        val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA)
        for (jahr in heute.year downTo ERSTE_AUSGABE) {
            val html = api.datei(SEITE + jahr, MAX_SEITE, kopf)?.decodeToString()
            if (html == null) {
                delay(2_000)
                continue
            }
            val url = adresse(html, jahr) ?: String.format(DATEI_URL, jahr)
            delay(2_000)
            val xlsx = api.datei(url, MAX_XLSX, kopf) ?: continue
            val text = withContext(Dispatchers.Default) { ausXlsx(xlsx, jahr, heute.toString()) }
            if (text != null) return text
        }
        return null
    }

    // Der Lader der laufenden App
    @Volatile var lader: Lader? = null

    // Im Ordner der App gespeicherter Stand; neu geholt, wenn er fehlt oder aelter als FRISCH_TAGE ist
    class Lader(private val ordner: File, private val api: () -> MarketApi) {
        private val sperre = Mutex()
        private val datei get() = SichereDatei(File(ordner, "ti.json"))
        @Volatile private var gemerkt: String? = null
        @Volatile private var naechsterVersuch = 0L

        private fun stand(text: String): String? =
            runCatching { Regex("\"stand\":\"([0-9-]+)\"").find(text)?.groupValues?.get(1) }.getOrNull()

        private fun gespeichert(): String? =
            gemerkt ?: runCatching { datei.lesen().toString(Charsets.UTF_8) }.getOrNull()
                ?.takeIf { Ranglisten.lesen(it) != null }?.also { gemerkt = it }

        // netz = false: nur der gespeicherte Stand. Ohne Daten bleibt das Ergebnis null (die Anzeige laesst die Zeile weg).
        suspend fun laden(netz: Boolean = true): String? {
            if (!netz) return withContext(Dispatchers.IO) { gespeichert() }
            return geholt()
        }

        private suspend fun geholt(): String? = sperre.withLock {
            val alt = withContext(Dispatchers.IO) { gespeichert() }
            val jetzt = System.currentTimeMillis()
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            val tag = alt?.let { stand(it) }?.let { Alter.tag(it) }
            val frisch = tag != null && heute.toEpochDay() - tag < FRISCH_TAGE
            if (frisch || jetzt < naechsterVersuch) return@withLock alt
            val text = ohneAbbruch { holen(api(), heute) }.getOrNull()
            if (text == null) {
                naechsterVersuch = jetzt + RETRY_STUNDEN * 3_600_000L
                return@withLock alt
            }
            gemerkt = text
            withContext(Dispatchers.IO) {
                runCatching {
                    ordner.mkdirs()
                    datei.schreiben(text.toByteArray(Charsets.UTF_8))
                }
            }
            text
        }
    }
}
