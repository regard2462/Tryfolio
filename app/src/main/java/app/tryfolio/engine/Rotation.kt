package app.tryfolio.engine

import app.tryfolio.data.Candle
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

// Momentum rotation (0.78): out of 2 to 10 securities, those that rose most strongly in the last months stay
// in the portfolio. Ranking is on the last trading day of each month by closing price, trading at the open of the
// next trading day, with spread per side and order fee per order as in the strategy test. It is compared with the
// universe bought once with equal weights and then held. Results have the form of the strategy test, so that
// metrics, significance, training and test period and trading style use the same functions. Without taxes.
object Rotation {

    const val MIN_WERTE = 2
    const val MAX_WERTE = 10

    // Lookback in months to choose from
    val MONATE = listOf(1, 3, 6, 9, 12)

    // Trading days over which the volatility for weighting is measured (about a quarter)
    const val SCHWANKUNG_TAGE = 63

    // Reallocations of a held security below this share of the portfolio value are skipped (saves order fees)
    const val BAGATELLE = 0.01

    // Minimum number of trading days in the period
    const val MIN_TAGE = 120

    private const val JAHR_MS = 365.25 * 86_400_000.0

    enum class Gewichtung { GLEICH, SCHWANKUNG }

    // monate: lookback. halten: number of best securities in the portfolio. gewichtung: equal or inverse to volatility.
    // absolut: a security only stays if its return in the lookback is above that of the fallback security (without
    // fallback security above zero); free slots go into the fallback security, without it into cash.
    data class Wahl(val monate: Int = 6, val halten: Int = 2, val gewichtung: Gewichtung = Gewichtung.GLEICH, val absolut: Boolean = false)

    // Prices of the securities on common trading days (Taktik.gemeinsam), the fallback security on the same days.
    class Daten(val werte: List<StrategieLabor.Daten>, val ausweich: StrategieLabor.Daten? = null) {
        val n: Int = werte.firstOrNull()?.kerzen?.size ?: 0
        init {
            require(werte.all { it.kerzen.size == n })
            require(ausweich == null || ausweich.kerzen.size == n)
        }

        // All traded securities, the fallback security last
        val alle: List<StrategieLabor.Daten> = werte + listOfNotNull(ausweich)

        // Last trading days of the months, ascending
        val monatsenden: IntArray by lazy { if (n == 0) IntArray(0) else (0 until n).filter { werte[0].isMonthEnd(it) }.toIntArray() }
    }

    fun daten(werte: List<List<Candle>>, ausweich: List<Candle>?): Daten {
        val g = Taktik.sharedPart(werte + listOfNotNull(ausweich))
        return Daten(g.take(werte.size).map { StrategieLabor.Daten(it) }, if (ausweich != null) StrategieLabor.Daten(g.last()) else null)
    }

    // Rank of a security at a month end: position in Daten.werte and return in the lookback as a fraction.
    data class Rang(val wert: Int, val rendite: Double)

    // Ranking at the month end with number j (in Daten.monatsenden), best return first; empty as long as the
    // lookback is not filled.
    fun rankingOf(d: Daten, j: Int, monate: Int): List<Rang> {
        if (j < monate || j >= d.monatsenden.size) return emptyList()
        val heute = d.monatsenden[j]
        val damals = d.monatsenden[j - monate]
        return d.werte.mapIndexed { k, w -> Rang(k, yieldOf(w, damals, heute)) }.sortedByDescending { it.rendite }
    }

    private fun yieldOf(w: StrategieLabor.Daten, von: Int, bis: Int): Double =
        if (w.schluss[von] > 0) w.schluss[bis] / w.schluss[von] - 1.0 else 0.0

    // Standard deviation of the daily returns of the last SCHWANKUNG_TAGE trading days up to and including day i.
    internal fun fluctuationOf(w: StrategieLabor.Daten, i: Int): Double? {
        if (i < SCHWANKUNG_TAGE) return null
        val r = (i - SCHWANKUNG_TAGE + 1..i).map { if (w.schluss[it - 1] > 0) w.schluss[it] / w.schluss[it - 1] - 1.0 else 0.0 }
        val sd = sqrt(StrategieLabor.portfolioVariance(r))
        return sd.takeIf { it > 1e-9 }
    }

