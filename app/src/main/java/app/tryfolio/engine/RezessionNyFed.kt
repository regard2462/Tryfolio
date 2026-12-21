package app.tryfolio.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// Recession probability of the New York Fed from the yield curve (10-year yield minus 3 months), monthly from
// 1959, with the NBER column of the same file (months of a US recession as dated by the NBER). Shipped as
// assets/indikatoren/rezession_nyfed.json (tools/historie/holen.py rezession), renewable on the user's device from allmonth.xls.
// A row's probability applies to its month and comes from the yield curve twelve months earlier: the value
// seen in month k is in row k + 12. Months as the number jahr * 12 + monat - 1.
object RezessionNyFed {

    const val DATEI = "indikatoren/rezession_nyfed.json"
    const val ADRESSE = "https://www.newyorkfed.org/medialibrary/media/research/capital_markets/allmonth.xls"
    const val SEITE = "https://www.newyorkfed.org/research/capital_markets/ycfaq"
    const val BEDINGUNGEN = "https://www.newyorkfed.org/privacy/termsofuse"

    // Lead time of the model in months
    const val VORLAUF = 12

    // Threshold of the hit record in percent, window before the start of a recession (months in which one saw the value) and
    // gap up to which two phases above the threshold count as one
    const val SCHWELLE = 30.0
    const val FENSTER = 12
    const val RUHE = 6

    class Reihe(
        // first month of p
        val von: Int,
        // Probability in percent per month from von, null without a value
        val p: List<Double?>,
        // Recession months as ranges (first, last month)
        val nber: List<Pair<Int, Int>>,
        // last month with a known NBER column and last month with a yield curve
        val bisNber: Int,
        val stand: Int,
    ) {
        fun valueFor(m: Int): Double? = p.getOrNull(m - von)
        val bis: Int get() = von + p.size - 1
    }

    fun monthOf(jahr: Int, monat: Int) = jahr * 12 + monat - 1
    fun yearFor(m: Int) = m.floorDiv(12)
    fun monthOfYear(m: Int) = m.mod(12) + 1

    // "JJJJ-MM" as a month number
    fun monthOf(text: String): Int? {
        val t = text.trim()
        if (t.length < 7 || t[4] != '-') return null
        val j = t.substring(0, 4).toIntOrNull() ?: return null
        val mo = t.substring(5, 7).toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        return monthOf(j, mo)
    }

    // First day of the month in milliseconds (UTC)
    fun ms(m: Int): Long = java.time.LocalDate.of(yearFor(m), monthOfYear(m), 1).toEpochDay() * 86_400_000L

    private fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    fun readFrom(text: String): Reihe? = runCatching {
        val o = Json.parseToJsonElement(text) as? JsonObject ?: return null
        val von = o.text("von")?.let(::monthOf) ?: return null
        val p = (o["p"] as? JsonArray ?: return null).map { e -> if (e is JsonNull) null else (e as? JsonPrimitive)?.doubleOrNull }
        val nber = (o["nber"] as? JsonArray).orEmpty().mapNotNull { e ->
            val a = e as? JsonArray ?: return@mapNotNull null
            val x = (a.getOrNull(0) as? JsonPrimitive)?.content?.let(::monthOf) ?: return@mapNotNull null
            val y = (a.getOrNull(1) as? JsonPrimitive)?.content?.let(::monthOf) ?: return@mapNotNull null
            if (y < x) null else x to y
        }
        val bisNber = o.text("bisNber")?.let(::monthOf) ?: return null
        val stand = o.text("stand")?.let(::monthOf) ?: return null
        if (p.none { it != null }) return null
        Reihe(von, p, nber, bisNber, stand)
    }.getOrNull()

    // From the rows of allmonth.xls (XlsLeser.tabelle with six columns): date (month end as day since 1970), then
    // 10 years, 3 months, 3 months as bond-equivalent yield, spread, Rec_prob (fraction), NBER_Rec (0 or 1). Missing cells NaN.
    fun seriesFromTable(zeilen: List<Pair<Long, DoubleArray>>): Reihe? {
        if (zeilen.size < 24) return null
        val je = zeilen.associate { (tag, w) ->
            val d = java.time.LocalDate.ofEpochDay(tag)
            monthOf(d.year, d.monthValue) to w
        }
        val von = je.keys.min()
        val bis = je.keys.max()
        if (bis - von + 1 != je.size) return null
        fun numberFrom(w: DoubleArray?, i: Int) = w?.getOrNull(i)?.takeIf { it.isFinite() }
        val p = (von..bis).map { m -> numberFrom(je[m], 4)?.let { Math.round(it * 1000) / 10.0 } }
        val n = (von..bis).map { m -> numberFrom(je[m], 5) }
        val bisNber = (von..bis).lastOrNull { n[it - von] != null } ?: return null
        val stand = (von..bis).lastOrNull { numberFrom(je[it], 3) != null } ?: return null
        val spannen = ArrayList<Pair<Int, Int>>()
        var an = -1
        for (m in von..bisNber) {
            val r = n[m - von] == 1.0
            if (r && an < 0) an = m
            if (!r && an >= 0) { spannen += an to m - 1; an = -1 }
        }
        if (an >= 0) spannen += an to bisNber
        if (p.none { it != null }) return null
        return Reihe(von, p, spannen, bisNber, stand)
    }

