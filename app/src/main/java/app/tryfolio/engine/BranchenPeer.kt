package app.tryfolio.engine

import app.tryfolio.engine.Historie078.Art
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import kotlin.math.abs

// Industry comparison from the SEC's XBRL frames (0.87): one metric of all US companies for one year, plus the company's SIC industry.
// From this come, per industry, the median and percentiles of the valuation multiples (band next to own history) and the company's rank
// in some core metrics. All testable without network. Source: SEC EDGAR (US agency, public domain).
object BranchenPeer {

    // Minimum number of peer companies with a valid value from which median, band and rank are shown.
    const val MINDEST_PEERS = 8

    // At most this many companies per industry (ordered by market value per the SEC's ticker list). The app fetches prices only for the first
    // PREIS_PEERS, the others have return and growth from the frames, but no multiples.
    const val MAX_PEERS = 1500
    const val PREIS_PEERS = 300

    // Enough peer companies with a ticker: below that the industry is widened to the SIC group (three digits), then to the major group (two
    // digits). Small industries such as 3571 (computers, nine companies with a ticker) otherwise have no band.
    const val PEER_ZIEL = 20

    // Entries per page of the industry list and at most this many pages.
    const val SEITE = 100
    const val MAX_SEITEN = 30

    // Order fixed: storage format and texts count by position (append new ones only at the end).
    enum class Kennzahl(val art: Art?, val hoeherBesser: Boolean) {
        KGV(Art.KGV, false), KUV(Art.KUV, false), KCV(Art.KCV, false), KBV(Art.KBV, false), ROE(null, true), WACHSTUM(null, true),
    }

    // Core metrics of the rank (one rank per row): valuation, return on equity, revenue growth.
    val RANG_KENNZAHLEN = listOf(Kennzahl.KGV, Kennzahl.KBV, Kennzahl.ROE, Kennzahl.WACHSTUM)

    fun metricFor(art: Art): Kennzahl? = Kennzahl.entries.firstOrNull { it.art == art }

    // ------------------------------------------------------------ Median, percentiles, rank

    // Median of the values; null without values. Missing and non-finite values do not count.
    fun median(werte: List<Double?>, mindest: Int = 1): Double? {
        val l = werte.filterNotNull().filter { it.isFinite() }.sorted()
        if (l.size < mindest.coerceAtLeast(1)) return null
        return Historie078.percentileOf(l, 0.5)
    }

    // Percentile p (0 to 1) of the values, linearly interpolated; null without values.
    fun percentileOf(werte: List<Double?>, p: Double): Double? {
        val l = werte.filterNotNull().filter { it.isFinite() }.sorted()
        if (l.isEmpty()) return null
        return Historie078.percentileOf(l, p)
    }

    class Verteilung(val n: Int, val p25: Double, val median: Double, val p75: Double, val min: Double, val max: Double)

    // Distribution of the values; null if there are fewer than mindest valid values.
    fun distributionOf(werte: List<Double?>, mindest: Int = MINDEST_PEERS): Verteilung? {
        val l = werte.filterNotNull().filter { it.isFinite() }.sorted()
        if (l.size < mindest.coerceAtLeast(1)) return null
        return Verteilung(
            l.size, Historie078.percentileOf(l, 0.25), Historie078.percentileOf(l, 0.5), Historie078.percentileOf(l, 0.75), l.first(), l.last(),
        )
    }

    // Distance of the stock from the industry median in percent: from this limit on, "weit darueber" (far above) or "weit darunter" (far below) is shown instead of a number.
    const val WEIT_ABSTAND = 300.0

    enum class Lage { GLEICH, UEBER, UNTER, WEIT_UEBER, WEIT_UNTER }

    fun situationOf(abstand: Double): Lage = when {
        abs(abstand) < 0.5 -> Lage.GLEICH
        abstand > WEIT_ABSTAND -> Lage.WEIT_UEBER
        abstand < -WEIT_ABSTAND -> Lage.WEIT_UNTER
        abstand > 0 -> Lage.UEBER
        else -> Lage.UNTER
    }

    // Value of the stock for the comparison with the industry median: the multiple the card shows above it (displayed), so that sentence and
    // number mean the same stock; without a valid displayed value, the table's value on the annual figures of the industry.
    fun ownValue(angezeigt: Double?, tabelle: Double?): Double? = angezeigt?.takeIf { it.isFinite() && it > 0 } ?: tabelle?.takeIf { it.isFinite() && it > 0 }

    // Distance from the median in percent (100 means twice as high); null without a value or without a positive median.
    fun distancePercent(eigen: Double?, median: Double): Double? =
        if (eigen == null || !eigen.isFinite() || !median.isFinite() || median <= 0) null else (eigen / median - 1.0) * 100.0