    // Target weights at month end j: one weight per security, after it (with fallback security) that of the fallback security. The sum
    // is at most 1, the rest is cash. Null as long as the lookback is not filled.
    fun weightsOf(d: Daten, j: Int, w: Wahl): DoubleArray? {
        val rang = rankingOf(d, j, w.monate)
        if (rang.isEmpty()) return null
        val heute = d.monatsenden[j]
        val plaetze = w.halten.coerceIn(1, d.werte.size)
        val schwelle = when {
            !w.absolut -> Double.NEGATIVE_INFINITY
            d.ausweich != null -> yieldOf(d.ausweich, d.monatsenden[j - w.monate], heute)
            else -> 0.0
        }
        val gewaehlt = rang.take(plaetze).filter { it.rendite > schwelle }
        val g = DoubleArray(d.alle.size)
        val anteil = gewaehlt.size.toDouble() / plaetze
        val invers = if (w.gewichtung == Gewichtung.SCHWANKUNG) gewaehlt.map { r -> fluctuationOf(d.werte[r.wert], heute)?.let { 1.0 / it } } else emptyList()
        if (invers.isNotEmpty() && invers.all { it != null }) {
            val summe = invers.sumOf { it!! }
            gewaehlt.forEachIndexed { i, r -> g[r.wert] = anteil * invers[i]!! / summe }
        } else {
            gewaehlt.forEach { g[it.wert] = 1.0 / plaetze }
        }
        if (d.ausweich != null) g[d.werte.size] = max(0.0, 1.0 - g.sum())
        return g
    }

    // Target weights after the close of each day; null on days without a decision.
    fun dependencyTargets(d: Daten, w: Wahl): Array<DoubleArray?> {
        val z = arrayOfNulls<DoubleArray>(d.n)
        for (j in d.monatsenden.indices) weightsOf(d, j, w)?.let { z[d.monatsenden[j]] = it }
        return z
    }

    // First day on which the rotation can trade: the trading day after the first decision. d.n without a decision.
    fun firstDayOfMonthIndex(d: Daten, w: Wahl): Int = if (d.monatsenden.size > w.monate) d.monatsenden[w.monate] + 1 else d.n

    // Plays the rotation from von (inclusive) to bis (exclusive) with fresh starting capital. On the first
    // day the latest decision before it applies, after that reallocation happens on the day after each decision.
    fun simulate(d: Daten, ziele: Array<DoubleArray?>, von: Int, bis: Int, kosten: StrategieLabor.Kosten, start: Double = StrategieLabor.START): StrategieLabor.Ergebnis? {
        if (von < 1 || bis > d.n) return null
        val anfang = (von - 1 downTo 0).firstNotNullOfOrNull { ziele[it] } ?: return null
        return runOnce(d, von, bis, kosten, start) { i -> if (i == von) anfang else ziele[i - 1] }
    }

    // Buy and hold: on the first day all securities of the universe in equal parts, after that no order.
    fun buyAndHold(d: Daten, von: Int, bis: Int, kosten: StrategieLabor.Kosten, start: Double = StrategieLabor.START): StrategieLabor.Ergebnis? {
        if (d.werte.isEmpty()) return null
        val gleich = DoubleArray(d.alle.size) { if (it < d.werte.size) 1.0 / d.werte.size else 0.0 }
        return runOnce(d, von, bis, kosten, start) { i -> if (i == von) gleich else null }
    }

