package app.tryfolio.ui

import kotlin.math.hypot

// Start view of the full-screen view of the network: the view centres the box made of the starting company and the chosen neighbours
// (boxes and edge labels, with margin). The scale fits the box into the area, at most 1, at least MINDEST. If the
// box does not fit at MINDEST, the farthest neighbours are dropped until it fits (the rest is in the whole network). The
// largest group is chosen for which no box and no label of the network is cut off.
internal object NetzStart {
    class Kasten(val id: String, val x: Float, val y: Float, val b: Float, val h: Float, val start: Boolean)

    // Label of an edge between two nodes, centre x/y
    class Beschriftung(val von: String, val nach: String, val x: Float, val y: Float, val b: Float, val h: Float)

    // skala, plus the offset of the drawing (top left) in pixels
    class Ansicht(val skala: Float, val versatzX: Float, val versatzY: Float)

    // Smallest scale of the start view (below it the type would become too small)
    const val MINDEST = 0.45f

    private class Rahmen(val l: Float, val o: Float, val r: Float, val u: Float)

    fun viewFor(
        kaesten: List<Kasten>, breite: Float, hoehe: Float, rand: Float, lesbar: Float, beschriftungen: List<Beschriftung> = emptyList(),
    ): Ansicht? {
        if (kaesten.isEmpty() || breite <= 0f || hoehe <= 0f) return null
        val start = kaesten.firstOrNull { it.start } ?: kaesten.first()
        fun boundingBoxOf(gruppe: List<Kasten>): Rahmen {
            val ids = gruppe.map { it.id }.toSet()
            val teile = gruppe.map { Rahmen(it.x - it.b / 2f, it.y - it.h / 2f, it.x + it.b / 2f, it.y + it.h / 2f) } +
                beschriftungen.filter { it.von in ids && it.nach in ids }.map { Rahmen(it.x - it.b / 2f, it.y - it.h / 2f, it.x + it.b / 2f, it.y + it.h / 2f) }
            return Rahmen(teile.minOf { it.l }, teile.minOf { it.o }, teile.maxOf { it.r }, teile.maxOf { it.u })
        }
        fun fittingOnes(r: Rahmen): Float = minOf(1f, breite / (r.r - r.l + 2 * rand), hoehe / (r.u - r.o + 2 * rand))
        fun viewOf(r: Rahmen, s: Float) = Ansicht(s, breite / 2f - (r.l + r.r) / 2f * s, hoehe / 2f - (r.o + r.u) / 2f * s)
        fun clippedCount(a: Ansicht): Int {
            fun partOf(x: Float, y: Float, b: Float, h: Float): Boolean {
                val l = (x - b / 2f) * a.skala + a.versatzX; val r = (x + b / 2f) * a.skala + a.versatzX
                val o = (y - h / 2f) * a.skala + a.versatzY; val u = (y + h / 2f) * a.skala + a.versatzY
                val beruehrt = r > 0f && l < breite && u > 0f && o < hoehe
                val ganzDrin = l >= 0f && r <= breite && o >= 0f && u <= hoehe
                return beruehrt && !ganzDrin
            }
            return kaesten.count { partOf(it.x, it.y, it.b, it.h) } + beschriftungen.count { partOf(it.x, it.y, it.b, it.h) }
        }
        val nachbarn = kaesten.filter { it !== start }.sortedBy { hypot(it.x - start.x, it.y - start.y) }
        // Without cropping the largest group wins; if that works nowhere, the group with the fewest cut-off parts
        var beste: Ansicht? = null
        var wenigste = Int.MAX_VALUE
        for (n in nachbarn.size downTo 0) {
            val r = boundingBoxOf(listOf(start) + nachbarn.take(n))
            val s = fittingOnes(r)
            if (s < MINDEST) continue
            val a = viewOf(r, s)
            val z = clippedCount(a)
            if (z == 0) return a
            if (z < wenigste) { wenigste = z; beste = a }
        }
        // Even without neighbours no picture without cropping: the largest group at readable size, otherwise the starting company alone
        return beste ?: viewOf(boundingBoxOf(listOf(start)), MINDEST)
    }
}
