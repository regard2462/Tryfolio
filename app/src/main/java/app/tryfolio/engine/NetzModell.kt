package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

// Interconnections (0.79): network of companies, persons, states, funds and aggregate nodes, connected by edges with type, scope,
// status, quality and primary link. The curated bundle is in assets/netz/kanten.json, automatically reported edges
// (SEC, GLEIF, Wikidata) are added per company. This model only calculates, without network and without UI.
object Netz {
    const val DATEI = "netz/kanten.json"

    enum class Typ(val schluessel: String) { FIRMA("firma"), PERSON("person"), STAAT("staat"), FONDS("fonds"), SAMMEL("sammel") }

    // Direction of an edge: von to nach. liefert: von supplies to nach. kauft and rechenzentrum: von buys from nach.
    // lizenz: von grants the license to nach. haelt_anteil, finanziert, optionsschein, garantie, tochter: von gives or holds, nach receives.
    enum class Art(val schluessel: String, val gruppe: Gruppe, val kapital: Boolean) {
        LIEFERT("liefert", Gruppe.LIEFERUNG, false),
        KAUFT("kauft", Gruppe.LIEFERUNG, false),
        RECHENZENTRUM("rechenzentrum", Gruppe.LIEFERUNG, false),
        LIZENZ("lizenz", Gruppe.LIEFERUNG, false),
        HAELT_ANTEIL("haelt_anteil", Gruppe.BETEILIGUNG, true),
        TOCHTER("tochter", Gruppe.BETEILIGUNG, false),
        FINANZIERT("finanziert", Gruppe.FINANZIERUNG, true),
        OPTIONSSCHEIN("optionsschein", Gruppe.FINANZIERUNG, true),
        GARANTIE("garantie", Gruppe.FINANZIERUNG, true),
        // Undirected: same markets (von and nach are interchangeable)
        KONKURRIERT("konkurriert", Gruppe.WETTBEWERB, false),
        // Person (von) sits on the board of directors or supervisory board of the company (nach), with role
        MANDAT("mandat", Gruppe.MANDAT, false),
        // State or authority (von) gives the company (nach) a grant, loan or stake, with program
        STAAT_FINANZIERT("staat_finanziert", Gruppe.STAATSGELD, false);

        // Business relationship (revenue flows from the buyer to the supplier)
        val handel: Boolean get() = gruppe == Gruppe.LIEFERUNG

        // Has a direction (all except competition)
        val gerichtet: Boolean get() = this != KONKURRIERT
    }

    // Filter of the view
    enum class Gruppe { LIEFERUNG, BETEILIGUNG, FINANZIERUNG, WETTBEWERB, MANDAT, STAATSGELD }

    // ZUGESAGT, AUSGEZAHLT, ZURUECKGEZOGEN: state money
    enum class Status(val schluessel: String) {
        DEFINITIV("definitiv"), ABSICHT("absichtserklaerung"), BEENDET("beendet"),
        ZUGESAGT("zugesagt"), AUSGEZAHLT("ausgezahlt"), ZURUECKGEZOGEN("zurueckgezogen"),
    }

    enum class Guete { A, B, C }

    // GEPFLEGT: from the bundle with evidence per edge. GEMELDET: reported by the company itself or a register (SEC, GLEIF, Wikidata).
    enum class Herkunft { GEPFLEGT, GEMELDET }

    enum class Einheit { USD, EUR, GW, PCT, AKTIEN }

    enum class Bezug { STIMMEN, KAPITAL, UMSATZ, KLASSE }

    class Knoten(
        val id: String, val typ: Typ, val name: String, val nameEn: String? = null, val symbole: List<String> = emptyList(),
        val cik: String? = null, val lei: String? = null, val wikidata: String? = null,
        val domain: String? = null,
    ) {
        fun displayOf(deutsch: Boolean): String = if (deutsch) name else nameEn ?: name

        // Symbol for the security page (the first)
        val symbol: String? get() = symbole.firstOrNull()
    }

    // wert in USD, GW, percent or shares. hoechstens: "bis zu" (up to).
    class Umfang(val wert: Double, val einheit: Einheit, val bezug: Bezug? = null, val hoechstens: Boolean = false)

    // name: German label, nameEn: English (curated sources); without nameEn NetzTexte translates the generated names
    class Quelle(val name: String, val url: String, val primaer: Boolean, val nameEn: String? = null) {
        fun displayOf(deutsch: Boolean): String = if (deutsch) name else (nameEn ?: app.tryfolio.i18n.NetzTexte.sourceInEnglish(name))
        fun displayOf(): String = displayOf(app.tryfolio.i18n.I18n.lang == app.tryfolio.data.Lang.DE)
    }

