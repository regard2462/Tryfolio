package app.tryfolio.engine

// "Was das Netz zeigt" (What the network shows): key statements, rule-based from the edges of the visible section. Seven rules: cycle,
// customer concentration, supplier dependency, mutual dependency, conditional commitments, cluster, control. The
// statements name numbers from the edges and no assumption about intentions. Edges of quality B and C count too,
// the statement is then marked as mixed (warning line in the display).
object NetzAussagen {

    // The statements appear in this order
    enum class Typ { KREISLAUF, KONZENTRATION, LIEFERANT, KONTROLLE, GEGENSEITIG, WETTBEWERB, MANDATE, STAATSGELD, BEDINGT, KLUMPEN }

    // knoten: involved nodes (order depends on type), zahl to zahl3 and n depend on type (see rules), teil: key component
    class Aussage(
        val typ: Typ, val knoten: List<String>, val kanten: List<Netz.Kante>,
        val zahl: Double = 0.0, val zahl2: Double = 0.0, val zahl3: Double = 0.0, val n: Int = 0, val teil: String? = null, val zahl4: Double = 0.0,
        val kreis: NetzKreislauf.Kreislauf? = null, val bedingt: Boolean = false,
    ) {
        // At least one edge with quality B or C
        val gemischt: Boolean get() = kanten.any { it.guete != Netz.Guete.A }
    }

    // Thresholds
    const val KONZENTRATION_EINZEL = 10.0
    const val KONZENTRATION_DREI = 30.0
    const val KONTROLLE_MEHRHEIT = 50.0
    const val KLUMPEN_AB = 5
    const val MAX_AUSSAGEN = 5

    private fun usd(k: Netz.Kante): Double = k.umfang?.takeIf { it.einheit == Netz.Einheit.USD }?.wert ?: 0.0

    fun deriveFrom(g: Netz.Graph, sichtbar: Set<String>, heute: String, fokus: String? = null, maxAnzahl: Int = MAX_AUSSAGEN, kreiseNurMitFokus: Boolean = false): List<Aussage> {
        val kanten = g.kanten.filter { it.activeOnes(heute) && it.von in sichtbar && it.nach in sichtbar }
        if (kanten.isEmpty()) return emptyList()
        val alle = ArrayList<Aussage>()
        alle += circularFlows(g, sichtbar, heute, fokus, kreiseNurMitFokus)
        alle += concentrationIndicator(kanten, fokus)
        alle += supplierStatements(kanten, fokus)
        alle += controlStatements(kanten, fokus)
        alle += mutualStatements(kanten)
        alle += competitionStatements(kanten, fokus)
        alle += mandateStatements(kanten)
        alle += stateMoneyStatements(kanten)
        alle += conditionalStatements(kanten)
        alle += clusterRiskStatements(kanten, fokus)
        // Ordered by type, at most maxAnzahl. The statement on conditional commitments never drops out if there are conditional amounts.
        val geordnet = alle.sortedBy { it.typ.ordinal }
        val auswahl = geordnet.take(maxAnzahl).toMutableList()
        val bedingt = geordnet.firstOrNull { it.typ == Typ.BEDINGT }
        if (bedingt != null && bedingt !in auswahl && auswahl.isNotEmpty()) {
            val raus = auswahl.lastOrNull { it.typ != Typ.KREISLAUF && it.typ != Typ.KONZENTRATION } ?: auswahl.last()
            auswahl.remove(raus)
            auswahl += bedingt
        }
        return auswahl.sortedBy { it.typ.ordinal }
    }

    // 1. Cycle: money flows via a stake or financing to a customer and comes back as a commitment. Fixed cycles
    // are listed as such, announced ones (letter of intent or conditional) are marked (bedingt = true).
    // knoten: the circle, zahl: capital in USD, zahl2: commitments of the opposite direction in USD, zahl3: the same in GW, zahl4: for a fixed
    // cycle only the conditional part in USD. At most two, those with the focus and the largest capital flow first.
    // kreiseNurMitFokus: only circles through the focus company (like the number in the card header, which counts circles through the company)
    fun circularFlows(g: Netz.Graph, sichtbar: Set<String>, heute: String, fokus: String?, kreiseNurMitFokus: Boolean = false): List<Aussage> =
        NetzKreislauf.allOf(g, sichtbar, heute)
            .filter { !kreiseNurMitFokus || (fokus != null && fokus in it.knoten) }
            .sortedWith(compareBy({ if (fokus != null && fokus in it.knoten) 0 else 1 }, { if (it.angekuendigt) 1 else 0 }, { -(it.kapitalUsd + it.kapitalBedingtUsd) }, { it.laenge }))
            .take(2)
            .map { c ->
                val ang = c.angekuendigt
                val kapital = if (ang && c.kapitalUsd <= 0.0) c.kapitalBedingtUsd else c.kapitalUsd
                val handel = if (ang && c.handelUsd <= 0.0) c.handelBedingtUsd else c.handelUsd
                Aussage(
                    Typ.KREISLAUF, c.knoten, c.kanten, kapital, handel, c.handelGw, c.laenge, zahl4 = if (ang) 0.0 else c.kapitalBedingtUsd + c.handelBedingtUsd,
                    kreis = c, bedingt = ang,
                )
            }

