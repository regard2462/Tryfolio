package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// [0.73] Details on a company from Wikidata (CC0): number of employees with year (P1128), founding (P571), headquarters (P159),
// owner (P127) and parent company (P749), website (P856). The search is by name; a hit counts only if
// the item looks like a company (not a person, at least one company detail). Missing details stay empty.
object FirmaWikidata {
    @Serializable
    data class Angaben(
        val mitarbeiter: Long? = null, val mitarbeiterJahr: Int? = null, val gegruendet: Int? = null,
        val sitz: String = "", val eigentuemer: String = "", val mutter: String = "", val website: String = "",
        val kennung: String = "",
    ) {
        val leer: Boolean get() = mitarbeiter == null && gegruendet == null && sitz.isBlank() && eigentuemer.isBlank() && mutter.isBlank() && website.isBlank()
    }

    private val json = Json { ignoreUnknownKeys = true }

    // Raw details without labels: references to other items are still identifiers
    class Roh(val kennung: String, val mitarbeiter: Long?, val jahr: Int?, val gegruendet: Int?, val sitz: String?, val eigentuemer: String?, val mutter: String?, val website: String)

    private val FIRMA_HINWEISE = listOf("P1128", "P452", "P414", "P159", "P749", "P127", "P2139", "P571")

    fun searchUrl(name: String, sprache: String, enc: (String) -> String) =
        "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=${enc(name)}&language=$sprache&uselang=$sprache&limit=5&format=json&type=item"

    fun entitiesUrl(ids: List<String>, props: String, sprachen: String? = null) =
        "https://www.wikidata.org/w/api.php?action=wbgetentities&ids=${ids.joinToString("|")}&props=$props" +
            (sprachen?.let { "&languages=$it" } ?: "") + "&format=json"

