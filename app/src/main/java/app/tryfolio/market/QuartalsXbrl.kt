package app.tryfolio.market

import kotlinx.serialization.Serializable
import kotlin.math.abs
import app.tryfolio.engine.findAllSparingly

// [0.88] Segment revenues and operating metrics of the latest quarterly report (10-Q) from the SEC's XBRL instance. The instance
// (file "..._htm.xml" in the submission folder) is read as text and evaluated with own patterns; contexts with axes
// that have nothing to do with segments do not count. Nothing is estimated: segments appear only if their sum is 90 to
// 110 percent of consolidated revenue. Pure computation on the text, without network.
object QuartalsXbrl {
    const val FORMAT = 2
    const val MAX_BYTES = 12_000_000L

    // n: label, w: value in the quarter, v: value in the prior-year quarter (for balance figures at the prior-year reference date), null without
    @Serializable
    class Posten(val n: String, val w: Double, val v: Double? = null)

    // art: 0 segments, 1 regions. periode: "Q3" (empty if the report names none)
    @Serializable
    class Auswertung(
        val form: String = "",
        val stichtag: String = "",
        val periode: String = "",
        val jahr: Int = 0,
        val waehrung: String = "",
        val umsatz: Double? = null,
        val umsatzVorjahr: Double? = null,
        // [08.12.] Revenue since the start of the fiscal year up to the reporting date (in the third quarter the nine months) and in the prior year: from this
        // the fourth quarter can be derived, which only the annual report (10-K) states (difference to annual revenue)
        val umsatzYtd: Double? = null,
        val umsatzYtdVorjahr: Double? = null,
        val art: Int = 0,
        val segmente: List<Posten> = emptyList(),
        val kennzahlen: List<Posten> = emptyList(),
        val format: Int = FORMAT,
    )

    private val UMSATZ = listOf(
        "Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax",
        "SalesRevenueNet", "Revenue",
    )
    private val SEGMENT_ACHSEN = setOf("StatementBusinessSegmentsAxis", "SegmentsAxis")
    private val REGION_ACHSEN = setOf("StatementGeographicalAxis", "GeographicalAreasAxis")
    private const val PRODUKT_ACHSE = "ProductOrServiceAxis"
    private const val KONS_ACHSE = "ConsolidationItemsAxis"

    // Operating metrics: terms in the name of the element (lowercase), in the order of their rank; exclusions first
    private val BETRIEB = listOf(
        "subscriber", "membership", "paidmember", "members", "activeuser", "monthlyactive", "dailyactive", "activecustomer",
        "customeraccount", "stores", "warehouses", "restaurants", "branches", "locations", "clubs", "hotels", "properties", "vehicles",
    )
    private val NICHT_BETRIEB = listOf(
        "concentration", "percentage", "ratio", "segments", "major", "lawsuit", "claim", "plaintiff", "subsidiar", "employee", "shares",
        "taxjurisdiction", "countries", "states", "closure", "restructuring", "acquired", "disposed", "sold",
    )
    private val EINHEIT_NEUTRAL = setOf("pure", "number", "shares", "count", "units", "unit", "item", "items")

    private class Einheit(val masse: List<String>) {
        val waehrung: String? get() = masse.singleOrNull()?.takeIf { it.startsWith("iso4217:") }?.substringAfter(':')
    }

    // von and bis in days since 1970; for reference dates von equals bis
    private class Kontext(val von: Long, val bis: Long, val achsen: Map<String, String>, val fremd: Boolean) {
        val dauer: Long get() = bis - von
    }

