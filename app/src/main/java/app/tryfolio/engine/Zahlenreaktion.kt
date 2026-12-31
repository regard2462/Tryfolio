package app.tryfolio.engine

import app.tryfolio.data.Candle
import app.tryfolio.engine.Optionsanalyse.Kontrakt
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

// Priced in against actual (0.76): expected move on the quarterly results from the options straddle,
// usual move from the last results dates, actual move after the date.
object Zahlenreaktion {

    // schritt: price step of the reaction in percent with sign, tag: trading day of the reaction (days since 1970),
    // genau: the date comes from a source with a date (otherwise recognized from the volume jump of the candles).
    data class Reaktion(val tag: Long, val schritt: Double, val genau: Boolean)

    enum class Art { STRADDLE, IV }

    // prozent: expected move as an amount, verfall: first expiry after the date in seconds
    data class Erwartet(val prozent: Double, val art: Art, val verfall: Long)

    // The assessment of a date: all values are amounts in percent, tatsaechlich with sign.
    data class Einordnung(
        val erwartet: Erwartet?,
        val ueblich: Double?,
        val tatsaechlich: Double?,
        val reaktionen: List<Reaktion>,
    )

    const val ANZAHL = 8
    const val MIN_TERMINE = 3
    private const val TAG_S = 86_400L
    // Maximum distance between date and expiry, beyond that the straddle no longer says anything about the date
    private const val MAX_ABSTAND_TAGE = 40
    // A volume jump counts from twice the usual daily volume
    private const val SPRUNG = 2.0
    private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")

    private fun dayFrom(t: Long, zone: ZoneId): Long = Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toEpochDay()

