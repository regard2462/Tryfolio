package app.tryfolio.market

import app.tryfolio.market.EuInsider.Geschaeft
import app.tryfolio.market.InsiderQuellen.Netz
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// Insider transactions of further European countries (since 5.91): Denmark (Finanstilsynet OAM, since 0.80), Finland,
// Iceland, Estonia, Latvia, Lithuania (links only), Czech Republic (ČNB OAM), Luxembourg (LuxSE OAM), Italy (1Info), Cyprus (CSE
// Public OAM) and Hungary (MNB). The app only fetches the filings of the stock currently
// open, on the device and for personal use; none of it is in the program. The filings
// are mostly the EU-wide standard form as PDF or text, read by MarFormular. Fetches are throttled and limited per
// opening. From the MNB the app only fetches the result list; the user opens the filings with their PDFs
// themselves (mnbFilings).
object InsiderEuropa {
    // Countries of these sources and the Yahoo suffixes of their exchanges.
    val LAENDER = listOf("DK", "FI", "IS", "EE", "LV", "LT", "CZ", "LU", "IT", "CY", "HU", "NO", "BE")

    private val ENDUNG = mapOf(
        ".CO" to "DK", ".HE" to "FI", ".IC" to "IS", ".TL" to "EE", ".RG" to "LV", ".VS" to "LT", ".PR" to "CZ", ".MI" to "IT", ".BD" to "HU", ".OL" to "NO", ".BR" to "BE",
    )

    // Country and ticker on the home exchange by the Yahoo suffix, otherwise by the country of the ISIN (e.g. ArcelorMittal
    // in Amsterdam with a Luxembourg ISIN).
    fun exchangeOf(symbol: String, isin: String = ""): Pair<String, String>? {
        val s = symbol.uppercase()
        ENDUNG.entries.firstOrNull { s.endsWith(it.key) }?.let { return it.value to s.removeSuffix(it.key) }
        val land = isin.take(2).uppercase()
        if (isin.length == 12 && land in LAENDER) return land to s.substringBefore('.')
        return null
    }

    private const val PAUSE = 400L
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject.s(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()
    private fun JsonElement.jsonObjects(): List<JsonObject> = runCatching { jsonArray.map { it.jsonObject } }.getOrDefault(emptyList())
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    // Count fetches per opening; once the quota is used up, the app fetches the rest at the next opening.
    private class Kontingent(var rest: Int) {
        suspend fun <T> fetchRun(f: suspend () -> T?): T? {
            if (rest <= 0) return null
            rest--
            val r = f()
            kotlinx.coroutines.delay(PAUSE)
            return r
        }
    }

    // ------------------------------------------------------------ Company names

    private val RECHTSFORM = setOf("oyj", "oy", "abp", "ab", "a/s", "as", "asa", "hf", "plc", "sa", "se", "ag", "nv", "spa", "sia", "uab", "ou", "oü", "aktsiaselts",
        "ltd", "limited", "nyrt", "rt", "zrt", "public", "company", "co", "corporation", "corp", "inc", "holding", "holdings", "group", "grupp", "grupa", "the",
        "akcine", "akcinė", "bendrove", "bendrovė", "nyilvánosan", "működő", "részvénytársaság", "societa", "società", "per", "azioni", "pcl")

    // Distinctive words of a company name without legal form („Elisa Oyj“ and „Elisa“, „Eni S.p.A.“ and „ENI“).
    fun coreOf(name: String): List<String> = stripAccents(name).lowercase().replace(Regex("[’'`´‘]"), "").replace(app.tryfolio.engine.Muster.re("[^\\p{L}\\d/& ]"), " ")
        .split(' ').filter { it.length > 1 && it !in RECHTSFORM }

    // Letters without accents (ė to e, ä to a, ø to o, æ to ae), so that „Orsted“ and „Ørsted“ read the same
    fun stripAccents(s: String): String = java.text.Normalizer.normalize(
        s.replace("ø", "o").replace("Ø", "O").replace("æ", "ae").replace("Æ", "Ae").replace("ß", "ss"), java.text.Normalizer.Form.NFD,
    ).replace(app.tryfolio.engine.Muster.re("\\p{M}+"), "")

    // How well two company names match: 4 equal, 3 the shorter one is the beginning of the longer one, 2 all words
    // of the shorter one occur, 1 one long word plus an addition („AL Sydbank“ and „Sydbank“), 0 not.
    fun companyMatchScore(a: String, b: String): Int {
        val x = coreOf(a); val y = coreOf(b)
        if (x.isEmpty() || y.isEmpty()) return 0
        if (x == y) return 4
        val (k, l) = if (x.size <= y.size) x to y else y to x
        return when {
            l.take(k.size) == k -> 3
            k.size >= 2 && l.containsAll(k) -> 2
            k.size == 1 && l.size == 2 && k[0].length >= 6 && k[0] in l -> 1
            else -> 0
        }
    }

    fun isSameCompany(a: String, b: String): Boolean = companyMatchScore(a, b) >= 2

    // The best matching entry of a list of identifier and name: highest score, on a tie the name with the fewest
    // words. „Danske Bank“ thus hits DANSKE BANK A/S and not DANSKE ANDELSKASSERS BANK A/S, which comes first in the list.
    fun bestCompanyMatch(liste: List<Pair<String, String>>, firma: String): String? =
        liste.map { Triple(it.first, companyMatchScore(it.second, firma), coreOf(it.second).size) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenBy { it.third }).firstOrNull()?.first

    private fun searchKeyword(firma: String, code: String) = coreOf(firma).take(2).joinToString(" ").ifBlank { code }

    // ------------------------------------------------------------ Nasdaq Nordic and Baltic

    // Reader for Nasdaq Nordic and Baltic announcements (JSON); the fetch goes through NasdaqNordic.kt.

    data class NasdaqMeldung(val id: String, val tag: String, val firma: String, val titel: String, val kategorie: String, val link: String, val pdfs: List<String>,
        val zeit: String = "", val sprache: String = "")

    fun parseNasdaqNordic(text: String): List<NasdaqMeldung> = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        o["results"]?.jsonObject?.get("item")?.jsonObjects().orEmpty().mapNotNull { m ->
            val link = m.s("messageUrl").ifBlank { return@mapNotNull null }
            val pdfs = m["attachment"]?.jsonObjects().orEmpty().filter { it.s("mimetype").contains("pdf") }.map { it.s("attachmentUrl") }.filter { it.startsWith("https://") }
            NasdaqMeldung(m.s("disclosureId"), m.s("published").take(10), m.s("company"), m.s("headline"), m.s("cnsCategory"), link, pdfs, m.s("published"), m.s("language"))
        }
    }.getOrDefault(emptyList())

