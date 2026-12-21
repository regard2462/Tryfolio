package app.tryfolio.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Complete holdings lists of European ETFs directly from the provider (iShares, SPDR, Invesco, Amundi). Pure computation without network:
// read the mapping ISIN to the provider's identifier, build addresses, bring responses into the same form as the N-PORT filing
// (NportBestand.Ergebnis), so that names, tickers and prices of the heatmap go the same way. The fetch is in
// market/EtfAnbieterAbruf.kt.
object EtfAnbieterBestand {

    // kennung: key for storage and locks; quelle: name in the source appendix with author; seite: provider's home page
    enum class Anbieter(val kennung: String, val anzeige: String, val quelle: String, val seite: String) {
        ISHARES("ishares", "iShares", "iShares (© BlackRock)", "https://www.ishares.com"),
        SPDR("spdr", "SPDR ETFs", "SPDR ETFs (© State Street Investment Management)", "https://www.ssga.com"),
        INVESCO("invesco", "Invesco", "Invesco (© Invesco)", "https://www.invesco.com"),
        AMUNDI("amundi", "Amundi ETF", "Amundi ETF (© Amundi)", "https://www.amundietf.de"),
    }

    // Where the heatmap's positions come from: from the provider itself or as an approximation via the US twin (EtfZwillinge)
    class Herkunft(val anbieter: Anbieter?, val zwilling: EtfZwillinge.Zwilling?)

    // Holdings of a provider; stand: day of the list (JJJJ-MM-TT), positionen in percent of the fund
    class Bestand(val anbieter: Anbieter, val fonds: String, val stand: String, val positionen: List<NportBestand.Position>) {
        fun resultOf(): NportBestand.Ergebnis = NportBestand.Ergebnis(fonds, "", stand, positionen)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ISIN = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")

    fun looksLikeIsin(s: String?): Boolean = s != null && ISIN.matches(s)

    // Provider by catalog entry (anbieter) or start of the fund name; null for all others
    fun recognize(fondsName: String, anbieter: String = ""): Anbieter? {
        fun nach(t: String): Anbieter? {
            val s = t.trim().lowercase()
            return when {
                s.startsWith("ishares") -> Anbieter.ISHARES
                s.startsWith("spdr") || s.startsWith("state street") -> Anbieter.SPDR
                s.startsWith("invesco") -> Anbieter.INVESCO
                s.startsWith("amundi") || s.startsWith("lyxor") -> Anbieter.AMUNDI
                else -> null
            }
        }
        return nach(anbieter) ?: nach(fondsName)
    }

    // ---------------------------------------------------------------- Common

    private class Roh(val name: String, val isin: String, val anteil: Double, val aktie: Boolean = true)

    private val KLASSE = Regex("(?i)[-\\s]+(?:class|cl)[-\\s.]*([A-Z0-9])$")
    private val KLASSE_NACH_FORM = Regex("(?i)^(.*\\b(?:inc\\.?|corp\\.?|ltd\\.?|plc|co\\.?))[-\\s]+([A-Z])$")
    private val NENNWERT = Regex("(?i)\\s+(?:(?:USD|EUR|GBP|CHF|JPY|CAD|AUD|HKD|SEK|NOK|DKK|SGD|CNY|PLN|ILS)\\s?\\d[\\d.,]*|(?:USD|EUR|GBP|CHF|JPY|CAD|AUD|HKD|SEK|NOK|DKK|SGD|CNY|PLN|ILS)\\s+NPV|NPV)$")

    // Name without par value suffix ("USD0.001", "NPV") and without share class at the end; the share class is in the title ("Class A")
    internal fun splitNames(roh: String): Pair<String, String> {
        var n = roh.trim().replace(Regex("\\s+"), " ")
        var vorher: String
        do { vorher = n; n = n.replace(NENNWERT, "").trim().trimEnd('-', ' ') } while (n != vorher)
        KLASSE.find(n)?.let { return n.substring(0, it.range.first).trim() to "Class " + it.groupValues[1].uppercase() }
        KLASSE_NACH_FORM.find(n)?.let { return it.groupValues[1].trim() to "Class " + it.groupValues[2].uppercase() }
        return n to ""
    }

