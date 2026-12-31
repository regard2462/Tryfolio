package app.tryfolio.market

import app.tryfolio.engine.Netz
import app.tryfolio.engine.NetzZulieferer
import app.tryfolio.engine.Struktur
import app.tryfolio.i18n.NetzTexte
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import app.tryfolio.engine.findAllSparingly

// Automatic edges per company (0.79), reported rather than curated: major customers from the SEC concentration disclosures (anonymous ones
// too, as collective nodes), parent and subsidiaries from GLEIF, owners, parent, subsidiaries and holdings from Wikidata (Special:EntityData),
// the subsidiary list from Exhibit 21 of the annual report and holders from the service for owners and rights. Pure reading and ordering,
// without network; the fetch with cache is in NetzLader.kt.
object NetzAuto {

    class Zusatz(val knoten: List<Netz.Knoten>, val kanten: List<Netz.Kante>) {
        val leer: Boolean get() = kanten.isEmpty()
        operator fun plus(o: Zusatz): Zusatz = Zusatz((knoten + o.knoten).distinctBy { it.id }, kanten + o.kanten)
    }

    val LEER = Zusatz(emptyList(), emptyList())

    private val json = Json { ignoreUnknownKeys = true }

    // Upper limits per source, so that one node does not flood the network
    const val MAX_TOECHTER = 25
    const val MAX_HALTER = 8
    const val MAX_WIKIDATA = 25

    internal fun slug(s: String): String = Netz.fullCompanyName(s).ifEmpty { s.lowercase() }.replace(Regex("[^a-z0-9]+"), "-").trim('-').take(48).ifEmpty { "x" }

    private fun edgeOf(
        id: String, von: String, nach: String, art: Netz.Art, umfang: Netz.Umfang?, guete: Netz.Guete, quelle: Netz.Quelle, stand: String,
        seit: String? = null, status: Netz.Status = Netz.Status.DEFINITIV, rolle: String? = null, programm: String? = null, programmEn: String? = null,
        hinweis: String? = null, hinweisEn: String? = null,
    ) = Netz.Kante(
        id, von, nach, art, umfang, seit, null, status, guete, quelle, emptyList(), stand, null, hinweis, hinweisEn,
        false, null, false, Netz.Herkunft.GEMELDET, rolle, programm, programmEn,
    )

    // Node for a named name: a known company of the network, otherwise a new node with an ID by prefix
    private fun nodeFor(graph: Netz.Graph, name: String, praefix: String, typ: Netz.Typ = Netz.Typ.FIRMA): Netz.Knoten {
        graph.nodeForName(name)?.let { return it }
        return Netz.Knoten(praefix + slug(name), typ, name)
    }

    // ------------------------------------------------------------ SEC: major customers

    // Customers from the analysis of the annual report: named companies as nodes, anonymous ones ("Kunde A", "3 Kunden") as collective nodes.
    fun customerLinks(firma: Netz.Knoten, b: SecBericht.Auswertung, graph: Netz.Graph, quellUrl: String, standAbruf: String): Zusatz {
        val stand = b.stichtag.takeIf { it.length == 10 } ?: standAbruf
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        val quelle = Netz.Quelle(NetzTexte.text(true, "quelle.sec.bericht", listOf(b.jahr.toString())), quellUrl, true)
        for (p in b.kunden) {
            if (p.w <= 0.0) continue
            val ziel: Netz.Knoten = when (p.k) {
                1 -> Netz.Knoten(
                    "kunde:${firma.id}:${p.nr}", Netz.Typ.SAMMEL, NetzTexte.text(true, "kunde", listOf(p.nr, firma.name)),
                    NetzTexte.text(false, "kunde", listOf(p.nr, firma.name)),
                )
                2 -> Netz.Knoten(
                    "kunden:${firma.id}:${p.nr}", Netz.Typ.SAMMEL, NetzTexte.text(true, "kunden", listOf(p.nr, firma.name)),
                    NetzTexte.text(false, "kunden", listOf(p.nr, firma.name)),
                )
                else -> nodeFor(graph, p.n, "name:")
            }
            if (ziel.id == firma.id) continue
            if (graph.knoten[ziel.id] == null) knoten += ziel
            kanten += edgeOf(
                "sec:${firma.id}:${ziel.id}", firma.id, ziel.id, Netz.Art.LIEFERT,
                Netz.Umfang(p.w * 100.0, Netz.Einheit.PCT, Netz.Bezug.UMSATZ), Netz.Guete.A, quelle, stand,
            )
        }
        return Zusatz(knoten, kanten)
    }

    // ------------------------------------------------------------ SEC: suppliers in reverse (file netz/zulieferer.json)

    const val MAX_ZULIEFERER = 15
    const val MAX_KUNDEN_DATEI = 10

