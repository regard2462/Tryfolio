package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

// Short-term price patterns on daily closing prices (0.78), for the scan in the stock finder. Every pattern is a fixed
// rule on the closing prices up to the checked day; later prices do not enter. Plus the review: how the assets
// continued after the first day of a pattern, against all assets of the same day.
object KursScan {

    enum class Muster { HOCH20, FLAGGE, UEBER_SCHNITT20, RSI_UEBERVERKAUFT, RSI_UMKEHR }

    // New high: close above all closes of the 20 trading days before.
    const val HOCH_TAGE = 20
    // Flag: more than 10 % rise in 10 trading days, then 5 closes within a range of at most 5 %.
    const val FLAGGE_ANSTIEG_TAGE = 10
    const val FLAGGE_ANSTIEG = 10.0
    const val FLAGGE_RUHE_TAGE = 5
    const val FLAGGE_SPANNE = 5.0
    const val SCHNITT_TAGE = 20
    const val RSI_TAGE = 14
    const val RSI_GRENZE = 30.0
    // Review: return over this many trading days after the pattern; below that no statement.
    const val HORIZONT = 20
    const val MIN_FAELLE = 30
    // A series needs at least this many closing prices so that the RSI has settled.
    const val MIN_KURSE = 60

    // One price series with the auxiliary series, computed once. Only series with consistently positive, finite closes.
    class Reihe(val schluss: List<Double>) {
        val gueltig: Boolean = schluss.all { it.isFinite() && it > 0 }
        val rsi: List<Double?> by lazy { Indikatoren.rsi(schluss, RSI_TAGE) }
        val schnitt: List<Double?> by lazy { Indikatoren.sma(schluss, SCHNITT_TAGE) }
    }

    // Metric of the pattern on day i, null without a match:
    // HOCH20 distance to the old high in percent, FLAGGE rise before it in percent, UEBER_SCHNITT20 distance to the
    // average in percent, the RSI patterns the RSI of the day.
    fun matchFor(m: Muster, r: Reihe, i: Int): Double? {
        val c = r.schluss
        if (!r.gueltig || i < 0 || i >= c.size) return null
        return when (m) {
            Muster.HOCH20 -> {
                if (i < HOCH_TAGE) return null
                var hoch = 0.0
                for (k in i - HOCH_TAGE until i) if (c[k] > hoch) hoch = c[k]
                if (c[i] > hoch) (c[i] / hoch - 1.0) * 100.0 else null
            }
            Muster.FLAGGE -> {
                val ende = i - FLAGGE_RUHE_TAGE
                val start = ende - FLAGGE_ANSTIEG_TAGE
                if (start < 0) return null
                val anstieg = (c[ende] / c[start] - 1.0) * 100.0
                if (!(anstieg > FLAGGE_ANSTIEG)) return null
                var hoch = c[ende + 1]
                var tief = c[ende + 1]
                for (k in ende + 1..i) { if (c[k] > hoch) hoch = c[k]; if (c[k] < tief) tief = c[k] }
                if ((hoch / tief - 1.0) * 100.0 <= FLAGGE_SPANNE) anstieg else null
            }
            Muster.UEBER_SCHNITT20 -> {
                if (i < 1) return null
                val gestern = r.schnitt[i - 1] ?: return null
                val heute = r.schnitt[i] ?: return null
                if (c[i - 1] < gestern && c[i] > heute) (c[i] / heute - 1.0) * 100.0 else null
            }
            Muster.RSI_UEBERVERKAUFT -> r.rsi[i]?.takeIf { it < RSI_GRENZE }
            Muster.RSI_UMKEHR -> {
                if (i < 1) return null
                val gestern = r.rsi[i - 1] ?: return null
                if (gestern < RSI_GRENZE && c[i] > c[i - 1]) r.rsi[i] else null
            }
        }
    }

    // Range of the last five closes in percent (addition to the flag).
    fun quietRange(c: List<Double>, i: Int): Double? {
        if (i - FLAGGE_RUHE_TAGE + 1 < 0 || i >= c.size) return null
        val teil = c.subList(i - FLAGGE_RUHE_TAGE + 1, i + 1)
        val tief = teil.min()
        return if (tief > 0) (teil.max() / tief - 1.0) * 100.0 else null
    }