    // ------------------------------------------------------------ Czech Republic (ČNB, Centrální úložiště regulovaných informací)

    private const val CNB = "https://oam.cnb.cz"

    private fun cnbDate(iso: String) = iso.split('-').let { (j, m, t) -> "$t.$m.$j" }

    fun cnbListUrl(isin: String, emittent: String, von: String, bis: String) =
        "$CNB/xmlpserver/OAM_CNB_CZ/R1_RES.xdo?_xpf=&_xpt=1&_xdo=/OAM_CNB_CZ/R1_RES.xdo&par_emit=${enc(if (isin.isBlank()) "$emittent*" else "EMIT*")}&par_emit_ico=EMIT-ICO*" +
            "&par_emit_lei=EMIT-LEI*&par_osemit=OSEMIT*&par_typ_inf_csv=23&par_typ_zprav_csv=xx&par_ISIN=${enc(isin.ifBlank { "ISIN*" })}&par_datum_od=${cnbDate(von)}" +
            "&par_datum_do=${cnbDate(bis)}&par_oznam=OZNAM*&par_oznam_ico=OZNAM-ICO*&par_dattrans_od=1.8.2009&par_dattrans_do=1.1.4000&par_ses_id=0&par_count=all" +
            "&par_lang=cs&_xt=lay_R1&_xf=html&_xautorun=false"

    fun cnbDetailUrl(id: String) = "$CNB/xmlpserver/OAM_CNB_CZ/R2_FXX.xdo?_xpf=&_xpt=1&_xdo=/OAM_CNB_CZ/R2_FXX.xdo&par_obf_id=$id&par_lang=cs&_xt=lay_R2&_xf=html&_xmode=0"

    // Reports are generated in the background: the address redirects to a loading page whose status query delivers the
    // finished report after „Report Completed“.
    private suspend fun fetchCnbReport(netz: Netz, k: Kontingent, url: String): String? {
        val laden = k.fetchRun { netz.text(url, mapOf("Accept" to "text/html")) } ?: return null
        val status = Regex("var url = \"(/xmlpserver/servlet/xdo\\?[^\"]+)\"").find(laden)?.groupValues?.get(1) ?: return laden.takeIf { "Detail" in it || "Emitent" in it }
        val adresse = CNB + status
        repeat(20) {
            val r = k.fetchRun { netz.formOf(adresse, emptyList(), mapOf("Accept" to "text/html")) } ?: return null
            if (r.isNotBlank()) return k.fetchRun { netz.formOf(adresse, listOf("fromLoadingPage" to "true", "finalRequest" to "true"), mapOf("Accept" to "text/html")) }
            kotlinx.coroutines.delay(700)
        }
        return null
    }

    data class CnbZeile(val id: String, val emittent: String, val person: String, val tag: String, val art: String, val isin: String, val n: Double)

