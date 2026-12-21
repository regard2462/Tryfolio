package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.Reader
import java.time.LocalDate

// [0.88 wave 3] ESEF financial statements of European companies from filings.xbrl.org (XBRL International). Terms of use of the site
// (https://filings.xbrl.org/docs/about): "At present, there are no restrictions on the ways that the data can be used." The API
// (https://filings.xbrl.org/docs/api) is free, the operator can change, limit or discontinue it. The app calls only if Yahoo
// leaves revenue, earnings, equity or debt empty, with a pause of at least two seconds, and aborts on 403 or 429.
// Here are only addresses, readers and the calculation (without network); the fetch is in EsefAbruf.kt.
// The path: ISIN, GLEIF (CC0) to the LEI, then the filings of the LEI, then the xBRL-JSON file of the latest statement.
object EsefRueckfall {
    const val BASIS = "https://filings.xbrl.org"
    const val QUELLE_NAME = "filings.xbrl.org"
    const val QUELLE_SEITE = "https://filings.xbrl.org/docs/about"
    const val PAUSE_MS = 2_000L
    const val SPERRE = "q:esef"

    // Period after which a stored statement is fetched again, and the shorter period after an empty fetch
    const val GUELTIG_MS = 14L * 86_400_000L
    const val LEER_MS = 3L * 86_400_000L

    // Countries with the ESEF obligation: EU, EEA and United Kingdom
    private val EUROPA = setOf(
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IS", "IE", "IT", "LV", "LI", "LT", "LU", "MT", "NL", "NO",
        "PL", "PT", "RO", "SK", "SI", "ES", "SE", "GB",
    )

    fun isEuropeanIsin(isin: String): Boolean = isin.length == 12 && isin.take(2).uppercase() in EUROPA