    data class Fund(val muster: Muster, val kennzahl: Double)

    // All patterns on the last day of the series; empty if the series is too short or faulty.
    fun heute(schluss: List<Double>): List<Fund> {
        if (schluss.size < MIN_KURSE) return emptyList()
        val r = Reihe(schluss)
        val i = schluss.size - 1
        return Muster.entries.mapNotNull { m -> matchFor(m, r, i)?.let { Fund(m, it) } }
    }

    // Change of the last close against the close before in percent.
    fun latestDailyChange(schluss: List<Double>): Double? {
        val n = schluss.size
        if (n < 2 || !(schluss[n - 2] > 0) || !schluss[n - 1].isFinite()) return null
        return (schluss[n - 1] / schluss[n - 2] - 1.0) * 100.0
    }

    // Review of a pattern: cases, mean return afterwards and the mean return of all assets over the same
    // days, both in percent.
    @Serializable
    data class Bilanz(val faelle: Int, val mittel: Double, val markt: Double) {
        val mehr: Double get() = mittel - markt
    }

    // How it continued over horizont trading days after the first day of a pattern. Per series timestamps (ms) and
    // closes. A case counts only on the first day of a run of match days, so that a pattern that holds for days does
    // not count multiple times. Comparison is the average of all series with the same calendar day, start and end alike.
    // Without costs, without dividends, with the assets chosen today (assets that no longer exist are missing).
    fun lookBack(reihen: Collection<Pair<List<Long>, List<Double>>>, horizont: Int = HORIZONT): Map<Muster, Bilanz> {
        val brauchbar = reihen.filter { (t, c) -> t.size == c.size && c.size >= MIN_KURSE + horizont }.map { (t, c) -> t to Reihe(c) }.filter { it.second.gueltig }
        if (brauchbar.isEmpty()) return emptyMap()
        fun dayOf(ms: Long) = ms.floorDiv(86_400_000L)
        // Return of all assets per start day: sum and count
        val markt = HashMap<Long, DoubleArray>()
        for ((t, r) in brauchbar) {
            val c = r.schluss
            for (i in MIN_KURSE - 1 until c.size - horizont) {
                val s = markt.getOrPut(dayOf(t[i])) { DoubleArray(2) }
                s[0] += c[i + horizont] / c[i] - 1.0
                s[1] += 1.0
            }
        }
        val summe = HashMap<Muster, DoubleArray>()
        for ((t, r) in brauchbar) {
            val c = r.schluss
            for (m in Muster.entries) {
                var vorher = matchFor(m, r, MIN_KURSE - 2) != null
                for (i in MIN_KURSE - 1 until c.size - horizont) {
                    val jetzt = matchFor(m, r, i) != null
                    if (jetzt && !vorher) {
                        val mk = markt[dayOf(t[i])]
                        if (mk != null && mk[1] > 0) {
                            val s = summe.getOrPut(m) { DoubleArray(3) }
                            s[0] += c[i + horizont] / c[i] - 1.0
                            s[1] += mk[0] / mk[1]
                            s[2] += 1.0
                        }
                    }
                    vorher = jetzt
                }
            }
        }
        return summe.mapValues { (_, s) -> Bilanz(s[2].toInt(), s[0] / s[2] * 100.0, s[1] / s[2] * 100.0) }
    }

    // One asset for the selection: price in euros, mean daily volume in units, market capitalisation; null = unknown.
    data class Kandidat(val symbol: String, val kurs: Double?, val volumen: Double?, val boersenwert: Double?)

    // Default values and levels of the liquidity filter.
    const val MIN_KURS = 5.0
    const val MIN_VOLUMEN = 200_000.0
    val KURS_STUFEN = listOf(0.0, 1.0, 5.0, 10.0, 20.0, 50.0)
    val VOLUMEN_STUFEN = listOf(0.0, 50_000.0, 200_000.0, 500_000.0, 1_000_000.0, 5_000_000.0)
    // A scan checks at most this many assets of the market (20 per fetch), plus at most this many own ones.
    const val HOECHSTENS = 400
    const val EIGENE_HOECHSTENS = 100

