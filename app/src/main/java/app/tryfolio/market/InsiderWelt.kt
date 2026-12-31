package app.tryfolio.market

import app.tryfolio.market.EuInsider.Geschaeft
import app.tryfolio.market.InsiderQuellen.Netz
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.findAllSparingly

// Insider transactions outside Europe and the USA (since 5.9). Switzerland (SIX Exchange Regulation) delivers all
// filings in one fetch and runs like the European registers via EuInsider. India comes from the list of the BSE
// loaded by the user, Hong Kong as a link (NUR_BROWSER); none of it is in the program. Australia (ASX):
// the app reads Appendix 3Y from PDFs saved by the user (RegisterImportWelt).
// Lists downloaded by the user (BSE, converted SEDI reports) can be imported (RegisterImport).
object InsiderWelt {
    private fun JsonObject.s(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    // ------------------------------------------------------------ Switzerland (SIX Exchange Regulation)

    fun sixUrl(von: String, bis: String, seite: Int) =
        "https://www.ser-ag.com/sheldon/management_transactions/v1/overview.json?pageSize=1000&pageNumber=$seite&sortAttribute=byDate" +
            "&fromDate=${von.replace("-", "")}&toDate=${bis.replace("-", "")}"

    const val SIX_SEITE = "https://www.ser-ag.com/en/resources/notifications-market-participants/management-transactions.html"

    // Convert doubly encoded UTF-8 („AusÃ¼bung“) back.
    private fun repairUtf8(s: String): String =
        if (s.contains('Ã') || s.contains('Â')) runCatching { String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) }.getOrDefault(s).takeIf { !it.contains(Char(0xFFFD)) } ?: s else s

