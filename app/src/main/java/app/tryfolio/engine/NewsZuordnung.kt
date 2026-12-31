package app.tryfolio.engine

import app.tryfolio.market.Gleichwerte
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

// [0.86] Does a report belong to this security? News come via the name (Google News, name hits in lists),
// and many companies share a base name (Firma, Inc. in the US, Firma AB in Sweden). Assignment by name
// alone is then not enough. Three features decide, the same for every company:
// 1. Legal form directly after the name ("Nordlicht AB"): if it does not fit the company's country, the report belongs to another.
// 2. Amount in a currency in a report on price target, rating or price: the currency must fit the trading currency or the
//    company's country ("150 Kronen" does not belong to a US company in dollars).
// 3. If the name is ambiguous, a report from the name search only counts with an unambiguous feature: ticker or exchange, matching
//    legal form or an amount in the company's currency.
// An unambiguous feature (ticker, matching legal form) beats the currency rule. Without a known country of the company
// rules 1 and 2 do not apply, the report then stays.
object NewsZuordnung {

    class Kontext(
        val stamm: List<String>,
        val symbol: String,
        // Permitted currencies (ISO): trading currency, reporting currency and that of the company's countries
        val waehrungen: Set<String>,
        // Countries (ISO-2) of the company from ISIN, exchange suffix and legal form; empty = unknown
        val laender: Set<String>,
        val mehrdeutig: Boolean = false,
    ) {
        internal val namensmuster: String? by lazy { BullBear.companyNamePatterns(stamm).firstOrNull()?.pattern }
        internal val formRegex: Regex? by lazy { namensmuster?.let { Regex("(?<![\\p{L}\\d])(?i:$it)[,.]?\\s+($FORMEN)(?![\\p{L}\\d])") } }
        internal val kuerzelRegex: Regex? by lazy {
            val b = symbol.substringBefore('.').uppercase()
            if (b.length < 2 || !b.all { it.isLetterOrDigit() }) null
            else Regex("(?:\\$|[A-Za-z][A-Za-z ]{1,20}:\\s?|\\()\\s?" + Regex.escape(b) + "(?![\\p{L}\\d])")
        }
    }

    private const val FORMEN = "Inc|INC|Corp|CORP|Corporation|LLC|AB|ASA|A/S|Oyj|PLC|plc|Plc|AG|NV|N\\.V|BV|B\\.V|SpA|S\\.p\\.A|GmbH|KGaA"

    private val FORM_LAENDER: Map<String, Set<String>> = mapOf(
        "INC" to setOf("US", "CA"), "CORP" to setOf("US", "CA"), "CORPORATION" to setOf("US", "CA"), "LLC" to setOf("US"),
        "AB" to setOf("SE"), "ASA" to setOf("NO"), "A/S" to setOf("DK"), "OYJ" to setOf("FI"),
        "PLC" to setOf("GB", "IE", "JE", "GG", "IM"), "AG" to setOf("DE", "CH", "AT", "LI"), "NV" to setOf("NL", "BE"), "BV" to setOf("NL"),
        "SPA" to setOf("IT"), "GMBH" to setOf("DE", "AT", "CH"), "KGAA" to setOf("DE"),
    )

    private fun formCountries(form: String): Set<String> = FORM_LAENDER[form.replace(".", "").uppercase()].orEmpty()

    // Legal form at the end of the own name ("Nordlicht, Inc.", "Nordlicht AB (publ)")
    private val NAMENSFORM = Regex("(?i)[,\\s](Inc|Corp|Corporation|LLC|AB|ASA|A/S|Oyj|plc|AG|N\\.?V|B\\.?V|S\\.?p\\.?A|GmbH|KGaA)\\.?(?:\\s*\\(publ\\))?\\s*$")

