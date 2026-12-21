package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Clinical trials from ClinicalTrials.gov (API v2, U.S. National Library of Medicine, without a key) for pharma,
// biotech and medical technology stocks: ongoing trials by phase, the next completion dates of the late phases and
// the recently ended ones. Matched via the sponsor of the trial (lead sponsor).
object Studien {
    const val BASIS = "https://clinicaltrials.gov/api/v2/studies"
    const val SEITE = "https://clinicaltrials.gov/study/"

    // phase: highest phase of the trial (0 without a phase, 1 to 4); status: raw value of the source.
    data class Studie(
        val nct: String, val titel: String, val phase: Int, val status: String, val abschluss: String,
        val mittel: String, val gebiet: String, val grund: String,
    )

    data class Ergebnis(val laufend: List<Studie>, val fertig: List<Studie>) {
        val leer get() = laufend.isEmpty() && fertig.isEmpty()
    }

    // Trial names of known subsidiaries and names under which the company is listed as sponsor.
    private val ALIAS = mapOf(
        "PFIZER" to listOf("SEAGEN"),
        "JOHNSON AND JOHNSON" to listOf("JANSSEN"),
        "ABBVIE" to listOf("ALLERGAN"),
        "BRISTOL MYERS SQUIBB" to listOf("CELGENE"),
        "ROCHE" to listOf("GENENTECH", "HOFFMANN LA ROCHE"),
        "SANOFI" to listOf("GENZYME"),
        "MODERNA" to listOf("MODERNATX"),
        "VIATRIS" to listOf("MYLAN"),
        "GLAXOSMITHKLINE" to listOf("GSK"),
        "GSK" to listOf("GLAXOSMITHKLINE"),
        "MERCK KGAA" to listOf("EMD SERONO"),
    )

    fun namesOf(firma: String): List<String> = RegisterName.namesOf(firma, ALIAS)

    fun matchesSponsor(sponsor: String, namen: List<String>) = RegisterName.fitsTo(sponsor, namen)

    private val LAUFEND = "RECRUITING%7CACTIVE_NOT_RECRUITING%7CNOT_YET_RECRUITING%7CENROLLING_BY_INVITATION"
    private const val FELDER = "NCTId,BriefTitle,Phase,OverallStatus,PrimaryCompletionDate,CompletionDate,LeadSponsorName,InterventionName,InterventionType,Condition,WhyStopped"

