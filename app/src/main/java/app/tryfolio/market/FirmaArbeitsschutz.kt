package app.tryfolio.market

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// Occupational safety violations of US companies from the OSHA data of the US Department of Labor's Open Data Portal
// (API v4, only with one's own key, see Zugaenge). Two datasets of the catalog (apiprod.dol.gov/v4/datasets):
//  - OSHA/inspection (ID 10334): activity_nr, estab_name, site_city, site_state, open_date; the establishment name is here,
//  - OSHA/violation (ID 10338): activity_nr, viol_type, standard, initial_penalty, current_penalty, issuance_date,
//    delete_flag; penalties are only here and carry no name, they are linked to the inspection via activity_nr.
// Sequence: 1. inspections of the last five years whose establishment name starts with the company name (pattern with like),
// 2. name matching on the device (Verfahren.businessMatches), 3. the violations of these inspections in packets via the in filter,
// 4. sum of the current penalties and the largest cases. Response structure per the manual: {"data":[{...}]}.
object Arbeitsschutz {

    const val BASIS = "https://apiprod.dol.gov/v4/get/OSHA"

    // Catalog IDs (apiprod.dol.gov/v4/datasets/{id}) for traceability
    const val ID_INSPEKTION = 10334
    const val ID_VERSTOSS = 10338

    // Penalties of the last five years, counted from the start of the inspection
    const val JAHRE = 5

    // Maximum number of records per fetch according to the manual
    const val LIMIT = 10_000

    // Inspections per packet of the in filter and number of packets (newest inspections first). If there is a remainder, the
    // sum counts as a minimum value.
    const val PAKET = 400
    const val PAKETE = 6

    // This many of the largest cases are in the list
    const val FAELLE = 8

    // The portal's terms page and entry point into the OSHA data (shown as source)
    const val BEDINGUNGEN = "https://www.dataportal.dol.gov/terms-of-use"
    const val QUELLE = "https://enforcedata.dol.gov"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun u(s: String) = URLEncoder.encode(s, "UTF-8")

    // Search pattern for the establishment name: words of the company name without legal form in upper case, with % in between and at the
    // end, so that spellings such as „WAL-MART“ and „WALMART“ both match. Null if the name is too generic (it must be
    // unambiguously assignable to itself, Verfahren.businessMatches). Only A to Z and digits remain, no character can
    // break the filter.
    fun patternOf(firma: String): String? {
        val k = Verfahren.shortSecurityName(firma)
        if (!Verfahren.businessMatches(firma, k)) return null
        val alle = k.uppercase().split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        val w = if (alle.size > 1 && alle[0] == "THE") alle.drop(1) else alle
        if (w.isEmpty()) return null
        return w.joinToString("%") + "%"
    }

    fun inspectionUrl(muster: String, ab: LocalDate, schluessel: String): String {
        val filter = "{\"and\":[{\"field\":\"estab_name\",\"operator\":\"like\",\"value\":\"$muster\"}," +
            "{\"field\":\"open_date\",\"operator\":\"gt\",\"value\":\"$ab\"}]}"
        return "$BASIS/inspection/json?limit=$LIMIT&sort=desc&sort_by=open_date" +
            "&fields=" + u("activity_nr,estab_name,site_city,site_state,open_date") +
            "&filter_object=" + u(filter) + "&X-API-KEY=" + u(schluessel.trim())
    }

    fun violationUrl(nummern: List<String>, schluessel: String): String {
        val filter = "{\"field\":\"activity_nr\",\"operator\":\"in\",\"value\":[" + nummern.joinToString(",") { "\"" + it.filter(Char::isDigit) + "\"" } + "]}"
        return "$BASIS/violation/json?limit=$LIMIT" +
            "&fields=" + u("activity_nr,viol_type,standard,current_penalty,delete_flag,issuance_date") +
            "&filter_object=" + u(filter) + "&X-API-KEY=" + u(schluessel.trim())
    }

    class Inspektion(val nummer: String, val betrieb: String, val ort: String, val staat: String, val datum: String)

