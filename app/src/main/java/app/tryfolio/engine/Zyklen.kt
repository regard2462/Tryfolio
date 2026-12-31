package app.tryfolio.engine

import app.tryfolio.engine.Fruehindikator.Phase

// Cycles (0.88): per cycle a fixed, traceable rule that cuts phases out of a series. From the same phases
// come the current phase, its duration, the average of the previous phases of the same type and the assessment. Pure computation
// on monthly figures (year times 12 plus month minus 1, like RezessionNyFed.monat), without fetching.
//
// Two rules cut phases:
//  1. Turning points (zigzag): a high counts only once the series has afterwards fallen by the threshold, a low only after a
//     rise by the threshold. In between the series rises or falls. With equal values the last month counts. The
//     threshold is fixed per cycle (absolute in points or as a fraction).
//  2. Marks: the phases are already fixed (NBER dating of the US business cycle, phase of the OECD leading indicator).
// A turning point is confirmed only once the series has deviated by the threshold. The current phase starts in the month of
// the last confirmed turning point.
object Zyklen {

    enum class Einheit { MONATE, JAHRE }

    // art: key of the phase. von: month in which it began. bis: month in which the next one began, null = ongoing.
    // rand: the start is at the beginning of the series, the phase may have been running longer (does not count for the average).
    data class Lauf(val art: String, val von: Int, val bis: Int?, val rand: Boolean = false)

    // Turning point: month, high or low, value, at the edge of the series
    data class Marke(val monat: Int, val hoch: Boolean, val wert: Double, val rand: Boolean = false)

    fun monthOf(jahr: Int, monat: Int) = jahr * 12 + monat - 1
    fun yearFor(m: Int) = m.floorDiv(12)
    fun monthOfYear(m: Int) = m.mod(12) + 1

    // Month number of a day since 1970
    fun monthOfEpochDay(tag: Long): Int = java.time.LocalDate.ofEpochDay(tag).let { monthOf(it.year, it.monthValue) }

    // Series of (day since 1970, value) to one value per month (the last value of the month), oldest first
    fun monthlySeries(tage: List<Pair<Long, Double>>): List<Pair<Int, Double>> =
        tage.sortedBy { it.first }.map { monthOfEpochDay(it.first) to it.second }.groupBy { it.first }.map { (m, l) -> m to l.last().second }.sortedBy { it.first }

    // ------------------------------------------------------------ Turning points

    // relativ: threshold as a fraction (0.25 = 25 %), only for series above zero; otherwise distance in units of the series.
    fun turningMarks(reihe: List<Pair<Int, Double>>, schwelle: Double, relativ: Boolean): List<Marke> {
        if (reihe.size < 2) return emptyList()
        fun isRising(tief: Double, v: Double) = if (relativ) tief > 0 && v >= tief * (1 + schwelle) - 1e-12 else v - tief >= schwelle - 1e-9
        fun isFalling(hoch: Double, v: Double) = if (relativ) v > 0 && hoch >= v * (1 + schwelle) - 1e-12 else hoch - v >= schwelle - 1e-9
        val aus = ArrayList<Marke>()
        var richtung = 0
        var hochI = 0
        var tiefI = 0
        fun markOf(i: Int, hoch: Boolean) {
            aus += Marke(reihe[i].first, hoch, reihe[i].second, rand = i == 0)
        }
        for (i in 1 until reihe.size) {
            val v = reihe[i].second
            when (richtung) {
                0 -> {
                    if (v >= reihe[hochI].second) hochI = i
                    if (v <= reihe[tiefI].second) tiefI = i
                    if (isRising(reihe[tiefI].second, v)) {
                        markOf(tiefI, false); richtung = 1; hochI = i
                    } else if (isFalling(reihe[hochI].second, v)) {
                        markOf(hochI, true); richtung = -1; tiefI = i
                    }
                }
                1 -> {
                    if (v >= reihe[hochI].second) hochI = i
                    else if (isFalling(reihe[hochI].second, v)) { markOf(hochI, true); richtung = -1; tiefI = i }
                }
                else -> {
                    if (v <= reihe[tiefI].second) tiefI = i
                    else if (isRising(reihe[tiefI].second, v)) { markOf(tiefI, false); richtung = 1; hochI = i }
                }
            }
        }
        return aus
    }

