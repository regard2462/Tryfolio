package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.max

// Learning pages „Wirkt das?“ [0.76]: review of insider cluster purchases (bundled computation), log of the
// cash-secured puts with the highest return (nominal against realized, from installation on the device), figure for
// „Kongress kopieren“ and the IPO statistics of Jay R. Ritter. Pure computation and reading, display in DoesItWorkScreen.
object WirktDas {

    private val json = Json { ignoreUnknownKeys = true }
    private const val TAG_S = 86_400L

    // ------------------------------------------------------------ Insider clusters

    @Serializable
    data class ClusterJahr(val j: Int, val n: Int, val r: Double, val i: Double, val t: Double)

    @Serializable
    data class Extrem(val k: String, val f: String, val r: Double)

    // Result of the computation tools/sec/cluster_rueckschau.py. Returns as a fraction (0.04 = 4 %). kurve: per trading day
    // [day, cluster, index] averaged over all clusters.
    @Serializable
    data class Cluster(
        val stand: String, val ab: String, val halten: Int, val fenster: Int, val mindest: Int,
        val cluster: Int, val ausgewertet: Int, val ohneKurse: Int = 0, val offen: Int = 0,
        val rendite: Double, val index: Double, val median: Double, val indexMedian: Double, val treffer: Double,
        val schlechtester: Extrem, val bester: Extrem,
        val jahre: List<ClusterJahr>, val kurve: List<List<Double>>,
    )

    fun parseCluster(text: String): Cluster? = runCatching {
        json.decodeFromString(Cluster.serializer(), text).takeIf { it.ausgewertet > 0 && it.jahre.isNotEmpty() && it.kurve.size >= 2 && it.kurve.all { p -> p.size == 3 } }
    }.getOrNull()

    // ------------------------------------------------------------ Cash-secured puts

    // A logged put: stock, time (ms), expiry (seconds), strike price, premium (bid price), price of the stock
    // and annualized return at the time of recording; schluss is the closing price at expiry, null while it is pending.
    @Serializable
    data class Put(
        val s: String, val am: Long, val verfall: Long, val strike: Double, val praemie: Double, val kurs: Double,
        val jahr: Double, val schluss: Double? = null,
    ) {
        val tage: Int get() = max(1, ((verfall - am / 1000) / TAG_S).toInt())

        // Premium per strike price up to expiry.
        val nominal: Double get() = praemie / strike

        // Premium minus loss on exercise (strike price minus closing price, never below zero) per strike price.
        val realisiert: Double? get() = schluss?.let { (praemie - max(0.0, strike - it)) / strike }
    }

    @Serializable
    private data class Datei(val format: Int = 1, val eintraege: List<Put> = emptyList())

    const val HOECHSTENS = 3000
    const val JE_LAUF = 5

    fun parsePutLog(text: String): List<Put>? = runCatching {
        json.decodeFromString(Datei.serializer(), text).takeIf { it.format == 1 }?.eintraege
    }.getOrNull()

    fun serializePutLog(liste: List<Put>): String =
        json.encodeToString(Datei.serializer(), Datei(1, liste.sortedBy { it.am }.takeLast(HOECHSTENS)))

    // The put with the highest annualized return from a stock's chain (selection and computation as in the
    // cash-secured put calculator of the option card); null without a chain or a put with a bid price.
    fun bestPut(symbol: String, kurs: Double, kontrakte: List<Optionsanalyse.Kontrakt>, jetztMs: Long): Put? {
        val st = Optionsanalyse.optionWritersCard(kurs, kontrakte, jetztMs / 1000) ?: return null
        val z = st.puts.maxByOrNull { it.jahr } ?: return null
        if (!(z.strike > 0 && z.praemie > 0)) return null
        return Put(symbol, jetztMs, st.verfall, z.strike, z.praemie, kurs, z.jahr)
    }

    // The JE_LAUF puts with the highest annual return from the hits per stock, without already logged ones
    // (same stock, expiry and strike price).
    fun selectItems(kandidaten: List<Put>, vorhanden: List<Put>): List<Put> =
        kandidaten.filter { k -> vorhanden.none { it.s == k.s && it.verfall == k.verfall && it.strike == k.strike } }
            .sortedByDescending { it.jahr }.take(JE_LAUF)

    // Due at expiry and still without a closing price: only one and a half days after the expiry day.
    fun dueOnes(p: Put, jetztMs: Long): Boolean = p.schluss == null && jetztMs >= p.verfall * 1000 + 36 * 3_600_000L

