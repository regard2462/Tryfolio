package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.ln

// P/E on average earnings (0.77): price divided by the mean EPS of the last up to five
// fiscal years. A single record or loss year distorts the normal P/E, especially for cyclicals; the average
// smooths that. Splits are detected per year from the share count: Yahoo usually converts EPS itself, where
// not, the split factor is added.
object GewinnSchnitt {
    const val MAX_JAHRE = 5
    const val MIN_JAHRE = 3

    // from this deviation of the last annual earnings from the average (percent) a note is shown. At +50 % the P/E on
    // the average is half above the normal P/E.
    const val SCHWELLE = 50.0

    // smaller split ratios get lost in the spread of the share count and are not detected
    private const val SPLIT_MIN = 1.35

    // gap between two fiscal years in days from which the series counts as interrupted (52 and 53 weeks included)
    private const val LUECKE_TAGE = 400L

    private const val TAG_MS = 86_400_000L

    enum class Lage { GLEICH, UEBER, UNTER }

    class Ergebnis(
        val kgv: Double,
        val schnitt: Double,
        val jahre: Int,
        val letztesJahr: Int,
        val letzter: Double,
        // last annual earnings against the average in percent
        val abweichung: Double,
        val lage: Lage,
        // every year of the series was above the previous one: steady growth, not a peak after a decline
        val stetig: Boolean = false,
        // one year of the series was a loss: the average is then pulled down, the last earnings are not a peak but the recovery
        val verlustjahr: Boolean = false,
    )

    class Gewinn(val tag: Long, val jahr: Int, val wert: Double)

    // P/E on average earnings where the last annual earnings are a peak (far above the average, and earnings
    // fluctuate: cyclical industry or a decline in the series); otherwise null. The valuation row of the page, the
    // valuation sheet and the fair value calculator all compute with this P/E so that they state the same number.
    // [0.81, round 7b] After a loss year the average pulls the earnings down, the last earnings are then the recovery and not a
    // peak: the P/E from the average would turn the valuation red although the P/E of the last twelve months is low. For
    // cyclicals the average over the cycle stays, also with a loss year.
    fun peakEarningsPe(e: Ergebnis?, zyklisch: Boolean): Double? =
        e?.takeIf { it.lage == Lage.UEBER && (zyklisch || (!it.stetig && !it.verlustjahr)) && it.kgv > 0 && it.kgv.isFinite() }?.kgv

    // EPS of a fiscal year; without that figure net income divided by shares outstanding
    fun earningsPerShare(j: Qualitaet.Jahr): Double? {
        j.gewinnJeAktie?.takeIf { it.isFinite() }?.let { return it }
        val n = j.nettogewinn ?: return null
        val a = j.aktien?.takeIf { it > 0 } ?: return null
        return (n / a).takeIf { it.isFinite() }
    }

    // EPS of a fiscal year in today's shares: for gewinnJeAktie checks separately against nettogewinn / (aktien * f)
    // vs. nettogewinn / aktien whether the source has already split-adjusted the EPS (prevents double adjustment).
    fun splitAdjustedEps(j: Qualitaet.Jahr, splitFaktor: Double): Double? {
        val f = if (splitFaktor.isFinite() && splitFaktor > 0.0) splitFaktor else 1.0
        val a = (j.aktien ?: j.aktienAusgegeben)?.takeIf { it > 0 && it.isFinite() }
        val n = j.nettogewinn?.takeIf { it.isFinite() }
        val eps = j.gewinnJeAktie?.takeIf { it.isFinite() }
        if (eps != null) {
            if (f == 1.0) return eps
            if (n != null && n != 0.0 && a != null && eps != 0.0) {
                val bereinigt = n / (a * f)
                val unbereinigt = n / a
                if (bereinigt.isFinite() && unbereinigt.isFinite() && bereinigt != 0.0 && unbereinigt != 0.0) {
                    val schonBereinigt = abs(ln(abs(eps / bereinigt))) < abs(ln(abs(eps / unbereinigt)))
                    return if (schonBereinigt) eps else (eps / f).takeIf { it.isFinite() }
                }
            }
            return (eps / f).takeIf { it.isFinite() }
        }
        if (n == null || a == null) return null
        return (n / (a * f)).takeIf { it.isFinite() }
    }

    // EPS per year in today's shares. aktienJetzt: shares outstanding today (0 or null if unknown; then
    // the number of the last year applies).
    fun seriesOf(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split>, aktienJetzt: Double?): List<Gewinn> {
        val mitGewinn = jahre.sortedBy { it.ende }.mapNotNull { j ->
            val tag = Historie078.dateOf(j.ende) ?: return@mapNotNull null
            val g = earningsPerShare(j) ?: return@mapNotNull null
            Triple(j, tag, g)
        }
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: mitGewinn.lastOrNull()?.first?.let { it.aktien ?: it.aktienAusgegeben }?.takeIf { it > 0 }
        return mitGewinn.map { (j, tag, g) ->
            val f = cumulativeSplitFactor(j, splits, bezug)
            val wert = splitAdjustedEps(j, f) ?: g
            Gewinn(tag, j.ende.take(4).toIntOrNull() ?: 0, wert)
        }
    }