    private val BOERSE_LAND: Map<String, String> = mapOf(
        "ST" to "SE", "OL" to "NO", "CO" to "DK", "HE" to "FI", "L" to "GB", "IL" to "GB", "DE" to "DE", "F" to "DE", "SG" to "DE", "PA" to "FR",
        "AS" to "NL", "BR" to "BE", "MI" to "IT", "MC" to "ES", "LS" to "PT", "VI" to "AT", "SW" to "CH", "TO" to "CA", "V" to "CA", "CN" to "CA",
        "AX" to "AU", "T" to "JP", "HK" to "HK", "SS" to "CN", "SZ" to "CN", "KS" to "KR", "KQ" to "KR", "NS" to "IN", "BO" to "IN", "TW" to "TW",
        "SI" to "SG", "SA" to "BR", "MX" to "MX", "JO" to "ZA", "IR" to "IE", "TA" to "IL", "WA" to "PL", "PR" to "CZ", "BD" to "HU", "IS" to "TR",
        "AT" to "GR", "NZ" to "NZ",
    )

    private val LAND_WAEHRUNG: Map<String, String> = mapOf(
        "US" to "USD", "CA" to "CAD", "SE" to "SEK", "NO" to "NOK", "DK" to "DKK", "FI" to "EUR", "GB" to "GBP", "JE" to "GBP", "GG" to "GBP", "IM" to "GBP",
        "IE" to "EUR", "DE" to "EUR", "FR" to "EUR", "NL" to "EUR", "BE" to "EUR", "IT" to "EUR", "ES" to "EUR", "PT" to "EUR", "AT" to "EUR",
        "GR" to "EUR", "LU" to "EUR", "CH" to "CHF", "LI" to "CHF", "AU" to "AUD", "NZ" to "NZD", "JP" to "JPY", "HK" to "HKD", "CN" to "CNY", "KR" to "KRW",
        "IN" to "INR", "TW" to "TWD", "SG" to "SGD", "BR" to "BRL", "MX" to "MXN", "ZA" to "ZAR", "IL" to "ILS", "PL" to "PLN", "CZ" to "CZK",
        "HU" to "HUF", "TR" to "TRY", "IS" to "ISK",
    )

    // Trading currency unified: GBp (pence), GBX and GBP are pounds, ILA and ZAc are shekel and rand
    fun currencyOf(w: String?): String? {
        val t = w?.trim().orEmpty()
        if (t.isEmpty()) return null
        return when (t) { "GBp", "GBX", "GBP", "GBPence" -> "GBP"; "ILA" -> "ILS"; "ZAc", "ZAC" -> "ZAR"; else -> t.uppercase() }
    }

    // Countries from ISIN, exchange suffix of the ticker and legal form of the name
    fun countriesOf(name: String, symbol: String, isin: String = ""): Set<String> {
        val l = LinkedHashSet<String>()
        if (isin.length == 12 && isin.take(2).all { it in 'A'..'Z' || it in 'a'..'z' }) l += isin.take(2).uppercase()
        if ('.' in symbol) BOERSE_LAND[symbol.substringAfterLast('.').uppercase()]?.let { l += it }
        NAMENSFORM.find(name.trim())?.groupValues?.get(1)?.let { l += formCountries(it) }
        return l
    }

    fun isInContext(name: String, symbol: String, isin: String, handelswaehrungen: Collection<String?>, mehrdeutig: Boolean = false): Kontext? {
        val stamm = Gleichwerte.stemOf(name)
        if (stamm.isEmpty()) return null
        val laender = countriesOf(name, symbol, isin)
        val w = LinkedHashSet<String>()
        handelswaehrungen.mapNotNullTo(w) { currencyOf(it) }
        laender.mapNotNullTo(w) { LAND_WAEHRUNG[it] }
        return Kontext(stamm, symbol, w, laender, mehrdeutig)
    }

    // ---- Amounts in reports

    private const val D = "\\$"
    private val DOLLAR = setOf("USD", "CAD", "AUD", "NZD", "HKD", "SGD")
    private val KRONE = setOf("SEK", "NOK", "DKK", "CZK", "ISK")