    // Portfolio of several securities: zielAm(i) gives the weights to reallocate to at the open of day i
    // (null = no order). First sales, then purchases from the free money. A trade is a security of the universe
    // from the first purchase to the complete sale; its result is all proceeds divided by all purchase amounts, after
    // costs. The fallback security does not count as a trade.
    private fun runOnce(d: Daten, von: Int, bis: Int, kosten: StrategieLabor.Kosten, start: Double, zielAm: (Int) -> DoubleArray?): StrategieLabor.Ergebnis? {
        if (von < 0 || bis > d.n || bis - von < 2) return null
        val m = d.alle.size
        val universum = d.werte.size
        val zeit = d.werte[0].kerzen
        val stueck = DoubleArray(m)
        val einsatz = DoubleArray(m)
        val erloes = DoubleArray(m)
        val kaufTag = IntArray(m)
        val geschaefte = ArrayList<StrategieLabor.Geschaeft>()
        var bar = start
        var trades = 0
        var gewinner = 0
        var tageDrin = 0
        val werte = DoubleArray(bis - von)
        val renditen = ArrayList<Double>(bis - von)
        var hoechst = start
        var rueckgang = 0.0
        var vorher = start

        fun closeIt(k: Int, i: Int, offen: Boolean) {
            if (k < universum && einsatz[k] > 0) {
                if (erloes[k] > einsatz[k]) gewinner++
                geschaefte += StrategieLabor.Geschaeft(zeit[kaufTag[k]].t, zeit[i].t, erloes[k] / einsatz[k] - 1.0, i - kaufTag[k], offen)
            }
            stueck[k] = 0.0
            einsatz[k] = 0.0
            erloes[k] = 0.0
        }

        for (i in von until bis) {
            val ziel = zielAm(i)
            if (ziel != null) {
                val kurs = DoubleArray(m) { d.alle[it].openingPrice(i) }
                val gesamt = bar + (0 until m).sumOf { stueck[it] * kurs[it] }
                val diff = DoubleArray(m) { gesamt * ziel[it] - stueck[it] * kurs[it] }
                for (k in 0 until m) {
                    if (stueck[k] <= 0.0 || diff[k] >= 0) continue
                    val ganz = ziel[k] <= 0.0
                    if (!ganz && -diff[k] < BAGATELLE * gesamt) continue
                    val menge = if (ganz) stueck[k] else minOf(stueck[k], -diff[k] / kurs[k])
                    val geld = menge * Pricing.bid(kurs[k], kosten.spreadBps) - kosten.gebuehr
                    bar += geld
                    erloes[k] += geld
                    stueck[k] -= menge
                    if (ganz) closeIt(k, i, false)
                }
                val kaeufe = (0 until m).filter { diff[it] > 0 && kurs[it] > 0 && (stueck[it] <= 0.0 || diff[it] >= BAGATELLE * gesamt) }
                val bedarf = kaeufe.sumOf { diff[it] }
                val faktor = if (bedarf > bar && bedarf > 0) max(0.0, bar) / bedarf else 1.0
                for (k in kaeufe) {
                    val geld = diff[k] * faktor
                    if (geld <= kosten.gebuehr) continue
                    if (stueck[k] <= 0.0) {
                        kaufTag[k] = i
                        if (k < universum) trades++
                    }
                    stueck[k] += (geld - kosten.gebuehr) / Pricing.ask(kurs[k], kosten.spreadBps)
                    einsatz[k] += geld
                    bar -= geld
                }
            }
            if ((0 until universum).any { stueck[it] > 0 }) tageDrin++
            val wert = bar + (0 until m).sumOf { stueck[it] * d.alle[it].schluss[i] }
            werte[i - von] = wert
            hoechst = max(hoechst, wert)
            if (hoechst > 0) rueckgang = max(rueckgang, 1.0 - wert / hoechst)
            renditen += if (vorher > 0) wert / vorher - 1.0 else 0.0
            vorher = wert
        }
        // Open securities count at the closing price and as a trade
        for (k in 0 until universum) {
            if (stueck[k] <= 0.0) continue
            erloes[k] += stueck[k] * Pricing.bid(d.alle[k].schluss[bis - 1], kosten.spreadBps) - kosten.gebuehr
            closeIt(k, bis - 1, true)
        }
        val endwert = werte.last()
        val jahre = (zeit[bis - 1].t - zeit[von].t) / JAHR_MS
        return StrategieLabor.Ergebnis(
            endwert = endwert,
            renditeJahr = if (jahre < 0.25) null else if (endwert <= 0) -1.0 else (endwert / start).pow(1.0 / jahre) - 1.0,
            maxRueckgang = rueckgang,
            trades = trades,
            treffer = if (trades > 0) gewinner.toDouble() / trades else null,
            imMarkt = tageDrin.toDouble() / (bis - von),
            verlauf = (von until bis).map { zeit[it].t to werte[it - von] },
            renditen = renditen,
            sharpe = StrategieLabor.sharpe(renditen),
            jahre = jahre,
            geschaefte = geschaefte.sortedBy { it.ausstieg },
        )
    }