    data class Bilanz(
        val gesamt: Int, val offen: Int, val fertig: Int,
        // Mean annualized return, nominal at recording against realized at expiry (only closed ones)
        val nominalJahr: Double?, val realisiertJahr: Double?,
        // Mean per put over the term
        val nominal: Double?, val realisiert: Double?,
        // Share of the closed puts that brought a net loss, and the worst one
        val verlustAnteil: Double?, val schlechtester: Double?,
    )

    fun balanceOf(liste: List<Put>): Bilanz {
        val fertig = liste.filter { it.realisiert != null }
        if (fertig.isEmpty()) return Bilanz(liste.size, liste.size, 0, null, null, null, null, null, null)
        fun yearFor(r: Double, p: Put) = r * 365.0 / p.tage
        val real = fertig.map { it.realisiert!! }
        return Bilanz(
            liste.size, liste.size - fertig.size, fertig.size,
            fertig.map { yearFor(it.nominal, it) }.average(), fertig.map { yearFor(it.realisiert!!, it) }.average(),
            fertig.map { it.nominal }.average(), real.average(),
            real.count { it < 0 }.toDouble() / real.size, real.min(),
        )
    }

    // The stocks whose puts are logged: liquid US securities with a broad option chain.
    val UNIVERSUM = listOf(
        "AAPL", "MSFT", "NVDA", "AMZN", "GOOGL", "META", "TSLA", "AMD", "NFLX", "AVGO", "JPM", "BAC", "XOM", "CVX", "PFE",
        "KO", "PEP", "WMT", "DIS", "INTC", "CSCO", "ORCL", "CRM", "UBER", "PLTR", "COIN", "SOFI", "F", "T", "MU",
    )

    // After this many hours the page may record new puts again.
    const val ABSTAND_STUNDEN = 20

    fun shouldRecordAgain(liste: List<Put>, jetztMs: Long): Boolean {
        val letzte = liste.maxOfOrNull { it.am } ?: return true
        return jetztMs - letzte >= ABSTAND_STUNDEN * 3_600_000L || letzte > jetztMs + 60_000L
    }

    // ------------------------------------------------------------ Copying Congress

    // Difference between the annual return of the strategy „Kongress kauft“ and the S&P 500 in percentage points; null if one
    // of the two returns is missing.
    fun congressGap(s: KongressAuswertung.Strategie): Double? {
        val a = s.renditePa ?: return null
        val b = s.vergleichPa ?: return null
        return (a - b) * 100.0
    }

    // ------------------------------------------------------------ IPO statistics

    // One row per year from the tables of Jay R. Ritter. Percentages as percent (14.3 = 14.3 %): t1 mean
    // return on the first day, neg share with a loss on the first day, j1 and j3 mean return after one and three years from
    // the first close, m3 the three years minus the market; null where the years are not yet over.
    @Serializable
    data class IpoJahr(val j: Int, val n: Int, val t1: Double, val neg: Double, val j1: Double? = null, val j3: Double? = null, val m3: Double? = null)

    @Serializable
    data class Ipo(val quelle: String = "", val jahre: List<IpoJahr>)

    fun parseIpoStudy(text: String): Ipo? = runCatching { json.decodeFromString(Ipo.serializer(), text).takeIf { it.jahre.isNotEmpty() } }.getOrNull()

    // Overall values over all years, weighted by number of IPOs; m3 only over years with a value, m3Anteil is the
    // share of these years with a negative value.
    data class IpoGesamt(val von: Int, val bis: Int, val n: Int, val t1: Double, val neg: Double, val m3: Double?, val m3Anteil: Double?)

    fun ipoTotals(i: Ipo): IpoGesamt {
        val n = i.jahre.sumOf { it.n }
        val mit = i.jahre.filter { it.m3 != null }
        val nm = mit.sumOf { it.n }
        return IpoGesamt(
            i.jahre.minOf { it.j }, i.jahre.maxOf { it.j }, n,
            i.jahre.sumOf { it.t1 * it.n } / n, i.jahre.sumOf { it.neg * it.n } / n,
            if (nm > 0) mit.sumOf { it.m3!! * it.n } / nm else null,
            if (mit.isNotEmpty()) mit.count { it.m3!! < 0 }.toDouble() / mit.size else null,
        )
    }

    // Largest amount of a series, for the length of the bars.
    fun spreadOf(werte: List<Double>): Double = max(1e-9, werte.maxOfOrNull { abs(it) } ?: 0.0)
}