    // Rank of the company among the peer companies (without itself): 1 is the best value, von counts the company too. Equal values
    // share the better rank.
    class Rang(val platz: Int, val von: Int) {
        // Share of peer companies that rank worse or equal, in percent
        val anteilDahinter: Double get() = if (von <= 1) 0.0 else (von - platz) * 100.0 / (von - 1)
    }

    fun rankOf(vergleich: List<Double?>, eigener: Double, hoeherBesser: Boolean, mindest: Int = MINDEST_PEERS): Rang? {
        if (!eigener.isFinite()) return null
        val l = vergleich.filterNotNull().filter { it.isFinite() }
        if (l.size < mindest.coerceAtLeast(1)) return null
        val besser = l.count { if (hoeherBesser) it > eigener else it < eigener }
        return Rang(besser + 1, l.size + 1)
    }

    // Valid value of a metric: multiples positive and below the plausibility limit, returns and growth finite and
    // not above 10,000 percent (tiny denominator).
    fun validated(k: Kennzahl, w: Double?): Boolean {
        if (w == null || !w.isFinite()) return false
        val art = k.art
        return if (art != null) Historie078.isMeaningfulRatio(art, w) else abs(w) <= 10_000.0
    }

    // ------------------------------------------------------------ reading frames

    // One value from frames: company id, number, end of the period (days since 1970).
    class FrameWert(val cik: Long, val wert: Double, val ende: Long)

    fun framesUrl(taxonomie: String, begriff: String, einheit: String, periode: String) =
        "https://data.sec.gov/api/xbrl/frames/$taxonomie/$begriff/$einheit/$periode.json"

    // Last completed calendar year on day heute; frames groups reports by calendar years (CY2025).
    fun frameYear(heute: LocalDate): Int = heute.year - 1

    fun annualPeriod(jahr: Int) = "CY$jahr"

    fun instantPeriod(jahr: Int) = "CY${jahr}Q4I"

    // Years in question: the last completed calendar year, then the one before. From January to March only a few companies have filed their
    // annual report, then the list carries only companies with an earlier fiscal year.
    fun yearCandidates(heute: LocalDate): List<Int> = listOf(frameYear(heute), frameYear(heute) - 1)

    // Coverage of a year suffices: at least half of the peer companies (and at least MINDEST_PEERS) have a value.
    fun isCoverageSufficient(treffer: Int, vergleichsfirmen: Int): Boolean = treffer >= MINDEST_PEERS && treffer * 2 >= vergleichsfirmen

    // Reads a frames response; per company the entry with the latest end counts. Unreadable or empty: empty list.
    fun parseFrames(text: String): List<FrameWert> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val daten = wurzel["data"] as? JsonArray ?: return emptyList()
        val je = LinkedHashMap<Long, FrameWert>()
        for (e in daten) {
            val o = e as? JsonObject ?: continue
            val cik = (o["cik"] as? JsonPrimitive)?.content?.toLongOrNull() ?: continue
            val wert = (o["val"] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            val ende = (o["end"] as? JsonPrimitive)?.content?.let { Historie078.dateOf(it) } ?: 0L
            val alt = je[cik]
            if (alt == null || ende > alt.ende) je[cik] = FrameWert(cik, wert, ende)
        }
        return je.values.toList()
    }

    fun cardOf(l: List<FrameWert>): Map<Long, Double> = l.associate { it.cik to it.wert }

    // ------------------------------------------------------------ Ticker list and industry

    private val KUERZEL_MUSTER = Regex("\"cik_str\"\\s*:\\s*(\\d+)\\s*,\\s*\"ticker\"\\s*:\\s*\"([^\"]+)\"")

    private val NEBENKUERZEL = Regex("-(P|PR|W|WS|WT|U|R|RT)[A-Z]?$")

    // Tickers of preferred shares, warrants, units and subscription rights (Nasdaq: five letters ending in W, P, U, R or Z, NYSE: -PA, -WS):
    // their price is not that of the common stock and is no good for a multiple.
    fun isSecondaryTicker(t: String): Boolean {
        val k = t.trim().uppercase()
        return NEBENKUERZEL.containsMatchIn(k) || (k.length == 5 && k.all { it.isLetter() } && k.last() in "WPURZ")
    }

    // Entries (id, ticker) of the SEC's ticker list in its order (by market value). With nurStamm, per id the first ticker
    // of a common stock (companies with only secondary tickers are missing), otherwise all entries for the search for a ticker.
    fun parseTickerList(text: String, nurStamm: Boolean = true): List<Pair<Long, String>> {
        val gesehen = HashSet<Long>()
        return KUERZEL_MUSTER.findAllSparingly(text).mapNotNull { m ->
            val cik = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val k = m.groupValues[2]
            when {
                !nurStamm -> cik to k
                isSecondaryTicker(k) || !gesehen.add(cik) -> null
                else -> cik to k
            }
        }.toList()
    }

