package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Market caps from the websites of smaller exchanges (globe country sheet): one fetch per exchange and day, the app user fetches for
// themselves (personal, non-commercial use), the source is shown on the country sheet. One reader per exchange for the real
// response; matching to the companies of the bundle goes by name (namesMatch).
object Boersenfeeds {
    // wert in the currency of the exchange (waehrung ISO code), land = alpha-2 code
    data class Notierung(val name: String, val symbol: String, val wert: Double, val waehrung: String, val land: String, val branche: String = "")

    // An exchange with fetching: id, name for the source line, countries, address, whether POST, currency
    class Quelle(val id: String, val name: String, val laender: Set<String>, val adresse: String, val post: Boolean, val html: Boolean, val mehrstufig: Boolean = false)

    val COLOMBO = Quelle("cse-lk", "Colombo Stock Exchange", setOf("LK"), "https://www.cse.lk/api/tradeSummary", true, false)
    val KARATSCHI = Quelle("psx", "Pakistan Stock Exchange", setOf("PK"), "https://dps.psx.com.pk/screener", false, true)
    val CASABLANCA = Quelle("casa", "Bourse de Casablanca", setOf("MA"), "https://www.casablanca-bourse.com/en/market-data/capitalisation", false, true)
    val BRVM = Quelle("brvm", "BRVM", setOf("CI", "SN", "BF", "ML", "NE", "TG", "BJ", "GW"), "https://www.brvm.org/en/capitalisations/0", false, true)
    val UGANDA = Quelle("use", "Uganda Securities Exchange", setOf("UG"), "https://www.use.or.ug/api/delayed-data", false, false)
    val ALLE = listOf(COLOMBO, KARATSCHI, CASABLANCA, BRVM, UGANDA)

    // Dhaka and Chittagong: one fetch per company page, amount in millions of taka
    const val DHAKA_NAME = "Dhaka Stock Exchange"
    const val CHITTAGONG_NAME = "Chittagong Stock Exchange"
    fun dhakaUrl(kuerzel: String) = "https://www.dse.com.bd/company/" + kuerzel
    fun chittagongUrl(kuerzel: String) = "https://www.cse.com.bd/company/companydetails/" + kuerzel
    const val WAEHRUNG_BD = "BDT"

    fun sourceFor(a2: String): Quelle? = ALLE.firstOrNull { a2 in it.laender }

    // All sources of a country, also those with several fetches (BoersenfeedsMehr); Vietnam has three exchanges
    fun sourcesBelongingTo(a2: String): List<Quelle> = (ALLE + BoersenfeedsMehr.ALLE).filter { a2 in it.laender }

    // Candidate and listing match: the candidate's id equals the listing's symbol ("ZSE:HT"), otherwise same name
    fun fitsTo(kennung: String, kandidatName: String, n: Notierung): Boolean =
        (kennung.isNotBlank() && kennung == n.symbol) || namesMatch(kandidatName, n.name)

    private val json = Json { ignoreUnknownKeys = true }

    private fun numberFrom(s: String): Double? = s.trim().replace(Regex("[\\s\\u00a0,]"), "").toDoubleOrNull()

