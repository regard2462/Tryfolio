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

// Goods exports per country from UN Comtrade (preview interface of the United Nations, without a key and registration), fetched per country
// when the country sheet is opened and stored in the app's folder. Two fetches per country: exports by buyer country
// (all goods) and exports worldwide by customs tariff chapter (2-digit, the goods are combined into the groups of
// LaenderZusatz.Warengruppe). Plus once the reference lists of the countries (reporters and partners, M49 numbers with
// ISO code). If a country reports nothing, its trade is mirrored from the imports of the reporting countries: one fetch with the country
// as partner and the imports of all reporters, plus the imports of the eight largest buyers by customs tariff chapter.
object HandelAbruf {

    const val SEITE = "https://comtradeplus.un.org/"
    private const val API = "https://comtradeapi.un.org/public/v1/preview/C/A/HS"
    private const val BERICHTER = "https://comtradeapi.un.org/files/v1/app/reference/Reporters.json"
    private const val PARTNER = "https://comtradeapi.un.org/files/v1/app/reference/partnerAreas.json"
    // [0.90] Three seconds: with a two-second interval the preview answered after about five fetches with 429 and the trade sections
    // of the next countries were missing
    private const val PAUSE_MS = 3_000L

    // Year of the data: the countries' reports appear with about one year's delay, therefore first the year before last, then two years before that
    private const val JAHRE_ZURUECK = 2
    private const val VERSUCHE = 2

    // How long stored values are valid (days): annual values; ask countries without a report again less often
    const val FRISCH_TAGE = 180
    const val LEER_TAGE = 60

    // Pause after 403 or 429 (hours), after a network error (minutes)
    const val SPERRE_STUNDEN = 12
    // 429 only means too fast, not blocked: after half an hour it may continue
    const val SPERRE_429_MINUTEN = 30
    const val FEHLER_MINUTEN = 20

    // How many goods and buyers are stored per country
    private const val ANZAHL = 6