    class Kante(
        val id: String, val von: String, val nach: String, val art: Art, val umfang: Umfang?, val seit: String?, val bis: String?,
        val status: Status, val guete: Guete, val quelle: Quelle, val weitere: List<Quelle>, val stand: String, val ablauf: String?,
        val hinweis: String?, val hinweisEn: String?, val bedingt: Boolean, val teil: String?, val schluessel: Boolean,
        val herkunft: Herkunft = Herkunft.GEPFLEGT,
        // Mandate: role (Director, Chair ...); state money: program
        val rolle: String? = null,
        val programm: String? = null,
        val programmEn: String? = null,
    ) {
        // Status; an overdue maintenance date (ablauf) does not turn an edge into a contract end, it stays visible (unchecked)
        @Suppress("UNUSED_PARAMETER")
        fun statusOn(heute: String): Status = status

        // The maintenance date of the entry has passed
        fun isUnverified(heute: String): Boolean = ablauf != null && ablauf < heute

        // Still valid: neither ended nor expired nor withdrawn
        fun activeOnes(heute: String): Boolean = statusOn(heute).let { it != Status.BEENDET && it != Status.ZURUECKGEZOGEN }

        // Key for the duplicate check; competition is undirected
        fun pairOf(): Triple<String, String, Art> = if (art == Art.KONKURRIERT && von > nach) Triple(nach, von, art) else Triple(von, nach, art)

        // Who pays whom (money, capital, license fee): for supply and license the buyer pays the supplier
        fun payer(): String = if (art == Art.LIEFERT || art == Art.LIZENZ) nach else von
        fun recipient(): String = if (art == Art.LIEFERT || art == Art.LIZENZ) von else nach

        // Supplier and buyer for business relationships, otherwise null
        val lieferant: String? get() = when (art) { Art.LIEFERT -> von; Art.KAUFT, Art.RECHENZENTRUM -> nach; else -> null }
        val abnehmer: String? get() = when (art) { Art.LIEFERT -> nach; Art.KAUFT, Art.RECHENZENTRUM -> von; else -> null }

        fun oppositeEnd(id: String): String = if (von == id) nach else von

        // The same edge between other nodes (merged duplicates)
        fun reattached(neuVon: String, neuNach: String): Kante = Kante(
            id, neuVon, neuNach, art, umfang, seit, bis, status, guete, quelle, weitere, stand, ablauf, hinweis, hinweisEn, bedingt, teil, schluessel,
            herkunft, rolle, programm, programmEn,
        )
    }

    // Normalized name for matching (roughly: legal form and single characters are dropped). Only for search terms and display,
    // not for merging nodes (use fullCompanyName for that).
    fun companyNameCore(s: String): String = app.tryfolio.market.SecBericht.companyNameCore(s)

    // Words that alone do not denote a company
    private val ALLGEMEIN = setOf(
        "global", "holdings", "holding", "group", "international", "systems", "energy", "capital", "financial", "technologies", "technology",
        "partners", "resources", "industries", "services", "solutions", "america", "american", "united", "first", "national", "general", "meta",
    )

    private val RECHTSFORM = setOf("inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited", "plc", "nv", "se", "ag", "sa", "llc", "lp", "the")

    // Full normalized name: lowercase, "&" as "and", punctuation removed, legal form at the end removed, all words stay
    // (single letters too). Empty if only a general word remains ("Global", "Holdings").
    // [0.80] Create patterns once: fullCompanyName runs thousands of times in the supplier matching, creating them per call cost
    // noticeable CPU time and memory
    private val R_NICHT_WORT = Regex("[^\\p{L}\\p{N} ]")
    private val R_SPRACHPFAD = Regex("(?i)[a-z]{2}([-_][a-z]{2})?")

    fun fullCompanyName(s: String): String {
        val w = s.lowercase().replace("&", " and ").replace(R_NICHT_WORT, " ").split(' ').filter { it.isNotEmpty() }.toMutableList()
        while (w.size > 1 && w.last() in RECHTSFORM) w.removeAt(w.size - 1)
        if (w.isNotEmpty() && w.first() == "the") w.removeAt(0)
        if (w.isEmpty() || (w.size == 1 && w[0] in ALLGEMEIN)) return ""
        return w.joinToString(" ")
    }

