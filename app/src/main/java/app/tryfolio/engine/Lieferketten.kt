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

// Kunden und Lieferanten laut 10-K [0.83]: Datei verflechtung/kunden_lieferanten.json (Erzeuger tools/verflechtungen/sampoq_bauen.py,
// Datensatz SAMPOQ/supply-chain-10k, CC BY 4.0). Je Firma die juengste 10-K mit den Kunden und Lieferanten, die sie nennt, aus Sicht
// der meldenden Firma: Kunde = die Firma verkauft an die Gegenseite, Lieferant = die Firma kauft von ihr. Die Kanten (Art Lieferung,
// Guete C, Link auf die Einreichung bei EDGAR) laufen ueber denselben Weg wie die Grosskunden aus den XBRL-Angaben (NetzAuto.Zusatz).
// Eine Firma zeigt, was sie selbst nennt, und was andere Firmen ueber sie nennen (Rueckwaerts). Nur der Ticker der Quelle macht die
// Gegenseite zu einer Firma mit Wertpapierseite, nie der Name. Reine Rechnung, ohne Netz.
object Lieferketten {
    const val DATEI = "verflechtung/kunden_lieferanten.json"
    const val PRAEFIX = "10k:"
    const val NAME = "SAMPOQ, 10-K Supply-Chain Graph (CC BY 4.0)"
    const val ADRESSE = "https://huggingface.co/datasets/SAMPOQ/supply-chain-10k"

    // Hoechstens so viele Verbindungen je Richtung (Kunden, Lieferanten) und je Sicht (eigene Nennung, Nennung durch andere)
    const val MAX_JE_RICHTUNG = 150

    enum class Typ { KUNDE, LIEFERANT }

    class Beziehung(val typ: Typ, val name: String, val ticker: String)

    class Bericht(val cik: String, val ticker: String, val name: String, val datum: String, val adsh: String, val beziehungen: List<Beziehung>)

    class Daten(val stand: String, val berichte: List<Bericht>) {
        val nachCik: Map<String, Bericht> by lazy { berichte.associateBy { it.cik } }
        val nachTicker: Map<String, List<Bericht>> by lazy {
            berichte.filter { it.ticker.isNotEmpty() }.groupBy { Netz.symbolSchluessel(it.ticker) }
        }

        // Berichte, die einen Ticker als Gegenseite nennen, je Ticker mit der Beziehung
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

    // Zeile: [cik, ticker, name, datum, adsh, [[typ, name, ticker?], ...]]. Fehlerhafte Zeilen und Beziehungen fallen weg; je CIK
    // gilt die juengste Einreichung. null bei kaputtem JSON oder ohne eine brauchbare Beziehung.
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

    // Mindestzahl gleicher Namen, ab der eine Liste mit denselben Firmen als Kunden und als Lieferanten gilt als Sammelliste
    private const val SAMMELLISTE_AB = 10

    // Nennt ein Bericht zehn oder mehr Firmen und dieselben Firmen auf beiden Seiten (Kunden und Lieferanten), ist das keine
    // Geschaeftsbeziehung, sondern eine Aufzaehlung grosser Namen (eine Beratungsfirma mit Apple, Ford, Walmart als Kunde und Lieferant).
    // Solche Berichte fallen weg.
    internal fun sammelliste(liste: List<Beziehung>): Boolean {
        val kunden = liste.filter { it.typ == Typ.KUNDE }.map { it.name.trim().lowercase() }.toSet()
        val lieferanten = liste.filter { it.typ == Typ.LIEFERANT }.map { it.name.trim().lowercase() }.toSet()
        return kunden.size >= SAMMELLISTE_AB && kunden == lieferanten
    }

    // Eingebaute oder geprueft nachgeladene Datei, einmal je Prozess gelesen
    val eingebaut: Daten? by lazy { runCatching { lesen(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // Link auf die Einreichung: Indexseite der Accession bei EDGAR (Formular, Dokumente), CIK der meldenden Firma ohne fuehrende Nullen.
    // Das reine Verzeichnis der Accession liefert bei EDGAR fuer manche Einreichungen 404, die Indexseite immer (am 24.11.2026 gemessen).
    fun adresse(cik: String, adsh: String): String =
        "https://www.sec.gov/Archives/edgar/data/${cik.trimStart('0')}/${adsh.replace("-", "")}/$adsh-index.htm"

    fun istZehnK(k: Netz.Kante): Boolean = k.id.startsWith(PRAEFIX)

    // Beschriftung der Zeile aus Sicht von aus: die andere Firma ist Kunde, wenn die Kante von aus ausgeht (aus liefert), sonst Lieferant
    fun beschriftung(k: Netz.Kante, aus: String, deutsch: Boolean): String? =
        if (!istZehnK(k)) null else Verflechtung083Texte.text(deutsch, if (k.von == aus) "label.kunde" else "label.lieferant")

    // Jahr der Einreichung (Stand der Kante ist der Tag der Einreichung)
    fun jahr(k: Netz.Kante): String = k.stand.take(4)

    // Namen, die keine bestimmte Firma bezeichnen ("Customer A", "Unnamed Supplier 1", "Suppliers in China"): ein Sammelknoten je meldender
    // Firma, nie ein Knoten, den mehrere Firmen teilen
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

    // Kanten und Knoten zu einer Firma. katalog: Kuerzel (Netz.symbolSchluessel) zu Name der Firmen, die die App kennt. Nur ein
    // Ticker aus dem Katalog macht eine Gegenseite zur Firma mit Seite.
    fun zusatz(firma: Netz.Knoten, d: Daten, graph: Netz.Graph, katalog: Map<String, String>): NetzAuto.Zusatz {
        if (firma.typ != Netz.Typ.FIRMA) return NetzAuto.LEER
        val eigeneSymbole = firma.symbole.map { Netz.symbolSchluessel(it) }.toSet()
        val eigeneCik = firma.cik?.trimStart('0')?.takeIf { it.isNotEmpty() }
        val knoten = LinkedHashMap<String, Netz.Knoten>()
        val paare = LinkedHashMap<Pair<String, String>, Sammler>()

        fun schluesselVon(ticker: String): String? = ticker.takeIf { it.isNotEmpty() }?.let { Netz.symbolSchluessel(it) }

        // Knoten der Gegenseite: Ticker aus dem Katalog macht sie zur Firma mit Seite (Firma der Seite: deren Knoten), sonst nur der Name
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

        // Eigene Nennung: die Firma ist Melder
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

        // Rueckwaerts: andere Firmen nennen diese als Kunde oder Lieferant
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
