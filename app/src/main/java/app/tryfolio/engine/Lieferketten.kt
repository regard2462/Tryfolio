package app.tryfolio.engine

import app.tryfolio.i18n.Verflechtung083Texte
import app.tryfolio.market.Edgar13f
import app.tryfolio.market.Firmenname
import app.tryfolio.market.NetzAuto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Customers and suppliers according to the 10-K [0.83]: file verflechtung/kunden_lieferanten.json (generator tools/verflechtungen/sampoq_bauen.py,
// data set SAMPOQ/supply-chain-10k, CC BY 4.0). Per company the most recent 10-K with the customers and suppliers it names, from the view
// of the reporting company: customer = the company sells to the counterparty, supplier = the company buys from it. The edges (type delivery,
// quality C, link to the filing at EDGAR) go the same way as the major customers from the XBRL data (NetzAuto.Zusatz).
// A company shows what it names itself and what other companies name about it (backwards). Only the ticker of the source makes the
// counterparty a company with a security page, never the name. Pure calculation, without network.
object Lieferketten {
    const val DATEI = "verflechtung/kunden_lieferanten.json"
    const val PRAEFIX = "10k:"
    const val NAME = "SAMPOQ, 10-K Supply-Chain Graph (CC BY 4.0)"
    const val ADRESSE = "https://huggingface.co/datasets/SAMPOQ/supply-chain-10k"

    // At most this many connections per direction (customers, suppliers) and per view (own mention, mention by others)
    const val MAX_JE_RICHTUNG = 150

    enum class Typ { KUNDE, LIEFERANT }

    class Beziehung(val typ: Typ, val name: String, val ticker: String)

    class Bericht(val cik: String, val ticker: String, val name: String, val datum: String, val adsh: String, val beziehungen: List<Beziehung>)

    class Daten(val stand: String, val berichte: List<Bericht>) {
        val nachCik: Map<String, Bericht> by lazy { berichte.associateBy { it.cik } }
        val nachTicker: Map<String, List<Bericht>> by lazy {
            berichte.filter { it.ticker.isNotEmpty() }.groupBy { Netz.symbolSchluessel(it.ticker) }
        }

        // Reports that name a ticker as counterparty, per ticker with the relationship
        val nachGegenTicker: Map<String, List<Pair<Bericht, Beziehung>>> by lazy {
            val m = LinkedHashMap<String, MutableList<Pair<Bericht, Beziehung>>>()
            for (b in berichte) for (r in b.beziehungen) if (r.ticker.isNotEmpty()) m.getOrPut(Netz.symbolSchluessel(r.ticker)) { ArrayList() }.add(b to r)
            m
        }
        val beziehungen: Int by lazy { berichte.sumOf { it.beziehungen.size } }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val CIK = Regex("^[0-9]{1,10}$")
    private val TAG = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
    private val ADSH = Regex("^[0-9]{10}-[0-9]{2}-[0-9]{6}$")

    private fun JsonArray.text(i: Int): String? = (getOrNull(i) as? JsonPrimitive)?.takeIf { it.isString }?.content

    // Row: [cik, ticker, name, date, adsh, [[type, name, ticker?], ...]]. Faulty rows and relationships are dropped; per CIK
    // the most recent filing applies. null for broken JSON or without a single usable relationship.
    fun lesen(text: String): Daten? = runCatching {
        val o = json.parseToJsonElement(text) as? JsonObject ?: return null
        val je = LinkedHashMap<String, Bericht>()
        for (e in (o["zeilen"] as? JsonArray).orEmpty()) {
            val a = e as? JsonArray ?: continue
            val cik = a.text(0)?.takeIf { CIK.matches(it) }?.trimStart('0')?.takeIf { it.isNotEmpty() } ?: continue
            val name = a.text(2)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val datum = a.text(3)?.takeIf { TAG.matches(it) } ?: continue
            val adsh = a.text(4)?.takeIf { ADSH.matches(it) } ?: continue
            val liste = (a.getOrNull(5) as? JsonArray).orEmpty().mapNotNull { r ->
                val x = r as? JsonArray ?: return@mapNotNull null
                val typ = when (x.text(0)) { "c" -> Typ.KUNDE; "s" -> Typ.LIEFERANT; else -> return@mapNotNull null }
                val n = x.text(1)?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                Beziehung(typ, n, x.text(2)?.trim().orEmpty())
            }
            if (liste.isEmpty()) continue
            if (sammelliste(liste)) continue
            val neu = Bericht(cik, a.text(1)?.trim().orEmpty(), name, datum, adsh, liste)
            val alt = je[cik]
            if (alt == null || "${neu.datum} ${neu.adsh}" > "${alt.datum} ${alt.adsh}") je[cik] = neu
        }
        if (je.isEmpty()) return null
        Daten(o["stand"].let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(), je.values.toList())
    }.getOrNull()

    // Minimum number of identical names from which a list with the same companies as customers and as suppliers counts as a catch-all list
    private const val SAMMELLISTE_AB = 10

    // If a report names ten or more companies and the same companies on both sides (customers and suppliers), that is not a
    // business relationship but an enumeration of big names (a consulting firm with Apple, Ford, Walmart as customer and supplier).
    // Such reports are dropped.
    internal fun sammelliste(liste: List<Beziehung>): Boolean {
        val kunden = liste.filter { it.typ == Typ.KUNDE }.map { it.name.trim().lowercase() }.toSet()
        val lieferanten = liste.filter { it.typ == Typ.LIEFERANT }.map { it.name.trim().lowercase() }.toSet()
        return kunden.size >= SAMMELLISTE_AB && kunden == lieferanten
    }

    // Built-in or verified reloaded file, read once per process
    val eingebaut: Daten? by lazy { runCatching { lesen(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // Link to the filing: index page of the accession at EDGAR (form, documents), CIK of the reporting company without leading zeros.
    // The bare directory of the accession returns 404 at EDGAR for some filings, the index page always works (measured on 24.11.2026).
    fun adresse(cik: String, adsh: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${adsh.replace("-", "")}/$adsh-index.htm"

    fun istZehnK(k: Netz.Kante): Boolean = k.id.startsWith(PRAEFIX)

    // Label of the row from the view of aus: the other company is a customer if the edge goes out from aus (aus delivers), else supplier
    fun beschriftung(k: Netz.Kante, aus: String, deutsch: Boolean): String? =
        if (!istZehnK(k)) null else Verflechtung083Texte.text(deutsch, if (k.von == aus) "label.kunde" else "label.lieferant")

    // Year of the filing (the state of the edge is the day of the filing)
    fun jahr(k: Netz.Kante): String = k.stand.take(4)

    // Names that do not denote a specific company ("Customer A", "Unnamed Supplier 1", "Suppliers in China"): one collective node per reporting
    // company, never a node shared by several companies
    private val ANONYM = Regex(
        "(?i)^(unnamed\\s+|major\\s+|largest\\s+|one\\s+|a\\s+|an\\s+)?(customers?|clients?|suppliers?|vendors?|distributors?|resellers?|manufacturers?|licensees?)(\\s+[a-z0-9]{1,2})?(\\s|\\(|$)",
    )

    fun anonym(name: String): Boolean = ANONYM.containsMatchIn(name.trim())

    private fun lesbarerName(roh: String): String {
        val r = Edgar13f.lesbar(roh.trim())
        return Firmenname.bereinigt(r).ifEmpty { r }
    }

    private class Sammler(val von: String, val nach: String) {
        val berichte = ArrayList<Bericht>()
        val hinweise = ArrayList<Pair<String, String>>()
        val quellen = ArrayList<Netz.Quelle>()
        var stand = ""
    }

    // Edges and nodes for a company. katalog: symbol (Netz.symbolSchluessel) to name of the companies the app knows. Only a
    // ticker from the catalogue makes a counterparty a company with a page.
    fun zusatz(firma: Netz.Knoten, d: Daten, graph: Netz.Graph, katalog: Map<String, String>): NetzAuto.Zusatz {
        if (firma.typ != Netz.Typ.FIRMA) return NetzAuto.LEER
        val eigeneSymbole = firma.symbole.map { Netz.symbolSchluessel(it) }.toSet()
        val eigeneCik = firma.cik?.trimStart('0')?.takeIf { it.isNotEmpty() }
        val knoten = LinkedHashMap<String, Netz.Knoten>()
        val paare = LinkedHashMap<Pair<String, String>, Sammler>()

        fun schluesselVon(ticker: String): String? = ticker.takeIf { it.isNotEmpty() }?.let { Netz.symbolSchluessel(it) }

        // Node of the counterparty: a ticker from the catalogue makes it a company with a page (company of the page: its node), else only the name
        fun knotenFuer(ticker: String, roh: String, melder: Bericht): Netz.Knoten {
            val s = schluesselVon(ticker)
            if (s != null && s in eigeneSymbole) return firma
            if (s != null && s in katalog) {
                graph.knotenFuerKennung(symbol = s)?.let { return it }
                return Netz.Knoten(s, Netz.Typ.FIRMA, katalog.getValue(s), symbole = listOf(s))
            }
            val slug = NetzAuto.slug(roh)
            return if (anonym(roh)) Netz.Knoten("${PRAEFIX}anon:${melder.cik}:$slug", Netz.Typ.SAMMEL, roh.trim())
            else Netz.Knoten("name:$slug", Netz.Typ.FIRMA, roh.trim())
        }

        fun einfuegen(b: Bericht, r: Beziehung, melder: Netz.Knoten, gegen: Netz.Knoten) {
            if (melder.id == gegen.id) return
            knoten.putIfAbsent(melder.id, melder)
            knoten.putIfAbsent(gegen.id, gegen)
            val von = if (r.typ == Typ.KUNDE) melder.id else gegen.id
            val nach = if (r.typ == Typ.KUNDE) gegen.id else melder.id
            val s = paare.getOrPut(von to nach) { Sammler(von, nach) }
            if (s.berichte.any { it.cik == b.cik && it.adsh == b.adsh }) return
            s.berichte += b
            val jahr = b.datum.take(4)
            val wer = melder.name
            val schluessel = if (r.typ == Typ.KUNDE) "hinweis.kunde" else "hinweis.lieferant"
            val gegenName = gegen.name
            s.hinweise += Verflechtung083Texte.text(true, schluessel, wer, gegenName, jahr) to Verflechtung083Texte.text(false, schluessel, wer, gegenName, jahr)
            s.quellen += Netz.Quelle(Verflechtung083Texte.text(true, "quelle", wer, jahr), adresse(b.cik, b.adsh), true)
            if (b.datum > s.stand) s.stand = b.datum
        }

        fun melderKnoten(b: Bericht): Netz.Knoten {
            val s = schluesselVon(b.ticker)
            if (s != null && s in eigeneSymbole) return firma
            if (b.cik == eigeneCik) return firma
            if (s != null && s in katalog) {
                graph.knotenFuerKennung(cik = b.cik, symbol = s)?.let { return it }
                return Netz.Knoten(s, Netz.Typ.FIRMA, katalog.getValue(s), symbole = listOf(s), cik = b.cik)
            }
            graph.knotenFuerKennung(cik = b.cik)?.let { return it }
            return Netz.Knoten("cik:${b.cik}", Netz.Typ.FIRMA, lesbarerName(b.name), cik = b.cik)
        }

        fun bekannt(t: String): Int = if (schluesselVon(t) in katalog) 0 else 1

        // Own mention: the company is the filer
        val eigene = LinkedHashSet<Bericht>()
        eigeneCik?.let { d.nachCik[it] }?.let { eigene += it }
        if (eigene.isEmpty()) eigeneSymbole.forEach { s -> d.nachTicker[s]?.let { eigene += it } }
        for (b in eigene) {
            val ich = firma
            for (typ in Typ.entries) {
                b.beziehungen.filter { it.typ == typ }.sortedBy { bekannt(it.ticker) }.take(MAX_JE_RICHTUNG).forEach { r ->
                    einfuegen(b, r, ich, knotenFuer(r.ticker, r.name, b))
                }
            }
        }

        // Backwards: other companies name this one as customer or supplier
        val rueck = eigeneSymbole.flatMap { d.nachGegenTicker[it].orEmpty() }.distinctBy { (b, r) -> Triple(b.cik, r.typ, Netz.symbolSchluessel(r.ticker)) }
            .filter { (b, _) -> b !in eigene && b.cik != eigeneCik }
        for (typ in Typ.entries) {
            rueck.filter { it.second.typ == typ }.sortedWith(compareBy({ bekannt(it.first.ticker) }, { it.first.name })).take(MAX_JE_RICHTUNG).forEach { (b, r) ->
                einfuegen(b, r, melderKnoten(b), firma)
            }
        }

        val kanten = paare.values.map { s ->
            val id = "$PRAEFIX${s.von}:${s.nach}"
            Netz.Kante(
                id, s.von, s.nach, Netz.Art.LIEFERT, null, null, null, Netz.Status.DEFINITIV, Netz.Guete.C, s.quellen.first(), s.quellen.drop(1), s.stand, null,
                s.hinweise.joinToString(" ") { it.first }, s.hinweise.joinToString(" ") { it.second },
                false, null, false, Netz.Herkunft.GEMELDET, null, null, null,
            )
        }
        val benutzt = kanten.flatMap { listOf(it.von, it.nach) }.toSet()
        return NetzAuto.Zusatz(knoten.values.filter { it.id in benutzt && it.id != firma.id && graph.knoten[it.id] == null }, kanten)
    }
}