    private val DEI = Regex("<dei:(DocumentType|DocumentPeriodEndDate|DocumentFiscalPeriodFocus|DocumentFiscalYearFocus)\\b[^>]*>\\s*([^<]*?)\\s*</dei:\\1>")
    private val EINHEIT = Regex("<(?:\\w+:)?unit\\b[^>]*\\bid=\"([^\"]+)\"[^>]*>(.*?)</(?:\\w+:)?unit>", RegexOption.DOT_MATCHES_ALL)
    private val MASS = Regex("<(?:\\w+:)?measure>\\s*([^<\\s]+)\\s*<")
    private val KONTEXT = Regex("<(?:\\w+:)?context\\b[^>]*\\bid=\"([^\"]+)\"[^>]*>(.*?)</(?:\\w+:)?context>", RegexOption.DOT_MATCHES_ALL)
    private val ZEIT = Regex("<(?:\\w+:)?(startDate|endDate|instant)>\\s*([^<\\s]+)\\s*<")
    private val GLIED = Regex("<(?:\\w+:)?explicitMember\\b[^>]*dimension=\"([^\"]+)\"[^>]*>\\s*([^<\\s]+)\\s*<")
    private val FAKT = Regex("<([A-Za-z][\\w.\\-]*):([A-Za-z][\\w.\\-]*)\\b([^>]*?\\bcontextRef=\"([^\"]+)\"[^>]*?)>([^<]*)</\\1:\\2>")
    private val EINHEIT_REF = Regex("\\bunitRef=\"([^\"]+)\"")

    private fun localTagName(s: String) = s.substringAfter(':')

    private enum class Zeit { JETZT, VORJAHR }

    // Assignment of a period to the quarter of the report (t: reporting date in days)
    private fun periodTypeOf(k: Kontext, t: Long): Zeit? {
        val bestand = k.von == k.bis
        if (!bestand && k.dauer !in 70..110) return null
        return when {
            abs(k.bis - t) <= 3 -> Zeit.JETZT
            abs(k.bis - (t - 364)) <= 10 -> Zeit.VORJAHR
            else -> null
        }
    }