    private val WOERTER: Map<String, Set<String>> = buildMap {
        fun w(codes: Set<String>, vararg t: String) { t.forEach { put(it, codes) } }
        w(setOf("EUR"), "euro", "euros", "eur", "€")
        w(setOf("USD"), "usd", "us-dollar", "us-dollars")
        w(DOLLAR, "dollar", "dollars", "$")
        w(setOf("CAD"), "cad"); w(setOf("AUD"), "aud"); w(setOf("NZD"), "nzd"); w(setOf("HKD"), "hkd"); w(setOf("SGD"), "sgd")
        w(setOf("GBP"), "gbp", "gbx", "pound", "pounds", "pfund", "pence", "sterling", "£")
        w(setOf("CHF"), "chf", "franken", "franc", "francs")
        w(setOf("JPY", "CNY"), "yen", "¥")
        w(setOf("JPY"), "jpy")
        w(setOf("CNY"), "cny", "yuan", "renminbi", "rmb")
        w(setOf("SEK"), "sek", "kronor"); w(setOf("NOK"), "nok"); w(setOf("DKK"), "dkk"); w(setOf("CZK"), "czk"); w(setOf("ISK"), "isk")
        w(setOf("NOK", "DKK"), "kroner")
        w(KRONE, "kronen", "krone", "kr", "crown", "crowns")
        w(setOf("PLN"), "pln", "zloty", "zł"); w(setOf("HUF"), "huf", "forint")
        w(setOf("INR"), "inr", "rupee", "rupees", "rupien", "₹"); w(setOf("KRW"), "krw", "₩")
        w(setOf("BRL"), "brl", "reais"); w(setOf("MXN"), "mxn"); w(setOf("ZAR"), "zar"); w(setOf("TRY"), "lira")
        w(setOf("ILS"), "ils", "shekel", "shekels"); w(setOf("RUB"), "rub", "rubel"); w(setOf("AED"), "aed"); w(setOf("SAR"), "sar")
        w(setOf("TWD"), "twd"); w(setOf("THB"), "thb", "baht"); w(setOf("MYR"), "myr", "ringgit"); w(setOf("IDR"), "idr")
    }

    private val ZAHL = "\\d[\\d.,'’]*"
    private val EINHEIT = "(?:\\s?(?:mio|mrd|mill|million|millionen|milliarde|milliarden|billion|billionen|bn|mn|m|k|tsd|thousand)\\.?)?"
    private val NACH_ZAHL = Regex(
        "(?<![\\p{L}\\d])" + ZAHL + EINHEIT + "\\s?(" + WOERTER.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")(?![\\p{L}\\d])",
        RegexOption.IGNORE_CASE,
    )
    private val VOR_ZAHL = Regex(
        "(?<![\\p{L}\\d])(US$D|NZ$D|HK$D|C$D|A$D|S$D|R$D|[$D€£¥₹₩]|(?:EUR|USD|GBP|CHF|JPY|CNY|SEK|NOK|DKK|CZK|PLN|HUF|CAD|AUD|NZD|HKD|SGD|INR|KRW|BRL|MXN|ZAR|TRY|ILS|RUB|AED|SAR|TWD|THB|MYR|IDR|ISK)|(?i:kr)\\.?)\\s?" + ZAHL,
    )

    private val VOR_SONDER: Map<String, Set<String>> = mapOf(
        "US$" to setOf("USD"), "NZ$" to setOf("NZD"), "HK$" to setOf("HKD"), "C$" to setOf("CAD"), "A$" to setOf("AUD"), "S$" to setOf("SGD"), "R$" to setOf("BRL"),
    )

    // Per amount the possible currencies
    internal fun amountsOf(text: String): List<Set<String>> {
        val aus = ArrayList<Set<String>>()
        NACH_ZAHL.findAll(text).forEach { m -> WOERTER[m.groupValues[1].lowercase()]?.let { aus += it } }
        VOR_ZAHL.findAll(text).forEach { m ->
            val t = m.groupValues[1]
            val codes = VOR_SONDER[t] ?: WOERTER[t.lowercase().trimEnd('.')] ?: if (t.length == 3 && t == t.uppercase()) setOf(t) else null
            codes?.let { aus += it }
        }
        return aus
    }

    // Reports on price target, rating and price: there the amount is in the currency of the listing
    private val KURSBEZUG = Regex(
        "(?i)kursziel|price target|target price|\\bziel\\b|fair value|fairer wert|per share|je aktie|pro aktie|share price|aktienkurs|stock price|dividend|empfehlung|" +
            "recommend|rating|upgrade|downgrade|hochgestuft|abgestuft|outperform|overweight|underweight|initiates coverage|reiterates|analyst",
    )