    private fun median(w: List<Double>): Double? {
        if (w.isEmpty()) return null
        val s = w.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    private fun stepThrough(von: Candle, nach: Candle): Double? =
        if (von.close > 0 && nach.close > 0) (nach.close / von.close - 1.0) * 100.0 else null

    // Volume of the following day more than 10 percent above or below that of the event day decides alone. If both are close to each other
    // (high volume already before the results), what counts is on which day the price opens with the larger gap to the previous close:
    // whoever reports after the market close opens with the gap on the following day.
    internal fun reportedAfterClose(davor: Candle, termin: Candle, folge: Candle): Boolean {
        if (folge.volume > termin.volume * 1.1) return true
        if (folge.volume < termin.volume / 1.1) return false
        fun gapIn(vortag: Candle, tag: Candle) = if (vortag.close > 0 && tag.open > 0) abs(tag.open / vortag.close - 1.0) else 0.0
        val l = gapIn(termin, folge)
        val t = gapIn(davor, termin)
        return if (l == t) folge.volume > termin.volume else l > t
    }

    // Reaction to a results date with a known day. Before the open or during trading the price reacts on the day
    // itself, after the close on the following day; the larger volume of the two days shows this.
    fun marketReaction(kerzen: List<Candle>, tag: Long, zone: ZoneId = NEW_YORK): Reaktion? {
        if (kerzen.size < 2) return null
        val i = kerzen.indexOfFirst { dayFrom(it.t, zone) >= tag }
        if (i < 1) return null
        if (dayFrom(kerzen[i].t, zone) - tag > 3) return null
        val nach = i + 1 < kerzen.size && kerzen[i].volume > 0 && reportedAfterClose(kerzen[i - 1], kerzen[i], kerzen[i + 1])
        val a = if (nach) i else i - 1
        val b = if (nach) i + 1 else i
        val s = stepThrough(kerzen[a], kerzen[b]) ?: return null
        return Reaktion(dayFrom(kerzen[b].t, zone), s, true)
    }

    // Reaction around an expected day without a known date: the day with the largest volume in the window, if
    // it reaches at least twice the mean volume of the 60 days before.
    fun earningsJump(kerzen: List<Candle>, mitte: Long, zone: ZoneId = NEW_YORK, halbe: Int = 20): Reaktion? {
        if (kerzen.size < 20) return null
        val tage = kerzen.map { dayFrom(it.t, zone) }
        val idx = tage.indices.filter { tage[it] in (mitte - halbe)..(mitte + halbe) }
        if (idx.isEmpty()) return null
        val i = idx.maxByOrNull { kerzen[it].volume } ?: return null
        if (i < 1) return null
        val davor = kerzen.subList(max(0, idx.first() - 60), idx.first()).map { it.volume }.filter { it > 0 }
        val ueblich = median(davor) ?: return null
        if (kerzen[i].volume < SPRUNG * ueblich) return null
        val s = stepThrough(kerzen[i - 1], kerzen[i]) ?: return null
        return Reaktion(tage[i], s, false)
    }

    // The last reactions, newest first. exakt: days since 1970 of the known dates, quartalsenden: days
    // since 1970 of the quarter ends (the results come about five weeks later). Older dates are searched backwards at
    // quarterly intervals.
    fun earningsReactions(
        kerzen: List<Candle>, exakt: List<Long>, quartalsenden: List<Long> = emptyList(), zone: ZoneId = NEW_YORK, anzahl: Int = ANZAHL,
    ): List<Reaktion> {
        if (kerzen.size < 20) return emptyList()
        val aus = ArrayList<Reaktion>()
        fun nearestValue(tag: Long) = aus.any { abs(it.tag - tag) <= 40 }
        exakt.sortedDescending().forEach { t -> marketReaction(kerzen, t, zone)?.let { r -> if (!nearestValue(r.tag)) aus += r } }
        val erwartet = ArrayList<Long>()
        quartalsenden.sortedDescending().forEach { e -> erwartet += e + 35 }
        // Backwards at quarterly intervals from the oldest known date
        var aeltester = (exakt + erwartet).minOrNull()
        val ersterTag = dayFrom(kerzen.first().t, zone)
        while (aeltester != null && erwartet.size + exakt.size < anzahl + 2) {
            aeltester -= 91
            if (aeltester < ersterTag + 30) break
            erwartet += aeltester
        }
        erwartet.sortedDescending().forEach { c ->
            if (aus.size >= anzahl) return@forEach
            if (!nearestValue(c)) earningsJump(kerzen, c, zone)?.let { r -> if (!nearestValue(r.tag)) aus += r }
        }
        return aus.sortedByDescending { it.tag }.take(anzahl)
    }

    // Usual move: median of the amounts of the last reactions; ohneTag leaves out the reaction of this date
    // (days since 1970 of the date, three days of leeway). Below MIN_TERMINE dates no figure.
    fun typicalReaction(r: List<Reaktion>, ohneTag: Long? = null, anzahl: Int = ANZAHL): Double? {
        val w = r.filter { ohneTag == null || abs(it.tag - ohneTag) > 3 }.sortedByDescending { it.tag }.take(anzahl)
        if (w.size < MIN_TERMINE) return null
        return median(w.map { abs(it.schritt) })
    }

    // Actual move for a date: the reaction on the event day or the day after (up to three days).
    fun actualReaction(r: List<Reaktion>, termin: Long): Double? =
        r.filter { it.tag - termin in 0..3 }.minByOrNull { it.tag }?.schritt

    // Expected move: straddle (call plus put at the strike at the price, each the mid of bid and ask, otherwise
    // last price) of the first expiry that still contains the reaction, divided by the price. Without usable
    // prices from implied volatility: 0.8 times IV times square root of the term in years.
    // ab: first permissible expiry day (days since 1970), for results after the close the day after the date.
    fun expectedOnes(kurs: Double, kontrakte: List<Kontrakt>, ab: Long, jetztS: Long): Erwartet? {
        if (kurs <= 0 || kontrakte.isEmpty()) return null
        val verfall = kontrakte.map { it.verfall }.distinct().sorted().firstOrNull { it / TAG_S >= ab } ?: return null
        if (verfall / TAG_S - ab > MAX_ABSTAND_TAGE) return null
        val k = kontrakte.filter { it.verfall == verfall }
        val strike = k.map { it.strike }.distinct().minByOrNull { abs(it - kurs) } ?: return null
        val call = k.firstOrNull { it.call && it.strike == strike }
        val put = k.firstOrNull { !it.call && it.strike == strike }
        if (call != null && put != null && call.mitte > 0 && put.mitte > 0) {
            return Erwartet((call.mitte + put.mitte) / kurs * 100.0, Art.STRADDLE, verfall)
        }
        val iv = listOfNotNull(call?.iv, put?.iv).filter { it > 0.01 }
        if (iv.isEmpty()) return null
        val tage = max(1.0, (verfall - jetztS) / TAG_S.toDouble())
        return Erwartet(0.8 * iv.average() * sqrt(tage / 365.0) * 100.0, Art.IV, verfall)
    }

    // Surprise in percent of the expected; null if the expectation is zero.
    fun surpriseOf(ist: Double?, erwartet: Double?): Double? = Gewinnueberraschung.deviationFromEstimate(ist, erwartet)

    // Factor of actual to expected; null without both.
    fun ratioOf(tatsaechlich: Double?, erwartet: Double?): Double? =
        if (tatsaechlich == null || erwartet == null || erwartet <= 0.0) null else abs(tatsaechlich) / erwartet

    fun classify(
        termin: Long, erwartet: Erwartet?, reaktionen: List<Reaktion>, vergangen: Boolean,
    ): Einordnung = Einordnung(
        erwartet = erwartet,
        ueblich = typicalReaction(reaktionen, ohneTag = if (vergangen) termin else null),
        tatsaechlich = if (vergangen) actualReaction(reaktionen, termin) else null,
        reaktionen = reaktionen,
    )
}
