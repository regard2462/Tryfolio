package app.tryfolio.engine

import app.tryfolio.data.Candle
import java.time.ZoneId

// Comparison with other value series (5.96) in „Was waere, wenn“ (What if) and „Depots vergleichen“ (Compare portfolios): clean
// and examine series, find the common period and run external series through the calculations of Analysis.
object Vergleichsrechnung {

    const val TAG = 86_400_000L

    // Fewer days of history count as too short for a comparison.
    const val MIN_TAGE = 30

    // For politicians: fewer included transactions yield no meaningful portfolio history.
    const val MIN_GESCHAEFTE = 3

    // If a series ends at most this many days before now, it counts as current (weekend, holidays, weekly series of the investors).
    const val AKTUELL_TAGE = 8

    // Upper limit in „Was waere, wenn“: stock, four comparisons and, for the savings plan, the grey deposit line
    // are six lines in the 170 dp high chart, above that it becomes unreadable, and each politician history needs
    // up to 80 price fetches.
    const val MAX_ZIELE = 4

    enum class Status { OK, KEINE_DATEN, ZU_KURZ, ZU_WENIG_GESCHAEFTE }

    data class Spanne(val von: Long, val bis: Long)

    // Sorted by time, only finite values > 0, per point in time the last value.
    fun cleaned(reihe: List<Pair<Long, Double>>): List<Pair<Long, Double>> {
        val sauber = reihe.filter { it.second.isFinite() && it.second > 0 }.sortedBy { it.first }
        val out = ArrayList<Pair<Long, Double>>(sauber.size)
        for (p in sauber) {
            if (out.isNotEmpty() && out.last().first == p.first) out[out.size - 1] = p else out.add(p)
        }
        return out
    }

    // Checked in this order: fewer than two valid points, fewer than MIN_GESCHAEFTE
    // transactions, shorter than minTage days.
    fun status(reihe: List<Pair<Long, Double>>?, geschaefte: Int? = null, minTage: Int = MIN_TAGE): Status {
        val sauber = cleaned(reihe ?: emptyList())
        if (sauber.size < 2) return Status.KEINE_DATEN
        if (geschaefte != null && geschaefte < MIN_GESCHAEFTE) return Status.ZU_WENIG_GESCHAEFTE
        if (sauber.last().first - sauber.first().first < minTage * TAG) return Status.ZU_KURZ
        return Status.OK
    }

    // Common period: von = max(desired, start of each series); bis = min(end of each series), where
    // an end from now - AKTUELL_TAGE counts as now. Null for an empty list, empty series or if
    // bis - von is shorter than MIN_TAGE days.
    fun sharedPart(reihen: List<List<Pair<Long, Double>>>, gewuenscht: Long, jetzt: Long): Spanne? {
        val sauber = reihen.map { cleaned(it) }
        if (sauber.isEmpty() || sauber.any { it.isEmpty() }) return null
        val von = sauber.maxOf { maxOf(gewuenscht, it.first().first) }
        val bis = sauber.minOf { if (it.last().first >= jetzt - AKTUELL_TAGE * TAG) jetzt else it.last().first }
        if (bis - von < MIN_TAGE * TAG) return null
        return Spanne(von, bis)
    }

    // Index of the series that pushes the start back (latest start), if this is more than
    // 3 days after gewuenscht; otherwise null.
    fun limitingSeries(reihen: List<List<Pair<Long, Double>>>, gewuenscht: Long): Int? {
        val anfaenge = reihen.map { cleaned(it).firstOrNull()?.first }
        val spaetester = anfaenge.filterNotNull().maxOrNull() ?: return null
        if (spaetester <= gewuenscht + 3L * TAG) return null
        return anfaenge.indexOf(spaetester)
    }

    // Section from „von“ to „bis“ (both inclusive). If a point lies before von, the section starts
    // with (von, value of that last point before), unless there is already exactly a point
    // at von. Cleans beforehand.
    fun clipSeries(reihe: List<Pair<Long, Double>>, von: Long, bis: Long): List<Pair<Long, Double>> {
        val sauber = cleaned(reihe)
        val drin = sauber.filter { it.first in von..bis }
        if (drin.firstOrNull()?.first == von) return drin
        val vorher = sauber.lastOrNull { it.first < von } ?: return drin
        return listOf(von to vorher.second) + drin
    }

    // Series as daily candles (open = high = low = close = value), so that the calculations of Analysis take them like prices.
    fun asCandles(reihe: List<Pair<Long, Double>>): List<Candle> =
        reihe.map { Candle(it.first, it.second, it.second, it.second, it.second) }

    // Lump-sum investment on an external series; schneiden sets a point on spanne.von, which Analysis takes as the purchase day.
    fun lumpSumResult(reihe: List<Pair<Long, Double>>, betrag: Double, spanne: Spanne): Analysis.LumpSum? =
        Analysis.lumpSum(asCandles(clipSeries(reihe, spanne.von, spanne.bis)), betrag, spanne.von, null, spanne.bis)

    // Savings plan on an external series in the same period.
    fun savingsPlanResult(reihe: List<Pair<Long, Double>>, monatlich: Double, spanne: Spanne, zone: ZoneId = ZoneId.systemDefault()): Analysis.Plan? =
        Analysis.savingsPlan(asCandles(clipSeries(reihe, spanne.von, spanne.bis)), monatlich, spanne.von, null, spanne.bis, zone)

    // Key of a lab rule „ART-a-b-n“ and back (null for an unknown kind or wrong structure).
    fun labRuleKey(r: StrategieLabor.Regel): String = "${r.art.name}-${r.a}-${r.b}-${r.n}"

    fun labRule(s: String): StrategieLabor.Regel? {
        val teile = s.split('-')
        if (teile.size != 4) return null
        val art = StrategieLabor.Art.entries.firstOrNull { it.name == teile[0] } ?: return null
        val zahlen = teile.drop(1).map { it.toIntOrNull() ?: return null }
        return StrategieLabor.Regel(art, zahlen[0], zahlen[1], zahlen[2])
    }

    // Value series of a lab rule over all candles, only points with value > 0; null with fewer than 2 candles
    // or points. This way the indicators run over the whole series.
    fun labSeries(kerzen: List<Candle>, regel: StrategieLabor.Regel, kosten: StrategieLabor.Kosten): List<Pair<Long, Double>>? {
        if (kerzen.size < 2) return null
        val d = StrategieLabor.Daten(kerzen)
        val verlauf = StrategieLabor.calculateIt(d, regel, StrategieLabor.targetOf(d, regel), 0, kerzen.size, kosten)?.verlauf ?: return null
        return verlauf.filter { it.second > 0 }.takeIf { it.size >= 2 }
    }
}