    class Verstoss(val nummer: String, val art: String, val norm: String, val strafe: Double)

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun daten(text: String): List<JsonObject> = runCatching {
        ((json.parseToJsonElement(text) as? JsonObject)?.get("data") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    }.getOrDefault(emptyList())

    // Numbers come as a number or text, also as „306953084.0“
    private fun operandNumber(s: String?): String? = s?.substringBefore('.')?.filter(Char::isDigit)?.takeIf { it.isNotEmpty() }

    fun parseInspections(text: String): List<Inspektion> = daten(text).mapNotNull { o ->
        val n = operandNumber(o.text("activity_nr")) ?: return@mapNotNull null
        val name = o.text("estab_name") ?: return@mapNotNull null
        val datum = o.text("open_date")?.take(10)?.takeIf { it.length == 10 } ?: return@mapNotNull null
        Inspektion(n, name, o.text("site_city").orEmpty(), o.text("site_state").orEmpty(), datum)
    }

    // The company's inspections since the reference date, newest first, without duplicates
    fun findMatching(firma: String, liste: List<Inspektion>, ab: LocalDate): List<Inspektion> =
        liste.filter { it.datum > ab.toString() && Verfahren.businessMatches(firma, it.betrieb) }.distinctBy { it.nummer }
            .sortedByDescending { it.datum }

    // Penalty as a dollar amount from a number or text („450.0“, „1,250.00“)
    private fun dollar(s: String?): Double = s?.replace(",", "")?.toDoubleOrNull() ?: 0.0

    // Violations with a penalty; deleted violations (delete_flag set) do not count
    fun parseViolations(text: String): List<Verstoss> = daten(text).mapNotNull { o ->
        if (o.text("delete_flag") != null) return@mapNotNull null
        val n = operandNumber(o.text("activity_nr")) ?: return@mapNotNull null
        val strafe = dollar(o.text("current_penalty"))
        if (strafe <= 0) return@mapNotNull null
        Verstoss(n, o.text("viol_type").orEmpty().uppercase(), o.text("standard").orEmpty(), strafe)
    }

    // „19101030 G02   IIA“ becomes „29 CFR 1910.1030“; numbers of the general duty and other forms stay empty
    fun norm(standard: String): String {
        val z = standard.trim().substringBefore(' ')
        if (z.length != 8 || !z.all(Char::isDigit)) return ""
        return "29 CFR " + z.take(4) + "." + z.drop(4).trimStart('0').ifEmpty { "0" }
    }

    // Weight of the type: willful (W), repeated (R), serious (S), not serious (O), otherwise unknown
    private fun weightOf(art: String): Int = when (art) { "W" -> 4; "R" -> 3; "S" -> 2; "O" -> 1; else -> 0 }

    class Fall(
        val nummer: String, val betrieb: String, val ort: String, val staat: String, val datum: String,
        val strafe: Double, val verstoesse: Int, val art: String, val norm: String,
    ) {
        // Page of the inspection at OSHA
        val link: String get() = "https://www.osha.gov/ords/imis/establishment.inspection_detail?id=$nummer"
    }

    // summe: current penalties of all assigned inspections; inspektionen: number of inspections with a penalty; faelle: the
    // largest; mindestens: not all inspections could be queried
    class Ergebnis(val summe: Double, val inspektionen: Int, val faelle: List<Fall>, val mindestens: Boolean)

    fun summarize(inspektionen: List<Inspektion>, verstoesse: List<Verstoss>, mindestens: Boolean): Ergebnis? {
        val je = verstoesse.groupBy { it.nummer }
        val faelle = inspektionen.mapNotNull { i ->
            val v = je[i.nummer] ?: return@mapNotNull null
            // Type and standard from the weightiest violation, on a tie from the highest amount
            val haupt = v.maxWith(compareBy<Verstoss>({ weightOf(it.art) }, { it.strafe }))
            Fall(i.nummer, i.betrieb, i.ort, i.staat, i.datum, v.sumOf { it.strafe }, v.size, haupt.art, norm(haupt.norm))
        }
        if (faelle.isEmpty()) return null
        return Ergebnis(faelle.sumOf { it.strafe }, faelle.size, faelle.sortedByDescending { it.strafe }.take(FAELLE), mindestens)
    }

    // Abbreviations that stay in capitals, plus words without a vowel („LLC“, „CVS“) and with digits
    private val KUERZEL = setOf("USA", "US", "UK", "IBM", "UPS", "AT&T")

    // Make the agency's capitalized establishment names readable („WAL-MART STORES INC“ becomes „Wal-Mart Stores Inc“)
    fun isReadable(name: String): String = name.trim().split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w ->
        if (w in KUERZEL || w.any { it.isDigit() } || w.none { it in "AEIOUaeiou" }) w
        else w.lowercase().replaceFirstChar { it.uppercase() }.replace(Regex("(?<=[-/])[a-z]")) { it.value.uppercase() }
    }
}