    fun evaluate(xml: String): Auswertung? {
        val dei = HashMap<String, String>()
        DEI.findAllSparingly(xml).forEach { dei[it.groupValues[1]] = it.groupValues[2] }
        val form = dei["DocumentType"].orEmpty()
        if (!form.startsWith("10-Q")) return null
        val stichtag = dei["DocumentPeriodEndDate"].orEmpty()
        val t = Xbrl.daysOf(stichtag)
        if (t < 0) return null

        val einheiten = HashMap<String, Einheit>()
        EINHEIT.findAllSparingly(xml).forEach { m -> einheiten[m.groupValues[1]] = Einheit(MASS.findAllSparingly(m.groupValues[2]).map { it.groupValues[1] }.toList()) }

        val kontexte = HashMap<String, Kontext>()
        KONTEXT.findAllSparingly(xml).forEach { m ->
            val zeiten = ZEIT.findAll(m.groupValues[2]).associate { it.groupValues[1] to Xbrl.daysOf(it.groupValues[2]) }
            val inst = zeiten["instant"]
            val von = inst ?: zeiten["startDate"] ?: return@forEach
            val bis = inst ?: zeiten["endDate"] ?: return@forEach
            if (von < 0 || bis < 0) return@forEach
            val achsen = GLIED.findAll(m.groupValues[2]).associate { localTagName(it.groupValues[1]) to localTagName(it.groupValues[2]) }
            kontexte[m.groupValues[1]] = Kontext(von, bis, achsen, m.groupValues[2].contains("typedMember"))
        }

        class F(val name: String, val ctx: Kontext, val zeit: Zeit, val wert: Double, val einheit: String?)
        val fakten = ArrayList<F>()
        // Revenue since the start of the year (duration 6 to 9 months) without axis: per rank of the element the first value, now and in the prior year
        val ytd = HashMap<Pair<String, Zeit>, Double>()
        FAKT.findAllSparingly(xml).forEach { m ->
            if (m.groupValues[3].contains("nil=")) return@forEach
            val k = kontexte[m.groupValues[4]] ?: return@forEach
            if (k.fremd) return@forEach
            if (k.von != k.bis && k.dauer in 170..290 && k.achsen.isEmpty() && m.groupValues[2] in UMSATZ) {
                val z = when {
                    abs(k.bis - t) <= 3 -> Zeit.JETZT
                    abs(k.bis - (t - 364)) <= 10 -> Zeit.VORJAHR
                    else -> null
                }
                val w = m.groupValues[5].trim().toDoubleOrNull()
                if (z != null && w != null) ytd.putIfAbsent(m.groupValues[2] to z, w)
                return@forEach
            }
            val z = periodTypeOf(k, t) ?: return@forEach
            val w = m.groupValues[5].trim().toDoubleOrNull() ?: return@forEach
            fakten += F(m.groupValues[2], k, z, w, EINHEIT_REF.find(m.groupValues[3])?.groupValues?.get(1))
        }

        // Revenue of the group (without axis), by rank of the element names
        fun overallOf(z: Zeit): Double? {
            for (n in UMSATZ) fakten.firstOrNull { it.name == n && it.ctx.achsen.isEmpty() && it.zeit == z && it.ctx.von != it.ctx.bis }?.let { return it.wert }
            return null
        }
        val umsatz = overallOf(Zeit.JETZT)
        val umsatzVorjahr = overallOf(Zeit.VORJAHR)
        val waehrung = fakten.firstOrNull { it.name in UMSATZ && it.einheit != null }?.einheit?.let { einheiten[it]?.waehrung }.orEmpty()
        fun ytdRevenue(z: Zeit): Double? = UMSATZ.firstNotNullOfOrNull { ytd[it to z] }
        val umsatzYtd = ytdRevenue(Zeit.JETZT)
        val umsatzYtdVorjahr = ytdRevenue(Zeit.VORJAHR)

        // Members of a group: schluessel -> member, achsenWahl decides whether a context belongs to the group
        fun groupFor(gehoert: (Map<String, String>) -> Pair<String, String>?): Map<String, List<Posten>> {
            val je = HashMap<String, MutableMap<String, Array<Double?>>>()
            for (rang in UMSATZ) for (f in fakten) {
                if (f.name != rang || f.ctx.von == f.ctx.bis) continue
                val (teil, glied) = gehoert(f.ctx.achsen) ?: continue
                val m = je.getOrPut(teil) { LinkedHashMap() }.getOrPut(glied) { arrayOfNulls(2) }
                val i = if (f.zeit == Zeit.JETZT) 0 else 1
                if (m[i] == null) m[i] = f.wert
            }
            return je.mapValues { (_, gl) -> gl.map { (g, w) -> Posten(g, w[0] ?: Double.NaN, w[1]) }.filter { !it.w.isNaN() } }
        }

        fun isExcludedTerm(glied: String): Boolean {
            val k = glied.lowercase()
            return k.contains("elimination") || k.contains("reconcil") || k.contains("intersegment") || k.contains("total") ||
                k.startsWith("consolidated") || k == "allsegmentsmember"
        }

        fun fittingOnes(kand: List<Posten>): List<Posten>? {
            val brauchbar = kand.filter { it.w > 0.0 && !isExcludedTerm(it.n) }
            if (brauchbar.size < 2 || umsatz == null || umsatz <= 0.0) return null
            val summe = brauchbar.sumOf { it.w }
            if (summe < 0.9 * umsatz || summe > 1.1 * umsatz) return null
            return brauchbar.sortedByDescending { it.w }.take(8).map { Posten(name(it.n), it.w, it.v) }
        }

        var art = 0
        var segmente: List<Posten> = emptyList()
        groupFor { a ->
            val s = a.keys.firstOrNull { it in SEGMENT_ACHSEN } ?: return@groupFor null
            val fremd = a.keys.any { it != s && !(it == KONS_ACHSE && a[it]?.lowercase()?.contains("operatingsegments") == true) }
            if (fremd) null else "" to a.getValue(s)
        }[""]?.let { fittingOnes(it) }?.let { segmente = it }
        if (segmente.isEmpty()) {
            val regionen = groupFor { a ->
                val r = a.keys.firstOrNull { it in REGION_ACHSEN } ?: return@groupFor null
                if (a.keys.any { it != r && it != PRODUKT_ACHSE }) null else (a[PRODUKT_ACHSE] ?: "") to a.getValue(r)
            }
            // A group without product axis first, otherwise the product group whose sum fits the consolidated revenue
            for ((_, kand) in regionen.entries.sortedBy { it.key.isNotEmpty() }) {
                fittingOnes(kand)?.let { segmente = it; art = 1 }
                if (segmente.isNotEmpty()) break
            }
        }

        // Operating metrics: counts without currency, without axis, in the quarter or at the reporting date
        val kennzahlen = ArrayList<Pair<Int, Posten>>()
        val gesehen = HashSet<String>()
        for (f in fakten.filter { it.ctx.achsen.isEmpty() && it.zeit == Zeit.JETZT }) {
            val e = einheiten[f.einheit ?: continue] ?: continue
            if (e.waehrung != null || e.masse.size != 1) continue
            val mass = localTagName(e.masse[0]).lowercase()
            if (mass == "pure" || mass == "shares") continue
            val klein = f.name.lowercase()
            if (klein.any { it.isDigit() } || NICHT_BETRIEB.any { klein.contains(it) }) continue
            val rang = BETRIEB.indexOfFirst { klein.contains(it) }
            if (rang < 0 || f.wert <= 0.0) continue
            val bez = displayLabel(f.name, e.masse[0])
            if (!gesehen.add(bez)) continue
            val vorjahr = fakten.firstOrNull { it.name == f.name && it.ctx.achsen.isEmpty() && it.zeit == Zeit.VORJAHR && it.einheit == f.einheit }?.wert
            kennzahlen += rang to Posten(bez, f.wert, vorjahr)
        }
        val betrieb = kennzahlen.sortedBy { it.first }.map { it.second }.take(4)

        if (segmente.isEmpty() && betrieb.isEmpty()) return Auswertung(form, stichtag, dei["DocumentFiscalPeriodFocus"].orEmpty(), dei["DocumentFiscalYearFocus"]?.toIntOrNull() ?: 0, waehrung, umsatz, umsatzVorjahr, umsatzYtd, umsatzYtdVorjahr)
        return Auswertung(
            form, stichtag, dei["DocumentFiscalPeriodFocus"].orEmpty(), dei["DocumentFiscalYearFocus"]?.toIntOrNull() ?: 0,
            waehrung, umsatz, umsatzVorjahr, umsatzYtd, umsatzYtdVorjahr, art, segmente, betrieb,
        )
    }

