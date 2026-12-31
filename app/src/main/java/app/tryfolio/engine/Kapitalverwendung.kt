package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max

// [0.83] Capital allocation and debt maturities from the XBRL data of the SEC (companyfacts). [0.86] Besides us-gaap with
// annual report 10-K also ifrs-full with 20-F and 40-F (core fields, in the company's reporting currency); debt maturities
// only exist with us-gaap. Pure calculation without network. Nothing is estimated: if a figure is missing, the line is missing.
//  1. Share count (diluted) with change from the previous year, buybacks, share compensation (share of revenue), free cash flow after
//     share compensation
//  2. Debt due within the next five years against cash and free cash flow
// Rules of the calculation (checked on Apple, NVIDIA and AT&T, see Fassung083KapitalTest):
//  - Annual values are fiscal years from the annual report (340 to 380 days), per reference date the most recently filed report counts
//    (XbrlFassung, ZULETZT).
//  - The share count is never compared across different reports: stock splits are restated retroactively, but
//    only in reports after the split (NVIDIA: 2.535 bn in 2022, 25.07 bn in 2023). The change of a year
//    is therefore always in the most recent report that contains both years, and the history is the chain of these steps.
//  - Of several concepts for the same quantity, per reference date the concept with the most recent reference date applies; the others only fill
//    years that it does not have (old concepts end at some point, the series stays without a gap).
//  - The maturities come from one report and one reference date, only if that is the last annual financial statement; a missing
//    item is not a zero. Cash and free cash flow belong to the same reference date.
object Kapitalverwendung {

    // ------------------------------------------------------------ Concepts

    const val AKTIEN = "WeightedAverageNumberOfDilutedSharesOutstanding"
    val RUECKKAUF = listOf("PaymentsForRepurchaseOfCommonStock", "PaymentsForRepurchaseOfEquity")
    val VERGUETUNG = listOf("ShareBasedCompensation", "AllocatedShareBasedCompensationExpense")
    val UMSATZ = listOf(
        "Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "RevenueFromContractWithCustomerIncludingAssessedTax", "SalesRevenueNet",
    )
    const val BETRIEB = "NetCashProvidedByUsedInOperatingActivities"
    val INVESTITION = listOf("PaymentsToAcquirePropertyPlantAndEquipment", "PaymentsToAcquireProductiveAssets")
    const val KASSE = "CashAndCashEquivalentsAtCarryingValue"
    val ANLAGEN = listOf("MarketableSecuritiesCurrent", "ShortTermInvestments")
    private const val P = "LongTermDebtMaturitiesRepaymentsOfPrincipal"
    val FAELLIG = listOf("${P}InNextTwelveMonths", "${P}InYearTwo", "${P}InYearThree", "${P}InYearFour", "${P}InYearFive")
    const val DANACH = "${P}AfterYearFive"

    val ALLE: List<String> = listOf(AKTIEN, BETRIEB, KASSE, DANACH) + RUECKKAUF + VERGUETUNG + UMSATZ + INVESTITION + ANLAGEN + FAELLIG

    // A value from the companyfacts. beginn is missing for balance sheet items (reference date), konto is the number of the filing.
    class Punkt(val beginn: String, val ende: String, val wert: Double, val form: String, val eingang: String, val konto: String)

    // ------------------------------------------------------------ Result

    // A fiscal year; null where the figure is missing. aktien: diluted, converted to the splits of the most recent report.
    // aktienPct: change from the previous year in percent. verguetungAnteil: percent of revenue. fcf: operating cash flow minus capital expenditure.
    data class Jahr(
        val ende: String, val aktien: Double? = null, val aktienPct: Double? = null, val rueckkauf: Double? = null,
        val verguetung: Double? = null, val verguetungAnteil: Double? = null, val fcf: Double? = null, val fcfNachVerguetung: Double? = null,
        // Filing per quantity (aktien, rueckkauf, verguetung, betrieb, invest, umsatz)
        val quellen: Map<String, FaktQuelle> = emptyMap(),
    ) {
        val leer: Boolean get() = listOf(aktien, rueckkauf, verguetung, fcf).all { it == null }
    }