    // SIX filings without names (Swiss filings are anonymous): function, purchase or sale, quantity, amount in CHF.
    // Corrected filings are dropped.
    fun parseSixTrades(text: String): Pair<Int, List<Geschaeft>> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val liste = o["itemList"]?.jsonArray.orEmpty().map { it.jsonObject }
        val korrigiert = liste.map { it.s("correcteeId") }.filter { it.isNotEmpty() }.toSet()
        val aus = liste.filter { it.s("notificationId") !in korrigiert }.mapNotNull { m ->
            val isin = m.s("ISIN").ifBlank { return@mapNotNull null }
            val n = m.s("transactionSize").toDoubleOrNull() ?: return@mapNotNull null
            val bedingung = repairUtf8(m.s("transactionConditions")).replace(Regex("\\s+"), " ").trim()
            val programm = Regex("(?i)ausübung|exercise|zuteilung|allocation|grant|vesting|plan|programm|programme|lohn|salary|compensation|vergütung|geschenk|gift|erbe|inherit|abschlag|discount|mitarbeiter|employee|rsu|psu|to cover|\\btax|steuer|net settlement|exersale|sperrfrist|restricted|bonus|tantieme|honorar").containsMatchIn(bedingung)
            val art = when (m.s("buySellIndicator")) { "1" -> if (programm) "S" else "K"; "2" -> if (programm) "S" else "V"; else -> "S" }
            val nahe = m.s("obligorRelatedPartyInd").isNotEmpty()
            val r = if (nahe) "N" else when (m.s("obligorFunctionCode")) { "1" -> "S"; "2" -> "A"; else -> "F" }
            val typ = m.s("securityTypeCode")
            val tag = m.s("transactionDate").let { if (it.length == 8) "${it.take(4)}-${it.substring(4, 6)}-${it.substring(6)}" else "" }
            Geschaeft(
                e = repairUtf8(m.s("notificationSubmitter")), isin = isin, p = "", r = r, t = bedingung,
                i = if (typ == "6" || typ == "7") "Aktie" else repairUtf8(m.s("securityDescription")).ifBlank { "Sonstiges" },
                art = art, d = tag, v = tag, n = n, preis = m.s("transactionAmountPerSecurityCHF").toDoubleOrNull() ?: 0.0,
                wert = m.s("transactionAmountCHF").toDoubleOrNull() ?: 0.0, w = "CHF", id = m.s("notificationId"), q = SIX_SEITE,
            )
        }
        (o["totalCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0) to aus
    }.getOrDefault(0 to emptyList())

    suspend fun fetchSixTrades(netz: Netz, von: String, bis: String): List<Geschaeft>? {
        val aus = mutableListOf<Geschaeft>()
        var seite = 0
        while (seite < 20) {
            val text = netz.text(sixUrl(von, bis, seite), mapOf("Accept" to "application/json")) ?: return if (seite == 0) null else aus
            val (total, liste) = parseSixTrades(text)
            aus += liste
            seite++
            if (liste.isEmpty() || seite * 1000 >= total) break
        }
        return aus
    }

    // ------------------------------------------------------------ India (NSE)

    // India comes from the full list of the BSE loaded by the user (RegisterImport); the readers stay for
    // saved filings.

    // Filings of a symbol from the list: identifier and XBRL file.
    fun parseNseList(text: String, symbol: String): List<Pair<String, String>> = runCatching {
        val e = Json.parseToJsonElement(text)
        val liste = runCatching { e.jsonArray }.getOrNull() ?: e.jsonObject["data"]?.jsonArray.orEmpty()
        liste.map { it.jsonObject }.filter { it.s("symbol").equals(symbol, true) }
            .mapNotNull { m -> m.s("xmlFileName").takeIf { it.startsWith("http") }?.let { m.s("appId").ifBlank { it } to it } }
    }.getOrDefault(emptyList())

    // Transactions of an XBRL filing (SEBI PIT template): per section person, category, type, quantity, value, date.
    fun parseNseXml(xml: String, id: String): List<Geschaeft> {
        fun fieldOf(name: String, ctx: String) = Regex("<[a-z-]+:$name contextRef=\"$ctx\"[^>]*>([^<]*)<").find(xml)?.groupValues?.get(1)?.let { InsiderQuellen.entitiesOf(it).replace(Regex("\\s+"), " ").trim() }.orEmpty()
        val isin = fieldOf("ISINCode", "MainI")
        val firma = fieldOf("NameOfTheCompany", "MainI")
        val symbol = fieldOf("Symbol", "MainI")
        val kontexte = Regex("contextRef=\"(Disclosure\\d+)\"").findAllSparingly(xml).map { it.groupValues[1] }.distinct().toList()
        return kontexte.mapNotNull { c ->
            val n = fieldOf("SecuritiesAcquiredOrDisposedNumberOfSecurity", c).toDoubleOrNull() ?: return@mapNotNull null
            if (n <= 0) return@mapNotNull null
            val wert = fieldOf("SecuritiesAcquiredOrDisposedValueOfSecurity", c).toDoubleOrNull() ?: 0.0
            val typ = fieldOf("SecuritiesAcquiredOrDisposedTransactionType", c)
            val modus = fieldOf("ModeOfAcquisitionOrDisposal", c)
            val markt = Regex("(?i)market (purchase|sale)|open market|on market").containsMatchIn(modus)
            val person = fieldOf("NameOfThePerson", c)
            // Employee and welfare trusts buy for employee plans, that is not a management decision
            val planTrust = Regex("(?i)trust").containsMatchIn(person) && Regex("(?i)esop|esos|employee|welfare|benefit|stock option|incentive").containsMatchIn(person)
            val art = when {
                !markt || planTrust -> "S"
                typ.equals("Buy", true) || typ.equals("Acquisition", true) -> "K"
                typ.equals("Sell", true) || typ.equals("Disposal", true) -> "V"
                else -> "S"
            }
            val kategorie = fieldOf("CategoryOfPerson", c)
            // Founders with a board seat („Promoter and Director“) and key personnel count as top
            val r = when {
                Regex("(?i)\\bkmp\\b|key managerial|managing director|whole[- ]?time|\\bceo\\b|\\bcfo\\b").containsMatchIn(kategorie) -> "S"
                Regex("(?i)promoter").containsMatchIn(kategorie) && Regex("(?i)director").containsMatchIn(kategorie) -> "S"
                Regex("(?i)immediate relative|promoter").containsMatchIn(kategorie) -> "N"
                Regex("(?i)director").containsMatchIn(kategorie) -> "A"
                else -> "F"
            }
            val instrument = fieldOf("TypeOfInstrument", c)
            Geschaeft(
                e = firma, isin = isin, p = person, r = r, t = kategorie,
                i = if (instrument.equals("Equity", true) || instrument.contains("Share", true)) "Aktie" else instrument,
                art = art, d = fieldOf("DateOfAllotmentAdviceOrAcquisitionOfSharesOrSaleOfSharesSpecifyFromDate", c).take(10),
                v = fieldOf("DateOfFiling", "MainI").take(10), n = n, preis = if (n > 0) wert / n else 0.0, wert = wert, w = "INR",
                o = fieldOf("ExchangeOnWhichTheTradeWasExecuted", c), id = "$id/$c", q = "https://www.nseindia.com/get-quotes/equity?symbol=$symbol", c = symbol,
            )
        }
    }

    // ------------------------------------------------------------ Hong Kong (HKEX, Disclosure of Interests)

    // Hong Kong: the app links the search (NUR_BROWSER).

    private fun hkDate(iso: String) = iso.split('-').let { (j, m, t) -> "$t/$m/$j" }

    // Rows of the list: form number, name, reason code, quantity, average price, holding, share, date.
    fun parseHkList(html: String, isin: String, firma: String, code: String = ""): List<Geschaeft> {
        val aus = mutableListOf<Geschaeft>()
        for (zeile in Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAllSparingly(html)) {
            val zellen = Regex("<td[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(zeile.groupValues[1])
                .map { InsiderQuellen.entitiesOf(it.groupValues[1].replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim() }.toList()
            if (zellen.size < 8 || !Regex("^[A-Z]{2}\\d{8}[A-Z]\\d+").containsMatchIn(zellen[0])) continue
            val code = Regex("\\d{4}").find(zellen[2])?.value.orEmpty()
            val n = InsiderQuellen.numberFrom(zellen[3].substringBefore('(')) ?: continue
            val preis = InsiderQuellen.numberFrom(zellen[4].replace(Regex("[A-Za-z]"), "")) ?: 0.0
            // 1101 purchase on the exchange, 1201 sale on the exchange; everything else (allotment, options, thresholds) Sonstiges
            val art = when { code == "1101" && preis > 0 -> "K"; code == "1201" && preis > 0 -> "V"; else -> "S" }
            val waehrung = Regex("\\b(HKD|RMB|CNY|USD)\\b").find(zellen[4])?.value?.replace("RMB", "CNY") ?: "HKD"
            aus.add(Geschaeft(
                e = firma, isin = isin, p = zellen[1], r = if (zellen[0].startsWith("DA") || zellen[0].startsWith("CE")) "A" else "N",
                t = if (zellen[0].startsWith("DA") || zellen[0].startsWith("CE")) "Director" else "Substantial shareholder", i = "Aktie",
                art = art, d = InsiderQuellen.dayOf(zellen[7]), v = InsiderQuellen.dayOf(zellen[7]), n = n, preis = preis, wert = n * preis, w = waehrung,
                id = zellen[0], q = "https://di.hkex.com.hk/di/NSForm3A.aspx?fn=${zellen[0]}", c = code,
            ))
        }
        return aus
    }

    // ------------------------------------------------------------ Australia (ASX, Appendix 3Y)

    // Australia (ASX, Appendix 3Y): reading PDFs saved by the user (RegisterImportWelt)
    // Link to the filing (only as source reference)
    fun asxPdfUrl(schluessel: String) = "https://cdn-api.markitdigital.com/apiman-gateway/ASX/asx-research/1.0/file/$schluessel"

    data class AsxMeldung(val schluessel: String, val tag: String, val firma: String, val isin: String, val symbol: String = "")

    // Share count in a section: number before „Ordinary“, „Shares“, „Fully paid“ or „FPO“, otherwise the largest number
    // (enumerations like „1.“ are smaller than any quantity).
    private fun stocksOf(text: String): Double {
        val mitEinheit = Regex("(\\d[\\d,]*)\\s*(?:fully paid\\s*)?(?:ordinary|shares|fpo\\b|ord\\b)", RegexOption.IGNORE_CASE).findAllSparingly(text)
            .mapNotNull { InsiderQuellen.numberFrom(it.groupValues[1]) }.toList()
        val zahlen = Regex("(?<![\\d.$])\\d{1,3}(?:,\\d{3})+(?![\\d.])|(?<![\\d.,$])\\d{2,}(?![\\d.,])").findAllSparingly(text)
            .mapNotNull { InsiderQuellen.numberFrom(it.value) }.toList()
        // Numbered lines („1. 360,768 2. 13,267“, „(a) …“) are several holders: add them up
        val nummeriert = Regex("(^|\\s)(\\d\\.|\\(?[a-hA-H]\\)|[A-H]\\.)\\s").findAllSparingly(text).count() >= 2
        return when {
            nummeriert && mitEinheit.size >= 2 -> mitEinheit.sum()
            nummeriert && zahlen.size >= 2 -> zahlen.sum()
            mitEinheit.isNotEmpty() -> mitEinheit.first()
            else -> zahlen.maxOrNull() ?: 0.0
        }
    }

    private val ZUSATZ = setOf("de", "van", "von", "der", "den", "da", "di", "du", "le", "la", "bin", "al", "dos", "del", "y", "and")

    // Join broken names („M r Pete Meyers“, „Christoph er“): a lowercase piece belongs to the
    // preceding word, unless it is a name particle like „de“ or „van“.
    private fun wholeNumber(name: String): String {
        val aus = mutableListOf<String>()
        for (w in name.split(' ').filter { it.isNotEmpty() }) {
            if (aus.isNotEmpty() && w.first().isLowerCase() && w.all { it.isLetter() } && w !in ZUSATZ && aus.last().last().isLetter()) aus[aus.lastIndex] = aus.last() + w
            else aus += w
        }
        return aus.joinToString(" ")
    }

    // Label as a pattern that also matches words with stray spaces („Name o f Director“).
    private fun displayLabel(text: String) = text.split('|').joinToString("|") { alt ->
        alt.trim().map { c -> if (c == ' ') "\\s*" else Regex.escape(c.toString()) + "\\s?" }.joinToString("")
    }

    // Transaction from the form Appendix 3Y. Depending on the producer, the text breaks into words or shifted columns;
    // so the joined text is read section by section between the labels. Only unambiguous purchases
    // and sales on the exchange count, everything else (options, allotments, plans) is Sonstiges.
    fun parseAsxFiling(zeilen: List<String>, m: AsxMeldung): Geschaeft? {
        // First remove the footers of the form („+ See chapter 19 …“, „For personal use only“, „Appendix 3Y … Page 2“,
        // version 01/01/2011), also with broken letters; then join broken numbers („8 0,000“, „202 6“)
        val fuss = listOf("for personal use only", "see chapter 19 for defined terms").joinToString("|") { displayLabel(it) }
        // Treat typographic hyphens (‐ ‑ – —) like normal ones
        val t = zeilen.joinToString(" ").replace(Char(0xA0), ' ').replace(Regex("[\u2010\u2011\u2012\u2013\u2014]"), "-").replace(Regex("\\s+"), " ")
            .replace(Regex("(?i)\\+?\\s*(?:$fuss)\\.?"), " ")
            .replace(Regex("(?i)" + displayLabel("appendix 3y") + ".{0,70}?" + displayLabel("page") + "\\s*\\d+"), " ")
            .replace(Regex("\\b0?1\\s?/\\s?0?1\\s?/\\s?(?:2\\s?0\\s?)?1\\s?1\\b"), " ")
            .replace(Regex("\\s+"), " ")
            // Registration numbers after the company name („EMC Gold Corp. 625 522 250“, „ABN 86 620 283 561“) are not quantities
            .replace(Regex("(?i)\\b(abn|acn|arbn|limited|ltd|corp\\.?|inc\\.?|plc)\\s*:?\\s*\\d{2,3} \\d{3} \\d{3}(?: \\d{3})?\\b"), "$1")
            // broken numbers with decimal places („$ 17 , 9 08.47“)
            .replace(Regex("(?<=\\d) (?=\\d+\\.\\d)"), "")
            .replace(Regex("(?<=\\d) (?=\\d+(?![./)\\d]))"), "").replace(Regex("(?<=\\d) ?, ?(?=\\d{3}(?!\\d))"), ",")
        fun placeOf(muster: String, ab: Int = 0) = Regex(displayLabel(muster), RegexOption.IGNORE_CASE).find(t, ab)?.range
        fun factorBetween(von: String, bis: String): String {
            val a = placeOf(von) ?: return ""
            val b = placeOf(bis, a.last + 1)?.first ?: minOf(t.length, a.last + 400)
            return t.substring(a.last + 1, maxOf(a.last + 1, b)).trim()
        }
        val name = factorBetween("name of director", "date of last notice|date of appointment|date of this notice|part 1|direct or indirect|date of change").take(80).trim()
            .let { wholeNumber(it) }
        val datum = InsiderQuellen.dayOf(factorBetween("date of change", "no. of securities held prior|no of securities held prior")).ifEmpty { m.tag }
        // „Class“ can also appear in the holding („Class B Perf Rights“); the line comes after the holding before the change
        val klasse = run {
            val nach = placeOf("no. of securities held prior|no of securities held prior")?.last ?: 0
            val a = Regex("(?i)\\bclass\\b").findAllSparingly(t, nach).lastOrNull { k -> placeOf("number acquired", nach)?.let { k.range.first < it.first } ?: true }
            val b = placeOf("number acquired", nach)?.first
            (if (a != null && b != null && b > a.range.last) t.substring(a.range.last + 1, b).trim() else factorBetween("class", "number acquired"))
                .substringBefore("For personal use only").trim()
        }
        val wertText = factorBetween("value/consideration|value / consideration", "no. of securities held after|no of securities held after")
        // Quantities; if the columns are jumbled, the sentence under Value/Consideration helps („750,000 … shares acquired at“)
        fun sharesFromSentence(verb: String) = Regex("(\\d[\\d,]*)\\s*(?:fully paid\\s*)?(?:ordinary\\s*)?shares?\\s*(?:were\\s*)?(?:$verb)", RegexOption.IGNORE_CASE)
            .find(wertText)?.groupValues?.get(1)?.let { InsiderQuellen.numberFrom(it) } ?: 0.0
        val gekauft = stocksOf(factorBetween("number acquired", "number disposed")).takeIf { it > 0 } ?: sharesFromSentence("acquired|purchased|bought|issued")
        val verkauft = stocksOf(factorBetween("number disposed", "value/consideration|value / consideration")).takeIf { it > 0 } ?: sharesFromSentence("disposed|sold")
        // Amounts with classification: per share („$0.0073 per share“, „average of $1.13“, „$3.99 per ordinary stapled security“),
        // total („Total consideration: $32,475“, „$37,500 in total“) or open
        class Betrag(val wert: Double, val je: Boolean, val gesamt: Boolean)
        val betraege = Regex("(?i)(total[^$\\d]{0,30}|average[^$\\d]{0,25}|avg\\.?[^$\\d]{0,15}|vwap[^$\\d]{0,15}|@\\s*)?(?:aud\\s*)?\\$\\s?(\\d[\\d,]*(?:\\.\\d+)?)\\s*" +
            "(per\\s+(?:[a-z]+\\s+){0,3}?(?:shares?|security|securities|units?|ord|fpo|rights?|options?)\\b|each|/\\s?share|average price|in total)?").findAll(wertText).mapNotNull { r ->
            // A comma before three digits separates thousands („$76,500“), otherwise it is a decimal comma („$ 896,70“)
            val w = r.groupValues[2].replace(Regex(",(?=\\d{3}(?!\\d))"), "").replace(",", ".").toDoubleOrNull() ?: return@mapNotNull null
            val vor = r.groupValues[1].lowercase()
            val nach = r.groupValues[3].lowercase()
            val gesamt = vor.startsWith("total") || nach == "in total"
            Betrag(w, je = !gesamt && (vor.startsWith("average") || vor.startsWith("avg") || vor.startsWith("vwap") || vor.startsWith("@") || nach.isNotEmpty()), gesamt = gesamt)
        }.filter { it.wert > 0 }.toList()
        // Without a dollar sign („11,250“) the first larger number as total
        val ohneZeichen = Regex("(?<![\\d.,])\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?(?![\\d,])|(?<![\\d.,])\\d{3,}(?:\\.\\d+)?(?![\\d,%])").find(wertText)?.value?.let { InsiderQuellen.numberFrom(it) } ?: 0.0
        // Consideration from remuneration or plans („funded from sacrificed directors' fees“, „issued as incentives“)
        val bezuege = Regex("(?i)sacrific|directors'?\\s*fees|in lieu of|nil cash consideration|as incentives?|incentive (plan|scheme)").containsMatchIn(wertText)
        val natur = factorBetween("nature of change", "part 2").replace(Regex("(?i)example:.*?buy\\s*-\\s*back"), "")
        val markt = Regex("(?i)on\\s*-?\\s*market|off\\s*-?\\s*market trade|market purchase|market sale").containsMatchIn(natur) &&
            !Regex("(?i)exercise|vesting|issue of|dividend reinvestment|\\bdrp\\b|placement|entitlement|share plan|conversion|takeover").containsMatchIn(natur)
        val aktie = !Regex("(?i)option|right|warrant|convertible|note|unit").containsMatchIn(klasse) || Regex("(?i)ordinary|fully paid|\\bfpo\\b").containsMatchIn(klasse)
        // An explicit purchase or sale on the exchange takes precedence over plan terms further back in mixed filings
        val boerseKauf = Regex("(?i)on\\s*-?\\s*market\\s*(purchase|acquisition|buy)").containsMatchIn(natur + " " + wertText)
        val boerseVerkauf = Regex("(?i)on\\s*-?\\s*market\\s*(disposal|sale|sell)").containsMatchIn(natur + " " + wertText)
        val (art, n) = when {
            bezuege -> "S" to maxOf(gekauft, verkauft)
            aktie && boerseVerkauf && !boerseKauf && verkauft > 0 -> "V" to verkauft
            aktie && boerseKauf && !boerseVerkauf && gekauft > 0 -> "K" to gekauft
            markt && aktie && gekauft > 0 && verkauft == 0.0 -> "K" to gekauft
            markt && aktie && verkauft > 0 && gekauft == 0.0 -> "V" to verkauft
            else -> "S" to maxOf(gekauft, verkauft)
        }
        if (name.isBlank() || n <= 0) return null
        // For Sonstiges (allotment, plan, placement) the amount is usually an estimate and is not shown
        // Amount: the total, otherwise price per share times quantity, otherwise an open amount that is read as total or price per share
        // depending on what gives a credible price (ASX stocks cost between 0.001 and a few hundred dollars)
        fun isPlausiblePrice(p: Double) = p in 0.0009..600.0
        val gesamt = betraege.filter { it.gesamt }
        val je = betraege.filter { it.je }
        val roh = when {
            gesamt.isNotEmpty() -> gesamt.first().wert
            je.isNotEmpty() -> je.first().wert * n
            betraege.isNotEmpty() -> betraege.first().wert.let { b -> if (!isPlausiblePrice(b / n) && isPlausiblePrice(b)) b * n else b }
            else -> ohneZeichen
        }
        // If the total does not fit the stated prices per share (several partial transactions), the middle price counts
        val geprueft = if (gesamt.isNotEmpty() && je.isNotEmpty() && n > 0 && (roh / n < je.minOf { it.wert } * 0.5 || roh / n > je.maxOf { it.wert } * 2))
            je.map { it.wert }.average() * n else roh
        // Quantities above two billion and amounts above 500 million dollars come from shifted columns
        if (n > 2e9) return null
        val wert = if (art == "S" || n <= 0 || !isPlausiblePrice(geprueft / n) || geprueft > 5e8) 0.0 else geprueft
        return Geschaeft(
            // Pull together letter-spaced text („S i t e M i n d e r“)
            e = m.firma.ifBlank { factorBetween("name of entity", "abn|arbn|acn|a c n|we (the entity)").take(80).trim(' ', ':', '-') }
                .replace(app.tryfolio.engine.Muster.re("(?<!\\S)(?:\\p{L} ){3,}\\p{L}(?!\\S)")) { it.value.replace(" ", "") }, isin = m.isin, p = name, r = "A", t = "Director",
            i = if (aktie) "Aktie" else klasse.take(60), art = art, d = datum, v = m.tag,
            n = n, preis = if (n > 0 && wert > 0) wert / n else 0.0, wert = wert, w = "AUD", id = m.schluessel, q = asxPdfUrl(m.schluessel), c = m.symbol,
        )
    }

    // ------------------------------------------------------------ Sri Lanka (CSE, since 5.91)

    const val CSE = "https://www.cse.lk/api/"

    // Identifiers of the announcements „Dealings by Directors“ from a stock's history (getAnnouncementByCompany), with day.
    fun parseCseHistory(text: String): List<Pair<String, String>> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val liste = o["reqCompanyAnnouncement"]?.jsonArray ?: o["approvedAnnouncements"]?.jsonArray ?: return emptyList()
        liste.map { it.jsonObject }.filter { it.s("announcementCategory").contains("DEALINGS BY DIRECTORS", true) }
            .mapNotNull { m -> m.s("announcementId").ifBlank { return@mapNotNull null } to InsiderQuellen.dayOf(m.s("dateOfAnnouncement")) }
    }.getOrDefault(emptyList())

    // Transactions of an announcement (getAnnouncementById): directors, function, account (own or one in which they
    // have an interest) and per line acquisition or disposal with day, quantity and price in rupees.
    fun parseCseFiling(text: String, symbol: String): List<Geschaeft> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        val m = o["reqBaseAnnouncement"]?.jsonObject ?: return emptyList()
        val id = m.s("id")
        val namen = m.s("dircetorsName").ifBlank { m.s("directorsName") }.replace(Regex("\\s+"), " ").trim()
        val funktion = m.s("natureOfDir").replace(Regex("\\s+"), " ").trim()
        val konto = m.s("relInterestAccountName").replace(Regex("\\s+"), " ").trim()
        val fremd = m.s("accTypeRelInterest") == "true" && m.s("accTypeOwnAcc") != "true"
        val doc = o["reqAnnouncementDocs"]?.jsonArray?.firstOrNull()?.jsonObject
        val link = doc?.let { it.s("baseUrl") + it.s("fileUrl").replace(" ", "%20") }.orEmpty()
        // Chair, Managing Director and CEO count as top, accounts of the directors' companies as closely associated
        val r = when {
            fremd -> "N"
            Regex("(?i)chairman|managing director|chief executive|\\bceo\\b").containsMatchIn(funktion) -> "S"
            else -> "A"
        }
        m["directorTransactions"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { t ->
            val n = t.s("quantity").toDoubleOrNull() ?: return@mapNotNull null
            if (n <= 0) return@mapNotNull null
            val preis = t.s("price").toDoubleOrNull() ?: 0.0
            val art = when { t.s("transType").startsWith("Acqui", true) -> "K"; t.s("transType").startsWith("Dispos", true) -> "V"; else -> "S" }
            Geschaeft(
                e = m.s("companyName"), isin = "", p = if (fremd && konto.isNotBlank()) konto.substringBefore(" - ").take(120) else namen.take(160),
                fuer = if (fremd) namen.take(160) else "", r = r, t = funktion.take(200), i = "Aktie", art = art,
                d = InsiderQuellen.dayOf(t.s("transactionDate")), v = InsiderQuellen.dayOf(m.s("dateOfAnnouncement")), n = n, preis = preis, wert = n * preis,
                w = "LKR", id = "CSE-$id-${t.s("dirId")}", q = link, c = symbol,
            )
        }
    }.getOrDefault(emptyList())

    // Announcements of a stock since von (symbol like „CFLB.N0000“): history, then at most 12 announcements individually,
    // one after the other with a pause.
    suspend fun fetchCseTrades(netz: Netz, symbol: String, von: String): List<Geschaeft>? {
        val verlauf = netz.formOf(CSE + "getAnnouncementByCompany", listOf("symbol" to symbol))?.let { parseCseHistory(it) } ?: return null
        return verlauf.filter { it.second >= von }.take(12).flatMap { (id, _) ->
            kotlinx.coroutines.delay(300)
            netz.formOf(CSE + "getAnnouncementById", listOf("announcementId" to id))?.let { parseCseFiling(it, symbol) }.orEmpty()
        }
    }

    // ------------------------------------------------------------ Oman (Muscat Clearing & Depository, since 5.91)

    const val MCD = "https://www.mcd.om/en/Default/Statistic/MajorInvestorsTradeActivities"

    // Transactions of holders from 5 % on the last trading day from the table on the page (JSON in the HTML): ISIN, value,
    // investor, shares, purchase or sale, holding afterwards and share. The page names no day, the fetch date counts.
    fun parseMcdTrades(html: String, isin: String, tag: String): List<Geschaeft> = runCatching {
        val roh = Regex("\"data\"\\s*:\\s*(\\[\\s*\\{\"ISIN\".*?\\}\\s*\\])", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1) ?: return emptyList()
        Json.parseToJsonElement(roh).jsonArray.map { it.jsonObject }.filter { isin.isBlank() || it.s("ISIN").equals(isin, true) }.mapNotNull { m ->
            val n = m.s("SharesSellOrBought").toDoubleOrNull() ?: return@mapNotNull null
            if (n <= 0) return@mapNotNull null
            val art = when { m.s("Side").equals("Buy", true) -> "K"; m.s("Side").equals("Sell", true) -> "V"; else -> "S" }
            val bestand = m.s("TotalSharesOwned")
            val anteil = m.s("OwnershipPerc")
            val d = InsiderQuellen.dayOf(m.s("TradeDate")).ifEmpty { tag }
            Geschaeft(
                e = m.s("InstrumentName").trim(), isin = m.s("ISIN"), p = m.s("InvestorName").replace(Regex("\\s+"), " ").trim(), r = "N",
                t = anteil, i = "Aktie", art = art, d = d, v = tag, n = n, w = "OMR", o = bestand,
                id = "MCD-${m.s("ISIN")}-${(m.s("InvestorName") + n + art + bestand).hashCode().toUInt().toString(16)}", q = MCD,
            )
        }
    }.getOrDefault(emptyList())

    @Volatile private var mcdCache: Pair<Long, String>? = null

    // The page is the same for all stocks: fetch once and keep for twelve hours for further stocks.
    suspend fun fetchMcdTrades(netz: Netz, isin: String, heute: String): List<Geschaeft>? {
        val html = mcdCache?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
            ?: netz.text(MCD, mapOf("Accept" to "text/html"))?.also { mcdCache = System.currentTimeMillis() to it } ?: return null
        return parseMcdTrades(html, isin, heute)
    }

    // ------------------------------------------------------------ Kuwait (Boursa Kuwait, since 5.92)

    // The exchange's RSS service is read. The
    // feed only contains the announcements of the current day; the form of an announcement is available as HTML on ifsahdocs.
    const val KW_FEED = "https://rss.boursakuwait.com.kw/rss/FeedFull.aspx"
    const val KW_SEITE = "https://rss.boursakuwait.com.kw/"

    // Announcement type 139: form of an insider after a transaction in shares of the company or its parent.
    const val KW_INSIDER = 139

    // An announcement in the feed: ticker (before „ - “ in the title), type, form and day of publication (YYYY-MM-DD).
    data class KwMeldung(val kuerzel: String, val art: Int, val formular: String, val tag: String)

    fun parseKuwaitFeed(xml: String): List<KwMeldung> = runCatching {
        Regex("(?s)<item>(.*?)</item>").findAllSparingly(xml).mapNotNull { m ->
            val i = m.groupValues[1]
            fun fieldOf(n: String) = Regex("(?s)<$n>(.*?)</$n>").find(i)?.groupValues?.get(1)?.trim().orEmpty()
            val titel = InsiderQuellen.entitiesOf(fieldOf("title"))
            val kuerzel = titel.substringBefore(" - ", "").trim().uppercase().takeIf { it.isNotEmpty() && it.length <= 12 } ?: return@mapNotNull null
            val formular = InsiderQuellen.entitiesOf(fieldOf("url")).takeIf { it.startsWith("https://ifsahdocs.boursakuwait.com.kw/") } ?: return@mapNotNull null
            val tag = runCatching {
                java.time.ZonedDateTime.parse(fieldOf("pubDate"), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toLocalDate().toString()
            }.getOrDefault("")
            KwMeldung(kuerzel, fieldOf("type").toIntOrNull() ?: 0, formular, tag)
        }.toList()
    }.getOrDefault(emptyList())

    // Form of an insider announcement: person, function, type, day, share count and price. The price is in fils
    // (thousandth of a dinar), the amount in dinars. Null if mandatory fields are missing.
    fun parseKuwaitForm(html: String, m: KwMeldung): Geschaeft? = runCatching {
        val t = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ").replace(Regex("<[^>]+>"), "|")
            .let { InsiderQuellen.entitiesOf(it) }.replace(' ', ' ').replace(Regex("\\s+"), " ").replace(Regex("(\\| ?)+"), "|")
        fun fieldOf(name: String) = Regex(Regex.escape(name) + "\\s*(?:\\|\\*\\|)?\\s*:\\s*\\|?\\s*([^|]+?)\\s*\\|", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1).orEmpty()
        val person = fieldOf("Name of disclosing person").ifBlank { return null }
        val n = fieldOf("Number of shares").replace(",", "").toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val fils = fieldOf("Price").replace(",", "").toDoubleOrNull() ?: 0.0
        val roh = fieldOf("Trading type").lowercase()
        val art = when {
            roh.startsWith("purchase") || roh.startsWith("buy") -> "K"
            roh.startsWith("sale") || roh.startsWith("sell") -> "V"
            else -> "S"
        }
        val d = Regex("(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})").find(fieldOf("Transaction date"))?.destructured
            ?.let { (tag, monat, jahr) -> runCatching { java.time.LocalDate.of(jahr.toInt(), monat.toInt(), tag.toInt()).toString() }.getOrNull() }
            ?: m.tag
        val funktion = fieldOf("Position")
        val r = when {
            Regex("(?i)chairman|ceo|chief executive|managing director|general manager").containsMatchIn(funktion) -> "S"
            Regex("(?i)board|director").containsMatchIn(funktion) -> "A"
            funktion.isBlank() -> "N"
            else -> "F"
        }
        val preis = fils / 1000
        Geschaeft(
            e = fieldOf("Name of the security").ifBlank { m.kuerzel }, isin = "", p = person, r = r, t = funktion, i = "Aktie", art = art,
            d = d, v = m.tag, n = n, preis = preis, wert = if (preis > 0) n * preis else 0.0, w = "KWD",
            o = fieldOf("Total shares balance after the current transaction"),
            id = "KW-" + m.formular.substringAfter("DiscAssets/").substringBefore('/'), q = m.formular, c = m.kuerzel,
        )
    }.getOrNull()

    @Volatile private var kwCache: Pair<Long, List<KwMeldung>>? = null

    // Insider announcements of a stock from the day's feed (keep the feed for one hour for further stocks), per stock
    // at most five forms. Fetches with the app's open identifier.
    suspend fun fetchKuwaitTrades(netz: Netz, kuerzel: String, kopf: Map<String, String>): List<Geschaeft>? {
        val liste = kwCache?.takeIf { System.currentTimeMillis() - it.first < 3_600_000L }?.second
            ?: netz.text(KW_FEED, kopf + ("Accept" to "application/rss+xml, application/xml"))?.let(::parseKuwaitFeed)?.also { kwCache = System.currentTimeMillis() to it }
            ?: return null
        return liste.filter { it.art == KW_INSIDER && it.kuerzel.equals(kuerzel, true) }.take(5).mapNotNull { m ->
            netz.text(m.formular, kopf + ("Accept" to "text/html"))?.let { parseKuwaitForm(it, m) }
        }
    }

    // ------------------------------------------------------------ Brazil (CVM, Dados Abertos)

    // Open data of the CVM (ODbL license, source is credited): per year a ZIP file with the monthly filings
    // „Valores Mobiliarios negociados e detidos“ of the listed companies. The data names no persons, only the
    // body (directors, board of directors, supervisory board, controlling shareholder). The app fetches the current year's file once
    // and keeps it for twelve hours.
    const val CVM_SEITE = "https://dados.cvm.gov.br/dataset/cia_aberta-doc-vlmo"

    fun cvmUrl(jahr: Int) = "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/VLMO/DADOS/vlmo_cia_aberta_$jahr.zip"

    // A movement in the file: company, month of the filing (date of the first of the month), version, body, movement, security, day, quantity, price, volume.
    data class CvmZeile(
        val cnpj: String, val firma: String, val bezug: String, val fassung: Int, val organ: String, val bewegung: String,
        val papier: String, val tag: String, val menge: Double, val preis: Double, val volumen: Double,
    )

    // File with the companies' own filings („_con_“) from the ZIP; the texts are ISO-8859-1.
    fun unzipCvm(zip: ByteArray): String? = runCatching {
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zip)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name.contains("_con_")) return@runCatching String(z.readBytes(), Charsets.ISO_8859_1)
                e = z.nextEntry
            }
            null
        }
    }.getOrNull()

    private fun csvFields(zeile: String): List<String> {
        if ('"' !in zeile) return zeile.split(';')
        val aus = ArrayList<String>()
        val s = StringBuilder()
        var offen = false
        for (c in zeile) when {
            c == '"' -> offen = !offen
            c == ';' && !offen -> { aus += s.toString(); s.setLength(0) }
            else -> s.append(c)
        }
        aus += s.toString()
        return aus
    }

    // Movements in shares and units of the company itself (Tipo_Empresa „Companhia“) with body; only the latest version per
    // company and month counts, holdings without a day and the company's own transactions (without body, buybacks) are dropped.
    fun parseCvmRows(csv: String): List<CvmZeile> {
        val zeilen = csv.lineSequence().iterator()
        if (!zeilen.hasNext()) return emptyList()
        val kopf = csvFields(zeilen.next().trimEnd('\r')).withIndex().associate { it.value.trim() to it.index }
        val spalten = listOf(
            "CNPJ_Companhia", "Nome_Companhia", "Data_Referencia", "Versao", "Tipo_Empresa", "Tipo_Cargo", "Tipo_Movimentacao", "Tipo_Ativo",
            "Data_Movimentacao", "Quantidade", "Preco_Unitario", "Volume",
        ).map { kopf[it] ?: return emptyList() }
        val iCnpj = spalten[0]; val iName = spalten[1]; val iBezug = spalten[2]; val iFassung = spalten[3]; val iTyp = spalten[4]; val iOrgan = spalten[5]
        val iBew = spalten[6]; val iPapier = spalten[7]; val iTag = spalten[8]; val iMenge = spalten[9]; val iPreis = spalten[10]; val iVol = spalten[11]
        val hoechste = HashMap<String, Int>()
        val aus = ArrayList<CvmZeile>()
        while (zeilen.hasNext()) {
            val f = csvFields(zeilen.next().trimEnd('\r'))
            if (f.size <= maxOf(iVol, iPreis, iMenge)) continue
            val fassung = f[iFassung].trim().toIntOrNull() ?: 1
            val schluessel = f[iCnpj] + "|" + f[iBezug]
            if (fassung > (hoechste[schluessel] ?: 0)) hoechste[schluessel] = fassung
            if (f[iTyp] != "Companhia" || f[iOrgan].isBlank() || f[iTag].isBlank()) continue
            val papier = InsiderEuropa.stripAccents(f[iPapier]).lowercase().trim()
            if (papier != "acoes" && papier != "units") continue
            val menge = f[iMenge].trim().toDoubleOrNull()?.takeIf { it > 0 } ?: continue
            aus += CvmZeile(f[iCnpj], f[iName].trim(), f[iBezug], fassung, f[iOrgan].trim(), f[iBew].trim(), papier, f[iTag].trim(), menge,
                f[iPreis].trim().toDoubleOrNull() ?: 0.0, f[iVol].trim().toDoubleOrNull() ?: 0.0)
        }
        return aus.filter { it.fassung == hoechste[it.cnpj + "|" + it.bezug] }
    }

    // Transactions of the company from von: summed per day, body and type. Purchase and sale only for transactions
    // „a vista“ (on the exchange) or without qualifier; forward, allotment, plans, lending, gift and inheritance are Sonstiges.
    fun cvmTrades(zeilen: List<CvmZeile>, firma: String, von: String): List<Geschaeft> {
        val namen = zeilen.map { it.firma }.distinct()
        val name = InsiderEuropa.bestCompanyMatch(namen.map { it to it }, firma) ?: return emptyList()
        return zeilen.filter { it.firma == name && it.tag >= von }.groupBy { listOf(it.cnpj, it.tag, it.organ, it.bewegung, it.papier) }.map { (_, g) ->
            val z = g.first()
            val b = InsiderEuropa.stripAccents(z.bewegung).lowercase()
            val art = when {
                "termo" in b || "emprestimo" in b -> "S"
                b.startsWith("compra") -> "K"
                b.startsWith("venda") -> "V"
                else -> "S"
            }
            val n = g.sumOf { it.menge }
            val wert = if (art == "S") 0.0 else g.sumOf { it.volumen }
            val o = InsiderEuropa.stripAccents(z.organ).lowercase()
            val r = when {
                "controlador" in o -> "N"
                "conselho de administracao" in o || "conselho fiscal" in o -> "A"
                else -> "F"
            }
            Geschaeft(
                e = z.firma, isin = "", p = "", r = r, i = "Aktie", art = art, d = z.tag, v = z.bezug, n = n,
                preis = if (n > 0 && wert > 0) wert / n else 0.0, wert = wert, w = "BRL",
                id = "CVM-" + z.cnpj.filter { it.isDigit() } + "-" + z.tag + "-" + (z.organ + z.bewegung + z.papier + n).hashCode().toUInt().toString(16), q = CVM_SEITE,
            )
        }.sortedByDescending { it.d }
    }

    private val cvmCache = java.util.concurrent.ConcurrentHashMap<Int, Pair<Long, List<CvmZeile>>>()

    // Filings of a company since von from the files of the years concerned; null if the file did not arrive.
    suspend fun fetchCvmTrades(netz: Netz, firma: String, von: java.time.LocalDate, heute: java.time.LocalDate): List<Geschaeft>? {
        if (firma.isBlank()) return emptyList()
        val aus = ArrayList<Geschaeft>()
        for (jahr in maxOf(von.year, heute.year - 1)..heute.year) {
            val zeilen = cvmCache[jahr]?.takeIf { System.currentTimeMillis() - it.first < 12 * 3_600_000L }?.second
                ?: netz.bytes(cvmUrl(jahr))?.let { unzipCvm(it) }?.let { parseCvmRows(it) }?.also { cvmCache[jahr] = System.currentTimeMillis() to it }
                ?: if (jahr == heute.year) return null else continue
            aus += cvmTrades(zeilen, firma, von.toString())
        }
        return aus
    }

    // ------------------------------------------------------------ South Korea (DART, with own key)

    // Open interface of the financial supervisor (OpenDART, „report on ownership of executives and major shareholders“,
    // elestock). It requires a free key of the user; without a key only the link remains (NUR_BROWSER).
    // The filing states the change in share count and the holding afterwards, no price and no reason; the sign
    // of the change counts as purchase or sale. The key is a parameter in the address, as the service requires.
    const val DART = "https://opendart.fss.or.kr/api/"

    const val DART_SEITE = "https://dart.fss.or.kr/"

    // 40 hexadecimal characters
    fun isValidDartKey(s: String) = Regex("^[0-9a-fA-F]{40}$").matches(s.trim())

    fun dartCompaniesUrl(schluessel: String) = "${DART}corpCode.xml?crtfc_key=$schluessel"

    fun dartFilingsUrl(firma: String, schluessel: String) = "${DART}elestock.json?crtfc_key=$schluessel&corp_code=$firma"

    fun dartViewUrl(nummer: String) = "${DART_SEITE}dsaf001/main.do?rcpNo=$nummer"

    // First file of the ZIP as text (UTF-8); null if it is not a ZIP (error response of the service)
    fun unzipDart(zip: ByteArray): String? = runCatching {
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(zip)).use { z -> if (z.nextEntry == null) null else String(z.readBytes(), Charsets.UTF_8) }
    }.getOrNull()

    // Stock code (6 digits) for the company identifier (8 digits) from corpCode.xml; companies without a listing are dropped
    fun parseDartCompanies(xml: String): Map<String, String> =
        Regex("<list>(.*?)</list>", RegexOption.DOT_MATCHES_ALL).findAllSparingly(xml).mapNotNull { m ->
            fun fieldOf(n: String) = Regex("<$n>\\s*([^<]*?)\\s*</$n>").find(m.groupValues[1])?.groupValues?.get(1).orEmpty()
            val boerse = fieldOf("stock_code").takeIf { it.length == 6 } ?: return@mapNotNull null
            val firma = fieldOf("corp_code").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            boerse to firma
        }.toMap()

    // „000“ data, „013“ no data; any other status (key, limit, maintenance) is no result
    fun parseDartStatus(text: String): String = runCatching { Json.parseToJsonElement(text).jsonObject.s("status") }.getOrDefault("")

    private fun parseDartNumber(s: String) = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    // Filings of the list: per line one change in share count. Role: chief executive (top), directors and
    // supervisory board (supervisory), major shareholders without office (closely associated), other management.
    fun parseDartTrades(text: String, kuerzel: String, ab: String): List<Geschaeft> = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        o["list"]?.jsonArray.orEmpty().map { it.jsonObject }.mapIndexedNotNull { i, m ->
            val delta = parseDartNumber(m.s("sp_stock_lmp_irds_cnt"))
            val tag = m.s("rcept_dt").take(10)
            if (delta == 0.0 || tag < ab) return@mapIndexedNotNull null
            val amt = m.s("isu_exctv_ofcps").trim().takeIf { it != "-" }.orEmpty()
            val halter = m.s("isu_main_shrholdr").trim().takeIf { it != "-" }.orEmpty()
            val r = when {
                amt.contains("대표") -> "S"
                amt.contains("이사") || amt.contains("감사") -> "A"
                amt.isBlank() && halter.isNotBlank() -> "N"
                else -> "F"
            }
            val nummer = m.s("rcept_no")
            Geschaeft(
                e = m.s("corp_name"), isin = "", p = m.s("repror").trim(), r = r, t = amt.ifBlank { halter }, i = "Aktie",
                art = if (delta > 0) "K" else "V", d = tag, v = tag, n = kotlin.math.abs(delta), w = "KRW", o = m.s("sp_stock_lmp_cnt").trim(),
                id = "DART-$nummer-$i", q = dartViewUrl(nummer), c = kuerzel,
            )
        }
    }.getOrDefault(emptyList())

    @Volatile private var dartFirmen: Pair<Long, Map<String, String>>? = null

    // Filings of a stock (kuerzel: six-digit exchange code) since ab; empty without key, null on service errors.
    suspend fun fetchDartTrades(netz: Netz, kuerzel: String, schluessel: String, ab: String): List<Geschaeft>? {
        if (!isValidDartKey(schluessel) || kuerzel.length != 6) return emptyList()
        val key = schluessel.trim()
        val firmen = dartFirmen?.takeIf { System.currentTimeMillis() - it.first < 7 * 24 * 3_600_000L }?.second
            ?: netz.bytes(dartCompaniesUrl(key))?.let { unzipDart(it) }?.let { parseDartCompanies(it) }?.takeIf { it.isNotEmpty() }
                ?.also { dartFirmen = System.currentTimeMillis() to it } ?: return null
        val firma = firmen[kuerzel] ?: return emptyList()
        val antwort = netz.text(dartFilingsUrl(firma, key), mapOf("Accept" to "application/json")) ?: return null
        return when (parseDartStatus(antwort)) {
            "000" -> parseDartTrades(antwort, kuerzel, ab)
            "013" -> emptyList()
            else -> null
        }
    }

    // ------------------------------------------------------------ Taiwan (TWSE OpenAPI, advance notices)

    // Open interface of the Taiwan Stock Exchange (Government Open Data License, source is credited). The daily list
    // „advance notice of share transfers by insiders“ (t187ap12_L) names directors, supervisors, managers,
    // major shareholders and related parties who want to sell shares, with share count and holding afterwards. These are announced
    // sales, not executed transactions; the list only contains the notices of the day.
    const val TWSE_SEITE = "https://openapi.twse.com.tw/"

    const val TWSE_VORAB = "https://openapi.twse.com.tw/v1/opendata/t187ap12_L"

    // Date in the Minguo calendar („1151113“ is 13.11.2026) as YYYY-MM-DD; empty for invalid input.
    fun parseTaiwanDate(s: String): String {
        val z = s.trim()
        if (z.length != 7 || !z.all { it.isDigit() }) return ""
        return "${z.take(3).toInt() + 1911}-${z.substring(3, 5)}-${z.substring(5, 7)}"
    }

    private fun parseTaiwanNumber(s: String) = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

    // Notices of the list for a stock (code: exchange code like „2330“). Role: managers (management), directors and
    // supervisors (supervisory), spouses, children and outside names (closely associated), major shareholder (closely associated).
    fun parseTaiwanTrades(text: String, code: String): List<Geschaeft> = runCatching {
        Json.parseToJsonElement(text).jsonArray.map { it.jsonObject }.mapIndexedNotNull { i, m ->
            if (m.s("公司代號").trim() != code) return@mapIndexedNotNull null
            val n = parseTaiwanNumber(m.s("預定轉讓總股數-自有持股")) + parseTaiwanNumber(m.s("預定轉讓總股數-保留運用決定權信託股數"))
            val tag = parseTaiwanDate(m.s("出表日期"))
            if (n <= 0.0 || tag.isEmpty()) return@mapIndexedNotNull null
            val stand = m.s("申報人身分").trim()
            val r = when {
                "配偶" in stand || "子女" in stand || "他人名義" in stand || "大股東" in stand -> "N"
                "經理人" in stand -> "F"
                "董事" in stand || "監察人" in stand -> "A"
                else -> "F"
            }
            val danach = parseTaiwanNumber(m.s("預定轉讓後持股-自有持股")) + parseTaiwanNumber(m.s("預定轉讓後持股-保留運用決定權信託股數"))
            Geschaeft(
                e = m.s("公司名稱").trim(), isin = "", p = m.s("姓名").trim(), r = r, t = stand, i = "Aktie, angemeldeter Verkauf",
                art = "V", d = tag, v = tag, n = n, w = "TWD", o = danach.toLong().toString(),
                id = "TWSE-$code-$tag-$i", q = TWSE_SEITE, c = code,
            )
        }
    }.getOrDefault(emptyList())

    // Today's notices of a stock; null if the service does not answer.
    suspend fun fetchTaiwanTrades(netz: Netz, code: String): List<Geschaeft>? {
        if (code.isBlank()) return emptyList()
        val antwort = netz.text(TWSE_VORAB, mapOf("Accept" to "application/json")) ?: return null
        return parseTaiwanTrades(antwort, code)
    }

    // ------------------------------------------------------------ Browser only

    // Exchanges whose insider filings can be viewed in the browser.
    val NUR_BROWSER: Map<String, String> = mapOf(
        "IL" to "https://maya.tase.co.il/en/reports/companies",
        "ID" to "https://www.idx.co.id/id/berita/pengumuman/",
        "BH" to "https://bahrainbourse.com/en/NEWS%20AND%20EVENTS/COMPANYANNOUNCEMENTS",
        "JM" to "https://www.jamstockex.com/",
        "TT" to "https://www.stockex.co.tt/",
        "PK" to "https://dps.psx.com.pk/announcements/companies",
        "HK" to "https://di.hkex.com.hk/di/NSSrchCorpList.aspx?src=MAIN&lang=EN&g_lang=en",
        "KR" to DART_SEITE,
        "JP" to "https://disclosure2.edinet-fsa.go.jp/",
        // Without an open, login-free interface: filing page of the authority or exchange
        "AT" to "https://www.fma.gv.at/en/capital-markets/supervision-of-issuers/disclosure-requirements/directorsdealings/",
        "TW" to "https://mops.twse.com.tw/",
        "SG" to "https://www.sgx.com/securities/company-announcements",
        "ZA" to "https://www.jse.co.za/services/market-data/sens",
        "PL" to "https://www.gpw.pl/komunikaty",
        "PT" to "https://www.cmvm.pt/",
        "IE" to "https://live.euronext.com/en/markets/dublin",
        "GR" to "https://athens.euronext.com/en",
        "GB" to "https://data.fca.org.uk/#/nsm/nationalstoragemechanism",
    ) + listOf("DK", "FI", "IS", "EE", "LV", "LT").associateWith { "https://www.nasdaqomxnordic.com/news/companynews" }

    // Country of a stock with insider filings only in the browser: home exchange (also via ADR), Yahoo suffix (.TA Tel Aviv,
    // .JK Jakarta, .KA Karachi, .L London) or ISIN.
    fun browserOnlyLink(symbol: String, isin: String): String? {
        val s = symbol.uppercase()
        // Irish ISINs are also carried by US companies (SEC): the link only applies to stocks in Dublin
        fun ok(l: String) = l in NUR_BROWSER && (l != "IE" || s.endsWith(".IR"))
        InsiderBehoerde.domicileCountry(s, isin, Catalog.countryOfSymbol(symbol), Gleif.countryOf(isin))?.takeIf { ok(it) }?.let { return it }
        exchangeOf(s, isin)?.first?.takeIf { ok(it) }?.let { return it }
        return when {
            s.endsWith(".TW") || s.endsWith(".TWO") -> "TW"
            s.endsWith(".SI") -> "SG"
            s.endsWith(".JO") -> "ZA"
            s.endsWith(".WA") -> "PL"
            s.endsWith(".LS") -> "PT"
            s.endsWith(".IR") -> "IE"
            s.endsWith(".AT") -> "GR"
            s.endsWith(".VI") -> "AT"
            s.endsWith(".L") || s.endsWith(".IL") -> "GB"
            s.endsWith(".TA") -> "IL"
            s.endsWith(".JK") -> "ID"
            s.endsWith(".KA") -> "PK"
            isin.length == 12 && ok(isin.take(2).uppercase()) -> isin.take(2).uppercase()
            else -> null
        }
    }

    // ------------------------------------------------------------ Canada (SEDI, link only)

    const val SEDI = "https://www.sedi.ca/sedi/SVTItdController?locale=en_CA"

    // ------------------------------------------------------------ Mapping via the Yahoo symbol

    // Country and identifier on the home exchange for stocks fetched per stock: IN (NSE symbol), HK (code), AU (ASX code, mapping only, no fetch).
    // ADRs and OTC tickers of large stocks whose insiders file on the home exchange.
    private val ADR = mapOf(
        "TCEHY" to ("HK" to "700"), "TCTZF" to ("HK" to "700"), "BABA" to ("HK" to "9988"), "BABAF" to ("HK" to "9988"),
        "JD" to ("HK" to "9618"), "BIDU" to ("HK" to "9888"), "NTES" to ("HK" to "9999"), "BYDDY" to ("HK" to "1211"),
        "BYDDF" to ("HK" to "1211"), "XIACY" to ("HK" to "1810"), "XIACF" to ("HK" to "1810"), "MPNGY" to ("HK" to "3690"),
        "MPNGF" to ("HK" to "3690"), "LI" to ("HK" to "2015"), "NIO" to ("HK" to "9866"), "XPEV" to ("HK" to "9868"),
        "AAGIY" to ("HK" to "1299"), "LNVGY" to ("HK" to "992"), "GELYY" to ("HK" to "175"), "ANPDY" to ("HK" to "2020"),
        "INFY" to ("IN" to "INFY"), "WIT" to ("IN" to "WIPRO"), "HDB" to ("IN" to "HDFCBANK"), "IBN" to ("IN" to "ICICIBANK"),
        "RDY" to ("IN" to "DRREDDY"), "TTM" to ("IN" to "TATAMOTORS"),
        "BHP" to ("AU" to "BHP"), "WDS" to ("AU" to "WDS"), "JHX" to ("AU" to "JHX"),
    )

    // Since 5.91 also the European countries from InsiderEuropa (by exchange suffix or ISIN).
    fun exchangeOf(symbol: String, isin: String = ""): Pair<String, String>? {
        val s = symbol.uppercase()
        ADR[s]?.let { return it }
        return when {
            s.endsWith(".NS") -> "IN" to s.removeSuffix(".NS")
            s.endsWith(".BO") -> "IN" to s.removeSuffix(".BO")
            s.endsWith(".HK") -> "HK" to s.removeSuffix(".HK").trimStart('0').ifEmpty { "0" }
            s.endsWith(".AX") -> "AU" to s.removeSuffix(".AX")
            s.endsWith(".SA") -> "BR" to s.removeSuffix(".SA")
            s.endsWith(".TW") -> "TW" to s.removeSuffix(".TW")
            s.endsWith(".KS") -> "KR" to s.removeSuffix(".KS")
            s.endsWith(".KQ") -> "KR" to s.removeSuffix(".KQ")
            s.endsWith(".TO") || s.endsWith(".V") || s.endsWith(".NE") || s.endsWith(".CN") -> "CA" to s.substringBefore('.')
            else -> InsiderEuropa.exchangeOf(s, isin)
        }
    }

    // Countries since 5.91: the app fetches Sri Lanka and Oman per stock, Egypt, Nigeria and Kuwait come from
    // files imported by the user (RegisterImportWelt).
    val NEU = setOf("LK", "OM", "EG", "NG", "KW", "QA", "KR")

    // Like boerse, additionally with these countries: Yahoo suffixes .CM (Colombo, „JKH-N0000.CM“ is called
    // „JKH.N0000“ on the CSE), .CA (Cairo), .KW, .QA, otherwise the ISIN (Oman and Nigeria have no prices on Yahoo).
    // The issuer's home state takes precedence over the exchange (InsiderBehoerde): secondary listings get the filings of the
    // home authority. Countries with their own card (US, DE) and the country snapshots (SE, FR, NL, CH, GB) return null, their
    // filings go via the ISIN. For a secondary listing the identifier is the ISIN.
    fun placeOffset(symbol: String, isin: String, katalogLand: String = Catalog.countryOfSymbol(symbol), gleifLand: String = Gleif.countryOf(isin)): Pair<String, String>? {
        val nachBoerse = regionForExchange(symbol, isin)
        val sitz = InsiderBehoerde.domicileCountry(symbol, isin, katalogLand, gleifLand) ?: return nachBoerse
        // Depositary receipts with a US ISIN (ADR) keep the home exchange
        if (sitz == "US" && ADR.containsKey(symbol.uppercase())) return nachBoerse
        if (sitz in InsiderBehoerde.EIGENE_KARTEN) return null
        if (sitz !in InsiderBehoerde.JE_AKTIE) return nachBoerse
        val kennung = nachBoerse?.takeIf { it.first == sitz }?.second
            ?: if (isin.length == 12) isin.uppercase() else symbol.uppercase().substringBefore('.')
        return sitz to kennung
    }

    // Chain of authorities of a stock: first the home state, then the authority of the exchange suffix if it is a different one
    // (Frontline in Oslo with seat in Cyprus: CY, without a hit NO). Empty if the stock runs via a country register or
    // the SEC.
    fun candidatesFor(symbol: String, isin: String, katalogLand: String = Catalog.countryOfSymbol(symbol), gleifLand: String = Gleif.countryOf(isin)): List<Pair<String, String>> {
        val erste = placeOffset(symbol, isin, katalogLand, gleifLand) ?: return emptyList()
        return listOfNotNull(erste, regionForExchange(symbol, isin)).distinctBy { it.first }
    }

    // Country and identifier by home exchange, Yahoo suffix or ISIN (fallback if the home state has no source)
    private fun regionForExchange(symbol: String, isin: String): Pair<String, String>? {
        exchangeOf(symbol, isin)?.let { return it }
        val s = symbol.uppercase()
        return when {
            s.endsWith(".CM") -> "LK" to s.removeSuffix(".CM").replace('-', '.')
            s.endsWith(".CA") -> "EG" to s.removeSuffix(".CA")
            s.endsWith(".KW") -> "KW" to s.removeSuffix(".KW")
            s.endsWith(".QA") -> "QA" to s.removeSuffix(".QA")
            isin.length == 12 && isin.take(2).uppercase() in setOf("OM", "NG", "LK", "EG", "KW", "QA", "BR") -> isin.take(2).uppercase() to isin.uppercase()
            else -> null
        }
    }

    // New filings of a stock since ab (without a previous state: the last 90 days, in Hong Kong one year).
    // A BSE code (symbol with .BO) has no fetch; for it there are only imported filings.
    suspend fun fetchOrGet(netz: Netz, symbol: String, isin: String, firma: String, heute: java.time.LocalDate, ab: java.time.LocalDate? = null): Pair<String, List<Geschaeft>>? {
        val (land, code) = placeOffset(symbol, isin) ?: return null
        return fetchCountryTrades(netz, land, code, isin, firma, heute, ab)
    }

    // Like holen, for a specific country of the chain (kandidaten)
    suspend fun fetchCountryTrades(
        netz: Netz, land: String, code: String, isin: String, firma: String, heute: java.time.LocalDate, ab: java.time.LocalDate? = null, dartSchluessel: String = "",
    ): Pair<String, List<Geschaeft>>? {
        val bis = heute.toString()
        val liste = when (land) {
            // India only from the BSE import, Hong Kong only as a link (5.94)
            "IN", "HK" -> emptyList()
            "AU" -> emptyList() // import only
            // Sri Lanka only with CSE symbol, Oman only with ISIN
            "LK" -> if (code.contains('.') && code.length < 12) fetchCseTrades(netz, code, (ab ?: heute.minusDays(365)).toString()) else emptyList()
            "OM" -> if (isin.length == 12) fetchMcdTrades(netz, isin.uppercase(), bis) else emptyList()
            // Kuwait (5.92) only with exchange ticker, via the RSS service
            "KW" -> if (code.length < 12) fetchKuwaitTrades(netz, code, mapOf("User-Agent" to Ersatzabrufe.KENNUNG)) else emptyList()
            // Brazil: open data of the CVM, mapping via the company name
            "BR" -> fetchCvmTrades(netz, firma, ab ?: heute.minusDays(365), heute)
            // Taiwan: advance notices of sales (TWSE OpenAPI), only stocks of the main board
            "TW" -> fetchTaiwanTrades(netz, code)
            // South Korea only with the user's key
            "KR" -> fetchDartTrades(netz, code, dartSchluessel, (ab ?: heute.minusDays(365)).toString())
            else -> emptyList()
        } ?: return null
        return land to liste.map { if (it.c.isBlank()) it.copy(c = code) else it }
    }

    // Make company names comparable („Karur Vysya Bank Ltd“ and „Karur Vysya Bank Limited“).
    fun name(s: String): String = s.lowercase().replace("&", " and ").replace(Regex("[^a-z0-9 ]"), " ")
        .split(' ').filter { it.isNotBlank() && it !in setOf("ltd", "limited", "the", "co", "company", "corp", "corporation", "inc", "plc", "holdings", "holding", "group") }
        .joinToString(" ")

    // Whether a transaction from the country snapshot belongs to this stock: via the identifier, the ISIN or in India the name.
    fun fitsTo(g: Geschaeft, land: String, code: String, isin: String, firma: String): Boolean = when {
        g.c.isNotBlank() && g.c.equals(code, true) -> true
        isin.length == 12 && g.isin == isin -> true
        // Imported Appendix 3Y (since 5.91) name no ASX ticker, only the name
        (land == "IN" || land == "CA" || land == "AU" || land == "BR" || land in NEU) && firma.isNotBlank() -> name(g.e).let { it.isNotEmpty() && it == name(firma) }
        else -> false
    }
}
