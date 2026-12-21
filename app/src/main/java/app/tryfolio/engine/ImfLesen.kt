package app.tryfolio.engine

// [Memory 08.12.2026] Reading the IMF numbers without an intermediate tree. The tree from parseToJsonElement created for each of the around 65,000 numbers
// an object plus a string (the fetch including reading cost about 100 MB, the stored file a good 30 MB). Here the
// characters are run through once and the series end up in two arrays per country (Jahresreihe). The result is the same as before.
// If the reader does not understand something (other format, error in the text), it returns null and the caller takes the old path.

// Series year -> value, ascending by year, in two arrays instead of a HashMap with objects per entry.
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

    // Years and values without ever creating an entry as an object (keys.any { } and values thus run without intermediate objects)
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

        fun weissModel() { while (i < t.length && t[i].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) i++ }

        fun peek(): Char { weissModel(); if (i >= t.length) throw Unverstanden(); return t[i] }

        fun expectChar(c: Char) { if (peek() != c) throw Unverstanden(); i++ }

        // Is the next character a c? Then it is read.
        fun takeNext(c: Char): Boolean { if (peek() == c) { i++; return true }; return false }

        // Read a string (without escapes, otherwise not understood: the IMF keys have none)
        fun text(): String {
            expectChar('"')
            val a = i
            while (i < t.length && t[i] != '"') { if (t[i] == '\\') throw Unverstanden(); i++ }
            if (i >= t.length) throw Unverstanden()
            val s = t.substring(a, i)
            i++
            return s
        }

        // Year from a key "2026" without an intermediate string; null if it is not an integer
        fun yearFor(): Int? {
            expectChar('"')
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

        // true if the last value read was not a number (null, text without a number, true, false)
        var keine = false

        // Value of a year line: number (also as text) or null (then keine = true)
        fun numberFrom(): Double {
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
            // Number: sign, digits, fraction, exponent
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

        // Skip any value
        fun skipWhitespace() {
            when (peek()) {
                '{' -> {
                    i++
                    if (takeNext('}')) return
                    do { text(); expectChar(':'); skipWhitespace() } while (takeNext(','))
                    expectChar('}')
                }
                '[' -> {
                    i++
                    if (takeNext(']')) return
                    do { skipWhitespace() } while (takeNext(','))
                    expectChar(']')
                }
                '"' -> {
                    i++
                    while (i < t.length && t[i] != '"') { if (t[i] == '\\') i++; i++ }
                    if (i >= t.length) throw Unverstanden()
                    i++
                }
                else -> { weissModel(); val a = i; while (i < t.length && t[i] != ',' && t[i] != '}' && t[i] != ']' && t[i] > ' ') i++; if (i == a) throw Unverstanden() }
            }
        }

        fun readInteger(): Long {
            peek()
            val a = i
            while (i < t.length && (t[i] in '0'..'9' || t[i] == '-')) i++
            if (i == a) throw Unverstanden()
            return t.substring(a, i).toLongOrNull() ?: throw Unverstanden()
        }
    }

    // A series {"jahr": zahl, ...}. netz: only years from ERSTES_JAHR; otherwise (stored state) all, a non-number is an error.
    private class Puffer { var jahre = IntArray(64); var werte = DoubleArray(64); var n = 0 }

    private fun seriesOf(z: Zeiger, p: Puffer, netz: Boolean): Jahresreihe? {
        p.n = 0
        z.expectChar('{')
        if (!z.takeNext('}')) {
            do {
                val j = z.yearFor()
                z.expectChar(':')
                val v = z.numberFrom()
                if (j == null) { if (!netz) throw Unverstanden() }
                else if (z.keine) { if (!netz) throw Unverstanden() }
                else if (!netz || j >= Imf.ERSTES_JAHR) {
                    if (p.n == p.jahre.size) { p.jahre = p.jahre.copyOf(p.n * 2); p.werte = p.werte.copyOf(p.n * 2) }
                    p.jahre[p.n] = j; p.werte[p.n] = v; p.n++
                }
            } while (z.takeNext(','))
            z.expectChar('}')
        }
        if (p.n == 0) return if (netz) null else Jahresreihe(IntArray(0), DoubleArray(0))
        // Ascending by year; duplicate years: the later value applies (as with a Map)
        var sortiert = true
        for (k in 1 until p.n) if (p.jahre[k] <= p.jahre[k - 1]) { sortiert = false; break }
        if (sortiert) return Jahresreihe(p.jahre.copyOf(p.n), p.werte.copyOf(p.n))
        // (stable sort: for the same year the later value is at the back and applies)
        val ordnung = (0 until p.n).sortedBy { p.jahre[it] }
        val ja = IntArray(p.n); val we = DoubleArray(p.n)
        var n = 0
        for (k in ordnung) {
            if (n > 0 && ja[n - 1] == p.jahre[k]) { we[n - 1] = p.werte[k]; continue }
            ja[n] = p.jahre[k]; we[n] = p.werte[k]; n++
        }
        return Jahresreihe(ja.copyOf(n), we.copyOf(n))
    }

    // {"<Kennung>": {"<Land>": {"<Jahr>": zahl}}}. netz: only the IMF identifiers, countries of the map or the world (Kosovo and Gaza renamed).
    private fun valuesOf(z: Zeiger, netz: Boolean, gueltig: Set<String>): HashMap<String, Map<String, Map<Int, Double>>> {
        val aus = HashMap<String, Map<String, Map<Int, Double>>>()
        val p = Puffer()
        z.expectChar('{')
        if (z.takeNext('}')) return aus
        do {
            val kennung = z.text()
            z.expectChar(':')
            if (netz && kennung !in Imf.INDIKATOREN) { z.skipWhitespace(); continue }
            val laender = HashMap<String, Map<Int, Double>>()
            z.expectChar('{')
            if (!z.takeNext('}')) {
                do {
                    val code = z.text()
                    z.expectChar(':')
                    val ziel = if (netz) (Imf.IWF_ZU_KARTE[code] ?: code) else code
                    if (netz && ziel != Imf.WELT && ziel !in gueltig) { z.skipWhitespace(); continue }
                    if (z.peek() != '{') { if (netz) { z.skipWhitespace(); continue } else throw Unverstanden() }
                    seriesOf(z, p, netz)?.let { laender[ziel] = it }
                } while (z.takeNext(','))
                z.expectChar('}')
            }
            if (!netz || laender.isNotEmpty()) aus[kennung] = laender
        } while (z.takeNext(','))
        z.expectChar('}')
        return aus
    }

    // Response of the IMF; null for a foreign format (then the old path applies), result as Imf.parseImfTree
    class Antwort(val daten: Imf.Datensatz?)

    fun networkOf(text: String, abgerufen: Long, gueltig: Set<String>): Antwort? = try {
        val z = Zeiger(text)
        z.expectChar('{')
        var aus: HashMap<String, Map<String, Map<Int, Double>>>? = null
        if (!z.takeNext('}')) {
            do {
                val k = z.text()
                z.expectChar(':')
                if (k == "values") { if (aus != null) throw Unverstanden(); aus = valuesOf(z, true, gueltig) } else z.skipWhitespace()
            } while (z.takeNext(','))
            z.expectChar('}')
        }
        z.weissModel()
        if (z.i != text.length) null
        else if (aus == null || aus[Imf.WACHSTUM].isNullOrEmpty()) Antwort(null)
        else Antwort(Imf.Datensatz(abgerufen, aus, Imf.STAND))
    } catch (_: Unverstanden) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    // Stored state {"abgerufen":..,"werte":{..},"stand":..,"ersatz":{}}; a filled ersatz or anything foreign: null (old path)
    fun storedValue(text: String): Imf.Datensatz? = try {
        val z = Zeiger(text)
        var abgerufen = 0L; var stand = 0
        var aus: HashMap<String, Map<String, Map<Int, Double>>>? = null
        z.expectChar('{')
        if (!z.takeNext('}')) {
            do {
                val k = z.text()
                z.expectChar(':')
                when (k) {
                    "abgerufen" -> abgerufen = z.readInteger()
                    "stand" -> stand = z.readInteger().toInt()
                    "werte" -> aus = valuesOf(z, false, emptySet())
                    "ersatz" -> { z.expectChar('{'); if (!z.takeNext('}')) throw Unverstanden() }
                    else -> z.skipWhitespace()
                }
            } while (z.takeNext(','))
            z.expectChar('}')
        }
        z.weissModel()
        if (z.i != text.length) null else Imf.Datensatz(abgerufen, aus ?: emptyMap(), stand)
    } catch (_: Unverstanden) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}
