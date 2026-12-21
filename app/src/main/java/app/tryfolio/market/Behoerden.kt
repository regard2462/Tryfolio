package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

// Government data on US companies for a stock's page.
// Bundled (tools/washington): lobbying from the LD-2 reports filed with the Clerk of the House and layoff notices
// under the WARN Act from the WARN Feed (CC BY 4.0).
// At runtime without registration: government contracts from USAspending.gov; short sales from FINRA only with one's own
// FINRA access (since 5.94, see Finra.kt);
// campaign contributions from the FEC (shared DEMO_KEY or one's own key from api.data.gov).
// Patents only with one's own key for the USPTO Open Data Portal.
object Behoerden {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.numberFrom(): Double? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.doubleOrNull ?: it.content.replace(",", "").toDoubleOrNull() }

    // Lobbying (bundled)

    @Serializable
    data class Quartal(val j: Int, val q: Int, val b: Long, val f: Int = 0)

    // Topic (identifier of the LD-2 report) or law with the number of reports that name it.
    @Serializable
    data class Nennung(val c: String, val n: Int = 0)

    @Serializable
    data class Lobbying(
        val quartale: List<Quartal> = emptyList(),
        val themen: List<Nennung> = emptyList(),
        val gesetze: List<Nennung> = emptyList(),
        val beispiele: List<String> = emptyList(),
    ) {
        val letztesJahr: Long get() = quartale.takeLast(4).sumOf { it.b }
    }

    @Serializable
    data class LobbyingDatei(val format: Int, val stand: String = "", val firmen: Map<String, Lobbying> = emptyMap())

    fun parseLobbying(text: String): LobbyingDatei? = runCatching { json.decodeFromString(LobbyingDatei.serializer(), text) }.getOrNull()?.takeIf { it.format == 1 }

    // English ordinal number: 1st, 2nd, 3rd, 4th, 11th to 13th, 21st, 101st, 111th.
    fun ordinal(n: Int): String {
        val z = n % 100
        val s = if (z in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        return "$n$s"
    }

    // Number of the Congress for a year: the 119th applies to 2025 and 2026, the 120th to 2027 and 2028 etc.
    fun congressNumber(jahr: Int): Int = (jahr - 1789) / 2 + 1

    // Bill „H.R. 1234“ or „S. 56“ to the page on congress.gov (119th Congress for 2025 and 2026).
    fun billUrl(g: String, jahr: Int): String? {
        val m = Regex("^(H\\.R\\.|S\\.|H\\.Res\\.|S\\.Res\\.) (\\d+)$").find(g.trim()) ?: return null
        val art = when (m.groupValues[1]) { "H.R." -> "house-bill"; "S." -> "senate-bill"; "H.Res." -> "house-resolution"; else -> "senate-resolution" }
        return "https://www.congress.gov/bill/${ordinal(congressNumber(jahr))}-congress/$art/${m.groupValues[2]}"
    }

    // Layoffs (bundled)

    @Serializable
    // t: S closure, A reduction, empty without a statement by the state
    data class Entlassung(val d: String, val s: String = "", val n: Int = 0, val o: String = "", val w: String = "", val t: String = "")

    // Page of a state's labor department with the WARN notices; null where none is known
    fun warnPageUrl(staat: String): String? = WARN_SEITEN[staat.uppercase()]

    private val WARN_SEITEN = mapOf(
        "CA" to "https://edd.ca.gov/en/jobs_and_training/Layoff_Services_WARN",
        "TX" to "https://www.twc.texas.gov/businesses/worker-adjustment-and-retraining-notification-act-warn-notices",
        "NY" to "https://dol.ny.gov/warn-notices",
        "WA" to "https://esd.wa.gov/about-employees/WARN",
        "NJ" to "https://www.nj.gov/labor/employer-services/warn/",
        "IL" to "https://www2.illinois.gov/dceo/WorkforceDevelopment/warn/Pages/default.aspx",
        "FL" to "https://floridajobs.org/workforce-resources/worker-adjustment-and-retraining-notification-(warn)",
        "MI" to "https://www.michigan.gov/leo/bureaus-agencies/wd/data-public-notices/warn-notices",
        "OR" to "https://ccwd.hecc.oregon.gov/Layoff/WARN",
        "CT" to "https://portal.ct.gov/dol/divisions/rapid-response/warn",
        "DE" to "https://joblink.delaware.gov/search/warn_lookups/new",
        "CO" to "https://cdle.colorado.gov/employers/layoff-separations/layoff-warn-list",
        "TN" to "https://www.tn.gov/workforce/general-resources/major-publications0/major-publications-redirect/reports.html",
        "VA" to "https://www.vec.virginia.gov/warn-notices",
        "MO" to "https://jobs.mo.gov/warn/",
        "IA" to "https://workforce.iowa.gov/employers/business-resources/warn",
        "IN" to "https://www.in.gov/dwd/warn-notices/current-warn-notices/",
        "WI" to "https://dwd.wisconsin.gov/dislocatedworker/warn/",
        "GA" to "https://www.tcsg.edu/warn-public-view/",
        "MD" to "https://www.dllr.state.md.us/employment/warn.shtml",
    )

    @Serializable
    data class EntlassungDatei(val format: Int, val stand: String = "", val neueste: String = "", val firmen: Map<String, List<Entlassung>> = emptyMap())

    fun parseLayoffs(text: String): EntlassungDatei? = runCatching { json.decodeFromString(EntlassungDatei.serializer(), text) }.getOrNull()?.takeIf { it.format == 1 }

    // Government contracts (USAspending.gov)

    const val USA = "https://api.usaspending.gov/api/v2"

    private fun filter(name: String, von: String, bis: String) =
        """{"recipient_search_text":[${Json.encodeToString(kotlinx.serialization.serializer<String>(), name)}],"award_type_codes":["A","B","C","D"],"time_period":[{"start_date":"$von","end_date":"$bis"}]}"""

    // Totals per recipient in a period; the search matches every name that starts with the word, so afterwards only
    // what matchesRecipient confirms counts.
    fun contractRecipientsBody(name: String, von: String, bis: String) =
        """{"filters":${filter(name, von, bis)},"category":"recipient","limit":100,"page":1}"""

    fun parseContractRecipients(text: String): List<Pair<String, Double>> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"].arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            (o["name"].text() ?: return@mapNotNull null) to (o["amount"].numberFrom() ?: 0.0)
        }
    }.getOrDefault(emptyList())

    private val EMPFAENGER_ZUSATZ = setOf("INC", "CORP", "CORPORATION", "CO", "COMPANY", "LLC", "LTD", "LP", "THE", "USA", "US", "HOLDINGS", "GROUP", "INCORPORATED")

    // Recipient belongs to the company: same stem, or stem with only legal forms after it. Subsidiaries under their own
    // name are therefore missing, but so are unrelated companies with a similar name.
    fun matchesRecipient(name: String, stamm: String): Boolean {
        val s = stemOf(name)
        if (s == stamm) return true
        if (!s.startsWith("$stamm ")) return false
        return s.removePrefix("$stamm ").split(" ").all { it in EMPFAENGER_ZUSATZ }
    }

    fun contractListBody(name: String, von: String, bis: String) =
        """{"filters":${filter(name, von, bis)},"fields":["Award ID","Recipient Name","Award Amount","Awarding Agency","Start Date","Description","generated_internal_id"],"sort":"Award Amount","order":"desc","limit":8,"page":1}"""

    // Grants (02 to 05) and loans (07, 08) to a recipient (entanglements): the API requires a separate request for each group of
    // award types. Reading works as with the contracts (parseContractList, matchesRecipient).
    val ZUSCHUSS_GRUPPEN = listOf(listOf("02", "03", "04", "05"), listOf("07", "08"))

    fun grantListBody(name: String, codes: List<String>, von: String, bis: String) =
        """{"filters":{"recipient_search_text":[${Json.encodeToString(kotlinx.serialization.serializer<String>(), name)}],"award_type_codes":[${codes.joinToString(",") { "\"$it\"" }}],"time_period":[{"start_date":"$von","end_date":"$bis"}]},"fields":["Award ID","Recipient Name","Award Amount","Awarding Agency","Start Date","Description","generated_internal_id"],"sort":"Award Amount","order":"desc","limit":20,"page":1}"""

    data class Auftrag(val id: String, val empfaenger: String, val betrag: Double, val behoerde: String, val beginn: String, val beschreibung: String, val intern: String)

    fun parseContractList(text: String): List<Auftrag> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"].arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            Auftrag(
                o["Award ID"].text().orEmpty(), o["Recipient Name"].text().orEmpty(), o["Award Amount"].numberFrom() ?: 0.0,
                o["Awarding Agency"].text().orEmpty(), o["Start Date"].text().orEmpty(), o["Description"].text().orEmpty(),
                o["generated_internal_id"].text().orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    fun contractUrl(intern: String) = "https://www.usaspending.gov/award/" + java.net.URLEncoder.encode(intern, "UTF-8")

    // Short sales (FINRA)

    const val FINRA = "https://api.finra.org/data/group/otcMarket/name"

    fun shortVolumeBody(symbol: String, von: String, bis: String) =
        """{"limit":200,"compareFilters":[{"compareType":"EQUAL","fieldName":"securitiesInformationProcessorSymbolIdentifier","fieldValue":"$symbol"}],"dateRangeFilters":[{"fieldName":"tradeReportDate","startDate":"$von","endDate":"$bis"}]}"""

    fun shortInterestBody(symbol: String, von: String, bis: String) =
        """{"limit":100,"compareFilters":[{"compareType":"EQUAL","fieldName":"symbolCode","fieldValue":"$symbol"}],"dateRangeFilters":[{"fieldName":"settlementDate","startDate":"$von","endDate":"$bis"}]}"""

    // Off-exchange reported volume of a day: of it sold short and total (across all reporting facilities).
    data class LeerTag(val tag: String, val leer: Double, val gesamt: Double) {
        val anteil: Double get() = if (gesamt > 0) leer / gesamt else 0.0
    }

    fun parseShortVolume(text: String): List<LeerTag> = runCatching {
        json.parseToJsonElement(text).arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            val t = o["tradeReportDate"].text() ?: return@mapNotNull null
            Triple(t, o["shortParQuantity"].numberFrom() ?: 0.0, o["totalParQuantity"].numberFrom() ?: 0.0)
        }.groupBy { it.first }.map { (t, l) -> LeerTag(t, l.sumOf { it.second }, l.sumOf { it.third }) }.sortedBy { it.tag }
    }.getOrDefault(emptyList())

    // Short interest at the reference date (twice a month): shares sold short, change, days to cover.
    // Since 5.94 three years (up to 72 reference dates) for the history.
    data class LeerBestand(val stichtag: String, val aktien: Long, val vorher: Long, val tageEindecken: Double?)

    fun parseShortInterest(text: String): List<LeerBestand> = runCatching {
        json.parseToJsonElement(text).arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            LeerBestand(
                o["settlementDate"].text() ?: return@mapNotNull null,
                o["currentShortPositionQuantity"].numberFrom()?.toLong() ?: return@mapNotNull null,
                o["previousShortPositionQuantity"].numberFrom()?.toLong() ?: 0L,
                o["daysToCoverQuantity"].numberFrom()?.takeIf { it < 999 },
            )
        }.sortedBy { it.stichtag }
    }.getOrDefault(emptyList())

    // Campaign contributions (FEC)

    const val FEC = "https://api.open.fec.gov/v1"
    const val DEMO = "DEMO_KEY"

    fun pacSearchUrl(stamm: String, schluessel: String) =
        "$FEC/committees/?q=${java.net.URLEncoder.encode(stamm, "UTF-8")}&committee_type=Q&organization_type=C&sort=-last_file_date&per_page=10&api_key=$schluessel"

    data class Pac(val id: String, val name: String, val firma: String)

    // The PAC whose connected company matches the stem; otherwise the first with the stem in its name.
    fun parsePac(text: String, passt: (String) -> Boolean): Pac? = runCatching {
        val l = json.parseToJsonElement(text).jsonObject["results"].arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            Pac(o["committee_id"].text() ?: return@mapNotNull null, o["name"].text().orEmpty(), o["affiliated_committee_name"].text().orEmpty())
        }
        l.firstOrNull { it.firma.isNotBlank() && passt(it.firma) } ?: l.firstOrNull { passt(it.name) }
    }.getOrNull()

    fun pacTotalsUrl(id: String, zyklus: Int, schluessel: String) = "$FEC/committee/$id/totals/?cycle=$zyklus&api_key=$schluessel"

    data class PacSummen(val zyklus: Int, val einnahmen: Double, val anKandidaten: Double, val ausgaben: Double)

    fun parsePacTotals(text: String): PacSummen? = runCatching {
        val o = json.parseToJsonElement(text).jsonObject["results"].arr()?.firstOrNull().obj() ?: return null
        PacSummen(
            o["cycle"].numberFrom()?.toInt() ?: 0, o["receipts"].numberFrom() ?: 0.0,
            o["fed_candidate_committee_contributions"].numberFrom() ?: 0.0, o["disbursements"].numberFrom() ?: 0.0,
        )
    }.getOrNull()

    fun pacRecipientsUrl(id: String, zyklus: Int, schluessel: String) =
        "$FEC/schedules/schedule_b/by_recipient/?committee_id=$id&cycle=$zyklus&sort=-total&per_page=12&api_key=$schluessel"

    fun parsePacRecipients(text: String): List<Pair<String, Double>> = runCatching {
        json.parseToJsonElement(text).jsonObject["results"].arr().orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            (o["recipient_name"].text() ?: return@mapNotNull null) to (o["total"].numberFrom() ?: 0.0)
        }
    }.getOrDefault(emptyList())

    // Patents: address of the USPTO Open Data Portal (only with one's own key), queries in FirmaPatente.kt

    const val USPTO = "https://api.uspto.gov/api/v1/patent/applications/search"

    // Name of a company without legal form and parentheses, for searches at government agencies.
    private val ZUSATZ = setOf("INC", "CORP", "CORPORATION", "CO", "COMPANY", "LLC", "LTD", "PLC", "HOLDINGS", "GROUP", "THE")

    fun stemOf(name: String): String {
        val w = name.uppercase().replace(Regex("\\([^)]*\\)"), " ").replace(Regex("[.,]"), " ").trim().split(Regex("\\s+")).toMutableList()
        while (w.size > 1 && w.last() in ZUSATZ) w.removeAt(w.size - 1)
        if (w.size > 1 && w.first() == "THE") w.removeAt(0)
        return w.joinToString(" ")
    }
}