    // von: first computed day, grenze: first day of the test period. Rotation and buy and hold each over the whole
    // period, the training period and the test period, each part with fresh starting capital. heute: weights of the
    // latest decision (as in gewichte), rang: its ranking.
    class Bericht(
        val von: Int, val grenze: Int,
        val gesamt: StrategieLabor.Ergebnis, val lern: StrategieLabor.Ergebnis, val pruef: StrategieLabor.Ergebnis,
        val haltenGesamt: StrategieLabor.Ergebnis, val haltenLern: StrategieLabor.Ergebnis, val haltenPruef: StrategieLabor.Ergebnis,
        val heute: DoubleArray, val rang: List<Rang>, val entscheidung: Long,
    )

    // Computes from candle ab, at the earliest from the first day with a decision and from fruehestens (so that several
    // lookbacks compare the same period). Null with under MIN_TAGE trading days.
    fun verify(d: Daten, ab: Int, kosten: StrategieLabor.Kosten, w: Wahl, fruehestens: Int = 0): Bericht? {
        if (d.werte.size < MIN_WERTE || d.werte.size > MAX_WERTE) return null
        val von = maxOf(ab, firstDayOfMonthIndex(d, w), fruehestens, 1)
        val n = d.n
        if (n - von < MIN_TAGE) return null
        val z = dependencyTargets(d, w)
        val s = StrategieLabor.trainingSplitIndex(von, n)
        val letzte = d.monatsenden.indices.lastOrNull { z[d.monatsenden[it]] != null } ?: return null
        return Bericht(
            von, s,
            simulate(d, z, von, n, kosten) ?: return null,
            simulate(d, z, von, s, kosten) ?: return null,
            simulate(d, z, s, n, kosten) ?: return null,
            buyAndHold(d, von, n, kosten) ?: return null,
            buyAndHold(d, von, s, kosten) ?: return null,
            buyAndHold(d, s, n, kosten) ?: return null,
            z[d.monatsenden[letzte]]!!, rankingOf(d, letzte, w.monate), d.werte[0].kerzen[d.monatsenden[letzte]].t,
        )
    }

    // First day from which all lookbacks from MONATE have a decision (start of the longest lookback).
    fun commonStart(d: Daten, w: Wahl): Int = firstDayOfMonthIndex(d, w.copy(monate = MONATE.max()))

    // Main calculation over the same period as the rows of the other lookbacks, so that the row of the chosen lookback
    // shows the same return as the key figure. If the history is not enough for that, the lookback's own start applies.
    fun mainReport(d: Daten, ab: Int, kosten: StrategieLabor.Kosten, w: Wahl): Bericht? =
        verify(d, ab, kosten, w, commonStart(d, w)) ?: verify(d, ab, kosten, w)

    // The same choice with every lookback from MONATE over the same period (from the first day of the longest lookback).
    fun lookbackReports(d: Daten, ab: Int, kosten: StrategieLabor.Kosten, w: Wahl): List<Pair<Int, Bericht>> {
        val gemeinsam = commonStart(d, w)
        return MONATE.mapNotNull { m -> verify(d, ab, kosten, w.copy(monate = m), gemeinsam)?.let { m to it } }
    }

    // Buy and hold of a benchmark index over the same period; null without prices in it.
    fun index(kerzen: List<Candle>, vonMs: Long, bisMs: Long, kosten: StrategieLabor.Kosten): StrategieLabor.Ergebnis? {
        val (teil, ab) = StrategieLabor.candleWindow(kerzen, vonMs, bisMs) ?: return null
        return StrategieLabor.verify(teil, ab, kosten, listOf(StrategieLabor.Regel(StrategieLabor.Art.HALTEN))).firstOrNull()?.gesamt
    }
}