    private fun percentOf(k: Netz.Kante, bezug: Netz.Bezug): Double? =
        k.umfang?.takeIf { it.einheit == Netz.Einheit.PCT && it.bezug == bezug }?.wert

    // 2. Customer concentration: one buyer above 10 % of revenue or the three largest together above 30 %.
    // knoten: supplier, then the largest buyers; zahl: largest share, zahl2: sum of the largest three, n: number of buyers
    fun concentrationIndicator(kanten: List<Netz.Kante>, fokus: String?): List<Aussage> {
        val je = kanten.filter { percentOf(it, Netz.Bezug.UMSATZ) != null && it.lieferant != null && !(it.abnehmer ?: "").startsWith("kunden:") }.groupBy { it.lieferant!! }
        val treffer = ArrayList<Aussage>()
        for ((l, liste) in je) {
            val sortiert = liste.sortedByDescending { percentOf(it, Netz.Bezug.UMSATZ) ?: 0.0 }
            val erste = percentOf(sortiert.first(), Netz.Bezug.UMSATZ) ?: 0.0
            val drei = sortiert.take(3).sumOf { percentOf(it, Netz.Bezug.UMSATZ) ?: 0.0 }
            if (erste > KONZENTRATION_EINZEL || drei > KONZENTRATION_DREI) {
                treffer += Aussage(Typ.KONZENTRATION, listOf(l) + sortiert.take(3).mapNotNull { it.abnehmer }, sortiert, erste, drei, n = sortiert.size)
            }
        }
        return treffer.sortedWith(compareBy({ if (fokus != null && it.knoten.first() == fokus) 0 else 1 }, { -it.zahl })).take(1)
    }

    // 3. Supplier dependency: a single documented supplier for a key component. knoten: supplier, then the
    // buyers; teil: key component, n: number of buyers
    fun supplierStatements(kanten: List<Netz.Kante>, fokus: String?): List<Aussage> {
        val mitTeil = kanten.filter { it.teil != null && it.lieferant != null && it.abnehmer != null }
        val einzige = mitTeil.groupBy { it.abnehmer to it.teil }.values
            .filter { gruppe -> gruppe.map { it.lieferant }.distinct().size == 1 }
            .flatten().filter { it.schluessel }
        val treffer = ArrayList<Aussage>()
        for ((k, liste) in einzige.groupBy { (it.lieferant ?: "") to (it.teil ?: "") }) {
            val abnehmer = liste.mapNotNull { it.abnehmer }.distinct()
            treffer += Aussage(Typ.LIEFERANT, listOf(k.first) + abnehmer, liste, teil = k.second, n = abnehmer.size)
        }
        return treffer.sortedWith(compareBy({ if (fokus != null && fokus in it.knoten) 0 else 1 }, { -it.n })).take(1)
    }

    // 4. Mutual dependency: two companies are customer and supplier to each other or hold shares in each other.
    // knoten: both, zahl: 0 business, 1 shares
    fun mutualStatements(kanten: List<Netz.Kante>): List<Aussage> {
        val aus = ArrayList<Aussage>()
        val paare = HashSet<String>()
        for (k in kanten) {
            if (!(k.art.handel || k.art.kapital)) continue
            val a = k.payer(); val b = k.recipient()
            val handel = k.art.handel
            val gegen = kanten.filter { (it.art.handel || it.art.kapital) && it.payer() == b && it.recipient() == a && it.art.handel == handel }
            if (gegen.isEmpty()) continue
            if (!handel && !(k.art == Netz.Art.HAELT_ANTEIL && gegen.any { it.art == Netz.Art.HAELT_ANTEIL })) continue
            if (!paare.add(listOf(a, b).sorted().joinToString("|") + handel)) continue
            aus += Aussage(Typ.GEGENSEITIG, listOf(a, b), listOf(k) + gegen, zahl = if (handel) 0.0 else 1.0)
        }
        return aus.take(1)
    }

    // 5. Conditional commitments: how many of the commitments in USD are only a letter of intent, conditional or a maximum amount (counted, not
    // summed), plus the warrants. zahl: number of conditional ones, zahl2: number of all commitments in USD, n: number of warrants
    fun conditionalStatements(kanten: List<Netz.Kante>): List<Aussage> {
        val betraege = kanten.filter { usd(it) > 0 && (it.art.handel || it.art.kapital) }
        val optionen = kanten.filter { it.art == Netz.Art.OPTIONSSCHEIN }
        val bed = betraege.filter { it.status == Netz.Status.ABSICHT || it.bedingt || it.umfang?.hoechstens == true }
        if (bed.isEmpty() && optionen.isEmpty()) return emptyList()
        if (betraege.size + optionen.size < 2) return emptyList()
        return listOf(Aussage(Typ.BEDINGT, emptyList(), bed + optionen, bed.size.toDouble(), betraege.size.toDouble(), n = optionen.size, bedingt = true))
    }