    // Sentence on capital allocation: share count over jahreAktien fiscal years, buybacks on average per year over jahreRueck
    // (null without buybacks or with a gap in the period)
    data class Satz(val jahreAktien: Int, val aktienPct: Double?, val jahreRueck: Int, val rueckkaufSchnitt: Double?)

    // Due in the five years after the reference date (jahre[0] within twelve months), then the rest. kasse: cash including short-term
    // investments on the reference date, fcf: free cash flow of the year ending on this reference date.
    data class Faelligkeit(
        val ende: String, val jahre: List<Double>, val danach: Double?, val kasse: Double?, val fcf: Double?, val quelle: FaktQuelle? = null,
    ) {
        val summe: Double get() = jahre.sum()
        val faellig2: Double get() = jahre[0] + jahre[1]
        val mittel: Double? get() = if (kasse != null && fcf != null) kasse + fcf else null

        // Cash plus one year of free cash flow divided by what is due within two years; null without cash, without free cash flow
        // or if nothing is due. If the funds are not enough (also with negative free cash flow), it is 0 or below, hence 0.
        val deckung: Double? get() = mittel?.takeIf { faellig2 > 0.0 }?.let { max(0.0, it / faellig2) }
    }

    // waehrung: reporting currency of the amounts (US dollar for most companies); standard: accounting standard of the figures; cik: identifier
    // of the company for the link to the filing.
    data class Ergebnis(
        val jahre: List<Jahr>, val satz: Satz?, val faelligkeit: Faelligkeit?,
        val waehrung: String = "USD", val standard: Rechnungslegung.Standard = Rechnungslegung.Standard.US_GAAP, val cik: String = "",
    ) {
        // Reference date of the most recent fiscal year
        val ende: String get() = (jahre.map { it.ende } + listOfNotNull(faelligkeit?.ende)).maxOrNull().orEmpty()
    }

    // ------------------------------------------------------------ Reading the companyfacts

    private val json = Json { ignoreUnknownKeys = true }

