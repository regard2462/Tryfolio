package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Register of financial interests of the British House of Commons (0.78): declared shareholdings in companies
// (category „Shareholdings“) from the Parliament's interface, Open Parliament Licence v3.0. The register gives
// holdings above a reporting threshold, no individual transactions. Addresses and readers are here, the fetch is in
// market/UkRegisterAbruf.kt.
object UkRegister {

    private const val API = "https://interests-api.parliament.uk/api/v1/Interests"
    const val KATEGORIE = 8
    const val SEITEN_GROESSE = 20
    const val LIZENZ = "https://www.parliament.uk/site-information/copyright-parliament/open-parliament-licence/"
    // Wording that the licence prescribes for the attribution
    const val NENNUNG = "Contains Parliamentary information licensed under the Open Parliament Licence v3.0"

    fun addressFrom(skip: Int) = "$API?CategoryId=$KATEGORIE&Take=$SEITEN_GROESSE&Skip=$skip"

    // Parliament's page with all registered interests of a member.
    fun personPageUrl(personId: Long) = "https://members.parliament.uk/member/$personId/registeredinterests"

    // A declared shareholding. Schwelle: share of capital in % or value in pounds, as the entry states it.
    // Dates as YYYY-MM-DD or empty; ende set: the holding no longer exists.
    data class Beteiligung(
        val id: Long, val personId: Long, val person: String, val partei: String, val firma: String,
        val schwelleProzent: Int?, val schwellePfund: Long?, val gemeldet: String, val seit: String, val ende: String,
    ) {
        val aktuell: Boolean get() = ende.isEmpty()
    }

    // One page of the interface: number of all entries, number of entries of this page and the readable ones among them.
    data class Seite(val gesamt: Int, val gelesen: Int, val eintraege: List<Beteiligung>)

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
    private fun dateOf(s: String?): String = s?.trim()?.take(10)?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) }.orEmpty()

    // Threshold from the wording of the entry: „over 15% of issued share capital“ or „valued at more than £70,000“.
    fun quantileThreshold(text: String): Pair<Int?, Long?> {
        val prozent = Regex("(\\d{1,3})\\s*%").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val pfund = Regex("£\\s*([\\d,]+)").find(text)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull()
        return prozent to pfund
    }

    fun parseProjectionPage(json: String): Seite? = runCatching {
        val o = Json.parseToJsonElement(json) as? JsonObject ?: return null
        val gesamt = o.text("totalResults")?.toIntOrNull() ?: return null
        val items = o["items"] as? JsonArray ?: return null
        val liste = items.mapNotNull { e ->
            val x = e as? JsonObject ?: return@mapNotNull null
            val m = x["member"] as? JsonObject ?: return@mapNotNull null
            val felder = (x["fields"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .mapNotNull { f -> f.text("name")?.let { n -> n to f.text("value").orEmpty().trim() } }.toMap()
            val person = m.text("nameDisplayAs")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            // Company from the field; if it is missing, from the summary („Shares in …“)
            val firma = (felder["OrganisationName"]?.takeIf { it.isNotEmpty() }
                ?: x.text("summary")?.trim()?.removePrefix("Shares in ")?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null).replace(Regex("\\s+"), " ")
            val (prozent, pfund) = quantileThreshold(felder["ShareholdingThreshold"].orEmpty())
            Beteiligung(
                id = x.text("id")?.toLongOrNull() ?: return@mapNotNull null,
                personId = m.text("id")?.toLongOrNull() ?: 0L, person = person, partei = m.text("party")?.trim().orEmpty(), firma = firma,
                schwelleProzent = prozent, schwellePfund = pfund,
                gemeldet = dateOf(x.text("registrationDate")).ifEmpty { dateOf(x.text("publishedDate")) },
                seit = dateOf(felder["RegistrableDate"]), ende = dateOf(felder["EndDate"]),
            )
        }
        Seite(gesamt, items.size, liste)
    }.getOrNull()

    // Newest declaration first.
    fun sortiert(liste: List<Beteiligung>): List<Beteiligung> = liste.sortedWith(compareByDescending<Beteiligung> { it.gemeldet }.thenBy { it.person })

    // Search by person or company: every word of the input must occur in name or company. Empty input: everything.
    fun suche(liste: List<Beteiligung>, eingabe: String): List<Beteiligung> {
        val worte = eingabe.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (worte.isEmpty()) return liste
        return liste.filter { b -> val t = (b.person + " " + b.firma).lowercase(); worte.all { it in t } }
    }

    // Number of persons with at least one existing shareholding.
    fun personsOf(liste: List<Beteiligung>): Int = liste.filter { it.aktuell }.map { if (it.personId > 0) it.personId.toString() else it.person }.distinct().size

    // ------------------------------------------------------------ Assignment to a stock

    // Legal forms by family: only names with a legal form of the same family count as the same company („Muster Ltd“ is
    // a different company from „Muster plc“).
    private val FORMEN = mapOf(
        "ltd" to "ltd", "limited" to "ltd", "plc" to "plc", "inc" to "inc", "incorporated" to "inc", "corp" to "inc", "corporation" to "inc",
        "se" to "se", "sa" to "sa", "ag" to "ag", "nv" to "nv", "llc" to "llc", "lp" to "lp", "asa" to "asa", "ab" to "ab", "oyj" to "oyj", "spa" to "spa",
    )

    // Core of the name and family of the legal form; null without a legal form at the end or with too short a core.
    fun companyKey(name: String): Pair<String, String>? {
        val worte = name.lowercase().replace(".", "").replace("&", " and ").replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .replace(Regex("\\bpublic limited company\\b"), "plc").trim()
            .split(' ').filter { it.isNotEmpty() }.toMutableList()
        if (worte.firstOrNull() == "the") worte.removeAt(0)
        val form = worte.lastOrNull()?.let { FORMEN[it] } ?: return null
        worte.removeAt(worte.size - 1)
        // „Muster Holdings Co Ltd“: a further form word before the legal form does not belong to the core
        while (worte.isNotEmpty() && worte.last() in setOf("co", "company")) worte.removeAt(worte.size - 1)
        val kern = worte.joinToString(" ")
        return if (kern.length >= 3) kern to form else null
    }

    // Existing holdings in exactly this company: same name core and same family of the legal form. Without a
    // legal form on one of the two sides there is no assignment (then the search by name remains).
    fun holdingsOfCompany(liste: List<Beteiligung>, firmenname: String): List<Beteiligung> {
        val ziel = companyKey(firmenname) ?: return emptyList()
        return sortiert(liste.filter { it.aktuell && companyKey(it.firma) == ziel })
    }
}