    // Phases between the turning points: after a low the series rises, after a high it falls. Before the first
    // turning point there is no phase (the start is unknown). The last phase is ongoing.
    fun runsFromTurns(w: List<Marke>, steigend: String, fallend: String): List<Lauf> =
        w.mapIndexed { i, m -> Lauf(if (m.hoch) fallend else steigend, m.monat, w.getOrNull(i + 1)?.monat, m.rand) }

    // Phases of a cycle from the zigzag of a series
    fun zigzagRuns(reihe: List<Pair<Int, Double>>, schwelle: Double, relativ: Boolean, steigend: String, fallend: String): List<Lauf> =
        runsFromTurns(turningMarks(reihe, schwelle, relativ), steigend, fallend)

    // Phases from marks that are already fixed: sequence (month, type), each type applies from its month until the next
    fun runsFromMarks(marken: List<Pair<Int, String>>, ersterRand: Boolean = false): List<Lauf> =
        marken.mapIndexed { i, (m, art) -> Lauf(art, m, marken.getOrNull(i + 1)?.first, rand = ersterRand && i == 0) }

    // US business cycle after the NBER: recessions as (year, month of the peak, year, month of the trough); with only two numbers
    // (year, month of the peak) the recession has not yet ended. From the trough after the Second World War: expansion from
    // trough to the next peak, recession from peak to trough. nach: first month that counts.
    fun nberRuns(rezessionen: List<IntArray>, nach: Int = monthOf(1945, 10)): List<Lauf> {
        val marken = rezessionen.sortedBy { it[0] * 12 + it[1] }.flatMap { r ->
            if (r.size >= 4) listOf(monthOf(r[0], r[1]) to REZESSION, monthOf(r[2], r[3]) to EXPANSION) else listOf(monthOf(r[0], r[1]) to REZESSION)
        }.filter { it.first >= nach }
        return runsFromMarks(marken)
    }

    const val EXPANSION = "expansion"
    const val REZESSION = "rezession"

    // Phase of the OECD leading indicator per month (rule of Fruehindikator.phase: above or below 100, direction against the
    // previous month): each change of phase starts a run. The first run starts at the edge of the series.
    fun cliRuns(reihe: List<Pair<Int, Double>>): List<Lauf> {
        val aus = ArrayList<Lauf>()
        for (i in 1 until reihe.size) {
            val p = Fruehindikator.phase(reihe[i].second, reihe[i - 1].second).name
            val letzter = aus.lastOrNull()
            if (letzter == null || letzter.art != p) {
                if (letzter != null) aus[aus.size - 1] = letzter.copy(bis = reihe[i].first)
                aus += Lauf(p, reihe[i].first, null, rand = letzter == null)
            }
        }
        return aus
    }

    // ------------------------------------------------------------ Evaluation

    // dauer: months since the start of the current phase until now. dauern: durations of the completed phases of the same type (without
    // the one at the edge of the series), n = their number, von and bis: year of the first and last counted phase. kuerzer: how many of
    // them were shorter than the current one, gleich: how many were equally long.
    data class Auswertung(
        val aktuell: Lauf, val dauer: Int, val dauern: List<Int>, val median: Double?, val mittel: Double?,
        val von: Int?, val bis: Int?, val kuerzer: Int, val gleich: Int,
    ) {
        val n: Int get() = dauern.size
    }