    // Positions with a valid ISIN and weight; without a stock majority (fewer than two stocks, under 50 percent of the fund or a
    // list of bonds) no holdings, so that the caller switches to the next way.
    private fun buildFrom(anbieter: Anbieter, fonds: String, stand: String, roh: List<Roh>): Bestand? {
        val positionen = roh.filter { it.anteil.isFinite() && it.anteil > 0.0 && looksLikeIsin(it.isin) }.map { r ->
            val (name, titel) = splitNames(r.name)
            NportBestand.Position(name.ifBlank { r.name.trim() }, titel, r.isin, "", r.anteil, if (r.aktie) "EC" else "X", 0.0)
        }
        val aktien = positionen.filter { it.art == "EC" }
        if (aktien.size < 2 || aktien.sumOf { it.anteil } < 50.0) return null
        if (NportBestand.isBondList(aktien.sortedByDescending { it.anteil }.take(40).map { it.name })) return null
        return Bestand(anbieter, fonds, stand, positionen)
    }

    private val MONATE = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    // Day as JJJJ-MM-TT from "20261127", "2026-11-27", "26-Nov-2026" or "27/Nov/2026"; empty if unreadable
    fun asOfDay(roh: String?): String {
        val s = roh?.trim().orEmpty()
        Regex("^(\\d{4})-?(\\d{2})-?(\\d{2})").find(s)?.let { return "${it.groupValues[1]}-${it.groupValues[2]}-${it.groupValues[3]}" }
        Regex("^(\\d{1,2})[-/ .]([A-Za-z]{3})[A-Za-z]*[-/ .](\\d{4})$").find(s)?.let { m ->
            val monat = MONATE.indexOf(m.groupValues[2].lowercase()) + 1
            if (monat > 0) return "%s-%02d-%02d".format(m.groupValues[3], monat, m.groupValues[1].toInt())
        }
        return ""
    }

    private fun JsonObject.listOfItems(k: String): JsonArray? = this[k]?.let { it as? JsonObject }?.get("value") as? JsonArray

    private fun JsonArray.text(i: Int): String? = (getOrNull(i) as? JsonPrimitive)?.contentOrNull
    private fun JsonArray.numberFrom(i: Int): Double? = (getOrNull(i) as? JsonPrimitive)?.doubleOrNull

    // ---------------------------------------------------------------- iShares

    // Page of the product finder: "uk" (funds with ISIN in the British offering) or "de" (also German funds)
    const val ISHARES_UK = "uk"
    const val ISHARES_DE = "de"

    fun isharesMapUrl(seite: String): String =
        if (seite == ISHARES_DE) "https://www.ishares.com/varnish-api/blk-product-screener-server/api/v1/product-screener/product-data?country=de&language=de&siteName=de-ishares-v2&userType=individual"
        else "https://www.ishares.com/varnish-api/blk-product-screener-server/api/v1/product-screener/product-data?country=gb&language=en&siteName=ishares-uk&userType=individual"

    // Response of the product finder: object whose keys are the fund's identifier, with the ISIN in the entry. Return value ISIN to identifier.
    fun isharesIdMap(antwort: String): Map<String, String> = runCatching {
        val aus = HashMap<String, String>()
        for ((id, v) in json.parseToJsonElement(antwort).jsonObject) {
            val isin = (v as? JsonObject)?.get("isin")?.jsonPrimitive?.contentOrNull
            if (looksLikeIsin(isin) && id.all { it.isDigit() }) aus.putIfAbsent(isin!!, id)
        }
        aus
    }.getOrDefault(emptyMap())