    // Colombo: {"reqTradeSummery":[{"name":"ABANS ELECTRICALS PLC","symbol":"ABAN.N0000","price":1011.25,"marketCap":5.1680538E9,...}]}.
    // Ordinary shares only (.N0000), the suffix .X0000 stands for non-voting shares.
    fun colombo(text: String): List<Notierung> = runCatching {
        json.parseToJsonElement(text).jsonObject["reqTradeSummery"]!!.jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val sym = o["symbol"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val v = o["marketCap"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            if (!sym.endsWith(".N0000") || v <= 0) return@mapNotNull null
            Notierung(o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null, sym, v, "LKR", "LK")
        }
    }.getOrDefault(emptyList())

    // Karachi: table #screenerTable, per row <a class="tbl__symbol" ... data-title="Firmenname"> and then the cell of the
    // market cap with data-order in rupees (4th cell of the row). Subscription rights "(Right)" are dropped.
    fun karachi(html: String): List<Notierung> {
        val aus = ArrayList<Notierung>()
        for (zeile in html.substringAfter("<tbody", "").split("<tr>").drop(1)) {
            val m = Regex("""class="tbl__symbol"[^>]*data-title="([^"]*)"[^>]*><strong>([^<]*)</strong>""").find(zeile) ?: continue
            val name = m.groupValues[1]
            if (name.contains("(Right)", ignoreCase = true)) continue
            val zellen = Regex("""<td[^>]*data-order="([^"]*)"""").findAll(zeile).map { it.groupValues[1] }.toList()
            // Cells with data-order: symbol, market cap, price, ... (sector and trading venue have none)
            val v = zellen.getOrNull(1)?.toDoubleOrNull() ?: continue
            if (v > 0) aus += Notierung(name, m.groupValues[2], v, "PKR", "PK")
        }
        return aus
    }

    private val CASA_BRANCHEN = listOf(
        "BANKEN" to "bank", "VERSICHERUNG" to "insur", "BERGBAU" to "min", "TELEKOM" to "telecom", "BAU" to "build|construction|cement",
        "OEL_GAS" to "oil|gas|energy|distribut", "IMMOBILIEN" to "real estate|property", "NAHRUNG" to "food|beverage|agri",
        "PHARMA" to "pharma|health", "SOFTWARE" to "software|information|technolog", "VERKEHR" to "transport|logist|airline",
    )

    private fun sectorFrom(text: String): String {
        val t = text.lowercase()
        return CASA_BRANCHEN.firstOrNull { (_, rx) -> Regex(rx).containsMatchIn(t) }?.first.orEmpty()
    }

    // Casablanca: in the HTML a <script type="application/json" data-drupal-selector="drupal-settings-json"> with
    // boursenova.capitalisation.palmares[{label:{fr},sector:{en},cap}] (amount in dirham).
    fun casablanca(html: String): List<Notierung> = runCatching {
        val s = html.substringAfter("data-drupal-selector=\"drupal-settings-json\">").substringBefore("</script>")
        json.parseToJsonElement(s).jsonObject["boursenova"]!!.jsonObject["capitalisation"]!!.jsonObject["palmares"]!!.jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = o["label"]?.jsonObject?.get("fr")?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
            val v = o["cap"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            if (v <= 0) return@mapNotNull null
            Notierung(name, name, v, "MAD", "MA", sectorFrom(o["sector"]?.jsonObject?.get("en")?.jsonPrimitive?.contentOrNull.orEmpty()))
        }
    }.getOrDefault(emptyList())

    // BRVM: table with symbol, name, share count, price, floating cap, "Global capitalization" (FCFA, spaces as thousands separator).
    // The country follows from the last letter of the symbol (C Ivory Coast, B Benin, F Burkina Faso, M Mali, N Niger, S Senegal, T Togo).
    private val BRVM_LAND = mapOf('C' to "CI", 'B' to "BJ", 'F' to "BF", 'M' to "ML", 'N' to "NE", 'S' to "SN", 'T' to "TG")

    fun brvm(html: String): List<Notierung> {
        val aus = ArrayList<Notierung>()
        for (zeile in Regex("<tr><td>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(html)) {
            val z = Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll("<td>" + zeile.groupValues[1]).map { it.groupValues[1].replace(Regex("<[^>]+>"), "").trim() }.toList()
            if (z.size < 7) continue
            val land = BRVM_LAND[z[0].lastOrNull() ?: continue] ?: continue
            val v = numberFrom(z[5]) ?: continue
            if (v > 0) aus += Notierung(z[1].replace("&#039;", "'").replace("&amp;", "&"), z[0], v, "XOF", land)
        }
        return aus
    }

    // Uganda: [{"type":"EQUITY","stock":"AIRTEL UGANDA","price":188,"market_cap":7520000000000,...}], amount in shillings.
    fun uganda(text: String): List<Notierung> = runCatching {
        json.parseToJsonElement(text).jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            if (o["type"]?.jsonPrimitive?.contentOrNull != "EQUITY") return@mapNotNull null
            val name = o["stock"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val v = o["market_cap"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            if (v > 0) Notierung(name, name, v, "UGX", "UG") else null
        }
    }.getOrDefault(emptyList())

    // Dhaka: on the company page "Market cap" and in the following field "BDT 3,851.487 mn"; result in taka.
    fun dhaka(html: String): Double? =
        Regex("""Market cap</span></div><div[^>]*>\s*BDT\s*([0-9][0-9,]*(?:\.[0-9]+)?)\s*mn""").find(html)?.groupValues?.get(1)?.let { numberFrom(it) }?.times(1e6)?.takeIf { it > 0 }

    // Chittagong: table row "Market Capital in BDT (mn)" and the amount in the next cell; result in taka.
    fun chittagong(html: String): Double? =
        Regex("""Market Capital in BDT \(mn\)\s*</td>\s*<td[^>]*>\s*([0-9][0-9,]*(?:\.[0-9]+)?)""").find(html)?.groupValues?.get(1)?.let { numberFrom(it) }?.times(1e6)?.takeIf { it > 0 }

    // Company name for comparison: without accents, case, legal forms and filler words
    private val FUELL = setOf("plc", "limited", "ltd", "pcl", "company", "co", "the", "sa", "s", "a", "inc", "corporation", "corp", "group", "holdings", "holding", "de", "du", "des", "of", "and", "&", "cote", "d'ivoire", "ci", "senegal", "sn", "benin", "bf", "mali", "niger", "togo")

    // First words that alone do not designate a company
    private val GENERISCH = setOf("bank", "banque", "national", "international", "united", "first", "royal", "general", "central", "new", "south", "north", "east", "west", "african", "africa", "ceylon", "lanka", "commercial")

    fun stemOf(name: String): List<String> {
        val n = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD).replace(app.tryfolio.engine.Muster.re("\\p{M}+"), "").lowercase()
        return n.replace(Regex("[^a-z0-9& ]+"), " ").split(' ').filter { it.isNotBlank() && it !in FUELL }
    }

    // Same company: same words, or the first (at least four-letter) word equal and the second, if both have one,
    // also equal. "Dialog" matches "Dialog Axiata", "Commercial Bank of Ceylon" matches "Commercial Bank of Ceylon PLC".
    fun namesMatch(a: String, b: String): Boolean {
        val x = stemOf(a); val y = stemOf(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        if (x[0] != y[0] || x[0].length < 4) return false
        if (x.size == 1 || y.size == 1) return x[0] !in GENERISCH
        return x[1] == y[1]
    }

    // Display name: all-uppercase names get capitalized initials, single abbreviations up to four letters (ABB, NLB, INA) stay
    fun prettifyName(name: String): String =
        if (name == name.uppercase() && name.any { it.isLetter() } && !(name.length <= 4 && ' ' !in name)) name.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } else name

    // Cache as text: one line per listing, fields separated by tab
    fun persist(l: List<Notierung>): String = l.joinToString("\n") { listOf(it.name, it.symbol, it.wert.toLong().toString(), it.waehrung, it.land, it.branche).joinToString("\t") }

    fun loadFrom(text: String): List<Notierung> = text.lines().mapNotNull { z ->
        val f = z.split('\t'); if (f.size < 5) return@mapNotNull null
        Notierung(f[0], f[1], f[2].toDoubleOrNull() ?: return@mapNotNull null, f[3], f[4], f.getOrElse(5) { "" })
    }
}