    // One of the four fields is empty: only then is the fetch worthwhile
    fun gapIn(p: MarketApi.Profile): Boolean = p.revenue == 0.0 || p.netIncome == 0.0 || p.equity == 0.0 || p.totalDebt == 0.0

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    // Filings of an LEI, latest statement first. Variant 1 filters via the identifier of the filing (starts with the LEI), in case the company
    // field is not carried in the answer.
    fun filingsUrl(lei: String, variante: Int = 0): String {
        val filter = if (variante == 0) """[{"name":"entity.identifier","op":"eq","val":"$lei"}]"""
        else """[{"name":"fxo_id","op":"startswith","val":"$lei-"}]"""
        return "$BASIS/api/filings?filter=${enc(filter)}&sort=${enc("-period_end")}&page%5Bsize%5D=3"
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    class Filing(val periodeEnde: String, val jsonUrl: String)

    // JSON:API answer: filings with period end and address of the xBRL-JSON file; only addresses on filings.xbrl.org, latest first
    fun filings(text: String): List<Filing> = runCatching {
        val daten = json.parseToJsonElement(text).jsonObject["data"] as? JsonArray ?: return emptyList()
        daten.mapNotNull { e ->
            val a = (e as? JsonObject)?.get("attributes") as? JsonObject ?: return@mapNotNull null
            val ende = a["period_end"]?.jsonPrimitive?.contentOrNull?.take(10)?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess } ?: return@mapNotNull null
            val roh = a["json_url"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val url = if (roh.startsWith("/")) BASIS + roh else roh
            if (!url.startsWith("$BASIS/")) return@mapNotNull null
            Filing(ende, url)
        }.sortedByDescending { it.periodeEnde }
    }.getOrDefault(emptyList())

    // Metrics of the latest statement in the reporting currency; null in a field = not tagged
    @Serializable
    class Stand(
        val abgerufen: Long = 0L, val ende: String = "", val waehrung: String = "", val umsatz: Double? = null, val gewinn: Double? = null,
        val eigenkapital: Double? = null, val schulden: Double? = null, val leer: Boolean = false,
    ) {
        val nutzbar: Boolean get() = !leer && waehrung.isNotEmpty() && (umsatz != null || gewinn != null || eigenkapital != null || schulden != null)
    }

    fun readFrom(text: String): Stand? = runCatching { json.decodeFromString(Stand.serializer(), text) }.getOrNull()
    fun writeOut(s: Stand): String = json.encodeToString(Stand.serializer(), s)
    fun emptyOne(jetzt: Long) = Stand(abgerufen = jetzt, leer = true)

    // ---------------------------------------------------------------- Reading xBRL-JSON

    private val UMSATZ = listOf("ifrs-full:Revenue", "ifrs-full:RevenueFromContractsWithCustomers")
    private val GEWINN = listOf("ifrs-full:ProfitLossAttributableToOwnersOfParent", "ifrs-full:ProfitLoss")
    private val EIGENKAPITAL = listOf("ifrs-full:EquityAttributableToOwnersOfParent", "ifrs-full:Equity")
    private const val SCHULDEN_GESAMT = "ifrs-full:Borrowings"
    private const val SCHULDEN_KURZ = "ifrs-full:CurrentBorrowingsAndCurrentPortionOfNoncurrentBorrowings"
    private const val SCHULDEN_LANG = "ifrs-full:NoncurrentPortionOfNoncurrentBorrowings"
    private val GESUCHT: List<String> = UMSATZ + GEWINN + EIGENKAPITAL + listOf(SCHULDEN_GESAMT, SCHULDEN_KURZ, SCHULDEN_LANG)

    // A value: concept, number, unit, period (duration from-to or reference date)
    private class Fakt(val begriff: String, val wert: Double, val einheit: String, val von: LocalDate?, val bis: LocalDate)

    // Maximum characters of a fact: larger objects (texts) are not balance sheet numbers
    private const val MAX_FAKT = 6_000

    // Reads the facts of the file without taking it into memory entirely: the reader looks under "facts" for every object of the third level
    // (file, facts, fact) and parses only those that name a wanted concept.
    private class Leser {
        val fakten = ArrayList<Fakt>()
        private var tiefe = 0
        private var inText = false
        private var maskiert = false
        private val wort = StringBuilder()
        private var letztes = ""
        private var oben = ""
        private var sammeln: StringBuilder? = null
        private var zuLang = false

        fun signsOf(c: Char) {
            val s = sammeln
            if (s != null) { if (s.length < MAX_FAKT) s.append(c) else zuLang = true }
            if (inText) {
                if (maskiert) { maskiert = false; if (tiefe == 1) wort.append(c) }
                else if (c == '\\') maskiert = true
                else if (c == '"') { inText = false; if (tiefe == 1) letztes = wort.toString() }
                else if (tiefe == 1) wort.append(c)
                return
            }
            when (c) {
                '"' -> { inText = true; wort.setLength(0) }
                '{', '[' -> {
                    tiefe++
                    if (tiefe == 2) oben = letztes
                    if (tiefe == 3 && c == '{' && oben == "facts") { sammeln = StringBuilder().append(c); zuLang = false }
                }
                '}', ']' -> {
                    val g = sammeln
                    if (tiefe == 3 && g != null) {
                        sammeln = null
                        val t = g.toString()
                        if (!zuLang && GESUCHT.any { it in t }) parseFact(t)?.let { fakten += it }
                    }
                    tiefe--
                }
            }
        }
    }

    fun metricsFor(quelle: Reader, jetzt: Long): Stand? {
        val l = Leser()
        val puffer = CharArray(8192)
        while (true) {
            val n = quelle.read(puffer)
            if (n < 0) break
            for (i in 0 until n) l.signsOf(puffer[i])
        }
        return calculateIt(l.fakten, jetzt)
    }

    fun metricsFor(text: String, jetzt: Long): Stand? {
        val l = Leser()
        for (c in text) l.signsOf(c)
        return calculateIt(l.fakten, jetzt)
    }

    private fun dayOf(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()

    private fun parseFact(text: String): Fakt? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject
        val d = o["dimensions"] as? JsonObject ?: return null
        // Only values without a further axis (segment, country, equity component)
        if (d.keys.any { it !in setOf("concept", "entity", "period", "unit", "language") }) return null
        val begriff = d["concept"]?.jsonPrimitive?.contentOrNull ?: return null
        if (begriff !in GESUCHT) return null
        val einheit = d["unit"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("iso4217:") }?.removePrefix("iso4217:") ?: return null
        val wert = o["value"]?.jsonPrimitive?.contentOrNull?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val periode = d["period"]?.jsonPrimitive?.contentOrNull ?: return null
        val teile = periode.split('/')
        val bis = dayOf(teile.last()) ?: return null
        val von = if (teile.size == 2) dayOf(teile[0]) ?: return null else null
        Fakt(begriff, wert, einheit, von, bis)
    }.getOrNull()

    // Latest annual statement: duration values with 340 to 380 days (end = day after the reference date or the reference date itself), instant values at the
    // latest reference date. All values of one selection have the same currency.
    private fun calculateIt(fakten: List<Fakt>, jetzt: Long): Stand? {
        fun yearFor(f: Fakt) = f.von != null && java.time.temporal.ChronoUnit.DAYS.between(f.von, f.bis) in 340..380
        val dauer = fakten.filter { yearFor(it) && (it.begriff in UMSATZ || it.begriff in GEWINN) }
        val ende = dauer.maxOfOrNull { it.bis } ?: return null
        val waehrung = (dauer.filter { it.bis == ende && it.begriff in UMSATZ } + dauer.filter { it.bis == ende }).firstOrNull()?.einheit ?: return null
        fun flowOf(liste: List<String>): Double? = liste.firstNotNullOfOrNull { b -> dauer.firstOrNull { it.begriff == b && it.bis == ende && it.einheit == waehrung }?.wert }
        // Reference date: the latest instant value within two days of the end of the duration values
        val bestand = fakten.filter { it.von == null && it.einheit == waehrung && kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(it.bis, ende)) <= 2 }
        val stichtag = bestand.maxOfOrNull { it.bis }
        fun stateOf(b: String): Double? = stichtag?.let { s -> bestand.firstOrNull { it.begriff == b && it.bis == s }?.wert }
        val schulden = stateOf(SCHULDEN_GESAMT) ?: run {
            val k = stateOf(SCHULDEN_KURZ)
            val l = stateOf(SCHULDEN_LANG)
            // Only both parts together: one part alone would be a debt figure that is too small
            if (k == null || l == null) null else k + l
        }
        val s = Stand(
            abgerufen = jetzt, ende = ende.minusDays(if (ende.dayOfMonth == 1) 1 else 0).toString(), waehrung = waehrung,
            umsatz = flowOf(UMSATZ), gewinn = flowOf(GEWINN), eigenkapital = EIGENKAPITAL.firstNotNullOfOrNull { stateOf(it) }, schulden = schulden,
        )
        return s.takeIf { it.nutzbar }
    }

