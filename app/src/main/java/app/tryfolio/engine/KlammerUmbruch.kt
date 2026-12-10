package app.tryfolio.engine

/**
 * Umbruch vor einer Klammer (0.85): Läuft eine Klammergruppe über zwei Zeilen, passt aber ganz in eine Zeile,
 * bricht die Zeile vor der öffnenden Klammer um. Die Rechnung ist frei von Compose; die Oberfläche liefert
 * Zeilen und Zeichenmaße aus dem Layout.
 */
object KlammerUmbruch {
    /**
     * Mehrere Leerzeichen in Namen aus fremden Quellen zu einem. Untertitel trennen ihre Teile mit zwei Leerzeichen (PUNKT);
     * ein Name mit zufaelligem Doppelleerzeichen wuerde sonst an dieser Stelle als zwei Angaben umbrochen.
     */
    fun einLeerzeichen(name: String): String = if ("  " in name) name.replace(Regex(" {2,}"), " ") else name

    /** Eine Zeile des Layouts: [start] bis [ende] (ende exklusiv, ein Leerzeichen am Zeilenende zählt dazu). */
    class Zeile(val start: Int, val ende: Int)

    /** Waagerechte Maße des Zeichens an Index i (links und rechts der Zeichenbox). */
    interface Mass {
        fun links(i: Int): Float
        fun rechts(i: Int): Float
    }

    /** Äußerste Klammergruppen als Bereiche [öffnend, schließend]; Klammern ohne Gegenstück zählen nicht. */
    fun gruppen(text: CharSequence): List<IntRange> {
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

    /** Index der Zeile, die das Zeichen an [offset] enthält, sonst -1. */
    fun zeileVon(zeilen: List<Zeile>, offset: Int): Int {
        for (k in zeilen.indices) if (offset >= zeilen[k].start && offset < zeilen[k].ende) return k
        return if (zeilen.isNotEmpty() && offset >= zeilen.last().ende) zeilen.lastIndex else -1
    }

    /** Ob die Gruppe nach einem Umbruch in einer eigenen Zeile beginnt und dort endet. */
    fun einzeilig(zeilen: List<Zeile>, gruppe: IntRange): Boolean {
        val a = zeileVon(zeilen, gruppe.first)
        val b = zeileVon(zeilen, gruppe.last)
        return a >= 0 && a == b && zeilen[a].start == gruppe.first
    }

    /**
     * Index des Leerzeichens, das durch einen Zeilenumbruch ersetzt werden soll, oder -1. Gewählt wird die erste
     * Gruppe, die über mehr als eine Zeile läuft, nicht schon am Zeilenanfang steht, ein Leerzeichen davor hat
     * und höchstens [zeilenBreite] breit ist. Gruppen in [ausschluss] (Index der öffnenden Klammer) bleiben außen vor.
     * [leerBreite] ist die Breite eines Leerzeichens, das an der Bruchstelle verschluckt wird.
     */
    fun naechsteStelle(
        text: CharSequence,
        zeilen: List<Zeile>,
        mass: Mass,
        zeilenBreite: Float,
        leerBreite: Float,
        ausschluss: Set<Int> = emptySet(),
    ): Int {
        for (g in gruppen(text)) {
            if (g.first in ausschluss) continue
            val a = zeileVon(zeilen, g.first)
            val b = zeileVon(zeilen, g.last)
            if (a < 0 || b <= a) continue
            if (zeilen[a].start == g.first) continue
            if (g.first == 0 || text[g.first - 1] != ' ') continue
            if (breite(text, zeilen, mass, g, a, b, leerBreite) <= zeilenBreite + 0.5f) return g.first - 1
        }
        return -1
    }

    /** Breite der Gruppe, wenn sie in einer Zeile stünde: Teilstücke je Zeile plus ein Leerzeichen je Bruch. */
    fun breite(text: CharSequence, zeilen: List<Zeile>, mass: Mass, g: IntRange, a: Int, b: Int, leerBreite: Float): Float {
        var summe = 0f
        for (k in a..b) {
            var von = maxOf(g.first, zeilen[k].start)
            var bis = minOf(g.last, zeilen[k].ende - 1)
            while (von < bis && text[von].isWhitespace()) von++
            while (bis > von && text[bis].isWhitespace()) bis--
            if (bis < von) continue
            val l = minOf(mass.links(von), mass.links(bis), mass.rechts(von), mass.rechts(bis))
            val r = maxOf(mass.links(von), mass.links(bis), mass.rechts(von), mass.rechts(bis))
            summe += r - l
        }
        return summe + (b - a) * leerBreite
    }

    /** Ersetzt die Leerzeichen an den [stellen] durch Zeilenumbrüche; die Länge bleibt gleich. */
    fun ersetze(text: String, stellen: Collection<Int>): String {
        if (stellen.isEmpty()) return text
        val c = text.toCharArray()
        for (s in stellen) if (s in c.indices) c[s] = '\n'
        return String(c)
    }
}
