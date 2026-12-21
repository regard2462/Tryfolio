package app.tryfolio.engine

import app.tryfolio.engine.LangeReihen.Ergebnis
import app.tryfolio.engine.LangeReihen.Haltedauer
import kotlin.math.ln

// Helpers for comparing several mixes in the tool „Lange Sicht“: selection, common period, holding periods,
// logarithmic scale and dodging of the line labels. Pure calculation without UI.
object LangeVergleich {

    // This many mixes can be compared at the same time
    const val MAX = 3

    // Default on first opening: pure stocks against 60/40, as far as available
    val VORGABE = listOf("A100", "A60")

    fun standardSelection(gueltig: List<String>): List<String> = VORGABE.filter { it in gueltig }.ifEmpty { gueltig.take(1) }

    // Remembered selection (names, separated by commas): only valid ones, without duplicates, at most MAX; empty yields the default.
    fun readFrom(text: String, gueltig: List<String>): List<String> {
        val l = text.split(',').map { it.trim() }.filter { it in gueltig }.distinct().takeLast(MAX)
        return l.ifEmpty { standardSelection(gueltig) }
    }

    fun writeOut(auswahl: List<String>): String = auswahl.joinToString(",")

    // Tap on a mix: a chosen one is deselected (the last one stays), a new one is added; with MAX mixes it replaces
    // the oldest choice. The order is the order of choosing.
    fun toggleIt(aktuell: List<String>, name: String): List<String> = when {
        name in aktuell -> if (aktuell.size > 1) aktuell - name else aktuell
        aktuell.size >= MAX -> aktuell.drop(aktuell.size - MAX + 1) + name
        else -> aktuell + name
    }

    // All results cut to the common period (latest start to earliest end), so that all lines
    // start with 1 at the same point. null without common years. A single mix stays unchanged.
    fun trimCard(es: List<Ergebnis>): List<Ergebnis>? {
        if (es.isEmpty()) return null
        if (es.size == 1) return es
        val von = es.maxOf { it.von }
        val bis = es.minOf { it.bis }
        if (von > bis) return null
        return es.map { LangeReihen.trimmedResult(it, von, bis) ?: return null }
    }

    // Holding periods that every mix has (in the order of HALTEDAUERN)
    fun commonDurations(es: List<Ergebnis>): List<Int> =
        LangeReihen.HALTEDAUERN.filter { d -> es.all { e -> e.haltedauern.any { it.jahre == d } } }

    fun holdingFor(e: Ergebnis, dauer: Int): Haltedauer? = e.haltedauern.firstOrNull { it.jahre == dauer }

    // Desired duration, otherwise the middle one of those available
    fun chooseDuration(verfuegbar: List<Int>, gewuenscht: Int): Int? =
        if (gewuenscht in verfuegbar) gewuenscht else verfuegbar.getOrNull(verfuegbar.size / 2)

    // Logarithmic scale over all histories: n(v) lies between 0 (lowest value) and 1 (highest)
    class LogSkala(val tief: Double, val spanne: Double) {
        fun n(v: Double): Double = (ln(v) - tief) / spanne
    }

    fun logScale(verlaeufe: List<DoubleArray>): LogSkala? {
        val alle = verlaeufe.flatMap { v -> v.filter { it > 0.0 }.map { ln(it) } }
        if (alle.isEmpty()) return null
        val tief = alle.min()
        val spanne = alle.max() - tief
        return if (spanne > 0.0) LogSkala(tief, spanne) else null
    }

    // Vertical position (share of the height, 0 top) of a normalised value with margin at top and bottom
    fun yFraction(n: Double, rand: Float): Float = rand + (1f - 2f * rand) * (1f - n.toFloat())

    // Upper edge per label so that none overlap and all stay within 0 to `gesamt`. mitten: desired
    // centre, hoehen: height per label. The order of the output matches the input; the ranking of the centres stays.
    fun avoidOverlap(mitten: List<Float>, hoehen: List<Float>, gesamt: Float, luecke: Float = 2f): List<Float> {
        val n = mitten.size
        val ord = (0 until n).sortedBy { mitten[it] }
        val oben = FloatArray(n)
        var grenze = 0f
        for (i in ord) {
            oben[i] = maxOf(mitten[i] - hoehen[i] / 2f, grenze)
            grenze = oben[i] + hoehen[i] + luecke
        }
        var unten = gesamt
        for (i in ord.asReversed()) {
            oben[i] = minOf(oben[i], unten - hoehen[i])
            unten = oben[i] - luecke
        }
        return oben.map { maxOf(0f, it) }
    }
}
