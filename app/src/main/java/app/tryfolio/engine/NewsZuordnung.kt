package app.tryfolio.engine

import app.tryfolio.market.Gleichwerte
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

// [0.86] Gehoert eine Meldung zu diesem Wertpapier? Nachrichten kommen ueber den Namen (Google News, Namenstreffer in Listen),
// und viele Firmen teilen sich einen Grundnamen (Firma, Inc. in den USA, Firma AB in Schweden). Die Zuordnung nach Namen
// allein reicht dann nicht. Drei Merkmale entscheiden, fuer jede Firma gleich:
// 1. Rechtsform direkt hinter dem Namen ("Nordlicht AB"): passt sie nicht zum Land der Firma, gehoert die Meldung einer anderen.
// 2. Betrag in einer Waehrung bei einer Meldung zu Kursziel, Einstufung oder Kurs: die Waehrung muss zur Handelswaehrung oder zum
//    Land der Firma passen ("150 Kronen" gehoert nicht zu einer US-Firma in Dollar).
// 3. Ist der Name mehrdeutig, zaehlt eine Meldung aus der Namenssuche nur mit eindeutigem Merkmal: Kuerzel oder Boerse, passende
//    Rechtsform oder ein Betrag in der Waehrung der Firma.
// Ein eindeutiges Merkmal (Kuerzel, passende Rechtsform) schlaegt die Waehrungsregel. Ohne bekanntes Land der Firma greifen die
// Regeln 1 und 2 nicht, die Meldung bleibt dann stehen.
object NewsZuordnung {