    // Link to a single document (filing, notification, report page, entry). Collection pages do not count: home pages without
    // a path, the company overview at EDGAR and search pages.
    fun isSingleDocument(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        val rest = url.removePrefix("https://")
        val host = rest.substringBefore('/')
        if (!host.contains('.')) return false
        val nachHost = rest.substringAfter('/', "")
        val pfad = nachHost.substringBefore('#').substringBefore('?').trim('/')
        val fragment = nachHost.substringAfter('#', "")
        val klein = nachHost.lowercase()
        if (pfad.isEmpty() && !fragment.contains('/')) return false
        // Home page in one language ("/en", "/de-de")
        if (R_SPRACHPFAD.matches(pfad) && !fragment.contains('/')) return false
        if ("edgar/browse" in klein || "browse-edgar" in klein || klein.startsWith("edgar/search") || "cgi-bin" in klein) return false
        if (pfad.lowercase() in setOf("search", "investors", "ir", "about", "company", "news")) return false
        return true
    }

    // Ticker without class suffix and spelling ("BRK.B" equals "BRK-B")
    fun symbolKey(s: String): String = s.trim().uppercase().replace('/', '-').replace(Regex("^([A-Z0-9]+)\\.([A-KM-Z])$"), "$1-$2")

    class Graph(val knoten: Map<String, Knoten>, val kanten: List<Kante>) {
        private val nachKnoten: Map<String, List<Kante>> by lazy {
            val m = HashMap<String, MutableList<Kante>>()
            for (k in kanten) { m.getOrPut(k.von) { ArrayList() }.add(k); if (k.nach != k.von) m.getOrPut(k.nach) { ArrayList() }.add(k) }
            m
        }
        private val nachSymbol: Map<String, Knoten> by lazy {
            val m = HashMap<String, Knoten>()
            for (k in knoten.values) for (s in k.symbole) m.putIfAbsent(symbolKey(s), k)
            m
        }
        private val nachName: Map<String, Knoten> by lazy {
            val m = HashMap<String, Knoten>()
            for (k in knoten.values) if (k.typ == Typ.FIRMA) fullCompanyName(k.name).takeIf { it.isNotEmpty() }?.let { m.putIfAbsent(it, k) }
            m
        }
        // Like nachName, but also funds (foundations, trusts): for holders that are already in the network as funds from another source
        private val nachNameHalter: Map<String, Knoten> by lazy {
            val m = HashMap<String, Knoten>()
            for (k in knoten.values) if (k.typ == Typ.FIRMA || k.typ == Typ.FONDS) fullCompanyName(k.name).takeIf { it.isNotEmpty() }?.let { m.putIfAbsent(it, k) }
            m
        }
        private val nachCik: Map<String, Knoten> by lazy { knoten.values.filter { it.cik != null }.associateBy { it.cik!!.trimStart('0') } }
        private val nachLei: Map<String, Knoten> by lazy { knoten.values.filter { it.lei != null }.associateBy { it.lei!! } }
        private val nachWikidata: Map<String, Knoten> by lazy { knoten.values.filter { it.wikidata != null }.associateBy { it.wikidata!! } }

        fun edgesOf(id: String): List<Kante> = nachKnoten[id].orEmpty()

        fun nodeForSymbol(symbol: String): Knoten? = nachSymbol[symbolKey(symbol)]

        // Match first by identifiers (CIK, LEI, Wikidata, ticker), the name is the last step: full normalized name,
        // never a general word alone. Persons are never matched by name.
        fun nodeForIdentifier(cik: String? = null, lei: String? = null, wikidata: String? = null, symbol: String? = null): Knoten? =
            cik?.let { nachCik[it.trimStart('0')] } ?: lei?.let { nachLei[it] } ?: wikidata?.let { nachWikidata[it] } ?: symbol?.let { nodeForSymbol(it) }

        fun nodeForName(name: String): Knoten? = fullCompanyName(name).takeIf { it.isNotEmpty() }?.let { nachName[it] }

        // Company or fund with this name (holder), never persons
        fun nodeForHolder(name: String): Knoten? = fullCompanyName(name).takeIf { it.isNotEmpty() }?.let { nachNameHalter[it] }