    // Whether an asset passes the filter: a limit above 0 requires a known number.
    fun isLiquid(k: Kandidat, minKurs: Double, minVolumen: Double): Boolean =
        (minKurs <= 0 || (k.kurs != null && k.kurs >= minKurs)) && (minVolumen <= 0 || (k.volumen != null && k.volumen >= minVolumen))

    // Assets of a scan: the own ones (portfolio and watchlist, without filter) first, then the liquid assets of the market,
    // largest by market capitalisation first, up to the upper limit.
    fun selectionOf(
        markt: List<Kandidat>, eigene: List<String>, minKurs: Double, minVolumen: Double,
        hoechstens: Int = HOECHSTENS, eigeneHoechstens: Int = EIGENE_HOECHSTENS,
    ): List<String> {
        val vorn = eigene.distinct().take(eigeneHoechstens)
        val schon = vorn.toHashSet()
        val rest = markt.asSequence().filter { it.symbol !in schon && isLiquid(it, minKurs, minVolumen) }
            .sortedByDescending { it.boersenwert ?: 0.0 }.map { it.symbol }.distinct().take(hoechstens).toList()
        return vorn + rest
    }

    // Fetches of a scan: 20 assets per fetch, already remembered series cost none.
    fun fetchCount(werte: Int, gemerkt: Int = 0, jeAbruf: Int = 20): Int = ((werte - gemerkt).coerceAtLeast(0) + jeAbruf - 1) / jeAbruf

    // One match of the scan. kurs in euros (null = unknown), tag: change of the last close in percent,
    // zusatz: for the flag the range of the last five closes.
    @Serializable
    data class Treffer(
        val symbol: String, val name: String, val muster: String, val kennzahl: Double, val zusatz: Double? = null,
        val kurs: Double? = null, val tag: Double? = null,
    )

    // Result of a scan: market, time, filter, how many assets were checked and how many remained without prices.
    @Serializable
    data class Stand(
        val universum: String, val zeit: Long, val minKurs: Double, val minVolumen: Double,
        val geprueft: Int = 0, val ohneKurse: Int = 0, val treffer: List<Treffer> = emptyList(),
        val bilanz: Map<String, Bilanz> = emptyMap(),
    ) {
        fun forItem(m: Muster): List<Treffer> = treffer.filter { it.muster == m.name }
        fun patternRecordFor(m: Muster): Bilanz? = bilanz[m.name]?.takeIf { it.faelle >= MIN_FAELLE }
    }

    // Matches of an asset from its series.
    fun patternHitsFor(symbol: String, name: String, schluss: List<Double>, kursEuro: Double?): List<Treffer> {
        val funde = heute(schluss)
        if (funde.isEmpty()) return emptyList()
        val tag = latestDailyChange(schluss)
        return funde.map { f ->
            Treffer(
                symbol, name, f.muster.name, f.kennzahl,
                zusatz = if (f.muster == Muster.FLAGGE) quietRange(schluss, schluss.size - 1) else null, kurs = kursEuro, tag = tag,
            )
        }
    }

    // Order in the list: the strongest signal first (lowest RSI, largest distance or rise).
    fun sortiert(m: Muster, l: List<Treffer>): List<Treffer> = when (m) {
        Muster.RSI_UEBERVERKAUFT, Muster.RSI_UMKEHR -> l.sortedBy { it.kennzahl }
        else -> l.sortedByDescending { it.kennzahl }
    }

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    // Stored results per market; older than seven days is dropped on writing.
    fun readFrom(text: String): Map<String, Stand> =
        runCatching { json.decodeFromString<Map<String, Stand>>(text) }.getOrDefault(emptyMap())

    fun writeOut(staende: Map<String, Stand>, jetzt: Long): String =
        json.encodeToString(MapSerializer(String.serializer(), Stand.serializer()), staende.filterValues { jetzt - it.zeit < 7 * 86_400_000L })
}
