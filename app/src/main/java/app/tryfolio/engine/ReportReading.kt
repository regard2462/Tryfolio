package app.tryfolio.engine

import app.tryfolio.market.AchtK
import app.tryfolio.market.Auftragsbestand
import app.tryfolio.market.BerichtText
import app.tryfolio.market.Jahresbericht
import app.tryfolio.market.RisikoVergleich
import app.tryfolio.market.SecBericht
import app.tryfolio.market.SecInsider
import app.tryfolio.market.Verguetung
import java.time.LocalDate

// What the numbers do not show: product, management, contracts and risks. Per topic a few facts (name and value) and quotes in the company's own words, first from
// the filings, where they are missing from the company profile. The app does not judge whether the product is good or the management honest. Pure calculation;
// nothing is guessed, a missing source leaves its line out.
object ReportReading {

    enum class Topic { PRODUCT, MANAGEMENT, CONTRACTS, RISKS }

    // key: name of the line in ReportReadingTexts; values are formatted by the interface. alert: has cost shareholders money before. link: address of the filing
    class Fact(val key: String, val values: List<Any>, val alert: Boolean = false, val link: String = "")

    // origin: key of the line that names the source, "" for the annual report
    class Quote(val text: String, val origin: String = "")

    // new: the quotes are risks that were not in last year's report
    class Section(val topic: Topic, val facts: List<Fact>, val quotes: List<Quote> = emptyList(), val new: Boolean = false) {
        val empty: Boolean get() = facts.isEmpty() && quotes.isEmpty()
    }

    // Sources, each null if it was not reachable or the company does not report it
    class Sources(
        val text: BerichtText.Firmentext? = null,
        val report: SecBericht.Auswertung? = null,
        val pay: Verguetung.Ergebnis? = null,
        val backlog: Auftragsbestand.Ergebnis? = null,
        val findings: Jahresbericht.Befund? = null,
        val risks: RisikoVergleich.Ergebnis? = null,
        val filings: List<AchtK.Warnzeichen> = emptyList(),
        val cik: String = "",
    )

    // From the page's profile, not from the filings: description of the business, chief executive, share of the insiders in percent
    class Profile(val description: String = "", val wikipedia: Boolean = false, val chief: String = "", val insiderShare: Double? = null)

    // One customer from this share of revenue is named (the SEC asks companies to report it from 10 %), from CUSTOMER_ALERT it stands out
    const val CUSTOMER_NOTE = 10.0
    const val CUSTOMER_ALERT = 25.0
    // Pay rose by this much while the stock lost this much (percent)
    const val PAY_UP = 20.0
    const val STOCK_DOWN = -10.0
    const val BACKLOG_DOWN = -15.0
    const val SEGMENT_NOTE = 50.0
    // Filings of the last twelve months count as current
    private const val RECENT_DAYS = 365L
    private const val MAX_QUOTES = 4
    private const val MAX_FILINGS = 3

    // The four topics in fixed order, also the empty ones
    fun sections(s: Sources, p: Profile, today: LocalDate): List<Section> {
        val recent = s.filings.filter { f -> runCatching { LocalDate.parse(f.tag) }.getOrNull()?.let { !it.isBefore(today.minusDays(RECENT_DAYS)) } == true }
        fun filings(l: List<AchtK.Warnzeichen>, key: (AchtK.Warnzeichen) -> String) = l.sortedByDescending { it.tag }.take(MAX_FILINGS).map {
            Fact(key(it), listOf(it.tag), true, if (s.cik.isBlank()) "" else SecInsider.filingArchiveUrl(s.cik, it.accession, it.datei))
        }
        return listOf(product(s, p), management(s, p, filings(recent.filter { it.art == AchtK.Art.FUEHRUNG && it.rolle in LEADERS }) { "leaves." + it.rolle.name }),
            contracts(s, filings(recent.filter { it.art == AchtK.Art.KUENDIGUNG }) { "cancelled" }), risks(s))
    }

