package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Complete holdings list of a US fund from the SEC's monthly report N-PORT (form NPORT-P), where Yahoo only names the ten largest
// positions. Pure calculation without network: read responses, evaluate positions, turn names into components for the heatmap.
// The fetch is in market/NportAbruf.kt.
object NportBestand {

    // anteil in percent of fund assets (pctVal of the report), art: code of the asset class (EC stock, EP preferred stock, DBT bond,
    // STIV money market, DE derivative and others), isin and cusip empty if not given
    data class Position(val name: String, val titel: String, val isin: String, val cusip: String, val anteil: Double, val art: String, val wertUsd: Double)

    // stand: reporting date of the report (YYYY-MM-DD); fonds: name of the series
    // verliehen: share (0 to 1) of the lent securities in the total value of the positions (securities lending, Item C.12 of the report); null if not given
    class Ergebnis(val fonds: String, val serie: String, val stand: String, val positionen: List<Position>, val verliehen: Double? = null)

    // [0.88 Wave 1] Securities lending per position: "is part of the position lent" (isLoanByFund) and its value (loanVal). The spelling in the
    // report (attribute or element) has not been checked against a real file, both forms are read; without a hit the value stays empty.
    private val LEIHE_JA = Regex("isLoanByFund\\s*=\\s*\"Y\"|<isLoanByFund>\\s*Y\\s*</isLoanByFund>")
    private val LEIHE_WERT = Regex("loanVal\\s*=\\s*\"(-?[0-9.]+)\"|<loanVal>\\s*(-?[0-9.]+)\\s*</loanVal>")

    internal fun lendingValue(position: String): Double {
        if (!LEIHE_JA.containsMatchIn(position)) return 0.0
        val m = LEIHE_WERT.find(position) ?: return 0.0
        return (m.groupValues[1].ifEmpty { m.groupValues[2] }).toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    }

    private val POSITION = Regex("<invstOrSec>(.*?)</invstOrSec>", RegexOption.DOT_MATCHES_ALL)

    private fun fieldOf(x: String, tag: String): String =
        Muster.re("<$tag>\\s*([^<]*?)\\s*</$tag>").find(x)?.groupValues?.get(1)?.let { text(it) }.orEmpty()

    private val ISIN = Regex("<isin\\s+value=\"([A-Z0-9]{12})\"")

    private fun text(s: String) = s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").trim()

    // Positions with weight of a report; null if it is not an NPORT report or no position was readable. Negative weights
    // (short sales, derivatives) do not count.
    fun readFrom(xml: String): Ergebnis? {
        if (!xml.contains("<invstOrSec>") || !xml.contains("<seriesName>")) return null
        val positionen = POSITION.findAllSparingly(xml).mapNotNull { m ->
            val p = m.groupValues[1]
            val anteil = fieldOf(p, "pctVal").toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@mapNotNull null
            val name = fieldOf(p, "name").ifBlank { fieldOf(p, "title") }
            if (name.isBlank()) return@mapNotNull null
            val isin = ISIN.find(p)?.groupValues?.get(1).orEmpty()
            Position(name, fieldOf(p, "title"), isin, fieldOf(p, "cusip"), anteil, fieldOf(p, "assetCat"), fieldOf(p, "valUSD").toDoubleOrNull() ?: 0.0)
        }.toList()
        if (positionen.isEmpty()) return null
        val gesamt = positionen.sumOf { it.wertUsd.coerceAtLeast(0.0) }
        val verliehen = POSITION.findAllSparingly(xml).sumOf { lendingValue(it.groupValues[1]) }
        val anteilLeihe = if (gesamt > 0.0 && verliehen > 0.0) (verliehen / gesamt).coerceAtMost(1.0) else null
        return Ergebnis(fieldOf(xml, "seriesName"), fieldOf(xml, "seriesId"), fieldOf(xml, "repPdDate"), positionen, anteilLeihe)
    }

