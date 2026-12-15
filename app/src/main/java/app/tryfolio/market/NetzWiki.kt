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
import app.tryfolio.engine.replaceSparsam

// [0.80] Wikipedia und Wikidata zu Firmen und Personen im Netz, nie ueber eine Namenssuche.
//
// Firma: der Wikidata-Eintrag kommt nur ueber eine Kennung: die Kennung des Knotens selbst, sonst LEI (P1278), SEC-CIK (P5531)
// oder ISIN (P946), gesucht mit haswbstatement. Mehr als ein Treffer oder keiner zaehlt nicht. Hat der Knoten keine eigene
// Kennung, gilt der Eintrag, der als Tochter (P749) oder Mutter der Nachbarfirma des Netzes eingetragen ist, deren Kennung
// feststeht, und dessen Name zum Knoten passt; auch hier muss genau einer passen.
// Person: nur ueber die CIK (P5531), die Kennung des Knotens oder eine Aussage, die sie mit einer Firma des Netzes verbindet
// (Mitglied im Verwaltungsrat P3320 der Firma, Arbeitgeber P108), und der Name muss passen. Genau ein Treffer, sonst nichts.
// Lieber keine Angabe als eine falsche.
// Anzeige: Kurzfassung des Wikipedia-Artikels aus dem Sitelink des Eintrags (Text unter CC BY-SA 4.0), Angaben aus Wikidata (CC0).
// Bild: nur von Wikimedia Commons und nur mit bekannter freier Lizenz; Urheber und Lizenz je Datei aus extmetadata der Commons-API.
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
        // Ein Bild ist bekannt, seine Lizenz aber nicht geprueft (alter Speicherstand oder Commons nicht erreichbar): neu laden
        fun bildOffen(): Boolean = bildSeite.isNotBlank() && bildLizenz.isBlank()

        // Das Bild darf nur mit bekannter freier Lizenz erscheinen
        fun bildFrei(): Boolean = bild.isNotBlank() && bildLizenz.isNotBlank()
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val QID = Regex("^Q[0-9]{1,12}$")
    private val LEI = Regex("^[A-Z0-9]{18}[0-9]{2}$")
    private val ISIN = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")
    private val CIK = Regex("^[0-9]{1,10}$")
    private const val API = "https://www.wikidata.org/w/api.php"

    // ------------------------------------------------------------ Adressen

    fun suchAdresse(eigenschaft: String, wert: String, grenze: Int = 5): String =
        "$API?action=query&list=search&srsearch=haswbstatement:$eigenschaft=$wert&srlimit=$grenze&srprop=&format=json"

    fun eintragAdresse(ids: List<String>, props: String): String =
        "$API?action=wbgetentities&ids=${ids.joinToString("|")}&props=$props&languages=de|en&sitefilter=dewiki|enwiki&format=json"

    fun zusammenfassungAdresse(sprache: String, titel: String, enc: (String) -> String): String =
        "https://$sprache.wikipedia.org/api/rest_v1/page/summary/" + enc(titel.replace(' ', '_'))

    // Urheber und Lizenz einer Commons-Datei; datei steht so, wie sie in der Bildadresse und der Dateiseite steht (kodiert)
    fun bildLizenzAdresse(datei: String): String =
        "https://commons.wikimedia.org/w/api.php?action=query&titles=File:$datei&prop=imageinfo&iiprop=extmetadata&format=json"

    // Die CIK steht bei Wikidata mal mit, mal ohne fuehrende Nullen
    fun cikFormen(cik: String): List<String> {
        val z = cik.trimStart('0').ifEmpty { "0" }
        return listOf(z, z.padStart(10, '0')).distinct()
    }

    // ------------------------------------------------------------ Auswahl

    // Kennungen der Treffer einer Suche (haswbstatement); null bei unlesbarer Antwort
    fun treffer(antwort: String): List<String>? = runCatching {
        json.parseToJsonElement(antwort).jsonObject["query"]!!.jsonObject["search"]!!.jsonArray
            .mapNotNull { (it as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { t -> QID.matches(t) } }
    }.getOrNull()

    // Eindeutiger Eintrag aus den Trefferlisten je Kennung: genau ein Eintrag, der in jeder nicht leeren Liste steht. Leere Listen
    // zaehlen nicht (die Kennung steht nicht bei Wikidata). Zwei verschiedene Einzeltreffer sind ein Widerspruch: nichts.
    fun waehle(listen: List<List<String>>): String? {
        val belegt = listen.map { it.distinct() }.filter { it.isNotEmpty() }
        if (belegt.isEmpty()) return null
        val einzeln = belegt.filter { it.size == 1 }.map { it[0] }.distinct()
        if (einzeln.size > 1) return null
        val kandidat: String = if (einzeln.size == 1) einzeln[0] else belegt.map { it.toSet() }.reduce { a, b -> a intersect b }.singleOrNull() ?: return null
        return kandidat.takeIf { k -> belegt.all { k in it } }
    }

    private val TITEL = setOf("jr", "sr", "ii", "iii", "iv", "dr", "mr", "ms", "mrs", "prof", "md", "phd")

    private fun woerter(name: String): List<String> =
        name.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(' ').filter { it.isNotEmpty() && it !in TITEL }

    // Name der Person passt zur Beschriftung: gleicher Nachname, Vorname gleich oder die Kurzform davon ("Tim", "Timothy"),
    // zweite Vornamen mit verschiedenem Anfangsbuchstaben passen nicht ("Michael J Jones", "Michael K Jones").
    fun personPasst(knoten: String, beschriftung: String): Boolean {
        val a = woerter(knoten)
        val b = woerter(beschriftung)
        if (a.size < 2 || b.size < 2 || a.last() != b.last()) return false
        val va = a.first()
        val vb = b.first()
        val vorname = va == vb || (minOf(va.length, vb.length) >= 3 && (va.startsWith(vb) || vb.startsWith(va)))
        if (!vorname) return false
        val ma = a.subList(1, a.size - 1)
        val mb = b.subList(1, b.size - 1)
        return !(ma.isNotEmpty() && mb.isNotEmpty() && ma[0][0] != mb[0][0])
    }

    // Voller normierter Name der Firma gleich (nie leer)
    fun firmaPasst(namen: Collection<String>, beschriftung: String): Boolean {
        val v = Netz.nameVoll(beschriftung)
        return v.isNotEmpty() && namen.any { Netz.nameVoll(it) == v }
    }

    // ------------------------------------------------------------ Lesen der Eintraege

    class Eintrag(
        val qid: String, val mensch: Boolean, val beschriftungen: Map<String, String>, val beschreibungen: Map<String, String>,
        val seiten: Map<String, String>, val ansprueche: JsonObject,
    )

    private fun JsonObject.sprachMap(feld: String, schluessel: String): Map<String, String> =
        (this[feld] as? JsonObject)?.entries?.mapNotNull { (k, v) -> (v as? JsonObject)?.get(schluessel)?.jsonPrimitive?.contentOrNull?.let { k to it } }?.toMap().orEmpty()

    // Antwort von wbgetentities (claims, labels, descriptions, sitelinks)
    fun eintrag(antwort: String, q: String): Eintrag? = runCatching {
        val e = json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject[q] as? JsonObject ?: return null
        val c = e["claims"] as? JsonObject ?: JsonObject(emptyMap())
        Eintrag(q, ids(c, "P31").contains("Q5"), e.sprachMap("labels", "value"), e.sprachMap("descriptions", "value"), e.sprachMap("sitelinks", "title"), c)
    }.getOrNull()

    // Beschriftungen je Eintrag (alle abgerufenen Sprachen)
    fun etiketten(antwort: String): Map<String, List<String>> = runCatching {
        json.parseToJsonElement(antwort).jsonObject["entities"]!!.jsonObject.mapNotNull { (id, e) ->
            val l = (e as? JsonObject)?.sprachMap("labels", "value")?.values?.toList().orEmpty()
            if (l.isEmpty()) null else id to l
        }.toMap()
    }.getOrDefault(emptyMap())

    // Verweise einer Eigenschaft; Aussagen mit Endzeitpunkt (P582) gelten nicht mehr
    fun ids(claims: JsonObject, prop: String, auchBeendete: Boolean = false): List<String> =
        (claims[prop] as? JsonArray).orEmpty().mapNotNull { c ->
            val o = c as? JsonObject ?: return@mapNotNull null
            if (!auchBeendete && (o["qualifiers"] as? JsonObject)?.containsKey("P582") == true) return@mapNotNull null
            (((o["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
        }

    private fun jahr(claims: JsonObject, prop: String): Int? =
        (claims[prop] as? JsonArray).orEmpty().firstNotNullOfOrNull { c ->
            val z = ((((c as? JsonObject)?.get("mainsnak") as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject)?.get("time")?.jsonPrimitive?.contentOrNull
            FirmaWikidata.jahr(z)
        }

    // ------------------------------------------------------------ Wikipedia

    class Zusammenfassung(val sprache: String, val titel: String, val auszug: String, val seite: String, val bild: String, val bildSeite: String)

    // Datei auf Wikimedia Commons: frei lizenziert; Bilder, die nur lokal in einer Sprachversion liegen (Logos mit Schutz), bleiben weg
    private val COMMONS = Regex("/wikipedia/commons/(?:thumb/)?[0-9a-f]/[0-9a-f]{2}/([^/?#]+)")

    // Antwort der Kurzfassung. Nur ein Artikel (keine Begriffsklaerung), dessen Eintrag derselbe ist wie unser Wikidata-Eintrag.
    fun zusammenfassung(antwort: String, sprache: String, q: String): Zusammenfassung? = runCatching {
        val o = json.parseToJsonElement(antwort).jsonObject
        if (o["type"]?.jsonPrimitive?.contentOrNull != "standard") return null
        o["wikibase_item"]?.jsonPrimitive?.contentOrNull?.let { if (it != q) return null }
        val text = o["extract"]?.jsonPrimitive?.contentOrNull?.let { Lautschrift.ohne(it) }?.trim()?.takeIf { it.length >= 30 } ?: return null
        val titel = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val seite = ((o["content_urls"] as? JsonObject)?.get("desktop") as? JsonObject)?.get("page")?.jsonPrimitive?.contentOrNull
            ?.takeIf { it.startsWith("https://$sprache.wikipedia.org/") }
            ?: "https://$sprache.wikipedia.org/wiki/" + titel.replace(' ', '_')
        val bild = ((o["thumbnail"] as? JsonObject)?.get("source")?.jsonPrimitive?.contentOrNull)?.takeIf { it.startsWith("https://") }
        val datei = bild?.let { COMMONS.find(it)?.groupValues?.get(1) }
        Zusammenfassung(sprache, titel, text, seite, if (datei != null) bild else "", if (datei != null) "https://commons.wikimedia.org/wiki/File:$datei" else "")
    }.getOrNull()

    // Urheber, Lizenz und Lizenzadresse eines Commons-Bilds; Urheber und Adresse koennen leer sein, die Lizenz nie
    class BildLizenz(val urheber: String, val lizenz: String, val lizenzUrl: String)

    // Frei: CC0, gemeinfrei (Public domain, PD), CC BY und CC BY-SA in jeder Fassung. Alles andere (NC, ND, GFDL allein, unbekannt) nicht.
    private val FREIE_LIZENZ = Regex("^(CC0([ -].*)?|(Public domain|Gemeinfrei|PD)([ -].*)?|CC[ -]BY(-SA)?([ -][0-9].*)?)$", RegexOption.IGNORE_CASE)

    fun freieLizenz(kurzname: String): Boolean = FREIE_LIZENZ.matches(kurzname.trim())

    // Text aus dem HTML eines Commons-Feldes (Artist enthaelt Links und Zeichenverweise)
    fun klartext(html: String): String {
        var t = html.replace(Regex("(?i)<br\\s*/?>"), " ").replace(Regex("<[^>]*>"), "")
        t = t.replaceSparsam(Regex("&#([xX]?)([0-9a-fA-F]+);")) { m ->
            val z = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)
            if (z != null && z in 1..0xFFFF) z.toChar().toString() else ""
        }
        t = t.replace("&nbsp;", " ").replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    // Antwort der Commons-API (extmetadata): null bei unlesbarer Antwort, fehlender Datei, fehlender oder unfreier Lizenz
    fun bildLizenz(antwort: String): BildLizenz? = runCatching {
        val seiten = json.parseToJsonElement(antwort).jsonObject["query"]!!.jsonObject["pages"]!!.jsonObject
        val meta = seiten.values.firstNotNullOfOrNull { ((it as? JsonObject)?.get("imageinfo") as? JsonArray)?.firstOrNull() as? JsonObject }
            ?.get("extmetadata") as? JsonObject ?: return null
        fun feld(name: String): String? = ((meta[name] as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull
        if (feld("NonFree")?.trim().equals("true", ignoreCase = true)) return null
        val lizenz = feld("LicenseShortName")?.let { klartext(it) }?.takeIf { it.isNotEmpty() } ?: return null
        if (!freieLizenz(lizenz)) return null
        val urheber = feld("Artist")?.let { klartext(it) }.orEmpty()
        // Nur Lizenztexte von Creative Commons werden verlinkt
        val url = feld("LicenseUrl")?.trim()?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://creativecommons.org/") }.orEmpty()
        BildLizenz(urheber, lizenz, url)
    }.getOrNull()

    // ------------------------------------------------------------ Zuordnung

    private fun fehlt(): Nothing = error("Wikidata nicht erreichbar")

    private suspend fun suche(eigenschaft: String, wert: String, grenze: Int, holen: suspend (String) -> String?): List<String> =
        treffer(holen(suchAdresse(eigenschaft, wert, grenze)) ?: fehlt()) ?: fehlt()

    // Trefferlisten je vorhandener Kennung des Knotens (LEI, CIK, ISIN); gueltige Formen nur
    private suspend fun kennungsListen(k: Netz.Knoten, isin: String?, holen: suspend (String) -> String?): List<List<String>> {
        val l = ArrayList<List<String>>()
        k.lei?.takeIf { LEI.matches(it) }?.let { l += suche("P1278", it, 5, holen) }
        k.cik?.takeIf { CIK.matches(it) }?.let { c -> l += cikFormen(c).flatMap { suche("P5531", it, 5, holen) }.distinct() }
        isin?.takeIf { ISIN.matches(it) }?.let { l += suche("P946", it, 5, holen) }
        return l
    }

    // Eintrag einer Firma ueber ihre Kennungen; die Kennung des Knotens selbst gilt zuerst
    suspend fun firmaKennung(k: Netz.Knoten, isin: String?, holen: suspend (String) -> String?): String? {
        k.wikidata?.takeIf { QID.matches(it) }?.let { return it }
        return waehle(kennungsListen(k, isin, holen))
    }

    // Beschriftungen der Kandidaten (hoechstens n) und der Treffer, auf die der Test passt
    private suspend fun passende(kandidaten: Collection<String>, n: Int, holen: suspend (String) -> String?, passt: (String) -> Boolean): Set<String> {
        val gefunden = LinkedHashSet<String>()
        for (teil in kandidaten.take(n).chunked(50)) {
            val t = holen(eintragAdresse(teil, "labels")) ?: fehlt()
            for ((id, ls) in etiketten(t)) if (ls.any(passt)) gefunden += id
        }
        return gefunden
    }

    // Firma ohne eigene Kennung: der Eintrag, der als Tochter oder Mutter einer Nachbarfirma mit feststehender Kennung steht
    private suspend fun ueberNachbarn(k: Netz.Knoten, graph: Netz.Graph, holen: suspend (String) -> String?): String? {
        val namen = listOfNotNull(k.name, k.nameEn).filter { Schrift.istLateinisch(it) }
        if (namen.none { Netz.nameVoll(it).isNotEmpty() }) return null
        // Nachbar und ob er die Mutter ist (Kante Tochter: von ist die Mutter, nach die Tochter)
        val nachbarn = graph.kanten(k.id).filter { it.art == Netz.Art.TOCHTER }.mapNotNull { e ->
            graph.knoten[e.andere(k.id)]?.takeIf { it.typ == Netz.Typ.FIRMA && it.id != k.id && (it.wikidata != null || it.cik != null || it.lei != null) }?.let { it to (e.nach == k.id) }
        }.distinctBy { it.first.id }.sortedBy { if (it.first.wikidata != null) 0 else 1 }.take(3)
        for ((n, mutter) in nachbarn) {
            val nq = firmaKennung(n, null, holen) ?: continue
            val kandidaten = LinkedHashSet<String>()
            if (mutter) kandidaten += suche("P749", nq, 100, holen)
            else holen(eintragAdresse(listOf(nq), "claims"))?.let { eintrag(it, nq) }?.let { kandidaten += ids(it.ansprueche, "P749") + ids(it.ansprueche, "P127") }
            kandidaten.remove(nq)
            if (kandidaten.isEmpty()) continue
            val treffer = passende(kandidaten, 100, holen) { firmaPasst(namen, it) }
            if (treffer.size == 1) return treffer.first()
            if (treffer.size > 1) return null
        }
        return null
    }

    // Eintrag der Firma: Kennung, sonst Nachbarfirma. Sind Kennungen da und liefern Treffer, entscheiden allein sie.
    suspend fun firmaQid(k: Netz.Knoten, isin: String?, graph: Netz.Graph, holen: suspend (String) -> String?): String? {
        k.wikidata?.takeIf { QID.matches(it) }?.let { return it }
        val listen = kennungsListen(k, isin, holen)
        if (listen.any { it.isNotEmpty() }) return waehle(listen)
        return ueberNachbarn(k, graph, holen)
    }

    // Eintrag der Person: CIK oder Kennung des Knotens, sonst Verwaltungsrat oder Mitarbeiter einer Firma des Netzes. Der Name muss
    // zur Beschriftung passen (das prueft laden); firmenQ sind die feststehenden Eintraege der Firmen, bei denen sie ein Mandat hat.
    suspend fun personQid(k: Netz.Knoten, firmenQ: List<String>, holen: suspend (String) -> String?): String? {
        k.wikidata?.takeIf { QID.matches(it) }?.let { return it }
        k.cik?.takeIf { CIK.matches(it) }?.let { c ->
            val t = cikFormen(c).flatMap { suche("P5531", it, 5, holen) }.distinct()
            if (t.size == 1) return t[0]
            if (t.size > 1) return null
        }
        for (f in firmenQ.take(3)) {
            val kandidaten = LinkedHashSet<String>()
            holen(eintragAdresse(listOf(f), "claims"))?.let { eintrag(it, f) }?.let { kandidaten += ids(it.ansprueche, "P3320") }
            kandidaten += suche("P108", f, 150, holen)
            if (kandidaten.isEmpty()) continue
            val treffer = passende(kandidaten, 150, holen) { personPasst(k.name, it) }
            if (treffer.size == 1) return treffer.first()
            if (treffer.size > 1) return null
        }
        return null
    }

    // Lateinischer Name einer Firma aus der Beschriftung ihres Eintrags (Deutsch oder Englisch), wenn der Eintrag ueber eine Kennung
    // feststeht; sonst null. Fuer Namen aus Registern in anderer Schrift ohne lateinische Umschrift.
    suspend fun lateinName(k: Netz.Knoten, sprache: String, holen: suspend (String) -> String?): String? {
        val q = firmaKennung(k, null, holen) ?: return null
        val t = holen(eintragAdresse(listOf(q), "labels")) ?: fehlt()
        val e = eintrag(t, q) ?: return null
        if (e.mensch) return null
        val reihenfolge = WikiRueckfall.reihe(sprache == "de", gegenrichtung = true)
        return reihenfolge.firstNotNullOfOrNull { l -> e.beschriftungen[l]?.takeIf { Schrift.istLateinisch(it) && it.isNotBlank() } }
    }

    // Bild einer Kurzfassung mit gepruefter Lizenz (Regeln wie im Kommentar von laden): ohne freie Lizenz kein Bild
    class BildErgebnis(val bild: String, val bildSeite: String, val lizenz: BildLizenz?)

    suspend fun bildPruefen(bild: String, bildSeite: String, sperre: () -> Boolean, holen: suspend (String) -> String?): BildErgebnis {
        if (bild.isBlank()) return BildErgebnis(bild, bildSeite, null)
        val datei = bildSeite.substringAfter("/wiki/File:", "")
        val antwort = if (datei.isEmpty() || sperre()) null else holen(bildLizenzAdresse(datei))
        val lizenz = antwort?.let { bildLizenz(it) }
        if (lizenz != null) return BildErgebnis(bild, bildSeite, lizenz)
        return BildErgebnis("", if (datei.isEmpty() || antwort != null) "" else bildSeite, null)
    }

    // ------------------------------------------------------------ Profil

    // Ganzer Weg fuer einen Knoten (Firma oder Person). null: kein eindeutiger Eintrag. Ein Fehler (kein Netz) wirft.
    // sperre: Wikipedia ist gesperrt (kein Abruf der Kurzfassung).
    suspend fun laden(
        k: Netz.Knoten, graph: Netz.Graph, isin: String?, sprache: String, enc: (String) -> String,
        sperre: () -> Boolean, holen: suspend (String) -> String?,
    ): Profil? {
        val person = k.typ == Netz.Typ.PERSON
        val q = if (person) {
            val firmen = graph.kanten(k.id).filter { it.art == Netz.Art.MANDAT }.mapNotNull { graph.knoten[it.andere(k.id)] }
                .filter { it.typ == Netz.Typ.FIRMA }.distinctBy { it.id }.take(3)
            val fq = firmen.mapNotNull { f -> firmaQid(f, null, graph, holen) }.distinct()
            personQid(k, fq, holen)
        } else if (k.typ == Netz.Typ.FIRMA) firmaQid(k, isin, graph, holen) else null
        if (q == null) return null
        val text = holen(eintragAdresse(listOf(q), "claims|labels|descriptions|sitelinks")) ?: fehlt()
        val e = eintrag(text, q) ?: return null
        if (e.mensch != person) return null
        if (person && e.beschriftungen.values.none { personPasst(k.name, it) }) return null
        val label = e.beschriftungen[sprache] ?: e.beschriftungen["en"].orEmpty()
        val beschreibung = e.beschreibungen[sprache] ?: e.beschreibungen["en"].orEmpty()
        // Wikipedia: Sprache der App, sonst die andere; der Titel kommt aus dem Sitelink des Eintrags
        var wiki: Zusammenfassung? = null
        if (!sperre()) {
            for (l in WikiRueckfall.reihe(sprache == "de", gegenrichtung = true)) {
                val titel = e.seiten[l + "wiki"] ?: continue
                val s = holen(zusammenfassungAdresse(l, titel, enc))?.let { zusammenfassung(it, l, q) }
                if (s != null) { wiki = s; break }
            }
        }
        // Bild nur mit bekannter freier Lizenz. Commons nicht erreichbar oder gesperrt: kein Bild, die Seite bleibt vermerkt
        // (bildOffen), damit beim naechsten Mal neu gefragt wird. Unfrei oder ohne Lizenzangabe: kein Bild, nichts vermerkt.
        val geprueft = bildPruefen(wiki?.bild.orEmpty(), wiki?.bildSeite.orEmpty(), sperre, holen)
        val bild = geprueft.bild
        val bildSeite = geprueft.bildSeite
        val lizenzInfo = geprueft.lizenz
        var firma: FirmaWikidata.Angaben? = null
        var geboren: Int? = null
        var gestorben: Int? = null
        var arbeitgeber: List<String> = emptyList()
        if (person) {
            geboren = jahr(e.ansprueche, "P569")
            gestorben = jahr(e.ansprueche, "P570")
            val stellen = ids(e.ansprueche, "P108").distinct().take(3)
            if (stellen.isNotEmpty()) arbeitgeber = holen(FirmaWikidata.eintraegeAdresse(stellen, "labels", "$sprache|en"))
                ?.let { FirmaWikidata.beschriftungen(it, sprache) }?.let { m -> stellen.mapNotNull { m[it] } }.orEmpty()
        } else {
            firma = FirmaWikidata.ersteFirma(text, listOf(q))?.let { r ->
                val verweise = listOfNotNull(r.sitz, r.eigentuemer, r.mutter).distinct()
                val namen = if (verweise.isEmpty()) emptyMap()
                else holen(FirmaWikidata.eintraegeAdresse(verweise, "labels", "$sprache|en"))?.let { FirmaWikidata.beschriftungen(it, sprache) }.orEmpty()
                FirmaWikidata.zusammen(r, namen).takeIf { !it.leer }
            }
        }
        return Profil(
            q, label, beschreibung, wiki?.sprache.orEmpty(), wiki?.titel.orEmpty(), wiki?.seite.orEmpty(), wiki?.auszug.orEmpty(),
            bild, bildSeite, lizenzInfo?.urheber.orEmpty(), lizenzInfo?.lizenz.orEmpty(), lizenzInfo?.lizenzUrl.orEmpty(),
            firma, geboren, gestorben, arbeitgeber,
        )
    }
}