    // Rows of the result list: issuer / IČ, LEI, filer, date, type, ISIN, share count, detail.
    fun parseCnbList(html: String): List<CnbZeile> =
        Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAllSparingly(html).mapNotNull { r ->
            val roh = r.groupValues[1]
            val id = Regex("par_obf_id=([A-Z]?\\d+)").find(roh)?.groupValues?.get(1) ?: return@mapNotNull null
            val z = Regex("<td[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(roh)
                .map { InsiderQuellen.entitiesOf(it.groupValues[1].replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim() }.toList()
            if (z.size < 8) return@mapNotNull null
            CnbZeile(id, z[0].substringBefore(" / ").trim(), z[2], MarFormular.dateOf(z[3]), z[4], z[5], InsiderQuellen.numberFrom(z[6]) ?: 0.0)
        }.toList()

    // Detail page: label and value as cells; one transaction per „Popis finančního nástroje“.
    fun parseCnbDetail(html: String, id: String, link: String, code: String): List<Geschaeft> {
        val z = MarFormular.htmlToLines(html).flatMap { it.split('\t') }.map { it.trim() }.filter { it.isNotEmpty() }
        val bezeichnungen = setOf("Obchodní firma nebo název", "Identifikační číslo", "LEI", "Jméno, příjmení", "Funkce/postavení", "ID informace", "Datum přijetí", "Čas přijetí",
            "Osobní údaje", "Změna oznámení", "Detail transakce", "Popis finančního nástroje", "Identifikační kód", "Povaha transakce", "Další informace o povaze transakce",
            "Transakce", "Objem", "Jednotková cena", "Měna", "Souhrnný objem/Průměrná jednotková cena", "Datum uskutečnění transakce", "Místo transakce", "Další informace", "Odkazy")
        fun nach(label: String, ab: Int = 0, bis: Int = z.size): String {
            val i = (ab until bis).firstOrNull { z[it].equals(label, true) } ?: return ""
            return z.getOrNull(i + 1)?.takeIf { it !in bezeichnungen }.orEmpty()
        }
        val emittent = nach("Obchodní firma nebo název")
        val person = nach("Jméno, příjmení")
        val funktion = nach("Funkce/postavení")
        val publiziert = MarFormular.dateOf(nach("Datum přijetí"))
        val starts = z.indices.filter { z[it] == "Popis finančního nástroje" }
        val aus = ArrayList<Geschaeft>()
        for ((k, s) in starts.withIndex()) {
            val e = starts.getOrNull(k + 1) ?: z.size
            val instrument = nach("Popis finančního nástroje", s, e)
            val isin = MarFormular.isinInText(nach("Identifikační kód", s, e))
            val natur = nach("Povaha transakce", s, e) + " " + nach("Další informace o povaze transakce", s, e)
            val tag = MarFormular.dateOf(nach("Datum uskutečnění transakce", s, e))
            val ort = nach("Místo transakce", s, e)
            // Total: Objem and average price after „Souhrnný objem/Průměrná jednotková cena“; otherwise the rows of the table
            val iSumme = (s until e).firstOrNull { z[it].startsWith("Souhrnný objem") }
            var n = iSumme?.let { InsiderQuellen.numberFrom(z.getOrNull(it + 1).orEmpty()) } ?: 0.0
            var preis = iSumme?.let { InsiderQuellen.numberFrom(z.getOrNull(it + 2).orEmpty()) } ?: 0.0
            val iMena = (s until e).firstOrNull { z[it] == "Měna" }
            var waehrung = ""
            if (iMena != null) {
                // Rows of number, Objem, price, currency
                var j = iMena + 1; var summe = 0.0; var menge = 0.0
                while (j + 3 < (iSumme ?: e) && z[j].all { it.isDigit() }) {
                    val v = InsiderQuellen.numberFrom(z[j + 1]) ?: break
                    val p = InsiderQuellen.numberFrom(z[j + 2]) ?: 0.0
                    if (waehrung.isEmpty()) waehrung = z[j + 3].take(3).uppercase()
                    menge += v; summe += v * p
                    j += 4
                }
                if (n <= 0 && menge > 0) { n = menge; preis = summe / menge }
            }
            if (tag.isEmpty() || n <= 0) continue
            val aktie = MarFormular.isShareClassTitle(instrument) || Regex("(?i)^akci").containsMatchIn(instrument)
            val art = if (!aktie || preis <= 0) "S" else MarFormular.kindFor(natur)
            aus += Geschaeft(
                e = emittent, isin = isin, p = person, r = InsiderQuellen.roleOf(MarFormular.inEnglish(funktion)), t = funktion,
                i = if (aktie) "Aktie" else instrument.take(60), art = art, d = tag, v = publiziert, n = n,
                preis = if (art == "S") 0.0 else preis, wert = if (art == "S") 0.0 else n * preis, w = waehrung.ifEmpty { "CZK" }, o = ort,
                id = "CNB-$id", q = link, c = code,
            )
        }
        return aus
    }

    private suspend fun fetchCnbTrades(netz: Netz, code: String, isin: String, firma: String, von: String, bis: String, bekannt: Set<String>): List<Geschaeft>? {
        val k = Kontingent(30)
        val emittent = coreOf(firma).take(1).joinToString("").replaceFirstChar { it.uppercase() }
        if (isin.isBlank() && emittent.isBlank()) return emptyList()
        val liste = fetchCnbReport(netz, k, cnbListUrl(isin, emittent, von, bis))?.let { parseCnbList(it) } ?: return null
        val aus = ArrayList<Geschaeft>()
        for (zeile in liste.filter { "CNB-${it.id}" !in bekannt && (isin.isBlank() || it.isin == isin) }.sortedByDescending { it.tag }.distinctBy { it.id }.take(6)) {
            val html = fetchCnbReport(netz, k, cnbDetailUrl(zeile.id)) ?: break
            aus += parseCnbDetail(html, zeile.id, cnbDetailUrl(zeile.id), code).ifEmpty { listOf(InsiderQuellen.emptyOne("CNB-${zeile.id}")) }
        }
        return aus
    }

    // ------------------------------------------------------------ Luxembourg (LuxSE, Officially Appointed Mechanism)

    private const val LUXSE = "https://www.luxse.com/api/luxse-graphql"

    fun luxseSearchUrl(isin: String, von: String, bis: String) = "{\"query\":\"query { oamSubmissionsSearch(depositType: 10120, isin: \\\"$isin\\\", publicationStartDate: \\\"$von\\\", " +
        "publicationEndDate: \\\"$bis\\\", pageSize: 50, pageNumber: 1) { totalHits submissions { submissionId publicationDate issuerName } } }\"}"

    fun luxseDetailUrl(id: String) = "{\"query\":\"query { oamSubmissionDetail(submissionId: $id) { documents { fileName url category obsolete } } }\"}"

    // For reading only, without original link.
    fun luxsePdfUrl(token: String) = "https://dl.luxse.com/dl?v=${enc(token)}"

    // Filings: identifier, day and issuer.
    fun parseLuxseSearch(text: String): List<Triple<String, String, String>> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("oamSubmissionsSearch")?.jsonObject?.get("submissions")?.jsonObjects().orEmpty()
            .map { Triple(it.s("submissionId"), it.s("publicationDate").take(10), it.s("issuerName")) }.filter { it.first.isNotBlank() }
    }.getOrDefault(emptyList())

    fun parseLuxseDetail(text: String): List<String> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("oamSubmissionDetail")?.jsonObject?.get("documents")?.jsonObjects().orEmpty()
            .filter { it.s("obsolete") != "true" }.map { it.s("url") }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    private suspend fun fetchLuxseTrades(netz: Netz, code: String, isin: String, von: String, bis: String, bekannt: Set<String>): List<Geschaeft>? {
        if (isin.length != 12) return emptyList()
        val k = Kontingent(20)
        val kopf = mapOf("Accept" to "application/json")
        val liste = k.fetchRun { netz.text(LUXSE, kopf, json = luxseSearchUrl(isin, von, bis)) }?.let { parseLuxseSearch(it) } ?: return null
        val aus = ArrayList<Geschaeft>()
        for ((id, tag, firma) in liste.filter { "LUX-${it.first}" !in bekannt }.sortedByDescending { it.second }.take(8)) {
            val token = k.fetchRun { netz.text(LUXSE, kopf, json = luxseDetailUrl(id)) }?.let { parseLuxseDetail(it) }?.firstOrNull() ?: break
            val m = MarFormular.Meldung("LUX-$id", "", tag, firma, isin, code)
            aus += k.fetchRun { netz.bytes(luxsePdfUrl(token)) }?.let { MarFormular.readFrom(MarFormular.pdfLines(it), m) }.orEmpty().ifEmpty { listOf(InsiderQuellen.emptyOne(m.id)) }
        }
        return aus
    }

    // ------------------------------------------------------------ Italy (1Info, SDIR)

    private const val EINS_INFO = "https://www.1info.it/PORTALE1INFO/API"

    @Volatile private var einsInfoFirmen: Pair<Long, List<Pair<String, String>>>? = null

    fun parseEinsInfoCompanies(text: String): List<Pair<String, String>> = runCatching {
        json.parseToJsonElement(text).jsonObjects().map { it.s("ndg") to it.s("descrizione").trim() }.filter { it.first.isNotBlank() }
    }.getOrDefault(emptyList())

    // Form of the table (DataTables); without the column specifications the service answers with an error.
    fun einsInfoFields(ndg: String, anzahl: Int = 100) = listOf(
        "draw" to "1", "columns[0][data]" to "0", "columns[0][name]" to "", "columns[0][searchable]" to "true", "columns[0][orderable]" to "true",
        "columns[0][search][value]" to "", "columns[0][search][regex]" to "false", "order[0][column]" to "0", "order[0][dir]" to "desc",
        "start" to "0", "length" to "$anzahl", "search[value]" to "", "search[regex]" to "false",
        "SearchFilter[emittente]" to ndg, "SearchFilter[oggetto]" to "internal dealing",
    )

    data class EinsInfoMeldung(val id: String, val tag: String, val jahr: String, val pdf: String, val firma: String)

    fun parseEinsInfoFilings(text: String): List<EinsInfoMeldung> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]?.jsonObjects().orEmpty().mapNotNull { m ->
            val sek = m.s("dataDiffusione").toLongOrNull() ?: return@mapNotNull null
            val tag = java.time.Instant.ofEpochSecond(sek).atZone(java.time.ZoneId.of("Europe/Rome")).toLocalDate()
            val pdf = m.s("pdf").ifBlank { return@mapNotNull null }
            EinsInfoMeldung(m.s("idRow").ifBlank { pdf }, tag.toString(), tag.year.toString(), pdf, m.s("mittente"))
        }
    }.getOrDefault(emptyList())

    fun einsInfoPdfUrl(m: EinsInfoMeldung, laden: Boolean = true) =
        "https://www.1info.it/PdfViewer/PdfShow.aspx?service=&type=comunicati&year=${m.jahr}&file=${m.pdf}.pdf" + if (laden) "&download=1" else ""

    private suspend fun fetchEinsInfoTrades(netz: Netz, code: String, isin: String, firma: String, von: String, bekannt: Set<String>): List<Geschaeft>? {
        val k = Kontingent(14)
        val firmen = einsInfoFirmen?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
            ?: (k.fetchRun { netz.text("$EINS_INFO/companies/comunicatistoccati", mapOf("Accept" to "application/json")) }?.let { parseEinsInfoCompanies(it) } ?: return null)
                .also { if (it.isNotEmpty()) einsInfoFirmen = System.currentTimeMillis() to it }
        // Only issuers that publish via 1Info; others use a different SDIR
        val ndg = bestCompanyMatch(firmen, firma) ?: return emptyList()
        val liste = k.fetchRun { netz.formOf("$EINS_INFO/Comunicati", einsInfoFields(ndg), mapOf("Accept" to "application/json", "X-Requested-With" to "XMLHttpRequest")) }
            ?.let { parseEinsInfoFilings(it) } ?: return null
        val aus = ArrayList<Geschaeft>()
        for (m in liste.filter { it.tag >= von && "1INFO-${it.id}" !in bekannt }.sortedByDescending { it.tag }.take(10)) {
            val meldung = MarFormular.Meldung("1INFO-${m.id}", einsInfoPdfUrl(m, laden = false), m.tag, m.firma, isin, code)
            aus += k.fetchRun { netz.bytes(einsInfoPdfUrl(m)) }?.let { MarFormular.readFrom(MarFormular.pdfLines(it), meldung) }.orEmpty().ifEmpty { listOf(InsiderQuellen.emptyOne(meldung.id)) }
        }
        return aus
    }

    // ------------------------------------------------------------ Cyprus (CSE, Public OAM)

    private const val CSE = "https://publicoam.cse.com.cy/xak-public-pages-server/api"

    @Volatile private var cseFirmen: Pair<Long, List<Pair<String, String>>>? = null

    fun parseCseCompanies(text: String): List<Pair<String, String>> = runCatching {
        json.parseToJsonElement(text).jsonObjects().map { it.s("id") to it.s("nameEnglish").ifBlank { it.s("nameGr") }.trim() }.filter { it.first.isNotBlank() }
    }.getOrDefault(emptyList())

    fun cseListUrl(firmaId: String) = "$CSE/fetch-listing-versions?page=0&size=100&sort=REGISTRY_TIMESTAMP,DESC&informationCategoryId=46&listedCompanyId=$firmaId"

    data class CseMeldung(val id: String, val tag: String, val englisch: Boolean, val uebersetzung: String, val firma: String)

    // Filings of the company; the service's order is wrong, so sorted by date here.
    fun parseCseList(text: String): List<CseMeldung> = runCatching {
        json.parseToJsonElement(text).jsonObject["content"]?.jsonObjects().orEmpty().mapNotNull { m ->
            val ms = m.s("publicationTimestamp").toLongOrNull() ?: return@mapNotNull null
            val tag = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.of("Asia/Nicosia")).toLocalDate().toString()
            CseMeldung(m.s("id"), tag, m.s("infoLanguagesNameEn").equals("English", true), m.s("translationId"), m.s("listedCompanyEnglish").trim())
        }.sortedByDescending { it.tag }
    }.getOrDefault(emptyList())

    // PDFs of a filing, as Base64 in the JSON.
    fun parseCseFiles(text: String): List<ByteArray> = runCatching {
        json.parseToJsonElement(text).jsonObjects().filter { it.s("fileType").contains("pdf") || it.s("fileName").endsWith(".pdf", true) }
            .mapNotNull { runCatching { java.util.Base64.getDecoder().decode(it.s("file")) }.getOrNull() }
    }.getOrDefault(emptyList())

    private suspend fun fetchCseTrades(netz: Netz, code: String, isin: String, firma: String, von: String, bekannt: Set<String>): List<Geschaeft>? {
        val k = Kontingent(10)
        val kopf = mapOf("Accept" to "application/json")
        val firmen = cseFirmen?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
            ?: (k.fetchRun { netz.text("$CSE/fetch-listed-companies", kopf) }?.let { parseCseCompanies(it) } ?: return null)
                .also { if (it.isNotEmpty()) cseFirmen = System.currentTimeMillis() to it }
        val id = bestCompanyMatch(firmen, firma) ?: return emptyList()
        val liste = k.fetchRun { netz.text(cseListUrl(id), kopf) }?.let { parseCseList(it) } ?: return null
        // English versions; Greek ones only if there is no translation (the form is then often bilingual)
        val uebersetzt = liste.filter { !it.englisch && it.uebersetzung != "0" && it.uebersetzung.isNotBlank() }.map { it.uebersetzung }.toSet()
        val auswahl = liste.filter { it.tag >= von && (it.englisch || it.id !in uebersetzt && it.uebersetzung.let { u -> u == "0" || u.isBlank() }) }
            .filter { "CSE-${it.id}" !in bekannt }.take(6)
        val aus = ArrayList<Geschaeft>()
        for (m in auswahl) {
            val meldung = MarFormular.Meldung("CSE-${m.id}", "https://publicoam.cse.com.cy/", m.tag, m.firma, isin, code)
            // Fetched as bytes: several PDFs in Base64 quickly add up to a few megabytes
            val pdfs = k.fetchRun { netz.bytes("$CSE/fetch-files?listingVersionId=${m.id}") }?.let { parseCseFiles(it.toString(Charsets.UTF_8)) } ?: break
            aus += pdfs.flatMap { MarFormular.readFrom(MarFormular.pdfLines(it), meldung) }.ifEmpty { listOf(InsiderQuellen.emptyOne(meldung.id)) }
        }
        return aus
    }

    // ------------------------------------------------------------ Hungary (MNB, Tőkepiaci közzétételek)

    private const val MNB = "https://kozzetetelek.mnb.hu"

    fun mnbSearchForm(wort: String) = listOf(
        "selectedInstitutionTypes" to "NyilvanosErtekpapirKibocsato", "DocumentSubType" to "106", "Concerned" to wort,
        "pagesize" to "50", "page" to "1", "orderby" to "10",
    )

    // Rows of the result list: identifier, day of publication, issuer.
    fun parseMnbList(html: String): List<Triple<String, String, String>> =
        Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(html).mapNotNull { r ->
            val roh = r.groupValues[1]
            val id = Regex("viewid=(K\\d+/\\d{4})").find(roh)?.groupValues?.get(1) ?: return@mapNotNull null
            val z = Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).findAll(roh).map { InsiderQuellen.entitiesOf(it.groupValues[1].replace(Regex("<[^>]+>"), " ")).trim() }.toList()
            Triple(id, MarFormular.dateOf(z.firstOrNull().orEmpty()), z.getOrNull(2).orEmpty())
        }.toList()

    // Filing of the MNB as a link: identifier, day of publication, issuer; the filing's page leads to the PDFs.
    data class MnbMeldung(val id: String, val tag: String, val emittent: String) {
        val link: String get() = "$MNB/kozzetetelek?viewid=$id"
    }

    // Filings of the company since von (YYYY-MM-DD) from the result list, newest first, at most 20; null if the
    // search does not answer. The user opens PDFs themselves.
    suspend fun mnbFilings(netz: Netz, firma: String, von: String): List<MnbMeldung>? {
        val wort = coreOf(firma).take(2).joinToString(" ").ifBlank { return emptyList() }
        val html = netz.formOf("$MNB/search/advanced", mnbSearchForm(wort), mapOf("Accept" to "text/html")) ?: return null
        val treffer = parseMnbList(html).filter { it.second >= von }.map { it to companyMatchScore(it.third, firma) }.filter { it.second >= 2 }
        // Only the best matching company, not similarly named ones too
        val bester = treffer.maxOfOrNull { it.second } ?: return emptyList()
        return treffer.filter { it.second == bester }.map { it.first }
            .sortedByDescending { it.second }.take(20).map { MnbMeldung(it.first, it.second, it.third) }
    }

    // ------------------------------------------------------------ Denmark (Finanstilsynet, OAM)

    // Public interface of the Danish OAM (techinfo.dfsa.dk, ESAP_PublicAPI), without login: issuer list
    // in the configuration, search by issuer and category „Managers' transactions“, per filing the company's
    // PDF (form under Art. 19 MAR), read by MarFormular.
    private const val DK_API = "https://api.finanstilsynet.dk/ESAP_PublicAPI/v1"
    private var dkFirmen: Pair<Long, List<Pair<String, String>>>? = null

    // Issuers of the configuration as pairs of identifier („DK-24256790“) and name.
    fun parseDanishCompanies(text: String): List<Pair<String, String>> = runCatching {
        json.parseToJsonElement(text).jsonObject["components"]?.jsonObject?.get("filters")?.jsonObjects().orEmpty()
            .firstOrNull { it.s("key") == "IssuerFilter" }?.get("options")?.jsonObjects().orEmpty()
            .map { it.s("id") to it.s("label") }.filter { it.first.isNotBlank() }
    }.getOrDefault(emptyList())

    // Search request: one page of an issuer's filings in the categories of management transactions, newest first.
    fun danishSearchBody(emittent: String, seite: Int) =
        "{\"filters\":[{\"type\":\"dropdown\",\"key\":\"IssuerFilter\",\"options\":[\"$emittent\"]}," +
            "{\"type\":\"dropdown\",\"key\":\"CategoryFilter\",\"options\":[\"MANTRA\",\"FT_MANTRA\"]}],\"page\":$seite}"

    // Filings of the result list: identifier, day (YYYY-MM-DD) and issuer; the time is given as „05-11-2026 16:03:34“.
    fun parseDanishList(text: String): List<Triple<String, String, String>> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("rows")?.jsonObjects().orEmpty().mapNotNull { r ->
            val t = r.s("PublicationDateColumn").take(10).split('-')
            if (t.size != 3 || t[2].length != 4) return@mapNotNull null
            Triple(r.s("id").ifBlank { return@mapNotNull null }, "${t[2]}-${t[1]}-${t[0]}", r.s("IssuerColumn"))
        }
    }.getOrDefault(emptyList())

    // Addresses of the PDFs of a filing from the detail response, English versions first; spaces encoded.
    fun parseDanishPdfLinks(text: String): List<String> = runCatching {
        json.parseToJsonElement(text).jsonObject["sections"]?.jsonObjects().orEmpty().flatMap { it["elements"]?.jsonObjects().orEmpty() }
            .mapNotNull { e -> e["value"]?.jsonObject?.takeIf { it.s("type") == "link" } }
            .filter { it.s("url").startsWith("https://") && !it.s("url").substringBefore('?').lowercase().let { u -> u.endsWith(".xml") || u.endsWith(".xhtml") || u.endsWith(".zip") } }
            .sortedBy { if (it.s("title").contains("English", true)) 0 else 1 }
            .map { it.s("url").replace(" ", "%20") }
    }.getOrDefault(emptyList())

    private suspend fun fetchDanishTrades(netz: Netz, code: String, isin: String, firma: String, von: String, bekannt: Set<String>): List<Geschaeft>? {
        val k = Kontingent(40)
        val kopf = mapOf("Accept" to "application/json", "Accept-Language" to "en")
        val firmen = dkFirmen?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
            ?: (k.fetchRun { netz.text("$DK_API/api/esap/config", kopf) }?.let { parseDanishCompanies(it) } ?: return null)
                .also { if (it.isNotEmpty()) dkFirmen = System.currentTimeMillis() to it }
        val emittent = bestCompanyMatch(firmen, firma) ?: return emptyList()
        val liste = ArrayList<Triple<String, String, String>>()
        for (seite in 1..2) {
            val s = k.fetchRun { netz.text("$DK_API/api/esap/search", kopf, json = danishSearchBody(emittent, seite)) }?.let { parseDanishList(it) }
            if (s == null) { if (seite == 1) return null else break }
            liste += s
            if (s.size < 25 || s.minOf { it.second } < von) break
        }
        val aus = ArrayList<Geschaeft>()
        for ((id, tag, name) in liste.filter { it.second >= von && "DK-${it.first}" !in bekannt }.distinctBy { it.first }) {
            val pdfs = k.fetchRun { netz.text("$DK_API/api/esap/details/$id", kopf) }?.let { parseDanishPdfLinks(it) } ?: break
            val m = MarFormular.Meldung("DK-$id", pdfs.firstOrNull().orEmpty(), tag, name.ifBlank { firma }, isin, code)
            var gelesen = emptyList<Geschaeft>()
            for (pdf in pdfs.take(2)) {
                if (gelesen.isNotEmpty()) break
                gelesen = k.fetchRun { netz.bytes(pdf) }?.let { MarFormular.readFrom(MarFormular.pdfLines(it), m) }.orEmpty()
            }
            // Remember filings read without a transaction so they are not fetched again
            aus += gelesen.ifEmpty { listOf(InsiderQuellen.emptyOne(m.id)) }
            if (k.rest <= 0) break
        }
        return aus
    }

    // ------------------------------------------------------------ Norway (Euronext Oslo Boers, Newsweb)

    // Filings of the category „Managers' transactions“ (1102) from the service behind Newsweb, without login; per filing
    // the PDF with the form under Art. 19 MAR, read by MarFormular. Only the filings of the open stock, on
    // the device and throttled.
    private const val OB = "https://api3.oslo.oslobors.no/v1/newsreader"

    const val OB_SEITE = "https://newsweb.oslobors.no/"

    // Issuers: identifier, ticker (as on the exchange, „KOG“) and name; active ones only.
    fun parseObIssuers(text: String): List<Triple<String, String, String>> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("issuers")?.jsonObjects().orEmpty()
            .filter { it.s("isActive") != "0" }.map { Triple(it.s("issuerId"), it.s("symbol"), it.s("name").trim()) }.filter { it.first.isNotBlank() }
    }.getOrDefault(emptyList())

    fun obListUrl(emittent: String, von: String, bis: String) = "$OB/list?category=1102&issuer=$emittent&fromDate=$von&toDate=$bis"

    data class ObMeldung(val id: String, val tag: String, val firma: String)

    // Filings of the list without those that a later filing corrects; newest first.
    fun parseObList(text: String): List<ObMeldung> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("messages")?.jsonObjects().orEmpty()
            .filter { it.s("correctedByMessageId").let { c -> c.isEmpty() || c == "0" } }
            .map { ObMeldung(it.s("messageId"), it.s("publishedTime").take(10), it.s("issuerName")) }.filter { it.id.isNotBlank() }
            .sortedByDescending { it.tag }
    }.getOrDefault(emptyList())

    fun obFilingUrl(id: String) = "$OB/message?messageId=$id"

    // Identifiers of the PDF attachments of a filing
    fun parseObAttachments(text: String): List<String> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]?.jsonObject?.get("message")?.jsonObject?.get("attachments")?.jsonObjects().orEmpty()
            .filter { it.s("name").endsWith(".pdf", true) }.map { it.s("id") }.filter { it.isNotBlank() }
    }.getOrDefault(emptyList())

    fun obPdfUrl(meldung: String, anhang: String) = "$OB/attachment?messageId=$meldung&attachmentId=$anhang"

    @Volatile private var obFirmen: Pair<Long, List<Triple<String, String, String>>>? = null

    private suspend fun fetchObTrades(netz: Netz, code: String, isin: String, firma: String, von: String, bis: String, bekannt: Set<String>): List<Geschaeft>? {
        val k = Kontingent(20)
        val kopf = mapOf("Accept" to "application/json")
        val firmen = obFirmen?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
            ?: (k.fetchRun { netz.text("$OB/issuers", kopf, json = "{}") }?.let { parseObIssuers(it) } ?: return null)
                .also { if (it.isNotEmpty()) obFirmen = System.currentTimeMillis() to it }
        // First the ticker on the home exchange, otherwise the name
        val id = firmen.firstOrNull { it.second.equals(code, true) }?.first ?: bestCompanyMatch(firmen.map { it.first to it.third }, firma) ?: return emptyList()
        val liste = k.fetchRun { netz.text(obListUrl(id, von, bis), kopf) }?.let { parseObList(it) } ?: return null
        val aus = ArrayList<Geschaeft>()
        for (m in liste.filter { it.tag >= von && "OB-${it.id}" !in bekannt }.take(8)) {
            val anhaenge = k.fetchRun { netz.text(obFilingUrl(m.id), kopf) }?.let { parseObAttachments(it) } ?: break
            val meldung = MarFormular.Meldung("OB-${m.id}", OB_SEITE + "message/" + m.id, m.tag, m.firma, isin, code)
            var gelesen = emptyList<Geschaeft>()
            for (a in anhaenge.take(2)) {
                if (gelesen.isNotEmpty()) break
                gelesen = k.fetchRun { netz.bytes(obPdfUrl(m.id, a)) }?.let { MarFormular.readFrom(MarFormular.pdfLines(it), meldung) }.orEmpty()
            }
            aus += gelesen.ifEmpty { listOf(InsiderQuellen.emptyOne(meldung.id)) }
            if (k.rest <= 0) break
        }
        return aus
    }

    // ------------------------------------------------------------ Belgium (FSMA, Managers' transactions)

    // Search page of the FSMA (Creative Commons BY 4.0, source is credited): issuer selection list, result list per
    // issuer and period, per filing a detail page with instrument, ISIN, type, quantity and price.
    private const val FSMA = "https://www.fsma.be"

    fun fsmaSearchUrl() = "$FSMA/en/transaction-search"

    fun fsmaListUrl(emittent: String, von: String, bis: String) = "${fsmaSearchUrl()}?issuer=$emittent&date%5Bmin%5D=$von&date%5Bmax%5D=$bis"

    // Issuers of the selection list: identifier and name
    fun parseFsmaIssuers(html: String): List<Pair<String, String>> {
        val auswahl = Regex("<select[^>]*name=\"issuer\".*?</select>", RegexOption.DOT_MATCHES_ALL).find(html)?.value ?: return emptyList()
        return Regex("<option value=\"(\\d+)\"[^>]*>([^<]*)").findAll(auswahl).map { it.groupValues[1] to InsiderQuellen.entitiesOf(it.groupValues[2]).trim() }.toList()
    }

    data class FsmaZeile(val pfad: String, val tag: String)

    // Rows of the result list: path of the detail page and day of publication (DD/MM/YYYY)
    fun parseFsmaList(html: String): List<FsmaZeile> =
        Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(html).mapNotNull { r ->
            val pfad = Regex("href=\"(/en/manager-transaction/[^\"]+)\"").find(r.groupValues[1])?.groupValues?.get(1) ?: return@mapNotNull null
            val tag = Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL).find(r.groupValues[1])?.groupValues?.get(1)?.let { InsiderQuellen.dayOf(it) }.orEmpty()
            FsmaZeile(pfad, tag)
        }.toList()

    // Selection with the words of the name: „AB INBEV“ belongs to „Anheuser-Busch InBev“ if all distinctive words occur
    private fun findFsmaCompany(liste: List<Pair<String, String>>, firma: String): String? {
        bestCompanyMatch(liste, firma)?.let { return it }
        val worte = coreOf(firma).toSet()
        return liste.map { it.first to coreOf(it.second).filter { w -> w.length > 2 } }.filter { it.second.isNotEmpty() && worte.containsAll(it.second) }
            .maxByOrNull { it.second.size }?.first
    }

    // Transaction from a detail page; null without quantity
    fun parseFsmaDetail(html: String, pfad: String, code: String): Geschaeft? {
        fun rawForm(name: String) = Regex("field__label\">" + Regex.escape(name) + "</div>\\s*<div(?: content=\"([^\"]*)\")? class=\"field__item\"[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL).find(html)
        fun fieldOf(name: String) = rawForm(name)?.groupValues?.get(2)?.let { InsiderQuellen.entitiesOf(it.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim() }.orEmpty()
        fun numberFrom(name: String) = rawForm(name)?.let { m -> m.groupValues[1].toDoubleOrNull() ?: InsiderQuellen.numberFrom(fieldOf(name)) } ?: 0.0
        val n = numberFrom("Transaction Quantity").takeIf { it > 0 } ?: return null
        val preis = numberFrom("Transaction Price")
        val typ = fieldOf("Transaction Type").lowercase()
        val instrument = fieldOf("Instrument Type")
        val aktie = InsiderQuellen.isShareClassTitle(instrument)
        val plan = Regex("(?i)remuneration|exercise|option|warrant|\\bplan\\b|grant|gift|donation|inherit|vesting|bonus|scheme|allocation|subscription|dividend|reinvest|conversion")
            .containsMatchIn(fieldOf("Transaction Type Specifications") + " " + fieldOf("Body"))
        val art = when {
            !aktie || plan || preis <= 0 -> "S"
            Regex("purchase|acquisition").containsMatchIn(typ) -> "K"
            Regex("sale|disposal").containsMatchIn(typ) -> "V"
            else -> "S"
        }
        val deklarant = fieldOf("Declarer Type")
        val rolle = when {
            deklarant.contains("closely", true) -> "N"
            Regex("(?i)director|board").containsMatchIn(deklarant) && !Regex("(?i)executive director|managing|chief").containsMatchIn(deklarant) -> "A"
            else -> InsiderQuellen.roleOf(deklarant)
        }
        val betrag = numberFrom("Transaction Amount").takeIf { it > 0 } ?: (n * preis)
        return Geschaeft(
            e = fieldOf("Issuer"), isin = fieldOf("Instrument ISIN Code"), p = fieldOf("Notifying person"), r = rolle, t = deklarant,
            i = if (aktie) "Aktie" else instrument, art = art, d = InsiderQuellen.dayOf(fieldOf("Transaction Date")), v = InsiderQuellen.dayOf(fieldOf("Date of publication")),
            n = n, preis = if (art == "S") 0.0 else preis, wert = if (art == "S") 0.0 else betrag, w = fieldOf("Transaction Currency").ifEmpty { "EUR" },
            o = fieldOf("Transaction Place"), id = "BE-" + pfad.substringAfterLast('/'), q = FSMA + pfad, c = code,
        )
    }

    @Volatile private var fsmaFirmen: Pair<Long, List<Pair<String, String>>>? = null

    private suspend fun fetchFsmaTrades(netz: Netz, code: String, isin: String, firma: String, von: String, bis: String, bekannt: Set<String>): List<Geschaeft>? {
        val k = Kontingent(12)
        val kopf = mapOf("Accept" to "text/html")
        val firmen = fsmaFirmen?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
            ?: (k.fetchRun { netz.text(fsmaSearchUrl(), kopf) }?.let { parseFsmaIssuers(it) } ?: return null)
                .also { if (it.isNotEmpty()) fsmaFirmen = System.currentTimeMillis() to it }
        val id = findFsmaCompany(firmen, firma) ?: return emptyList()
        val liste = k.fetchRun { netz.text(fsmaListUrl(id, von, bis), kopf) }?.let { parseFsmaList(it) } ?: return null
        val aus = ArrayList<Geschaeft>()
        for (z in liste.filter { it.tag >= von && "BE-${it.pfad.substringAfterLast('/')}" !in bekannt }.take(8)) {
            val html = k.fetchRun { netz.text(FSMA + z.pfad, kopf) } ?: break
            val m = parseFsmaDetail(html, z.pfad, code)
            aus += if (m != null) listOf(m) else listOf(InsiderQuellen.emptyOne("BE-" + z.pfad.substringAfterLast('/')))
        }
        return aus
    }

    // ------------------------------------------------------------ Fetch per stock

    // New filings of a stock since ab (one year the first time); null if the source was not reachable.
    suspend fun fetchOrGet(netz: Netz, land: String, code: String, isin: String, firma: String, heute: java.time.LocalDate, ab: java.time.LocalDate?, bekannt: Set<String>): List<Geschaeft>? {
        val von = (ab ?: heute.minusDays(365)).toString()
        val bis = heute.toString()
        val liste = when (land) {
            "DK" -> fetchDanishTrades(netz, code, isin, firma, von, bekannt)
            // Nasdaq Nordic: the announcements load on tap (NasdaqNordic)
            "FI", "IS", "EE", "LV", "LT" -> emptyList()
            "CZ" -> fetchCnbTrades(netz, code, isin, firma, von, bis, bekannt)
            "LU" -> fetchLuxseTrades(netz, code, isin, von, bis, bekannt)
            "IT" -> fetchEinsInfoTrades(netz, code, isin, firma, von, bekannt)
            "CY" -> fetchCseTrades(netz, code, isin, firma, von, bekannt)
            // Hungary: filings only as links (mnbFilings)
            "HU" -> emptyList()
            "NO" -> fetchObTrades(netz, code, isin, firma, von, bis, bekannt)
            "BE" -> fetchFsmaTrades(netz, code, isin, firma, von, bis, bekannt)
            else -> emptyList()
        } ?: return null
        // Transactions in other securities of the same filing (bonds) stay, the stock's identifier is added
        return liste.map { if (it.c.isBlank() && it.d.isNotEmpty()) it.copy(c = code) else it }
    }
}
