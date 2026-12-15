package app.tryfolio.market

import app.tryfolio.engine.Alter
import app.tryfolio.engine.GdpNowAtlanta
import app.tryfolio.engine.HistorieJst
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import app.tryfolio.engine.findAllSparsam

// Laenderrenditen und Krisen seit 1870 aus der Jorda-Schularick-Taylor Macrohistory Database (macrohistory.net), zur
// Laufzeit geladen und im Ordner der App gespeichert. Die Seite der Datenbank verlinkt die Excel-Datei der letzten Ausgabe
// (JSTdatasetR<Nummer>.xlsx, ein Blatt mit einer Zeile je Land und Jahr). Sie wird auf dem Geraet in den Aufbau umgerechnet,
// den HistorieJst.lesen liest: reale Renditen als Hundertstel Prozent, Kredit zu BIP in Prozent, Krisenjahre je Land.
object HistorieJstAbruf {

    const val SEITE = "https://www.macrohistory.net/database/"
    private const val HOST = "https://www.macrohistory.net"
    private const val MAX_SEITE = 3_000_000
    private const val MAX_XLSX = 8_000_000
    private const val MAX_BLATT = 40_000_000

    // Das erste Jahr der Reihen; das Jahr davor liefert den Preisindex fuer die Inflation
    const val BEGINN = 1871

    // Weniger Laender oder Jahre gelten als fehlerhafte Datei
    const val MIN_LAENDER = 12
    const val MIN_JAHRE = 100

    // Neuer Abruf nach so vielen Tagen (neue Ausgaben erscheinen alle paar Jahre); nach einem Fehlschlag nach so vielen Stunden
    const val FRISCH_TAGE = 365
    const val RETRY_STUNDEN = 12

    // Hyperinflation: Deutschland 1922 bis 1924 bleibt leer, der Preisindex springt im Jahresdurchschnitt um den Faktor 10^12
    private val AUSGELASSEN = mapOf("DEU" to (1922 to 1924))

    private val ZITAT = listOf(
        "Òscar Jordà, Moritz Schularick, and Alan M. Taylor. 2017. “Macrofinancial History and the New Business Cycle Facts.” " +
            "NBER Macroeconomics Annual 2016, volume 31, edited by Martin Eichenbaum and Jonathan A. Parker. Chicago: University of Chicago Press.",
        "Òscar Jordà, Katharina Knoll, Dmitry Kuvshinov, Moritz Schularick, and Alan M. Taylor. 2019. " +
            "“The Rate of Return on Everything, 1870–2015.” Quarterly Journal of Economics, 134(3), 1225-1298.",
    )

    private fun lizenz(ausgabe: String) =
        "CC BY-NC-SA 4.0 (https://creativecommons.org/licenses/by-nc-sa/4.0/): nicht kommerzielle Nutzung, Namensnennung, " +
            "Weitergabe nur unter gleichen Bedingungen. Abgeleitet aus der Jordà-Schularick-Taylor Macrohistory Database, " +
            "$ausgabe ($SEITE); die Zahlen sind umgerechnet, nicht die Originalwerte."

    private val DATEI = Regex("""(?:https?://www\.macrohistory\.net)?(/app/download/\d+/JSTdataset(R\d+)\.xlsx(?:\?t=\d+)?)""")

    // Adresse der Excel-Datei der neuesten Ausgabe auf der Seite der Datenbank mit der Nummer der Ausgabe; null ohne Verweis
    fun adresse(html: String): Pair<String, String>? {
        val m = DATEI.findAllSparsam(html).maxByOrNull { it.groupValues[2].drop(1).toInt() } ?: return null
        return (HOST + m.groupValues[1]) to m.groupValues[2]
    }

    private fun zahl(z: Map<Int, String>?, spalte: Int): Double? = z?.get(spalte)?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun hundertstel(x: Double?): Int? = x?.let { Math.rint(it * 10000.0).toInt() }

    private fun kredit(x: Double): String = BigDecimal(x).setScale(1, RoundingMode.HALF_EVEN).toPlainString()

    private fun liste(r: List<String?>): String = r.joinToString(",", "[", "]") { it ?: "null" }

    private val SPALTEN = listOf("iso", "year", "cpi", "eq_tr", "bond_tr", "housing_tr", "stir", "crisisJST", "tloans", "gdp")

