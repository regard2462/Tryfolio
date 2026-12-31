package app.tryfolio.market

import java.io.InputStream
import kotlin.math.abs

// Revenue by segment, region and major customer from the XBRL instance of an annual report (10-K, 20-F, 40-F). The instance
// is read as a stream: only contexts with known axes and the revenue and concentration items stay in memory.
// The contexts carry axis members that each company names itself; the label is made readable from the member name.
object Xbrl {
    // The report is larger than allowed (the decompressed bytes are counted)
    class ZuGross : RuntimeException("Bericht zu gross")

    // achsen: local axis name to member (with namespace prefix); von empty for reference dates
    class Kontext(val achsen: Map<String, String>, val von: String, val bis: String)

    class Fakt(val name: String, val ctx: String, val wert: Double, val einheit: String = "")

    class Roh(val kontexte: Map<String, Kontext>, val fakten: List<Fakt>, val dei: Map<String, String>, val einheiten: Map<String, String> = emptyMap())

    // Result of reading as a stream: raw data or exceeding the limit
    sealed class Gelesen {
        class Ok(val roh: Roh) : Gelesen()
        object Gross : Gelesen()
    }

    fun readWithLimit(ein: InputStream, max: Long): Gelesen = try { Gelesen.Ok(readFrom(ein, max)) } catch (_: ZuGross) { Gelesen.Gross }

    private const val SEGMENT = "StatementBusinessSegmentsAxis"
    private const val SEGMENT_IFRS = "SegmentsAxis"
    private const val REGION = "StatementGeographicalAxis"
    private const val REGION_IFRS = "GeographicalAreasAxis"
    private const val KUNDEN = "MajorCustomersAxis"
    private const val BENCHMARK = "ConcentrationRiskByBenchmarkAxis"
    private const val ART = "ConcentrationRiskByTypeAxis"
    private val SEGMENT_ACHSEN = setOf(SEGMENT, SEGMENT_IFRS)
    private val REGION_ACHSEN = setOf(REGION, REGION_IFRS)
    private val KONS_ACHSEN = setOf("ConsolidationItemsAxis", "SegmentConsolidationItemsAxis")
    private val ACHSEN = SEGMENT_ACHSEN + REGION_ACHSEN + KONS_ACHSEN + setOf(KUNDEN, BENCHMARK, ART)
    private val UMSATZ = setOf(
        "Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax",
        "SalesRevenueNet", "Revenue",
    )
    // [0.83] Operating profit (group without an axis, segments with segment axis); the names are ordered by rank
    private val GEWINN_NAMEN = listOf("OperatingIncomeLoss", "SegmentReportingInformationOperatingIncomeLoss", "ProfitLossFromOperatingActivities")
    private val GEWINN = GEWINN_NAMEN.toSet()
    private const val KONZENTRATION = "ConcentrationRiskPercentage"
    private val DEI = setOf("DocumentPeriodEndDate", "DocumentFiscalYearFocus", "DocumentType")

    // ------------------------------------------------------------ Reading as a stream

    private class Quelle(private val ein: InputStream, private val max: Long) {
        private val puffer = ByteArray(65_536)
        private var pos = 0
        private var len = 0
        private var summe = 0L

        fun lies(): Int {
            if (pos >= len) {
                len = ein.read(puffer, 0, puffer.size)
                pos = 0
                if (len <= 0) { len = 0; return -1 }
                summe += len
                if (summe > max) throw ZuGross()
            }
            return puffer[pos++].toInt() and 0xFF
        }
    }