    // Stocks and preferred stocks (asset class EC and EP) with positive weight, largest first; only they get their own tile.
    fun stocksOf(e: Ergebnis): List<Position> =
        e.positionen.filter { it.art == "EC" || it.art == "EP" }.filter { it.anteil > 0.0 }.sortedByDescending { it.anteil }

    // Share (0 to 1) of the positions not shown individually (cash, bonds, derivatives, rounding remainder): 100 percent minus the
    // stocks, never below zero
    fun remainingShare(e: Ergebnis): Double = (1.0 - stocksOf(e).sumOf { it.anteil } / 100.0).coerceIn(0.0, 1.0)

    // Components of the heatmap. symbole: app tickers for the ISIN of the position, otherwise for its name (empty where the app cannot
    // resolve the security); aenderung: daily change per ticker, null without a price. The weight is a fraction (0 to 1). The name
    // is the cleaned-up short name (displayNames), the ISIN stays for the later search on tap. Without a ticker the
    // symbol stays empty.
    fun holdingComponents(e: Ergebnis, symbole: Map<String, String>, aenderung: Map<String, Double?>): List<Komponenten.Komponente> {
        val a = stocksOf(e)
        val namen = displayNames(a)
        // Names carried by several positions (share classes of one company): a hit via the name would be the same for all
        val doppelt = a.groupingBy { shortSecurityName(it.name) }.eachCount().filterValues { it > 1 }.keys
        return a.mapIndexed { i, p ->
            val isin = isinOfPosition(p)
            val s = tickerOfPosition(p, isin, symbole, shortSecurityName(p.name) in doppelt)
            Komponenten.Komponente(s, namen[i], p.anteil / 100.0, if (s.isBlank()) null else aenderung[s], isin)
        }
    }

    // ISIN of the position: the figure of the report, otherwise from the CUSIP (US securities: "US" + CUSIP + check digit).
    fun isinOfPosition(p: Position): String = p.isin.ifBlank { isinFromCusip(p.cusip).orEmpty() }

    // ISIN from a 9-character CUSIP (country "US"); null for an invalid CUSIP. Check digit by Luhn over the characters
    // converted to digits (letters A to Z become 10 to 35).
    fun isinFromCusip(cusip: String, land: String = "US"): String? {
        val c = cusip.trim().uppercase()
        if (c.length != 9 || c.all { it == '0' } || !c.all { it.isLetterOrDigit() && it.code < 128 }) return null
        val ziffern = StringBuilder()
        for (ch in land.uppercase() + c) {
            if (ch in '0'..'9') ziffern.append(ch) else if (ch in 'A'..'Z') ziffern.append(ch - 'A' + 10) else return null
        }
        var summe = 0
        var verdoppeln = true
        for (i in ziffern.length - 1 downTo 0) {
            var d = ziffern[i] - '0'
            if (verdoppeln) { d *= 2; if (d > 9) d -= 9 }
            summe += d
            verdoppeln = !verdoppeln
        }
        return land.uppercase() + c + ((10 - summe % 10) % 10)
    }

    // Share classes of a company with fixed ticker, by short name (lowercase, only letters and digits) and class letter. Applies if the
    // report names neither an ISIN nor a known CUSIP.
    private val GATTUNG_NAME = mapOf(
        "alphabet" to mapOf("A" to "GOOGL", "C" to "GOOG"),
        "berkshirehathaway" to mapOf("A" to "BRK-A", "B" to "BRK-B"),
        "fox" to mapOf("A" to "FOXA", "B" to "FOX"),
        "news" to mapOf("A" to "NWSA", "B" to "NWS"),
        "underarmour" to mapOf("A" to "UAA", "C" to "UA"),
        "brownforman" to mapOf("A" to "BF-A", "B" to "BF-B"),
        "lennar" to mapOf("A" to "LEN", "B" to "LEN-B"),
        "molsoncoors" to mapOf("B" to "TAP", "A" to "TAP-A"),
        "molsoncoorsbeverage" to mapOf("B" to "TAP", "A" to "TAP-A"),
        "paramountglobal" to mapOf("A" to "PARAA", "B" to "PARA"),
        "comcast" to mapOf("A" to "CMCSA"),
        "bioradlaboratories" to mapOf("A" to "BIO", "B" to "BIO-B"),
    )