    fun cikForTicker(liste: List<Pair<Long, String>>, symbol: String): Long? {
        val s = symbol.trim().uppercase()
        val alt = s.replace('.', '-')
        return liste.firstOrNull { it.second.uppercase() == s }?.first ?: liste.firstOrNull { it.second.uppercase() == alt }?.first
    }

    class Branche(val sic: String, val beschreibung: String)

    // SIC code and name of the industry from a company's filing list (data.sec.gov/submissions); null without a code.
    fun parseIndustry(text: String): Branche? {
        val o = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val sic = (o["sic"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (sic.isEmpty() || sic == "null" || !sic.all { it.isDigit() }) return null
        val name = (o["sicDescription"] as? JsonPrimitive)?.content?.trim().orEmpty().takeIf { it != "null" }.orEmpty()
        return Branche(sic, name)
    }

    // Bundled mapping of id to SIC code of the listed US companies (assets/sec-sic.csv, generated with tools/sec/sic_zuordnung.py from
    // SEC EDGAR data.sec.gov, public domain). With it, the page-by-page fetch of the industry list from the SEC is unnecessary. Only a file marked
    // as complete counts, otherwise peer companies would silently be missing.
    const val SIC_DATEI = "sec-sic.csv"

    class SicZuordnung(val sic: Map<Long, String>)

    // Lines "kennung,sic"; comment lines start with #. null if the file is not marked as complete or is empty.
    fun parseSicMapping(text: String): SicZuordnung? {
        var vollstaendig = false
        val karte = HashMap<Long, String>()
        for (z in text.lineSequence()) {
            val t = z.trim()
            if (t.isEmpty()) continue
            if (t.startsWith("#")) {
                if (t.replace(" ", "").lowercase() == "#vollstaendig:ja") vollstaendig = true
                continue
            }
            val f = t.split(',')
            if (f.size != 2) continue
            val cik = f[0].trim().toLongOrNull() ?: continue
            val sic = f[1].trim()
            if (sic.length == 4 && sic.all { it.isDigit() }) karte[cik] = sic
        }
        return if (vollstaendig && karte.isNotEmpty()) SicZuordnung(karte) else null
    }

    // Ids of the companies whose SIC code starts with the prefix ("3571", "357" or "35"), ordered by id.
    fun ciksFromMapping(z: SicZuordnung, anfang: String): List<Long> {
        val a = anfang.trim()
        if (a.isEmpty() || !a.all { it.isDigit() }) return emptyList()
        return z.sic.filter { it.value.startsWith(a) }.keys.sorted()
    }

    // The four-digit SIC codes for a prefix: "3571" is itself, "357" are 3570 to 3579, "35" are 3500 to 3599.
    fun sicCodes(anfang: String): List<String> {
        val a = anfang.trim()
        if (a.isEmpty() || a.length > 4 || !a.all { it.isDigit() }) return emptyList()
        val rest = 4 - a.length
        if (rest == 0) return listOf(a)
        var n = 1
        repeat(rest) { n *= 10 }
        return (0 until n).map { a + it.toString().padStart(rest, '0') }
    }

    // Levels of widening: full code, group, major group.
    fun sicLevels(sic: String): List<String> = listOf(4, 3, 2).filter { sic.length >= it }.map { sic.take(it) }

    // Display: prefix padded with x ("357x") so the level is visible.
    fun sicDisplay(anfang: String): String = anfang.padEnd(4, 'x')

    fun industryListUrl(sic: String, start: Int) =
        "https://www.sec.gov/cgi-bin/browse-edgar?action=getcompany&SIC=$sic&owner=include&count=$SEITE&start=$start&output=atom"

    private val CIK_MUSTER = Regex("<cik>\\s*(\\d+)\\s*</cik>")

    // Ids of one page of the industry list (Atom); with SEITE entries another page may follow.
    fun parseIndustryPage(text: String): List<Long> = CIK_MUSTER.findAllSparingly(text).mapNotNull { it.groupValues[1].toLongOrNull() }.toList()

    // Peer companies: ids of the industry list that have a current ticker, in the order of the ticker list, at most
    // MAX_PEERS. The company itself is always included (first).
    fun peerList(branche: Collection<Long>, kuerzel: List<Pair<Long, String>>, eigene: Long): List<Pair<Long, String>> {
        val menge = branche.toHashSet()
        val eigenesKuerzel = kuerzel.firstOrNull { it.first == eigene }
        val rest = kuerzel.filter { it.first in menge && it.first != eigene }.take(MAX_PEERS)
        return listOfNotNull(eigenesKuerzel) + rest
    }

    // ------------------------------------------------------------ Table of peer companies

    // One company: value per metric in the order of Kennzahl (null: missing or unusable).
    class Zeile(val cik: Long, val werte: List<Double?>) {
        fun valueFor(k: Kennzahl): Double? = werte.getOrNull(k.ordinal)
    }

    class Tabelle(val sic: String, val beschreibung: String, val jahr: Int, val zeilen: List<Zeile>)

    // Inputs per company (id to value): net income, operating cash flow, equity at year end, revenue in the year and the previous year; plus
    // the market value from the price query (dollars, all share classes). Market value against net income gives the P/E: EPS from
    // frames is not adjusted for later share splits.
    class Eingabe(
        val gewinn: Map<Long, Double>, val cashflow: Map<Long, Double>, val eigenkapital: Map<Long, Double>,
        val umsatz: Map<Long, Double>, val umsatzVorjahr: Map<Long, Double>, val marktwert: Map<Long, Double>,
    )

    // Multiples and returns per company: market value divided by net income (P/E), revenue, cash flow and equity. Only positive denominators count (a
    // loss gives no multiple).
    fun linesFor(e: Eingabe, ciks: Collection<Long>): List<Zeile> = ciks.map { c ->
        val mw = e.marktwert[c]?.takeIf { it > 0 }
        val u = e.umsatz[c]
        val uv = e.umsatzVorjahr[c]
        val cf = e.cashflow[c]
        val ek = e.eigenkapital[c]
        val gw = e.gewinn[c]
        fun safeDivide(z: Double?, n: Double?): Double? = if (z != null && n != null && n > 0) z / n else null
        val werte = listOf(
            safeDivide(mw, gw), safeDivide(mw, u), safeDivide(mw, cf), safeDivide(mw, ek),
            if (gw != null && ek != null && ek > 0) gw / ek * 100.0 else null,
            if (u != null && uv != null && u > 0 && uv > 0) (u / uv - 1.0) * 100.0 else null,
        ).mapIndexed { i, w -> w?.takeIf { validated(Kennzahl.entries[i], it) } }
        Zeile(c, werte)
    }

    // Single-line text of the table for storage: header (version, industry, year), then per company id and values.
    fun serializePeerTable(t: Tabelle): String {
        val kopf = "v1|" + t.sic + "|" + t.jahr + "|" + t.beschreibung.replace('|', ' ').replace(';', ' ').replace('\n', ' ')
        val zeilen = t.zeilen.joinToString(";") { z -> z.cik.toString() + "," + z.werte.joinToString(",") { w -> w?.let { (kotlin.math.round(it * 1e4) / 1e4).toString() }.orEmpty() } }
        return "$kopf|$zeilen"
    }

    fun parsePeerTable(text: String): Tabelle? {
        val teile = text.split('|', limit = 5)
        if (teile.size < 5 || teile[0] != "v1") return null
        val jahr = teile[2].toIntOrNull() ?: return null
        val zeilen = teile[4].split(';').mapNotNull { z ->
            if (z.isBlank()) return@mapNotNull null
            val f = z.split(',')
            if (f.size != Kennzahl.entries.size + 1) return@mapNotNull null
            Zeile(f[0].toLongOrNull() ?: return@mapNotNull null, f.drop(1).map { it.toDoubleOrNull() })
        }
        return Tabelle(teile[1], teile[3], jahr, zeilen)
    }

    // ------------------------------------------------------------ Evaluation for one company

    // verteilungen: industry without the company, per metric with at least MINDEST_PEERS values; eigene: values of the company on the same
    // computation (annual figures); raenge: rank in the core metrics; anzahl: companies of the table without the company.
    class Ergebnis(
        val sic: String, val branche: String, val jahr: Int, val anzahl: Int,
        val verteilungen: Map<Kennzahl, Verteilung>, val eigene: Map<Kennzahl, Double>, val raenge: Map<Kennzahl, Rang>,
    )

    fun evaluate(t: Tabelle, eigeneCik: Long): Ergebnis? {
        val andere = t.zeilen.filter { it.cik != eigeneCik }
        val eigen = t.zeilen.firstOrNull { it.cik == eigeneCik }
        val vert = LinkedHashMap<Kennzahl, Verteilung>()
        for (k in Kennzahl.entries) distributionOf(andere.map { it.valueFor(k) })?.let { vert[k] = it }
        if (vert.isEmpty()) return null
        val eigene = LinkedHashMap<Kennzahl, Double>()
        val raenge = LinkedHashMap<Kennzahl, Rang>()
        if (eigen != null) for (k in Kennzahl.entries) {
            val w = eigen.valueFor(k) ?: continue
            eigene[k] = w
            if (k in RANG_KENNZAHLEN) rankOf(andere.map { it.valueFor(k) }, w, k.hoeherBesser)?.let { raenge[k] = it }
        }
        return Ergebnis(t.sic, t.beschreibung, t.jahr, andere.size, vert, eigene, raenge)
    }
}