    // Der Text der Datei im Aufbau von HistorieJst.lesen aus den Zeilen des Blatts (Spalte zu Text); die erste Zeile traegt die
    // Spaltennamen. Reale Rendite = (1 + nominale Rendite) / (1 + Inflation) - 1, die Inflation aus dem Verbraucherpreisindex
    // gegen das Vorjahr; der kurzfristige Zins steht in Prozent. Kredit zu BIP = tloans / gdp. Krisenjahre: crisisJST gleich 1.
    // null, wenn Spalten fehlen oder die Tabelle zu klein ist.
    fun umrechnen(
        zeilen: List<Map<Int, String>>, stand: String, ausgabe: String = "R6", minLaender: Int = MIN_LAENDER, minJahre: Int = MIN_JAHRE,
    ): String? {
        val kopf = (zeilen.firstOrNull() ?: return null).entries.associate { it.value to it.key }
        val s = SPALTEN.associateWith { kopf[it] ?: return null }
        val je = java.util.TreeMap<String, HashMap<Int, Map<Int, String>>>()
        var ende = 0
        for (z in zeilen.drop(1)) {
            val iso = z[s.getValue("iso")] ?: continue
            val jahr = z[s.getValue("year")]?.toDoubleOrNull()?.toInt() ?: continue
            je.getOrPut(iso) { HashMap() }[jahr] = z
            if (jahr > ende) ende = jahr
        }
        if (je.size < minLaender || ende - BEGINN + 1 < minJahre) return null
        val aus = StringBuilder()
        for ((iso, jahre) in je) {
            val luecke = AUSGELASSEN[iso]
            val akt = ArrayList<String?>(); val anl = ArrayList<String?>(); val imm = ArrayList<String?>()
            val zins = ArrayList<String?>(); val infl = ArrayList<String?>(); val kre = ArrayList<String?>()
            val krisen = jahre.entries.filter { zahl(it.value, s.getValue("crisisJST")) == 1.0 }.map { it.key }.sorted()
            for (j in BEGINN..ende) {
                val z = jahre[j]
                val v = jahre[j - 1]
                val leer = luecke != null && j in luecke.first..luecke.second
                val cpi = zahl(z, s.getValue("cpi"))
                val cpi0 = zahl(v, s.getValue("cpi"))
                val inflation = if (cpi != null && cpi0 != null && cpi0 > 0.0 && !leer) cpi / cpi0 - 1.0 else null
                fun real(nominal: Double?): String? =
                    if (nominal == null || inflation == null) null else hundertstel((1.0 + nominal) / (1.0 + inflation) - 1.0).toString()
                akt += real(zahl(z, s.getValue("eq_tr")))
                anl += real(zahl(z, s.getValue("bond_tr")))
                imm += real(zahl(z, s.getValue("housing_tr")))
                zins += real(zahl(z, s.getValue("stir"))?.div(100.0))
                infl += inflation?.let { hundertstel(it).toString() }
                val kr = zahl(z, s.getValue("tloans"))
                val bip = zahl(z, s.getValue("gdp"))
                kre += if (leer || kr == null || bip == null || bip <= 0.0) null else kredit(kr / bip * 100.0)
            }
            if (aus.isNotEmpty()) aus.append(',')
            aus.append(JsonPrimitive(iso)).append(":{\"a\":").append(BEGINN)
            for ((name, r) in listOf("akt" to akt, "anl" to anl, "imm" to imm, "zins" to zins, "infl" to infl, "kredit" to kre)) {
                if (r.any { it != null }) aus.append(",\"").append(name).append("\":").append(liste(r))
            }
            aus.append(",\"krise\":").append(krisen.joinToString(",", "[", "]"))
            if (luecke != null) aus.append(",\"leer\":[").append(luecke.first).append(',').append(luecke.second).append(']')
            aus.append('}')
        }
        val quelle = "Jordà-Schularick-Taylor Macrohistory Database, $ausgabe ($SEITE), abgerufen am $stand"
        return "{\"stand\":" + JsonPrimitive(stand) + ",\"schema\":1,\"quelle\":" + JsonPrimitive(quelle) +
            ",\"lizenz\":" + JsonPrimitive(lizenz(ausgabe)) + ",\"zitat\":" + ZITAT.joinToString(",", "[", "]") { JsonPrimitive(it).toString() } +
            ",\"ende\":" + ende + ",\"l\":{" + aus + "}}"
    }