    // whether the share count of one of the last years deviates so far from today's that a split may be behind it. Only
    // then does the calculation need the split list.
    fun isSplitSuspected(jahre: List<Qualitaet.Jahr>, aktienJetzt: Double?): Boolean {
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien?.takeIf { it > 0 } ?: return false
        return jahre.takeLast(MAX_JAHRE + 1).any { j ->
            val a = j.aktien?.takeIf { it > 0 } ?: return@any false
            maxOf(a, bezug) / minOf(a, bezug) >= SPLIT_MIN
        }
    }

    // [Gemini review] share count of a year in today's shares: daily prices are retroactively converted for splits, the share count of the
    // statements often is not. If a split lies after the reference date and the number gets closer to today's with the factor, it applies times the factor.
    fun sharesInTodaysTerms(j: Qualitaet.Jahr, splits: List<Splits.Split>, aktienJetzt: Double?): Double? {
        val a = j.aktien?.takeIf { it > 0 && it.isFinite() } ?: return null
        return a * cumulativeSplitFactor(j, splits, aktienJetzt)
    }

    // factor by which a year's share count is brought to today's shares (1.0 if the number is already adjusted or there is no
    // split after the reference date). The year's EPS is divided by the same factor.
    fun cumulativeSplitFactor(j: Qualitaet.Jahr, splits: List<Splits.Split>, aktienJetzt: Double?): Double {
        val a = (j.aktien ?: j.aktienAusgegeben)?.takeIf { it > 0 && it.isFinite() } ?: return 1.0
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: return 1.0
        val tag = Historie078.dateOf(j.ende) ?: return 1.0
        val r = splits.filter { it.t / TAG_MS > tag && it.verhaeltnis > 0 }.fold(1.0) { f, s -> f * s.verhaeltnis }
        val unbereinigt = r.isFinite() && (r >= SPLIT_MIN || r <= 1 / SPLIT_MIN) && abs(ln(bezug / (a * r))) < abs(ln(bezug / a))
        return if (unbereinigt) r else 1.0
    }

    // Suspicion of a split that the split list does not resolve. [0.90] A split shows as a jump in the share count from one year to the next (from SPLIT_MIN)
    // and is in the split list; a capital increase grows year after year and is not a split (Realty Income: 660 to 934 million shares in six
    // years, factor 1.41 overall, at most 1.2 per year). Therefore the largest jump between two years after subtracting the known splits counts,
    // including the jump from the last statement to today's share count.
    fun isSplitUnresolved(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split>, aktienJetzt: Double?): Boolean {
        if (!isSplitSuspected(jahre, aktienJetzt)) return false
        val bezug = aktienJetzt?.takeIf { it > 0 } ?: jahre.lastOrNull()?.aktien?.takeIf { it > 0 } ?: return false
        val serie = jahre.takeLast(MAX_JAHRE + 1).sortedBy { it.ende }.mapNotNull { sharesInTodaysTerms(it, splits, bezug) } + bezug
        return serie.zipWithNext().any { (x, y) -> maxOf(x, y) / minOf(x, y) >= SPLIT_MIN }
    }

    // last contiguous years (at most MAX_JAHRE), oldest first
    private fun lastOne(r: List<Gewinn>): List<Gewinn> {
        val aus = ArrayList<Gewinn>()
        for (g in r.asReversed()) {
            if (aus.isNotEmpty() && aus.last().tag - g.tag > LUECKE_TAGE) break
            aus += g
            if (aus.size == MAX_JAHRE) break
        }
        return aus.asReversed()
    }

    // kurs in the reporting currency of the earnings. null with fewer than MIN_JAHRE years, with a non-positive average or
    // unusable price.
    fun computeFrom(jahre: List<Qualitaet.Jahr>, splits: List<Splits.Split>, aktienJetzt: Double?, kurs: Double): Ergebnis? {
        if (!kurs.isFinite() || kurs <= 0) return null
        val r = lastOne(seriesOf(jahre, splits, aktienJetzt))
        if (r.size < MIN_JAHRE) return null
        val schnitt = r.sumOf { it.wert } / r.size
        if (!schnitt.isFinite() || schnitt <= 0) return null
        val kgv = kurs / schnitt
        if (!kgv.isFinite() || kgv >= 1000) return null
        val l = r.last()
        val abw = (l.wert / schnitt - 1.0) * 100.0
        val lage = when {
            l.wert <= 0 -> Lage.GLEICH
            abw >= SCHWELLE -> Lage.UEBER
            abw <= -SCHWELLE -> Lage.UNTER
            else -> Lage.GLEICH
        }
        return Ergebnis(kgv, schnitt, r.size, l.jahr, l.wert, abw, lage, r.zipWithNext().all { (a, b) -> b.wert > a.wert }, r.any { it.wert < 0 })
    }
}
