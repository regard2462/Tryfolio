package app.tryfolio.market

import app.tryfolio.engine.Lautschrift
import app.tryfolio.engine.Netz
import app.tryfolio.engine.Schrift
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import app.tryfolio.engine.replaceSparingly

// [0.80] Wikipedia and Wikidata on companies and persons in the network, never via a name search.
//
// Company: the Wikidata entry comes only via an ID: the node's own ID, otherwise LEI (P1278), SEC CIK (P5531)
// or ISIN (P946), searched with haswbstatement. More than one hit or none does not count. If the node has no ID of its own,
// the entry applies that is listed as subsidiary (P749) or parent of the neighboring company in the network whose ID
// is established, and whose name matches the node; here too exactly one must match.
// Person: only via the CIK (P5531), the node's ID or a statement connecting them to a company of the network
// (board member P3320 of the company, employer P108), and the name must match. Exactly one hit, otherwise nothing.
// Better no information than wrong information.
// Display: summary of the Wikipedia article from the entry's sitelink (text under CC BY-SA 4.0), data from Wikidata (CC0).
// Image: only from Wikimedia Commons and only with a known free license; author and license per file from extmetadata of the Commons API.
object NetzWiki {
    @Serializable
    class Profil(
        val qid: String = "", val label: String = "", val beschreibung: String = "",
        val sprache: String = "", val titel: String = "", val artikel: String = "", val auszug: String = "",
        val bild: String = "", val bildSeite: String = "",
        val bildUrheber: String = "", val bildLizenz: String = "", val bildLizenzUrl: String = "",
        val firma: FirmaWikidata.Angaben? = null,
        val geboren: Int? = null, val gestorben: Int? = null, val arbeitgeber: List<String> = emptyList(),
    ) {
        // An image is known but its license not checked (old stored state or Commons unreachable): reload
        fun isImagePending(): Boolean = bildSeite.isNotBlank() && bildLizenz.isBlank()

        // The image may appear only with a known free license
        fun isImageFree(): Boolean = bild.isNotBlank() && bildLizenz.isNotBlank()
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val QID = Regex("^Q[0-9]{1,12}$")
    private val LEI = Regex("^[A-Z0-9]{18}[0-9]{2}$")
    private val ISIN = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")
    private val CIK = Regex("^[0-9]{1,10}$")
    private const val API = "https://www.wikidata.org/w/api.php"

    // ------------------------------------------------------------ Addresses

    fun searchUrl(eigenschaft: String, wert: String, grenze: Int = 5): String =
        "$API?action=query&list=search&srsearch=haswbstatement:$eigenschaft=$wert&srlimit=$grenze&srprop=&format=json"

    fun entityUrl(ids: List<String>, props: String): String =
        "$API?action=wbgetentities&ids=${ids.joinToString("|")}&props=$props&languages=de|en&sitefilter=dewiki|enwiki&format=json"

    fun urlOfSummary(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/api/rest_v1/page/summary/" + enc(titel.replace(' ', '_'))

    // Author and license of a Commons file; datei is as it appears in the image address and the file page (encoded)
    fun imageLicenseUrl(datei: String): String =
        "https://commons.wikimedia.org/w/api.php?action=query&titles=File:$datei&prop=imageinfo&iiprop=extmetadata&format=json"

    // The CIK appears in Wikidata sometimes with, sometimes without leading zeros
    fun cikVariants(cik: String): List<String> {
        val z = cik.trimStart('0').ifEmpty { "0" }
        return listOf(z, z.padStart(10, '0')).distinct()
    }

    // ------------------------------------------------------------ Selection

    // IDs of the hits of a search (haswbstatement); null for an unreadable response
    fun matchFor(antwort: String): List<String>? = runCatching {
        json.parseToJsonElement(antwort).jsonObject["query"]!!.jsonObject["search"]!!.jsonArray
            .mapNotNull { (it as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { t -> QID.matches(t) } }
    }.getOrNull()

    // Unique entry from the hit lists per ID: exactly one entry that is in every non-empty list. Empty lists
    // do not count (the ID is not in Wikidata). Two different single hits are a contradiction: nothing.
    fun chooseValue(listen: List<List<String>>): String? {
        val belegt = listen.map { it.distinct() }.filter { it.isNotEmpty() }
        if (belegt.isEmpty()) return null
        val einzeln = belegt.filter { it.size == 1 }.map { it[0] }.distinct()
        if (einzeln.size > 1) return null
        val kandidat: String = if (einzeln.size == 1) einzeln[0] else belegt.map { it.toSet() }.reduce { a, b -> a intersect b }.singleOrNull() ?: return null
        return kandidat.takeIf { k -> belegt.all { k in it } }
    }

    private val TITEL = setOf("jr", "sr", "ii", "iii", "iv", "dr", "mr", "ms", "mrs", "prof", "md", "phd")

    private fun wordList(name: String): List<String> =
        name.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(' ').filter { it.isNotEmpty() && it !in TITEL }

    // Person's name matches the label: same surname, first name equal or its short form ("Tim", "Timothy"),
    // middle names with different initial letters do not match ("Michael J Jones", "Michael K Jones").
    fun personMatches(knoten: String, beschriftung: String): Boolean {
        val a = wordList(knoten)
        val b = wordList(beschriftung)
        if (a.size < 2 || b.size < 2 || a.last() != b.last()) return false
        val va = a.first()
        val vb = b.first()
        val vorname = va == vb || (minOf(va.length, vb.length) >= 3 && (va.startsWith(vb) || vb.startsWith(va)))
        if (!vorname) return false
        val ma = a.subList(1, a.size - 1)
        val mb = b.subList(1, b.size - 1)
        return !(ma.isNotEmpty() && mb.isNotEmpty() && ma[0][0] != mb[0][0])
    }

    // Full normalized name of the company equal (never empty)
    fun companyMatches(namen: Collection<String>, beschriftung: String): Boolean {
        val v = Netz.fullCompanyName(beschriftung)
        return v.isNotEmpty() && namen.any { Netz.fullCompanyName(it) == v }
    }

    // ------------------------------------------------------------ Reading the entries

    class Eintrag(
        val qid: String, val mensch: Boolean, val beschriftungen: Map<String, String>, val beschreibungen: Map<String, String>,
        val seiten: Map<String, String>, val ansprueche: JsonObject,
    )

    private fun JsonObject.languageMap(feld: String, schluessel: String): Map<String, String> =
        (this[feld] as? JsonObject)?.entries?.mapNotNull { (k, v) -> (v as? JsonObject)?.get(schluessel)?.jsonPrimitive?.contentOrNull?.let { k to it } }?.toMap().orEmpty()

    // Response of wbgetentities (claims, labels, descriptions, sitelinks)
    fun entryFor(antwort: String, q: String): Eintrag? = runCatching {
        val e = json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject[q] as? JsonObject ?: return null
        val c = e["claims"] as? JsonObject ?: JsonObject(emptyMap())
        Eintrag(q, ids(c, "P31").contains("Q5"), e.languageMap("labels", "value"), e.languageMap("descriptions", "value"), e.languageMap("sitelinks", "title"), c)
    }.getOrNull()

    // Labels per entry (all fetched languages)
    fun entityLabels(antwort: String): Map<String, List<String>> = runCatching {
        json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject.mapNotNull { (id, e) ->
            val l = (e as? JsonObject)?.languageMap("labels", "value")?.values?.toList().orEmpty()
            if (l.isEmpty()) null else id to l
        }.toMap()
    }.getOrDefault(emptyMap())

    // References of a property; statements with an end time (P582) no longer apply
    fun ids(claims: JsonObject, prop: String, auchBeendete: Boolean = false): List<String> =
        (claims[prop] as? JsonArray).orEmpty().mapNotNull { c ->
            val o = c as? JsonObject ?: return@mapNotNull null
            if (!auchBeendete && (o["qualifiers"] as? JsonObject)?.containsKey("P582") == true) return@mapNotNull null
            (((o["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
        }

    private fun yearFor(claims: JsonObject, prop: String): Int? =
        (claims[prop] as? JsonArray).orEmpty().firstNotNullOfOrNull { c ->
            val z = ((((c as? JsonObject)?.get("mainsnak") as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject)?.get("time")?.jsonPrimitive?.contentOrNull
            FirmaWikidata.yearFor(z)
        }

    // ------------------------------------------------------------ Wikipedia

    class Zusammenfassung(val sprache: String, val titel: String, val auszug: String, val seite: String, val bild: String, val bildSeite: String)

    // File on Wikimedia Commons: freely licensed; images that exist only locally in one language edition (logos under protection) are left out
    private val COMMONS = Regex("/wikipedia/commons/(?:thumb/)?[0-9a-f]/[0-9a-f]{2}/([^/?#]+)")

    // Response of the summary. Only an article (no disambiguation) whose entry is the same as our Wikidata entry.
    fun summaryOf(antwort: String, sprache: String, q: String): Zusammenfassung? = runCatching {
        val o = json.parseToJsonElement(antwort).jsonObject
        if (o["type"]?.jsonPrimitive?.contentOrNull != "standard") return null
        o["wikibase_item"]?.jsonPrimitive?.contentOrNull?.let { if (it != q) return null }
        val text = o["extract"]?.jsonPrimitive?.contentOrNull?.let { Lautschrift.withoutFilter(it) }?.trim()?.takeIf { it.length >= 30 } ?: return null
        val titel = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val seite = ((o["content_urls"] as? JsonObject)?.get("desktop") as? JsonObject)?.get("page")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.startsWith("https://$sprache.wikipedia.org/") }
            ?: "https://$sprache.wikipedia.org/wiki/" + titel.replace(' ', '_')
        val bild = ((o["thumbnail"] as? JsonObject)?.get("source")?.jsonPrimitive?.contentOrNull)?.takeIf { it.startsWith("https://") }
        val datei = bild?.let { COMMONS.find(it)?.groupValues?.get(1) }
        Zusammenfassung(sprache, titel, text, seite, if (datei != null) bild else "", if (datei != null) "https://commons.wikimedia.org/wiki/File:$datei" else "")
    }.getOrNull()

    // Author, license and license address of a Commons image; author and address can be empty, the license never
    class BildLizenz(val urheber: String, val lizenz: String, val lizenzUrl: String)

    // Free: CC0, public domain (Public domain, PD), CC BY and CC BY-SA in any version. Everything else (NC, ND, GFDL alone, unknown) is not.
    private val FREIE_LIZENZ = Regex("^(CC0([ -].*)?|(Public domain|Gemeinfrei|PD)([ -].*)?|CC[ -]BY(-SA)?([ -][0-9].*)?)$", RegexOption.IGNORE_CASE)

    fun isFreeLicense(kurzname: String): Boolean = FREIE_LIZENZ.matches(kurzname.trim())

    // Text from the HTML of a Commons field (Artist contains links and character references)
    fun toPlainText(html: String): String {
        var t = html.replace(Regex("(?i)<br\\s*/?>"), " ").replace(Regex("<[^>]*>"), "")
        t = t.replaceSparingly(Regex("&#([xX]?)([0-9a-fA-F]+);")) { m ->
            val z = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)
            if (z != null && z in 1..0xFFFF) z.toChar().toString() else ""
        }
        t = t.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    // Response of the Commons API (extmetadata): null for an unreadable response, missing file, missing or non-free license
    fun imageLicense(antwort: String): BildLizenz? = runCatching {
        val seiten = json.parseToJsonElement(antwort).jsonObject["query"]!!.jsonObject["pages"]!!.jsonObject
        val meta = seiten.values.firstNotNullOfOrNull { ((it as? JsonObject)?.get("imageinfo") as? JsonArray)?.firstOrNull() as? JsonObject }
            ?.get("extmetadata") as? JsonObject ?: return null
        fun fieldOf(name: String): String? = ((meta[name] as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull
        if (fieldOf("NonFree")?.trim().equals("true", ignoreCase = true)) return null
        val lizenz = fieldOf("LicenseShortName")?.let { toPlainText(it) }?.takeIf { it.isNotEmpty() } ?: return null
        if (!isFreeLicense(lizenz)) return null
        val urheber = fieldOf("Artist")?.let { toPlainText(it) }.orEmpty()
        // Only license texts of Creative Commons are linked
        val url = fieldOf("LicenseUrl")?.trim()?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://creativecommons.org/") }.orEmpty()
        BildLizenz(urheber, lizenz, url)
    }.getOrNull()

    // ------------------------------------------------------------ Mapping

    private fun missingText(): Nothing = error("Wikidata nicht erreichbar")

    private suspend fun suche(eigenschaft: String, wert: String, grenze: Int, holen: suspend (String) -> String?): List<String> =
        matchFor(holen(searchUrl(eigenschaft, wert, grenze)) ?: missingText()) ?: missingText()

    // Hit lists per existing ID of the node (LEI, CIK, ISIN); valid forms only
    private suspend fun identifierLists(k: Netz.Knoten, isin: String?, holen: suspend (String) -> String?): List<List<String>> {
        val l = ArrayList<List<String>>()
        k.lei?.takeIf { LEI.matches(it) }?.let { l += suche("P1278", it, 5, holen) }
        k.cik?.takeIf { CIK.matches(it) }?.let { c -> l += cikVariants(c).flatMap { suche("P5531", it, 5, holen) }.distinct() }
        isin?.takeIf { ISIN.matches(it) }?.let { l += suche("P946", it, 5, holen) }
        return l
    }

    // Entry of a company via its IDs; the node's own ID applies first
    suspend fun companyIdentifier(k: Netz.Knoten, isin: String?, holen: suspend (String) -> String?): String? {
        k.wikidata?.takeIf { QID.matches(it) }?.let { return it }
        return chooseValue(identifierLists(k, isin, holen))
    }

    // Labels of the candidates (at most n) and of the hits that pass the test
    private suspend fun findMatching(kandidaten: Collection<String>, n: Int, holen: suspend (String) -> String?, passt: (String) -> Boolean): Set<String> {
        val gefunden = LinkedHashSet<String>()
        for (teil in kandidaten.take(n).chunked(50)) {
            val t = holen(entityUrl(teil, "labels")) ?: missingText()
            for ((id, ls) in entityLabels(t)) if (ls.any(passt)) gefunden += id
        }
        return gefunden
    }

    // Company without its own ID: the entry listed as subsidiary or parent of a neighboring company with an established ID
    private suspend fun qidViaNeighbors(k: Netz.Knoten, graph: Netz.Graph, holen: suspend (String) -> String?): String? {
        val namen = listOfNotNull(k.name, k.nameEn).filter { Schrift.isLatinText(it) }
        if (namen.none { Netz.fullCompanyName(it).isNotEmpty() }) return null
        // Neighbor and whether it is the parent (edge subsidiary: von is the parent, nach the subsidiary)
        val nachbarn = graph.edgesOf(k.id).filter { it.art == Netz.Art.TOCHTER }.mapNotNull { e ->
            graph.knoten[e.oppositeEnd(k.id)]?.takeIf { it.typ == Netz.Typ.FIRMA && it.id != k.id && (it.wikidata != null || it.cik != null || it.lei != null) }?.let { it to (e.nach == k.id) }
        }.distinctBy { it.first.id }.sortedBy { if (it.first.wikidata != null) 0 else 1 }.take(3)
        for ((n, mutter) in nachbarn) {
            val nq = companyIdentifier(n, null, holen) ?: continue
            val kandidaten = LinkedHashSet<String>()
            if (mutter) kandidaten += suche("P749", nq, 100, holen)
            else holen(entityUrl(listOf(nq), "claims"))?.let { entryFor(it, nq) }?.let { kandidaten += ids(it.ansprueche, "P749") + ids(it.ansprueche, "P127") }
            kandidaten.remove(nq)
            if (kandidaten.isEmpty()) continue
            val treffer = findMatching(kandidaten, 100, holen) { companyMatches(namen, it) }
            if (treffer.size == 1) return treffer.first()
            if (treffer.size > 1) return null
        }
        return null
    }

    // Entry of the company: ID, otherwise neighboring company. If IDs exist and yield hits, they alone decide.
    suspend fun companyQid(k: Netz.Knoten, isin: String?, graph: Netz.Graph, holen: suspend (String) -> String?): String? {
        k.wikidata?.takeIf { QID.matches(it) }?.let { return it }
        val listen = identifierLists(k, isin, holen)
        if (listen.any { it.isNotEmpty() }) return chooseValue(listen)
        return qidViaNeighbors(k, graph, holen)
    }

    // Entry of the person: CIK or ID of the node, otherwise board member or employee of a company of the network. The name must
    // match the label (laden checks that); firmenQ are the established entries of the companies where they hold a mandate.
    suspend fun personQid(k: Netz.Knoten, firmenQ: List<String>, holen: suspend (String) -> String?): String? {
        k.wikidata?.takeIf { QID.matches(it) }?.let { return it }
        k.cik?.takeIf { CIK.matches(it) }?.let { c ->
            val t = cikVariants(c).flatMap { suche("P5531", it, 5, holen) }.distinct()
            if (t.size == 1) return t[0]
            if (t.size > 1) return null
        }
        for (f in firmenQ.take(3)) {
            val kandidaten = LinkedHashSet<String>()
            holen(entityUrl(listOf(f), "claims"))?.let { entryFor(it, f) }?.let { kandidaten += ids(it.ansprueche, "P3320") }
            kandidaten += suche("P108", f, 150, holen)
            if (kandidaten.isEmpty()) continue
            val treffer = findMatching(kandidaten, 150, holen) { personMatches(k.name, it) }
            if (treffer.size == 1) return treffer.first()
            if (treffer.size > 1) return null
        }
        return null
    }

    // Latin name of a company from the label of its entry (German or English), if the entry is established via an ID;
    // otherwise null. For names from registers in another script without Latin transliteration.
    suspend fun latinName(k: Netz.Knoten, sprache: String, holen: suspend (String) -> String?): String? {
        val q = companyIdentifier(k, null, holen) ?: return null
        val t = holen(entityUrl(listOf(q), "labels")) ?: missingText()
        val e = entryFor(t, q) ?: return null
        if (e.mensch) return null
        val reihenfolge = WikiRueckfall.seriesOf(sprache == "de", gegenrichtung = true)
        return reihenfolge.firstNotNullOfOrNull { l -> e.beschriftungen[l]?.takeIf { Schrift.isLatinText(it) && it.isNotBlank() } }
    }

    // Image of a summary with a checked license (rules as in the comment of laden): without a free license no image
    class BildErgebnis(val bild: String, val bildSeite: String, val lizenz: BildLizenz?)

    suspend fun checkImage(bild: String, bildSeite: String, sperre: () -> Boolean, holen: suspend (String) -> String?): BildErgebnis {
        if (bild.isBlank()) return BildErgebnis(bild, bildSeite, null)
        val datei = bildSeite.substringAfter("/wiki/File:", "")
        val antwort = if (datei.isEmpty() || sperre()) null else holen(imageLicenseUrl(datei))
        val lizenz = antwort?.let { imageLicense(it) }
        if (lizenz != null) return BildErgebnis(bild, bildSeite, lizenz)
        return BildErgebnis("", if (datei.isEmpty() || antwort != null) "" else bildSeite, null)
    }

    // ------------------------------------------------------------ Profile

    // Whole path for one node (company or person). null: no unique entry. An error (no network) throws.
    // sperre: Wikipedia is blocked (no fetch of the summary).
    suspend fun loadFrom(
        k: Netz.Knoten, graph: Netz.Graph, isin: String?, sprache: String, enc: (String) -> String,
        sperre: () -> Boolean, holen: suspend (String) -> String?,
    ): Profil? {
        val person = k.typ == Netz.Typ.PERSON
        val q = if (person) {
            val firmen = graph.edgesOf(k.id).filter { it.art == Netz.Art.MANDAT }.mapNotNull { graph.knoten[it.oppositeEnd(k.id)] }
                .filter { it.typ == Netz.Typ.FIRMA }.distinctBy { it.id }.take(3)
            val fq = firmen.mapNotNull { f -> companyQid(f, null, graph, holen) }.distinct()
            personQid(k, fq, holen)
        } else if (k.typ == Netz.Typ.FIRMA) companyQid(k, isin, graph, holen) else null
        if (q == null) return null
        val text = holen(entityUrl(listOf(q), "claims|labels|descriptions|sitelinks")) ?: missingText()
        val e = entryFor(text, q) ?: return null
        if (e.mensch != person) return null
        if (person && e.beschriftungen.values.none { personMatches(k.name, it) }) return null
        val label = e.beschriftungen[sprache] ?: e.beschriftungen["en"].orEmpty()
        val beschreibung = e.beschreibungen[sprache] ?: e.beschreibungen["en"].orEmpty()
        // Wikipedia: the app's language, otherwise the other one; the title comes from the entry's sitelink
        var wiki: Zusammenfassung? = null
        if (!sperre()) {
            for (l in WikiRueckfall.seriesOf(sprache == "de", gegenrichtung = true)) {
                val titel = e.seiten[l + "wiki"] ?: continue
                val s = holen(urlOfSummary(l, titel, enc))?.let { summaryOf(it, l, q) }
                if (s != null) { wiki = s; break }
            }
        }
        // Image only with a known free license. Commons unreachable or blocked: no image, the page is noted
        // (bildOffen) so that it is queried again next time. Non-free or without license info: no image, nothing noted.
        val geprueft = checkImage(wiki?.bild.orEmpty(), wiki?.bildSeite.orEmpty(), sperre, holen)
        val bild = geprueft.bild
        val bildSeite = geprueft.bildSeite
        val lizenzInfo = geprueft.lizenz
        var firma: FirmaWikidata.Angaben? = null
        var geboren: Int? = null
        var gestorben: Int? = null
        var arbeitgeber: List<String> = emptyList()
        if (person) {
            geboren = yearFor(e.ansprueche, "P569")
            gestorben = yearFor(e.ansprueche, "P570")
            val stellen = ids(e.ansprueche, "P108").distinct().take(3)
            if (stellen.isNotEmpty()) arbeitgeber = holen(FirmaWikidata.entitiesUrl(stellen, "labels", "$sprache|en"))
                ?.let { FirmaWikidata.placeLabels(it, sprache) }?.let { m -> stellen.mapNotNull { m[it] } }.orEmpty()
        } else {
            firma = FirmaWikidata.firstCompanyMatch(text, listOf(q))?.let { r ->
                val verweise = listOfNotNull(r.sitz, r.eigentuemer, r.mutter).distinct()
                val namen = if (verweise.isEmpty()) emptyMap()
                else holen(FirmaWikidata.entitiesUrl(verweise, "labels", "$sprache|en"))?.let { FirmaWikidata.placeLabels(it, sprache) }.orEmpty()
                FirmaWikidata.joinTogether(r, namen).takeIf { !it.leer }
            }
        }
        return Profil(
            q, label, beschreibung, wiki?.sprache.orEmpty(), wiki?.titel.orEmpty(), wiki?.seite.orEmpty(), wiki?.auszug.orEmpty(),
            bild, bildSeite, lizenzInfo?.urheber.orEmpty(), lizenzInfo?.lizenz.orEmpty(), lizenzInfo?.lizenzUrl.orEmpty(),
            firma, geboren, gestorben, arbeitgeber,
        )
    }
}
