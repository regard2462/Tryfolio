package app.tryfolio.market

import app.tryfolio.data.Candle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TreeMap
import kotlin.math.pow
import kotlin.math.sqrt

// Value series: time in ms and value.
typealias Reihe = List<Pair<Long, Double>>

// Portfolio histories for copytrading: development of the portfolio of a representative, investor or strategy,
// with purchases and sales and compared with other portfolios. All series are value indices (time in ms, value),
// set to 100 at the start of the period only for display. For comparison they are converted with the exchange rate of each
// day (EURUSD, US dollars per euro).
// Investors: shipped weekly series from all 13F filings of the last five years (assets/copytrading/verlauf.json).
// Holdings at the reference date, held until the next reference date; purchases and sales per quarter from the change in
// share count. After the last state of the file, fortschreiben continues the series with the largest positions.
// Representatives: portfolio from the reported transactions (kongress), amounts as the middle of the range, options as
// the underlying. Holdings from before the period are unknown; sales of such securities are left out.
// Strategies: from Strategien.kennzahlen (euro ETFs, annual rebalancing).
object Portfolioverlauf {

    enum class Waehrung { EUR, USD }

    // Comparison portfolios from the catalog (euro ETFs or index on Xetra, accumulating or performance index).
    // schluessel: name of the index in the texts (ptBenchName). The same list applies to the curve and to „Statt deiner
    // Kaeufe der Index“ (the index instead of your purchases) in the portfolio history (0.78), with the same symbols.
    data class Massstab(val id: String, val symbol: String, val name: String, val schluessel: String)

    val MASSSTAEBE = listOf(
        Massstab("msci", "EUNL.DE", "MSCI World", "MSCI_WORLD"),
        Massstab("ftse", "VWCE.DE", "FTSE All-World", "FTSE_ALL_WORLD"),
        Massstab("acwi", "IUSQ.DE", "MSCI ACWI", "MSCI_ACWI"),
        Massstab("sp500", "SXR8.DE", "S&P 500", "SP500"),
        Massstab("nasdaq", "SXRV.DE", "Nasdaq 100", "NASDAQ100"),
        Massstab("dax", "EXS1.DE", "DAX", "DAX"),
        Massstab("stoxx600", "XSX6.DE", "Stoxx Europe 600", "STOXX600"),
        Massstab("em", "EUNM.DE", "MSCI Emerging Markets", "EM"),
    )

    const val EURUSD = "EURUSD=X"

    // Time