    // Ticker of a position: ISIN (table of share classes, then the app's mapping), class in the name, otherwise the name if only one
    // position carries it. Empty where the app cannot resolve the security.
    fun tickerOfPosition(p: Position, isin: String, symbole: Map<String, String>, nameMehrfach: Boolean): String {
        if (isin.isNotBlank()) { symbole[isin]?.let { return it }; shareClassSuffix(isin)?.let { return it } }
        shareClassByName(p)?.let { return it }
        return if (nameMehrfach) "" else symbole[p.name].orEmpty()
    }

    fun shareClassByName(p: Position): String? {
        val schluessel = shortSecurityName(p.name).lowercase().filter { it.isLetterOrDigit() }
        val klasse = GATTUNG.find(p.titel)?.groupValues?.get(1)?.uppercase() ?: GATTUNG.find(p.name)?.groupValues?.get(1)?.uppercase() ?: return null
        return GATTUNG_NAME[schluessel]?.get(klasse)
    }

    // Legal forms and share classes at the end of a company name (also several in a row)
    private val RECHTSFORM = Regex(
        "[,\\s]+(& Co\\.?|Inc\\.?|Incorporated|Corp\\.?|Corporation|Co\\.?|Company|Ltd\\.?|Limited|plc|AG|SE|N\\.?V\\.?|S\\.?A\\.?|A/S|ASA|AB|Oyj|S\\.?p\\.?A\\.?|KGaA|GmbH|" +
            "Class [A-Z0-9]+ (?:Common )?Shares?|Common Shares?|Class [A-Z0-9]+|Cl\\.? [A-Z]|Registered Shares|Common Stock|Ordinary Shares?|Ord\\.?|ADR|Sponsored)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    private val BINDEWORT_ENDE = Regex("\\s+(?:and|und|&)$", RegexOption.IGNORE_CASE)

    // "Micron Technology, Inc." becomes "Micron Technology", "Eli Lilly & Co" becomes "Eli Lilly". Only the legal form at the end is dropped.
    fun shortSecurityName(name: String): String {
        // A trailing dash from the source ("Netskope Inc Ordinary Shares -") is dropped, otherwise no suffix would match
        var n = name.trim().trimEnd('-', '–', ',', '&', ' ')
        // "Ivanhoe Electric Inc / Us", "Kgl Resources Ltd/australia": the report's addition after the slash is dropped
        Regex("^(.*?)\\s*/\\s*[A-Za-z. ]{2,14}$").find(n)?.groupValues?.get(1)?.takeIf { RECHTSFORM.containsMatchIn(it) }?.let { n = it.trim() }
        while (true) {
            // "Eli Lilly and Co": after the legal form the conjunction remains and is dropped too ("Eli Lilly")
            val ohne = n.replace(RECHTSFORM, "").trim().trimEnd(',', '&', ' ', '-', '–').replace(BINDEWORT_ENDE, "")
            if (ohne.isEmpty() || ohne == n) break
            n = ohne
        }
        return n.ifBlank { name.trim() }
    }

    // Secondary share classes with fixed exchange ticker: the search by ISIN does not reliably find them at Yahoo (Alphabet A and C stayed
    // gray in the heatmap, round 13). Only classes with unambiguous ISIN.
    private val GATTUNGEN = mapOf(
        "US02079K3059" to "GOOGL", "US02079K1079" to "GOOG", "US0846707026" to "BRK-B", "US0846701086" to "BRK-A",
        "US35137L1052" to "FOXA", "US35137L2043" to "FOX", "US65249B1098" to "NWSA", "US65249B2088" to "NWS",
        "US9043111072" to "UAA", "US9043112062" to "UA",
    )

    fun shareClassSuffix(isin: String): String? = GATTUNGEN[isin.trim().uppercase()]

    private val GATTUNG = Regex("\\b(?:class|cl)\\.?\\s+([A-Z])\\b", RegexOption.IGNORE_CASE)

    // Display names of the positions (same order): short name; if several positions carry the same one, each has its class
    // after it ("Alphabet A", "Alphabet C"), otherwise the title of the position.
    fun displayNames(ps: List<Position>): List<String> {
        val kurz = ps.map { shortSecurityName(it.name) }
        val doppelt = kurz.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        return ps.mapIndexed { i, p ->
            if (kurz[i] !in doppelt) kurz[i]
            else GATTUNG.find(p.titel)?.groupValues?.get(1)?.uppercase()?.let { kurz[i] + " " + it } ?: p.titel.ifBlank { kurz[i] }
        }
    }

    // Does the list consist of bonds (maturity "16/28", abbreviation MTN or FLR, an ISIN instead of a name)? Then there are neither prices
    // nor tiles that say anything: the heatmap is omitted. At least 60 percent of the names must look like that.
    private val ANLEIHE_NAME = Regex("(?i)\\b\\d{2}/\\d{2}\\b|\\b(?:mtn|flr|bond|bonds|notes?|govt|bds|treasury)\\b|^[A-Z]{2}[A-Z0-9]{9}\\d$|\\d+(?:\\.\\d+)?\\s?%")

    fun isBondList(namen: List<String>): Boolean = namen.size >= 2 && namen.count { ANLEIHE_NAME.containsMatchIn(it.trim()) } * 5 >= namen.size * 3

    // For display: components of the heatmap, reporting date of the report (YYYY-MM-DD)
    class Anzeige(val komponenten: List<Komponenten.Komponente>, val stand: String, val herkunft: EtfAnbieterBestand.Herkunft? = null, val verliehen: Double? = null)

    // ---------------------------------------------------------------- Fund list and search for the report

    class Serie(val cik: String, val serieId: String)

    // company_tickers_mf.json of the SEC: {"fields":["cik","seriesId","classId","symbol"],"data":[[36405,"S000002839","C000092055","VOO"],...]}.
    // Ticker (uppercase) to registrant and series.
    fun fundSeries(json: String): Map<String, Serie> {
        val aus = HashMap<String, Serie>()
        val zeile = Regex("\\[\\s*(\\d+)\\s*,\\s*\"(S\\d+)\"\\s*,\\s*\"C\\d+\"\\s*,\\s*\"([A-Za-z0-9.\\-]+)\"\\s*\\]")
        for (m in zeile.findAllSparingly(json)) aus.putIfAbsent(m.groupValues[3].uppercase(), Serie(m.groupValues[1], m.groupValues[2]))
        return aus
    }

    // Series for an app ticker: only tickers without exchange suffix (US funds), otherwise null
    fun seriesForSymbol(serien: Map<String, Serie>, symbol: String): Serie? =
        if (symbol.contains('.') || symbol.contains('=') || symbol.contains('^') || symbol.contains(':')) null else serien[symbol.uppercase()]

    class Meldung(val nummer: String, val tag: String)

    // Latest filing of type NPORT-P from the Atom feed of the series (browse-edgar, output=atom); amendments (NPORT-P/A) do not count
    fun latestNportFiling(atom: String): Meldung? =
        Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(atom).mapNotNull { m ->
            val z = m.groupValues[1]
            if (fieldOf(z, "filing-type") != "NPORT-P") return@mapNotNull null
            val nummer = fieldOf(z, "accession-number").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Meldung(nummer, fieldOf(z, "filing-date"))
        }.maxByOrNull { it.tag }

    // ---------------------------------------------------------------- Search by the name of the fund

    // Funds that company_tickers_mf.json does not list (such as small providers with series in a shared trust) are in the
    // SEC's full-text search: the report names the series. Hits are filings, latest first.
    class Fundstelle(val cik: String, val nummer: String, val tag: String, val stand: String)

    private fun percentEncoded(s: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xFF
            if ((c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code) || c == '-'.code || c == '_'.code || c == '.'.code) append(c.toChar())
            else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
    }

    fun fullTextSearchUrl(name: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=" + percentEncoded("\"" + name.trim().replace("\"", "") + "\"") + "&forms=NPORT-P"

    private val suchJson = Json { ignoreUnknownKeys = true; isLenient = true }

    // Main documents (primary_doc.xml) of the reports from the full-text search response, newest first; exhibits do not count.
    fun searchMatches(antwort: String): List<Fundstelle> = runCatching {
        val hits = suchJson.parseToJsonElement(antwort).jsonObject["hits"]!!.jsonObject["hits"]!!.jsonArray
        hits.mapNotNull { h ->
            val o = h.jsonObject
            if (o["_id"]?.jsonPrimitive?.content?.endsWith("primary_doc.xml") != true) return@mapNotNull null
            val q = o["_source"]?.jsonObject ?: return@mapNotNull null
            val cik = q["ciks"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.content?.trimStart('0').orEmpty()
            val nummer = q["adsh"]?.jsonPrimitive?.content.orEmpty()
            if (cik.isEmpty() || nummer.isEmpty()) return@mapNotNull null
            Fundstelle(cik, nummer, q["file_date"]?.jsonPrimitive?.content.orEmpty(), q["period_ending"]?.jsonPrimitive?.content.orEmpty())
        }.distinctBy { it.nummer }.sortedWith(compareByDescending<Fundstelle> { it.tag }.thenByDescending { it.stand })
    }.getOrDefault(emptyList())

    private val NAMENSBEIWERK = setOf("etf", "fund", "trust", "the", "shares", "index", "and")

    private fun nameWordSet(s: String): Set<String> =
        s.lowercase().replace("&", " and ").map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ')
            .filter { it.isNotEmpty() && it !in NAMENSBEIWERK }.toSet()

    // Same fund by name: the same words, without ETF, Fund, Trust and punctuation, in any order. Exactly equal,
    // so that "Sprott Copper Miners ETF" does not get the report of "Sprott Junior Copper Miners ETF" and the search does not take over a series with
    // a similar name or a fund that only mentions the name as holdings.
    fun isSeriesNameMatch(gesucht: String, serie: String): Boolean {
        val a = nameWordSet(gesucht)
        return a.size >= 2 && a == nameWordSet(serie)
    }

    // Names for the search: the whole name, then without ETF or Fund at the end; without a name no search
    fun searchNames(name: String): List<String> {
        val n = name.trim().replace(Regex("\\s+"), " ")
        if (n.length < 5) return emptyList()
        val kurz = n.replace(Regex("\\s+(ETF|Fund)$", RegexOption.IGNORE_CASE), "").trim()
        return listOf(n, kurz).filter { it.length >= 5 }.distinct()
    }

    // US ticker without exchange suffix; only these have a US fund
    fun usTicker(symbol: String): Boolean = symbol.isNotBlank() && !symbol.contains('.') && !symbol.contains('=') && !symbol.contains('^') && !symbol.contains(':')

    fun feedUrl(serieId: String): String =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&CIK=$serieId&type=NPORT-P&dateb=&owner=include&count=10&output=atom"

    fun secDocumentUrl(cik: String, nummer: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${nummer.replace("-", "")}/primary_doc.xml"

    const val LISTE_ADRESSE = "https://www.sec.gov/files/company_tickers_mf.json"
    const val QUELLE_NAME = "SEC EDGAR, Form N-PORT"
    const val QUELLE_SEITE = "https://www.sec.gov/edgar/search/"
}