    private fun encodeSearchTerm(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    // Ongoing, not yet started and no longer recruiting trials of the sponsor (one page with up to 1000).
    fun ongoingStudiesUrl(suche: String) =
        "$BASIS?query.lead=${encodeSearchTerm(suche)}&filter.overallStatus=$LAUFEND&pageSize=1000&fields=$FELDER&format=json"

    // Completed and terminated trials of phases 2 and 3 with an end date in the period, the latest first.
    fun completedStudiesUrl(suche: String, von: String, bis: String) =
        "$BASIS?query.lead=${encodeSearchTerm(suche)}&filter.overallStatus=COMPLETED%7CTERMINATED" +
            "&filter.advanced=AREA%5BCompletionDate%5DRANGE%5B$von,$bis%5D%20AND%20(AREA%5BPhase%5DPHASE2%20OR%20AREA%5BPhase%5DPHASE3)" +
            "&sort=CompletionDate:desc&pageSize=40&fields=$FELDER&format=json"

    private fun JsonObject.obj(k: String): JsonObject? = this[k]?.let { runCatching { it.jsonObject }.getOrNull() }
    private fun JsonObject.text(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    // Highest phase from the source's phases ("PHASE1", "PHASE2" ...); EARLY_PHASE1 counts as 1, NA as 0.
    fun highestPhase(phasen: List<String>): Int =
        phasen.maxOfOrNull { p ->
            when (p) {
                "EARLY_PHASE1", "PHASE1" -> 1; "PHASE2" -> 2; "PHASE3" -> 3; "PHASE4" -> 4; else -> 0
            }
        } ?: 0

    private val OHNE_WIRKSTOFF = Regex("(?i)^(placebo|standard of care|saline|sham|vehicle|best supportive|control|usual care)")

    // The tested agent: first intervention that is not a placebo or comparator (drug, biologic and
    // gene therapy before device and procedure).
    fun meanOf(interventionen: List<Pair<String, String>>): String {
        val echt = interventionen.filter { !OHNE_WIRKSTOFF.containsMatchIn(it.second.trim()) }
        val bevorzugt = echt.firstOrNull { it.first in setOf("DRUG", "BIOLOGICAL", "GENETIC", "COMBINATION_PRODUCT") }
        return (bevorzugt ?: echt.firstOrNull())?.second?.trim().orEmpty()
    }

    // A sponsor's trials from the response; only trials whose lead sponsor matches the names.
    fun readFrom(text: String, namen: List<String>): List<Studie> {
        val liste = runCatching { Json.parseToJsonElement(text).jsonObject["studies"]?.jsonArray }.getOrNull() ?: return emptyList()
        return liste.mapNotNull { e ->
            val p = runCatching { e.jsonObject.obj("protocolSection") }.getOrNull() ?: return@mapNotNull null
            val sponsor = p.obj("sponsorCollaboratorsModule")?.obj("leadSponsor")?.text("name").orEmpty()
            if (!matchesSponsor(sponsor, namen)) return@mapNotNull null
            val id = p.obj("identificationModule")
            val status = p.obj("statusModule")
            val phasen = p.obj("designModule")?.get("phases")?.let { runCatching { it.jsonArray.map { x -> x.jsonPrimitive.content } }.getOrNull() }.orEmpty()
            val iv = p.obj("armsInterventionsModule")?.get("interventions")?.let { runCatching { it.jsonArray }.getOrNull() }.orEmpty()
                .map { x -> x.jsonObject.text("type") to x.jsonObject.text("name") }
            val gebiet = p.obj("conditionsModule")?.get("conditions")?.let { runCatching { it.jsonArray.map { x -> x.jsonPrimitive.content } }.getOrNull() }
                ?.firstOrNull().orEmpty()
            val nct = id?.text("nctId").orEmpty()
            if (nct.isBlank()) return@mapNotNull null
            Studie(
                nct, id?.text("briefTitle").orEmpty(), highestPhase(phasen), status?.text("overallStatus").orEmpty(),
                status?.obj("primaryCompletionDateStruct")?.text("date").orEmpty().ifBlank { status?.obj("completionDateStruct")?.text("date").orEmpty() },
                meanOf(iv), gebiet, status?.text("whyStopped").orEmpty(),
            )
        }
    }

    // Number of ongoing trials per phase 1, 2, 3 (highest phase), plus all others (phase 4 and without a phase).
    fun countPerPhase(laufend: List<Studie>): Triple<Int, Int, Int> =
        Triple(laufend.count { it.phase == 1 }, laufend.count { it.phase == 2 }, laufend.count { it.phase == 3 })

    // The source's date ("2027-12" or "2027-12-31") as a comparable day; months count as end of month.
    fun dayOf(datum: String): String = when (datum.length) {
        7 -> "$datum-31"
        else -> datum
    }

    // The next completion dates of the late phases (3, also 2/3) from today, with agent; without a late phase the next
    // completion dates at all (medical technology mostly has no phase).
    fun nextAfter(laufend: List<Studie>, heute: String, max: Int = 6): List<Studie> {
        val kommend = laufend.filter { it.abschluss.isNotBlank() && dayOf(it.abschluss) >= heute }
        val spaet = kommend.filter { it.phase == 3 }
        return (if (spaet.isNotEmpty()) spaet else kommend).sortedBy { dayOf(it.abschluss) }.take(max)
    }

    // Recently ended trials (completed or terminated), the latest first; only end dates already past.
    fun recentlyCompleted(fertig: List<Studie>, heute: String, max: Int = 6): List<Studie> =
        fertig.filter { it.abschluss.isNotBlank() && dayOf(it.abschluss) <= heute }
            .distinctBy { it.nct }.sortedByDescending { dayOf(it.abschluss) }.take(max)
}