    private fun product(s: Sources, p: Profile): Section {
        val facts = ArrayList<Fact>()
        s.report?.let { r ->
            val largest = r.segmente.maxByOrNull { it.w }
            val sum = r.segmente.sumOf { it.w }
            if (largest != null && r.segmente.size >= 2 && sum > 0.0 && largest.w / sum * 100.0 >= SEGMENT_NOTE) facts += Fact("segment", listOf(largest.l.ifBlank { largest.n }, largest.w / sum * 100.0))
        }
        val named = s.text?.wettbewerber.orEmpty()
        if (named.isNotEmpty()) facts += Fact("competitors", listOf(named.joinToString(", ")))
        val business = s.text?.geschaeft.orEmpty().map { Quote(it) }.ifEmpty { listOfNotNull(firstSentence(p.description)?.let { Quote(it, if (p.wikipedia) "from.wikipedia" else "from.profile") }) }
        val competition = if (named.isNotEmpty()) "" else s.text?.wettbewerbSatz.orEmpty().ifBlank { s.findings?.wettbewerb.orEmpty() }
        return Section(Topic.PRODUCT, facts, (business + Quote(competition)).filter { it.text.isNotBlank() }.take(MAX_QUOTES))
    }

    // First sentence of a description, null if there is none that ends
    internal fun firstSentence(description: String): String? =
        BerichtText.sentencesOf(description.replace(Regex("\\s+"), " ").trim()).firstOrNull()?.takeIf { it.length in 30..600 && it.last() in ".!?" }

    private fun management(s: Sources, p: Profile, leaves: List<Fact>): Section {
        val facts = ArrayList(leaves)
        if (p.chief.isNotBlank()) facts += Fact("chief", listOf(p.chief))
        s.pay?.let { pay ->
            val now = pay.aktuell
            val amount = now.ceo ?: return@let
            val change = pay.jahre.firstOrNull { it.jahr == now.jahr - 1 }?.ceo?.takeIf { it > 0.0 }?.let { (amount / it - 1.0) * 100.0 }
            val stock = now.rendite
            facts += Fact("pay", listOfNotNull(now.jahr, amount, change))
            // A line of its own only if pay and stock went in opposite directions
            if (change != null && stock != null && change >= PAY_UP && stock <= STOCK_DOWN) facts += Fact("pay.stock", listOf(now.jahr, stock), true)
        }
        p.insiderShare?.takeIf { it > 0.0 && it <= 100.0 }?.let { facts += Fact("stake", listOf(it)) }
        return Section(Topic.MANAGEMENT, facts)
    }

    private fun contracts(s: Sources, cancelled: List<Fact>): Section {
        val facts = ArrayList(cancelled)
        // Customers by name (k = 0), as "customer A" (k = 1) and as a group with a count (k = 2); w is the share of revenue (0 to 1). Some companies state it only
        // in a sentence of the report.
        val customers = s.report?.kunden.orEmpty()
        val largest = customers.filter { it.k == 0 || it.k == 1 }.maxByOrNull { it.w }
        val share = maxOf((largest?.w ?: 0.0) * 100.0, s.findings?.kunde?.toDouble() ?: 0.0)
        if (share in CUSTOMER_NOTE..100.0) {
            val named = largest?.takeIf { it.k == 0 && it.w * 100.0 >= share }?.let { it.l.ifBlank { it.n } }
            facts += Fact("customer", listOfNotNull(share, named), share >= CUSTOMER_ALERT)
        }
        customers.filter { it.k == 2 && it.w > 0.0 && it.w <= 1.0 && it.nr.isNotBlank() }.minByOrNull { it.nr.toIntOrNull() ?: Int.MAX_VALUE }?.let { facts += Fact("customers", listOf(it.nr, it.w * 100.0)) }
        s.backlog?.let { b -> facts += Fact("backlog", listOfNotNull(b.aktuell.wert, b.aenderung), (b.aenderung ?: 0.0) <= BACKLOG_DOWN) }
        return Section(Topic.CONTRACTS, facts)
    }

    private fun risks(s: Sources): Section {
        val facts = ArrayList<Fact>()
        s.findings?.let { f ->
            if (f.zweifel) facts += Fact("doubt", emptyList(), true)
            if (f.schwaeche) facts += Fact("weakness", emptyList(), true)
            if (f.verfahren.isNotEmpty()) facts += Fact("cases", listOf(f.verfahren.size))
        }
        val new = s.risks?.takeIf { it.art == RisikoVergleich.Status.OK }?.neu.orEmpty()
        val named = s.text?.risiken.orEmpty().ifEmpty { s.findings?.risiken.orEmpty() }
        return if (new.isNotEmpty()) Section(Topic.RISKS, facts, new.take(MAX_QUOTES).map { Quote(it) }, true)
        else Section(Topic.RISKS, facts, named.take(MAX_QUOTES).map { Quote(it) })
    }

    private val LEADERS = setOf(AchtK.Rolle.CEO, AchtK.Rolle.CFO, AchtK.Rolle.CEO_CFO)
}
