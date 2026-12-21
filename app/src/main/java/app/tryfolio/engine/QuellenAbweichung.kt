package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import kotlin.math.abs

// [0.88] Deviation mark: whoever fetches fundamentals from Financial Modeling Prep or EODHD with their own key sees a small mark
// on a metric if the value deviates clearly from the SEC value (companyfacts, public domain). Only what is
// really the same is compared:
//  - same period: year (340 to 380 days) and quarter (80 to 100 days) only with start and end of the SEC report that matches the
//    provider's reporting date (at most 5 days apart, EODHD names the month end); balance items at the reference date. Quarters that the SEC
//    reports only as a period since the start of the year (half year, nine months) or not at all (fourth quarter) have no partner: no mark.
//  - same unit: only if the currency of the import is that of the SEC number (US dollar). Without a currency no mark.
//  - same quantity: only fields with an unambiguous XBRL concept (revenue, gross profit, operating result, net income, total assets,
//    equity, cash, operating cash flow). EBITDA, debt and free cash flow are calculated differently by every provider.
//  - restatements: the SEC names the same period in several reports. The version filed first applies (XbrlFassung.ZUERST,
//    as in the finder). If the import is within the threshold of another version of the same period, there is no mark.
// There is no overlap with Widerspruch.kt (special situations of a company); only the style of the
// pure calculation without network is shared. Texts are in i18n/Basis0712Texte.kt.
object QuellenAbweichung {

    // From this deviation in percent of the SEC value the metric shows the mark
    const val SCHWELLE = 5.0

    // Maximum distance between the provider's reporting date and the end of the SEC period
    const val TAGE = 5L

    val FASSUNG = XbrlFassung.Regel.ZUERST

    enum class Art { FLUSS, BESTAND }

    // Field of the imports (ImportFundamental.FELDER) with the XBRL concepts, in the order of their priority
    class Feld(val schluessel: String, val art: Art, val begriffe: List<String>)

    val FELDER = listOf(
        Feld("umsatz", Art.FLUSS, listOf("Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax", "SalesRevenueNet", "SalesRevenueGoodsNet")),
        Feld("brutto", Art.FLUSS, listOf("GrossProfit")),
        Feld("betrieb", Art.FLUSS, listOf("OperatingIncomeLoss")),
        Feld("gewinn", Art.FLUSS, listOf("NetIncomeLoss", "ProfitLoss")),
        Feld("cfbetrieb", Art.FLUSS, listOf("NetCashProvidedByUsedInOperatingActivities")),
        Feld("aktiva", Art.BESTAND, listOf("Assets")),
        Feld("eigenkapital", Art.BESTAND, listOf("StockholdersEquity")),
        Feld("kasse", Art.BESTAND, listOf("CashAndCashEquivalentsAtCarryingValue")),
    )

    // [0.90] All concepts this reader needs from the companyfacts (FaktenFilter)
    val BEGRIFFE: Set<String> = FELDER.flatMap { it.begriffe }.toSet()

    // A value of the SEC with period and report (FaktQuelle: form, start, end, filing date, number)
    class SecWert(val feld: String, val wert: Double, val einheit: String, val q: FaktQuelle)

    // Result: own value and SEC value of the same period. prozent: distance to the SEC value (positive: import higher). neugefasst: the SEC
    // names this period in a later report with a different value (the import deviates from that one too).
    class Abweichung(
        val feld: String, val ende: Long, val jahr: Boolean, val eigen: Double, val sec: Double, val prozent: Double,
        val einheit: String, val anbieter: String, val q: FaktQuelle, val neugefasst: Boolean,
    )

    // Does the import come from one of the providers with own key? The name comes from ImportFundamental (adapter or export).
    fun needsProviderKey(quelle: String): Boolean {
        val n = quelle.lowercase()
        return "fmp" in n || "financial modeling" in n || "eodhd" in n
    }

    // The deviation belonging to the row of the page: same field, same period type, reporting date close to the end of the period, and the
    // displayed value is the value of the import (the page partly reconciles annual values with the annual statements; then there is
    // a different number and the mark is omitted). endeTag: days since 1970.
    fun rowsForDisplay(liste: List<Abweichung>, feld: String, jahr: Boolean, endeTag: Long, angezeigt: Double): Abweichung? =
        liste.firstOrNull { it.feld == feld && it.jahr == jahr && abs(it.ende - endeTag) <= TAGE && isSameAs(it.eigen, angezeigt) }

    private fun isSameAs(a: Double, b: Double): Boolean = abs(a - b) <= 0.005 * maxOf(abs(a), abs(b))

    fun percentOf(eigen: Double, sec: Double): Double? = if (sec == 0.0 || !sec.isFinite() || !eigen.isFinite()) null else (eigen - sec) / abs(sec) * 100.0