    fun isharesUrl(id: String, seite: String): String {
        val teil = if (seite == ISHARES_DE) "locale=de_DE&portfolioId=$id&targetSite=de-ishares-v2" else "locale=en_GB&portfolioId=$id&targetSite=ishares-uk"
        return "https://www.ishares.com/varnish-api/uk-retail01-product-data/product-data/api/v2/get-product-data?appSubType=ISHARES&appType=PRODUCT_PAGE&component=holdings.all&$teil&userType=individual&excludeContent=true"
    }

    // Column-oriented response (dataPointsByNameMap): per column a list under "value", weight in percent. Asset classes are
    // named differently by language ("Equity", "Aktien"), so the position with ISIN and weight counts; cash, futures and
    // currencies have no ISIN.
    fun parseIshares(antwort: String): Bestand? = runCatching {
        val w = json.parseToJsonElement(antwort).jsonObject
        val dp = w["componentsByNameMap"]!!.jsonObject["holdings"]!!.jsonObject["containersByNameMap"]!!.jsonObject["all"]!!.jsonObject["dataPointsByNameMap"]!!.jsonObject
        val isin = dp.listOfItems("isin") ?: return null
        val name = dp.listOfItems("issueName") ?: return null
        val anteil = dp.listOfItems("holdingPercent") ?: return null
        val klasse = dp.listOfItems("assetClass")
        val stand = asOfDay((dp["asOfDate"] as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull)
        val roh = (0 until isin.size).mapNotNull { i ->
            val k = klasse?.text(i).orEmpty().lowercase()
            val anleihe = k.contains("fixed") || k.contains("bond") || k.contains("anleihe") || k.contains("festverz")
            Roh(name.text(i).orEmpty(), isin.text(i).orEmpty(), anteil.numberFrom(i) ?: return@mapNotNull null, !anleihe)
        }
        buildFrom(Anbieter.ISHARES, w["fundName"]?.jsonPrimitive?.contentOrNull.orEmpty(), stand, roh)
    }.getOrNull()

    // ---------------------------------------------------------------- SPDR

    const val SPDR_KARTE_ADRESSE = "https://www.ssga.com/bin/v1/ssmp/fund/fundfinder?country=de&language=de&role=intermediary&product=etfs&ui=fund-finder"

    private val SPDR_KUERZEL = Regex("^[a-z0-9]{2,8}-[a-z]{2}$")
    private val ISIN_IM_TEXT = Regex("\\b[A-Z]{2}[A-Z0-9]{9}[0-9]\\b")

    // Fund finder: list data.funds.etfs.datas, ISIN is under keywords, the ticker with exchange code at the end of the fund's address
    // ("...-sppw-gy"). Return value ISIN to ticker ("sppw-gy").
    fun spdrMap(antwort: String): Map<String, String> = runCatching {
        val liste = json.parseToJsonElement(antwort).jsonObject["data"]!!.jsonObject["funds"]!!.jsonObject["etfs"]!!.jsonObject["datas"]!!.jsonArray
        val aus = HashMap<String, String>()
        for (f in liste) {
            val o = f as? JsonObject ?: continue
            val pfad = o["fundUri"]?.jsonPrimitive?.contentOrNull?.substringAfterLast('/')?.substringBefore('?').orEmpty()
            val teile = pfad.split('-')
            if (teile.size < 3) continue
            val kuerzel = teile.takeLast(2).joinToString("-")
            if (!SPDR_KUERZEL.matches(kuerzel)) continue
            val isin = ISIN_IM_TEXT.find(o["keywords"]?.jsonPrimitive?.contentOrNull.orEmpty())?.value ?: continue
            aus.putIfAbsent(isin, kuerzel)
        }
        aus
    }.getOrDefault(emptyMap())

    fun spdrUrl(kuerzel: String): String =
        "https://www.ssga.com/library-content/products/fund-data/etfs/emea/holdings-daily-emea-en-$kuerzel.xlsx"

    private const val XML_MAX = 40_000_000

    private fun zipEntries(daten: ByteArray, namen: Set<String>): Map<String, String> {
        val aus = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(daten)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name !in namen) continue
                val out = ByteArrayOutputStream()
                val buf = ByteArray(65_536)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > XML_MAX) return emptyMap()
                }
                aus[e.name] = out.toByteArray().toString(Charsets.UTF_8)
                if (aus.size == namen.size) break
            }
        }
        return aus
    }

    // Excel file of the provider: header with "Fund Name:" and "Holdings As Of:", then the header row with ISIN, Security Name and
    // Percent of Fund, below it the positions; cash rows carry no ISIN, the last row is a note.
    fun parseSpdr(xlsx: ByteArray): Bestand? = runCatching {
        val teile = zipEntries(xlsx, setOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml"))
        val texte = GdpNowAtlanta.textsOf(teile["xl/sharedStrings.xml"] ?: return null)
        val zeilen = GdpNowAtlanta.linesFor(teile["xl/worksheets/sheet1.xml"] ?: return null, texte)
        var fonds = ""
        var stand = ""
        var kopf = -1
        for ((i, z) in zeilen.withIndex()) {
            when (z[0]) {
                "Fund Name:" -> fonds = z[1].orEmpty()
                "Holdings As Of:" -> stand = asOfDay(z[1])
                "ISIN" -> if (z.values.any { it == "Percent of Fund" }) { kopf = i; break }
            }
        }
        if (kopf < 0) return null
        val k = zeilen[kopf]
        val spIsin = k.entries.firstOrNull { it.value == "ISIN" }?.key ?: return null
        val spName = k.entries.firstOrNull { it.value == "Security Name" }?.key ?: return null
        val spAnteil = k.entries.firstOrNull { it.value == "Percent of Fund" }?.key ?: return null
        val roh = zeilen.drop(kopf + 1).mapNotNull { z ->
            val isin = z[spIsin] ?: return@mapNotNull null
            Roh(z[spName].orEmpty(), isin, z[spAnteil]?.toDoubleOrNull() ?: return@mapNotNull null)
        }
        buildFrom(Anbieter.SPDR, fonds, stand, roh)
    }.getOrNull()

    // ---------------------------------------------------------------- Invesco

    fun invescoUrl(isin: String): String =
        "https://dng-api.invesco.com/cache/v1/accounts/en_GB/shareclasses/$isin/holdings/index?idType=isin&loadType=initial"

    // Invesco funds that replicate their index via a swap. The interface response has no field on replication, so
    // the fund name ("Swap", "Synthetic") and this list of known swap funds (ISIN) count.
    private val INVESCO_SWAP_ISIN = setOf("IE00B3YCGJ38")

    fun isInvescoSynthetic(isin: String, fondsName: String): Boolean {
        val n = fondsName.lowercase()
        return isin in INVESCO_SWAP_ISIN || n.contains("swap") || n.contains("synthetic") || n.contains("synthetisch")
    }

    // [3011] Index replication per the provider data: true physical, false swap, null without a documented statement. A swap shows in the
    // fund name or in Invesco's swap list. Physical only applies if the provider delivers a real holdings list of the fund (swap funds
    // only name the substitute portfolio or the index list, see parseInvesco and isAmundiPhysical). Without a list the field stays empty.
    fun isPhysicalReplication(fondsName: String, isin: String, anbieter: Anbieter?, listeVomAnbieter: Boolean): Boolean? {
        val n = fondsName.lowercase()
        if (n.contains("swap") || n.contains("synthetic") || n.contains("synthetisch")) return false
        if (anbieter == Anbieter.INVESCO && isin in INVESCO_SWAP_ISIN) return false
        return if (anbieter != null && listeVomAnbieter) true else null
    }

    // A physical fund reports its holdings with a total of about 100 percent. If the total is clearly above, it is the index list or
    // the substitute portfolio of a swap fund and not the holdings.
    private const val INVESCO_SUMME_MAX = 101.0

    // Response: effectiveDate and holdings (name, isin, weight in percent); the row for cash and derivatives has no ISIN.
    fun parseInvesco(antwort: String): Bestand? = runCatching {
        val w = json.parseToJsonElement(antwort).jsonObject
        val roh = w["holdings"]!!.jsonArray.mapNotNull { h ->
            val o = h as? JsonObject ?: return@mapNotNull null
            Roh(o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["isin"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["weight"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null)
        }
        if (roh.sumOf { it.anteil } > INVESCO_SUMME_MAX) return null
        buildFrom(Anbieter.INVESCO, "", asOfDay(w["effectiveDate"]?.jsonPrimitive?.contentOrNull), roh)
    }.getOrNull()

    // ---------------------------------------------------------------- Amundi

    const val AMUNDI_ADRESSE = "https://www.amundietf.de/mapi/ProductAPI/getProductsData"

    fun amundiRequest(isin: String): String =
        "{\"productIds\":[\"$isin\"],\"characteristics\":[\"REPLICATION_METHODOLOGY\"]," +
            "\"composition\":{\"compositionFields\":[\"date\",\"type\",\"isin\",\"name\",\"weight\"]}," +
            "\"context\":{\"countryCode\":\"DEU\",\"languageCode\":\"de\",\"userProfileName\":\"RETAIL\",\"domainName\":\"www.amundietf.de\"}}"

    // Only physically replicating funds: for swap ETFs the list names the substitute portfolio and not the index. If the statement is missing
    // or unclear, the fund counts as not physical.
    internal fun isAmundiPhysical(methode: String?): Boolean {
        val m = methode?.lowercase().orEmpty()
        return m.isNotBlank() && (m.contains("direct") || m.contains("physical")) && !m.contains("swap") && !m.contains("indirect")
    }

    // Weights are fractions (0,0613 for 6.13 percent); stocks are EQUITY_*, PREFERENCE_SHARES and DEPOSITORY_RECEIPT
    fun parseAmundi(antwort: String): Bestand? = runCatching {
        val produkt = json.parseToJsonElement(antwort).jsonObject["products"]!!.jsonArray[0].jsonObject
        if (!isAmundiPhysical(produkt["characteristics"]?.jsonObject?.get("REPLICATION_METHODOLOGY")?.jsonPrimitive?.contentOrNull)) return null
        val daten = produkt["composition"]!!.jsonObject["compositionData"]!!.jsonArray
        var stand = ""
        val roh = daten.mapNotNull { d ->
            val c = d.jsonObject["compositionCharacteristics"]?.jsonObject ?: return@mapNotNull null
            if (stand.isEmpty()) stand = asOfDay(c["date"]?.jsonPrimitive?.contentOrNull)
            val art = c["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val aktie = art.startsWith("EQUITY") || art == "PREFERENCE_SHARES" || art == "DEPOSITORY_RECEIPT"
            val gewicht = (c["weight"]?.jsonPrimitive?.doubleOrNull ?: d.jsonObject["weight"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null) * 100.0
            Roh(c["name"]?.jsonPrimitive?.contentOrNull.orEmpty(), c["isin"]?.jsonPrimitive?.contentOrNull.orEmpty(), gewicht, aktie)
        }
        buildFrom(Anbieter.AMUNDI, "", stand, roh)
    }.getOrNull()

    // ---------------------------------------------------------------- Mappings in storage

    // ISIN to the provider's identifier as text (one line per fund: ISIN, tab, identifier)
    fun mapToText(karte: Map<String, String>): String = karte.entries.sortedBy { it.key }.joinToString("\n") { it.key + "\t" + it.value }

    fun mapFromText(text: String): Map<String, String> {
        val aus = HashMap<String, String>()
        for (z in text.lineSequence()) {
            val t = z.split('\t')
            if (t.size == 2 && looksLikeIsin(t[0]) && t[1].isNotBlank()) aus[t[0]] = t[1]
        }
        return aus
    }
}
