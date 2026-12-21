package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Vehicle recalls and defect investigations of the US traffic safety authority NHTSA (api.nhtsa.gov, without
// a key) for carmakers and suppliers. The authority's lists cannot be filtered by manufacturer:
// the app fetches the recalls of the last 24 months and the latest investigations once for all manufacturers and
// searches in them. Recalls carry the manufacturer name; investigations only a text in which the manufacturer or its
// brands are named.
object Fahrzeugrueckrufe {
    const val BASIS = "https://api.nhtsa.gov"
    const val MAX_SEITEN_RUECKRUFE = 28
    const val SEITEN_UNTERSUCHUNGEN = 3

    private val branche = Regex("auto manufacturers|auto parts|recreational vehicles|farm & heavy", RegexOption.IGNORE_CASE)

    // Whether a stock's industry fits NHTSA (Yahoo industry); not dealers, rental firms and freight carriers.
    fun affectedOnes(industrie: String): Boolean = branche.containsMatchIn(industrie)

    data class Rueckruf(val nummer: String, val hersteller: String, val tag: String, val fahrzeuge: Long, val thema: String)

    // art: PE preliminary evaluation, EA engineering analysis, RQ recall query, DP petition, AQ audit of the reporting obligation.
    data class Untersuchung(val nummer: String, val art: String, val offen: Boolean, val tag: String, val thema: String, val text: String)

    data class Ergebnis(val rueckrufe: List<Rueckruf>, val untersuchungen: List<Untersuchung>) {
        val leer get() = rueckrufe.isEmpty() && untersuchungen.isEmpty()
        val fahrzeuge get() = rueckrufe.sumOf { it.fahrzeuge }
    }

    // Names under which the authority lists the manufacturer, and brands for the investigation texts. The company name
    // itself is always included.
    private val ALIAS = mapOf(
        "FORD MOTOR" to listOf("FORD", "LINCOLN"),
        "GENERAL MOTORS" to listOf("CHEVROLET", "GMC", "CADILLAC", "BUICK"),
        "STELLANTIS" to listOf("STELLANTIS", "FCA", "CHRYSLER", "JEEP", "FIAT"),
        "TOYOTA MOTOR" to listOf("TOYOTA", "LEXUS"),
        "HONDA MOTOR" to listOf("HONDA", "ACURA"),
        "NISSAN MOTOR" to listOf("NISSAN", "INFINITI"),
        "HYUNDAI MOTOR" to listOf("HYUNDAI", "GENESIS MOTOR"),
        "KIA" to listOf("KIA"),
        "SUBARU" to listOf("SUBARU"),
        "MAZDA MOTOR" to listOf("MAZDA"),
        "VOLKSWAGEN" to listOf("VOLKSWAGEN", "AUDI", "BENTLEY"),
        "BAYERISCHE MOTOREN WERKE" to listOf("BMW"),
        "BMW" to listOf("BMW"),
        "MERCEDES BENZ" to listOf("MERCEDES BENZ"),
        "DAIMLER TRUCK" to listOf("DAIMLER TRUCKS NORTH AMERICA", "FREIGHTLINER", "WESTERN STAR"),
        "TESLA" to listOf("TESLA"),
        "RIVIAN" to listOf("RIVIAN"),
        "LUCID" to listOf("LUCID"),
        "HARLEY DAVIDSON" to listOf("HARLEY DAVIDSON"),
        "PACCAR" to listOf("PACCAR", "KENWORTH", "PETERBILT"),
        "GOODYEAR TIRE AND RUBBER" to listOf("GOODYEAR"),
        "POLARIS" to listOf("POLARIS"),
        "THOR INDUSTRIES" to listOf("THOR MOTOR COACH", "KEYSTONE RV", "JAYCO"),
        "WINNEBAGO" to listOf("WINNEBAGO"),
    )

    fun namesOf(firma: String): List<String> {
        val n = Fda.normal(firma)
        if (n.isBlank()) return emptyList()
        val kurz = n.split(' ').take(2).joinToString(" ")
        val erster = n.substringBefore(' ')
        return (listOf(n) + (ALIAS[n] ?: ALIAS[kurz] ?: ALIAS[erster]).orEmpty()).distinct()
    }

    fun recallUrl(offset: Int) = "$BASIS/recalls?max=100&sort=recall573Date&order=desc&offset=$offset"

    fun investigationUrl(offset: Int) = "$BASIS/investigations?max=100&sort=openDate&order=desc&offset=$offset"

    fun recallPageUrl(nummer: String) = "https://www.nhtsa.gov/recalls?nhtsaId=$nummer"

    fun investigationPageUrl(nummer: String) = "https://www.nhtsa.gov/?nhtsaId=$nummer"

    private fun JsonObject.text(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    private fun resultsOf(text: String) = runCatching { Json.parseToJsonElement(text).jsonObject["results"]?.jsonArray }.getOrNull()

    // All recalls of one page of the list, latest first; null if the answer is not a list.
    fun parseRecalls(text: String): List<Rueckruf>? = resultsOf(text)?.map { e ->
        val o = e.jsonObject
        Rueckruf(
            o.text("nhtsaCampaignNumber"), o.text("manufacturerName"), o.text("recall573Date").take(10),
            o["potaff"]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() } ?: 0L, o.text("subject").trim(),
        )
    }

    private fun stripHtmlTags(s: String) = s.replace(Regex("<[^>]*>"), " ").replace("&nbsp;", " ").replace("&amp;", "&").replace(Regex("\\s+"), " ").trim()

    // Investigations of one page; text contains title and description in the spelling of RegisterName.text.
    fun parseInvestigations(text: String): List<Untersuchung>? = resultsOf(text)?.map { e ->
        val o = e.jsonObject
        val nummer = o.text("nhtsaId")
        val thema = o.text("subject").trim()
        Untersuchung(
            nummer, nummer.takeWhile { it.isLetter() }, o.text("status") == "O", o.text("openDate").take(10), thema,
            RegisterName.text(thema + " " + stripHtmlTags(o.text("description"))),
        )
    }

    // The manufacturer's recalls since the reference date: name equal, as the start of a word or as a word in the manufacturer name.
    fun recallsFor(alle: List<Rueckruf>, namen: List<String>, seit: String): List<Rueckruf> =
        alle.filter { it.tag >= seit && RegisterName.fitsTo(it.hersteller, namen, enthaelt = true) }.distinctBy { it.nummer }

    // Open investigations whose text names the manufacturer or a brand as a whole word.
    fun investigationsFor(alle: List<Untersuchung>, namen: List<String>): List<Untersuchung> =
        alle.filter { u -> u.offen && namen.any { n -> n.isNotBlank() && u.text.contains(" $n ") } }.distinctBy { it.nummer }

    // The largest recalls by affected vehicles.
    fun largestSegments(r: List<Rueckruf>, max: Int = 6): List<Rueckruf> = r.sortedWith(compareByDescending<Rueckruf> { it.fahrzeuge }.thenByDescending { it.tag }).take(max)
}