    fun dayOf(t: Long): Long = Math.floorDiv(t, 86_400_000L)
    fun ms(tag: Long): Long = tag * 86_400_000L
    fun iso(s: String): Long = runCatching { LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrDefault(0L)

    // Investors from verlauf.json

    // One buy or sell movement of a quarter: art neu, mehr, weniger, raus; prozent share count; usd equivalent value.
    data class Bewegung(val kuerzel: String, val name: String, val art: String, val prozent: Double, val usd: Double) {
        val kauf: Boolean get() = art == "neu" || art == "mehr"
    }

    data class Quartal(
        val stichtag: Long,
        val eingereicht: Long,
        val wertUsd: Double,
        val positionen: Int,
        val abgedeckt: Double,
        val bewegungen: List<Bewegung>,
    )

    data class Investor(val quartale: List<Quartal>, val usd: Reihe, val eur: Reihe) {
        fun seriesOf(w: Waehrung): Reihe = if (w == Waehrung.USD) usd else eur
    }

    data class Datei(val stand: Long, val investoren: Map<String, Investor>)

    private val json = Json { ignoreUnknownKeys = true }

    // Read verlauf.json; errors yield an empty file.
    fun readFrom(text: String): Datei = runCatching {
        val o = json.parseToJsonElement(text) as JsonObject
        val stand = iso((o["stand"] as? JsonPrimitive)?.content.orEmpty())
        val inv = (o["investoren"] as JsonObject).mapValues { (_, v) ->
            v as JsonObject
            val quartale = (v["quartale"] as JsonArray).map { q ->
                q as JsonObject
                fun d(n: String) = (q[n] as? JsonPrimitive)?.doubleOrNull ?: 0.0
                Quartal(
                    stichtag = iso((q["stichtag"] as JsonPrimitive).content),
                    eingereicht = iso((q["eingereicht"] as? JsonPrimitive)?.content.orEmpty()),
                    wertUsd = d("wertUsd"),
                    positionen = (q["positionen"] as? JsonPrimitive)?.intOrNull ?: 0,
                    abgedeckt = d("abgedeckt"),
                    bewegungen = (q["bewegungen"] as? JsonArray).orEmpty().mapNotNull { b ->
                        val a = b as? JsonArray ?: return@mapNotNull null
                        fun s(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.content.orEmpty()
                        fun z(i: Int) = (a.getOrNull(i) as? JsonPrimitive)?.doubleOrNull ?: 0.0
                        Bewegung(s(0), s(1), s(2), z(3), z(4))
                    },
                )
            }.sortedBy { it.stichtag }
            val w = v["woche"] as JsonObject
            val t = (w["t"] as JsonArray).map { iso((it as JsonPrimitive).content) }
            fun seriesOf(n: String) = (w[n] as JsonArray).mapIndexedNotNull { i, x -> (x as JsonPrimitive).doubleOrNull?.let { t.getOrNull(i)?.let { tt -> tt to it } } }
            Investor(quartale, seriesOf("usd"), seriesOf("eur"))
        }
        Datei(stand, inv)
    }.getOrDefault(Datei(0L, emptyMap()))

    // Markers of purchases and sales per quarter (at the reference date), with the largest movements in the text.
    fun quarterMarks(inv: Investor, text: (Quartal, List<Bewegung>, Boolean) -> String): List<Triple<Long, String, Boolean>> =
        inv.quartale.drop(1).flatMap { q ->
            listOf(true, false).mapNotNull { kauf ->
                val b = q.bewegungen.filter { it.kauf == kauf }.sortedByDescending { kotlin.math.abs(it.usd) }
                if (b.isEmpty()) null else Triple(q.stichtag, text(q, b, kauf), kauf)
            }
        }

    // Continue the series after its last point: gewichte (symbol, share at the reference date stichtag) drift with
    // the daily closing prices; from the last point of the series its value is carried on with the change of these
    // holdings. Prices in trading currency (US dollars), result in the same currency as reihe in USD.
    fun rollForward(reihe: Reihe, stichtag: Long, gewichte: List<Pair<String, Double>>, kurse: Map<String, List<Candle>>): Reihe {
        if (reihe.isEmpty()) return reihe
        val ende = dayOf(reihe.last().first)
        val nutzbar = gewichte.mapNotNull { (k, w) ->
            val m = cardOf(kurse[k] ?: return@mapNotNull null)
            val p0 = priceOnDay(m, dayOf(stichtag)) ?: return@mapNotNull null
            Triple(m, w / p0, k)
        }
        if (nutzbar.isEmpty()) return reihe
        fun valueFor(d: Long) = nutzbar.sumOf { (m, f, _) -> (priceOnDay(m, d) ?: 0.0) * f }
        val basis = valueFor(ende).takeIf { it > 0 } ?: return reihe
        val tage = nutzbar.flatMap { it.first.keys.filter { d -> d > ende } }.toSortedSet()
        if (tage.isEmpty()) return reihe
        val letzter = reihe.last().second
        // Weekly like the file, plus the last day
        val aus = ArrayList(reihe)
        var zuletzt = ende
        for (d in tage) {
            if (d - zuletzt >= 7 || d == tage.last()) {
                aus += ms(d) to letzter * valueFor(d) / basis
                zuletzt = d
            }
        }
        return aus
    }

    // Representatives from single transactions

    // A transaction for the history: amount in US dollars, ganz = complete sale.
    data class Handel(
        val t: Long, val kuerzel: String, val name: String, val kauf: Boolean, val betrag: Double, val ganz: Boolean, val option: Boolean,
        // Option with strike and expiry; it has its own value in the history.
        val derivat: Derivate.Derivat? = null,
        // Day of the filing (ms); 0 = unknown. For the calculation „from the filing day“.
        val gemeldet: Long = 0L,
        // Additional entry for the option that an exercise closes; it does not count as a separately reported transaction.
        val ausuebung: Boolean = false,
        // Reported as partial sale (Partial Sale); only for the label of the marker, the calculation uses ganz.
        val teil: Boolean = false,
    ) {
        // Position in the history: valuable options on their own, everything else (including options without details) under the symbol.
        val position: String get() = derivat?.takeIf { it.bewertbar }?.schluessel ?: kuerzel
    }

    data class KongressVerlauf(
        // Value index in US dollars starting at 100, one point per trading day.
        val reihe: Reihe,
        // Transactions that are included (with price).
        val handel: List<Handel>,
        // Transactions without prices (unknown symbol).
        val ohneKurs: Int,
        // Sales of securities that were not purchased in the period.
        val ohneBestand: Int,
        // Holdings at the end: symbol and share.
        val bestand: List<Pair<String, Double>>,
        // Own note below the graph.
        val hinweis: String? = null,
        // Holdings at the end with value and cost basis in US dollars, per underlying.
        val werte: List<Wert> = emptyList(),
        // Value index of the same transactions if one buys only on the filing day (later than the trading day); empty without filing days.
        val abMeldung: Reihe = emptyList(),
        // Number of reported transactions from which the history is computed (without ones filed twice); -1 = not set.
        val gemeldet: Int = -1,
        // Sales reported as full sale but far below the estimated holdings and therefore computed as partial sale.
        val unstimmig: Int = 0,
    ) {
        // Reported transactions with a price in the history; the option for an exercise is not counted (never more than reported).
        val imVerlauf: Int get() = handel.count { !it.ausuebung }
    }

    // Gap between replicating on the trading day and on the filing day (since the common start of both series).
    data class MeldeAbstand(val ab: Long, val handelstag: Double, val meldetag: Double, val abstandPunkte: Double)

    // Gap in percentage points from the returns rounded to one decimal, as the card shows them: that way the
    // difference of the two numbers stated is always correct.
    fun shownGap(a: MeldeAbstand): Double = Math.round(a.handelstag * 1000) / 10.0 - Math.round(a.meldetag * 1000) / 10.0

    // Total returns of both series in the common period (from the later start); null without two points per series.
    // Gap in percentage points: trading day minus filing day. Small means the portfolio can be replicated well after the filing.
    fun disclosureGap(handelstag: Reihe, meldetag: Reihe): MeldeAbstand? {
        if (handelstag.size < 2 || meldetag.size < 2) return null
        val ab = maxOf(handelstag.first().first, meldetag.first().first)
        fun overallOf(r: Reihe): Double? = windowOf(r, ab).takeIf { it.size >= 2 }?.let { it.last().second / it.first().second - 1.0 }
        val a = overallOf(handelstag) ?: return null
        val b = overallOf(meldetag) ?: return null
        return MeldeAbstand(ab, a, b, (a - b) * 100.0)
    }

    // Estimated position at the end: value and cost basis (purchase amounts, reduced proportionally for partial sales) in US dollars.
    data class Wert(
        val kuerzel: String, val name: String, val usd: Double, val einstand: Double, val optionUsd: Double = 0.0,
        // Breakdown by stock and individual options, largest first (for the sub-branches of the current positions).
        val teile: List<Teil> = emptyList(),
    )

    // Part of a position: derivat null for the stock itself (also options without strike and expiry).
    data class Teil(val derivat: Derivate.Derivat?, val usd: Double, val einstand: Double)

    // Estimated net value of the stocks, ETFs and options with symbol from the reported transactions (without bonds):
    // per symbol purchases minus sales by the middle of the range. Chronological, purchases first on the same day, and never below zero
    // after each sale: whoever sells shares that were already in the portfolio before the data does not push later purchases
    // into the negative (like CopyUebersicht.bestaende). Serves as the total amount for precomputed holdings (President), whose file
    // carries only percentage shares of the stocks and ETFs.
    fun stockNetUsd(geschaefte: List<Kongress.Geschaeft>): Double {
        val arten = setOf("ST", "EF", "OP", "OT")
        val netto = HashMap<String, Double>()
        val sortiert = geschaefte.sortedWith(compareBy<Kongress.Geschaeft> { it.datum }.thenByDescending { it.kauf })
        for (g in sortiert) {
            val kuerzel = g.kuerzel?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: continue
            if (g.art == Kongress.Art.TAUSCH || g.typ !in arten || g.mitte <= 0) continue
            val alt = netto[kuerzel] ?: 0.0
            netto[kuerzel] = if (g.kauf) alt + g.mitte else maxOf(0.0, alt - g.mitte)
        }
        return netto.values.sum()
    }

    // Estimated positions in US dollars from percentage shares and a total amount (e.g. the President's precomputed
    // holdings). einstand stays 0, so that no illusory gains are shown without a cost price.
    fun valuesFromHoldings(bestand: List<Pair<String, Double>>, gesamtUsd: Double, namen: Map<String, String> = emptyMap()): List<Wert> {
        if (gesamtUsd <= 0.0 || bestand.isEmpty()) return emptyList()
        return bestand.filter { it.second > 0.0 }
            .map { (kuerzel, anteil) -> Wert(kuerzel, namen[kuerzel] ?: kuerzel, anteil * gesamtUsd, 0.0) }
            .sortedByDescending { it.usd }
    }

    fun toPortfolioTrade(g: Kongress.Geschaeft): Handel? {
        val d = Derivate.aus(g)
        // Structured products have no price; options from paper filings name the underlying only in the name
        if (d?.art == Derivate.Art.STRUKTUR) return null
        val k = g.kuerzel ?: d?.takeIf { it.bewertbar }?.basis ?: return null
        if (g.art == Kongress.Art.TAUSCH || g.typ !in setOf("ST", "OP", "EF", "OT")) return null
        if (g.datum <= 0L || g.mitte <= 0) return null
        return Handel(g.datum, k, g.wert, g.kauf, g.mitte, g.art == Kongress.Art.VERKAUF, g.typ == "OP" || d != null, d?.takeIf { it.bewertbar }, g.oeffentlich, teil = g.art == Kongress.Art.TEILVERKAUF)
    }

    // Transactions of several filings without duplicates: the same row from a second filing (re-submission) counts once,
    // identical rows within one filing are separate transactions (several lots on the same day) and all remain.
    fun deduplicateHeatmap(meldungen: List<List<Handel>>): List<Handel> {
        val gesehen = HashSet<String>()
        val aus = ArrayList<Handel>()
        for (m in meldungen) {
            val zaehler = HashMap<String, Int>()
            for (h in m) {
                val k = "${h.t}|${h.position}|${h.kauf}|${h.betrag}|${h.option}"
                val n = (zaehler[k] ?: 0) + 1
                zaehler[k] = n
                if (gesehen.add("$k|$n")) aus += h
            }
        }
        return aus
    }

    // Transactions for the history; a stock purchase by exercise additionally closes the option.
    fun toPortfolioTrades(g: Kongress.Geschaeft): List<Handel> {
        val h = toPortfolioTrade(g) ?: return emptyList()
        val o = Derivate.exerciseProbability(g) ?: return listOf(h)
        return listOf(Handel(g.datum, h.kuerzel, g.wert, kauf = false, betrag = g.mitte, ganz = true, option = true, derivat = o, gemeldet = g.oeffentlich, ausuebung = true), h)
    }

    // Share of the holding's value from which a sale reported as full sale is also computed as a full sale.
    const val VOLLVERKAUF_AB = 0.5

    // Time-weighted history as for funds: purchases and sales do not change the index, only the price development
    // of the securities held does. A purchase acquires amount / closing price of the day (or of the last trading day before) units,
    // a partial sale gives up amount / price units (at most the holding), a sale everything. Without holdings the
    // index stands still. kurse per symbol in trading currency. Options with strike and expiry get their own
    // price series from the underlying (Derivate.reihe).
    fun congressOf(handel: List<Handel>, kurse: Map<String, List<Candle>>, bis: Long): KongressVerlauf? {
        val karten = HashMap<String, TreeMap<Long, Double>>()
        for (h in handel.map { it.kuerzel }.distinct()) kurse[h]?.takeIf { it.isNotEmpty() }?.let { karten[h] = cardOf(it) }
        for (h in handel) {
            val d = h.derivat ?: continue
            if (h.position !in karten) karten[h.kuerzel]?.let { basis -> Derivate.seriesOf(d, basis).takeIf { it.isNotEmpty() }?.let { karten[h.position] = it } }
        }
        val mitKurs = handel.filter { h -> karten[h.position]?.let { priceOnDay(it, dayOf(h.t)) ?: it.ceilingEntry(dayOf(h.t))?.value } != null }
            .sortedBy { it.t }
        val ohneKurs = handel.count { !it.ausuebung } - mitKurs.count { !it.ausuebung }
        val ersterKauf = mitKurs.firstOrNull { it.kauf } ?: return KongressVerlauf(emptyList(), mitKurs, ohneKurs, 0, emptyList())
        val start = dayOf(ersterKauf.t)
        val ende = dayOf(bis)
        val tage = karten.values.flatMap { m -> m.subMap(start, true, ende, true).keys }.toSortedSet().toList()
        if (tage.isEmpty()) return null
        val stueck = HashMap<String, Double>()
        val kosten = HashMap<String, Double>()
        val letzter = HashMap<String, Double>()
        var index = 100.0
        var vorher = 0.0
        var ohneBestand = 0
        var unstimmig = 0
        var i = mitKurs.indexOf(ersterKauf)
        val reihe = ArrayList<Pair<Long, Double>>()
        fun valueFor() = stueck.entries.sumOf { (k, n) -> n * (letzter[k] ?: 0.0) }
        for (d in tage) {
            for ((k, m) in karten) m[d]?.let { letzter[k] = it }
            val vor = valueFor()
            if (vorher > 0) index *= vor / vorher
            while (i < mitKurs.size && dayOf(mitKurs[i].t) <= d) {
                val h = mitKurs[i++]
                val p = h.position
                val m = karten.getValue(p)
                val kurs = priceOnDay(m, dayOf(h.t)) ?: m.ceilingEntry(dayOf(h.t))!!.value
                if (letzter[p] == null) letzter[p] = kurs
                val hat = stueck[p] ?: 0.0
                if (h.kauf) { stueck[p] = hat + h.betrag / kurs; kosten[p] = (kosten[p] ?: 0.0) + h.betrag }
                else if (hat <= 1e-9) ohneBestand++
                else {
                    // A full sale whose amount is below half of the holding's value does not fit the filings
                    // (amounts are ranges, holdings estimates): it is computed as a partial sale and counted.
                    val teilweise = h.ganz && !h.ausuebung && h.betrag < VOLLVERKAUF_AB * hat * kurs
                    if (teilweise) unstimmig++
                    val rest = if (h.ganz && !teilweise) 0.0 else (hat - h.betrag / kurs).coerceAtLeast(0.0)
                    stueck[p] = rest
                    kosten[p] = (kosten[p] ?: 0.0) * (rest / hat)
                }
            }
            vorher = valueFor()
            reihe += ms(d) to index
        }
        val summe = valueFor()
        // Options count in the holdings under their underlying
        val basisVon = mitKurs.associate { it.position to it.kuerzel }
        val bestand = if (summe <= 0) emptyList() else stueck.filterValues { it > 1e-9 }
            .map { (k, n) -> (basisVon[k] ?: k) to n * (letzter[k] ?: 0.0) / summe }
            .groupBy({ it.first }, { it.second }).map { (k, l) -> k to l.sum() }
            .filter { it.second > 0 }.sortedByDescending { it.second }
        val namen = mitKurs.associate { it.kuerzel to it.name }
        val derivatVon = mitKurs.filter { it.derivat?.bewertbar == true }.associate { it.position to it.derivat!!.copy(kontrakte = null) }
        val werte = stueck.filterValues { it > 1e-9 }.entries
            .groupBy({ basisVon[it.key] ?: it.key }, { Teil(derivatVon[it.key], it.value * (letzter[it.key] ?: 0.0), kosten[it.key] ?: 0.0) })
            .map { (k, l) ->
                Wert(
                    k, namen[k] ?: k, l.sumOf { it.usd }, l.sumOf { it.einstand }, l.filter { it.derivat != null }.sumOf { it.usd },
                    l.filter { it.usd > 0 }.sortedByDescending { it.usd },
                )
            }
            .filter { it.usd > 0 }.sortedByDescending { it.usd }
        return KongressVerlauf(reihe, mitKurs, ohneKurs, ohneBestand, bestand, werte = werte, unstimmig = unstimmig)
    }

    // Convert and compare series

    // Prices as a map day -> closing price.
    fun cardOf(kerzen: List<Candle>): TreeMap<Long, Double> = TreeMap<Long, Double>().apply {
        kerzen.forEach { if (it.close.isFinite() && it.close > 0) put(dayOf(it.t), it.close) }
    }

    // Closing price on day d or on the last trading day before it.
    fun priceOnDay(m: TreeMap<Long, Double>, d: Long): Double? = m.floorEntry(d)?.value

    // Series of daily closing prices, one point per trading day, e.g. for comparison indices.
    fun seriesFromPrices(kerzen: List<Candle>): Reihe = cardOf(kerzen).map { (d, v) -> ms(d) to v }

    // Series with all candles at their resolution (minutes, hours) without combining them per day. For a
    // portfolio that is only one or two days old, otherwise only one point per comparison value and no line would remain.
    fun seriesFromCandles(kerzen: List<Candle>): Reihe =
        kerzen.filter { it.close.isFinite() && it.close > 0 }.sortedBy { it.t }.map { it.t to it.close }

    // Convert a series from von to nach with the rate fx (US dollars per euro) of each day; before the
    // first known rate the first one applies. Without rates the series stays as it is.
    fun convertAmount(reihe: Reihe, von: Waehrung, nach: Waehrung, fx: List<Candle>): Reihe {
        if (von == nach || reihe.isEmpty()) return reihe
        // [0.90] Currency candles by trading day (summer 23:00 UTC of the previous day), as for the purchase value in KaufTagKurs
        val m = app.tryfolio.engine.KaufTagKurs.tradingDayMap(fx)
        if (m.isEmpty()) return reihe
        return reihe.map { (t, v) ->
            val k = priceOnDay(m, dayOf(t)) ?: m.firstEntry().value
            t to if (nach == Waehrung.EUR) v / k else v * k
        }
    }

    // Section from von (ms), set to 100 at the first point; if von is before the series, from its start.
    fun windowOf(reihe: Reihe, von: Long): Reihe {
        val ab = reihe.dropWhile { it.first < von }
        // Value at the start of the period: last point before it, so that all lines start at 100 on the same day
        val vorher = reihe.lastOrNull { it.first <= von }
        val basis = (vorher?.second ?: ab.firstOrNull()?.second)?.takeIf { it > 0 } ?: return emptyList()
        val start = if (vorher != null && (ab.isEmpty() || ab.first().first > von)) listOf(von to vorher.second) else emptyList()
        return (start + ab).map { (t, v) -> t to v / basis * 100.0 }
    }

    data class Kennzahlen(val gesamt: Double, val proJahr: Double?, val maxVerlust: Double, val schwankung: Double?)

    // Total return, return per year (from about one year), largest drawdown from the high and volatility per year.
    fun metricsFor(reihe: Reihe): Kennzahlen? {
        if (reihe.size < 2) return null
        val a = reihe.first().second
        val e = reihe.last().second
        if (a <= 0) return null
        val tage = (reihe.last().first - reihe.first().first) / 86_400_000.0
        var hoch = a
        var verlust = 0.0
        val renditen = ArrayList<Double>()
        for (i in reihe.indices) {
            val v = reihe[i].second
            hoch = maxOf(hoch, v)
            verlust = minOf(verlust, v / hoch - 1)
            if (i > 0 && reihe[i - 1].second > 0) renditen += v / reihe[i - 1].second - 1
        }
        val abstand = tage / (reihe.size - 1).coerceAtLeast(1)
        val schwankung = if (renditen.size >= 8 && abstand > 0) {
            val m = renditen.average()
            sqrt(renditen.sumOf { (it - m) * (it - m) } / (renditen.size - 1)) * sqrt(365.25 / abstand)
        } else null
        return Kennzahlen(
            gesamt = e / a - 1,
            proJahr = if (tage >= 330) (e / a).pow(365.25 / tage) - 1 else null,
            maxVerlust = verlust,
            schwankung = schwankung,
        )
    }
}