    // Customs tariff chapters (HS 2-digit) for the goods groups
    fun groupFor(kapitel: Int): Warengruppe? = when (kapitel) {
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

    fun tradePartnersUrl(berichter: Int, jahr: Int): String =
        "$API?reporterCode=$berichter&period=$jahr&cmdCode=TOTAL&flowCode=X&partnerCode=&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    fun tradeGoodsUrl(berichter: Int, jahr: Int): String =
        "$API?reporterCode=$berichter&period=$jahr&cmdCode=AG2&flowCode=X&partnerCode=0&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    // Mirroring: imports (flowCode=M) of all reporting countries whose partner is the searched country
    fun mirrorPartnersUrl(partnerNr: Int, jahr: Int): String =
        "$API?reporterCode=&period=$jahr&cmdCode=TOTAL&flowCode=M&partnerCode=$partnerNr&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    // Imports of some reporters from the searched country by customs tariff chapter (four reporters stay under the 500 rows per answer)
    fun mirrorGoodsUrl(partnerNr: Int, jahr: Int, berichter: List<Int>): String =
        "$API?reporterCode=${berichter.joinToString(",")}&period=$jahr&cmdCode=AG2&flowCode=M&partnerCode=$partnerNr&partner2Code=0&customsCode=C00&motCode=0&maxRecords=500"

    private const val SPIEGEL_ABNEHMER = 8
    private const val SPIEGEL_STAPEL = 4

    // The largest buyers (M49 number of the reporter) from the answer of the total imports; the country itself does not count.
    fun mirrorBuyers(totalJson: String, a3: String, k: Kennungen): List<Int> =
        linesFor(totalJson, "reporterCode").orEmpty()
            .mapNotNull { (nr, w) -> nr.toIntOrNull()?.takeIf { w > 0.0 && k.partner[it] != null && k.partner[it] != a3 }?.let { it to w } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
            .entries.sortedByDescending { it.value }.take(SPIEGEL_ABNEHMER).map { it.key }

    // Mirrored trade: buyers as share of the imports of all reporting countries from the country, goods from the imports of the
    // largest buyers (gueterJsons, one answer per batch). The total value stays 0 because it covers only part of the buyers.
    // null if there are no imports.
    fun mirrorTradeData(totalJson: String, gueterJsons: List<String>, jahr: Int, a3: String, k: Kennungen): LaenderZusatz.Handel? {
        val je = HashMap<String, Double>()
        for ((nr, w) in linesFor(totalJson, "reporterCode").orEmpty()) {
            val l = k.partner[nr.toIntOrNull() ?: continue] ?: continue
            if (l != a3 && w > 0.0) je[l] = (je[l] ?: 0.0) + w
        }
        val gesamt = je.values.sum()
        val partner = if (gesamt <= 0.0) emptyList() else je.entries.sortedByDescending { it.value }.take(ANZAHL)
            .map { it.key to (it.value / gesamt * 1000.0).roundToInt() }.filter { it.second > 0 }
        val kapitel = HashMap<Warengruppe, Double>()
        for (json in gueterJsons) for ((nr, w) in linesFor(json, "cmdCode").orEmpty()) {
            if (w <= 0.0) continue
            groupFor(nr.toIntOrNull() ?: continue)?.let { kapitel[it] = (kapitel[it] ?: 0.0) + w }
        }
        val summe = kapitel.values.sum()
        val gueter = if (summe <= 0.0) emptyList() else kapitel.entries.sortedByDescending { it.value }.take(ANZAHL)
            .map { it.key to (it.value / summe * 1000.0).roundToInt() }.filter { it.second > 0 }
        if (partner.isEmpty() && gueter.isEmpty()) return null
        return LaenderZusatz.Handel(jahr, 0.0, gueter, partner, spiegel = true)
    }

    // M49 numbers: reporters (ISO3 -> number) and partners (number -> ISO3, single countries only)
    class Kennungen(val berichter: Map<String, Int>, val partner: Map<Int, String>)

    fun parseCountryCodes(berichter: String, partner: String): Kennungen? = runCatching {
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

    // Rows of an answer: (partnerCode or chapter, value); null on an error answer. An empty list means: no report.
    private fun linesFor(json: String, schluessel: String): List<Pair<String, Double>>? = runCatching {
        val o = Json.parseToJsonElement(json).jsonObject
        if (!o["error"]?.jsonPrimitive?.contentOrNull.isNullOrEmpty()) return null
        (o["data"] as? JsonArray).orEmpty().mapNotNull { e ->
            val r = e as? JsonObject ?: return@mapNotNull null
            val k = r[schluessel]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val w = r["primaryValue"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            k to w
        }
    }.getOrNull()

    // Number of rows of the answer (null on an error answer), to separate "no report" from an error
    fun countOf(json: String): Int? = linesFor(json, "partnerCode")?.size

    // Trade from both answers: total value and buyers from the first, goods groups from the second. Shares in per mille.
    // null if the answers yield neither buyers nor goods.
    fun evaluate(partnerJson: String, gueterJson: String, jahr: Int, k: Kennungen): LaenderZusatz.Handel? {
        val teilnehmer = linesFor(partnerJson, "partnerCode").orEmpty().associate { it.first.toInt() to it.second }
        val gesamt = teilnehmer[0] ?: 0.0
        val partner = if (gesamt <= 0.0) emptyList() else teilnehmer.entries
            .filter { it.key != 0 && k.partner.containsKey(it.key) && it.value > 0.0 }
            .sortedByDescending { it.value }.take(ANZAHL)
            .map { k.partner.getValue(it.key) to (it.value / gesamt * 1000.0).roundToInt() }
            .filter { it.second > 0 }
        val kapitel = HashMap<Warengruppe, Double>()
        for ((nr, w) in linesFor(gueterJson, "cmdCode").orEmpty()) {
            if (w <= 0.0) continue
            groupFor(nr.toIntOrNull() ?: continue)?.let { kapitel[it] = (kapitel[it] ?: 0.0) + w }
        }
        val summe = kapitel.values.sum()
        val gueter = if (summe <= 0.0) emptyList() else kapitel.entries.sortedByDescending { it.value }.take(ANZAHL)
            .map { it.key to (it.value / summe * 1000.0).roundToInt() }.filter { it.second > 0 }
        if (partner.isEmpty() && gueter.isEmpty()) return null
        return LaenderZusatz.Handel(jahr, gesamt, gueter, partner)
    }

    // In the schema of LaenderZusatz.parseTrade: {"l":{A3:{"j","w","g":[[Kuerzel,Promille]],"p":[[A3,Promille]]}}}
    // "m":1 appears for mirrored values.
    fun writeOut(a3: String, h: LaenderZusatz.Handel, abgerufen: Long): String = buildJsonObject {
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

    private fun emptyOne(abgerufen: Long): String = buildJsonObject { put("abgerufen", abgerufen); put("leer", 1) }.toString()

    // Stored state of a country: time of the fetch and the trade (null: country reported nothing)
    class Stand(val abgerufen: Long, val handel: LaenderZusatz.Handel?)

    fun parseTradeStats(text: String, a3: String): Stand? = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val t = o["abgerufen"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: return null
        if (o["leer"] != null) Stand(t, null) else LaenderZusatz.parseTrade(text)[a3]?.let { Stand(t, it) }
    }.getOrNull()

    // One file per country in the app's folder; at most one fetch after another, with a two-second interval
    class Lader(private val ordner: File, private val api: MarketApi) {
        private val sperre = Mutex()
        @Volatile private var kennungen: Kennungen? = null
        @Volatile private var pauseBis = 0L
        private var letzterAbruf = 0L

        private fun fileOf(name: String) = SichereDatei(File(ordner, name))

        private fun storedValue(a3: String): Stand? =
            runCatching { parseTradeStats(fileOf("$a3.json").readFrom().toString(Charsets.UTF_8), a3) }.getOrNull()

        private suspend fun fetchData(url: String): MarketApi.Antwort {
            val warte = letzterAbruf + PAUSE_MS - System.currentTimeMillis()
            if (warte > 0) delay(warte)
            val a = api.buildRequest(url, mapOf("User-Agent" to MarketApi.BROWSER_UA), max = 4_000_000)
            letzterAbruf = System.currentTimeMillis()
            if (a.code == 403) pauseBis = letzterAbruf + SPERRE_STUNDEN * 3_600_000L
            else if (a.code == 429) pauseBis = letzterAbruf + SPERRE_429_MINUTEN * 60_000L
            else if (a.code !in 200..299) pauseBis = letzterAbruf + FEHLER_MINUTEN * 60_000L
            return a
        }

        // Reporter and partner list: stored (valid for one year) or fetched anew
        private suspend fun loadCountryCodes(jetzt: Long): Kennungen? {
            kennungen?.let { return it }
            val d = fileOf("kennungen.json")
            runCatching {
                val o = Json.parseToJsonElement(d.readFrom().toString(Charsets.UTF_8)).jsonObject
                val t = o["abgerufen"]?.jsonPrimitive?.doubleOrNull?.toLong() ?: 0L
                if (jetzt - t < 365L * 86_400_000L) {
                    val b = o["b"]!!.jsonObject.mapValues { it.value.jsonPrimitive.int }
                    val p = o["p"]!!.jsonObject.entries.associate { it.key.toInt() to it.value.jsonPrimitive.content }
                    if (b.size >= 100 && p.size >= 100) return Kennungen(b, p).also { kennungen = it }
                }
            }
            val b = fetchData(BERICHTER).takeIf { it.ok }?.text ?: return null
            val p = fetchData(PARTNER).takeIf { it.ok }?.text ?: return null
            val k = parseCountryCodes(b, p) ?: return null
            kennungen = k
            runCatching {
                ordner.mkdirs()
                d.writeOut(buildJsonObject {
                    put("abgerufen", jetzt)
                    put("b", buildJsonObject { for ((a3, nr) in k.berichter) put(a3, nr) })
                    put("p", buildJsonObject { for ((nr, a3) in k.partner) put(nr.toString(), a3) })
                }.toString().toByteArray(Charsets.UTF_8))
            }
            return k
        }

        // Trade of a country (ISO3). netz = false: only the stored state. null if nothing is known or the country reports
        // nothing; an error is not stored.
        suspend fun loadFrom(a3: String, netz: Boolean = true): LaenderZusatz.Handel? = sperre.withLock {
            val alt = storedValue(a3)
            val jetzt = System.currentTimeMillis()
            val gueltigTage = if (alt?.handel == null) LEER_TAGE else FRISCH_TAGE
            val frisch = alt != null && jetzt - alt.abgerufen < gueltigTage * 86_400_000L
            if (!netz || frisch || jetzt < pauseBis) return@withLock alt?.handel
            val k = loadCountryCodes(jetzt) ?: return@withLock alt?.handel
            val nr = k.berichter[a3]
            val heute = LocalDate.now(java.time.ZoneOffset.UTC)
            for (v in 0 until VERSUCHE) {
                if (nr == null) break
                val jahr = heute.year - JAHRE_ZURUECK - v
                val teilnehmer = fetchData(tradePartnersUrl(nr, jahr))
                if (!teilnehmer.ok) return@withLock alt?.handel
                val n = countOf(teilnehmer.text.orEmpty()) ?: return@withLock alt?.handel
                if (n == 0) continue
                val gueter = fetchData(tradeGoodsUrl(nr, jahr))
                if (!gueter.ok) return@withLock alt?.handel
                val h = evaluate(teilnehmer.text.orEmpty(), gueter.text.orEmpty(), jahr, k)
                runCatching {
                    ordner.mkdirs()
                    fileOf("$a3.json").writeOut((if (h != null) writeOut(a3, h, jetzt) else emptyOne(jetzt)).toByteArray(Charsets.UTF_8))
                }
                return@withLock h
            }
            // The country reports nothing: mirroring via the imports of the reporting countries
            val partnerNr = k.partner.entries.firstOrNull { it.value == a3 }?.key
            if (partnerNr != null) for (v in 0 until VERSUCHE) {
                val jahr = heute.year - JAHRE_ZURUECK - v
                val gesamt = fetchData(mirrorPartnersUrl(partnerNr, jahr))
                if (!gesamt.ok) return@withLock alt?.handel
                val total = gesamt.text.orEmpty()
                val abnehmer = mirrorBuyers(total, a3, k)
                if (abnehmer.isEmpty()) continue
                val gueter = ArrayList<String>()
                for (stapel in abnehmer.chunked(SPIEGEL_STAPEL)) {
                    val a = fetchData(mirrorGoodsUrl(partnerNr, jahr, stapel))
                    if (!a.ok) return@withLock alt?.handel
                    gueter += a.text.orEmpty()
                }
                val h = mirrorTradeData(total, gueter, jahr, a3, k) ?: continue
                runCatching { ordner.mkdirs(); fileOf("$a3.json").writeOut(writeOut(a3, h, jetzt).toByteArray(Charsets.UTF_8)) }
                return@withLock h
            }
            // The partners report nothing either (years without rows): stored, so that it is not asked again on every opening
            runCatching { ordner.mkdirs(); fileOf("$a3.json").writeOut(emptyOne(jetzt).toByteArray(Charsets.UTF_8)) }
            null
        }
    }
}