    // Only empty fields are filled; the currency must be that of the reports (or empty). Each filled field is listed in esefFelder.
    fun supplement(p: MarketApi.Profile, s: Stand?): MarketApi.Profile {
        if (s == null || !s.nutzbar) return p
        if (p.financialCurrency.isNotBlank() && !p.financialCurrency.equals(s.waehrung, ignoreCase = true)) return p
        var q = p
        val felder = LinkedHashSet<String>(p.esefFelder)
        if (q.revenue == 0.0 && s.umsatz != null && s.umsatz > 0) { q = q.copy(revenue = s.umsatz); felder += "umsatz" }
        if (q.netIncome == 0.0 && s.gewinn != null && s.gewinn != 0.0) { q = q.copy(netIncome = s.gewinn); felder += "gewinn" }
        if (q.equity == 0.0 && s.eigenkapital != null && s.eigenkapital != 0.0) { q = q.copy(equity = s.eigenkapital); felder += "eigenkapital" }
        if (q.totalDebt == 0.0 && s.schulden != null && s.schulden > 0) { q = q.copy(totalDebt = s.schulden); felder += "schulden" }
        if (felder.size == p.esefFelder.size) return p
        return q.copy(financialCurrency = q.financialCurrency.ifBlank { s.waehrung }, esefFelder = felder.toList())
    }
}
