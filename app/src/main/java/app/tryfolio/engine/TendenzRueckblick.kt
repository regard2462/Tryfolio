package app.tryfolio.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.sqrt

// Review of the tendency under „Im Preis?“ (Priced in?) (5.92): was „eher long“ (rather long) or „eher short“ (rather short) any good in the past? On every
// past reference date (weekly) the app computes the classification only with data up to that day, exactly with
// Fruehindikatoren.classificationFromSeries and Eingepreist.tendenz, and measures how the matching instrument performed afterwards.
// The record is built with :desktop:tendenzRueckblick, shipped as assets/indikatoren/tendenz_rueckblick.json
// (only metrics, no prices). A practice suggestion with a warrant appears only for a substantiated tendency.
object TendenzRueckblick {

    // Measurement periods in weeks. Dated signals (insiders, analysts, congress) from one month.
    val WOCHEN = listOf(1, 4, 13, 26, 52)
    val WOCHEN_DATIERT = listOf(4, 13, 26, 52)

    // Trading days for a period in weeks (1, 3, 6 and 12 months).
    fun tradingDayCount(wochen: Int): Int = when (wochen) {
        4 -> 21
        13 -> 63
        26 -> 126
        52 -> 252
        else -> wochen * 5
    }

    // At least five years of training time before the first reference date.
    const val LERN_TAGE = 1826

    // Days from the data stand to the entry: inventories, initial claims and drought only appear days after their reference date,
    // one week covers that safely.
    const val VERZUG = 7

    // Substantiated only with at least this many non-overlapping cases, a hit rate at least this far above
    // the base rate and a t-value above T_SCHWELLE. The threshold is strict: per signal 5 periods in
    // 3 groups (all, yellow, red) are tested, Bonferroni for 15 tests at one-sided 5 % gives about 2.71 instead of 1.65.
    const val MIN_UNABHAENGIG = 20
    const val VORSPRUNG = 0.05
    const val T_SCHWELLE = 2.71

    // Status of a signal in the file
    const val GEPRUEFT = "GEPRUEFT"
    const val ZU_KURZ = "ZU_KURZ"
    const val OHNE_ZUGANG = "OHNE_ZUGANG"
    const val OHNE_DATEN = "OHNE_DATEN"

    // Unit of the return: percent or for rates percentage points (falling yield positive)
    const val PROZENT = "pct"
    const val PUNKTE = "pp"

    // Keys of the dated signals like the Art in ui/ImPreis.kt
    const val INSIDER = "INSIDER"
    const val HOCH = "HOCH"
    const val AB = "AB"
    const val MELDUNG = "MELDUNG"

    // Addition for initial claims: cyclical against defensive stocks
    const val ZYKLISCH = Fruehindikatoren.ERSTANTRAEGE + ":zyklisch"

    // Key of an early signal in the file; for drought per grain.
    fun keyOf(signal: String, markt: String = ""): String =
        if (signal == Fruehindikatoren.DUERRE) "$signal:${Fruehindikatoren.grainKey(markt)}" else signal

    // ------------------------------------------------------------ Reference dates without looking into the future

    // A reference date: day of the data stand, tendency (+1, -1, 0) and traffic light of the classification (null without relationship).
    data class Fall(val tag: Long, val tendenz: Int, val ampel: Fruehwarnung.Ampel?)