// Fetch with key and quota (group dol); result for twelve hours in memory. Null without a key, with a
// too generic name, on errors of the first fetch and without penalties.
object ArbeitsschutzAbruf {
    private val api by lazy { MarketApi() }
    private val sperre = Mutex()
    private val speicher = ConcurrentHashMap<String, Pair<Long, Arbeitsschutz.Ergebnis?>>()
    private const val GUELTIG_MS = 12 * 3_600_000L

    private suspend fun fetchRun(url: String, kontingent: Abrufkontingent, max: Int): MarketApi.Antwort? {
        // First wait out the minimum interval, otherwise allowed() reports it as exhausted
        val warte = kontingent.waitTimeFor(Abrufkontingent.DOL)
        if (warte > 0) delay(warte)
        if (!kontingent.allowed(Abrufkontingent.DOL)) return null
        kontingent.bookEntry(Abrufkontingent.DOL)
        val a = api.buildRequest(url, mapOf("Accept" to "application/json"), max = max)
        if (a.code == 429) kontingent.markExhausted(Abrufkontingent.DOL)
        return a
    }

    suspend fun loadFrom(
        firma: String, schluessel: String, kontingent: Abrufkontingent,
        jetzt: Long = System.currentTimeMillis(), heute: LocalDate = LocalDate.now(java.time.ZoneOffset.UTC),
    ): Arbeitsschutz.Ergebnis? {
        if (schluessel.isBlank()) return null
        val muster = Arbeitsschutz.patternOf(firma) ?: return null
        val kennung = muster + "|" + schluessel.trim().hashCode()
        return sperre.withLock {
            speicher[kennung]?.takeIf { jetzt - it.first < GUELTIG_MS }?.let { return@withLock it.second }
            val ab = heute.minusYears(Arbeitsschutz.JAHRE.toLong())
            val a = runCatching { fetchRun(Arbeitsschutz.inspectionUrl(muster, ab, schluessel), kontingent, 6_000_000) }.getOrNull()
            if (a == null || !a.ok) return@withLock null
            val roh = Arbeitsschutz.parseInspections(a.text.orEmpty())
            val alle = Arbeitsschutz.findMatching(firma, roh, ab)
            val begrenzt = alle.take(Arbeitsschutz.PAKET * Arbeitsschutz.PAKETE)
            var mindestens = alle.size > begrenzt.size || roh.size >= Arbeitsschutz.LIMIT
            var ausgefallen = false
            val verstoesse = ArrayList<Arbeitsschutz.Verstoss>()
            for (paket in begrenzt.chunked(Arbeitsschutz.PAKET)) {
                val v = runCatching { fetchRun(Arbeitsschutz.violationUrl(paket.map { it.nummer }, schluessel), kontingent, 6_000_000) }.getOrNull()
                if (v == null || !v.ok) { mindestens = true; ausgefallen = true; continue }
                verstoesse += Arbeitsschutz.parseViolations(v.text.orEmpty())
            }
            val e = Arbeitsschutz.summarize(begrenzt, verstoesse, mindestens)
            // Failed packets (limit, network) are not remembered, so that the next attempt fills the gap
            if (!ausgefallen) speicher[kennung] = jetzt to e
            e
        }
    }
}