    // Label from the name of the member: "NorthAmericaSegmentMember" becomes "North America"
    internal fun name(glied: String): String {
        val k = glied.removeSuffix("Member").removeSuffix("Segments").removeSuffix("Segment").ifBlank { glied.removeSuffix("Member") }
        return Xbrl.wordList(k).ifBlank { glied }
    }

    // Own unit of measure of the report (cost:warehouse becomes "Warehouses"), otherwise the name of the element without "NumberOf"
    internal fun displayLabel(element: String, mass: String): String {
        val einheit = localTagName(mass)
        val praefix = mass.substringBefore(':', "")
        if (praefix.isNotEmpty() && praefix != "xbrli" && einheit.length >= 4 && einheit.all { it.isLetter() } && einheit.lowercase() !in EINHEIT_NEUTRAL) {
            val w = Xbrl.wordList(einheit).replaceFirstChar { it.uppercase() }
            return if (w.endsWith("s")) w else w + "s"
        }
        return Xbrl.wordList(element.removePrefix("NumberOf"))
    }

    // Latest quarterly report (10-Q with XBRL) from the list of recent submissions: number, date received, reporting date
    class Bericht(val acc: String, val eingang: String, val stichtag: String)

    fun latestPeriodicReport(submissions: String): Bericht? = runCatching {
        val r = kotlinx.serialization.json.Json.parseToJsonElement(submissions)
        val recent = (r as kotlinx.serialization.json.JsonObject)["filings"]
            ?.let { it as kotlinx.serialization.json.JsonObject }?.get("recent") as kotlinx.serialization.json.JsonObject
        fun columnOf(k: String) = (recent[k] as? kotlinx.serialization.json.JsonArray)?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty() }.orEmpty()
        val formen = columnOf("form"); val nummern = columnOf("accessionNumber"); val tage = columnOf("filingDate")
        val stichtage = columnOf("reportDate"); val xbrl = columnOf("isXBRL")
        formen.indices.filter { formen[it] == "10-Q" && xbrl.getOrNull(it).let { x -> x == null || x == "1" } }
            .maxByOrNull { tage.getOrNull(it).orEmpty() }
            ?.let { i -> Bericht(nummern.getOrNull(i) ?: return null, tage.getOrNull(i).orEmpty(), stichtage.getOrNull(i).orEmpty()) }
    }.getOrNull()
}