    // Text der Datei aus den Bytes der Excel-Datei; null, wenn sie nicht lesbar ist oder nicht passt
    fun ausXlsx(xlsx: ByteArray, stand: String, ausgabe: String = "R6", minLaender: Int = MIN_LAENDER, minJahre: Int = MIN_JAHRE): String? = runCatching {
        val e = ZipLeser.lesen(xlsx, MAX_BLATT) { n -> n == "xl/workbook.xml" || n == "xl/_rels/workbook.xml.rels" || n == "xl/sharedStrings.xml" || n.startsWith("xl/worksheets/") }
            ?: return null
        fun text(n: String) = e[n]?.toString(Charsets.UTF_8)
        val pfad = GdpNowAtlanta.blattPfade(text("xl/workbook.xml") ?: "", text("xl/_rels/workbook.xml.rels") ?: "").values.firstOrNull()
            ?: "xl/worksheets/sheet1.xml"
        val texte = GdpNowAtlanta.texte(text("xl/sharedStrings.xml") ?: return null)
        umrechnen(GdpNowAtlanta.zeilen(text(pfad) ?: return null, texte), stand, ausgabe, minLaender, minJahre)
            ?.takeIf { HistorieJst.lesen(it) != null }
    }.getOrNull()

    // Seite und Excel-Datei nacheinander (zwei Sekunden Pause, Browserkennung, kein Konto). Eine Absage der Seite
    // (Ablehnung, zu viele Anfragen, Pruefseite) bricht ohne weiteren Versuch ab; null, wenn etwas fehlt.
    suspend fun holen(api: MarketApi, heute: LocalDate): String? {
        val kopf = mapOf("User-Agent" to MarketApi.BROWSER_UA)
        val html = api.datei(SEITE, MAX_SEITE, kopf)?.decodeToString() ?: return null
        val (url, ausgabe) = adresse(html) ?: return null
        delay(2_000)
        val xlsx = api.datei(url, MAX_XLSX, kopf) ?: return null
        return withContext(Dispatchers.Default) { ausXlsx(xlsx, heute.toString(), ausgabe) }
    }

    // Der Lader der laufenden App; die Anzeigen holen sich den Stand hier
    @Volatile var lader: Lader? = null

    // Im Ordner der App gespeicherter Stand; neu geholt, wenn er fehlt oder aelter als FRISCH_TAGE ist
    class Lader(private val ordner: File, private val api: () -> MarketApi) {
        private val sperre = Mutex()
        private val datei get() = SichereDatei(File(ordner, "jst.json"))
        @Volatile private var gemerkt: HistorieJst.Datei? = null
        @Volatile private var naechsterVersuch = 0L

        private fun gespeichert(): HistorieJst.Datei? =
            gemerkt ?: runCatching { HistorieJst.lesen(datei.lesen().toString(Charsets.UTF_8)) }.getOrNull()?.also { gemerkt = it }

        // netz = false: nur der gespeicherte Stand. Ohne Daten bleibt das Ergebnis null (die Anzeige zeigt eine Ladezeile).
        suspend fun laden(netz: Boolean = true): HistorieJst.Datei? {
            if (!netz) return withContext(Dispatchers.IO) { gespeichert() }
            return geholt()
        }

        private suspend fun geholt(): HistorieJst.Datei? = sperre.withLock {
            val alt = withContext(Dispatchers.IO) { gespeichert() }
            val jetzt = System.currentTimeMillis()
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            val tag = alt?.let { Alter.tag(it.stand) }
            val frisch = tag != null && heute.toEpochDay() - tag < FRISCH_TAGE
            if (frisch || jetzt < naechsterVersuch) return@withLock alt
            val text = ohneAbbruch { holen(api(), heute) }.getOrNull()
            val neu = text?.let { HistorieJst.lesen(it) }
            if (text == null || neu == null) {
                naechsterVersuch = jetzt + RETRY_STUNDEN * 3_600_000L
                return@withLock alt
            }
            gemerkt = neu
            withContext(Dispatchers.IO) {
                runCatching {
                    ordner.mkdirs()
                    datei.schreiben(text.toByteArray(Charsets.UTF_8))
                }
            }
            neu
        }
    }
}
