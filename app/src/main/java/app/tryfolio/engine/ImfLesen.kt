package app.tryfolio.engine

// [Speicher 08.12.2026] Lesen der IWF-Zahlen ohne Zwischenbaum. Der Baum aus parseToJsonElement legte fuer jede der rund 65.000 Zahlen
// ein Objekt samt Zeichenkette an (der Abruf kostete mit Lesen etwa 100 MB, die gespeicherte Datei gut 30 MB). Hier laufen die
// Zeichen einmal durch und die Reihen landen in zwei Feldern je Land (Jahresreihe). Das Ergebnis ist dasselbe wie vorher.
// Versteht der Leser etwas nicht (anderes Format, Fehler im Text), gibt er null zurueck und der Aufrufer nimmt den alten Weg.

// Reihe Jahr -> Wert, nach Jahr aufsteigend, in zwei Feldern statt einer HashMap mit Objekten je Eintrag.
class Jahresreihe(private val jahre: IntArray, private val werte: DoubleArray) : AbstractMap<Int, Double>() {
    override val size: Int get() = jahre.size

    private class Eintrag(override val key: Int, override val value: Double) : Map.Entry<Int, Double>

    private fun index(jahr: Int): Int = java.util.Arrays.binarySearch(jahre, jahr)

    override fun containsKey(key: Int): Boolean = index(key) >= 0

    override fun get(key: Int): Double? = index(key).let { if (it >= 0) werte[it] else null }

    override val entries: Set<Map.Entry<Int, Double>>
        get() = object : AbstractSet<Map.Entry<Int, Double>>() {
            override val size: Int get() = jahre.size
            override fun iterator(): Iterator<Map.Entry<Int, Double>> = object : Iterator<Map.Entry<Int, Double>> {
                private var i = 0
                override fun hasNext() = i < jahre.size
                override fun next(): Map.Entry<Int, Double> {
                    val k = i++
                    return Eintrag(jahre[k], werte[k])
                }
            }
        }

    // Jahre und Werte ohne je einen Eintrag als Objekt anzulegen (keys.any { } und values laufen so ohne Zwischenobjekte)
    override val keys: Set<Int>
        get() = object : AbstractSet<Int>() {
            override val size: Int get() = jahre.size
            override fun contains(element: Int): Boolean = index(element) >= 0
            override fun iterator(): Iterator<Int> = object : Iterator<Int> {
                private var i = 0
                override fun hasNext() = i < jahre.size
                override fun next(): Int = jahre[i++]
            }
        }

    override val values: Collection<Double>
        get() = object : AbstractCollection<Double>() {
            override val size: Int get() = werte.size
            override fun iterator(): Iterator<Double> = object : Iterator<Double> {
                private var i = 0
                override fun hasNext() = i < werte.size
                override fun next(): Double = werte[i++]
            }
        }
}

internal object ImfLesen {
    private class Unverstanden : RuntimeException()

    private val ZEHNER = DoubleArray(23).also { var p = 1.0; for (i in it.indices) { it[i] = p; p *= 10.0 } }

    private class Zeiger(val t: String) {
        var i = 0

        fun weiss() { while (i < t.length && t[i].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) i++ }

        fun peek(): Char { weiss(); if (i >= t.length) throw Unverstanden(); return t[i] }

        fun erwarte(c: Char) { if (peek() != c) throw Unverstanden(); i++ }

        // Naechstes Zeichen ein c? Dann wird es gelesen.
        fun nimm(c: Char): Boolean { if (peek() == c) { i++; return true }; return false }

        // Zeichenkette lesen (ohne Escapes, sonst Unverstanden: die Schluessel des IWF haben keine)
        fun text(): String {
            erwarte('"')
            val a = i
            while (i < t.length && t[i] != '"') { if (t[i] == '\\') throw Unverstanden(); i++ }
            if (i >= t.length) throw Unverstanden()
            val s = t.substring(a, i)
            i++
            return s
        }

        // Jahr aus einem Schluessel "2026" ohne Zwischenstring; null, wenn es keine ganze Zahl ist
        fun jahr(): Int? {
            erwarte('"')
            var n = 0; var stellen = 0; var ok = true
            while (i < t.length && t[i] != '"') {
                val c = t[i]
                if (c == '\\') throw Unverstanden()
                if (c in '0'..'9' && stellen < 9) { n = n * 10 + (c - '0'); stellen++ } else ok = false
                i++
            }
            if (i >= t.length) throw Unverstanden()
            i++
            return if (ok && stellen > 0) n else null
        }