    // Suppliers that report the company as a major customer (edge liefert, grade B, link to the submission) and, if the company itself is
    // a reporter in the file, its named customers. Customer names are matched strictly: the company's full normalized name (or its
    // name without additions), never a partial word. If the same name also belongs to another catalog company, it is left out.
    fun supplierEdges(firma: Netz.Knoten, d: NetzZulieferer.Daten, katalog: List<Pair<String, String>>, graph: Netz.Graph): Zusatz {
        if (firma.typ != Netz.Typ.FIRMA) return LEER
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        fun createNew(n: Netz.Knoten) { if (graph.knoten[n.id] == null && knoten.none { it.id == n.id }) knoten += n }
        fun quelle(z: NetzZulieferer.Zeile) = Netz.Quelle(NetzTexte.text(true, "quelle.sec.bericht", listOf(z.jahr.toString())), filingIndexUrl(z.cik, z.adsh), true)
        fun noteFor(deutsch: Boolean, wer: String, z: NetzZulieferer.Zeile) = NetzTexte.text(deutsch, "hinweis.kunde", listOf(wer, z.jahr.toString()))
        fun scopeOf(z: NetzZulieferer.Zeile) = Netz.Umfang(z.prozent, Netz.Einheit.PCT, Netz.Bezug.UMSATZ)

        // Reverse: other companies name this one as a customer
        val eigene = NetzZulieferer.nodeKeyOf(firma.name)
        val eigeneSymbole = firma.symbole.map { Netz.symbolKey(it) }.toSet()
        val eigeneCik = firma.cik?.trimStart('0')
        val zeilen = eigene.flatMap { d.nachKunde[it].orEmpty() }.distinct()
            .filter { it.cik != eigeneCik && (it.symbol.isEmpty() || Netz.symbolKey(it.symbol) !in eigeneSymbole) }
        val eigenerName = withoutShareClass(firma.name)
        val mehrdeutig = eigene.any { k ->
            katalog.any { (name, sym) ->
                NetzZulieferer.nodeKeyOf(name).contains(k) && Netz.symbolKey(sym) !in eigeneSymbole && withoutShareClass(name) != eigenerName
            }
        }
        if (!mehrdeutig) {
            val je = HashMap<String, NetzZulieferer.Zeile>()
            for (z in zeilen) {
                val alt = je[z.cik]
                if (alt == null || z.stichtag > alt.stichtag) je[z.cik] = z
            }
            for (z in je.values.sortedByDescending { it.prozent }.take(MAX_ZULIEFERER)) {
                val sym = z.symbol.takeIf { it.isNotEmpty() }
                val n = graph.nodeForIdentifier(cik = z.cik, symbol = sym)
                    ?: Netz.Knoten(sym ?: "cik:${z.cik}", Netz.Typ.FIRMA, supplierName(z, katalog), symbole = listOfNotNull(sym), cik = z.cik)
                if (n.id == firma.id) continue
                createNew(n)
                val wer = n.name
                kanten += edgeOf(
                    "sec:${n.id}:${firma.id}", n.id, firma.id, Netz.Art.LIEFERT, scopeOf(z), Netz.Guete.B, quelle(z), z.stichtag,
                    hinweis = noteFor(true, wer, z), hinweisEn = noteFor(false, wer, z),
                )
            }
        }

        // Forward: the company itself names customers (including companies outside the catalog and the country)
        val meine = (eigeneCik?.let { d.nachCik[it] }.orEmpty() + firma.symbole.flatMap { s -> d.zeilen.filter { it.symbol.isNotEmpty() && Netz.symbolKey(it.symbol) == Netz.symbolKey(s) } }).distinct()
        val juengste = HashMap<String, NetzZulieferer.Zeile>()
        for (z in meine) {
            val k = NetzZulieferer.keyOf(z.kunde)
            if (k.isEmpty()) continue
            val alt = juengste[k]
            if (alt == null || z.stichtag > alt.stichtag) juengste[k] = z
        }
        for (z in juengste.values.sortedByDescending { it.prozent }.take(MAX_KUNDEN_DATEI)) {
            val ziel = nodeFor(graph, z.kunde, "name:")
            if (ziel.id == firma.id) continue
            createNew(ziel)
            kanten += edgeOf(
                "sec:${firma.id}:${ziel.id}", firma.id, ziel.id, Netz.Art.LIEFERT, scopeOf(z), Netz.Guete.B, quelle(z), z.stichtag,
                hinweis = noteFor(true, firma.name, z), hinweisEn = noteFor(false, firma.name, z),
            )
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // Name without class ("Class A", "Series B") in lowercase and without punctuation: the same company with several symbols has the same name
    private fun withoutShareClass(name: String): String =
        name.replace(Regex("(?i),?\\s+(?:class|cl|series|ser)\\.?\\s+\\w\\.?\\s*$"), "").lowercase().filter { it.isLetterOrDigit() }

    // Display name of a supplier: catalog name for the symbol, otherwise the SEC's name made readable and without legal form
    private fun supplierName(z: NetzZulieferer.Zeile, katalog: List<Pair<String, String>>): String {
        if (z.symbol.isNotEmpty()) katalog.firstOrNull { Netz.symbolKey(it.second) == Netz.symbolKey(z.symbol) }?.let { return it.first }
        val roh = Edgar13f.isReadable(z.name.replace(Regex("\\s*/[A-Za-z]{2,3}/?$"), "").trim())
        // Spelling from the catalog if the name is listed there under another symbol („STMicroelectronics“ instead of „Stmicroelectronics“)
        val schl = NetzZulieferer.nodeKeyOf(z.name)
        katalog.firstOrNull { (name, _) -> NetzZulieferer.nodeKeyOf(name).any { it in schl } }?.let { return it.first }
        return Firmenname.cleaned(roh).ifEmpty { roh }
    }

    // ------------------------------------------------------------ GLEIF: parent and subsidiaries

    class GleifSatz(val lei: String, val name: String, val land: String)

    private fun gleifSource(lei: String) = Netz.Quelle(NetzTexte.text(true, "quelle.gleif.satz"), "https://search.gleif.org/#/record/$lei", true)

    // Records of a list (direct-children): ID, name, country
    fun parseGleifList(text: String): List<GleifSatz> = runCatching {
        json.parseToJsonElement(text).jsonObject["data"]!!.jsonArray.mapNotNull { e ->
            val a = (e as? JsonObject)?.get("attributes")?.jsonObject ?: return@mapNotNull null
            val lei = a["lei"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val en = a["entity"]?.jsonObject ?: return@mapNotNull null
            val name = Gleif.displayNameOf(en) ?: return@mapNotNull null
            GleifSatz(lei, name, en["legalAddress"]?.jsonObject?.get("country")?.jsonPrimitive?.contentOrNull.orEmpty())
        }
    }.getOrDefault(emptyList())

    fun gleifChildrenUrl(lei: String) = "${Gleif.BASIS}/lei-records/$lei/direct-children?page%5Bsize%5D=$MAX_TOECHTER"

    // Spelled-out legal forms from the GLEIF register in their usual short form
    private val RECHTSFORMEN = listOf(
        "sp\u00f3\u0142ka z ograniczon\u0105 odpowiedzialno\u015bci\u0105" to "Sp. z o.o.", "sp\u00f3\u0142ka akcyjna" to "S.A.",
        "gesellschaft mit beschr\u00e4nkter haftung" to "GmbH", "aktiengesellschaft" to "AG", "kommanditgesellschaft" to "KG",
        "societ\u00e0 a responsabilit\u00e0 limitata" to "S.r.l.", "societ\u00e0 per azioni" to "S.p.A.",
        "sociedad limitada" to "S.L.", "sociedad an\u00f3nima" to "S.A.", "besloten vennootschap" to "B.V.", "naamloze vennootschap" to "N.V.",
        "soci\u00e9t\u00e9 par actions simplifi\u00e9e" to "SAS", "soci\u00e9t\u00e9 \u00e0 responsabilit\u00e9 limit\u00e9e" to "SARL", "soci\u00e9t\u00e9 anonyme" to "SA",
    ).map { (lang, kurz) -> Regex("(?iu)(?<![\\p{L}])" + lang + "(?![\\p{L}])") to kurz }

    // Name from the GLEIF register: readable instead of all caps, short legal form, words from the company's name in its
    // spelling ("RWE Investco" instead of "Rwe Investco")
    internal fun cleanGleifName(roh: String, firma: String): String {
        var n = Edgar13f.isReadable(roh.trim())
        for ((r, kurz) in RECHTSFORMEN) n = r.replace(n, kurz)
        for (w in firma.split(' ', '-').filter { it.length >= 2 && it.any { c -> c.isLetter() } }) {
            n = Regex("(?iu)(?<![\\p{L}])" + Regex.escape(w) + "(?![\\p{L}])").replace(n) { w }
        }
        return n
    }

    // Parent (consolidation, over 50 %) and subsidiaries of a company; names identical to the company itself are dropped
    fun fetchGleif(firma: Netz.Knoten, eigeneLei: String?, mutter: Gleif.Mutter?, kinder: List<GleifSatz>, graph: Netz.Graph, stand: String): Zusatz {
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        if (mutter != null && !isSameName(mutter.name, firma.name)) {
            val m = graph.nodeForIdentifier(lei = mutter.lei) ?: graph.nodeForName(mutter.name) ?: Netz.Knoten("lei:${mutter.lei}", Netz.Typ.FIRMA, cleanGleifName(mutter.name, firma.name), lei = mutter.lei)
            if (m.id != firma.id) {
                if (graph.knoten[m.id] == null) knoten += m
                kanten += edgeOf("gleif:${m.id}:${firma.id}", m.id, firma.id, Netz.Art.TOCHTER, null, Netz.Guete.A, gleifSource(mutter.lei), stand)
            }
        }
        for (k in kinder.take(MAX_TOECHTER)) {
            if (k.lei == eigeneLei || isSameName(k.name, firma.name)) continue
            val n = graph.nodeForIdentifier(lei = k.lei) ?: graph.nodeForName(k.name) ?: Netz.Knoten("lei:${k.lei}", Netz.Typ.FIRMA, cleanGleifName(k.name, firma.name), lei = k.lei)
            if (n.id == firma.id) continue
            if (graph.knoten[n.id] == null && knoten.none { it.id == n.id }) knoten += n
            kanten += edgeOf("gleif:${firma.id}:${n.id}", firma.id, n.id, Netz.Art.TOCHTER, null, Netz.Guete.A, gleifSource(k.lei), stand)
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // [0.80] Nodes with names in a foreign script without Latin transliteration in the register: the Latin name comes from the
    // label of the Wikidata entry (only via an ID, never via the name). At most as many queries per addition as maximal says.
    suspend fun withLatinNames(z: Zusatz, maximal: Int = 6, name: suspend (Netz.Knoten) -> String?): Zusatz {
        var offen = maximal
        val neu = z.knoten.map { n ->
            if (offen <= 0 || n.typ != Netz.Typ.FIRMA || !app.tryfolio.engine.Schrift.hasForeignScript(n.name)) return@map n
            offen--
            val lat = name(n)?.takeIf { it.isNotBlank() && !app.tryfolio.engine.Schrift.hasForeignScript(it) } ?: return@map n
            Netz.Knoten(n.id, n.typ, lat, n.nameEn, n.symbole, n.cik, n.lei, n.wikidata, n.domain)
        }
        return Zusatz(neu, z.kanten)
    }

    // ------------------------------------------------------------ Wikidata

    fun wikidataUrl(q: String) = "https://www.wikidata.org/wiki/Special:EntityData/$q.json"

    class WdVerweis(val ziel: String, val anteil: Double?)

    class WdAngaben(
        val eigentuemer: List<WdVerweis>, val mutter: List<WdVerweis>, val toechter: List<WdVerweis>, val besitzt: List<WdVerweis>,
        val mandate: List<WdVerweis> = emptyList(),
    ) {
        val ids: List<String> get() = (eigentuemer + mutter + toechter + besitzt + mandate).map { it.ziel }.distinct()
    }

    private fun anchorLinks(claims: JsonObject, prop: String): List<WdVerweis> =
        (claims[prop] as? JsonArray).orEmpty().mapNotNull { c ->
            val o = c as? JsonObject ?: return@mapNotNull null
            // Statements with an end time (P582) no longer apply
            if ((o["qualifiers"] as? JsonObject)?.containsKey("P582") == true) return@mapNotNull null
            val ziel = (((o["mainsnak"] as? JsonObject)?.get("datavalue") as? JsonObject)?.get("value") as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            // P1107: share as a fraction (0 to 1)
            val anteil = (((o["qualifiers"] as? JsonObject)?.get("P1107") as? JsonArray)?.firstOrNull() as? JsonObject)
                ?.let { (it["datavalue"] as? JsonObject)?.get("value") as? JsonObject }?.get("amount")?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
            WdVerweis(ziel, anteil?.takeIf { it > 0.0 && it <= 1.0 })
        }

    // Owners (P127), parent (P749), subsidiaries (P355) and holdings (P1830) from the file of an entry
    fun parseWikidata(text: String, q: String): WdAngaben? = runCatching {
        val claims = json.parseToJsonElement(text).jsonObject["entities"]!!.jsonObject[q]!!.jsonObject["claims"]!!.jsonObject
        WdAngaben(
            anchorLinks(claims, "P127"), anchorLinks(claims, "P749"), anchorLinks(claims, "P355").take(MAX_WIKIDATA), anchorLinks(claims, "P1830").take(MAX_WIKIDATA),
            anchorLinks(claims, "P3320").take(MAX_WIKIDATA),
        )
    }.getOrNull()

    // Edges from the statements; namen: labels of the references (ID to name). Owners (P127) come from the service for
    // owners and rights, not from here. Nodes are matched first via the Wikidata ID, persons only that way.
    fun wikidata(firma: Netz.Knoten, q: String, a: WdAngaben, namen: Map<String, String>, graph: Netz.Graph, stand: String): Zusatz {
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        fun nodeBelongingTo(id: String): Netz.Knoten? {
            val name = namen[id] ?: return null
            val n = graph.nodeForIdentifier(wikidata = id) ?: graph.nodeForName(name) ?: Netz.Knoten("wd:$id", Netz.Typ.FIRMA, name, wikidata = id)
            if (n.id == firma.id) return null
            if (graph.knoten[n.id] == null && knoten.none { it.id == n.id }) knoten += n
            return n
        }
        fun quelle(id: String) = Netz.Quelle(NetzTexte.text(true, "quelle.wikidata.satz"), "https://www.wikidata.org/wiki/$id", false)
        fun shareOf(v: WdVerweis) = v.anteil?.let { Netz.Umfang(it * 100.0, Netz.Einheit.PCT, Netz.Bezug.KAPITAL) }
        for (v in a.mutter) { val n = nodeBelongingTo(v.ziel) ?: continue; kanten += edgeOf("wd:${n.id}:${firma.id}:t", n.id, firma.id, Netz.Art.TOCHTER, null, Netz.Guete.C, quelle(q), stand) }
        for (v in a.toechter) { val n = nodeBelongingTo(v.ziel) ?: continue; kanten += edgeOf("wd:${firma.id}:${n.id}:t", firma.id, n.id, Netz.Art.TOCHTER, null, Netz.Guete.C, quelle(q), stand) }
        for (v in a.besitzt) { val n = nodeBelongingTo(v.ziel) ?: continue; kanten += edgeOf("wd:${firma.id}:${n.id}:h", firma.id, n.id, Netz.Art.HAELT_ANTEIL, shareOf(v), Netz.Guete.C, quelle(q), stand) }
        // Board members (P3320): never merged with other persons via the name, only via the Wikidata ID
        for (v in a.mandate) {
            val name = namen[v.ziel] ?: continue
            val p = graph.nodeForIdentifier(wikidata = v.ziel) ?: Netz.Knoten("wd:${v.ziel}", Netz.Typ.PERSON, name, wikidata = v.ziel)
            if (graph.knoten[p.id] == null && knoten.none { it.id == p.id }) knoten += p
            kanten += edgeOf("wd:${p.id}:${firma.id}:m", p.id, firma.id, Netz.Art.MANDAT, null, Netz.Guete.C, quelle(q), stand)
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // Board members from Wikidata who already hang on the same company as directors from Form 4: same surname and same
    // first letter of the first name ("Tim Cook" and "Timothy D Cook"). Only within one company, otherwise equal names stay separate.
    fun withoutDuplicateMandates(firma: Netz.Knoten, form4: Zusatz, wd: Zusatz, graph: Netz.Graph): Zusatz {
        fun keyOf(name: String): String? {
            val w = name.replace(Regex("[.,]"), " ").split(' ').filter { it.isNotBlank() }
                .filterNot { it.lowercase() in setOf("jr", "sr", "ii", "iii", "iv", "dr", "mr", "ms", "mrs") }
            if (w.size < 2) return null
            return w.last().lowercase() + "|" + w.first().first().lowercaseChar()
        }
        val personen = form4.knoten.filter { it.typ == Netz.Typ.PERSON }.associateBy { it.id }
        val vorhanden = form4.kanten.filter { it.art == Netz.Art.MANDAT && it.nach == firma.id }
            .mapNotNull { (personen[it.von] ?: graph.knoten[it.von])?.name?.let(::keyOf) }.toSet()
        if (vorhanden.isEmpty()) return wd
        // Wikidata persons via their mandate edges at this company, even if the node is already in the network
        val wdPersonen = wd.knoten.associateBy { it.id }
        val weg = wd.kanten.filter { it.art == Netz.Art.MANDAT && it.nach == firma.id }
            .map { it.von }.filter { id -> (wdPersonen[id] ?: graph.knoten[id])?.let { it.typ == Netz.Typ.PERSON && keyOf(it.name) in vorhanden } == true }
            .toSet()
        if (weg.isEmpty()) return wd
        return Zusatz(wd.knoten.filter { it.id !in weg }, wd.kanten.filter { !(it.von in weg && it.nach == firma.id && it.art == Netz.Art.MANDAT) })
    }

    // ------------------------------------------------------------ SEC: Exhibit 21 (subsidiary list)

    private val FIRMENFORM = Regex(
        "(?i)(\\b(inc|incorporated|llc|l\\.l\\.c|ltd|limited|gmbh|b\\.v|bv|s\\.a|sa|ag|plc|corp|corporation|co|kk|k\\.k|s\\.r\\.l|srl|pte|pty|oy|ab|nv|n\\.v|sarl|s\\.a\\.s|lp|l\\.p|ulc|kft|spa|s\\.p\\.a)\\b\\.?|a/s)\\s*$",
    )

    // Names from the HTML of Exhibit 21: cells with a legal form at the end, without repetition
    fun exhibit21Names(html: String): List<String> {
        val text = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("<[^>]+>"), "\u0001")
            .replace("&amp;", "&").replace("&nbsp;", " ").replace("&#160;", " ").replace("&#8217;", "'").replace("&apos;", "'")
        val aus = LinkedHashMap<String, String>()
        for (teil in text.split('\u0001')) {
            val s = teil.replace(Regex("\\s+"), " ").trim().trimEnd(',', ';')
            if (s.length < 4 || s.length > 70 || !FIRMENFORM.containsMatchIn(s)) continue
            if (s.contains("subsidiar", true) || s.contains("jurisdiction", true) || s.contains("exhibit", true)) continue
            aus.putIfAbsent(Netz.companyNameCore(s), s)
        }
        return aus.values.take(MAX_TOECHTER)
    }

    // File of Exhibit 21 in the directory of a submission (index.json)
    fun exhibit21File(indexJson: String): String? = runCatching {
        json.parseToJsonElement(indexJson).jsonObject["directory"]!!.jsonObject["item"]!!.jsonArray
            .mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
            .firstOrNull { Regex("(?i)(^|[^0-9])(ex|exhibit)[-_]?0?21(?:[-_.]?0?1)?([^0-9]|$)").containsMatchIn(it) && (it.endsWith(".htm", true) || it.endsWith(".html", true)) }
    }.getOrNull()

    // Subsidiaries from Exhibit 21: names only, never attached to listed nodes via the name (the ID contains the parent)
    fun exhibit21(firma: Netz.Knoten, namen: List<String>, quellUrl: String, graph: Netz.Graph, stand: String): Zusatz {
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        val q = Netz.Quelle(NetzTexte.text(true, "quelle.sec.ex21"), quellUrl, true)
        for (name in namen) {
            if (isSameName(name, firma.name)) continue
            // If the same unlisted subsidiary is already in the network as a neighbor of this company (e.g. from GLEIF), it is
            // not created again. Subsidiaries of the same name of other groups remain separate.
            val vorhanden = graph.edgesOf(firma.id).mapNotNull { graph.knoten[it.oppositeEnd(firma.id)] }
                .firstOrNull { it.typ == Netz.Typ.FIRMA && it.symbole.isEmpty() && it.id != firma.id && isSameName(it.name, name) }
                ?: knoten.firstOrNull { isSameName(it.name, name) }
            val n = vorhanden ?: Netz.Knoten("ex21:${firma.id}:${slug(name)}", Netz.Typ.FIRMA, name)
            if (graph.knoten[n.id] == null && knoten.none { it.id == n.id }) knoten += n
            kanten += edgeOf("ex21:${firma.id}:${n.id}", firma.id, n.id, Netz.Art.TOCHTER, null, Netz.Guete.B, q, stand)
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // ------------------------------------------------------------ Holders from the service for owners and rights

    // Holders with share and evidence from Struktur.Ergebnis (SEC, curated cases, institutions). Only holders whose evidence points to
    // a single document. Share of capital, of votes or (13G) of the class, labeled accordingly. Persons are
    // never merged with other nodes via the name.
    fun holdersOf(firma: Netz.Knoten, e: Struktur.Ergebnis, graph: Netz.Graph, stand: String): Zusatz {
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        for (h in e.halter) {
            if (h.name.isBlank() || h.art in setOf(Struktur.Art.STREUBESITZ, Struktur.Art.INSTITUTIONEN, Struktur.Art.GRUPPE, Struktur.Art.MUTTER)) continue
            val b = e.belege.getOrNull(h.beleg) ?: continue
            val url = b.url ?: continue
            if (!Netz.isSingleDocument(url)) continue
            val typ = when (h.art) {
                Struktur.Art.PERSON, Struktur.Art.FAMILIE -> Netz.Typ.PERSON
                Struktur.Art.STAAT -> Netz.Typ.STAAT
                Struktur.Art.STIFTUNG, Struktur.Art.FONDS, Struktur.Art.TRUST -> Netz.Typ.FONDS
                else -> Netz.Typ.FIRMA
            }
            val knotenH = (if (typ == Netz.Typ.PERSON) null else graph.nodeForName(h.name))
                ?: Netz.Knoten("halter:${firma.id}:${slug(h.name)}", typ, h.name)
            if (knotenH.id == firma.id) continue
            if (graph.knoten[knotenH.id] == null && knoten.none { it.id == knotenH.id }) knoten += knotenH
            val quelle = Netz.Quelle(b.name, url, true)
            val tag = b.stand.takeIf { it.length == 10 } ?: stand
            fun createNew(kennzeichen: String, wert: Double, bezug: Netz.Bezug) {
                if (wert <= 0.0 || wert > 100.0) return
                kanten += edgeOf("st:${knotenH.id}:${firma.id}:$kennzeichen", knotenH.id, firma.id, Netz.Art.HAELT_ANTEIL, Netz.Umfang(wert, Netz.Einheit.PCT, bezug), Netz.Guete.B, quelle, tag)
            }
            h.kapital?.let { createNew("k", it, Netz.Bezug.KAPITAL) }
            h.stimmen?.let { createNew("s", it, Netz.Bezug.STIMMEN) }
            if (h.kapital == null && h.stimmen == null) h.klasse?.let { createNew("g", it, Netz.Bezug.KLASSE) }
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // ------------------------------------------------------------ [0.88] The company's holdings in other companies

    const val MAX_BETEILIGUNGEN = 8

    // Holdings that the company itself reports in a Schedule 13D or 13G (Nvidia in CoreWeave): per issuer one edge from the holder
    // (the company) to the issuer with the share of the class. The evidence is the submission. Forms 3 and 4 with the company as filer
    // cannot be identified from the list of submissions and are left out.
    fun shareholdingLinks(firma: Netz.Knoten, stand: SecFormen.Stand?, graph: Netz.Graph, tag: String): Zusatz {
        val liste = SecErst.shareholdingLinks(stand, firma.name, firma.cik.orEmpty()).take(MAX_BETEILIGUNGEN)
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        for (b in liste) {
            val ziel = graph.nodeForIdentifier(cik = b.emittentCik)?.takeIf { it.typ == Netz.Typ.FIRMA }
                ?: graph.nodeForName(b.emittent)?.takeIf { it.typ == Netz.Typ.FIRMA }
                ?: Netz.Knoten("beteil:${b.emittentCik}", Netz.Typ.FIRMA, b.emittent.ifBlank { b.emittentCik }, cik = b.emittentCik)
            if (ziel.id == firma.id) continue
            if (graph.knoten[ziel.id] == null && knoten.none { it.id == ziel.id }) knoten += ziel
            val quelle = Netz.Quelle(app.tryfolio.i18n.Sec0712Texte.text(true, "beteil.quelle", firma.name).orEmpty(), filingIndexUrl(b.emittentCik, b.accession), true,
                app.tryfolio.i18n.Sec0712Texte.text(false, "beteil.quelle", firma.name))
            kanten += edgeOf(
                "sb:${firma.id}:${ziel.id}", firma.id, ziel.id, Netz.Art.HAELT_ANTEIL, Netz.Umfang(b.anteil, Netz.Einheit.PCT, Netz.Bezug.KLASSE),
                Netz.Guete.B, quelle, b.gemeldet.ifBlank { tag },
            )
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // Same full name (never empty)
    private fun isSameName(a: String, b: String): Boolean = Netz.fullCompanyName(a).let { it.isNotEmpty() && it == Netz.fullCompanyName(b) }

    // Page of the submission itself (filing index), not the company overview
    fun filingIndexUrl(cik: String, acc: String): String = "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${acc.replace("-", "")}/$acc-index.htm"

    // ------------------------------------------------------------ SEC: competitors (10-K, Item 1, section Competition)

    private val WETTBEWERB_KOPF = Regex("(?<![A-Za-z])(Competition|Competitors)(?![A-Za-z])")

    // Words that occur as company names but usually mean something else in the text
    private val GEMEINE_NAMEN = setOf("target", "block", "match", "square", "general", "american", "national", "first", "global", "united", "southern", "western", "pioneer", "sun", "gap", "visa", "unity", "shell", "ball", "ross", "fox", "coach", "chase", "discover", "apple", "oracle")

    const val MAX_WETTBEWERBER = 12

    // What the groups call themselves: word in the text to the company's symbol
    private val ALIASE = mapOf("Google" to "GOOGL", "Azure" to "MSFT", "Facebook" to "META", "Amazon" to "AMZN", "Microsoft" to "MSFT", "Nvidia" to "NVDA", "NVIDIA" to "NVDA")

    // Text after the headings "Competition" and "Competitors" (at most three windows of 2500 characters each)
    fun competitionSection(klar: String): String {
        val fenster = WETTBEWERB_KOPF.findAllSparingly(klar).map { m -> klar.substring(m.range.last + 1, minOf(klar.length, m.range.last + 2501)) }
            .filter { it.contains("compet", ignoreCase = true) }.take(3).toList()
        return fenster.joinToString("\n")
    }

    // Companies named in the section: the name (cleaned, at least four characters) occurs as a whole word and belongs to exactly one
    // company of the network or the catalog (name to symbol); ambiguous names are dropped.
    fun competitorEdges(firma: Netz.Knoten, abschnitt: String, graph: Netz.Graph, katalog: List<Pair<String, String>>, quellUrl: String, stand: String): Zusatz {
        if (abschnitt.isBlank()) return LEER
        val je = HashMap<String, MutableMap<String, Netz.Knoten>>()
        fun recordScore(name: String, k: Netz.Knoten) {
            val n = Firmenname.cleaned(name)
            if (n.length >= 4 && n.lowercase() !in GEMEINE_NAMEN && abschnitt.contains(n)) je.getOrPut(n) { HashMap() }[k.id] = k
        }
        for (k in graph.knoten.values) if (k.typ == Netz.Typ.FIRMA) recordScore(k.name, k)
        for ((wort, sym) in ALIASE) {
            val k = graph.nodeForSymbol(sym) ?: continue
            if (abschnitt.contains(wort)) je.getOrPut(wort) { HashMap() }[k.id] = k
        }
        for ((name, sym) in katalog) {
            val k = graph.nodeForSymbol(sym) ?: Netz.Knoten(sym, Netz.Typ.FIRMA, name, symbole = listOf(sym))
            recordScore(name, k)
        }
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        val quelle = Netz.Quelle(NetzTexte.text(true, "quelle.sec.wettbewerb"), quellUrl, true)
        for ((n, kandidaten) in je) {
            val k = kandidaten.values.singleOrNull() ?: continue
            if (k.id == firma.id || !Regex("(?<![A-Za-z])" + Regex.escape(n) + "(?![A-Za-z])").containsMatchIn(abschnitt)) continue
            if (graph.knoten[k.id] == null && knoten.none { it.id == k.id }) knoten += k
            val a = if (firma.id < k.id) firma.id else k.id
            val b = if (firma.id < k.id) k.id else firma.id
            kanten += edgeOf("wb:$a:$b", a, b, Netz.Art.KONKURRIERT, null, Netz.Guete.C, quelle, stand)
            if (kanten.size >= MAX_WETTBEWERBER) break
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // ------------------------------------------------------------ SEC: board members (Form 4, role Director)

    class Form4Treffer(val besitzerCik: String, val adsh: String, val datei: String, val eingang: String)

    fun form4SearchUrl(emittentCik: String, ab: String, bis: String): String =
        "https://efts.sec.gov/LATEST/search-index?q=&forms=4&ciks=" + emittentCik.trimStart('0').padStart(10, '0') + "&dateRange=custom&startdt=$ab&enddt=$bis"

    // Per reporting person (not the issuer) the latest filing from the result list
    fun form4Hits(suche: String, emittentCik: String, hoechstens: Int = MAX_HALTER): List<Form4Treffer> = runCatching {
        val emittent = emittentCik.trimStart('0')
        val hits = json.parseToJsonElement(suche).jsonObject["hits"]!!.jsonObject["hits"]!!.jsonArray
        val je = LinkedHashMap<String, Form4Treffer>()
        for (h in hits) {
            val o = h as? JsonObject ?: continue
            val q = o["_source"]?.jsonObject ?: continue
            val id = o["_id"]?.jsonPrimitive?.contentOrNull ?: continue
            val adsh = id.substringBefore(':')
            val datei = id.substringAfter(':', "").substringAfterLast('/')
            if (datei.isEmpty() || !datei.endsWith(".xml", true)) continue
            val ciks = q["ciks"]?.jsonArray?.map { it.jsonPrimitive.content.trimStart('0') }.orEmpty()
            if (emittent !in ciks) continue
            val eingang = q["file_date"]?.jsonPrimitive?.contentOrNull.orEmpty()
            for (c in ciks) {
                if (c == emittent) continue
                val alt = je[c]
                if (alt == null || eingang > alt.eingang) je[c] = Form4Treffer(c, adsh, datei, eingang)
            }
        }
        je.values.sortedByDescending { it.eingang }.take(hoechstens)
    }.getOrDefault(emptyList())

    fun form4DocumentUrl(emittentCik: String, t: Form4Treffer): String =
        "https://www.sec.gov/Archives/edgar/data/${emittentCik.trimStart('0')}/${t.adsh.replace("-", "")}/${t.datei}"

    class Direktor(val name: String, val rolle: String)

    private val IST_DIREKTOR = Regex("<isDirector>\\s*(1|true)\\s*</isDirector>", RegexOption.IGNORE_CASE)
    private val EIGNER_NAME = Regex("<rptOwnerName>\\s*([^<]+?)\\s*</rptOwnerName>")
    private val AMTSTITEL = Regex("<officerTitle>\\s*([^<]+?)\\s*</officerTitle>")

    // Name and role if the filing names a director ("Last First Middle" becomes "First Middle Last"); otherwise null
    fun parseDirector(xml: String): Direktor? {
        if (!IST_DIREKTOR.containsMatchIn(xml)) return null
        val roh = EIGNER_NAME.find(xml)?.groupValues?.get(1)?.replace("&amp;", "&") ?: return null
        val teile = Edgar13f.isReadable(roh).split(' ').filter { it.isNotEmpty() }
        if (teile.isEmpty()) return null
        val name = (teile.drop(1) + teile.first()).joinToString(" ")
        val titel = AMTSTITEL.find(xml)?.groupValues?.get(1)?.replace("&amp;", "&")
        return Direktor(name, if (titel.isNullOrBlank()) "Director" else "Director, $titel")
    }

    // Persons only via the reporting person's CIK (Form 4): two people with the same name remain two nodes
    fun directorLinks(firma: Netz.Knoten, liste: List<Triple<Form4Treffer, Direktor, String>>, graph: Netz.Graph, stand: String): Zusatz {
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        for ((t, d, url) in liste) {
            val p = graph.nodeForIdentifier(cik = t.besitzerCik)?.takeIf { it.typ == Netz.Typ.PERSON }
                ?: Netz.Knoten("person:${t.besitzerCik}", Netz.Typ.PERSON, d.name, cik = t.besitzerCik)
            if (graph.knoten[p.id] == null && knoten.none { it.id == p.id }) knoten += p
            kanten += edgeOf(
                "f4:${p.id}:${firma.id}", p.id, firma.id, Netz.Art.MANDAT, null, Netz.Guete.B,
                Netz.Quelle(NetzTexte.text(true, "quelle.sec.form4"), url, true), stand, seit = null, rolle = d.rolle,
            )
        }
        return Zusatz(knoten, kanten.distinctBy { it.id })
    }

    // ------------------------------------------------------------ USAspending: grants and loans (request and reader in Behoerden)

    // Per grant or loan over one million dollars an edge with a link to the award; only recipients that match the company
    // (Behoerden.matchesRecipient). The agency is a government node.
    fun grantLinks(firma: Netz.Knoten, antworten: List<String>, graph: Netz.Graph, stand: String): Zusatz {
        val stamm = Behoerden.stemOf(firma.name)
        val vergaben = antworten.flatMap { Behoerden.parseContractList(it) }
            .filter { it.betrag >= 1_000_000.0 && it.intern.isNotBlank() && Behoerden.matchesRecipient(it.empfaenger, stamm) }
            .distinctBy { it.intern }.sortedByDescending { it.betrag }.take(4)
        val knoten = ArrayList<Netz.Knoten>()
        val kanten = ArrayList<Netz.Kante>()
        for (a in vergaben) {
            val n = Netz.Knoten("usa:${slug(a.behoerde)}", Netz.Typ.STAAT, "${a.behoerde} (USA)", "${a.behoerde} (USA)")
            if (graph.knoten[n.id] == null && knoten.none { it.id == n.id }) knoten += n
            val quelle = Netz.Quelle(NetzTexte.text(true, "quelle.usaspending") + ", " + a.id, Behoerden.contractUrl(a.intern), true)
            val beschreibung = a.beschreibung.trim().takeIf { it.isNotEmpty() }
            kanten += edgeOf(
                "usa:${a.intern}", n.id, firma.id, Netz.Art.STAAT_FINANZIERT, Netz.Umfang(a.betrag, Netz.Einheit.USD), Netz.Guete.A, quelle,
                a.beginn.takeIf { it.length >= 10 }?.take(10) ?: stand, seit = a.beginn.takeIf { it.length >= 10 }?.take(10), status = Netz.Status.ZUGESAGT,
                programm = beschreibung ?: NetzTexte.text(true, "programm.usaspending"), programmEn = beschreibung ?: NetzTexte.text(false, "programm.usaspending"),
            )
        }
        return Zusatz(knoten, kanten)
    }

    // ------------------------------------------------------------ Cache: Zusatz as text (format of the bundle)

    private fun scopeJson(u: Netz.Umfang) = buildJsonObject {
        put("wert", u.wert); put("einheit", u.einheit.name)
        u.bezug?.let { put("bezug", it.name) }
        if (u.hoechstens) put("hoechstens", true)
    }

    // Writes Zusatz including the nodes its edges need (benoetigte: nodes from the network), in the format of the bundle
    fun writeOut(z: Zusatz, benoetigte: Collection<Netz.Knoten>): String {
        val alle = (benoetigte + z.knoten).distinctBy { it.id }
        val o = buildJsonObject {
            put("schema", 1)
            put("stand", "")
            put("knoten", buildJsonArray {
                for (k in alle) add(buildJsonObject {
                    put("id", k.id); put("typ", k.typ.schluessel); put("name", k.name)
                    k.nameEn?.let { put("nameEn", it) }
                    if (k.symbole.isNotEmpty()) put("symbole", buildJsonArray { k.symbole.forEach { add(JsonPrimitive(it)) } })
                    k.cik?.let { put("cik", it) }; k.lei?.let { put("lei", it) }; k.wikidata?.let { put("wikidata", it) }
                })
            })
            put("kanten", buildJsonArray {
                for (e in z.kanten) add(buildJsonObject {
                    put("id", e.id); put("von", e.von); put("nach", e.nach); put("art", e.art.schluessel)
                    e.umfang?.let { put("umfang", scopeJson(it)) }
                    e.seit?.let { put("seit", it) }
                    e.rolle?.let { put("rolle", it) }; e.programm?.let { put("programm", it) }; e.programmEn?.let { put("programmEn", it) }
                    e.hinweis?.let { put("hinweis", it) }; e.hinweisEn?.let { put("hinweisEn", it) }
                    put("status", e.status.schluessel); put("guete", e.guete.name); put("stand", e.stand)
                    put("quelle", buildJsonObject { put("name", e.quelle.name); e.quelle.nameEn?.let { put("nameEn", it) }; put("url", e.quelle.url); put("primaer", e.quelle.primaer) })
                })
            })
        }
        return o.toString()
    }

    // Reads a stored Zusatz; only the nodes the network does not yet know go into the Zusatz
    fun readFrom(text: String, graph: Netz.Graph): Zusatz? {
        val r = Netz.readFrom(text, Netz.Herkunft.GEMELDET) ?: return null
        return Zusatz(
            r.graph.knoten.values.filter { n ->
                val alt = graph.knoten[n.id]
                alt == null || (app.tryfolio.engine.Schrift.hasForeignScript(alt.name) && !app.tryfolio.engine.Schrift.hasForeignScript(n.name))
            },
            r.graph.kanten,
        )
    }
}