    // Identifiers of the search hits in hit order
    fun matchFor(antwort: String): List<String> = runCatching {
        json.parseToJsonElement(antwort).jsonObject["search"]!!.jsonArray.mapNotNull { (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull }
    }.getOrDefault(emptyList())

    private fun claimQualifiers(anspruch: JsonObject?, prop: String): List<JsonObject> =
        ((anspruch?.get(prop) as? JsonArray).orEmpty()).mapNotNull { it as? JsonObject }

    private fun claimDataValue(c: JsonObject): JsonObject? = (c["mainsnak"] as? JsonObject)?.get("datavalue")?.let { (it as? JsonObject)?.get("value") as? JsonObject }

    private fun linkEntries(anspruch: JsonObject?, prop: String): String? =
        claimQualifiers(anspruch, prop).firstNotNullOfOrNull { claimDataValue(it)?.get("id")?.jsonPrimitive?.contentOrNull }

    // "+1998-09-04T00:00:00Z" -> 1998; only one year stored
    internal fun yearFor(zeit: String?): Int? = zeit?.let { Regex("^[+-]?(\\d{1,4})").find(it)?.groupValues?.get(1)?.toIntOrNull() }

    // Answer of wbgetentities (props=claims): first item that looks like a company
    fun firstCompanyMatch(antwort: String, reihenfolge: List<String>): Roh? = runCatching {
        val eintraege = json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject
        for (id in reihenfolge) {
            val e = eintraege[id] as? JsonObject ?: continue
            val a = e["claims"] as? JsonObject ?: continue
            companyFromEntity(id, a)?.let { return@runCatching it }
        }
        null
    }.getOrNull()

    // Properties that the company check and the details need (fetched individually, see WikidataAnspruch)
    internal val FIRMA_EIGENSCHAFTEN = listOf("P31") + FIRMA_HINWEISE + listOf("P856")

    // Details of a company from the statements of an item; null if the item is not a company
    internal fun companyFromEntity(id: String, a: JsonObject): Roh? {
        // Humans are not companies
        if (claimQualifiers(a, "P31").any { claimDataValue(it)?.get("id")?.jsonPrimitive?.contentOrNull == "Q5" }) return null
        if (FIRMA_HINWEISE.none { a.containsKey(it) }) return null
        // Employees: the value with the latest point in time (P585), otherwise the last one named
        val ma = claimQualifiers(a, "P1128").mapNotNull { c ->
            val v = claimDataValue(c)?.get("amount")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toLong() ?: return@mapNotNull null
            val q = (c["qualifiers"] as? JsonObject)?.get("P585") as? JsonArray
            val z = q?.firstOrNull()?.let { (it as? JsonObject)?.get("datavalue") }?.let { ((it as? JsonObject)?.get("value") as? JsonObject)?.get("time")?.jsonPrimitive?.contentOrNull }
            Triple(v, yearFor(z), z.orEmpty())
        }
        val neuester = ma.maxByOrNull { it.third } ?: ma.lastOrNull()
        val gegruendet = claimQualifiers(a, "P571").firstNotNullOfOrNull { yearFor(claimDataValue(it)?.get("time")?.jsonPrimitive?.contentOrNull) }
        val web = bestWebsite(claimQualifiers(a, "P856"))
        return Roh(id, neuester?.first, neuester?.second, gegruendet, linkEntries(a, "P159"), linkEntries(a, "P127"), linkEntries(a, "P749"), web)
    }

    // Labels (props=labels) for identifiers, in the desired language, otherwise English
    fun placeLabels(antwort: String, sprache: String): Map<String, String> = runCatching {
        json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject.mapNotNull { (id, e) ->
            val l = (e as? JsonObject)?.get("labels") as? JsonObject ?: return@mapNotNull null
            val t = ((l[sprache] ?: l["en"]) as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            id to t
        }.toMap()
    }.getOrDefault(emptyMap())

    // A state is not a parent company ("Deutschland" for Deutsche Bahn): it is already listed as owner
    private fun isSovereignState(name: String): Boolean =
        name.isNotBlank() && app.tryfolio.engine.Regionen.LAENDER.any { it.de.equals(name, true) || it.en.equals(name, true) }

    fun joinTogether(r: Roh, namen: Map<String, String>): Angaben {
        val mutter = r.mutter?.let { namen[it] }.orEmpty().takeIf { !isSovereignState(it) }.orEmpty()
        return usableUrl(Angaben(
            r.mitarbeiter, r.jahr, r.gegruendet, r.sitz?.let { namen[it] }.orEmpty(), r.eigentuemer?.let { namen[it] }.orEmpty(),
            mutter, r.website, r.kennung,
        ), java.time.LocalDate.now().year)
    }

    private val GENERISCH = setOf("com", "org", "net", "io", "eu", "info", "int")

    // Types of items that are a building (Bahntower, high-rise, castle): the place where it stands then counts as headquarters
    private val GEBAEUDE = setOf("Q41176", "Q11303", "Q811979", "Q13402009", "Q1021645", "Q12518", "Q2087181", "Q16560", "Q23413", "Q57831", "Q3947")

    // Answer of wbgetentities (props=claims) on the headquarters: if it is a building, the identifier of the place (P131), otherwise null
    internal fun headquartersCity(antwort: String, sitz: String): String? = runCatching {
        val a = json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject[sitz]?.let { (it as? JsonObject)?.get("claims") as? JsonObject } ?: return null
        headquartersCityFrom(a)
    }.getOrNull()

    // Like headquartersCity, from the statements of the headquarters
    internal fun headquartersCityFrom(a: JsonObject): String? {
        val arten = claimQualifiers(a, "P31").mapNotNull { claimDataValue(it)?.get("id")?.jsonPrimitive?.contentOrNull }
        if (arten.none { it in GEBAEUDE }) return null
        return linkEntries(a, "P131")
    }

    // Best website (P856): rank "preferred" first, deprecated and ended statements never, statements for a specific country or a
    // language (qualifiers P407, P1001, P3005) after the general ones, addresses with a country suffix (co.uk, .de) after those with
    // a generic suffix; otherwise the first. Empty without a usable statement.
    internal fun bestWebsite(angaben: List<JsonObject>): String {
        class Kandidat(val url: String, val index: Int, val rang: Int, val speziell: Int, val land: Int)
        val k = angaben.withIndex().mapNotNull { (i, c) ->
            val rang = (c["rank"] as? JsonPrimitive)?.contentOrNull
            if (rang == "deprecated") return@mapNotNull null
            val q = c["qualifiers"] as? JsonObject
            if (q?.containsKey("P582") == true) return@mapNotNull null
            val url = ((c["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return@mapNotNull null
            val speziell = if (q != null && listOf("P407", "P1001", "P3005").any { q.containsKey(it) }) 1 else 0
            val endung = Browserkennung.hostOf(url).substringAfterLast('.')
            Kandidat(url, i, if (rang == "preferred") 0 else 1, speziell, if (endung in GENERISCH) 0 else 1)
        }
        return k.minWithOrNull(compareBy<Kandidat>({ it.rang }, { it.speziell }, { it.land }, { it.index }))?.url.orEmpty()
    }

    // Do not show weak or impossible figures: number of employees below one, over five million or older than four years
    // (without a date it stays, with a year the date is shown), founding in the future or before 1400
    fun usableUrl(a: Angaben, jahrJetzt: Int): Angaben {
        val ma = a.mitarbeiter?.takeIf { it in 1L..5_000_000L && (a.mitarbeiterJahr == null || a.mitarbeiterJahr >= jahrJetzt - 4) }
        return a.copy(mitarbeiter = ma, mitarbeiterJahr = if (ma == null) null else a.mitarbeiterJahr, gegruendet = a.gegruendet?.takeIf { it in 1400..jahrJetzt })
    }

    // Whole path: search, items of the hits, labels of the references. get delivers the response text or null.
    suspend fun loadFrom(name: String, sprache: String, enc: (String) -> String, get: suspend (String) -> String?): Angaben? {
        // Without an answer (no network) this is a failure, not a "nothing found": the caller does not store it
        val ids = (get(searchUrl(name, sprache, enc)) ?: error("Wikidata nicht erreichbar")).let { matchFor(it) }.take(5)
        if (ids.isEmpty()) return null
        // One hit after another and only the statements needed (never the full items of five hits at once)
        var gefunden: Roh? = null
        for (id in ids) {
            val claims = WikidataAnspruch.loadFrom(id, FIRMA_EIGENSCHAFTEN, 0L, get) ?: error("Wikidata nicht erreichbar")
            gefunden = companyFromEntity(id, claims)
            if (gefunden != null) break
        }
        var roh: Roh = gefunden ?: return null
        // The headquarters is a building (such as a high-rise): instead the place where it stands
        roh.sitz?.let { sid ->
            val ort = WikidataAnspruch.loadFrom(sid, listOf("P31", "P131"), 0L, get)?.let { headquartersCityFrom(it) }
            if (ort != null) roh = Roh(roh.kennung, roh.mitarbeiter, roh.jahr, roh.gegruendet, ort, roh.eigentuemer, roh.mutter, roh.website)
        }
        val verweise = listOfNotNull(roh.sitz, roh.eigentuemer, roh.mutter).distinct()
        val namen = if (verweise.isEmpty()) emptyMap() else get(entitiesUrl(verweise, "labels", "$sprache|en"))?.let { placeLabels(it, sprache) }.orEmpty()
        return joinTogether(roh, namen).takeIf { !it.leer }
    }
}