    // 6. Connected: many companies run through the same company (never the stock in focus itself). knoten: the company, n: number of
    // connected companies, zahl: number of connections
    fun clusterRiskStatements(kanten: List<Netz.Kante>, fokus: String? = null): List<Aussage> {
        val ohneTochter = kanten.filter { it.art.handel || it.art.kapital }
        val nachbarn = HashMap<String, MutableSet<String>>()
        for (k in ohneTochter) {
            nachbarn.getOrPut(k.von) { HashSet() }.add(k.nach)
            nachbarn.getOrPut(k.nach) { HashSet() }.add(k.von)
        }
        val top = nachbarn.entries.filter { it.key != fokus }
            .maxWithOrNull(compareBy<Map.Entry<String, MutableSet<String>>>({ it.value.size }, { it.key })) ?: return emptyList()
        if (top.value.size < KLUMPEN_AB) return emptyList()
        val seine = ohneTochter.filter { it.von == top.key || it.nach == top.key }
        return listOf(Aussage(Typ.KLUMPEN, listOf(top.key), seine, seine.size.toDouble(), n = top.value.size))
    }

    // 8. Competition: competitors in the network, of which also customer or supplier. With focus the competitors of this company count,
    // otherwise all pairs in the section. knoten: involved companies, zahl: number of competitors (pairs), zahl2: of which also customer or supplier
    fun competitionStatements(kanten: List<Netz.Kante>, fokus: String?): List<Aussage> {
        val wett = kanten.filter { it.art == Netz.Art.KONKURRIERT }.filter { fokus == null || it.von == fokus || it.nach == fokus }
        if (wett.isEmpty()) return emptyList()
        val geschaeft = kanten.filter { it.art.handel }
        val paarWeise = wett.distinctBy { listOf(it.von, it.nach).sorted() }
        val auch = paarWeise.count { w -> geschaeft.any { g -> (g.von == w.von && g.nach == w.nach) || (g.von == w.nach && g.nach == w.von) } }
        val firmen = paarWeise.flatMap { listOf(it.von, it.nach) }.distinct().filter { it != fokus }
        return listOf(Aussage(Typ.WETTBEWERB, firmen, wett, paarWeise.size.toDouble(), auch.toDouble(), n = firmen.size))
    }

    // 9. Interlocking directorates: persons with a seat at several companies of the section. knoten: the companies, zahl: number of persons
    fun mandateStatements(kanten: List<Netz.Kante>): List<Aussage> {
        val je = kanten.filter { it.art == Netz.Art.MANDAT }.groupBy { it.von }.filter { (_, l) -> l.map { it.nach }.distinct().size >= 2 }
        if (je.isEmpty()) return emptyList()
        val firmen = je.values.flatten().map { it.nach }.distinct()
        return listOf(Aussage(Typ.MANDATE, firmen, je.values.flatten(), je.size.toDouble(), n = firmen.size))
    }

    // 10. State money: commitments of states and authorities in the section, of which paid out. Withdrawn ones do not count.
    // zahl: USD, zahl2: of which paid out in USD, zahl3: EUR, zahl4: of which paid out in EUR
    fun stateMoneyStatements(kanten: List<Netz.Kante>): List<Aussage> {
        val s = kanten.filter { it.art == Netz.Art.STAAT_FINANZIERT && it.umfang != null }
        if (s.isEmpty()) return emptyList()
        fun totalOf(e: Netz.Einheit, nurGezahlt: Boolean) =
            s.filter { it.umfang?.einheit == e && (!nurGezahlt || it.status == Netz.Status.AUSGEZAHLT) }.sumOf { it.umfang?.wert ?: 0.0 }
        val usd = totalOf(Netz.Einheit.USD, false); val eur = totalOf(Netz.Einheit.EUR, false)
        if (usd + eur <= 0.0) return emptyList()
        return listOf(Aussage(Typ.STAATSGELD, s.map { it.nach }.distinct(), s, usd, totalOf(Netz.Einheit.USD, true), eur, s.size, zahl4 = totalOf(Netz.Einheit.EUR, true)))
    }

    // 7. Control: a holder with more than 50 % of the votes. knoten: holder, target; zahl: percent of the votes. The blocking minority
    // applies under German and Austrian stock corporation law, not generally, and is not listed here.
    fun controlStatements(kanten: List<Netz.Kante>, fokus: String?): List<Aussage> =
        kanten.filter { it.art == Netz.Art.HAELT_ANTEIL && (percentOf(it, Netz.Bezug.STIMMEN) ?: 0.0) > KONTROLLE_MEHRHEIT }
            .sortedWith(compareBy({ if (fokus != null && (it.von == fokus || it.nach == fokus)) 0 else 1 }, { -(percentOf(it, Netz.Bezug.STIMMEN) ?: 0.0) }))
            .take(2)
            .map { Aussage(Typ.KONTROLLE, listOf(it.von, it.nach), listOf(it), percentOf(it, Netz.Bezug.STIMMEN) ?: 0.0, 1.0) }
}
