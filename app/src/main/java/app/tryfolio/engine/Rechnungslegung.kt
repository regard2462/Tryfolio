package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

// [0.86] Accounting standard of a company according to the SEC XBRL data: US GAAP (namespace us-gaap) or IFRS (ifrs-full). Decisive
// is the namespace of the figures, not the form, because 20-F and 40-F companies may also report under US GAAP. When comparing
// EBITDA and operating cash flow the difference matters: under IFRS 16 leasing appears as depreciation and interest (EBITDA higher), the
// principal repayment is in financing cash flow (operating cash flow higher). Under US GAAP operating leases are in operating expenses.
object Rechnungslegung {

    enum class Standard { US_GAAP, IFRS, UNBEKANNT }

    const val NAMENSRAUM_US = "us-gaap"
    const val NAMENSRAUM_IFRS = "ifrs-full"

    // Standard by namespace; with both, the one with more concepts counts
    fun standardFromNamespaces(us: Int, ifrs: Int): Standard = when {
        us <= 0 && ifrs <= 0 -> Standard.UNBEKANNT
        ifrs > us -> Standard.IFRS
        us > 0 -> Standard.US_GAAP
        else -> Standard.IFRS
    }

    // From the text of a companyfacts file: number of concepts per namespace
    fun statementsFromFacts(text: String): Standard {
        val facts = runCatching { (Json.parseToJsonElement(text) as? JsonObject)?.get("facts") as? JsonObject }.getOrNull() ?: return Standard.UNBEKANNT
        fun n(k: String) = (facts[k] as? JsonObject)?.size ?: 0
        return standardFromNamespaces(n(NAMENSRAUM_US), n(NAMENSRAUM_IFRS))
    }

    // The standard cannot be read from a company's filing list alone. Two small fetches (companyconcept for total
    // assets) are enough: response present in the respective namespace.
    fun standardFromProbes(usDa: Boolean, ifrsDa: Boolean): Standard = standardFromNamespaces(if (usDa) 1 else 0, if (ifrsDa) 1 else 0)

    // Values from different standards stand side by side: then the comparison needs the note
    fun isMixedStandards(standards: Collection<Standard>): Boolean = Standard.US_GAAP in standards && Standard.IFRS in standards
}
