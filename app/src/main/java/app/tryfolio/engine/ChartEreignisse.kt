package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.sqrt

// Events in the price chart (can be switched on, off by default): quarterly figures, 8-K, insiders, 13D/13G, analysts, dividends and
// splits as small markers on the day, plus the jump explainer, which on an unusual daily move names the events
// of the same day plus or minus one trading day. Pure computation on days since 1970 and trading days of the candles, without fetching.
object ChartEreignisse {

    // Order = rank as a possible cause of a price move (first first). anlass false: is never named as a cause
    // (dividend and split do not move the adjusted price, an insider trade mostly only follows the move).
    enum class Art(val anlass: Boolean) {
        ZAHLEN(true), WARNZEICHEN(true), UEBERNAHME(true), GROSSHALTER(true), ANALYST_RUNTER(true), ANALYST_HOCH(true),
        INSIDER_VERKAUF(true), INSIDER_KAUF(true), DIVIDENDE(false), SPLIT(false),
        // [0.88, no. 13] Important headline, post by the president that names the company, and dates (figures, annual general meeting,
        // dividend; also future ones, which stand on the last trading day). Appended at the end: the order is the rank.
        NEWS(true), TRUMP(false), TERMIN(false),
    }

    // Future dates lie beyond the last candle and would have no place in the chart; they stand on the last trading day (the sheet
    // names the date), at most this many days ahead.
    const val TERMIN_VORAUS_TAGE = 400L

    // tag: day of the event (days since 1970), bekannt: day on which it became public (filing day, never before tag).
    // The marker stands on the day, the assignment to a move applies from the filing day.
    data class Ereignis(
        val tag: Long, val art: Art, val titel: String, val zusatz: String = "", val quelle: String = "", val link: String? = null,
        val bekannt: Long = tag,
    ) {
        val wirksam: Long get() = maxOf(tag, bekannt)
    }

    // A marker in the chart: candle indices and events that coincide into one symbol.
    class Gruppe(val x: Float, val indizes: List<Int>, val ereignisse: List<Ereignis>) {
        // Most important type of the group for shape and color of the symbol
        val art: Art get() = ereignisse.minByOrNull { it.art.ordinal }?.art ?: Art.DIVIDENDE
        val mehrere: Boolean get() = ereignisse.size > 1
    }