    class Kontext(
        val stamm: List<String>,
        val symbol: String,
        // Zulaessige Waehrungen (ISO): Handelswaehrung, Berichtswaehrung und die der Laender der Firma
        val waehrungen: Set<String>,
        // Laender (ISO-2) der Firma aus ISIN, Boersenendung und Rechtsform; leer = unbekannt
        val laender: Set<String>,
        val mehrdeutig: Boolean = false,
    ) {
        internal val namensmuster: String? by lazy { BullBear.firmaNamen(stamm).firstOrNull()?.pattern }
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

    private fun formLaender(form: String): Set<String> = FORM_LAENDER[form.replace(".", "").uppercase()].orEmpty()

    // Rechtsform am Ende des eigenen Namens ("Nordlicht, Inc.", "Nordlicht AB (publ)")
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

    // Handelswaehrung einheitlich: GBp (Pence), GBX und GBP sind Pfund, ILA und ZAc sind Schekel und Rand
    fun waehrung(w: String?): String? {
        val t = w?.trim().orEmpty()
        if (t.isEmpty()) return null
        return when (t) { "GBp", "GBX", "GBP", "GBPence" -> "GBP"; "ILA" -> "ILS"; "ZAc", "ZAC" -> "ZAR"; else -> t.uppercase() }
    }

    // Laender aus ISIN, Boersenendung des Kuerzels und Rechtsform des Namens
    fun laender(name: String, symbol: String, isin: String = ""): Set<String> {
        val l = LinkedHashSet<String>()
        if (isin.length == 12 && isin.take(2).all { it in 'A'..'Z' || it in 'a'..'z' }) l += isin.take(2).uppercase()
        if ('.' in symbol) BOERSE_LAND[symbol.substringAfterLast('.').uppercase()]?.let { l += it }
        NAMENSFORM.find(name.trim())?.groupValues?.get(1)?.let { l += formLaender(it) }
        return l
    }

    fun kontext(name: String, symbol: String, isin: String, handelswaehrungen: Collection<String?>, mehrdeutig: Boolean = false): Kontext? {
        val stamm = Gleichwerte.stamm(name)
        if (stamm.isEmpty()) return null
        val laender = laender(name, symbol, isin)
        val w = LinkedHashSet<String>()
        handelswaehrungen.mapNotNullTo(w) { waehrung(it) }
        laender.mapNotNullTo(w) { LAND_WAEHRUNG[it] }
        return Kontext(stamm, symbol, w, laender, mehrdeutig)
    }

    // ---- Betraege in Meldungen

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

    // Je Betrag die moeglichen Waehrungen
    internal fun betraege(text: String): List<Set<String>> {
        val aus = ArrayList<Set<String>>()
        NACH_ZAHL.findAll(text).forEach { m -> WOERTER[m.groupValues[1].lowercase()]?.let { aus += it } }
        VOR_ZAHL.findAll(text).forEach { m ->
            val t = m.groupValues[1]
            val codes = VOR_SONDER[t] ?: WOERTER[t.lowercase().trimEnd('.')] ?: if (t.length == 3 && t == t.uppercase()) setOf(t) else null
            codes?.let { aus += it }
        }
        return aus
    }

    // Meldungen zu Kursziel, Einstufung und Kurs: dort steht der Betrag in der Waehrung der Notierung
    private val KURSBEZUG = Regex(
        "(?i)kursziel|price target|target price|\\bziel\\b|fair value|fairer wert|per share|je aktie|pro aktie|share price|aktienkurs|stock price|dividend|empfehlung|" +
            "recommend|rating|upgrade|downgrade|hochgestuft|abgestuft|outperform|overweight|underweight|initiates coverage|reiterates|analyst",
    )

    private fun entakzentuiert(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    // Rechtsformen, die direkt hinter dem Namen der Firma stehen, je als Laenderliste
    internal fun formenNachName(text: String, k: Kontext): List<Set<String>> =
        k.formRegex?.findAll(text)?.map { formLaender(it.groupValues[1]) }?.filter { it.isNotEmpty() }?.toList().orEmpty()

    // Ob die Meldung zum Wertpapier passt. ausSuche: die Meldung stammt aus einer Namenssuche (Google News), nicht von der
    // Kennung des Wertpapiers; nur dann greift die Regel fuer mehrdeutige Namen.
    fun passt(titel: String, text: String, k: Kontext, ausSuche: Boolean = false): Boolean {
        val roh = entakzentuiert(if (text.isBlank()) titel else "$titel $text")
        var eindeutig = k.kuerzelRegex?.containsMatchIn(roh) == true
        if (k.laender.isNotEmpty()) {
            val formen = formenNachName(roh, k)
            if (formen.isNotEmpty()) {
                if (formen.none { f -> f.any { it in k.laender } }) return false
                eindeutig = true
            }
        }
        val betraege = betraege(roh)
        val vertraeglich = betraege.any { b -> b.any { it in k.waehrungen } }
        if (!eindeutig && k.laender.isNotEmpty() && k.waehrungen.isNotEmpty() && betraege.isNotEmpty() && !vertraeglich && KURSBEZUG.containsMatchIn(roh)) return false
        if (k.mehrdeutig && ausSuche && !eindeutig && !vertraeglich) return false
        return true
    }

    // ---- Mehrdeutige Namen

    private val mehrdeutigGemerkt = ConcurrentHashMap.newKeySet<String>()

    private fun stammSchluessel(stamm: List<String>) = stamm.joinToString(" ")

    // Zwei Firmen mit gleichem Grundnamen, deren Laender (Boerse, Rechtsform) sich nicht ueberschneiden
    fun andereFirma(name1: String, symbol1: String, name2: String, symbol2: String): Boolean {
        val a = laender(name1, symbol1)
        val b = laender(name2, symbol2)
        return a.isNotEmpty() && b.isNotEmpty() && a.none { it in b }
    }

    fun mehrdeutigMerken(stamm: List<String>) { if (stamm.isNotEmpty()) mehrdeutigGemerkt += stammSchluessel(stamm) }

    // Ob andere Firmen des Katalogs (oder gemerkte Suchtreffer) denselben Grundnamen tragen
    fun mehrdeutig(name: String, symbol: String, isin: String, katalog: Iterable<app.tryfolio.data.Instrument>): Boolean {
        val stamm = Gleichwerte.stamm(name)
        if (stamm.isEmpty()) return false
        if (stammSchluessel(stamm) in mehrdeutigGemerkt) return true
        val eigene = laender(name, symbol, isin)
        return katalog.any { i ->
            i.symbol != symbol && i.type == app.tryfolio.data.AssetType.STOCK && !(isin.isNotBlank() && i.isin == isin) &&
                i.name.contains(stamm[0], ignoreCase = true) && Gleichwerte.stamm(i.name) == stamm &&
                laender(i.name, i.symbol, i.isin).let { a -> eigene.isEmpty() || a.isEmpty() || a.none { it in eigene } }
        }
    }

    // ---- Zuordnung ueber Namensbegriffe (Wichtig.trifft): Depot und Merkliste, Wichtig-Markierung, Mitteilungen

    private val register = ConcurrentHashMap<String, Map<String, Kontext>>()

    // Namensbegriff (Wichtig.depotBegriffe) -> Firmen dieses Namens mit ihrem Land; mehrere Firmen je Begriff sind moeglich
    fun registrieren(begriff: String, k: Kontext) {
        val schluessel = begriff.lowercase()
        register.merge(schluessel, mapOf(k.symbol to k)) { alt, neu -> alt + neu }
    }

    fun begriffVertraeglich(titel: String, begriff: String): Boolean {
        val ks = register[begriff.lowercase()]?.values ?: return true
        return ks.any { passt(titel, "", it, ausSuche = false) }
    }

    internal fun leeren() { register.clear(); mehrdeutigGemerkt.clear() }
}