    fun median(w: List<Int>): Double? {
        if (w.isEmpty()) return null
        val s = w.sorted()
        return if (s.size % 2 == 1) s[s.size / 2].toDouble() else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    // jetzt: month of the last value of the series. null without a current phase.
    fun evaluate(laeufe: List<Lauf>, jetzt: Int): Auswertung? {
        val aktuell = laeufe.lastOrNull()?.takeIf { it.bis == null } ?: return null
        val fertig = laeufe.filter { it.bis != null && !it.rand && it.art == aktuell.art }
        val dauern = fertig.map { it.bis!! - it.von }
        val dauer = (jetzt - aktuell.von).coerceAtLeast(0)
        return Auswertung(
            aktuell, dauer, dauern, median(dauern), dauern.takeIf { it.isNotEmpty() }?.average(),
            fertig.firstOrNull()?.let { yearFor(it.von) }, fertig.lastOrNull()?.let { yearFor(it.bis!!) },
            dauern.count { it < dauer }, dauern.count { it == dauer },
        )
    }

    // Display: whole years for annual series, otherwise months
    fun inCycleUnit(monate: Double, einheit: Einheit): Double = if (einheit == Einheit.JAHRE) monate / 12.0 else monate

    // Minimum number of completed phases for average and assessment
    const val MIN_N = 3

    // ------------------------------------------------------------ Indications

    // An indication: wert (null without data), whether the rule points to a change of the current phase (null: for this phase
    // there is no rule or no data), month of the value
    data class Anzeichen(val id: String, val wert: Double?, val deutet: Boolean?, val monat: Int? = null)

    // Value of a series m months before the last month (the last value up to then), null without one
    fun valueBeforeMonth(reihe: List<Pair<Int, Double>>, m: Int): Double? {
        val ziel = (reihe.lastOrNull()?.first ?: return null) - m
        return reihe.lastOrNull { it.first <= ziel }?.second
    }

    // Change in points against m months before
    fun changeOf(reihe: List<Pair<Int, Double>>, m: Int): Double? {
        val jetzt = reihe.lastOrNull()?.second ?: return null
        return valueBeforeMonth(reihe, m)?.let { jetzt - it }
    }

    // Change in percent against m months before (only for values above zero)
    fun percentChangeOver(reihe: List<Pair<Int, Double>>, m: Int): Double? {
        val jetzt = reihe.lastOrNull()?.second ?: return null
        val vor = valueBeforeMonth(reihe, m) ?: return null
        return if (vor > 0 && jetzt > 0) (jetzt / vor - 1.0) * 100.0 else null
    }

    // Annual rate per month in percent (value against the value twelve months before, only for values above zero), oldest first
    fun annualSeries(reihe: List<Pair<Int, Double>>): List<Pair<Int, Double>> {
        val m = reihe.associate { it.first to it.second }
        return reihe.mapNotNull { (k, v) -> m[k - 12]?.takeIf { it > 0 && v > 0 }?.let { k to (v / it - 1.0) * 100.0 } }
    }

    // Annual rate of an index in percent in month k (index against twelve months before), null without both values
    fun annualizedRate(reihe: List<Pair<Int, Double>>, k: Int): Double? {
        val m = reihe.associate { it.first to it.second }
        val jetzt = m[k] ?: return null
        val vor = m[k - 12] ?: return null
        return if (vor > 0) (jetzt / vor - 1.0) * 100.0 else null
    }

    // ------------------------------------------------------------ Industries and stocks

    // Stock from the catalog: symbol, country, industry key
    data class Wert(val symbol: String, val name: String, val land: String, val branche: String)

    // Affected securities: first one's own (portfolio and watchlist) in the industries or among the examples, then
    // well-known examples that the catalog knows and that are not already one's own. land: only securities of this country (alpha-2).
    class Betroffen(val eigene: List<Wert>, val beispiele: List<Wert>)

    fun affectedOnes(
        katalog: List<Wert>, eigeneSymbole: Set<String>, branchen: Set<String>, beispiele: List<String>, land: String? = null,
        max: Int = 5,
    ): Betroffen {
        val passt = { w: Wert -> (w.branche in branchen || w.symbol in beispiele) && (land == null || w.land == land) }
        val eigene = katalog.filter { it.symbol in eigeneSymbole && passt(it) }.distinctBy { it.symbol }
        val nach = beispiele.withIndex().associate { it.value to it.index }
        val bekannt = if (beispiele.isEmpty()) {
            katalog.filter { it.branche in branchen && (land == null || it.land == land) }
        } else {
            katalog.filter { it.symbol in nach && (land == null || it.land == land) }.sortedBy { nach[it.symbol] }
        }
        val frei = bekannt.filter { it.symbol !in eigeneSymbole }.distinctBy { it.symbol }.take(max)
        return Betroffen(eigene, frei)
    }

    // A phase of the leading indicator as a key
    fun cliPhaseKind(p: Phase): String = p.name
}
