package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipFile

// Review test of the stock finder (5.92): assesses stocks on earlier reference dates only with what was known
// at the time. Here the reference date logic: prices up to the reference date, annual financial statements per field with the day from which they were
// known, analyst ratings up to the reference date. From these come the inputs of the real engine (Aktienfinder.bewerten).
// Fetch and process are in the tool :desktop:finderRueckblick, the measurement in FinderRueckblickMessung.kt.
object FinderRueckblick {

    const val TAG_MS = 86_400_000L

    // Yahoo gives no publication date: as a precaution an annual value counts only 90 days after the period end.
    const val VERZUG_TAGE = 90L

    // net upgrades count from the last 90 days, analyst coverage from the last year.
    const val ANALYSTEN_TAGE = 90L
    const val ABDECKUNG_TAGE = 365L

    // a price counts on the reference date only if it is at most this old (otherwise the security is no longer traded).
    const val KURS_ALTER_TAGE = 7L

    // a statement counts at most this long after the period end (after that newer figures are missing).
    const val ABSCHLUSS_ALTER_TAGE = 550L

    // ratings older than this no longer count for the firms' hit record (saves computing time).
    const val URTEILE_JAHRE = 5L

    // key in Wert.rendite and Stichtag.msci/spx for the return from the reference date until today (buy and hold).
    const val BIS_HEUTE = -1

    // areas that can be checked retroactively. Insiders, short positions and sentiment are missing for earlier years.
    // metrics of the price trend that the test measures individually (also those without weight)
    val MESS_KENNZAHLEN = listOf(Aktienfinder.Kennzahl.JAHR, Aktienfinder.Kennzahl.LINIE200, Aktienfinder.Kennzahl.LINIE50, Aktienfinder.Kennzahl.RSI)

    val IM_TEST = listOf(Aktienfinder.Bereich.BEWERTUNG, Aktienfinder.Bereich.QUALITAET, Aktienfinder.Bereich.ANALYSTEN, Aktienfinder.Bereich.TREND)

    // standard weights in the test: the areas that cannot be checked are dropped, the engine scales up the rest proportionally.
    fun testWeights(g: Map<Aktienfinder.Bereich, Double> = Aktienfinder.Bereich.entries.associateWith { it.gewicht.toDouble() }): Map<Aktienfinder.Bereich, Double> =
        Aktienfinder.Bereich.entries.associateWith { if (it in IM_TEST) g[it] ?: 0.0 else 0.0 }

    // weights of the standard score in the test per area name, without areas with weight 0 (this is how the measurement writes them into the file).
    fun currentWeights(): Map<String, Double> = testWeights().filterValues { it > 0 }.mapKeys { it.key.name }

    fun dayOf(ms: Long): Long = Math.floorDiv(ms, TAG_MS)

    fun dayOf(datum: String): Long? = runCatching { LocalDate.parse(datum.take(10)).toEpochDay() }.getOrNull()

    fun dateOf(tag: Long): String = LocalDate.ofEpochDay(tag).toString()