    private class Bytes {
        var a = ByteArray(256)
        var n = 0
        fun add(b: Int) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = b.toByte()
        }
        fun text(): String = a.decodeToString(0, n)
    }

    private fun attr(s: String, name: String): String {
        var i = s.indexOf(name)
        while (i >= 0) {
            val vor = if (i == 0) ' ' else s[i - 1]
            var j = i + name.length
            if (vor <= ' ') {
                while (j < s.length && s[j] == ' ') j++
                if (j < s.length && s[j] == '=') {
                    j++
                    while (j < s.length && s[j] == ' ') j++
                    if (j < s.length && (s[j] == '"' || s[j] == '\'')) {
                        val e = s.indexOf(s[j], j + 1)
                        if (e > 0) return s.substring(j + 1, e)
                    }
                }
            }
            i = s.indexOf(name, i + 1)
        }
        return ""
    }

    private fun localTagName(s: String): String = s.substringAfter(':')

    fun readFrom(ein: InputStream, max: Long): Roh {
        val q = Quelle(ein, max)
        val tag = Bytes()
        val text = Bytes()
        val kontexte = HashMap<String, Kontext>()
        val fakten = ArrayList<Fakt>()
        val dei = HashMap<String, String>()
        val einheiten = HashMap<String, String>()
        var inEinheit = false
        var einheitId = ""
        var faktEinheit = ""
        var inKontext = false
        var kId = ""
        var kAchsen = HashMap<String, String>()
        var kFremd = false
        var kVon = ""
        var kBis = ""
        var kStichtag = ""
        // 0 nothing, 1 axis member, 2 start, 3 end, 4 reference date, 5 fact, 6 document information, 7 unit of measure
        var erfasse = 0
        var dimension = ""
        var faktName = ""
        var faktKontext = ""
        var deiName = ""
        var c = q.lies()
        while (c >= 0) {
            if (c != '<'.code) {
                if (erfasse != 0 && text.n < 2048) text.add(c)
                c = q.lies()
                continue
            }
            tag.n = 0
            var anf = 0
            while (true) {
                c = q.lies()
                if (c < 0) break
                if (anf != 0) { tag.add(c); if (c == anf) anf = 0 }
                else if (c == '"'.code || c == '\''.code) { anf = c; tag.add(c) }
                else if (c == '>'.code) break
                else tag.add(c)
            }
            if (c < 0) break
            c = q.lies()
            if (tag.n == 0) continue
            val b0 = tag.a[0].toInt()
            if (b0 == '?'.code || b0 == '!'.code) continue
            if (b0 == '/'.code) {
                val name = localTagName(tag.text().substring(1).trim())
                when (erfasse) {
                    1 -> if (dimension.isNotEmpty()) kAchsen[localTagName(dimension)] = text.text().trim()
                    2 -> kVon = text.text().trim()
                    3 -> kBis = text.text().trim()
                    4 -> kStichtag = text.text().trim()
                    5 -> text.text().trim().toDoubleOrNull()?.let { fakten += Fakt(faktName, faktKontext, it, faktEinheit) }
                    6 -> dei[deiName] = text.text().trim()
                    7 -> if (inEinheit) text.text().trim().takeIf { it.startsWith("iso4217:") }?.let { einheiten.getOrPut(einheitId) { it.substringAfter(':') } }
                }
                erfasse = 0
                if (name == "unit") inEinheit = false
                if (inKontext && name == "context") {
                    inKontext = false
                    if (!kFremd && kAchsen.keys.all { it in ACHSEN }) {
                        val bis = if (kStichtag.isNotEmpty()) kStichtag else kBis
                        if (bis.isNotEmpty()) kontexte[kId] = Kontext(kAchsen, if (kStichtag.isNotEmpty()) "" else kVon, bis)
                    }
                }
                continue
            }
            val s = tag.text()
            var e = 0
            while (e < s.length && s[e] > ' ' && s[e] != '/') e++
            val voll = s.substring(0, e)
            val selbst = s.endsWith("/")
            val ln = localTagName(voll)
            if (!inKontext) {
                if (selbst) continue
                if (ln == "unit") {
                    inEinheit = true; einheitId = attr(s, "id")
                } else if (ln == "measure" && inEinheit) {
                    erfasse = 7; text.n = 0
                } else if (ln == "context") {
                    inKontext = true
                    kId = attr(s, "id")
                    kAchsen = HashMap(); kFremd = false; kVon = ""; kBis = ""; kStichtag = ""
                } else {
                    val prefix = if (voll.contains(':')) voll.substringBefore(':') else ""
                    if (prefix == "dei" && ln in DEI) {
                        erfasse = 6; deiName = ln; text.n = 0
                    } else if ((prefix == "us-gaap" || prefix == "ifrs-full") && (ln in UMSATZ || ln in GEWINN || ln.startsWith(KONZENTRATION))) {
                        if (!s.contains("nil=\"true\"") && !s.contains("nil='true'")) {
                            erfasse = 5; faktName = ln; faktKontext = attr(s, "contextRef"); faktEinheit = attr(s, "unitRef"); text.n = 0
                        }
                    }
                }
            } else when (ln) {
                "explicitMember" -> if (!selbst) { erfasse = 1; dimension = attr(s, "dimension"); text.n = 0 }
                "typedMember" -> kFremd = true
                "startDate" -> if (!selbst) { erfasse = 2; text.n = 0 }
                "endDate" -> if (!selbst) { erfasse = 3; text.n = 0 }
                "instant" -> if (!selbst) { erfasse = 4; text.n = 0 }
            }
        }
        return Roh(kontexte, fakten, dei, einheiten)
    }

    // ------------------------------------------------------------ Evaluating

    // Days since 1970 from JJJJ-MM-TT; -1 for an unreadable value (without java.time)
    internal fun daysOf(iso: String): Long {
        val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})").find(iso) ?: return -1
        val (y0, mo, d) = m.destructured.let { Triple(it.component1().toInt(), it.component2().toInt(), it.component3().toInt()) }
        val y = if (mo <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (if (mo > 2) mo - 3 else mo + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }

    private fun isAnnualPeriod(k: Kontext, stichtag: String): Boolean {
        if (k.von.isEmpty() || k.bis != stichtag) return false
        val t = daysOf(k.bis) - daysOf(k.von)
        return t in 340..380
    }

    private fun fractionWord(s: String): String = when (s.lowercase()) {
        "one" -> "1"; "two" -> "2"; "three" -> "3"; "four" -> "4"; "five" -> "5"; "six" -> "6"; "seven" -> "7"; "eight" -> "8"
        "nine" -> "9"; "ten" -> "10"; else -> s.uppercase()
    }

    // Split CamelCase into words: „ProductivityAndBusinessProcesses“ to „Productivity And Business Processes“
    internal fun wordList(s: String): String {
        val sb = StringBuilder()
        for (i in s.indices) {
            val ch = s[i]
            if (i > 0) {
                val vor = s[i - 1]
                val danach = s.getOrNull(i + 1)
                val bruch = (vor.isLowerCase() || vor.isDigit()) && ch.isUpperCase() ||
                    vor.isUpperCase() && ch.isUpperCase() && danach != null && danach.isLowerCase()
                if (bruch) sb.append(' ')
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    private fun coreOf(glied: String): String = localTagName(glied).removeSuffix("Member")

    // Type of row: 0 name, 1 customer (nr: A, 1 ...), 2 customer group (nr: count), 3 country (l: code), 4 home country, 5 outside the USA
    private fun itemOf(glied: String, wert: Double, kunde: Boolean): SecBericht.Posten {
        val k = coreOf(glied)
        val klein = k.lowercase()
        if (kunde) {
            Regex("^(?:Major)?Customer([A-Z]|\\d+|One|Two|Three|Four|Five|Six|Seven|Eight|Nine|Ten)$").find(k)?.let {
                return SecBericht.Posten(wordList(k), wert, k = 1, nr = fractionWord(it.groupValues[1]))
            }
            Regex("^(One|Two|Three|Four|Five|Six|Seven|Eight|Nine|Ten|\\d+)(?:Largest|Major|Significant)?Customers$").find(k)?.let {
                return SecBericht.Posten(wordList(k), wert, k = 2, nr = fractionWord(it.groupValues[1]))
            }
            return SecBericht.Posten(wordList(k), wert)
        }
        if (Regex("^[A-Z]{2}$").matches(k)) return SecBericht.Posten(k, wert, l = k, k = 3)
        if (klein == "countryofdomicile" || klein == "domestic" || klein == "domesticcountry") return SecBericht.Posten(wordList(k), wert, k = 4)
        if (klein == "nonus" || klein == "nonunitedstates" || klein == "foreigncountries") return SecBericht.Posten(wordList(k), wert, k = 5)
        val name = wordList(k.removeSuffix("Segments").removeSuffix("Segment")).ifBlank { wordList(k) }
        return SecBericht.Posten(name, wert)
    }

    // Members that should not be a row of their own: totals, eliminations, reconciliations, headquarters without revenue
    private fun isExcludedTerm(glied: String, wert: Double): Boolean {
        val k = coreOf(glied).lowercase()
        if (wert <= 0.0) return true
        if (k.contains("elimination") || k.contains("reconcil") || k.contains("intersegment")) return true
        if (k.contains("total") || k.startsWith("consolidated") || k == "allsegments") return true
        return false
    }

    private fun isOperatingMember(glied: String): Boolean {
        val k = coreOf(glied).lowercase()
        return k.contains("operatingsegment") || k.contains("reportablesegment")
    }

    private fun isAggregateOf(m: Pair<String, Double>, rest: List<Pair<String, Double>>): Boolean {
        val andere = rest.filter { it !== m }.map { it.second }
        val n = andere.size
        if (n < 2) return false
        val tol = maxOf(m.second * 0.002, 1.0)
        for (maske in 1 until (1 shl n)) {
            if (maske.countOneBits() < 2) continue
            var s = 0.0
            for (i in 0 until n) if ((maske shr i) and 1 == 1) s += andere[i]
            if (abs(s - m.second) <= tol) return true
        }
        return false
    }

    // Members of a group: totals and eliminations removed, umbrella terms (members that are the sum of others) removed, sum between
    // 90 and 110 % of total revenue. Null if that does not work out.
    private fun tidyUp(roh: Map<String, Double>, gesamt: Double): List<Pair<String, Double>>? {
        var w = roh.filter { !isExcludedTerm(it.key, it.value) }.toList().sortedByDescending { it.second }
        if (w.isEmpty()) return null
        while (w.sumOf { it.second } > 1.1 * gesamt) {
            if (w.size > 16) return null
            val oberbegriff = w.firstOrNull { isAggregateOf(it, w) } ?: return null
            w = w.filter { it !== oberbegriff }
        }
        val s = w.sumOf { it.second }
        return if (s >= 0.9 * gesamt && s <= 1.1 * gesamt) w else null
    }

    // One group: items, status (0 present, 1 not unambiguous, 2 not reported), plus the absolute value per member
    private class GruppeErgebnis(val posten: List<SecBericht.Posten>, val status: Int, val absolut: List<Pair<String, Double>>)

    private fun groupFor(einfach: Map<String, Double>, kreuz: Map<String, Double>, gesamt: Double): GruppeErgebnis {
        if (einfach.isEmpty() && kreuz.isEmpty()) return GruppeErgebnis(emptyList(), 2, emptyList())
        for (m in listOf(einfach, kreuz)) {
            if (m.isEmpty()) continue
            val w = tidyUp(m, gesamt) ?: continue
            val summe = w.sumOf { it.second }
            return GruppeErgebnis(w.map { itemOf(it.first, it.second / summe, false) }, 0, w)
        }
        return GruppeErgebnis(emptyList(), 1, emptyList())
    }

    // [0.83] Headquarters members that do not get a row of their own with margin: their profit is in "nicht zugeordnet"
    private fun isCentralMember(glied: String): Boolean {
        val k = coreOf(glied).lowercase()
        return k.contains("corporate") || k.contains("unallocated") || k.contains("nonsegment") || k.contains("reconcil") || k.contains("elimination")
    }

    // [0.83] Profit per segment: every segment of the revenue group (without headquarters) needs a profit, otherwise the whole
    // breakdown is omitted (a missing segment would let its profit appear as "nicht zugeordnet"). Loss segments stay.
    private fun segmentProfits(umsatz: GruppeErgebnis, gewinnJe: Map<String, Double>): List<SecBericht.SegGewinn> {
        if (umsatz.status != 0) return emptyList()
        val echte = umsatz.absolut.filter { !isCentralMember(it.first) }
        if (echte.isEmpty() || echte.any { it.first !in gewinnJe }) return emptyList()
        return echte.map { SecBericht.SegGewinn(itemOf(it.first, 0.0, false).n, it.second, gewinnJe.getValue(it.first)) }
    }

    private fun customerLinks(roh: Roh, stichtag: String, gesamt: Double): List<SecBericht.Posten> {
        val erlaubt = setOf(KUNDEN, BENCHMARK, ART)
        val anteile = HashMap<String, Double>()
        for (f in roh.fakten) {
            if (!f.name.startsWith(KONZENTRATION)) continue
            val k = roh.kontexte[f.ctx] ?: continue
            if (!isAnnualPeriod(k, stichtag) || KUNDEN !in k.achsen || !k.achsen.keys.all { it in erlaubt }) continue
            val b = k.achsen[BENCHMARK]?.let { coreOf(it).lowercase() } ?: continue
            if ((!b.contains("revenue") && !b.contains("sales")) || b.contains("receivable")) continue
            if (k.achsen[ART]?.let { coreOf(it).lowercase().contains("customer") } == false) continue
            val v = if (f.wert > 1.0) f.wert / 100.0 else f.wert
            if (v <= 0.0 || v > 1.0) continue
            val g = k.achsen.getValue(KUNDEN)
            anteile[g] = maxOf(anteile[g] ?: 0.0, v)
        }
        if (anteile.isEmpty() && gesamt > 0) {
            for (f in roh.fakten) {
                if (f.name !in UMSATZ) continue
                val k = roh.kontexte[f.ctx] ?: continue
                if (!isAnnualPeriod(k, stichtag) || KUNDEN !in k.achsen || !k.achsen.keys.all { it in erlaubt }) continue
                val v = f.wert / gesamt
                if (v <= 0.0 || v > 1.0) continue
                val g = k.achsen.getValue(KUNDEN)
                anteile[g] = maxOf(anteile[g] ?: 0.0, v)
            }
        }
        if (anteile.isEmpty() || anteile.values.sum() > 1.05) return emptyList()
        return anteile.entries.sortedByDescending { it.value }.map { itemOf(it.key, it.value, true) }
    }

    // Evaluation of the raw data; null if neither reference date nor total revenue can be found. The value of an item is, for
    // segments and regions, the share of the group's sum, for major customers the share of revenue.
    fun evaluate(roh: Roh): SecBericht.Auswertung? {
        val stichtag = roh.dei["DocumentPeriodEndDate"]?.let { Regex("\\d{4}-\\d{2}-\\d{2}").find(it)?.value }
            ?: roh.fakten.mapNotNull { f -> roh.kontexte[f.ctx]?.takeIf { f.name in UMSATZ && it.achsen.isEmpty() && it.von.isNotEmpty() && daysOf(it.bis) - daysOf(it.von) in 340..380 }?.bis }.maxOrNull()
            ?: return null
        val umsatz = roh.fakten.filter { it.name in UMSATZ }.mapNotNull { f ->
            val k = roh.kontexte[f.ctx] ?: return@mapNotNull null
            if (isAnnualPeriod(k, stichtag)) k to f.wert else null
        }
        val gesamt = umsatz.filter { it.first.achsen.isEmpty() }.maxOfOrNull { it.second } ?: return null
        if (gesamt <= 0.0) return null

        // Single-axis: exactly one axis of the group, alongside only members of the operating segments. Cross: sum over the other
        // axis (segment times region), including the eliminations per segment.
        fun collectAll(achsen: Set<String>, andere: Set<String>): Pair<Map<String, Double>, Map<String, Double>> {
            val einfach = HashMap<String, Double>()
            val kreuz = HashMap<String, Double>()
            for ((k, w) in umsatz) {
                val a = k.achsen.keys.filter { it in achsen }
                if (a.size != 1) continue
                val glied = k.achsen.getValue(a[0])
                val rest = k.achsen.filterKeys { it != a[0] }
                if (rest.isEmpty() || rest.all { it.key in KONS_ACHSEN && isOperatingMember(it.value) }) {
                    einfach[glied] = maxOf(einfach[glied] ?: Double.NEGATIVE_INFINITY, w)
                } else if (rest.keys.all { it in andere || it in KONS_ACHSEN }) {
                    kreuz[glied] = (kreuz[glied] ?: 0.0) + w
                }
            }
            return einfach to kreuz
        }
        val (segEin, segKreuz) = collectAll(SEGMENT_ACHSEN, REGION_ACHSEN)
        val (regEin, regKreuz) = collectAll(REGION_ACHSEN, SEGMENT_ACHSEN)
        val segGruppe = groupFor(segEin, segKreuz, gesamt)
        val regGruppe = groupFor(regEin, regKreuz, gesamt)
        val seg = segGruppe.posten; val segStatus = segGruppe.status
        val reg = regGruppe.posten; val regStatus = regGruppe.status
        // [0.83] Operating profit: group without an axis, segments single-axis as for revenue (only members of the segment axis)
        val gewinnFakten = roh.fakten.filter { it.name in GEWINN }.mapNotNull { f ->
            val k = roh.kontexte[f.ctx] ?: return@mapNotNull null
            if (isAnnualPeriod(k, stichtag)) Triple(f.name, k, f) else null
        }
        var gewinnGesamt: Double? = null
        var gewinnEinheit = ""
        var segGewinne = emptyList<SecBericht.SegGewinn>()
        for (name in GEWINN_NAMEN) {
            val a = gewinnFakten.filter { it.first == name }
            if (a.isEmpty()) continue
            val konzern = a.firstOrNull { it.second.achsen.isEmpty() }?.third
            val je = HashMap<String, Double>()
            for ((_, k, f) in a) {
                val ach = k.achsen.keys.filter { it in SEGMENT_ACHSEN }
                if (ach.size != 1) continue
                val rest = k.achsen.filterKeys { it != ach[0] }
                if (rest.isEmpty() || rest.all { it.key in KONS_ACHSEN && isOperatingMember(it.value) }) je.putIfAbsent(k.achsen.getValue(ach[0]), f.wert)
            }
            val liste = segmentProfits(segGruppe, je)
            if (konzern != null && gewinnGesamt == null) {
                gewinnGesamt = konzern.wert
                gewinnEinheit = roh.einheiten[konzern.einheit].orEmpty()
            }
            if (liste.isNotEmpty() && konzern != null) { segGewinne = liste; gewinnGesamt = konzern.wert; gewinnEinheit = roh.einheiten[konzern.einheit].orEmpty(); break }
        }
        val jahr = roh.dei["DocumentFiscalYearFocus"]?.trim()?.toIntOrNull() ?: stichtag.substring(0, 4).toInt()
        return SecBericht.Auswertung(
            form = roh.dei["DocumentType"].orEmpty(), stichtag = stichtag, jahr = jahr, gesamt = gesamt,
            segmente = seg, regionen = reg, kunden = customerLinks(roh, stichtag, gesamt),
            segmenteStatus = segStatus, regionenStatus = regStatus,
            segGewinne = segGewinne, gewinnGesamt = gewinnGesamt, gewinnWaehrung = gewinnEinheit, format = SecBericht.FORMAT,
        )
    }
}
