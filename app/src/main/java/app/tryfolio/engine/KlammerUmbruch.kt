package app.tryfolio.engine

/**
 * Break before a parenthesis (0.85): if a parenthesised group runs over two lines but fits entirely into one line,
 * the line breaks before the opening parenthesis. The calculation is free of Compose; the UI supplies
 * lines and character dimensions from the layout.
 */
object KlammerUmbruch {
    /**
     * Multiple spaces in names from external sources collapsed to one. Subtitles separate their parts with two spaces (PUNKT);
     * a name with an accidental double space would otherwise be broken at that point as two items.
     */
    fun singleSpaced(name: String): String = if ("  " in name) name.replace(Regex(" {2,}"), " ") else name

    /** One line of the layout: [start] to [ende] (ende exclusive, a space at the end of the line counts). */
    class Zeile(val start: Int, val ende: Int)

    /** Horizontal dimensions of the character at index i (left and right of the character box). */
    interface Mass {
        fun links(i: Int): Float
        fun rightEdge(i: Int): Float
    }

    /** Outermost parenthesised groups as ranges [opening, closing]; parentheses without a counterpart do not count. */
    fun groupsOf(text: CharSequence): List<IntRange> {
        val aus = ArrayList<IntRange>()
        var tiefe = 0
        var anfang = -1
        for (i in text.indices) {
            when (text[i]) {
                '(' -> { if (tiefe == 0) anfang = i; tiefe++ }
                ')' -> if (tiefe > 0) {
                    tiefe--
                    if (tiefe == 0) aus += anfang..i
                }
            }
        }
        return aus
    }

    /** Index of the line containing the character at [offset], else -1. */
    fun lineIndexOf(zeilen: List<Zeile>, offset: Int): Int {
        for (k in zeilen.indices) if (offset >= zeilen[k].start && offset < zeilen[k].ende) return k
        return if (zeilen.isNotEmpty() && offset >= zeilen.last().ende) zeilen.lastIndex else -1
    }

    /** Whether the group, after a break, starts on its own line and ends there. */
    fun fitsOneLine(zeilen: List<Zeile>, gruppe: IntRange): Boolean {
        val a = lineIndexOf(zeilen, gruppe.first)
        val b = lineIndexOf(zeilen, gruppe.last)
        return a >= 0 && a == b && zeilen[a].start == gruppe.first
    }

    /**
     * Index of the space to be replaced by a line break, or -1. Chosen is the first group that runs over more
     * than one line, does not already start a line, has a space before it and is at most [zeilenBreite]
     * wide. Groups in [ausschluss] (index of the opening parenthesis) are left out.
     * [leerBreite] is the width of a space that is swallowed at the break point.
     */
    fun nextBreakPoint(
        text: CharSequence,
        zeilen: List<Zeile>,
        mass: Mass,
        zeilenBreite: Float,
        leerBreite: Float,
        ausschluss: Set<Int> = emptySet(),
    ): Int {
        for (g in groupsOf(text)) {
            if (g.first in ausschluss) continue
            val a = lineIndexOf(zeilen, g.first)
            val b = lineIndexOf(zeilen, g.last)
            if (a < 0 || b <= a) continue
            if (zeilen[a].start == g.first) continue
            if (g.first == 0 || text[g.first - 1] != ' ') continue
            if (breadthOf(text, zeilen, mass, g, a, b, leerBreite) <= zeilenBreite + 0.5f) return g.first - 1
        }
        return -1
    }

    /** Width of the group if it were on one line: the pieces per line plus one space per break. */
    fun breadthOf(text: CharSequence, zeilen: List<Zeile>, mass: Mass, g: IntRange, a: Int, b: Int, leerBreite: Float): Float {
        var summe = 0f
        for (k in a..b) {
            var von = maxOf(g.first, zeilen[k].start)
            var bis = minOf(g.last, zeilen[k].ende - 1)
            while (von < bis && text[von].isWhitespace()) von++
            while (bis > von && text[bis].isWhitespace()) bis--
            if (bis < von) continue
            val l = minOf(mass.links(von), mass.links(bis), mass.rightEdge(von), mass.rightEdge(bis))
            val r = maxOf(mass.links(von), mass.links(bis), mass.rightEdge(von), mass.rightEdge(bis))
            summe += r - l
        }
        return summe + (b - a) * leerBreite
    }

    /** Replaces the spaces at the [stellen] with line breaks; the length stays the same. */
    fun replaceWithBreaks(text: String, stellen: Collection<Int>): String {
        if (stellen.isEmpty()) return text
        val c = text.toCharArray()
        for (s in stellen) if (s in c.indices) c[s] = '\n'
        return String(c)
    }
}