        // Suppliers, buyers and stakes, financing and licenses of a company
        fun supplierEdges(id: String): List<Kante> = edgesOf(id).filter { it.abnehmer == id }
        fun customerEdges(id: String): List<Kante> = edgesOf(id).filter { it.lieferant == id }
        fun capitalEdges(id: String): List<Kante> =
            edgesOf(id).filter { it.art.gruppe == Gruppe.BETEILIGUNG || it.art.gruppe == Gruppe.FINANZIERUNG || it.art == Art.LIZENZ }
        fun competitorEdges(id: String): List<Kante> = edgesOf(id).filter { it.art == Art.KONKURRIERT }
        fun mandateStatements(id: String): List<Kante> = edgesOf(id).filter { it.art == Art.MANDAT }
        fun stateMoneyStatements(id: String): List<Kante> = edgesOf(id).filter { it.art == Art.STAAT_FINANZIERT }

        // Adds nodes and edges; existing nodes and edges (by id) stay. A reported edge is missing if the curated
        // bundle already has the same type between the same nodes (the bundle names the source).
        fun mit(neueKnoten: Collection<Knoten>, neueKanten: Collection<Kante>): Graph {
            val k = LinkedHashMap(knoten)
            // The same unlisted company from two sources (Exhibit 21, GLEIF, Wikidata) appears only once in the network if
            // both hang on the same neighbor. Companies of the same name in other groups stay separate.
            val alias = HashMap<String, String>()
            val nameZuId = HashMap<String, String>()
            for (n in k.values) if (n.typ == Typ.FIRMA && n.symbole.isEmpty()) fullCompanyName(n.name).takeIf { it.isNotEmpty() }?.let { nameZuId.putIfAbsent(it, n.id) }
            fun neighborsOf(id: String): Set<String> =
                (kanten.asSequence() + neueKanten.asSequence()).filter { it.von == id || it.nach == id }.map { it.oppositeEnd(id) }.toSet()
            for (n in neueKnoten) {
                if (k[n.id] == null && n.typ == Typ.FIRMA && n.symbole.isEmpty()) {
                    val nv = fullCompanyName(n.name)
                    val gleich = nv.takeIf { it.isNotEmpty() }?.let { nameZuId[it] }
                    if (gleich != null && gleich != n.id && neighborsOf(n.id).intersect(neighborsOf(gleich)).isNotEmpty()) {
                        alias[n.id] = gleich
                        continue
                    }
                    if (nv.isNotEmpty()) nameZuId.putIfAbsent(nv, n.id)
                }
                val alt = k[n.id]
                // Name in a foreign script (register): the Latin version of the same node replaces it
                if (alt != null && Schrift.hasForeignScript(alt.name) && !Schrift.hasForeignScript(n.name)) {
                    k[n.id] = Knoten(alt.id, alt.typ, n.name, alt.nameEn ?: n.nameEn, alt.symbole, alt.cik, alt.lei, alt.wikidata, alt.domain)
                } else if (alt == null) k[n.id] = n
            }
            val ids = kanten.mapTo(HashSet()) { it.id }
            val paare = kanten.filter { it.herkunft != Herkunft.GEMELDET }.mapTo(HashSet()) { it.pairOf() }
            val neu = ArrayList(kanten)
            // Customers and suppliers per 10-K (supply chains) are missing if the same link already exists (such as a major customer with share)
            val gesehen = kanten.mapTo(HashSet()) { it.pairOf() }
            for (e0 in neueKanten) {
                val e = if (e0.von in alias || e0.nach in alias) e0.reattached(alias[e0.von] ?: e0.von, alias[e0.nach] ?: e0.nach) else e0
                if (e !== e0 && (e.pairOf() in gesehen || e.von == e.nach)) continue
                if (e.von !in k || e.nach !in k) continue
                if (!ids.add(e.id)) continue
                if (e.herkunft == Herkunft.GEMELDET && e.pairOf() in paare) continue
                if (e.id.startsWith(Lieferketten.PRAEFIX) && e.pairOf() in gesehen) continue
                gesehen.add(e.pairOf())
                neu.add(e)
            }
            return Graph(k, neu)
        }

        // Weight of an edge for the order when expanding: amount in USD, then quality
        fun weightOf(e: Kante): Double = (e.umfang?.takeIf { it.einheit == Einheit.USD }?.wert ?: 0.0) + (3 - e.guete.ordinal) * 1.0
    }

    class Ergebnis(val graph: Graph, val stand: String, val probleme: List<String>)

