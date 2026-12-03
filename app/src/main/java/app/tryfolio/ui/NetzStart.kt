package app.tryfolio.ui

import kotlin.math.hypot

// Startansicht der Vollbildansicht des Netzes: Die Ansicht zentriert die Box aus der Ausgangsfirma und den gewaehlten Nachbarn
// (Kaesten und Kantenbeschriftungen, mit Rand). Die Skala passt die Box in die Flaeche, hoechstens 1, mindestens MINDEST. Passt die
// Box bei MINDEST nicht, entfallen die am weitesten entfernten Nachbarn, bis sie passt (der Rest steht im ganzen Netz). Gewaehlt wird
// die groesste Gruppe, bei der kein Kasten und keine Beschriftung des Netzes angeschnitten ist.
internal object NetzStart {
    class Kasten(val id: String, val x: Float, val y: Float, val b: Float, val h: Float, val start: Boolean)

    // Beschriftung einer Kante zwischen zwei Knoten, Mitte x/y
    class Beschriftung(val von: String, val nach: String, val x: Float, val y: Float, val b: Float, val h: Float)

    // skala, dazu der Versatz der Zeichnung (links oben) in Pixeln
    class Ansicht(val skala: Float, val versatzX: Float, val versatzY: Float)

    // Kleinste Skala der Startansicht (darunter wuerde die Schrift zu klein)
    const val MINDEST = 0.45f

    private class Rahmen(val l: Float, val o: Float, val r: Float, val u: Float)

    fun ansicht(
        kaesten: List<Kasten>, breite: Float, hoehe: Float, rand: Float, lesbar: Float, beschriftungen: List<Beschriftung> = emptyList(),
    ): Ansicht? {
        if (kaesten.isEmpty() || breite <= 0f || hoehe <= 0f) return null
        val start = kaesten.firstOrNull { it.start } ?: kaesten.first()
        fun box(gruppe: List<Kasten>): Rahmen {
            val ids = gruppe.map { it.id }.toSet()
            val teile = gruppe.map { Rahmen(it.x - it.b / 2f, it.y - it.h / 2f, it.x + it.b / 2f, it.y + it.h / 2f) } +
                beschriftungen.filter { it.von in ids && it.nach in ids }.map { Rahmen(it.x - it.b / 2f, it.y - it.h / 2f, it.x + it.b / 2f, it.y + it.h / 2f) }
            return Rahmen(teile.minOf { it.l }, teile.minOf { it.o }, teile.maxOf { it.r }, teile.maxOf { it.u })
        }
        fun passend(r: Rahmen): Float = minOf(1f, breite / (r.r - r.l + 2 * rand), hoehe / (r.u - r.o + 2 * rand))
        fun ansichtVon(r: Rahmen, s: Float) = Ansicht(s, breite / 2f - (r.l + r.r) / 2f * s, hoehe / 2f - (r.o + r.u) / 2f * s)
        fun angeschnitten(a: Ansicht): Int {
            fun teil(x: Float, y: Float, b: Float, h: Float): Boolean {
                val l = (x - b / 2f) * a.skala + a.versatzX; val r = (x + b / 2f) * a.skala + a.versatzX
                val o = (y - h / 2f) * a.skala + a.versatzY; val u = (y + h / 2f) * a.skala + a.versatzY
                val beruehrt = r > 0f && l < breite && u > 0f && o < hoehe
                val ganzDrin = l >= 0f && r <= breite && o >= 0f && u <= hoehe
                return beruehrt && !ganzDrin
            }
            return kaesten.count { teil(it.x, it.y, it.b, it.h) } + beschriftungen.count { teil(it.x, it.y, it.b, it.h) }
        }
        val nachbarn = kaesten.filter { it !== start }.sortedBy { hypot(it.x - start.x, it.y - start.y) }
        // Ohne Anschnitt gewinnt die groesste Gruppe; geht das nirgends, die Gruppe mit den wenigsten angeschnittenen Teilen
        var beste: Ansicht? = null
        var wenigste = Int.MAX_VALUE
        for (n in nachbarn.size downTo 0) {
            val r = box(listOf(start) + nachbarn.take(n))
            val s = passend(r)
            if (s < MINDEST) continue
            val a = ansichtVon(r, s)
            val z = angeschnitten(a)
            if (z == 0) return a
            if (z < wenigste) { wenigste = z; beste = a }
        }
        // Auch ohne Nachbarn kein Bild ohne Anschnitt: die groesste Gruppe in lesbarer Groesse, sonst die Ausgangsfirma allein
        return beste ?: ansichtVon(box(listOf(start)), MINDEST)
    }
}