        // true, wenn der zuletzt gelesene Wert keine Zahl war (null, Text ohne Zahl, true, false)
        var keine = false

        // Wert einer Jahreszeile: Zahl (auch als Text) oder null (dann keine = true)
        fun zahl(): Double {
            keine = false
            val c = peek()
            if (c == '"') {
                val s = text()
                return s.toDoubleOrNull() ?: run { keine = true; 0.0 }
            }
            if (c == 'n') { literal("null"); keine = true; return 0.0 }
            if (c == 't') { literal("true"); keine = true; return 0.0 }
            if (c == 'f') { literal("false"); keine = true; return 0.0 }
            if (c == '{' || c == '[') throw Unverstanden()
            // Zahl: Vorzeichen, Ziffern, Bruch, Exponent
            val a = i
            var neg = false
            if (t[i] == '-') { neg = true; i++ }
            var mant = 0L; var stellen = 0; var nach = 0; var punkt = false; var einfach = true
            while (i < t.length) {
                val d = t[i]
                if (d in '0'..'9') {
                    if (stellen < 15) { mant = mant * 10 + (d - '0'); stellen++; if (punkt) nach++ } else einfach = false
                    i++
                } else if (d == '.' && !punkt) { punkt = true; i++ }
                else if (d == 'e' || d == 'E' || d == '+' || d == '-' || d == '.') { einfach = false; i++ }
                else break
            }
            if (i == a || (i == a + 1 && neg)) throw Unverstanden()
            if (einfach && nach <= 22 && stellen > 0) {
                val v = mant.toDouble() / ZEHNER[nach]
                return if (neg) -v else v
            }
            return t.substring(a, i).toDoubleOrNull() ?: throw Unverstanden()
        }

        private fun literal(w: String) {
            if (!t.startsWith(w, i)) throw Unverstanden()
            i += w.length
        }

        // Einen beliebigen Wert ueberspringen
        fun ueberspringe() {
            when (peek()) {
                '{' -> {
                    i++
                    if (nimm('}')) return
                    do { text(); erwarte(':'); ueberspringe() } while (nimm(','))
                    erwarte('}')
                }
                '[' -> {
                    i++
                    if (nimm(']')) return
                    do { ueberspringe() } while (nimm(','))
                    erwarte(']')
                }
                '"' -> {
                    i++
                    while (i < t.length && t[i] != '"') { if (t[i] == '\\') i++; i++ }
                    if (i >= t.length) throw Unverstanden()
                    i++
                }
                else -> { weiss(); val a = i; while (i < t.length && t[i] != ',' && t[i] != '}' && t[i] != ']' && t[i] > ' ') i++; if (i == a) throw Unverstanden() }
            }
        }

        fun ganzzahl(): Long {
            peek()
            val a = i
            while (i < t.length && (t[i] in '0'..'9' || t[i] == '-')) i++
            if (i == a) throw Unverstanden()
            return t.substring(a, i).toLongOrNull() ?: throw Unverstanden()
        }
    }

    // Eine Reihe {"jahr": zahl, ...}. netz: nur Jahre ab ERSTES_JAHR; sonst (gespeicherter Stand) alle, eine Nichtzahl ist ein Fehler.
    private class Puffer { var jahre = IntArray(64); var werte = DoubleArray(64); var n = 0 }

    private fun reihe(z: Zeiger, p: Puffer, netz: Boolean): Jahresreihe? {
        p.n = 0
        z.erwarte('{')
        if (!z.nimm('}')) {
            do {
                val j = z.jahr()
                z.erwarte(':')
                val v = z.zahl()
                if (j == null) { if (!netz) throw Unverstanden() }
                else if (z.keine) { if (!netz) throw Unverstanden() }
                else if (!netz || j >= Imf.ERSTES_JAHR) {
                    if (p.n == p.jahre.size) { p.jahre = p.jahre.copyOf(p.n * 2); p.werte = p.werte.copyOf(p.n * 2) }
                    p.jahre[p.n] = j; p.werte[p.n] = v; p.n++
                }
            } while (z.nimm(','))
            z.erwarte('}')
        }
        if (p.n == 0) return if (netz) null else Jahresreihe(IntArray(0), DoubleArray(0))
        // Aufsteigend nach Jahr; doppelte Jahre: der spaetere Wert gilt (wie bei einer Map)
        var sortiert = true
        for (k in 1 until p.n) if (p.jahre[k] <= p.jahre[k - 1]) { sortiert = false; break }
        if (sortiert) return Jahresreihe(p.jahre.copyOf(p.n), p.werte.copyOf(p.n))
        // (stabil sortiert: bei gleichem Jahr steht der spaetere Wert hinten und gilt)
        val ordnung = (0 until p.n).sortedBy { p.jahre[it] }
        val ja = IntArray(p.n); val we = DoubleArray(p.n)
        var n = 0
        for (k in ordnung) {
            if (n > 0 && ja[n - 1] == p.jahre[k]) { we[n - 1] = p.werte[k]; continue }
            ja[n] = p.jahre[k]; we[n] = p.werte[k]; n++
        }
        return Jahresreihe(ja.copyOf(n), we.copyOf(n))
    }