    private fun deaccented(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    // Legal forms that stand directly after the company name, each with a country list
    internal fun legalFormsAfterName(text: String, k: Kontext): List<Set<String>> =
        k.formRegex?.findAll(text)?.map { formCountries(it.groupValues[1]) }?.filter { it.isNotEmpty() }?.toList().orEmpty()

    // Whether the report fits the security. ausSuche: the report comes from a name search (Google News), not from the
    // identifier of the security; only then does the rule for ambiguous names apply.
    fun fitsTo(titel: String, text: String, k: Kontext, ausSuche: Boolean = false): Boolean {
        val roh = deaccented(if (text.isBlank()) titel else "$titel $text")
        var eindeutig = k.kuerzelRegex?.containsMatchIn(roh) == true
        if (k.laender.isNotEmpty()) {
            val formen = legalFormsAfterName(roh, k)
            if (formen.isNotEmpty()) {
                if (formen.none { f -> f.any { it in k.laender } }) return false
                eindeutig = true
            }
        }
        val betraege = amountsOf(roh)
        val vertraeglich = betraege.any { b -> b.any { it in k.waehrungen } }
        if (!eindeutig && k.laender.isNotEmpty() && k.waehrungen.isNotEmpty() && betraege.isNotEmpty() && !vertraeglich && KURSBEZUG.containsMatchIn(roh)) return false
        if (k.mehrdeutig && ausSuche && !eindeutig && !vertraeglich) return false
        return true
    }

    // ---- Ambiguous names

    private val mehrdeutigGemerkt = ConcurrentHashMap.newKeySet<String>()

    private fun stemKey(stamm: List<String>) = stamm.joinToString(" ")

    // Two companies with the same base name whose countries (exchange, legal form) do not overlap
    fun isDifferentCompany(name1: String, symbol1: String, name2: String, symbol2: String): Boolean {
        val a = countriesOf(name1, symbol1)
        val b = countriesOf(name2, symbol2)
        return a.isNotEmpty() && b.isNotEmpty() && a.none { it in b }
    }

    fun cacheAmbiguous(stamm: List<String>) { if (stamm.isNotEmpty()) mehrdeutigGemerkt += stemKey(stamm) }

    // Whether other companies of the catalog (or remembered search hits) carry the same base name
    fun isAmbiguousName(name: String, symbol: String, isin: String, katalog: Iterable<app.tryfolio.data.Instrument>): Boolean {
        val stamm = Gleichwerte.stemOf(name)
        if (stamm.isEmpty()) return false
        if (stemKey(stamm) in mehrdeutigGemerkt) return true
        val eigene = countriesOf(name, symbol, isin)
        return katalog.any { i ->
            i.symbol != symbol && i.type == app.tryfolio.data.AssetType.STOCK && !(isin.isNotBlank() && i.isin == isin) &&
                i.name.contains(stamm[0], ignoreCase = true) && Gleichwerte.stemOf(i.name) == stamm &&
                countriesOf(i.name, i.symbol, i.isin).let { a -> eigene.isEmpty() || a.isEmpty() || a.none { it in eigene } }
        }
    }

    // ---- Assignment via name terms (Wichtig.trifft): portfolio and watchlist, important marking, notifications

    private val register = ConcurrentHashMap<String, Map<String, Kontext>>()

    // Name term (Wichtig.portfolioSearchTerms) -> companies of this name with their country; several companies per term are possible
    fun registerTerm(begriff: String, k: Kontext) {
        val schluessel = begriff.lowercase()
        register.merge(schluessel, mapOf(k.symbol to k)) { alt, neu -> alt + neu }
    }

    fun isTermCompatible(titel: String, begriff: String): Boolean {
        val ks = register[begriff.lowercase()]?.values ?: return true
        return ks.any { fitsTo(titel, "", it, ausSuche = false) }
    }

    internal fun clearAll() { register.clear(); mehrdeutigGemerkt.clear() }
}
