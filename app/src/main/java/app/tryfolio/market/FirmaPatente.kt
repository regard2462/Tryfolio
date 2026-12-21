package app.tryfolio.market

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// Granted US patents of a company from the USPTO's Open Data Portal (with one's own key, see Zugaenge): number per year,
// technology fields from the CPC classes of the latest patents, patents per billion dollars of research spending.
// Sequence: 1. find the company's applicant names via the facet firstApplicantName and keep only unambiguous ones with the
// name comparison, 2. count the granted patents of these names per year, 3. tally the CPC classes of the last 100 patents.
// What counts is who is named as first applicant; patents under former company names are missing.
object FirmaPatente {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private const val FELD = "applicationMetaData.firstApplicantName"
    private const val DATUM = "applicationMetaData.grantDate"
    private const val CPC = "applicationMetaData.cpcClassificationBag"

    // Ten calendar years for the history, the current one is incomplete and does not count
    const val JAHRE = 10

    // Sample for the technology fields
    const val STICHPROBE = 100

    // At most this many applicant names per company
    private const val MAX_NAMEN = 6

    private fun u(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun phrase(s: String) = "\"" + s.replace("\\", "").replace("\"", "") + "\""

    // Search words for the facet: the first two words of the company name without legal form
    fun searchWords(name: String): List<String> =
        Firmenname.cleaned(name).split(Regex("[^A-Za-z0-9]+")).filter { it.isNotEmpty() }.take(2)

    fun assigneeNamesUrl(suchwoerter: List<String>, vonJahr: Int, bisJahr: Int): String? {
        if (suchwoerter.isEmpty()) return null
        val q = "$FELD:(" + suchwoerter.joinToString(" AND ") + ")"
        return Behoerden.USPTO + "?q=" + u(q) + "&rangeFilters=" + u("$DATUM $vonJahr-01-01:$bisJahr-12-31") + "&facets=" + u(FELD) + "&limit=1"
    }

    // Names from the facet (value and count), largest first; the answer carries the facets as a list of objects per field
    fun parseFacets(text: String): List<Pair<String, Int>> = runCatching {
        val wurzel = json.parseToJsonElement(text) as? JsonObject ?: return emptyList()
        val f = wurzel["facets"]
        val objekte: List<JsonObject> = when (f) {
            is JsonArray -> f.mapNotNull { it as? JsonObject }
            is JsonObject -> listOf(f)
            else -> emptyList()
        }
        objekte.flatMap { o ->
            o.entries.filter { it.key.endsWith("firstApplicantName") }.flatMap { (it.value as? JsonArray).orEmpty() }
        }.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = (o["value"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
            name to ((o["count"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 0)
        }.sortedByDescending { it.second }
    }.getOrDefault(emptyList())

    // Names that belong unambiguously to the company
    fun ownNames(facette: List<Pair<String, Int>>, firma: List<String>): List<String> =
        facette.filter { FirmaName.fitsTo(it.first, firma) }.map { it.first }.take(MAX_NAMEN)

    private fun namenQuery(namen: List<String>) = "$FELD:(" + namen.joinToString(" OR ") { phrase(it) } + ")"

    fun patentYearUrl(namen: List<String>, jahr: Int): String =
        Behoerden.USPTO + "?q=" + u(namenQuery(namen)) + "&rangeFilters=" + u("$DATUM $jahr-01-01:$jahr-12-31") + "&limit=1"

    fun parseNumberInput(text: String): Int? = runCatching {
        ((json.parseToJsonElement(text) as? JsonObject)?.get("count") as? JsonPrimitive)?.doubleOrNull?.toInt()
    }.getOrNull()

    fun patentFieldsUrl(namen: List<String>, vonJahr: Int, bisJahr: Int): String =
        Behoerden.USPTO + "?q=" + u(namenQuery(namen)) + "&rangeFilters=" + u("$DATUM $vonJahr-01-01:$bisJahr-12-31") +
            "&sort=" + u("$DATUM desc") + "&fields=" + u(CPC) + "&limit=$STICHPROBE"

    // Classes of the sample: number of patents and per CPC subclass (four characters, such as H01L) the number of patents that carry it
    class Felder(val patente: Int, val klassen: List<Pair<String, Int>>)

    private fun JsonElement?.arr(): JsonArray? = this as? JsonArray

    fun parsePatentFields(text: String): Felder? = runCatching {
        val wurzel = json.parseToJsonElement(text) as? JsonObject ?: return null
        val liste = wurzel["patentFileWrapperDataBag"].arr().orEmpty()
        if (liste.isEmpty()) return null
        val zaehler = HashMap<String, Int>()
        var mit = 0
        for (p in liste) {
            val meta = (p as? JsonObject)?.get("applicationMetaData") as? JsonObject ?: continue
            val klassen = meta["cpcClassificationBag"].arr().orEmpty().mapNotNull { (it as? JsonPrimitive)?.content?.replace(" ", "")?.take(4) }
                .filter { it.length == 4 && it[0].isLetter() && it[1].isDigit() }.toSet()
            if (klassen.isEmpty()) continue
            mit++
            klassen.forEach { zaehler[it] = (zaehler[it] ?: 0) + 1 }
        }
        if (mit == 0) null else Felder(mit, zaehler.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value })
    }.getOrNull()

    // Core figures: the last full year and the one before
    class Kern(val jahr: Int, val anzahl: Int, val vorjahr: Int?, val aenderung: Double?)

    fun coreOf(jahre: List<Pair<Int, Int>>, letztesJahr: Int): Kern? {
        val a = jahre.firstOrNull { it.first == letztesJahr }?.second?.takeIf { it > 0 } ?: return null
        val v = jahre.firstOrNull { it.first == letztesJahr - 1 }?.second?.takeIf { it > 0 }
        return Kern(letztesJahr, a, v, v?.let { (a.toDouble() / it - 1) * 100 })
    }

    // Patents per billion dollars of research spending; null without spending
    fun patentsPerBillion(patente: Int, forschung: Double?): Double? = forschung?.takeIf { it > 0 }?.let { patente / (it / 1e9) }
}