    private fun pointOf(e: kotlinx.serialization.json.JsonElement): Punkt? {
        val o = e as? JsonObject ?: return null
        val form = (o["form"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (!XbrlFassung.isAnnualForm(form)) return null
        val wert = (o["val"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        val ende = (o["end"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.length >= 10 } ?: return null
        return Punkt(
            (o["start"] as? JsonPrimitive)?.contentOrNull.orEmpty(), ende, wert, form,
            (o["filed"] as? JsonPrimitive)?.contentOrNull.orEmpty(), (o["accn"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    // [0.86] Concepts of the IFRS taxonomy (ifrs-full) that stand in the calculation under the equivalent us-gaap concept. Per target the
    // first concept with data applies. For repayments by year there are no simple concepts in IFRS: no maturities.
    val IFRS_ALS: List<Pair<String, String>> = listOf(
        "AdjustedWeightedAverageShares" to AKTIEN, "WeightedAverageShares" to AKTIEN,
        "CashFlowsFromUsedInOperatingActivities" to BETRIEB, "CashFlowsFromUsedInOperatingActivitiesContinuingOperations" to BETRIEB,
        "CashAndCashEquivalents" to KASSE,
        "PaymentsToAcquireOrRedeemEntitysShares" to "PaymentsForRepurchaseOfCommonStock", "PurchaseOfTreasuryShares" to "PaymentsForRepurchaseOfEquity",
        "AdjustmentsForSharebasedPayments" to "ShareBasedCompensation",
        "ExpenseFromSharebasedPaymentTransactionsWithEmployees" to "AllocatedShareBasedCompensationExpense",
        "Revenue" to "Revenues", "RevenueFromContractsWithCustomers" to "RevenueFromContractWithCustomerExcludingAssessedTax",
        "PurchaseOfPropertyPlantAndEquipmentClassifiedAsInvestingActivities" to "PaymentsToAcquirePropertyPlantAndEquipment",
        "PurchaseOfPropertyPlantAndEquipment" to "PaymentsToAcquireProductiveAssets",
    )

    // [0.90] All concepts this reader needs from the companyfacts (FaktenFilter)
    val BEGRIFFE: Set<String> = (ALLE + IFRS_ALS.map { it.first }).toSet()

    // Result of reading: values per concept (for IFRS under the equivalent us-gaap name), accounting standard and reporting currency
    class Gelesen(val punkte: Map<String, List<Punkt>>, val standard: Rechnungslegung.Standard, val waehrung: String)

    private val GELD = Regex("^[A-Z]{3}$")

    // Currency of the amounts: the monetary unit with the most entries among the named concepts, otherwise US dollar
    private fun currencyOfCountry(quelle: JsonObject, namen: List<String>): String {
        var beste = "USD"
        var n = 0
        for (name in namen) {
            val einheiten = (quelle[name] as? JsonObject)?.get("units") as? JsonObject ?: continue
            for ((k, v) in einheiten) {
                if (!GELD.matches(k)) continue
                val c = (v as? JsonArray)?.size ?: 0
                if (c > n) { n = c; beste = k }
            }
        }
        return beste
    }

    private fun parseConcept(quelle: JsonObject, name: String, einheit: String): List<Punkt> {
        val konzept = quelle[name] as? JsonObject ?: return emptyList()
        val reihe = (konzept["units"] as? JsonObject)?.get(einheit) as? JsonArray ?: return emptyList()
        return reihe.mapNotNull { pointOf(it) }
    }

    // The needed concepts from us-gaap, otherwise from ifrs-full, only values from annual reports (10-K, 20-F, 40-F); null for an unreadable file
    // or without values
    fun parseWithDefaults(text: String): Gelesen? = runCatching {
        val facts = (json.parseToJsonElement(text) as? JsonObject)?.get("facts") as? JsonObject ?: return@runCatching null
        val gaap = facts[Rechnungslegung.NAMENSRAUM_US] as? JsonObject
        if (gaap != null) {
            val w = currencyOfCountry(gaap, listOf(BETRIEB) + UMSATZ)
            val aus = HashMap<String, List<Punkt>>()
            for (name in ALLE) {
                val l = parseConcept(gaap, name, if (name == AKTIEN) "shares" else w)
                if (l.isNotEmpty()) aus[name] = l
            }
            if (aus.isNotEmpty()) return@runCatching Gelesen(aus, Rechnungslegung.Standard.US_GAAP, w)
        }
        val ifrs = facts[Rechnungslegung.NAMENSRAUM_IFRS] as? JsonObject ?: return@runCatching null
        val w = currencyOfCountry(ifrs, IFRS_ALS.filter { it.second == BETRIEB || it.second == UMSATZ[0] }.map { it.first })
        val aus = HashMap<String, List<Punkt>>()
        for ((ifrsName, ziel) in IFRS_ALS) {
            if (ziel in aus) continue
            val l = parseConcept(ifrs, ifrsName, if (ziel == AKTIEN) "shares" else w)
            if (l.isNotEmpty()) aus[ziel] = l
        }
        aus.takeIf { it.isNotEmpty() }?.let { Gelesen(it, Rechnungslegung.Standard.IFRS, w) }
    }.getOrNull()

    // The needed concepts as values per concept (without stating standard and currency)
    fun readFrom(text: String): Map<String, List<Punkt>>? = parseWithDefaults(text)?.punkte

    // ------------------------------------------------------------ Helpers

    private fun dayOf(iso: String): Long? = runCatching { LocalDate.parse(iso.take(10)).toEpochDay() }.getOrNull()

    private fun periodDays(p: Punkt): Long {
        val b = dayOf(p.beginn) ?: return 0L
        val e = dayOf(p.ende) ?: return 0L
        return e - b
    }

    // Two reference dates of the same fiscal year (week-based years as at Apple shift the end by a few days)
    fun isSameFiscalYear(a: String, b: String, toleranz: Long = 20L): Boolean {
        val x = dayOf(a) ?: return false
        val y = dayOf(b) ?: return false
        return abs(x - y) <= toleranz
    }

    private fun <T> nearestValue(m: Map<String, T>, ende: String, toleranz: Long = 10L): T? {
        m[ende]?.let { return it }
        val t = dayOf(ende) ?: return null
        return m.entries.mapNotNull { (k, v) -> dayOf(k)?.let { d -> Triple(abs(d - t), v, k) } }.filter { it.first <= toleranz }.minByOrNull { it.first }?.second
    }

    // Fiscal years (340 to 380 days) per reference date, the most recently filed report applies (XbrlFassung.ZULETZT)
    private fun pointsPerYear(l: List<Punkt>): Map<String, Punkt> =
        XbrlFassung.je(l.filter { it.beginn.isNotBlank() && periodDays(it) in 340L..380L }, XbrlFassung.Regel.ZULETZT, { it.ende }) { dayOf(it.eingang) ?: 0L }

    private fun annualFacts(l: List<Punkt>): Map<String, Double> = pointsPerYear(l).mapValues { it.value.wert }

    // Of several concepts, per reference date the concept with the most recent reference date, the others only fill years it does not have
    // (With equal reference dates the first one applies.) So the series does not break off when the concept changes.
    private fun bestPoints(r: Map<String, List<Punkt>>, namen: List<String>): Map<String, Punkt> {
        val karten = namen.map { pointsPerYear(r[it].orEmpty()) }.filter { it.isNotEmpty() }.sortedByDescending { m -> m.keys.max() }
        return XbrlFassung.mergeByPriority(*karten.toTypedArray())
    }

    private fun bestOnes(r: Map<String, List<Punkt>>, namen: List<String>): Map<String, Double> = bestPoints(r, namen).mapValues { it.value.wert }

    private fun factSourceOf(p: Punkt?): FaktQuelle? =
        p?.let { FaktQuelle.aus(it.form, dayOf(it.beginn), dayOf(it.ende), dayOf(it.eingang), it.konto) }

    // Reference dates that are less than ten days apart count as one (the later one)
    private fun summarize(enden: Collection<String>): List<String> {
        val aus = ArrayList<String>()
        for (e in enden.distinct().sorted()) {
            val letzter = aus.lastOrNull()
            if (letzter != null && isSameFiscalYear(letzter, e, 10L)) aus[aus.size - 1] = e else aus += e
        }
        return aus
    }

    // ------------------------------------------------------------ Share count

    // wert: diluted, brought to the basis of the most recent report. faktor: value of the year divided by that of the previous year, only for
    // the chain of years up to the last fiscal year. enden: reference dates of the chain, most recent first.
    class AktienKette(val wert: Map<String, Double>, val faktor: Map<String, Double>, val enden: List<String>) {
        val jahre: Int get() = faktor.size
        val gesamt: Double get() = faktor.values.fold(1.0) { a, b -> a * b }
    }

    private const val MAX_KETTE = 5

    fun shareCountChain(punkte: List<Punkt>): AktienKette? {
        val gueltig = punkte.filter { it.beginn.isNotBlank() && periodDays(it) in 340L..380L && it.wert > 0.0 }
        if (gueltig.isEmpty()) return null
        // Per report the annual values, most recent report first
        val meldungen = gueltig.groupBy { it.konto }.values
            .map { g -> g.maxOf { it.eingang } to g.associate { it.ende to it.wert } }.sortedByDescending { it.first }
        val faktor = HashMap<String, Double>()
        val vor = HashMap<String, String>()
        for ((_, werte) in meldungen) {
            for ((ende, w) in werte) {
                if (ende in faktor) continue
                val t = dayOf(ende) ?: continue
                // The previous year of the same report: the reference date closest to one year before it (335 to 395 days)
                val vorEnde = werte.keys.mapNotNull { k -> dayOf(k)?.let { d -> k to (t - d) } }.filter { it.second in 335L..395L }
                    .minByOrNull { abs(it.second - 365L) }?.first ?: continue
                val wv = werte[vorEnde] ?: continue
                faktor[ende] = w / wv
                vor[ende] = vorEnde
            }
        }
        val juengst = gueltig.maxBy { it.ende }.ende
        val letzterWert = gueltig.filter { it.ende == juengst }.maxBy { it.eingang }.wert
        val kette = LinkedHashMap<String, Double>()
        val wert = LinkedHashMap<String, Double>()
        val enden = ArrayList<String>()
        var e = juengst
        wert[e] = letzterWert
        enden += e
        while (kette.size < MAX_KETTE) {
            val f = faktor[e] ?: break
            val v = vor[e] ?: break
            kette[e] = f
            wert[v] = wert.getValue(e) / f
            enden += v
            e = v
        }
        if (kette.isEmpty()) return null
        return AktienKette(wert, kette, enden)
    }

    // ------------------------------------------------------------ Computation

    // Period of the table: at most five fiscal years, the oldest at most four years before the most recent
    private const val SPANNE_TAGE = 4L * 365L + 60L
    private const val MAX_JAHRE = 5

    // With standard and currency of the read file
    fun calculateIt(g: Gelesen, cik: String = ""): Ergebnis? = calculateIt(g.punkte)?.copy(waehrung = g.waehrung, standard = g.standard, cik = cik)

    fun calculateIt(r: Map<String, List<Punkt>>): Ergebnis? {
        val kette = r[AKTIEN]?.let { shareCountChain(it) }
        val umsatzP = bestPoints(r, UMSATZ)
        val vergP = bestPoints(r, VERGUETUNG)
        val rueckP = bestPoints(r, RUECKKAUF)
        val betriebP = pointsPerYear(r[BETRIEB].orEmpty())
        val investP = bestPoints(r, INVESTITION)
        val umsatz = umsatzP.mapValues { it.value.wert }
        val verg = vergP.mapValues { it.value.wert }
        val rueck = rueckP.mapValues { it.value.wert }
        val betrieb = betriebP.mapValues { it.value.wert }
        val invest = investP.mapValues { it.value.wert }
        val aktienPunkte = r[AKTIEN].orEmpty()

        val alleEnden = summarize(
            betrieb.keys + verg.keys + rueck.keys + umsatz.keys + invest.keys + (kette?.wert?.keys ?: emptySet()),
        )
        val juengst = alleEnden.lastOrNull()
        val schwelle = juengst?.let { dayOf(it) }?.minus(SPANNE_TAGE)
        // A chain that does not reach the last fiscal year (the company no longer reports the figure) does not count
        val aktuell = kette?.takeIf { juengst != null && isSameFiscalYear(it.enden.first(), juengst) }
        val enden = alleEnden.filter { e -> schwelle != null && (dayOf(e) ?: 0L) >= schwelle }.takeLast(MAX_JAHRE)

        fun fcfFor(e: String): Double? {
            val b = nearestValue(betrieb, e) ?: return null
            val i = nearestValue(invest, e) ?: return null
            return b - abs(i)
        }

        val jahre = enden.map { e ->
            val u = nearestValue(umsatz, e)
            val v = nearestValue(verg, e)
            val f = fcfFor(e)
            Jahr(
                ende = e,
                aktien = aktuell?.let { nearestValue(it.wert, e) },
                aktienPct = aktuell?.let { k -> nearestValue(k.faktor, e)?.let { x -> (x - 1.0) * 100.0 } },
                rueckkauf = nearestValue(rueck, e)?.let { abs(it) },
                verguetung = v,
                verguetungAnteil = if (v != null && u != null && u > 0.0) v / u * 100.0 else null,
                fcf = f,
                fcfNachVerguetung = if (f != null && v != null) f - v else null,
                quellen = listOf(
                    "aktien" to aktienPunkte.filter { isSameFiscalYear(it.ende, e, 10L) && it.beginn.isNotBlank() && periodDays(it) in 340L..380L }
                        .maxByOrNull { dayOf(it.eingang) ?: 0L },
                    "rueckkauf" to nearestValue(rueckP, e), "verguetung" to nearestValue(vergP, e), "betrieb" to nearestValue(betriebP, e),
                    "invest" to nearestValue(investP, e), "umsatz" to nearestValue(umsatzP, e),
                ).mapNotNull { (k, p) -> factSourceOf(p)?.let { k to it } }.toMap(),
            )
        }.filter { !it.leer }

        val faellig = maturitySchedule(r, juengst, jahre)
        if (jahre.isEmpty() && faellig == null) return null
        return Ergebnis(jahre, calculateMetricSet(aktuell, rueck, jahre), faellig)
    }

    // Share count over the whole chain (at least two years), buybacks on average over the same years. Buybacks only if
    // every year is reported (a reported zero counts) and the average is above zero. Without a chain: the most recent contiguous
    // stretch of years with reported buybacks (at least two).
    private fun calculateMetricSet(kette: AktienKette?, rueck: Map<String, Double>, jahre: List<Jahr>): Satz? {
        fun averageFor(werte: List<Double?>): Double? =
            if (werte.size >= 2 && werte.all { it != null }) werte.filterNotNull().map { abs(it) }.average().takeIf { it > 0.0 } else null
        if (kette != null && kette.jahre >= 2) {
            val s = averageFor(kette.enden.take(kette.jahre).map { nearestValue(rueck, it) })
            return Satz(kette.jahre, (kette.gesamt - 1.0) * 100.0, kette.jahre, s)
        }
        // Without a chain: years of the table with a buyback, from the most recent backwards without a gap
        val lauf = ArrayList<Double>()
        for (j in jahre.reversed()) { j.rueckkauf?.let { lauf += it } ?: break }
        val s = averageFor(lauf)
        return if (s != null) Satz(0, null, lauf.size, s) else null
    }

    // Debt maturities: all five items from the same report and the same reference date, the reference date is the last annual financial statement
    // (at most 20 days before the most recent reference date of the annual values). Null without a complete set, with negative values or without
    // debt (all zero).
    private fun maturitySchedule(r: Map<String, List<Punkt>>, juengst: String?, jahre: List<Jahr>): Faelligkeit? {
        val gruppen = FAELLIG.map { n -> r[n].orEmpty().filter { it.beginn.isBlank() }.groupBy { it.konto to it.ende } }
        val gemeinsam = gruppen.map { it.keys }.reduce { a, b -> a intersect b }
        if (gemeinsam.isEmpty()) return null
        val (konto, ende) = gemeinsam.maxWith(compareBy<Pair<String, String>>({ it.second }, { k -> gruppen[0].getValue(k).maxOf { x -> x.eingang } }))
        if (juengst != null && dayOf(ende)?.let { d -> d < (dayOf(juengst) ?: d) - 20L } == true) return null
        val werte = gruppen.map { g -> g.getValue(konto to ende).maxBy { it.eingang }.wert }
        val danach = r[DANACH].orEmpty().filter { it.beginn.isBlank() && it.konto == konto && it.ende == ende }.maxByOrNull { it.eingang }?.wert
        if (werte.any { it < 0.0 } || (danach != null && danach < 0.0)) return null
        if (werte.sum() + (danach ?: 0.0) <= 0.0) return null
        val fcf = jahre.firstOrNull { isSameFiscalYear(it.ende, ende) }?.fcf
        val erste = gruppen[0].getValue(konto to ende).maxBy { it.eingang }
        return Faelligkeit(ende, werte, danach, cashPosition(r, ende), fcf, factSourceOf(erste))
    }

    // Cash on the reference date: cash equivalents plus short-term investments, but only if all parts for this date are there. If the company
    // reports short-term investments (in the last good two years) but they are missing on this reference date, the cash is unknown.
    private fun cashPosition(r: Map<String, List<Punkt>>, ende: String): Double? {
        fun valueOnDate(n: String): Double? =
            r[n].orEmpty().filter { it.beginn.isBlank() && isSameFiscalYear(it.ende, ende, 3L) }.maxByOrNull { it.eingang }?.wert
        val bar = valueOnDate(KASSE) ?: return null
        val t = dayOf(ende) ?: return null
        var anlagen = 0.0
        for (n in ANLAGEN) {
            val l = r[n].orEmpty().filter { it.beginn.isBlank() }
            if (l.isEmpty()) continue
            val da = valueOnDate(n)
            val aktiv = l.any { p -> dayOf(p.ende)?.let { d -> t - d in 0L..800L } == true }
            if (da != null) { anlagen = da; break }
            if (aktiv) return null
        }
        return bar + anlagen
    }

    // [0.88] Increase of the diluted share count in the last fiscal year against the previous year in percent (stock splits are
    // factored out, see shareCountChain); null without data or if the fiscal year lies more than 18 months back.
    fun shareIncrease(e: Ergebnis, heute: LocalDate): Double? {
        val j = e.jahre.lastOrNull() ?: return null
        val p = j.aktienPct?.takeIf { it.isFinite() } ?: return null
        val t = dayOf(j.ende) ?: return null
        return p.takeIf { heute.toEpochDay() - t <= 548L }
    }

    // ------------------------------------------------------------ Display

    private const val ABWEICHUNG = 0.05

    // Does the SEC free cash flow agree with that of the page (Yahoo) within five percent? Without a comparison value it applies.
    fun isFcfConsistent(sec: Double, quelle: Double?): Boolean = quelle == null || abs(sec - quelle) <= ABWEICHUNG * abs(quelle)

    private fun Jahr.withoutFcf() = copy(fcf = null, fcfNachVerguetung = null)

    // Result for the display. finanz: banks and insurers (free cash flow is not a measure there, as on the page). quelle: free
    // cash flow of the page for a reference date (null if it shows none); if the SEC's differs by more than five percent, the
    // lines with free cash flow are left out, so that the page does not state two numbers for the same year. Null if there is nothing left to show.
    fun displayOf(e: Ergebnis, finanz: Boolean, quelle: (String) -> Double?): Ergebnis? {
        val jahre = e.jahre.map { j ->
            if (finanz || (j.fcf != null && !isFcfConsistent(j.fcf, quelle(j.ende)))) j.withoutFcf() else j
        }.filter { !it.leer }
        val f = e.faelligkeit?.let { x ->
            val streichen = finanz || (x.fcf != null && !isFcfConsistent(x.fcf, quelle(x.ende)))
            if (streichen) x.copy(fcf = null, kasse = if (finanz) null else x.kasse) else x
        }
        if (jahre.isEmpty() && f == null) return null
        return e.copy(jahre = jahre, satz = e.satz, faelligkeit = f)
    }

    // [0.88] Yields after share compensation, both in percent of market cap (same currency as the SEC amounts).
    // fcfRendite: free cash flow after share compensation divided by market cap. netto: dividend yield plus buyback yield minus the
    // compensation in shares (value of the shares issued as compensation as booked in the income statement), each divided by market cap.
    // If a figure is missing, the number is missing.
    data class NachVerguetung(
        val fcfRendite: Double?, val netto: Double?, val dividende: Double?, val rueckkauf: Double?, val verguetung: Double?,
    ) {
        val leer: Boolean get() = fcfRendite == null && netto == null
    }

    fun afterCompensation(j: Jahr, boersenwert: Double?, dividendenRendite: Double?): NachVerguetung? {
        val bw = boersenwert?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        val fcf = j.fcfNachVerguetung?.takeIf { it.isFinite() }?.let { it / bw * 100.0 }
        val rueck = j.rueckkauf?.takeIf { it.isFinite() }?.let { it / bw * 100.0 }
        val verg = j.verguetung?.takeIf { it.isFinite() }?.let { it / bw * 100.0 }
        val div = dividendenRendite?.takeIf { it.isFinite() && it >= 0.0 }
        val netto = if (rueck != null && verg != null && div != null) div + rueck - verg else null
        return NachVerguetung(fcf, netto, div, rueck, verg).takeIf { !it.leer }
    }
}
