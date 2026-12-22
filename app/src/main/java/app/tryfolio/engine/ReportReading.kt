package app.tryfolio.engine

import app.tryfolio.data.OwnCheck
import app.tryfolio.market.AchtK
import app.tryfolio.market.Auftragsbestand
import app.tryfolio.market.BerichtText
import app.tryfolio.market.Jahresbericht
import app.tryfolio.market.RisikoVergleich
import app.tryfolio.market.SecBericht
import app.tryfolio.market.Verguetung
import java.time.LocalDate

// What the numbers do not show: product, management, contracts and risks. Collects what the filings of a company say about four questions and marks what stands
// out. The app does not answer the questions: whether the product is good or the management honest is for the reader to decide, so every topic has a question and
// can be ticked off by hand (OwnChecks). Pure calculation; nothing is guessed, a missing source leaves its line out.
object ReportReading {

    enum class Topic { PRODUCT, MANAGEMENT, CONTRACTS, RISKS }

    // ALERT: a finding that has cost shareholders money before and should be read first; NOTE: worth knowing
    enum class Weight { ALERT, NOTE }

    // key: text in ReportReadingTexts; values are formatted by the interface. quotes: in the company's own words (English)
    class Finding(val topic: Topic, val key: String, val weight: Weight, val values: List<Any> = emptyList(), val quotes: List<String> = emptyList())

    // Sources, each null if it was not reachable or the company does not report it
    class Sources(
        val text: BerichtText.Firmentext? = null,
        val report: SecBericht.Auswertung? = null,
        val pay: Verguetung.Ergebnis? = null,
        val backlog: Auftragsbestand.Ergebnis? = null,
        val findings: Jahresbericht.Befund? = null,
        val risks: RisikoVergleich.Ergebnis? = null,
        val filings: List<AchtK.Warnzeichen> = emptyList(),
        // Share of the insiders in the company in percent
        val insiderShare: Double? = null,
    )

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
    private const val MAX_QUOTES = 3