    // Index after the last point on day t or before (upper bound in a series sorted by day).
    private fun indexUntil(r: List<Pair<Long, Double>>, t: Long): Int {
        var lo = 0
        var hi = r.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (r[m].first <= t) lo = m + 1 else hi = m
        }
        return lo
    }

    // Index of the first point on day t or after.
    private fun indexFrom(r: List<Pair<Long, Double>>, t: Long): Int {
        var lo = 0
        var hi = r.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (r[m].first < t) lo = m + 1 else hi = m
        }
        return lo
    }

    // Walk-forward: for each day of x the classification as in the app (Fruehindikatoren.classificationFromSeries), but only
    // with the points of x and y up to that day; the estimate is recalculated every week. Only after lernTage
    // of common history. umgekehrt as with rates. y is thinned in advance to the points that the pairing
    // uses at all (for each day of x the last point before it); this does not change the result and saves computing time.
    fun counterMoveCases(
        x: List<Pair<Long, Double>>, y: List<Pair<Long, Double>>, vorzeichen: Int, saison: Boolean, umgekehrt: Boolean = false,
        ab: Long = Long.MIN_VALUE, toleranz: Int = 6, lernTage: Int = LERN_TAGE,
    ): List<Fall> {
        val xs = x.filter { it.second.isFinite() }.distinctBy { it.first }.sortedBy { it.first }
        val ys0 = y.filter { it.second.isFinite() }.sortedBy { it.first }
        val ys = xs.mapNotNull { (t, _) ->
            val i = indexUntil(ys0, t) - 1
            if (i >= 0 && t - ys0[i].first <= 21) ys0[i] else null
        }.distinctBy { it.first }
        val erster = Eingepreist.pairSeries(xs.filter { it.first >= ab }, ys, toleranz).minOfOrNull { it.tag } ?: return emptyList()
        val aus = ArrayList<Fall>()
        for (i in xs.indices) {
            val t = xs[i].first
            if (t - erster < lernTage) continue
            val j = indexUntil(ys, t)
            if (j == 0) continue
            val e = Fruehindikatoren.classificationFromSeries(xs.subList(0, i + 1), ys.subList(0, j), vorzeichen, saison, ab, toleranz) ?: continue
            aus += Fall(t, Eingepreist.tendencyOf(e, umgekehrt), e.ampel)
        }
        return aus
    }

    // Dated signal (insider buy, upgrade or downgrade, filing of a buy) on a reference date nachTagen
    // trading days after the signal: classification as in the app (Eingepreist.gelaufen and tendenz), but only with prices
    // and index up to the reference date and only with earlier signals whose result was already known then. Result: time
    // of the reference date (ms) and classification (tendency with Eingepreist.tendenz); null if the prices do not reach that far.
    fun datedSignals(
        kurse: List<app.tryfolio.data.Candle>, index: List<app.tryfolio.data.Candle>?, zeit: Long, richtung: Int,
        frueherZeiten: List<Long>, nachTagen: Int,
    ): Pair<Long, Eingepreist.Gelaufen>? {
        val tag = Math.floorDiv(zeit, 86_400_000L)
        val i = kurse.indexOfFirst { Math.floorDiv(it.t, 86_400_000L) >= tag }
        if (i < 0 || i + nachTagen >= kurse.size) return null
        val stichtag = kurse[i + nachTagen].t
        val bis = kurse.subList(0, i + nachTagen + 1)
        val indexBis = index?.filter { it.t <= stichtag }
        val frueher = Eingepreist.previousMoves(bis, indexBis, frueherZeiten.filter { it < zeit })
        val g = Eingepreist.priorRun(bis, indexBis, zeit, richtung, frueher) ?: return null
        return stichtag to g
    }

    // ------------------------------------------------------------ Returns

    enum class Art { PROZENT, ZINS }

    // Return from the first price on day ab or up to seven days after, over wochen weeks (last price until then,
    // at most seven days before). ZINS: change of the yield with reversed sign in percentage points, because
    // if the yield falls, the bond price rises. null if the prices do not reach that far.
    fun yieldOf(kurse: List<Pair<Long, Double>>, ab: Long, wochen: Int, art: Art = Art.PROZENT): Double? {
        val i = indexFrom(kurse, ab)
        if (i >= kurse.size || kurse[i].first - ab > 7) return null
        val ziel = kurse[i].first + 7L * wochen
        val j = indexUntil(kurse, ziel) - 1
        if (j <= i || ziel - kurse[j].first > 7) return null
        val a = kurse[i].second
        val b = kurse[j].second
        return when (art) {
            Art.PROZENT -> if (a > 0 && b > 0) b / a - 1 else null
            Art.ZINS -> if (a.isFinite() && b.isFinite()) -(b - a) else null
        }
    }

    // Indication that between two trading days the next contract expired: positive means the new first contract
    // fits the old second better than the old first. The spreads of neighbouring contracts are compared, which
    // hardly change when the whole market moves, but slip by one position at expiry. With fewer than
    // three contracts, the prices themselves.
    fun rollIndication(a: DoubleArray, b: DoubleArray): Double {
        fun ok(v: DoubleArray, k: Int) = k < v.size && v[k] > 0
        var summe = 0.0
        var n = 0
        for (k in 0 until 2) {
            if (!ok(a, k) || !ok(a, k + 1) || !ok(a, k + 2) || !ok(b, k) || !ok(b, k + 1)) continue
            val neu = ln(b[k + 1] / b[k])
            summe += abs(neu - ln(a[k + 1] / a[k])) - abs(neu - ln(a[k + 2] / a[k + 1]))
            n++
        }
        if (n > 0) return summe
        if (!ok(a, 0) || !ok(a, 1) || !ok(b, 0)) return Double.NEGATIVE_INFINITY
        return abs(ln(b[0] / a[0])) - abs(ln(b[0] / a[1]))
    }

    // Days with expiry (index of the day after expiry): monthly contracts expire exactly once a month. Without mitte,
    // per calendar month the day with the strongest positive indication. With mitte (usual day of the month on which the
    // next price already belongs to the new contract, about 22 for WTI, 28 for natural gas, 1 for gasoline and heating oil) per
    // expiry period the day with the strongest indication at most six days away from it. Single days with a large
    // movement thus cannot count as expiry.
    fun rollDays(r: List<Pair<Long, DoubleArray>>, mitte: Int = 0): Set<Int> {
        val best = HashMap<Long, Pair<Int, Double>>()
        for (i in 1 until r.size) {
            val h = rollIndication(r[i - 1].second, r[i].second)
            if (if (mitte == 0) !(h > 0) else !h.isFinite()) continue
            val d = LocalDate.ofEpochDay(r[i].first + if (mitte == 0) 0 else 15 - mitte)
            if (mitte != 0 && abs(d.dayOfMonth - 15) > 6) continue
            val m = d.year * 12L + d.monthValue
            val alt = best[m]
            if (alt == null || alt.second < h) best[m] = i to h
        }
        return best.values.map { it.first }.toSet()
    }

    private fun sanitized(tabelle: List<Pair<Long, DoubleArray>>) = tabelle.filter { it.second.isNotEmpty() && it.second[0] > 0 }.sortedBy { it.first }

    // Usual day for rolltage per contract (root at NYMEX), 0 without information.
    fun rollMidDay(wurzel: String): Int = when (wurzel) {
        "CL" -> 22
        "NG" -> 28
        "RB", "HO" -> 1
        else -> 0
    }

    // History of a position in the next contract from daily prices of contracts 1 to 4 (EIA), start at 100. With
    // bereinigt it rolls into the second contract at expiry: the return across the expiry is calculated from the old second
    // contract, otherwise there would be a jump that was never traded. Without bereinigt the simple series of the first
    // contract as at Yahoo (CL=F), for comparison.
    fun rollAdjustedSeries(tabelle: List<Pair<Long, DoubleArray>>, bereinigt: Boolean = true, mitte: Int = 0): List<Pair<Long, Double>> {
        val r = sanitized(tabelle)
        if (r.isEmpty()) return emptyList()
        val roll = if (bereinigt) rollDays(r, mitte) else emptySet()
        val aus = ArrayList<Pair<Long, Double>>(r.size)
        var stand = 100.0
        aus += r[0].first to stand
        for (i in 1 until r.size) {
            val a = r[i - 1].second
            val vorher = if (i in roll && a.size > 1 && a[1] > 0) a[1] else a[0]
            stand *= r[i].second[0] / vorher
            aus += r[i].first to stand
        }
        return aus
    }

    // Detected expiry days, for checking (about twelve a year for monthly contracts): count and days of the month.
    fun rollOption(tabelle: List<Pair<Long, DoubleArray>>, mitte: Int = 0): Int = rollDays(sanitized(tabelle), mitte).size

    fun rollDaysInMonth(tabelle: List<Pair<Long, DoubleArray>>, mitte: Int = 0): List<Int> {
        val r = sanitized(tabelle)
        return rollDays(r, mitte).map { LocalDate.ofEpochDay(r[it].first).dayOfMonth }
    }

    // ------------------------------------------------------------ Evaluation

    // A case with subsequent return of the instrument (without direction). gruppe: security for dated signals, so that
    // non-overlapping cases are counted per security.
    data class Messung(val tag: Long, val tendenz: Int, val rendite: Double, val gruppe: String = "")

    // Metrics per period. n: cases with tendency (overlapping), unabhaengig: of these the non-overlapping ones. treffer:
    // share in the direction of the tendency, grund: share for arbitrary reference dates of the same period in the same directions.
    // mittel: mean return in the direction of the tendency (fraction resp. percentage points), t: t-value with Newey-West error,
    // tUnabhaengig: t-value of only the non-overlapping cases. haelften: means in the first and second half of the
    // cases (stability). grundMittel: what one would have got on average with the same directions on arbitrary reference dates
    // (drift of the instrument), for comparison with mittel.
    @Serializable
    data class Zeitraum(
        val wochen: Int,
        val n: Int,
        val unabhaengig: Int,
        val treffer: Double,
        val grund: Double,
        val mittel: Double,
        val t: Double,
        val tUnabhaengig: Double,
        val haelften: List<Double> = emptyList(),
        val belegt: Boolean = false,
        val grundMittel: Double = 0.0,
    )

    // Standard error of the mean after Newey-West with Bartlett weights over the time distance: cases whose
    // periods overlap count together (weight 1 minus distance divided by length). Also works with
    // irregular reference dates and with several securities on the same day.
    fun neweyWest(tage: LongArray, z: DoubleArray, laenge: Int): Double {
        val n = z.size
        if (n < 2) return Double.NaN
        val ordnung = tage.indices.sortedBy { tage[it] }
        val t = LongArray(n) { tage[ordnung[it]] }
        val m = z.average()
        val u = DoubleArray(n) { z[ordnung[it]] - m }
        val l = maxOf(1, laenge).toDouble()
        var summe = 0.0
        for (i in 0 until n) {
            summe += u[i] * u[i]
            var j = i + 1
            while (j < n && t[j] - t[i] < l) {
                summe += 2 * (1 - (t[j] - t[i]) / l) * u[i] * u[j]
                j++
            }
        }
        return sqrt(maxOf(summe, 0.0)) / n
    }

    // Non-overlapping cases: per group in order, a case only counts once the previous period is over.
    fun independentCases(faelle: List<Messung>, laenge: Int): List<Messung> =
        faelle.groupBy { it.gruppe }.values.flatMap { g ->
            val aus = ArrayList<Messung>()
            var frei = Long.MIN_VALUE
            for (f in g.sortedBy { it.tag }) if (f.tag >= frei) { aus += f; frei = f.tag + laenge }
            aus
        }

    // Metrics of a period from all reference dates (also without tendency, for the base rate). laenge: days over which
    // the measurements overlap (usually 7 times weeks). basis: reference dates for the base rate, without information
    // the same ones (for the yellow and red groups all reference dates of the signal). null without cases with tendency.
    fun evaluate(messungen: List<Messung>, wochen: Int, laenge: Int = 7 * wochen, basis: List<Messung> = messungen): Zeitraum? {
        val alle = basis.filter { it.rendite.isFinite() }
        val faelle = messungen.filter { it.rendite.isFinite() && it.tendenz != 0 }
        if (alle.isEmpty()) return null
        if (faelle.size < 2) return null
        val hoch = alle.count { it.rendite > 0 }.toDouble() / alle.size
        val tief = alle.count { it.rendite < 0 }.toDouble() / alle.size
        val lang = faelle.count { it.tendenz > 0 }
        val grund = (lang * hoch + (faelle.size - lang) * tief) / faelle.size
        val grundMittel = (2 * lang - faelle.size).toDouble() / faelle.size * alle.sumOf { it.rendite } / alle.size
        val z = DoubleArray(faelle.size) { faelle[it].tendenz * faelle[it].rendite }
        val treffer = z.count { it > 0 }.toDouble() / z.size
        val mittel = z.average()
        val se = neweyWest(LongArray(faelle.size) { faelle[it].tag }, z, laenge)
        val t = if (se > 0) mittel / se else 0.0
        val frei = independentCases(faelle, laenge)
        val zf = frei.map { it.tendenz * it.rendite }
        val tf = if (zf.size >= 2) {
            val m = zf.average()
            val sd = sqrt(zf.sumOf { (it - m) * (it - m) } / (zf.size - 1))
            if (sd > 0) m / (sd / sqrt(zf.size.toDouble())) else 0.0
        } else 0.0
        val sortiert = faelle.sortedBy { it.tag }
        val mitte = sortiert.size / 2
        val haelften = listOf(sortiert.subList(0, mitte), sortiert.subList(mitte, sortiert.size))
            .map { h -> if (h.isEmpty()) 0.0 else h.sumOf { it.tendenz * it.rendite } / h.size }
        // Substantiated: enough cases, hit rate clearly above the base rate, t above the strict threshold, positive in both halves
        // and better than mere drift (otherwise the return only comes from the market rising anyway)
        val belegt = frei.size >= MIN_UNABHAENGIG && treffer - grund >= VORSPRUNG && t >= T_SCHWELLE && haelften.all { it > 0 } && mittel > grundMittel
        return Zeitraum(wochen, faelle.size, frei.size, treffer, grund, mittel, t, tf, haelften, belegt, grundMittel)
    }

    // ------------------------------------------------------------ File

    // A signal: status, unit, tested period (YYYY-MM) and metrics per group: all, yellow and red for
    // early signals, all, partial and little for dated ones. instrument: what it was measured against.
    @Serializable
    data class Signal(
        val status: String,
        val einheit: String = PROZENT,
        val instrument: String = "",
        val von: String = "",
        val bis: String = "",
        val gruppen: Map<String, List<Zeitraum>> = emptyMap(),
    )

    @Serializable
    data class Datei(val stand: String = "", val schwelle: Double = T_SCHWELLE, val signale: Map<String, Signal> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun readFrom(text: String): Datei? = runCatching { json.decodeFromString(Datei.serializer(), text) }.getOrNull()

    fun writeOut(d: Datei): String = json.encodeToString(Datei.serializer(), d)

    // Best period: among the substantiated ones the one with the highest t-value, i.e. the most favourable ratio of return to
    // volatility (stable in both halves is already a condition for substantiated).
    fun bestOf(l: List<Zeitraum>): Zeitraum? = l.filter { it.belegt }.maxByOrNull { it.t }

    // What the app shows under the tendency. zeitraum: the best substantiated one, otherwise null. gruppe: „rot“ (red) if today is red
    // and the red cases are substantiated on their own, otherwise „alle“ (all). liste: all periods of the group for the details.
    data class Bilanz(val signal: Signal, val gruppe: String, val zeitraum: Zeitraum?, val liste: List<Zeitraum>) {
        val belegt: Boolean get() = zeitraum != null
        val geprueft: Boolean get() = signal.status == GEPRUEFT
    }

    fun balanceOf(s: Signal?, ampel: Fruehwarnung.Ampel? = null): Bilanz? {
        if (s == null) return null
        val rot = s.gruppen["rot"].orEmpty()
        if (ampel == Fruehwarnung.Ampel.ROT) bestOf(rot)?.let { return Bilanz(s, "rot", it, rot) }
        val alle = s.gruppen["alle"].orEmpty()
        return Bilanz(s, "alle", bestOf(alle), alle)
    }

    // ------------------------------------------------------------ Practice suggestion

    // Tradable underlying for a signal with direction factor: +1 means in the direction of the tendency, -1 against it (second
    // leg for cyclical against defensive). For initial claims the tendency already applies to bonds: short US bonds
    // (SHY), matching the two-year yield.
    fun signalUnderlyings(signal: String): List<Pair<String, Int>> = if (signal == ZYKLISCH) {
        listOf(Fruehindikatoren.ZYKLISCH to 1, Fruehindikatoren.DEFENSIV to -1)
    } else when (signal.substringBefore(':')) {
        Fruehindikatoren.ROHOEL, Fruehindikatoren.CUSHING -> listOf("CL=F" to 1)
        Fruehindikatoren.BENZIN -> listOf("RB=F" to 1)
        Fruehindikatoren.DESTILLAT -> listOf("HO=F" to 1)
        Fruehindikatoren.GAS_US -> listOf("NG=F" to 1)
        Fruehindikatoren.DUERRE -> listOf(Fruehindikatoren.grainKey(signal.substringAfter(':', "")) to 1)
        Fruehindikatoren.FLUGGAESTE -> listOf(Fruehindikatoren.AIRLINES to 1)
        Fruehindikatoren.ERSTANTRAEGE -> listOf("SHY" to 1)
        // Dated signals: the security itself, only the page knows that
        else -> emptyList()
    }

    // A warrant as practice: call for long, put for short, strike closest to the price, expiry the first
    // date of the app after 1.5 times the substantiated period. preis: value per unit of the underlying, hebel: how
    // strongly the warrant reacts to the underlying today, zeitwertWoche: share of the price lost in one week without
    // price movement. verfallTag: midnight UTC of the expiry day (as Derivatives.warrantFor).
    data class Wette(
        val symbol: String, val call: Boolean, val strike: Double, val verfall: Long, val verfallTag: Long,
        val wochen: Int, val preis: Double, val hebel: Double, val zeitwertWoche: Double,
    )

    fun horizonDays(wochen: Int): Int = ceil(1.5 * 7 * wochen).toInt()

    fun betOf(symbol: String, richtung: Int, wochen: Int, spot: Double, vol: Double, jetzt: Long = System.currentTimeMillis()): Wette? {
        if (richtung == 0 || !(spot > 0) || wochen <= 0) return null
        val call = richtung > 0
        val ziel = jetzt + horizonDays(wochen) * 86_400_000L
        val termine = Derivatives.expiries(jetzt)
        val verfall = termine.firstOrNull { it >= ziel } ?: termine.lastOrNull() ?: return null
        val strike = Derivatives.strikes(spot).minByOrNull { abs(it - spot) } ?: return null
        val jahre = (verfall - jetzt) / (365.0 * 86_400_000L)
        val v = Pricing.smileVol(if (vol > 0) vol else 0.3, spot, strike, call)
        val g = Pricing.blackScholes(spot, strike, jahre, v, call)
        if (!(g.price > 0)) return null
        val tag = java.time.Instant.ofEpochMilli(verfall).atZone(java.time.ZoneId.of("Europe/Berlin")).toLocalDate()
        return Wette(
            symbol, call, strike, verfall, tag.toEpochDay() * 86_400_000L, wochen, g.price,
            abs(g.delta) * spot / g.price, (-g.theta * 7 / g.price).coerceAtLeast(0.0),
        )
    }
}