    // Does the SEC value belong to the period of the import? Flow: duration matching year or quarter and end close to the reporting date;
    // balance: reference date close to the reporting date.
    fun fitsTo(feld: Feld, w: SecWert, ende: Long, jahr: Boolean): Boolean {
        if (abs(w.q.ende - ende) > TAGE) return false
        return when (feld.art) {
            Art.BESTAND -> w.q.beginn == null
            Art.FLUSS -> {
                val b = w.q.beginn ?: return false
                val tage = w.q.ende - b
                if (jahr) tage in 340L..380L else tage in 80L..100L
            }
        }
    }

    // All deviations above the threshold: per field the latest period of year and quarter for which the SEC has a partner.
    fun compareWith(fund: ImportFundamental.Fund, sec: List<SecWert>, schwelle: Double = SCHWELLE): List<Abweichung> {
        val einheit = fund.waehrung.trim().uppercase()
        if (einheit.isEmpty() || !needsProviderKey(fund.quelle)) return emptyList()
        val aus = ArrayList<Abweichung>()
        for (f in FELDER) {
            val werte = sec.filter { it.feld == f.schluessel && it.einheit.equals(einheit, ignoreCase = true) }
            if (werte.isEmpty()) continue
            for (jahr in listOf(true, false)) {
                val perioden = fund.perioden.filter { it.jahr == jahr && it.w.containsKey(f.schluessel) }.sortedByDescending { it.ende }
                for (p in perioden) {
                    val eigen = p.w[f.schluessel]?.takeIf { it.isFinite() } ?: continue
                    val partner = werte.filter { fitsTo(f, it, p.ende, jahr) }
                    if (partner.isEmpty()) continue
                    val treffer = verify(f, partner, p.ende, jahr, eigen, einheit, fund.quelle, schwelle)
                    // The latest period with a partner decides; if it is fine, there is no mark
                    if (treffer != null) aus += treffer
                    break
                }
            }
        }
        return aus
    }

    // One period: per period (start, end) the version filed first applies (FASSUNG); the period chosen is the one whose end is closest
    // to the reporting date
    private fun verify(f: Feld, partner: List<SecWert>, ende: Long, jahr: Boolean, eigen: Double, einheit: String, anbieter: String, schwelle: Double): Abweichung? {
        val ersten = XbrlFassung.je(partner, FASSUNG, { it.q.beginn to it.q.ende }) { it.q.eingereicht }
        val erste = ersten.values.minByOrNull { abs(it.q.ende - ende) } ?: return null
        val alle = partner.filter { it.q.beginn == erste.q.beginn && it.q.ende == erste.q.ende }.map { it.wert }.distinct()
        // The import comes close to one of the reported versions: no mark
        if (alle.any { w -> percentOf(eigen, w)?.let { abs(it) <= schwelle + 1e-9 } == true }) return null
        val p = percentOf(eigen, erste.wert) ?: return null
        return Abweichung(f.schluessel, erste.q.ende, jahr, eigen, erste.wert, p, einheit, anbieter, erste.q, neugefasst = alle.size > 1)
    }

    // ------------------------------------------------------------ Read SEC data

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun dayOf(s: String?): Long? = s?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() }

    // The values of the companyfacts (us-gaap, US dollar) for the fields above from annual and quarterly reports (form 10-K and 10-Q with
    // amendments). Each entry carries its report. If the concept is missing, the field is missing; what is not readable is left out.
    fun parseSecValues(text: String): List<SecWert> {
        val gaap = ((runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject)?.get("facts") as? JsonObject)?.get("us-gaap") as? JsonObject
            ?: return emptyList()
        val aus = ArrayList<SecWert>()
        for (f in FELDER) {
            // Concepts with priority fill the periods first; a later concept only provides periods the first does not know
            // (revenue changes its concept, without priority double counting would arise)
            val belegt = HashSet<Pair<Long?, Long>>()
            for (begriff in f.begriffe) {
                val einheiten = (gaap[begriff] as? JsonObject)?.get("units") as? JsonObject ?: continue
                val neu = HashSet<Pair<Long?, Long>>()
                for (e in (einheiten["USD"] as? JsonArray).orEmpty()) {
                    val o = e as? JsonObject ?: continue
                    val form = (o["form"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (!form.startsWith("10-")) continue
                    val wert = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                    val ende = dayOf((o["end"] as? JsonPrimitive)?.contentOrNull) ?: continue
                    val start = dayOf((o["start"] as? JsonPrimitive)?.contentOrNull)
                    val filed = dayOf((o["filed"] as? JsonPrimitive)?.contentOrNull) ?: continue
                    val accn = (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val q = FaktQuelle.aus(form, start, ende, filed, accn) ?: continue
                    val periode = start to ende
                    if (periode in belegt) continue
                    neu += periode
                    aus += SecWert(f.schluessel, wert, "USD", q)
                }
                belegt += neu
            }
        }
        return aus
    }
}