    // Same format as the shipped file (for the state on the device)
    fun writeOut(r: Reihe): String {
        fun t(m: Int) = "\"%04d-%02d\"".format(yearFor(m), monthOfYear(m))
        val p = r.p.joinToString(",") { it?.toString() ?: "null" }
        val n = r.nber.joinToString(",") { (a, b) -> "[" + t(a) + "," + t(b) + "]" }
        return "{\"stand\":${t(r.stand)},\"von\":${t(r.von)},\"bisNber\":${t(r.bisNber)},\"p\":[$p],\"nber\":[$n]}"
    }

    // The newer of two series (later state of the yield curve); on a tie the first.
    fun newerSeries(a: Reihe?, b: Reihe?): Reihe? = when {
        a == null -> b
        b == null -> a
        b.stand > a.stand -> b
        else -> a
    }

    // Shipped file, read once
    val datei: Reihe? by lazy { runCatching { readFrom(app.tryfolio.market.Daten.text(DATEI)) }.getOrNull() }

    // ------------------------------------------------------------ Display

    // Probability that applies today: the last month of the series (twelve months after the last yield curve)
    fun currentOne(r: Reihe): Pair<Int, Double>? = (r.bis downTo r.von).firstNotNullOfOrNull { m -> r.valueFor(m)?.let { m to it } }

    // History as it was seen: in month k the value for k + 12, as (time in ms, percent)
    fun seenMarkers(r: Reihe): List<Pair<Long, Double>> = (r.von..r.bis - VORLAUF).mapNotNull { k -> r.valueFor(k + VORLAUF)?.let { ms(k) to it } }

    // Hit record: in how many recessions was the seen value above the threshold at least once in the FENSTER months before
    // the start (only recessions before which the whole window has values), and how many phases above the
    // threshold remained without a recession (no recession month up to VORLAUF months after their end; open while the
    // NBER column does not yet reach that far).
    data class Bilanz(val schwelle: Double, val treffer: Int, val von: Int, val fehlalarme: Int, val offen: Int, val abJahr: Int)

    fun balanceOf(r: Reihe, schwelle: Double = SCHWELLE): Bilanz? {
        fun seenMarkers(k: Int) = r.valueFor(k + VORLAUF)
        var treffer = 0
        var gezaehlt = 0
        var erstes = Int.MAX_VALUE
        for ((beginn, _) in r.nber) {
            val werte = (beginn - FENSTER until beginn).map { seenMarkers(it) }
            if (werte.any { it == null }) continue
            gezaehlt++
            erstes = minOf(erstes, beginn)
            if (werte.any { it!! > schwelle }) treffer++
        }
        if (gezaehlt == 0) return null
        val rezession = HashSet<Int>()
        for ((a, b) in r.nber) for (m in a..b) rezession += m
        val phasen = ArrayList<IntArray>()
        for (k in r.von..r.bis - VORLAUF) {
            val v = seenMarkers(k) ?: continue
            if (v <= schwelle) continue
            val letzte = phasen.lastOrNull()
            if (letzte != null && k - letzte[1] <= RUHE) letzte[1] = k else phasen += intArrayOf(k, k)
        }
        var fehl = 0
        var offen = 0
        for (ph in phasen) {
            if ((ph[0]..ph[1] + VORLAUF).any { it in rezession }) continue
            if (ph[1] + VORLAUF <= r.bisNber) fehl++ else offen++
        }
        return Bilanz(schwelle, treffer, gezaehlt, fehl, offen, yearFor(erstes))
    }

    // Level of the value for sentence and color: 0 unlikely (up to the threshold of the measurement, 30 %), 1 possible (below 40 %),
    // 2 likely. The lower limit is the threshold of the tendency (NyFedMessung.lage), so that color and tendency
    // match.
    fun levelOf(p: Double): Int = when {
        p <= SCHWELLE -> 0
        p < 40 -> 1
        else -> 2
    }
}

// Recession bands for long-term charts (shared computation part for ui/Rezessionsbaender.kt): ranges of US recessions
// in milliseconds from the NBER column of the NY Fed file. Drawn only in charts that show at least ten years.
object Rezessionen {

    // Range from the first day of the first to before the first day after the last recession month
    data class Spanne(val von: Long, val bis: Long)

    // Ten years, with some slack for series that count „10 Jahre“ from a trading day
    const val MIN_SPANNE_MS = 3_600L * 86_400_000L

    fun spreadSeries(r: RezessionNyFed.Reihe?): List<Spanne> =
        r?.nber.orEmpty().map { (a, b) -> Spanne(RezessionNyFed.ms(a), RezessionNyFed.ms(b + 1)) }

    // Start of coverage (first month of the file) in ms
    fun ab(r: RezessionNyFed.Reihe?): Long? = r?.let { RezessionNyFed.ms(it.von) }

    val alle: List<Spanne> by lazy { spreadSeries(RezessionNyFed.datei) }
    val abMs: Long? by lazy { ab(RezessionNyFed.datei) }

    // Does a chart from von to bis (ms) show a long enough span to carry bands?
    fun lang(von: Long, bis: Long): Boolean = bis - von >= MIN_SPANNE_MS

    // Ranges that fall into the interval, clipped to it
    fun spansInRange(von: Long, bis: Long, liste: List<Spanne> = alle): List<Spanne> =
        liste.filter { it.bis > von && it.von < bis }.map { Spanne(maxOf(it.von, von), minOf(it.bis, bis)) }
}