    // {"<Kennung>": {"<Land>": {"<Jahr>": zahl}}}. netz: nur die Kennungen des IWF, Laender der Karte oder die Welt (Kosovo und Gaza umbenannt).
    private fun werte(z: Zeiger, netz: Boolean, gueltig: Set<String>): HashMap<String, Map<String, Map<Int, Double>>> {
        val aus = HashMap<String, Map<String, Map<Int, Double>>>()
        val p = Puffer()
        z.erwarte('{')
        if (z.nimm('}')) return aus
        do {
            val kennung = z.text()
            z.erwarte(':')
            if (netz && kennung !in Imf.INDIKATOREN) { z.ueberspringe(); continue }
            val laender = HashMap<String, Map<Int, Double>>()
            z.erwarte('{')
            if (!z.nimm('}')) {
                do {
                    val code = z.text()
                    z.erwarte(':')
                    val ziel = if (netz) (Imf.IWF_ZU_KARTE[code] ?: code) else code
                    if (netz && ziel != Imf.WELT && ziel !in gueltig) { z.ueberspringe(); continue }
                    if (z.peek() != '{') { if (netz) { z.ueberspringe(); continue } else throw Unverstanden() }
                    reihe(z, p, netz)?.let { laender[ziel] = it }
                } while (z.nimm(','))
                z.erwarte('}')
            }
            if (!netz || laender.isNotEmpty()) aus[kennung] = laender
        } while (z.nimm(','))
        z.erwarte('}')
        return aus
    }

    // Antwort des IWF; null bei fremdem Format (dann gilt der alte Weg), Ergebnis wie Imf.lesenBaum
    class Antwort(val daten: Imf.Datensatz?)

    fun netz(text: String, abgerufen: Long, gueltig: Set<String>): Antwort? = try {
        val z = Zeiger(text)
        z.erwarte('{')
        var aus: HashMap<String, Map<String, Map<Int, Double>>>? = null
        if (!z.nimm('}')) {
            do {
                val k = z.text()
                z.erwarte(':')
                if (k == "values") { if (aus != null) throw Unverstanden(); aus = werte(z, true, gueltig) } else z.ueberspringe()
            } while (z.nimm(','))
            z.erwarte('}')
        }
        z.weiss()
        if (z.i != text.length) null
        else if (aus == null || aus[Imf.WACHSTUM].isNullOrEmpty()) Antwort(null)
        else Antwort(Imf.Datensatz(abgerufen, aus, Imf.STAND))
    } catch (_: Unverstanden) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    // Gespeicherter Stand {"abgerufen":..,"werte":{..},"stand":..,"ersatz":{}}; ein gefuellter Ersatz oder Fremdes: null (alter Weg)
    fun gespeichert(text: String): Imf.Datensatz? = try {
        val z = Zeiger(text)
        var abgerufen = 0L; var stand = 0
        var aus: HashMap<String, Map<String, Map<Int, Double>>>? = null
        z.erwarte('{')
        if (!z.nimm('}')) {
            do {
                val k = z.text()
                z.erwarte(':')
                when (k) {
                    "abgerufen" -> abgerufen = z.ganzzahl()
                    "stand" -> stand = z.ganzzahl().toInt()
                    "werte" -> aus = werte(z, false, emptySet())
                    "ersatz" -> { z.erwarte('{'); if (!z.nimm('}')) throw Unverstanden() }
                    else -> z.ueberspringe()
                }
            } while (z.nimm(','))
            z.erwarte('}')
        }
        z.weiss()
        if (z.i != text.length) null else Imf.Datensatz(abgerufen, aus ?: emptyMap(), stand)
    } catch (_: Unverstanden) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}
