package app.tryfolio.engine

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

// Grid of year by month: return per calendar month and per year from a price series or from ready monthly values.
// Pure calculation without UI (ui/MonatsRaster.kt draws it).
object Monatsraster {

    // monate: return as a fraction (0.05 = 5 %), index 0 is January, null without a value; rendite: return of the calendar year
    class Zeile(val jahr: Int, val monate: List<Double?>, val rendite: Double?)

    // Rows with the newest year first
    class Raster(val zeilen: List<Zeile>)

    // The first month of the series only counts if the series starts in the first
    // days of the month, otherwise it lacks the reference price.
    const val ANFANGSTAGE = 5

    // Monthly returns from a series (time in ms, price): closing price of the month against closing price of the previous month. The
    // first month compares with the first price if it lies in the first days. A month without a previous month in the series
    // (gap) stays empty. Annual return: the months of a year chained, from January on without a gap; otherwise empty.
    fun aus(reihe: List<Pair<Long, Double>>, zone: ZoneId = ZoneOffset.UTC): Raster? {
        val punkte = reihe.filter { it.second.isFinite() && it.second > 0.0 }.sortedBy { it.first }
        if (punkte.size < 2) return null
        class Monat(val schluss: Double, val erster: Double, val ersterTag: Int)
        val je = HashMap<Int, Monat>()
        for ((t, v) in punkte) {
            val d = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
            val k = d.year * 12 + d.monthValue - 1
            val alt = je[k]
            je[k] = if (alt == null) Monat(v, v, d.dayOfMonth) else Monat(v, alt.erster, alt.ersterTag)
        }
        val erster = je.keys.min()
        val monate = LinkedHashMap<Pair<Int, Int>, Double>()
        val luecken = HashSet<Int>()
        for (k in je.keys.sorted()) {
            val m = je.getValue(k)
            val bezug = je[k - 1]?.schluss ?: if (k == erster && m.ersterTag <= ANFANGSTAGE) m.erster else null
            val jahr = k.floorDiv(12)
            if (bezug == null) { if (k != erster) luecken += jahr; continue }
            monate[jahr to k - jahr * 12 + 1] = m.schluss / bezug - 1.0
        }
        return gridFromMonths(monate, null, luecken)
    }

    // Grid from ready monthly values (year to month 1 to 12 to fraction); jahre: ready annual returns, otherwise chained
    // (not for years in ohneJahr, in which a month of the series had no reference).
    fun gridFromMonths(monate: Map<Pair<Int, Int>, Double>, jahre: Map<Int, Double>? = null, ohneJahr: Set<Int> = emptySet()): Raster? {
        val werte = monate.filter { it.key.second in 1..12 && it.value.isFinite() }
        val alleJahre = (werte.keys.map { it.first } + (jahre?.keys ?: emptySet())).distinct().sorted()
        if (alleJahre.isEmpty() || werte.isEmpty()) return null
        val zeilen = alleJahre.map { j ->
            val m = List(12) { werte[j to it + 1] }
            Zeile(j, m, jahre?.get(j) ?: if (j in ohneJahr) null else chainedReturn(m))
        }
        return Raster(zeilen.sortedByDescending { it.jahr })
    }

    // Chained from January without a gap up to the last month with a value; without January or with a gap null
    internal fun chainedReturn(m: List<Double?>): Double? {
        val letzter = m.indexOfLast { it != null }
        if (letzter < 0 || m[0] == null) return null
        var stand = 1.0
        for (i in 0..letzter) stand *= 1.0 + (m[i] ?: return null)
        return stand - 1.0
    }
}