    fun findings(s: Sources, today: LocalDate): List<Finding> {
        val out = ArrayList<Finding>()
        fun add(t: Topic, key: String, w: Weight, values: List<Any> = emptyList(), quotes: List<String> = emptyList()) { out += Finding(t, key, w, values, quotes) }
        val recent = s.filings.filter { f -> runCatching { LocalDate.parse(f.tag) }.getOrNull()?.let { !it.isBefore(today.minusDays(RECENT_DAYS)) } == true }

        // Product: what the company sells, how much hangs on the largest segment, who competes
        s.text?.geschaeft?.takeIf { it.isNotEmpty() }?.let { add(Topic.PRODUCT, "business", Weight.NOTE, quotes = it.take(MAX_QUOTES)) }
        s.report?.let { r ->
            val largest = r.segmente.maxByOrNull { it.w }
            val sum = r.segmente.sumOf { it.w }
            if (largest != null && r.segmente.size >= 2 && sum > 0.0 && largest.w / sum * 100.0 >= SEGMENT_NOTE)
                add(Topic.PRODUCT, "segment", Weight.NOTE, listOf(largest.l.ifBlank { largest.n }, largest.w / sum * 100.0))
        }
        s.text?.let { t ->
            if (t.wettbewerber.isNotEmpty()) add(Topic.PRODUCT, "competitors", Weight.NOTE, listOf(t.wettbewerber.joinToString(", ")))
            else if (t.wettbewerbSatz.isNotBlank()) add(Topic.PRODUCT, "competition", Weight.NOTE, quotes = listOf(t.wettbewerbSatz))
        }

        // Management: who leaves, pay against the stock, own stake
        recent.filter { it.art == AchtK.Art.FUEHRUNG && it.rolle in LEADERS }.maxByOrNull { it.tag }?.let { add(Topic.MANAGEMENT, "leaves." + it.rolle.name, Weight.ALERT, listOf(it.tag)) }
        s.pay?.let { p ->
            val now = p.aktuell
            val before = p.jahre.firstOrNull { it.jahr == now.jahr - 1 }?.ceo?.takeIf { it > 0.0 }
            val pay = now.ceo
            if (pay != null) {
                val change = before?.let { (pay / it - 1.0) * 100.0 }
                val stock = now.rendite
                if (change != null && stock != null) {
                    val alert = change >= PAY_UP && stock <= STOCK_DOWN
                    add(Topic.MANAGEMENT, if (alert) "pay.against" else "pay.both", if (alert) Weight.ALERT else Weight.NOTE, listOf(now.jahr, pay, change, stock))
                } else add(Topic.MANAGEMENT, "pay", Weight.NOTE, listOf(now.jahr, pay))
            }
        }
        s.insiderShare?.takeIf { it > 0.0 && it <= 100.0 }?.let { add(Topic.MANAGEMENT, "stake", Weight.NOTE, listOf(it)) }

        // Contracts: dependence on customers, committed revenue, cancelled agreements
        s.report?.let { r ->
            // Only single customers (k = 1), a group of customers says nothing about the dependence on one; w is the share of revenue (0 to 1)
            val share = r.kunden.filter { it.k == 1 }.maxOfOrNull { it.w }?.let { it * 100.0 }
            if (share != null && share in CUSTOMER_NOTE..100.0) add(Topic.CONTRACTS, "customer", if (share >= CUSTOMER_ALERT) Weight.ALERT else Weight.NOTE, listOf(share))
        }
        s.backlog?.let { b ->
            val change = b.aenderung
            if (change == null) add(Topic.CONTRACTS, "backlog", Weight.NOTE, listOf(b.aktuell.wert))
            else add(Topic.CONTRACTS, "backlog.change", if (change <= BACKLOG_DOWN) Weight.ALERT else Weight.NOTE, listOf(b.aktuell.wert, change))
        }
        recent.filter { it.art == AchtK.Art.KUENDIGUNG }.maxByOrNull { it.tag }?.let { add(Topic.CONTRACTS, "cancelled", Weight.ALERT, listOf(it.tag)) }

        // Risks: the auditor's doubts first, then what is new compared with last year
        s.findings?.let { f ->
            if (f.zweifel) add(Topic.RISKS, "doubt", Weight.ALERT)
            if (f.schwaeche) add(Topic.RISKS, "weakness", Weight.ALERT)
        }
        val compared = s.risks?.takeIf { it.art == RisikoVergleich.Status.OK }
        if (compared != null && compared.neu.isNotEmpty()) add(Topic.RISKS, "new." + countKey(compared.neu.size), Weight.NOTE, listOf(compared.neu.size), compared.neu.take(MAX_QUOTES))
        else {
            if (compared != null) add(Topic.RISKS, "same", Weight.NOTE)
            s.text?.risiken?.takeIf { it.isNotEmpty() }?.let { add(Topic.RISKS, "first", Weight.NOTE, quotes = it.take(MAX_QUOTES)) }
        }
        s.findings?.verfahren?.takeIf { it.isNotEmpty() }?.let { add(Topic.RISKS, "case." + countKey(it.size), Weight.NOTE, listOf(it.size), it.map { v -> v.titel }.take(MAX_QUOTES)) }

        // Within a topic what stands out comes first
        return out.sortedWith(compareBy({ it.topic }, { it.weight }))
    }

    // One, all of them shown, or only the first of many
    private fun countKey(n: Int) = if (n == 1) "1" else if (n <= MAX_QUOTES) "all" else "n"

    private val LEADERS = setOf(AchtK.Rolle.CEO, AchtK.Rolle.CFO, AchtK.Rolle.CEO_CFO)
}

// Topics the reader has ticked off, per security. A newer annual report opens them again: what was checked a year ago is no longer checked.
object OwnChecks {
    // report: filing date of the latest annual report, "" if unknown (then a tick stays valid)
    fun valid(checks: List<OwnCheck>, report: String): Set<ReportReading.Topic> =
        checks.filter { report.isBlank() || it.report.isBlank() || it.report >= report }.mapNotNull { c -> ReportReading.Topic.entries.firstOrNull { it.name == c.topic } }.toSet()

    fun toggle(all: Map<String, List<OwnCheck>>, symbol: String, topic: ReportReading.Topic, on: Boolean, day: String, report: String): Map<String, List<OwnCheck>> {
        val rest = all[symbol].orEmpty().filter { it.topic != topic.name }
        val now = if (on) rest + OwnCheck(topic.name, day, report) else rest
        return if (now.isEmpty()) all - symbol else all + (symbol to now)
    }

    // Two portfolios become one: per topic the later tick applies
    fun merge(a: Map<String, List<OwnCheck>>, b: Map<String, List<OwnCheck>>): Map<String, List<OwnCheck>> =
        (a.keys + b.keys).associateWith { s -> (a[s].orEmpty() + b[s].orEmpty()).groupBy { it.topic }.map { (_, l) -> l.maxBy { it.day } } }
}
