package app.tryfolio.engine

import app.tryfolio.market.AchtK
import java.time.LocalDate

// [0.88 Welle 2] Contagion via interconnections: if an interconnected company (supplier, customer, holding, parent,
// financing) has reported a severe warning sign, the company shows a note with reason and link. Pure calculation.
//
// Which connections count: active edges to companies with a ticker symbol. Competitors, mandates and state money do not count (a
// competitor in distress is not a risk of the company). A holder that holds the company only counts with at least 20 percent: funds with
// small stakes connect almost every stock with almost every other.
// Which warning sign counts: a severe one of the 8-K filings (restatement of financial statements, delisting notice, insolvency, deregistration) in
// the last 12 months, without exchange changes and all-clears (AchtK.schwer and AchtK.zaehlt).
object Ansteckung {
    const val TAGE = 365
    const val MAX_GEPRUEFT = 4
    const val MIN_ANTEIL_HALTER = 20.0

    enum class Bezug { ZULIEFERER, KUNDE, BETEILIGUNG, GROSSAKTIONAER, MUTTER, TOCHTER, FINANZIERUNG }

    class Partner(val id: String, val name: String, val symbol: String, val cik: String?, val bezug: Bezug, val gewicht: Double)

    // tag: days since 1970; art: key for S.achtKind
    class Warnung(val tag: Long, val art: String)

    class Treffer(val partner: Partner, val warnungen: List<Warnung>) {
        val juengster: Long get() = warnungen.maxOf { it.tag }
    }

    // Partners of a company with a ticker symbol, the weightiest tie per partner, weightiest first
    fun contagionPartners(g: Netz.Graph, id: String, heute: String): List<Partner> {
        val eigen = g.knoten[id]?.symbol?.let { Netz.symbolKey(it) }
        val aus = ArrayList<Partner>()
        for (k in g.edgesOf(id)) {
            if (!k.activeOnes(heute)) continue
            val pid = k.oppositeEnd(id)
            if (pid == id) continue
            val n = g.knoten[pid] ?: continue
            val symbol = n.symbol ?: continue
            if (n.typ != Netz.Typ.FIRMA || Netz.symbolKey(symbol) == eigen) continue
            val bezug = relationOf(k, id, pid) ?: continue
            aus += Partner(pid, n.name, symbol, n.cik, bezug, g.weightOf(k))
        }
        return aus.sortedByDescending { it.gewicht }.distinctBy { it.id }
    }

    private fun relationOf(k: Netz.Kante, id: String, pid: String): Bezug? = when (k.art) {
        Netz.Art.LIEFERT, Netz.Art.KAUFT, Netz.Art.RECHENZENTRUM -> if (k.lieferant == pid) Bezug.ZULIEFERER else Bezug.KUNDE
        Netz.Art.LIZENZ -> if (k.von == pid) Bezug.ZULIEFERER else Bezug.KUNDE
        Netz.Art.HAELT_ANTEIL ->
            if (k.von == id) Bezug.BETEILIGUNG
            else if (k.umfang?.einheit == Netz.Einheit.PCT && k.umfang.wert >= MIN_ANTEIL_HALTER) Bezug.GROSSAKTIONAER
            else null
        Netz.Art.TOCHTER -> if (k.von == pid) Bezug.MUTTER else Bezug.TOCHTER
        Netz.Art.FINANZIERT, Netz.Art.OPTIONSSCHEIN, Netz.Art.GARANTIE -> Bezug.FINANZIERUNG
        else -> null
    }

    // Partners whose filings are to be checked: the weightiest (at most MAX_GEPRUEFT) with a ticker symbol that are not yet known
    // count towards it. bekannt: symbols for which a state already exists (do not count against the limit).
    fun toBeChecked(partner: List<Partner>, bekannt: Set<String>, max: Int = MAX_GEPRUEFT): List<Partner> {
        val offen = partner.filter { it.symbol !in bekannt }
        return offen.take(max)
    }

    // Severe warning signs of a company from its 8-K filings; tag unreadable: without entry
    fun contagionWarnings(w: List<AchtK.Warnzeichen>): List<Warnung> = w.filter { AchtK.isSevere(it) && AchtK.countsMetric(it) }.mapNotNull { z ->
        val t = runCatching { LocalDate.parse(z.tag.take(10)).toEpochDay() }.getOrNull() ?: return@mapNotNull null
        Warnung(t, z.detail?.unterart?.name ?: z.art.name)
    }

    // Partners with at least one warning sign in the last tage days; most recent first. warnungen: per symbol of the partner.
    fun matchFor(partner: List<Partner>, warnungen: Map<String, List<Warnung>>, heute: Long, tage: Int = TAGE): List<Treffer> =
        partner.mapNotNull { p ->
            val l = warnungen[p.symbol].orEmpty().filter { it.tag in (heute - tage)..heute }.sortedByDescending { it.tag }
            if (l.isEmpty()) null else Treffer(p, l)
        }.sortedByDescending { it.juengster }
}