    // index of the last candle on day tag or before, -1 without.
    fun untilDayOf(kurse: List<Candle>, tag: Long): Int {
        var lo = 0
        var hi = kurse.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (dayOf(kurse[mid].t) <= tag) lo = mid + 1 else hi = mid
        }
        return lo - 1
    }

    // price on the reference date (at most KURS_ALTER_TAGE days old), otherwise null.
    fun priceOn(kurse: List<Candle>, tag: Long): Double? {
        val i = untilDayOf(kurse, tag)
        if (i < 0 || tag - dayOf(kurse[i].t) > KURS_ALTER_TAGE) return null
        return kurse[i].close.takeIf { it > 0 && it.isFinite() }
    }

    // ------------------------------------------------------------ Statements

    enum class Feld {
        NETTOGEWINN, BILANZSUMME, CASHFLOW, LANGFRIST_SCHULDEN, UMLAUF, KURZFRIST_SCHULDEN, AKTIEN, BRUTTOGEWINN, UMSATZ,
        BETRIEBSKAPITAL, RUECKLAGEN, EBIT, VERBINDLICHKEITEN, EPS, EIGENKAPITAL, SCHULDEN,
    }

    // a value with the day (since 1970) from which it was known.
    data class Wert(val bekannt: Long, val wert: Double)

    // a fiscal year: period end and per field the value. Per share and field the value is converted to today's
    // share basis (splits), like the Yahoo prices.
    data class Abschluss(val ende: String, val felder: Map<Feld, Wert>)

    // what was known on the reference date: up to three years, oldest first, per year only the fields that were known.
    data class Stand(val enden: List<String>, val werte: List<Map<Feld, Double>>) {
        val letztes: Map<Feld, Double> get() = werte.last()
        val vorjahr: Map<Feld, Double>? get() = werte.getOrNull(werte.size - 2)

        // the years for Piotroski and Altman (quality).
        val jahre: List<Qualitaet.Jahr> get() = enden.indices.map { i ->
            val m = werte[i]
            Qualitaet.Jahr(
                ende = enden[i], nettogewinn = m[Feld.NETTOGEWINN], bilanzsumme = m[Feld.BILANZSUMME], cashflow = m[Feld.CASHFLOW],
                langfristSchulden = m[Feld.LANGFRIST_SCHULDEN], umlaufvermoegen = m[Feld.UMLAUF], kurzfristSchulden = m[Feld.KURZFRIST_SCHULDEN],
                aktien = m[Feld.AKTIEN], bruttogewinn = m[Feld.BRUTTOGEWINN], umsatz = m[Feld.UMSATZ], betriebskapital = m[Feld.BETRIEBSKAPITAL],
                gewinnruecklagen = m[Feld.RUECKLAGEN], ebit = m[Feld.EBIT], verbindlichkeiten = m[Feld.VERBINDLICHKEITEN],
            )
        }
    }

    // state at the reference date: only fields known up to and including tag; a year counts with profit or revenue.
    // null without a year or if the latest year is too old.
    fun statementAsOf(abschluesse: List<Abschluss>, tag: Long): Stand? {
        val l = abschluesse.sortedBy { it.ende }.mapNotNull { a ->
            val ende = dayOf(a.ende) ?: return@mapNotNull null
            if (ende > tag) return@mapNotNull null
            val m = HashMap<Feld, Double>()
            a.felder.forEach { (f, w) -> if (w.bekannt <= tag && w.wert.isFinite()) m[f] = w.wert }
            if (Feld.NETTOGEWINN in m || Feld.UMSATZ in m) a.ende to m else null
        }.takeLast(FinderBilanz.JAHRE)
        if (l.isEmpty()) return null
        if (tag - dayOf(l.last().first)!! > ABSCHLUSS_ALTER_TAGE) return null
        return Stand(l.map { it.first }, l.map { it.second })
    }

    // share basis factor: product of the splits after the day (a value from then times the factor = today's share count).
    fun cumulativeSplitFactor(splits: List<Splits.Split>, nachTag: Long): Double =
        splits.filter { dayOf(it.t) > nachTag && it.verhaeltnis > 0 }.fold(1.0) { f, s -> f * s.verhaeltnis }

    // fields of the Yahoo endpoint ws/fundamentals-timeseries (annual values) with their field; later ones are fallbacks.
    val YAHOO_FELDER: List<Pair<String, Feld>> = listOf(
        "annualNetIncome" to Feld.NETTOGEWINN, "annualTotalAssets" to Feld.BILANZSUMME, "annualOperatingCashFlow" to Feld.CASHFLOW,
        "annualLongTermDebt" to Feld.LANGFRIST_SCHULDEN, "annualCurrentAssets" to Feld.UMLAUF, "annualCurrentLiabilities" to Feld.KURZFRIST_SCHULDEN,
        "annualOrdinarySharesNumber" to Feld.AKTIEN, "annualShareIssued" to Feld.AKTIEN, "annualGrossProfit" to Feld.BRUTTOGEWINN,
        "annualTotalRevenue" to Feld.UMSATZ, "annualOperatingRevenue" to Feld.UMSATZ, "annualWorkingCapital" to Feld.BETRIEBSKAPITAL, "annualRetainedEarnings" to Feld.RUECKLAGEN,
        "annualEBIT" to Feld.EBIT, "annualOperatingIncome" to Feld.EBIT, "annualTotalLiabilitiesNetMinorityInterest" to Feld.VERBINDLICHKEITEN,
        "annualDilutedEPS" to Feld.EPS, "annualBasicEPS" to Feld.EPS, "annualStockholdersEquity" to Feld.EIGENKAPITAL, "annualTotalDebt" to Feld.SCHULDEN,
    )

    // Reads the response of ws/fundamentals-timeseries. Yahoo already states EPS and share count on
    // today's share basis. A value counts as known VERZUG_TAGE days after the period end.
    fun statementsFromYahoo(text: String): List<Abschluss> {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        val ergebnis = ((wurzel["timeseries"] as? JsonObject)?.get("result") as? JsonArray).orEmpty()
        val roh = HashMap<String, HashMap<String, Double>>()
        for (e in ergebnis) {
            val o = e as? JsonObject ?: continue
            val typ = ((o["meta"] as? JsonObject)?.get("type") as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.content } ?: continue
            for (p in (o[typ] as? JsonArray).orEmpty()) {
                val po = p as? JsonObject ?: continue
                val d = (po["asOfDate"] as? JsonPrimitive)?.content ?: continue
                val v = ((po["reportedValue"] as? JsonObject)?.get("raw") as? JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                if (v.isFinite()) roh.getOrPut(d) { HashMap() }[typ] = v
            }
        }
        return roh.keys.sorted().mapNotNull { d ->
            val ende = dayOf(d) ?: return@mapNotNull null
            val f = roh.getValue(d)
            val m = HashMap<Feld, Wert>()
            for ((typ, feld) in YAHOO_FELDER) if (feld !in m) f[typ]?.let { m[feld] = Wert(ende + VERZUG_TAGE, it) }
            Abschluss(d, m)
        }
    }

    // metrics of the SEC bulk file companyfacts (us-gaap, dei) per field, later ones are fallbacks.
    val FAKTEN: Map<Feld, List<String>> = mapOf(
        Feld.NETTOGEWINN to listOf("NetIncomeLoss", "ProfitLoss", "NetIncomeLossAvailableToCommonStockholdersBasic"),
        Feld.BILANZSUMME to listOf("Assets"),
        Feld.CASHFLOW to listOf("NetCashProvidedByUsedInOperatingActivities", "NetCashProvidedByUsedInOperatingActivitiesContinuingOperations"),
        Feld.LANGFRIST_SCHULDEN to listOf("LongTermDebtNoncurrent", "LongTermDebt"),
        Feld.UMLAUF to listOf("AssetsCurrent"),
        Feld.KURZFRIST_SCHULDEN to listOf("LiabilitiesCurrent"),
        Feld.AKTIEN to listOf("CommonStockSharesOutstanding", "WeightedAverageNumberOfDilutedSharesOutstanding"),
        Feld.BRUTTOGEWINN to listOf("GrossProfit"),
        Feld.UMSATZ to listOf("Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "SalesRevenueNet", "RevenueFromContractWithCustomerIncludingAssessedTax"),
        Feld.RUECKLAGEN to listOf("RetainedEarningsAccumulatedDeficit"),
        Feld.EBIT to listOf("OperatingIncomeLoss"),
        Feld.VERBINDLICHKEITEN to listOf("Liabilities"),
        Feld.EPS to listOf("EarningsPerShareDiluted", "EarningsPerShareBasic"),
        Feld.EIGENKAPITAL to listOf("StockholdersEquity", "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest"),
        Feld.SCHULDEN to listOf("LongTermDebt", "LongTermDebtNoncurrent"),
    )

    // [0.86] the same fields for companies with IFRS (namespace ifrs-full, forms 20-F and 40-F). Only figures in
    // US dollars are read: the test's prices and share counts are in dollars, another reporting currency would give wrong ratios.
    val FAKTEN_IFRS: Map<Feld, List<String>> = mapOf(
        Feld.NETTOGEWINN to listOf("ProfitLossAttributableToOwnersOfParent", "ProfitLoss"),
        Feld.BILANZSUMME to listOf("Assets"),
        Feld.CASHFLOW to listOf("CashFlowsFromUsedInOperatingActivities", "CashFlowsFromUsedInOperatingActivitiesContinuingOperations"),
        Feld.LANGFRIST_SCHULDEN to listOf("LongtermBorrowings"),
        Feld.UMLAUF to listOf("CurrentAssets"),
        Feld.KURZFRIST_SCHULDEN to listOf("CurrentLiabilities"),
        Feld.AKTIEN to listOf("NumberOfSharesOutstanding", "AdjustedWeightedAverageShares", "WeightedAverageShares"),
        Feld.BRUTTOGEWINN to listOf("GrossProfit"),
        Feld.UMSATZ to listOf("Revenue", "RevenueFromContractsWithCustomers"),
        Feld.RUECKLAGEN to listOf("RetainedEarnings"),
        Feld.EBIT to listOf("ProfitLossFromOperatingActivities"),
        Feld.VERBINDLICHKEITEN to listOf("Liabilities"),
        Feld.EPS to listOf("DilutedEarningsLossPerShare", "BasicEarningsLossPerShare", "BasicAndDilutedEarningsLossPerShare"),
        Feld.EIGENKAPITAL to listOf("EquityAttributableToOwnersOfParent", "Equity"),
        Feld.SCHULDEN to listOf("Borrowings", "LongtermBorrowings"),
    )

    // version of the values in the review: the value filed first per period end, later corrections are left out (no knowledge
    // from the future). Time series and the valuation history take the last reported one instead (Historie078.FASSUNG).
    val FASSUNG = XbrlFassung.Regel.ZUERST

    // one companyfacts entry: period (start is missing for balance figures), value, form and filing date.
    private data class Fakt(val start: Long?, val ende: Long, val wert: Double, val form: String, val fp: String, val filed: Long, val accn: String)

    private fun isAnnualForm(form: String): Boolean = XbrlFassung.isAnnualForm(form)

    // Reads a companyfacts file (JSON of one company): company name and annual financial statements. Per field and period end
    // the value filed first applies with its filing date (filed), later corrections are left out.
    // EPS and share count are brought to today's basis with the splits after the filing date.
    fun statementsFromFacts(text: String, splits: List<Splits.Split> = emptyList()): Pair<String, List<Abschluss>>? {
        val wurzel = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val name = (wurzel["entityName"] as? JsonPrimitive)?.content.orEmpty()
        val facts = wurzel["facts"] as? JsonObject ?: return name to emptyList()
        val gaap = facts["us-gaap"] as? JsonObject
        val ifrs = facts[Rechnungslegung.NAMENSRAUM_IFRS] as? JsonObject
        val dei = facts["dei"] as? JsonObject
        fun listEntries(quelle: JsonObject?, tagName: String): List<Fakt> {
            val units = ((quelle?.get(tagName) as? JsonObject)?.get("units") as? JsonObject) ?: return emptyList()
            val aus = ArrayList<Fakt>()
            for ((einheit, liste) in units) {
                if (einheit != "USD" && einheit != "USD/shares" && einheit != "shares") continue
                for (e in (liste as? JsonArray).orEmpty()) {
                    val o = e as? JsonObject ?: continue
                    fun s(k: String) = (o[k] as? JsonPrimitive)?.content
                    val ende = s("end")?.let { dayOf(it) } ?: continue
                    val filed = s("filed")?.let { dayOf(it) } ?: continue
                    val wert = s("val")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                    aus += Fakt(s("start")?.let { dayOf(it) }, ende, wert, s("form").orEmpty(), s("fp").orEmpty(), filed, s("accn").orEmpty())
                }
            }
            return aus
        }
        // annual values: from an annual report; period figures over about one year
        fun annualFacts(tagName: String, quelle: JsonObject? = gaap): Map<Long, Fakt> {
            val kandidaten = listEntries(quelle, tagName).filter { f ->
                isAnnualForm(f.form) && (f.start == null || (f.ende - f.start) in 300L..400L)
            }
            return XbrlFassung.je(kandidaten, FASSUNG, { it.ende }) { it.filed }
        }
        // US GAAP concepts first, then the IFRS concepts of the same field (a company uses only one of the two namespaces)
        val je = FAKTEN.mapValues { (feld, tags) ->
            tags.map { annualFacts(it) } + FAKTEN_IFRS[feld].orEmpty().map { annualFacts(it, ifrs) }
        }
        // fiscal years: periods with profit or revenue over one year
        val enden = (je.getValue(Feld.NETTOGEWINN) + je.getValue(Feld.UMSATZ)).flatMap { it.keys }.toSortedSet()
        // share count from the cover page of the same report if it is missing at the period end
        val deckblatt = listEntries(dei, "EntityCommonStockSharesOutstanding").filter { isAnnualForm(it.form) }.groupBy { it.accn }
        val bericht = je.getValue(Feld.NETTOGEWINN).firstNotNullOfOrNull { it.takeIf { m -> m.isNotEmpty() } }.orEmpty()
        val abschluesse = enden.map { ende ->
            val m = HashMap<Feld, Wert>()
            for ((feld, listen) in je) {
                val f = listen.firstNotNullOfOrNull { it[ende] } ?: continue
                val faktor = when (feld) {
                    Feld.EPS -> 1.0 / cumulativeSplitFactor(splits, f.filed)
                    Feld.AKTIEN -> cumulativeSplitFactor(splits, f.filed)
                    else -> 1.0
                }
                m[feld] = Wert(f.filed, f.wert * faktor)
            }
            if (Feld.AKTIEN !in m) {
                bericht[ende]?.let { b -> deckblatt[b.accn]?.maxByOrNull { it.ende } }?.let { f ->
                    m[Feld.AKTIEN] = Wert(f.filed, f.wert * cumulativeSplitFactor(splits, f.filed))
                }
            }
            Abschluss(dateOf(ende), m)
        }
        return name to abschluesse
    }

    private val NAME_REGEX = Regex("\"entityName\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val CIK_REGEX = Regex("CIK0*(\\d+)\\.json$")

    // Reads from the bulk file companyfacts.zip the companies that gesucht(cik, name) assigns to a symbol. Of the rest only
    // the beginning is read (name). splits: splits per symbol for the share basis.
    fun statementsFromZip(datei: File, gesucht: (Long, String) -> String?, splits: (String) -> List<Splits.Split> = { emptyList() }): Map<String, List<Abschluss>> {
        val aus = HashMap<String, List<Abschluss>>()
        ZipFile(datei).use { zip ->
            for (eintrag in zip.entries()) {
                if (eintrag.isDirectory) continue
                val cik = CIK_REGEX.find(eintrag.name)?.groupValues?.get(1)?.toLongOrNull() ?: continue
                val anfang = zip.getInputStream(eintrag).use { s -> ByteArray(4096).let { b -> String(b, 0, maxOf(0, s.readNBytesSafely(b)), Charsets.UTF_8) } }
                val name = NAME_REGEX.find(anfang)?.groupValues?.get(1).orEmpty()
                val symbol = gesucht(cik, name) ?: continue
                if (symbol in aus) continue
                val text = zip.getInputStream(eintrag).use { it.readBytes().toString(Charsets.UTF_8) }
                statementsFromFacts(text, splits(symbol))?.second?.takeIf { it.isNotEmpty() }?.let { aus[symbol] = it }
            }
        }
        return aus
    }

    // reads up to b.size bytes (readNBytes does not exist on older Android versions).
    private fun java.io.InputStream.readNBytesSafely(b: ByteArray): Int {
        var n = 0
        while (n < b.size) {
            val r = read(b, n, b.size - n)
            if (r < 0) break
            n += r
        }
        return n
    }

    // ------------------------------------------------------------ Members of the S&P 500

    // a change in the index per Wikipedia: on day tag, dazu was added and weg removed (each null if only one happened).
    // According to its maintainers the list is incomplete; it serves only as a cross-check for renames.
    data class Aenderung(val tag: Long, val hinzu: String?, val weg: String?)

    // a period of membership (file indizes/sp500_mitglieder.json): ticker of that time, in the index from day
    // ab until before day bis (null: still a member today).
    data class Abschnitt(val kuerzel: String, val ab: Long, val bis: Long?) {
        fun isInIndex(tag: Long): Boolean = ab <= tag && (bis == null || tag < bis)
    }

    // the member list: periods since beginn and per current ticker the first day of inclusion (also before beginn).
    data class Mitglieder(val stand: String, val beginn: Long, val abschnitte: List<Abschnitt>, val seit: Map<String, Long>) {
        fun zum(tag: Long): List<Abschnitt> = abschnitte.filter { it.isInIndex(tag) }
    }

    // reads indizes/sp500_mitglieder.json; null if the file is unreadable or has no periods.
    fun parseMembers(text: String): Mitglieder? = runCatching {
        val o = Json.parseToJsonElement(text) as JsonObject
        val a = (o["a"] as JsonArray).mapNotNull { e ->
            val z = e as? JsonArray ?: return@mapNotNull null
            val k = (z.getOrNull(0) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val ab = (z.getOrNull(1) as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
            Abschnitt(k, ab, (z.getOrNull(2) as? JsonPrimitive)?.content?.toLongOrNull())
        }
        val seit = (o["seit"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.toLongOrNull()?.let { k to it } }.toMap()
        Mitglieder((o["stand"] as? JsonPrimitive)?.content.orEmpty(), a.minOf { it.ab }, a, seit)
    }.getOrNull()?.takeIf { it.abschnitte.isNotEmpty() }

    // tolerance when matching the inclusion day and in the cross-check with Wikipedia, days.
    const val AUFNAHME_SPIEL = 31L
    const val WIKI_SPIEL = 14L

    // Ticker under which Yahoo lists the prices of a period. The list gives the ticker of the respective day; after
    // a rename (FB to META) Yahoo lists the whole history under the new one. A period X turns into Y
    // if X ends on the day on which Y begins, and Wikipedia names neither X as removed nor Y as added around this day.
    // In addition one of these must hold:
    // (a) Y is a member today, was added according to the list earlier than Y begins, and the chain X, predecessor of X ...
    //     reaches back exactly to this inclusion day;
    // (b) Y is not a member today, and on that day only X ends and only Y begins.
    // All other periods keep their ticker. Whether the prices under the ticker belong to the company of that time is additionally
    // checked by the tool at the start of the price series.
    fun yahooTickerPerStint(m: Mitglieder, wiki: List<Aenderung> = emptyList()): Map<Abschnitt, String> {
        val endetAm = m.abschnitte.filter { it.bis != null }.groupBy { it.bis!! }
        val beginntAm = m.abschnitte.groupBy { it.ab }
        val heutige = m.abschnitte.filter { it.bis == null }
        val heutigeKuerzel = heutige.mapTo(HashSet()) { it.kuerzel }
        val nachfolger = HashMap<Abschnitt, Abschnitt>()
        fun markReminded(tag: Long, k: String, weg: Boolean) = wiki.any { a ->
            kotlin.math.abs(a.tag - tag) <= WIKI_SPIEL && yahooTicker((if (weg) a.weg else a.hinzu) ?: "") == yahooTicker(k)
        }
        fun isTickerTransition(x: Abschnitt, y: Abschnitt) = x.bis == y.ab && x !in nachfolger && !markReminded(y.ab, x.kuerzel, true) && !markReminded(y.ab, y.kuerzel, false)

        // (a) chains to current members
        for (y in heutige) {
            val ziel = maxOf(m.seit[y.kuerzel] ?: continue, m.beginn)
            if (y.ab <= ziel + AUFNAHME_SPIEL) continue
            fun chainOf(n: Abschnitt, tiefe: Int): List<Pair<Abschnitt, Abschnitt>>? {
                if (kotlin.math.abs(n.ab - ziel) <= AUFNAHME_SPIEL) return emptyList()
                if (tiefe > 6 || n.ab < ziel) return null
                for (x in endetAm[n.ab].orEmpty()) {
                    if (x.kuerzel in heutigeKuerzel && x.kuerzel != y.kuerzel) continue
                    if (!isTickerTransition(x, n)) continue
                    chainOf(x, tiefe + 1)?.let { return listOf(x to n) + it }
                }
                return null
            }
            chainOf(y, 0)?.forEach { (x, n) -> nachfolger[x] = n }
        }
        // (b) renames of securities that are no longer in the index today
        for ((tag, enden) in endetAm) {
            val x = enden.singleOrNull() ?: continue
            val y = beginntAm[tag]?.singleOrNull() ?: continue
            if (y.bis == null || y in nachfolger.values) continue
            if (isTickerTransition(x, y)) nachfolger[x] = y
        }
        return m.abschnitte.associateWith { a ->
            var n = a
            var schritte = 0
            while (schritte++ < 20) n = nachfolger[n] ?: break
            yahooTicker(n.kuerzel)
        }
    }

    // Does the price series belong to the company of the period? It must begin at the latest AUFNAHME_SPIEL days after the first reference date
    // of the period (erster); if it begins later, the ticker belongs to another company today.
    fun hasPricesFor(kurse: List<Candle>, erster: Long): Boolean = kurse.size >= 60 && dayOf(kurse.first().t) <= erster + AUFNAHME_SPIEL

    // per reference date: number of members per list and the Yahoo tickers of the periods whose prices fit (measurable).
    fun membersOnDate(m: Mitglieder, yahoo: Map<Abschnitt, String>, messbar: (Abschnitt) -> Boolean, tag: Long): Pair<Int, Set<String>> {
        val l = m.zum(tag)
        return l.size to l.filter(messbar).mapNotNullTo(LinkedHashSet()) { yahoo[it] }
    }

    // ticker as at Yahoo: BRK.B becomes BRK-B.
    fun yahooTicker(s: String): String = s.trim().uppercase().replace('.', '-')

    // ------------------------------------------------------------ Inputs at the reference date

    // everything available for a stock (whole history). kurse and urteile ascending by time.
    data class Eingaben(
        val symbol: String,
        val name: String,
        val branche: String,
        val kurse: List<Candle>,
        val abschluesse: List<Abschluss> = emptyList(),
        val urteile: List<Analystenbilanz.Urteil> = emptyList(),
        val splits: List<Splits.Split> = emptyList(),
    )

    // substitute for the average grade, which does not exist retroactively: net upgrades of the last 90 days.
    // Each upgrade in excess of downgrades shifts the grade by a quarter (no change = 2.5, inconspicuous).
    fun fallbackGrade(netto: Int): Double = (2.5 - netto.coerceIn(-6, 6) * 0.25).coerceIn(1.0, 5.0)

    // first index with zeit after bis (ratings ascending).
    private fun ratingsUntil(urteile: List<Analystenbilanz.Urteil>, bis: Long): Int {
        var lo = 0
        var hi = urteile.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (urteile[mid].zeit < bis) lo = mid + 1 else hi = mid
        }
        return lo
    }

    // Engine inputs for reference date tag (day since 1970, closing price of that day). Nothing after the reference date flows
    // in: prices up to the day, statement fields with bekannt <= tag, ratings before the end of the day. index: comparison index for
    // the analysts' hit record. null if the security has no price on the reference date.
    fun finderDataOn(e: Eingaben, tag: Long, index: List<Candle>?): Aktienfinder.Daten? {
        val i = untilDayOf(e.kurse, tag)
        if (i < 0 || tag - dayOf(e.kurse[i].t) > KURS_ALTER_TAGE) return null
        val kurs = e.kurse[i].close.takeIf { it > 0 && it.isFinite() } ?: return null
        val kurse = e.kurse.subList(0, i + 1)
        // price trend: twelve months and distance to the 200-day line in percent
        val jahr = priceOn(kurse, tag - 365)?.let { (kurs / it - 1.0) * 100.0 }
        val linie200 = if (kurse.size >= 200) (kurs / (kurse.subList(kurse.size - 200, kurse.size).sumOf { it.close } / 200.0) - 1.0) * 100.0 else null
        // without weight, but for the measurement: distance to the 50-day line and RSI from the prices up to the reference date
        val linie50 = if (kurse.size >= 50) (kurs / (kurse.subList(kurse.size - 50, kurse.size).sumOf { it.close } / 50.0) - 1.0) * 100.0 else null
        val rsi = if (kurse.size >= 60) Indikatoren.rsi(kurse.takeLast(250).map { it.close }).lastOrNull() else null
        val trendWerte = listOfNotNull(
            linie50?.let { FinderVorlagen.Feld.LINIE50 to it }, rsi?.let { FinderVorlagen.Feld.RSI to it },
        ).toMap()

        // statements: valuation and quality
        val stand = statementAsOf(e.abschluesse, tag)
        val j = stand?.letztes.orEmpty()
        val eps = j[Feld.EPS]
        val aktien = j[Feld.AKTIEN]?.takeIf { it > 0 }
        val ek = j[Feld.EIGENKAPITAL]
        val umsatz = j[Feld.UMSATZ]
        val ni = j[Feld.NETTOGEWINN]
        val boersenwert = aktien?.let { it * kurs }
        val buchwert = if (ek != null && aktien != null) ek / aktien else null
        // earnings growth of the last year replaces the expected one (there are no estimates retroactively)
        val epsVorjahr = stand?.vorjahr?.get(Feld.EPS)
        val gewinnErwartet = if (eps != null && eps > 0 && epsVorjahr != null && epsVorjahr > 0) eps * (eps / epsVorjahr) else null
        val bilanz = if (stand != null && Aktienfinder.withFinancials(e.branche)) FinderBilanz.valuesOf(stand.jahre, boersenwert, Qualitaet.finderVariant(e.branche)) else null

        // analysts: ratings up to the end of the reference date, price targets on today's share basis
        val bisMs = (tag + 1) * TAG_MS
        val ab = ratingsUntil(e.urteile, bisMs - URTEILE_JAHRE * 365 * TAG_MS)
        val urteile = e.urteile.subList(ab, ratingsUntil(e.urteile, bisMs)).let { l ->
            if (e.splits.isEmpty()) l else l.map { u ->
                val f = cumulativeSplitFactor(e.splits, dayOf(u.zeit))
                if (f == 1.0) u else u.copy(ziel = u.ziel / f, zielVorher = u.zielVorher / f)
            }
        }
        val abgedeckt = urteile.any { bisMs - it.zeit <= ABDECKUNG_TAGE * TAG_MS }
        val netto = urteile.filter { bisMs - it.zeit <= ANALYSTEN_TAGE * TAG_MS }.sumOf { Analystenbilanz.directionOf(it) ?: 0 }
        val auswertung = if (abgedeckt) {
            val idx = index?.let { x -> x.subList(0, untilDayOf(x, tag) + 1) }
            Analystenbilanz.evaluate(urteile, kurse, idx, kurs, bisMs)
        } else null
        val kursziel = auswertung?.zielRoh?.takeIf { it > 0 }?.let { (it / kurs - 1.0) * 100.0 }

        fun positionOrValue(v: Double?) = v?.takeIf { it > 0 && it.isFinite() }
        return Aktienfinder.Daten(
            symbol = e.symbol, name = e.name, land = "US", branche = e.branche,
            kgv = eps?.takeIf { it > 0 }?.let { positionOrValue(kurs / it) },
            kbv = buchwert?.takeIf { it > 0 }?.let { positionOrValue(kurs / it) },
            gewinn = eps, gewinnErwartet = gewinnErwartet, buchwert = buchwert,
            boersenwert = boersenwert,
            note = if (abgedeckt) fallbackGrade(netto) else null,
            jahr = jahr, linie200 = linie200, werte = trendWerte,
            kuv = if (boersenwert != null && umsatz != null && umsatz > 0) positionOrValue(boersenwert / umsatz) else null,
            marge = if (ni != null && umsatz != null && umsatz > 0) ni / umsatz * 100.0 else null,
            eigenkapitalRendite = if (ni != null && ek != null && ek > 0) ni / ek * 100.0 else null,
            verschuldung = j[Feld.SCHULDEN]?.let { s -> if (ek != null && ek > 0) s / ek else null },
            kursziel = kursziel,
            bilanz = bilanz?.bilanz?.ampel, fScore = bilanz?.fScore, zone = bilanz?.zone,
            bereinigt = auswertung?.takeIf { !it.wenigAussagekraft }?.bereinigt,
            mitDetails = true,
        )
    }

    // return from the close on the reference date to the last price on day tag plus monate months. heute: last day with prices
    // at all; if the target lies after it, the time has not elapsed (null). If the series ends earlier (security no longer
    // traded), the last price applies.
    fun yieldOf(kurse: List<Candle>, tag: Long, monate: Int, heute: Long): Double? {
        val ziel = LocalDate.ofEpochDay(tag).plusMonths(monate.toLong()).toEpochDay()
        if (ziel > heute) return null
        val a = priceOn(kurse, tag) ?: return null
        val j = untilDayOf(kurse, ziel)
        if (j < 0 || dayOf(kurse[j].t) <= tag) return null
        val b = kurse[j].close.takeIf { it > 0 && it.isFinite() } ?: return null
        return b / a - 1.0
    }

    // return from the close on the reference date to the last price on day heute, without a target month (5.93). If the series ends earlier
    // (security no longer traded), the last price applies.
    fun returnUntil(kurse: List<Candle>, tag: Long, heute: Long): Double? {
        val a = priceOn(kurse, tag) ?: return null
        val j = untilDayOf(kurse, heute)
        if (j < 0 || dayOf(kurse[j].t) <= tag) return null
        val b = kurse[j].close.takeIf { it > 0 && it.isFinite() } ?: return null
        return b / a - 1.0
    }
}
