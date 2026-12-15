package app.tryfolio.market

import app.tryfolio.engine.LaenderZusatz
import app.tryfolio.engine.LaenderZusatz.Warengruppe
import app.tryfolio.plattform.SichereDatei
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

// Warenexporte je Land aus UN Comtrade (Vorschau-Schnittstelle der Vereinten Nationen, ohne Schluessel und Anmeldung), je Land
// beim Oeffnen des Laenderblatts geholt und im Ordner der App gespeichert. Zwei Abrufe je Land: die Exporte nach Abnehmerland
// (alle Waren) und die Exporte weltweit nach Zolltarifkapiteln (2-Steller, die Waren werden zu den Gruppen von
// LaenderZusatz.Warengruppe zusammengefasst). Dazu einmal die Referenzlisten der Laender (Berichter und Partner, M49-Nummern mit
// ISO-Kennung). Meldet ein Land nichts, wird der Handel aus den Importen der meldenden Laender gespiegelt: ein Abruf mit dem Land
// als Partner und den Importen aller Berichter, dazu die Importe der acht groessten Abnehmer nach Zolltarifkapiteln.
object HandelAbruf {

    const val SEITE = "https://comtradeplus.un.org/"
    private const val API = "https://comtradeapi.un.org/public/v1/preview/C/A/HS"
    private const val BERICHTER = "https://comtradeapi.un.org/files/v1/app/reference/Reporters.json"
    private const val PARTNER = "https://comtradeapi.un.org/files/v1/app/reference/partnerAreas.json"
    // [0.90] Drei Sekunden: bei zwei Sekunden Abstand antwortete die Vorschau nach etwa fuenf Abrufen mit 429 und die Handelsabschnitte
    // der naechsten Laender blieben aus
    private const val PAUSE_MS = 3_000L

    // Jahr der Daten: Die Meldungen der Laender erscheinen mit etwa einem Jahr Verzug, darum zuerst vorletztes Jahr, dann zwei Jahre davor
    private const val JAHRE_ZURUECK = 2
    private const val VERSUCHE = 2

    // Wie lange gespeicherte Werte gelten (Tage): Jahreswerte; Laender ohne Meldung seltener neu fragen
    const val FRISCH_TAGE = 180
    const val LEER_TAGE = 60

    // Pause nach 403 oder 429 (Stunden), nach einem Netzfehler (Minuten)
    const val SPERRE_STUNDEN = 12
    // 429 heisst nur zu schnell, nicht gesperrt: nach einer halben Stunde darf es weitergehen
    const val SPERRE_429_MINUTEN = 30
    const val FEHLER_MINUTEN = 20

    // Wie viele Gueter und Abnehmer je Land gespeichert werden
    private const val ANZAHL = 6

    // Zolltarifkapitel (HS 2-Steller) zu den Warengruppen
    fun gruppe(kapitel: Int): Warengruppe? = when (kapitel) {
        in 1..24 -> Warengruppe.AGRAR
        27 -> Warengruppe.BRENNSTOFF
        26, in 72..83 -> Warengruppe.ERZ
        71 -> Warengruppe.EDEL
        30 -> Warengruppe.PHARMA
        28, 29, in 31..38 -> Warengruppe.CHEMIE
        39, 40 -> Warengruppe.KUNSTSTOFF
        in 41..43, in 50..65 -> Warengruppe.TEXTIL
        in 44..49 -> Warengruppe.HOLZ
        84 -> Warengruppe.MASCHINEN
        85 -> Warengruppe.ELEKTRO
        in 86..89 -> Warengruppe.FAHRZEUG
        in 90..92 -> Warengruppe.INSTRUMENT
        25, in 66..70, in 93..99 -> Warengruppe.SONSTIGE
        else -> null
    }

