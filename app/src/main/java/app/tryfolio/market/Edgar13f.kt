package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// 13F filings of any filer at EDGAR [0.77]: search via the full-text search (form 13F-HR), the two
// latest filings from the list at data.sec.gov and the holdings table (infotable.xml) of the filing. All fetches
// go to *.sec.gov and carry the SEC identifier (SecInsider.kennung).
object Edgar13f {
    data class Melder(val name: String, val cik: String, val eingang: String)

    data class Meldung(val accession: String, val stichtag: String, val eingang: String)

    private val json = Json { ignoreUnknownKeys = true }

    // Hits of the full-text search for form 13F-HR in the period from ab to bis (YYYY-MM-DD).
    fun searchUrl(name: String, ab: String, bis: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + java.net.URLEncoder.encode("\"" + name.trim().replace("\"", "") + "\"", "UTF-8") +
            "&forms=13F-HR&dateRange=custom&startdt=$ab&enddt=$bis"

    private val CIK_ZUSATZ = Regex("\\s*\\(CIK\\s*\\d+\\)\\s*$")
    // Ticker of the company's own stock after the name: "RENAISSANCERE HOLDINGS LTD  (RNR, RNR-PF)"
    private val KUERZEL_ZUSATZ = Regex("\\s{2,}\\([A-Z0-9][A-Z0-9, .\\-]*\\)\\s*$")

    // One hit per filer (CIK), in the order of the search; the name without the suffix „(CIK …)“.
    private val KURZFORMEN = mapOf(
        "LLC" to "LLC", "LP" to "LP", "LLP" to "LLP", "PLC" to "plc", "INC" to "Inc", "INC." to "Inc.", "LTD" to "Ltd", "LTD." to "Ltd.",
        "CO" to "Co", "CO." to "Co.", "CORP" to "Corp", "CORP." to "Corp.", "SA" to "SA", "AG" to "AG", "NV" to "NV", "SE" to "SE",
        "II" to "II", "III" to "III", "IV" to "IV", "USA" to "USA", "US" to "US", "UK" to "UK", "OF" to "of", "AND" to "and", "THE" to "The",
        "JPMORGAN" to "JPMorgan", "BLACKROCK" to "BlackRock", "UBS" to "UBS", "AQR" to "AQR", "ING" to "ING", "AXA" to "AXA", "ST" to "St", "ST." to "St.",
    )
    private const val VOKALE = "AEIOUY"

    // EDGAR carries many names only in capital letters: "RENAISSANCE TECHNOLOGIES LLC" becomes "Renaissance Technologies LLC".
    // Names with lower-case letters stay as they are.
    fun isReadable(name: String): String {
        if (name.any { it.isLowerCase() }) return name
        return name.split(' ').filter { it.isNotEmpty() }.mapIndexed { i, w ->
            val kurz = KURZFORMEN[w.trimEnd(',')]
            when {
                kurz != null -> (if (i == 0 && kurz[0].isLowerCase()) kurz.replaceFirstChar { it.uppercase() } else kurz) + w.drop(w.trimEnd(',').length)
                w.length <= 1 || w.any { it.isDigit() } || w.contains('&') -> w
                // Abbreviations without a vowel stay in capitals: FMR, HSBC, BNP
                w.trimEnd(',', '.').let { k -> k.all { it.isLetter() } && k.none { it in VOKALE } } -> w
                else -> w.split('-').joinToString("-") { t -> t.lowercase().replaceFirstChar { it.uppercase() } }
            }
        }.joinToString(" ")
    }

    // wort: search word; filers whose name contains it are placed first (the full-text search also finds filings that only mention it)
    fun matchFor(suchJson: String, hoechstens: Int = 12, wort: String = ""): List<Melder> = runCatching {
        val hits = json.parseToJsonElement(suchJson).jsonObject["hits"]!!.jsonObject["hits"]!!.jsonArray
        val aus = LinkedHashMap<String, Melder>()
        for (h in hits) {
            val q = h.jsonObject["_source"]?.jsonObject ?: continue
            val cik = q["ciks"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.trimStart('0').orEmpty()
            val anzeige = q["display_names"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content.orEmpty()
            if (cik.isEmpty() || anzeige.isBlank()) continue
            val eingang = q["file_date"]?.jsonPrimitive?.content.orEmpty()
            val alt = aus[cik]
            if (alt == null || eingang > alt.eingang) aus[cik] = Melder(isReadable(anzeige.replace(CIK_ZUSATZ, "").replace(KUERZEL_ZUSATZ, "").trim()), cik, eingang)
        }
        val w = wort.trim()
        aus.values.sortedByDescending { w.isNotEmpty() && it.name.contains(w, ignoreCase = true) }.take(hoechstens)
    }.getOrDefault(emptyList())

    // 13F-HR (without amendments) from the list of filings, newest reference date first.
    fun messagesOf(submissionsJson: String): List<Meldung> = runCatching {
        val r = json.parseToJsonElement(submissionsJson).jsonObject["filings"]!!.jsonObject["recent"]!!.jsonObject
        fun listOfItems(n: String) = (r[n] as JsonArray).map { (it as JsonPrimitive).content }
        val form = listOfItems("form")
        val nummer = listOfItems("accessionNumber")
        val stichtag = listOfItems("reportDate")
        val eingang = listOfItems("filingDate")
        form.indices.filter { form[it] == "13F-HR" }.map { Meldung(nummer[it], stichtag[it], eingang[it]) }
            .sortedWith(compareByDescending<Meldung> { it.stichtag }.thenByDescending { it.eingang })
    }.getOrDefault(emptyList())

    // [0.88 wave 1] Amendments (13F-HR/A) from the list of filings. The type of amendment is not in the list but in the
    // main document (amendmentType). NEW HOLDINGS adds positions that were missing in the first filing (for instance after confidential
    // treatment ended), RESTATEMENT replaces the whole filing (the table is not evaluated here).
    fun amendments(submissionsJson: String): List<Meldung> = runCatching {
        val r = json.parseToJsonElement(submissionsJson).jsonObject["filings"]!!.jsonObject["recent"]!!.jsonObject
        fun listOfItems(n: String) = (r[n] as JsonArray).map { (it as JsonPrimitive).content }
        val form = listOfItems("form")
        val nummer = listOfItems("accessionNumber")
        val stichtag = listOfItems("reportDate")
        val eingang = listOfItems("filingDate")
        form.indices.filter { form[it] == "13F-HR/A" }.map { Meldung(nummer[it], stichtag[it], eingang[it]) }
            .sortedWith(compareBy<Meldung> { it.eingang }.thenBy { it.accession })
    }.getOrDefault(emptyList())

    // Type of amendment from the main document (primary_doc.xml): "NEW HOLDINGS", "RESTATEMENT" or empty.
    fun amendmentType(primaryDocXml: String): String = fieldOf(primaryDocXml, "amendmentType").uppercase()

    // Positions of the amendment added to those of the first filing: summed per CUSIP and type, new keys marked as reported
    // later, largest first.
    fun withAmendment(basis: List<Investoren.Position>, nachtrag: List<Investoren.Position>): List<Investoren.Position> {
        val aus = LinkedHashMap<String, Investoren.Position>()
        basis.forEach { aus[it.cusip + it.art] = it }
        for (p in nachtrag) {
            val k = p.cusip + p.art
            val alt = aus[k]
            aus[k] = if (alt == null) p.copy(nachgemeldet = true) else alt.copy(wert = alt.wert + p.wert, stueck = alt.stueck + p.stueck)
        }
        return aus.values.sortedByDescending { it.wert }
    }

    fun name(submissionsJson: String): String? = runCatching {
        (json.parseToJsonElement(submissionsJson) as JsonObject)["name"]!!.jsonPrimitive.content.takeIf { it.isNotBlank() }
    }.getOrNull()

    // Holdings table of the filing in the directory (index.json): the XML file that is not the cover file.
    fun tableFileName(indexJson: String): String? {
        val dateien = Regex("\"name\"\\s*:\\s*\"([^\"]+\\.xml)\"").findAllSparingly(indexJson).map { it.groupValues[1] }
            .filter { !it.contains("primary_doc", true) && !it.contains("index", true) }.toList()
        return dateien.firstOrNull { it.contains("info", true) || it.contains("table", true) } ?: dateien.firstOrNull()
    }

    private fun fieldOf(x: String, tag: String): String =
        // With some filers the names are in CDATA
        Regex("<(?:\\w+:)?$tag>\\s*(?:<!\\[CDATA\\[)?\\s*([^<]*?)\\s*(?:\\]\\]>)?\\s*</(?:\\w+:)?$tag>").find(x)?.groupValues?.get(1)?.trim().orEmpty()

    private fun text(s: String) = s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    // Positions of the table, combined per CUSIP and type. Up to the reference date 2022-09-30 the value is in thousands of
    // dollars, afterwards in dollars. kuerzel maps a CUSIP to a ticker (null: no certain mapping).
    fun copyPositions(xml: String, stichtag: String, kuerzel: (String) -> String?): List<Investoren.Position> {
        val faktor = if (stichtag.isNotBlank() && stichtag <= "2022-09-30") 1000.0 else 1.0
        val aus = LinkedHashMap<String, Investoren.Position>()
        for (m in Regex("<(?:\\w+:)?infoTable>(.*?)</(?:\\w+:)?infoTable>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml)) {
            val z = m.groupValues[1]
            val cusip = fieldOf(z, "cusip").uppercase()
            val wert = (fieldOf(z, "value").toDoubleOrNull() ?: continue) * faktor
            val stueck = fieldOf(z, "sshPrnamt").toDoubleOrNull() ?: 0.0
            val einheit = fieldOf(z, "sshPrnamtType")
            val pc = fieldOf(z, "putCall").lowercase()
            val art = when { pc == "call" -> "call"; pc == "put" -> "put"; einheit.equals("PRN", true) -> "anleihe"; else -> "aktie" }
            val name = text(fieldOf(z, "nameOfIssuer"))
            if (cusip.isEmpty() || name.isEmpty() || wert <= 0) continue
            val schluessel = cusip + art
            val alt = aus[schluessel]
            aus[schluessel] = if (alt == null) Investoren.Position(name, kuerzel(cusip), cusip, wert, stueck, art)
            else alt.copy(wert = alt.wert + wert, stueck = alt.stueck + stueck)
        }
        return aus.values.sortedByDescending { it.wert }
    }

    fun quarterOf(stichtag: String, eingang: String, positionen: List<Investoren.Position>): Investoren.Quartal =
        Investoren.Quartal(stichtag, eingang, positionen.filter { it.art == "aktie" || it.art == "anleihe" }.sumOf { it.wert }, positionen)

    // A separate limit per investor when capping the positions (otherwise Investoren.KAPPUNG applies). The same rule is in
    // tools/sec/investoren_holen.py; both paths must deliver the same numbers (test with a sample filing).
    private val KAPPUNG_JE_ID = mapOf("dalio" to 50)

    // Investors whose entry is never overwritten (last filing long ago, note in the text of the file).
    val GESCHUETZT = setOf("scion")

    fun positionCap(id: String): Int = KAPPUNG_JE_ID[id] ?: Investoren.KAPPUNG

    private fun median(xs: List<Double>): Double? = xs.sorted().let { if (it.isEmpty()) null else it[it.size / 2] }

    // Some filers still enter the value in thousands of dollars although dollars have applied since 2022. Detected by the price per unit
    // compared with the previous quarter's list (referenz), with fewer than three common CUSIPs against 1 dollar. 1000: values are in thousands.
    fun scaleFor(voll: List<Investoren.Position>, referenz: List<Investoren.Position>): Double {
        val alt = referenz.filter { it.art == "aktie" && it.stueck > 0 && it.wert > 0 }.associate { it.cusip to it.wert / it.stueck }
        val quoten = voll.filter { it.art == "aktie" && it.stueck > 0 && it.cusip in alt }.map { it.wert / it.stueck / alt.getValue(it.cusip) }
        val m = if (quoten.size >= 3) median(quoten) else null
        if (m == null) {
            val kurse = median(voll.filter { it.art == "aktie" && it.stueck > 0 }.map { it.wert / it.stueck })
            return if (kurse != null && kurse < 1.0) 1000.0 else 1.0
        }
        return if (m < 0.05) 1000.0 else 1.0
    }

    // Holdings table of a filing: positions per CUSIP and type, converted for thousand-dollar values (skala).
    fun tableOf(xml: String, stichtag: String, kuerzel: (String) -> String?, referenz: List<Investoren.Position> = emptyList()): List<Investoren.Position> {
        val voll = copyPositions(xml, stichtag, kuerzel)
        val f = if (stichtag > "2022-09-30") scaleFor(voll, referenz) else 1.0
        return if (f == 1.0) voll else voll.map { it.copy(wert = it.wert * f) }
    }

    // Quarter of a filing: total from the whole table, the grenze largest positions are stored.
    fun cappedQuarter(stichtag: String, eingang: String, voll: List<Investoren.Position>, grenze: Int): Investoren.Quartal =
        Investoren.Quartal(stichtag, eingang, voll.filter { it.art == "aktie" || it.art == "anleihe" }.sumOf { it.wert }, voll.take(grenze))

    // Identifier of a searched filer in the app; the number is the CIK.
    fun id(cik: String) = "x" + cik.trimStart('0')

    fun investor(name: String, cik: String, quartale: List<Investoren.Quartal>): Investoren.Investor =
        Investoren.Investor(id(cik), name, name, cik.padStart(10, '0'), "", "", quartale)

    // Names stored earlier in capital letters become readable on reading
    fun readFrom(text: String): List<Investoren.Investor> = Investoren.readFrom(text).map { it.copy(name = isReadable(it.name), firma = isReadable(it.firma)) }

    fun writeOut(liste: List<Investoren.Investor>): String =
        json.encodeToString(Investoren.Datei.serializer(), Investoren.Datei("", liste))
}
