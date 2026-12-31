package app.tryfolio.engine

import java.time.LocalDate
import java.time.ZoneOffset

// Pure calculation of the corrections from round 10, part a (security page, extended chart, commodities, copy trading, news).
// Without UI, so that it can be tested without network and device.
object Runde10a {

    // Date JJJJ-MM-TT as noon UTC (so the calendar day stays the same in every time zone); also before 1970. Null for an unreadable date.
    fun isoDayNoon(iso: String): Long? =
        runCatching { LocalDate.parse(iso.trim()).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()

    // Search terms for news on a cryptocurrency: name without currency suffix (Bitcoin USD, Bitcoin) and the
    // ticker with dollar sign (BTC from BTC-USD). Under the ticker Yahoo also delivers currency news.
    fun cryptoSearchTerms(name: String, symbol: String): List<String> {
        val basis = name.replace(Regex("(?i)\\s*[-/]?\\s*(usd|eur|usdt|chf|gbp)\\s*$"), "").trim()
        val kuerzel = symbol.substringBefore('-').substringBefore('/').uppercase()
        return listOfNotNull(
            basis.takeIf { it.length >= 3 },
            ("$" + kuerzel).takeIf { kuerzel.length >= 3 && kuerzel.all { c -> c.isLetter() } },
        ).distinct()
    }

    // Lines of an indicator below the chart that get a name: number of the line in the result and text key
    private val UNTEN: Map<String, List<Pair<Int, String>>> = mapOf(
        "adx" to listOf(0 to "ind.adx", 1 to "ind.plusDi", 2 to "ind.minusDi"),
        "aroon" to listOf(0 to "ind.aroonAuf", 1 to "ind.aroonAb"),
        "macd" to listOf(1 to "ind.macd", 2 to "ind.signal"),
        "stoch" to listOf(0 to "ind.stochK", 1 to "ind.stochD"),
    )

    // Lines of an indicator on the price chart that are named individually (the others carry the name of the indicator)
    private val KURS: Map<String, List<Pair<Int, String>>> = mapOf(
        "ichimoku" to listOf(0 to "ind.tenkan", 1 to "ind.kijun", 2 to "ind.spanA", 3 to "ind.spanB"),
    )

    // A trading venue whose last price is more than three days behind the freshest venue (venue without trading or without fetch)
    fun isOutdated(zeit: Long, neuste: Long): Boolean = zeit > 0 && neuste > 0 && neuste - zeit > 3L * 86_400_000L

    // Change of a heatmap tile: null without a price. A price exactly at yesterday's close whose exchange time is unknown
    // or older than one and a half days is not trading of today (placeholder) but "kein Kurs" (no price) and not "0,0 %".
    fun heatmapChange(q: app.tryfolio.data.Quote?, jetzt: Long = System.currentTimeMillis()): Double? {
        if (q == null || q.prevClose <= 0) return null
        val p = q.sitzungPct
        if (p == 0.0 && (q.marketTime <= 0L || jetzt - q.marketTime > 36L * 3_600_000L)) return null
        // Before the open without a previous close (the change is then only the placeholder 0): no price of today, no "0,0 %"
        if (p == 0.0 && (q.marketState.equals("PRE", true) || q.marketState.equals("PREPRE", true))) return null
        // Without trading today (no volume, or high and low equal because there is only one price) 0,0 % is the placeholder, not a movement:
        // the same stock thus showed 0,0 % in one card and +2,3 % in the other (Samsung)
        if (p == 0.0 && (q.volume <= 0.0 || (q.dayHigh > 0.0 && q.dayHigh == q.dayLow))) return null
        return p
    }

    private val THESAURIEREND = Regex("(?i)\\b(acc|accumulating|accumulation|thesaurierend|thes)\\b")

    // Whether the name of a fund indicates an accumulating ETF (Acc, Accumulating, thesaurierend)
    fun isAccumulatingFund(name: String): Boolean = THESAURIEREND.containsMatchIn(name)

    // Distance of the model value to the price, relative to the price, from the margin of safety (value minus price, divided by the value):
    // margin -1,66 means price = 2,66 times value, the value is 62 % below the price. Null for a margin from 1.
    fun upsideToPrice(marge: Double): Double? = if (marge.isFinite() && marge < 1.0) marge / (1.0 - marge) else null

    // Top edge of two labels at the right edge of a chart: each centered on its line end (mitteA, mitteB), with
    // heights hA and hB. If they touch, they move apart around their common center (with gap luecke); after that the
    // pair stays within the picture (hoehe) without the two overlapping again when bumping against the edge.
    fun labelPositions(mitteA: Float, hA: Float, mitteB: Float, hB: Float, hoehe: Float, luecke: Float): Pair<Float, Float> {
        val aOben = mitteA <= mitteB
        val h1 = if (aOben) hA else hB
        val h2 = if (aOben) hB else hA
        var y1 = (if (aOben) mitteA else mitteB) - h1 / 2
        var y2 = (if (aOben) mitteB else mitteA) - h2 / 2
        if (y2 < y1 + h1 + luecke) {
            val gesamt = h1 + luecke + h2
            val mitte = ((y1 + h1 / 2) + (y2 + h2 / 2)) / 2
            y1 = mitte - gesamt / 2
            y2 = y1 + h1 + luecke
        }
        val ende = y2 + h2
        if (ende > hoehe) { val d = ende - hoehe; y1 -= d; y2 -= d }
        if (y1 < 0f) { y2 -= y1; y1 = 0f }
        return if (aOben) y1 to y2 else y2 to y1
    }

    // Abbreviations in the names of option strategy funds in the filings (Opt Incm Strtgy) that are written out
    private val FONDS = mapOf("OPT" to "Option", "OPTN" to "Option", "INCM" to "Income", "STRTGY" to "Strategy", "STRG" to "Strategy")

    fun abbreviateFundTerms(name: String): String = name.split(' ').joinToString(" ") { w -> FONDS[w.uppercase().trimEnd('.')] ?: w }

    // Name of a source without the provider in front if the group already carries it as a heading:
    // "tagesschau.de / Maerkte" under "tagesschau" becomes "Maerkte".
    fun withoutProviderName(name: String, gruppe: String): String {
        val i = name.indexOf(" / ")
        if (i <= 0) return name
        val vor = name.substring(0, i).lowercase().removeSuffix(".de").removeSuffix(".com")
        val g = gruppe.lowercase()
        return if (g.isNotBlank() && (vor == g || vor.startsWith(g) || g.startsWith(vor))) name.substring(i + 3) else name
    }

    // Did a security move clearly more strongly than its market (more than one and a half times plus half a percentage point)?
    fun isStrongerThanMarket(prozent: Double, markt: Double): Boolean = kotlin.math.abs(prozent) > kotlin.math.abs(markt) * 1.5 + 0.5

    fun bottomNames(key: String): List<Pair<Int, String>>? = UNTEN[key]

    fun priceRowNames(key: String): List<Pair<Int, String>>? = KURS[key]
}