    fun partnerAdresse(berichter: Int, jahr: Int): String =
        "$API?reporterCode=$berichter&period=$jahr&cmdCode=TOTAL&flowCode=X&partnerCode=&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    fun gueterAdresse(berichter: Int, jahr: Int): String =
        "$API?reporterCode=$berichter&period=$jahr&cmdCode=AG2&flowCode=X&partnerCode=0&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    // Spiegelung: Importe (flowCode=M) aller meldenden Laender, deren Partner das gesuchte Land ist
    fun spiegelPartnerAdresse(partnerNr: Int, jahr: Int): String =
        "$API?reporterCode=&period=$jahr&cmdCode=TOTAL&flowCode=M&partnerCode=$partnerNr&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    // Importe einiger Berichter aus dem gesuchten Land nach Zolltarifkapiteln (vier Berichter bleiben unter den 500 Zeilen je Antwort)
    fun spiegelGueterAdresse(partnerNr: Int, jahr: Int, berichter: List<Int>): String =
        "$API?reporterCode=${berichter.joinToString(",")}&period=$jahr&cmdCode=AG2&flowCode=M&partnerCode=$partnerNr&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    private const val SPIEGEL_ABNEHMER = 8
    private const val SPIEGEL_STAPEL = 4

    // Die groessten Abnehmer (M49-Nummer des Berichters) aus der Antwort der Gesamtimporte; das Land selbst zaehlt nicht.
    fun spiegelAbnehmer(totalJson: String, a3: String, k: Kennungen): List<Int> =
        zeilen(totalJson, "reporterCode").orEmpty()
            .mapNotNull { (nr, w) -> nr.toIntOrNull()?.takeIf { w > 0.0 && k.partner[it] != null && k.partner[it] != a3 }?.let { it to w } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
            .entries.sortedByDescending { it.value }.take(SPIEGEL_ABNEHMER).map { it.key }

    // Gespiegelter Handel: Abnehmer als Anteil an den Importen aller meldenden Laender aus dem Land, Waren aus den Importen der
    // groessten Abnehmer (gueterJsons, eine Antwort je Stapel). Der Gesamtwert bleibt 0, weil er nur einen Teil der Abnehmer deckt.
    // null, wenn keine Importe vorliegen.
    fun spiegeln(totalJson: String, gueterJsons: List<String>, jahr: Int, a3: String, k: Kennungen): LaenderZusatz.Handel? {
        val je = HashMap<String, Double>()
        for ((nr, w) in zeilen(totalJson, "reporterCode").orEmpty()) {
            val l = k.partner[nr.toIntOrNull() ?: continue] ?: continue
            if (l != a3 && w > 0.0) je[l] = (je[l] ?: 0.0) + w
        }
        val gesamt = je.values.sum()
        val partner = if (gesamt <= 0.0) emptyList() else je.entries.sortedByDescending { it.value }.take(ANZAHL)
            .map { it.key to (it.value / gesamt * 1000.0).roundToInt() }.filter { it.second > 0 }
        val kapitel = HashMap<Warengruppe, Double>()
        for (json in gueterJsons) for ((nr, w) in zeilen(json, "cmdCode").orEmpty()) {
            if (w <= 0.0) continue
            gruppe(nr.toIntOrNull() ?: continue)?.let { kapitel[it] = (kapitel[it] ?: 0.0) + w }
        }
        val summe = kapitel.values.sum()
        val gueter = if (summe <= 0.0) emptyList() else kapitel.entries.sortedByDescending { it.value }.take(ANZAHL)
            .map { it.key to (it.value / summe * 1000.0).roundToInt() }.filter { it.second > 0 }
        if (partner.isEmpty() && gueter.isEmpty()) return null
        return LaenderZusatz.Handel(jahr, 0.0, gueter, partner, spiegel = true)
    }

    // M49-Nummern: Berichter (ISO3 -> Nummer) und Partner (Nummer -> ISO3, nur einzelne Laender)
    class Kennungen(val berichter: Map<String, Int>, val partner: Map<Int, String>)

    fun kennungenLesen(berichter: String, partner: String): Kennungen? = runCatching {
        val b = HashMap<String, Int>()
        for (e in Json.parseToJsonElement(berichter).jsonObject["results"]?.jsonArray.orEmpty()) {
            val o = e.jsonObject
            if (o["isGroup"]?.jsonPrimitive?.contentOrNull == "true") continue
            val a3 = o["reporterCodeIsoAlpha3"]?.jsonPrimitive?.contentOrNull ?: continue
            val nr = o["reporterCode"]?.jsonPrimitive?.intOrNull ?: continue
            if (Regex("[A-Z]{3}").matches(a3)) b[a3] = nr
        }
        val p = HashMap<Int, String>()
        for (e in Json.parseToJsonElement(partner).jsonObject["results"]?.jsonArray.orEmpty()) {
            val o = e.jsonObject
            if (o["isGroup"]?.jsonPrimitive?.contentOrNull == "true") continue
            val a3 = o["PartnerCodeIsoAlpha3"]?.jsonPrimitive?.contentOrNull ?: continue
            val nr = o["PartnerCode"]?.jsonPrimitive?.intOrNull ?: continue
            if (Regex("[A-Z]{3}").matches(a3)) p[nr] = a3
        }
        if (b.size < 100 || p.size < 100) null else Kennungen(b, p)
    }.getOrNull()

    // Zeilen einer Antwort: (partnerCode oder Kapitel, Wert); null bei Fehlerantwort. Eine leere Liste heisst: keine Meldung.
    private fun zeilen(json: String, schluessel: String): List<Pair<String, Double>>? = runCatching {
        val o = Json.parseToJsonElement(json).jsonObject
        if (!o["error"]?.jsonPrimitive?.contentOrNull.isNullOrEmpty()) return null
        (o["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val r = e as? JsonObject ?: return@mapNotNull null
            val k = r[schluessel]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val w = r["primaryValue"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            k to w
        }
    }.getOrNull()

    // Zahl der Zeilen der Antwort (null bei Fehlerantwort), um "keine Meldung" von einem Fehler zu trennen
    fun anzahl(json: String): Int? = zeilen(json, "partnerCode")?.size

    // Handel aus beiden Antworten: Gesamtwert und Abnehmer aus der ersten, Warengruppen aus der zweiten. Anteile in Promille.
    // null, wenn die Antworten weder Abnehmer noch Waren ergeben.
    fun auswerten(partnerJson: String, gueterJson: String, jahr: Int, k: Kennungen): LaenderZusatz.Handel? {
        val teilnehmer = zeilen(partnerJson, "partnerCode").orEmpty().associate { it.first.toInt() to it.second }
        val gesamt = teilnehmer[0] ?: 0.0
        val partner = if (gesamt <= 0.0) emptyList() else teilnehmer.entries
            .filter { it.key != 0 && k.partner.containsKey(it.key) && it.value > 0.0 }
            .sortedByDescending { it.value }.take(ANZAHL)
            .map { k.partner.getValue(it.key) to (it.value / gesamt * 1000.0).roundToInt() }
            .filter { it.second > 0 }
        val kapitel = HashMap<Warengruppe, Double>()
        for ((nr, w) in zeilen(gueterJson, "cmdCode").orEmpty()) {
            if (w <= 0.0) continue
            gruppe(nr.toIntOrNull() ?: continue)?.let { kapitel[it] = (kapitel[it] ?: 0.0) + w }
        }
        val summe = kapitel.values.sum()
        val gueter = if (summe <= 0.0) emptyList() else kapitel.entries.sortedByDescending { it.value }.take(ANZAHL)
            .map { it.key to (it.value / summe * 1000.0).roundToInt() }.filter { it.second > 0 }
        if (partner.isEmpty() && gueter.isEmpty()) return null
        return LaenderZusatz.Handel(jahr, gesamt, gueter, partner)
    }

    // Im Schema von LaenderZusatz.handelLesen: {"l":{A3:{"j","w","g":[[Kuerzel,Promille]],"p":[[A3,Promille]]}}}
    // "m":1 steht bei gespiegelten Werten.
    fun schreiben(a3: String, h: LaenderZusatz.Handel, abgerufen: Long): String = buildJsonObject {
        put("abgerufen", abgerufen)
        put("l", buildJsonObject {
            put(a3, buildJsonObject {
                put("j", h.jahr)
                if (h.spiegel) put("m", 1)
                put("w", h.wert)
                put("g", buildJsonArray { for ((g, p) in h.gueter) add(buildJsonArray { add(JsonPrimitive(g.kuerzel)); add(JsonPrimitive(p)) }) })
                put("p", buildJsonArray { for ((l, p) in h.partner) add(buildJsonArray { add(JsonPrimitive(l)); add(JsonPrimitive(p)) }) })
            })
        })
    }.toString()

    private fun leer(abgerufen: Long): String = buildJsonObject { put("abgerufen", abgerufen); put("leer", 1) }.toString()

    // Gespeicherter Stand eines Landes: Zeitpunkt des Abrufs und der Handel (null: Land hat nichts gemeldet)
    class Stand(val abgerufen: Long, val handel: LaenderZusatz.Handel?)

    fun standLesen(text: String, a3: String): Stand? = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val t = o["abgerufen"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: return null
        if (o["leer"] != null) Stand(t, null) else LaenderZusatz.handelLesen(text)[a3]?.let { Stand(t, it) }
    }.getOrNull()

    // Je Land eine Datei im Ordner der App; hoechstens ein Abruf nach dem anderen, mit zwei Sekunden Abstand
    class Lader(private val ordner: File, private val api: MarketApi) {
        private val sperre = Mutex()
        @Volatile private var kennungen: Kennungen? = null
        @Volatile private var pauseBis = 0L
        private var letzterAbruf = 0L

        private fun datei(name: String) = SichereDatei(File(ordner, name))

        private fun gespeichert(a3: String): Stand? =
            runCatching { standLesen(datei("$a3.json").lesen().toString(Charsets.UTF_8), a3) }.getOrNull()

        private suspend fun abrufen(url: String): MarketApi.Antwort {
            val warte = letzterAbruf + PAUSE_MS - System.currentTimeMillis()
            if (warte > 0) delay(warte)
            val a = api.anfrage(url, mapOf("User-Agent" to MarketApi.BROWSER_UA), max = 4_000_000)
            letzterAbruf = System.currentTimeMillis()
            if (a.code == 403) pauseBis = letzterAbruf + SPERRE_STUNDEN * 3_600_000L
            else if (a.code == 429) pauseBis = letzterAbruf + SPERRE_429_MINUTEN * 60_000L
            else if (a.code !in 200..299) pauseBis = letzterAbruf + FEHLER_MINUTEN * 60_000L
            return a
        }

        // Berichter- und Partnerliste: gespeichert (ein Jahr gueltig) oder neu geholt
        private suspend fun kennungenLaden(jetzt: Long): Kennungen? {
            kennungen?.let { return it }
            val d = datei("kennungen.json")
            runCatching {
                val o = Json.parseToJsonElement(d.lesen().toString(Charsets.UTF_8)).jsonObject
                val t = o["abgerufen"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L
                if (jetzt - t < 365L * 86_400_000L) {
                    val b = o["b"]!!.jsonObject.mapValues { it.value.jsonPrimitive.int }
                    val p = o["p"]!!.jsonObject.entries.associate { it.key.toInt() to it.value.jsonPrimitive.content }
                    if (b.size >= 100 && p.size >= 100) return Kennungen(b, p).also { kennungen = it }
                }
            }
            val b = abrufen(BERICHTER).takeIf { it.ok }?.text ?: return null
            val p = abrufen(PARTNER).takeIf { it.ok }?.text ?: return null
            val k = kennungenLesen(b, p) ?: return null
            kennungen = k
            runCatching {
                ordner.mkdirs()
                d.schreiben(buildJsonObject {
                    put("abgerufen", jetzt)
                    put("b", buildJsonObject { for ((a3, nr) in k.berichter) put(a3, nr) })
                    put("p", buildJsonObject { for ((nr, a3) in k.partner) put(nr.toString(), a3) })
                }.toString().toByteArray(Charsets.UTF_8))
            }
            return k
        }

        // Handel eines Landes (ISO3). netz = false: nur der gespeicherte Stand. null, wenn nichts bekannt ist oder das Land nichts
        // meldet; ein Fehler wird nicht gespeichert.
        suspend fun laden(a3: String, netz: Boolean = true): LaenderZusatz.Handel? = sperre.withLock {
            val alt = gespeichert(a3)
            val jetzt = System.currentTimeMillis()
            val gueltigTage = if (alt?.handel == null) LEER_TAGE else FRISCH_TAGE
            val frisch = alt != null && jetzt - alt.abgerufen < gueltigTage * 86_400_000L
            if (!netz || frisch || jetzt < pauseBis) return@withLock alt?.handel
            val k = kennungenLaden(jetzt) ?: return@withLock alt?.handel
            val nr = k.berichter[a3]
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            for (v in 0 until VERSUCHE) {
                if (nr == null) break
                val jahr = heute.year - JAHRE_ZURUECK - v
                val teilnehmer = abrufen(partnerAdresse(nr, jahr))
                if (!teilnehmer.ok) return@withLock alt?.handel
                val n = anzahl(teilnehmer.text.orEmpty()) ?: return@withLock alt?.handel
                if (n == 0) continue
                val gueter = abrufen(gueterAdresse(nr, jahr))
                if (!gueter.ok) return@withLock alt?.handel
                val h = auswerten(teilnehmer.text.orEmpty(), gueter.text.orEmpty(), jahr, k)
                runCatching {
                    ordner.mkdirs()
                    datei("$a3.json").schreiben((if (h != null) schreiben(a3, h, jetzt) else leer(jetzt)).toByteArray(Charsets.UTF_8))
                }
                return@withLock h
            }
            // Das Land meldet nichts: Spiegelung ueber die Importe der meldenden Laender
            val partnerNr = k.partner.entries.firstOrNull { it.value == a3 }?.key
            if (partnerNr != null) for (v in 0 until VERSUCHE) {
                val jahr = heute.year - JAHRE_ZURUECK - v
                val gesamt = abrufen(spiegelPartnerAdresse(partnerNr, jahr))
                if (!gesamt.ok) return@withLock alt?.handel
                val total = gesamt.text.orEmpty()
                val abnehmer = spiegelAbnehmer(total, a3, k)
                if (abnehmer.isEmpty()) continue
                val gueter = ArrayList<String>()
                for (stapel in abnehmer.chunked(SPIEGEL_STAPEL)) {
                    val a = abrufen(spiegelGueterAdresse(partnerNr, jahr, stapel))
                    if (!a.ok) return@withLock alt?.handel
                    gueter += a.text.orEmpty()
                }
                val h = spiegeln(total, gueter, jahr, a3, k) ?: continue
                runCatching { ordner.mkdirs(); datei("$a3.json").schreiben(schreiben(a3, h, jetzt).toByteArray(Charsets.UTF_8)) }
                return@withLock h
            }
            // Auch die Partner melden nichts (Jahre ohne Zeilen): gespeichert, damit es nicht bei jedem Oeffnen neu gefragt wird
            runCatching { ordner.mkdirs(); datei("$a3.json").schreiben(leer(jetzt).toByteArray(Charsets.UTF_8)) }
            null
        }
    }
}