    private val json = Json { ignoreUnknownKeys = true }
    private val DATUM = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val ZIFFERN = Regex("^[0-9]{1,10}$")
    private val DOMAIN = Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$")

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    private fun JsonObject.numberFrom(k: String): Double? = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    private fun JsonObject.isTrueValue(k: String): Boolean = (this[k] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true

    private fun <T> Array<T>.findMatch(s: String?, schluessel: (T) -> String): T? = firstOrNull { schluessel(it) == s }

    private fun quelle(o: JsonObject?): Quelle? {
        o ?: return null
        val name = o.text("name") ?: return null
        val url = o.text("url") ?: return null
        return Quelle(name, url, o.isTrueValue("primaer"), o.text("nameEn"))
    }

    // Reads the bundle; null for broken JSON. Faulty nodes and edges are dropped and listed in probleme.
    fun readFrom(text: String, herkunft: Herkunft = Herkunft.GEPFLEGT): Ergebnis? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        val probleme = ArrayList<String>()
        val knoten = LinkedHashMap<String, Knoten>()
        for (e in (o["knoten"] as? JsonArray).orEmpty()) {
            val n = e as? JsonObject ?: continue
            val id = n.text("id")
            val typ = Typ.entries.toTypedArray().findMatch(n.text("typ")) { it.schluessel }
            val name = n.text("name")
            if (id == null || typ == null || name == null) { probleme += "Knoten ohne id, typ oder name: $id"; continue }
            if (id in knoten) { probleme += "Knoten doppelt: $id"; continue }
            val cik = n.text("cik")
            if (cik != null && !ZIFFERN.matches(cik)) probleme += "Knoten $id: cik ungueltig"
            knoten[id] = Knoten(
                id, typ, name, n.text("nameEn"),
                (n["symbole"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { s -> s.isNotBlank() } },
                cik, n.text("lei"), n.text("wikidata"), n.text("domain")?.takeIf { DOMAIN.matches(it) },
            )
        }
        val kanten = ArrayList<Kante>()
        val ids = HashSet<String>()
        for (e in (o["kanten"] as? JsonArray).orEmpty()) {
            val k = e as? JsonObject ?: continue
            val id = k.text("id") ?: "?"
            val art = Art.entries.toTypedArray().findMatch(k.text("art")) { it.schluessel }
            val status = Status.entries.toTypedArray().findMatch(k.text("status")) { it.schluessel }
            val guete = Guete.entries.firstOrNull { it.name == k.text("guete") }
            val von = k.text("von"); val nach = k.text("nach")
            val q = quelle(k["quelle"] as? JsonObject)
            val stand = k.text("stand")
            val fehler = when {
                art == null -> "Art ungueltig"
                status == null -> "Status ungueltig"
                guete == null -> "Guete ungueltig"
                von == null || von !in knoten -> "von unbekannt: $von"
                nach == null || nach !in knoten -> "nach unbekannt: $nach"
                von == nach -> "von gleich nach"
                q == null -> "Quelle fehlt"
                !isSingleDocument(q.url) -> "Link ist kein einzelnes Dokument: ${q.url}"
                stand == null || !DATUM.matches(stand) -> "Stand ungueltig"
                guete == Guete.A && !q.primaer -> "Guete A ohne Primaerquelle"
                !ids.add(id) -> "Kante doppelt: $id"
                else -> null
            }
            if (fehler != null) { probleme += "Kante $id: $fehler"; continue }
            val u = (k["umfang"] as? JsonObject)?.let { uo ->
                val w = uo.numberFrom("wert"); val ei = Einheit.entries.firstOrNull { it.name == uo.text("einheit") }
                if (w == null || ei == null) { probleme += "Kante $id: Umfang ungueltig"; null }
                else Umfang(w, ei, Bezug.entries.firstOrNull { it.name == uo.text("bezug") }, uo.isTrueValue("hoechstens"))
            }
            val ablauf = k.text("ablauf")?.takeIf { DATUM.matches(it) }
            kanten += Kante(
                id, von!!, nach!!, art!!, u, k.text("seit"), k.text("bis"), status!!, guete!!, q!!,
                (k["weitere"] as? JsonArray).orEmpty().mapNotNull { quelle(it as? JsonObject) }, stand!!, ablauf,
                k.text("hinweis"), k.text("hinweisEn"), k.isTrueValue("bedingt"), k.text("teil"), k.isTrueValue("schluessel"), herkunft,
                k.text("rolle"), k.text("programm"), k.text("programmEn"),
            )
        }
        if (knoten.isEmpty() || kanten.isEmpty()) return null
        Ergebnis(Graph(knoten, kanten), o.text("stand").orEmpty(), probleme)
    }.getOrNull()

    // Built-in or verified downloaded bundle, read once per process
    val buendel: Ergebnis? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // The curated network (empty if the bundle is missing)
    fun basisOf(): Graph = buendel?.graph ?: Graph(emptyMap(), emptyList())
}