    // First candle whose trading day is not before tag: an event on a weekend or holiday stands on the next trading day.
    // -1 if the day is before the first or after the last candle. kerzenTage ascending (with repetition for minute candles).
    fun tradingIndex(tag: Long, kerzenTage: LongArray): Int {
        if (kerzenTage.isEmpty() || tag < kerzenTage.first() || tag > kerzenTage.last()) return -1
        var lo = 0
        var hi = kerzenTage.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (kerzenTage[mid] >= tag) hi = mid else lo = mid + 1
        }
        return lo
    }

    // Events per candle index; events outside the shown range are dropped, same days stand together.
    fun groupByIndex(ereignisse: List<Ereignis>, kerzenTage: LongArray): Map<Int, List<Ereignis>> =
        ereignisse.mapNotNull { e -> markerIndex(e, kerzenTage).takeIf { it >= 0 }?.let { it to e } }
            .groupBy({ it.first }, { it.second }).toList().sortedBy { it.first }.toMap()

    // Place of an event: its trading day; a future date stands at the last candle
    fun markerIndex(e: Ereignis, kerzenTage: LongArray): Int {
        val i = tradingIndex(e.tag, kerzenTage)
        if (i >= 0 || e.art != Art.TERMIN || kerzenTage.isEmpty()) return i
        val letzte = kerzenTage.last()
        return if (e.tag > letzte && e.tag - letzte <= TERMIN_VORAUS_TAGE) kerzenTage.size - 1 else -1
    }

    // Combine markers: if two days are less than minAbstand (pixels) apart, they belong to one symbol. This way
    // over long ranges at most breite / minAbstand markers remain, over short ones each day stands alone.
    fun bundle(proIndex: Map<Int, List<Ereignis>>, xVon: (Int) -> Float, minAbstand: Float): List<Gruppe> {
        val aus = ArrayList<Gruppe>()
        var indizes = ArrayList<Int>()
        var start = 0f
        fun finishUp() {
            if (indizes.isEmpty()) return
            aus += Gruppe(indizes.map(xVon).average().toFloat(), indizes.toList(), indizes.flatMap { proIndex[it].orEmpty() })
            indizes = ArrayList()
        }
        for (i in proIndex.keys.sorted()) {
            val x = xVon(i)
            if (indizes.isNotEmpty() && x - start >= minAbstand) finishUp()
            if (indizes.isEmpty()) start = x
            indizes += i
        }
        finishUp()
        return aus
    }

    // Symbol of the track closest to a tap at x, at most reichweite (pixels) away; otherwise null (the tap applies to the chart).
    fun nearestGroup(gruppen: List<Gruppe>, x: Float, reichweite: Float): Gruppe? =
        gruppen.minByOrNull { abs(it.x - x) }?.takeIf { abs(it.x - x) <= reichweite }

    // Unusual daily move: candle index with change against the previous day (fraction, 0,05 = 5 %) and multiple of the usual
    // volatility (standard deviation of the daily changes of the up to fenster days before).
    class Sprung(val index: Int, val aenderung: Double, val vielfaches: Double)

    const val SPRUNG_FAKTOR = 2.5
    const val FENSTER = 60
    const val MIN_HISTORIE = 20
    const val MIN_BEWEGUNG = 0.01

    // Usual daily volatility: standard deviation (over all values, not sample) of the daily changes as a fraction.
    // Same computation for the jump explainer and the alert on unusual movement (SigmaAlarm).
    fun dispersionOf(veraenderungen: List<Double>): Double {
        if (veraenderungen.isEmpty()) return 0.0
        val mittel = veraenderungen.average()
        return sqrt(veraenderungen.sumOf { (it - mittel) * (it - mittel) } / veraenderungen.size)
    }

    // Daily candles only (each day once, spacing on average at most five days): for minute and weekly candles there is no
    // daily volatility. Without at least minHistorie daily changes before the day, nothing is reported. The move must
    // also be at least mindest (fraction) so that a calm security does not already stand out at half a percent.
    fun detectJumps(
        kerzenTage: LongArray, schluss: DoubleArray, faktor: Double = SPRUNG_FAKTOR, fenster: Int = FENSTER,
        minHistorie: Int = MIN_HISTORIE, mindest: Double = MIN_BEWEGUNG,
    ): List<Sprung> {
        val n = minOf(kerzenTage.size, schluss.size)
        if (n < minHistorie + 2) return emptyList()
        for (i in 1 until n) if (kerzenTage[i] <= kerzenTage[i - 1]) return emptyList()
        if ((kerzenTage[n - 1] - kerzenTage[0]).toDouble() / (n - 1) > 5.0) return emptyList()
        val r = DoubleArray(n) { i -> if (i == 0 || schluss[i - 1] <= 0.0 || schluss[i] <= 0.0) Double.NaN else schluss[i] / schluss[i - 1] - 1.0 }
        val aus = ArrayList<Sprung>()
        for (i in 1 until n) {
            if (r[i].isNaN() || abs(r[i]) < mindest) continue
            val von = maxOf(1, i - fenster)
            val davor = (von until i).map { r[it] }.filter { !it.isNaN() }
            if (davor.size < minHistorie) continue
            val streuung = dispersionOf(davor)
            if (streuung <= 0.0) continue
            val v = abs(r[i]) / streuung
            if (v > faktor) aus += Sprung(i, r[i], v)
        }
        return aus
    }

    // Events that fit a jump: filing day on the jump day or one trading day before or after (a weekend
    // does not count, an event on Saturday stands on Monday). Order: same day, then the previous day (reported after
    // hours), then the following day; within a day by rank of the type. Empty if nothing fits: then nothing is claimed.
    fun jumpTrigger(sprung: Sprung, kerzenTage: LongArray, ereignisse: List<Ereignis>): List<Ereignis> =
        ereignisse.filter { it.art.anlass }.mapNotNull { e ->
            val h = tradingIndex(e.wirksam, kerzenTage)
            if (h < 0) null else (h - sprung.index).takeIf { abs(it) <= 1 }?.let { it to e }
        }.sortedWith(compareBy({ rankOf(it.first) }, { it.second.art.ordinal }, { it.second.tag })).map { it.second }.distinctBy { it.art to it.titel }

    private fun rankOf(abstand: Int) = when (abstand) { 0 -> 0; -1 -> 1; else -> 2 }

    // Occasion per candle index for all jumps of the range; jumps without a fitting event are missing.
    fun jumpTriggers(kerzenTage: LongArray, schluss: DoubleArray, ereignisse: List<Ereignis>): Map<Int, Pair<Sprung, List<Ereignis>>> =
        if (ereignisse.none { it.art.anlass }) emptyMap()
        else detectJumps(kerzenTage, schluss).mapNotNull { s -> jumpTrigger(s, kerzenTage, ereignisse).takeIf { it.isNotEmpty() }?.let { s.index to (s to it) } }.toMap()
}
