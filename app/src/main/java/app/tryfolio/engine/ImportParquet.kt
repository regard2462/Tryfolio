package app.tryfolio.engine

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

// Lean Parquet reader in pure Kotlin for option chains (Databento, ORATS). It reads flat tables (no
// nested columns) and knows: the types BOOLEAN, INT32, INT64, INT96, FLOAT, DOUBLE, BYTE_ARRAY, FIXED_LEN_BYTE_ARRAY,
// the encodings PLAIN, dictionary (PLAIN_DICTIONARY, RLE_DICTIONARY), RLE, DELTA_BINARY_PACKED and BYTE_STREAM_SPLIT,
// data pages in version 1 and 2, optional columns with null values and the compression UNCOMPRESSED, SNAPPY (own decompressor),
// GZIP (Inflater) and ZSTD via the hook ParquetKompression.zstd, which Android and desktop fill with a library.
// Everything else is reported by a ParquetFehler with the type, so that the UI can say what is missing (and the person exports as CSV).
class ParquetFehler(val art: String, val detail: String = "") : Exception("$art $detail")

object ParquetKompression {
    // Decompresses a ZSTD block to the stated length; null where there is no library (iOS)
    @Volatile var zstd: ((ByteArray, Int) -> ByteArray)? = null
}

object ImportParquet {
    // Maximum number of rows that are read (memory of the device)
    const val MAX_ZEILEN = 600_000

    class Spalte(val name: String, val typ: Int, val optional: Boolean, val laenge: Int, val logik: String, val skala: Int)

    class Ergebnis(val kopf: List<String>, val zeilen: List<List<String>>, val gesamtZeilen: Long, val zuViele: Boolean)

    fun isParquet(b: ByteArray) = b.size > 12 && b[0] == 'P'.code.toByte() && b[1] == 'A'.code.toByte() && b[2] == 'R'.code.toByte() && b[3] == '1'.code.toByte()

    // ------------------------------------------------------------ Thrift (compact protocol)

    internal class Thrift(val b: ByteArray, var p: Int) {
        fun byte(): Int = b[p++].toInt() and 0xFF
        fun varint(): Long {
            var r = 0L
            var s = 0
            while (true) {
                val x = byte()
                r = r or ((x and 0x7F).toLong() shl s)
                if (x and 0x80 == 0) return r
                s += 7
                if (s > 63) throw ParquetFehler("format", "varint")
            }
        }
        fun zigzag(): Long = varint().let { (it ushr 1) xor -(it and 1) }

        fun valueFor(typ: Int): Any? = when (typ) {
            1 -> true
            2 -> false
            3 -> byte().toByte().toLong()
            4, 5, 6 -> zigzag()
            7 -> { val l = java.lang.Double.longBitsToDouble(java.nio.ByteBuffer.wrap(b, p, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long); p += 8; l }
            8 -> { val n = varint().toInt(); val a = b.copyOfRange(p, p + n); p += n; a }
            9, 10 -> {
                val h = byte()
                var n = h shr 4
                val t = h and 0xF
                if (n == 15) n = varint().toInt()
                val l = ArrayList<Any?>(n)
                for (i in 0 until n) l.add(if (t == 1 || t == 2) (byte() == 1) else valueFor(t))
                l
            }
            11 -> {
                val n = varint().toInt()
                if (n > 0) { val kv = byte(); repeat(n) { valueFor(kv shr 4); valueFor(kv and 0xF) } }
                null
            }
            12 -> struct()
            else -> throw ParquetFehler("format", "thrift $typ")
        }

        fun struct(): Map<Int, Any?> {
            val m = HashMap<Int, Any?>()
            var id = 0
            while (true) {
                val h = byte()
                if (h == 0) return m
                val typ = h and 0xF
                val delta = h shr 4
                id = if (delta == 0) zigzag().toInt() else id + delta
                m[id] = valueFor(typ)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    internal fun Map<Int, Any?>.m(k: Int): Map<Int, Any?>? = this[k] as? Map<Int, Any?>

    @Suppress("UNCHECKED_CAST")
    internal fun Map<Int, Any?>.l(k: Int): List<Any?> = (this[k] as? List<Any?>).orEmpty()

    internal fun Map<Int, Any?>.i(k: Int, vorgabe: Long = 0L): Long = (this[k] as? Long) ?: vorgabe

    internal fun Map<Int, Any?>.s(k: Int): String = (this[k] as? ByteArray)?.decodeToString().orEmpty()

    // ------------------------------------------------------------ Compression

    internal fun snappy(src: ByteArray, from: Int = 0, to: Int = src.size): ByteArray {
        var p = from
        var laenge = 0L
        var s = 0
        while (true) { val x = src[p++].toInt() and 0xFF; laenge = laenge or ((x and 0x7F).toLong() shl s); if (x and 0x80 == 0) break; s += 7 }
        val out = ByteArray(laenge.toInt())
        var o = 0
        while (p < to) {
            val tag = src[p++].toInt() and 0xFF
            when (tag and 3) {
                0 -> {
                    var n = (tag shr 2) + 1
                    if (n > 60) {
                        val extra = n - 60
                        n = 0
                        for (k in 0 until extra) n = n or ((src[p++].toInt() and 0xFF) shl (8 * k))
                        n += 1
                    }
                    System.arraycopy(src, p, out, o, n); p += n; o += n
                }
                else -> {
                    val n: Int
                    val off: Int
                    when (tag and 3) {
                        1 -> { n = 4 + ((tag shr 2) and 7); off = ((tag shr 5) shl 8) or (src[p++].toInt() and 0xFF) }
                        2 -> { n = (tag shr 2) + 1; off = (src[p].toInt() and 0xFF) or ((src[p + 1].toInt() and 0xFF) shl 8); p += 2 }
                        else -> {
                            n = (tag shr 2) + 1
                            off = (src[p].toInt() and 0xFF) or ((src[p + 1].toInt() and 0xFF) shl 8) or ((src[p + 2].toInt() and 0xFF) shl 16) or ((src[p + 3].toInt() and 0xFF) shl 24)
                            p += 4
                        }
                    }
                    if (off <= 0 || off > o) throw ParquetFehler("format", "snappy")
                    for (k in 0 until n) { out[o] = out[o - off]; o++ }
                }
            }
        }
        if (o != out.size) throw ParquetFehler("format", "snappy laenge")
        return out
    }

    private fun gzip(src: ByteArray, erwartet: Int): ByteArray {
        var p = 0
        if (src.size > 18 && (src[0].toInt() and 0xFF) == 0x1F && (src[1].toInt() and 0xFF) == 0x8B) {
            val flags = src[3].toInt()
            p = 10
            if (flags and 4 != 0) p += 2 + ((src[p].toInt() and 0xFF) or ((src[p + 1].toInt() and 0xFF) shl 8))
            if (flags and 8 != 0) { while (src[p].toInt() != 0) p++; p++ }
            if (flags and 16 != 0) { while (src[p].toInt() != 0) p++; p++ }
            if (flags and 2 != 0) p += 2
        }
        val inf = Inflater(p > 0)
        try {
            inf.setInput(src, p, src.size - p)
            val out = ByteArrayOutputStream(erwartet.coerceAtLeast(16))
            val buf = ByteArray(16384)
            while (!inf.finished()) {
                val k = inf.inflate(buf)
                if (k > 0) out.write(buf, 0, k) else if (inf.needsInput() || inf.needsDictionary()) break
            }
            return out.toByteArray()
        } finally { inf.end() }
    }

    internal fun unwrapData(codec: Int, d: ByteArray, laenge: Int): ByteArray = when (codec) {
        0 -> d
        1 -> snappy(d)
        2 -> gzip(d, laenge)
        // Errors of the library (e.g. when loading on the device) mean: this compression is missing here
        6 -> (ParquetKompression.zstd ?: throw ParquetFehler("kompression", "ZSTD")).let { z -> try { z(d, laenge) } catch (e: ParquetFehler) { throw e } catch (t: Throwable) { throw ParquetFehler("kompression", "ZSTD") } }
        else -> throw ParquetFehler("kompression", mapOf(3 to "LZO", 4 to "BROTLI", 5 to "LZ4", 7 to "LZ4_RAW")[codec] ?: codec.toString())
    }

    // ------------------------------------------------------------ Rle and bits

    internal class Bytes(val b: ByteArray, var p: Int, val ende: Int)

    // Hybrid of RLE and packed groups; breite bits per value
    internal fun rleHybrid(r: Bytes, breite: Int, anzahl: Int): IntArray {
        val aus = IntArray(anzahl)
        var n = 0
        if (breite == 0) return aus
        val bytes = (breite + 7) / 8
        while (n < anzahl && r.p < r.ende) {
            var h = 0L
            var s = 0
            while (true) { val x = r.b[r.p++].toInt() and 0xFF; h = h or ((x and 0x7F).toLong() shl s); if (x and 0x80 == 0) break; s += 7 }
            if (h and 1L == 0L) {
                val lauf = (h shr 1).toInt()
                var v = 0
                for (k in 0 until bytes) v = v or ((r.b[r.p++].toInt() and 0xFF) shl (8 * k))
                var k = 0
                while (k < lauf && n < anzahl) { aus[n++] = v; k++ }
            } else {
                val gruppen = (h shr 1).toInt()
                val werte = gruppen * 8
                var bit = 0L
                val start = r.p
                var k = 0
                while (k < werte && n < anzahl) {
                    var v = 0
                    for (j in 0 until breite) {
                        val pos = bit + j
                        val by = start + (pos shr 3).toInt()
                        if (by < r.b.size && ((r.b[by].toInt() shr (pos and 7).toInt()) and 1) != 0) v = v or (1 shl j)
                    }
                    aus[n++] = v
                    bit += breite
                    k++
                }
                r.p = start + gruppen * breite
            }
        }
        return aus
    }

    internal fun bitsFor(max: Int): Int { var b = 0; var x = max; while (x > 0) { b++; x = x shr 1 }; return b }

    // ------------------------------------------------------------ Values

    private class Lieferant(val n: Int, val holen: (Int) -> Any?)

    internal fun le32(b: ByteArray, p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or ((b[p + 2].toInt() and 0xFF) shl 16) or ((b[p + 3].toInt() and 0xFF) shl 24)

    private fun le64(b: ByteArray, p: Int): Long = (le32(b, p).toLong() and 0xFFFFFFFFL) or (le32(b, p + 4).toLong() shl 32)

    internal fun plain(typ: Int, laenge: Int, b: ByteArray, start: Int, ende: Int, n: Int): List<Any?> {
        val aus = ArrayList<Any?>(n)
        var p = start
        when (typ) {
            0 -> for (i in 0 until n) aus.add(((b[start + i / 8].toInt() shr (i % 8)) and 1) == 1)
            1 -> for (i in 0 until n) { aus.add(le32(b, p)); p += 4 }
            2 -> for (i in 0 until n) { aus.add(le64(b, p)); p += 8 }
            3 -> for (i in 0 until n) {
                val nanos = le64(b, p); val tage = le32(b, p + 8)
                aus.add((tage - 2440588L) * 86_400_000L + nanos / 1_000_000L); p += 12
            }
            4 -> for (i in 0 until n) { aus.add(java.lang.Float.intBitsToFloat(le32(b, p)).toDouble()); p += 4 }
            5 -> for (i in 0 until n) { aus.add(java.lang.Double.longBitsToDouble(le64(b, p))); p += 8 }
            6 -> for (i in 0 until n) { val k = le32(b, p); p += 4; aus.add(b.copyOfRange(p, p + k)); p += k }
            7 -> for (i in 0 until n) { aus.add(b.copyOfRange(p, p + laenge)); p += laenge }
            else -> throw ParquetFehler("typ", typ.toString())
        }
        if (p > ende + 8) throw ParquetFehler("format", "seite")
        return aus
    }

    private fun deltaBinary(b: ByteArray, start: Int, n: Int, bit64: Boolean): List<Any?> {
        val r = Bytes(b, start, b.size)
        fun vi(): Long { var x = 0L; var s = 0; while (true) { val y = b[r.p++].toInt() and 0xFF; x = x or ((y and 0x7F).toLong() shl s); if (y and 0x80 == 0) return x; s += 7 } }
        fun zz(): Long = vi().let { (it ushr 1) xor -(it and 1) }
        val block = vi().toInt()
        val mini = vi().toInt()
        val total = vi().toInt()
        var letzter = zz()
        val aus = ArrayList<Any?>(n)
        if (total > 0) aus.add(if (bit64) letzter else letzter.toInt())
        val proMini = block / mini.coerceAtLeast(1)
        while (aus.size < total && aus.size < n) {
            val minDelta = zz()
            val breiten = IntArray(mini) { b[r.p++].toInt() and 0xFF }
            for (mb in 0 until mini) {
                if (aus.size >= total || aus.size >= n) { break }
                val w = breiten[mb]
                var bit = 0L
                val s0 = r.p
                for (k in 0 until proMini) {
                    var v = 0L
                    for (j in 0 until w) {
                        val pos = bit + j
                        if (((b[s0 + (pos shr 3).toInt()].toInt() shr (pos and 7).toInt()) and 1) != 0) v = v or (1L shl j)
                    }
                    bit += w
                    if (aus.size < total && aus.size < n) { letzter += minDelta + v; aus.add(if (bit64) letzter else letzter.toInt()) }
                }
                r.p = s0 + proMini * w / 8
            }
        }
        return aus
    }

    private fun decodeByteStreamSplit(typ: Int, b: ByteArray, start: Int, n: Int): List<Any?> {
        val k = if (typ == 4) 4 else if (typ == 5) 8 else throw ParquetFehler("kodierung", "BYTE_STREAM_SPLIT")
        val aus = ArrayList<Any?>(n)
        for (i in 0 until n) {
            var l = 0L
            for (j in 0 until k) l = l or ((b[start + j * n + i].toLong() and 0xFF) shl (8 * j))
            aus.add(if (k == 4) java.lang.Float.intBitsToFloat(l.toInt()).toDouble() else java.lang.Double.longBitsToDouble(l))
        }
        return aus
    }

    // Values of a page (without nulls) by encoding
    internal fun valuesOf(kod: Int, c: Spalte, b: ByteArray, start: Int, ende: Int, n: Int, woerterbuch: List<Any?>?): List<Any?> = when (kod) {
        0 -> plain(c.typ, c.laenge, b, start, ende, n)
        2, 8 -> {
            val w = woerterbuch ?: throw ParquetFehler("format", "ohne Woerterbuch")
            val breite = b[start].toInt() and 0xFF
            val idx = rleHybrid(Bytes(b, start + 1, ende), breite, n)
            List(n) { w.getOrNull(idx[it]) }
        }
        3 -> {
            if (c.typ != 0) throw ParquetFehler("kodierung", "RLE")
            val idx = rleHybrid(Bytes(b, start + 4, ende), 1, n)
            List(n) { idx[it] == 1 }
        }
        5 -> deltaBinary(b, start, n, c.typ == 2)
        9 -> decodeByteStreamSplit(c.typ, b, start, n)
        else -> throw ParquetFehler("kodierung", mapOf(6 to "DELTA_LENGTH_BYTE_ARRAY", 7 to "DELTA_BYTE_ARRAY", 4 to "BIT_PACKED")[kod] ?: kod.toString())
    }

    // ------------------------------------------------------------ Reading

    fun readFrom(b: ByteArray, maxZeilen: Int = MAX_ZEILEN): Ergebnis {
        if (!isParquet(b) || String(b, b.size - 4, 4, Charsets.ISO_8859_1) != "PAR1") throw ParquetFehler("kein-parquet")
        val fl = le32(b, b.size - 8)
        if (fl <= 0 || fl > b.size - 12) throw ParquetFehler("kein-parquet")
        val meta = Thrift(b, b.size - 8 - fl).struct()
        val schema = meta.l(2).map { it as Map<Int, Any?> }
        if (schema.isEmpty()) throw ParquetFehler("format", "schema")
        val spalten = ArrayList<Spalte>()
        for (e in schema.drop(1)) {
            if (e.i(5) > 0 || e.i(3) == 2L) throw ParquetFehler("verschachtelt")
            val logik = e.m(10)
            val lg = when {
                logik?.m(1) != null -> "STRING"
                logik?.m(6) != null -> "DATE"
                logik?.m(5) != null -> "DECIMAL"
                logik?.m(8) != null -> when (logik.m(8)!!.m(2)?.keys?.firstOrNull()) { 1 -> "TS_MS"; 3 -> "TS_NS"; else -> "TS_US" }
                else -> when (e.i(6, -1)) { 0L -> "STRING"; 5L -> "DECIMAL"; 6L -> "DATE"; 9L -> "TS_MS"; 10L -> "TS_US"; else -> "" }
            }
            val skala = (logik?.m(5)?.i(1) ?: e.i(7)).toInt()
            spalten.add(Spalte(e.s(4), e.i(1).toInt(), e.i(3) == 1L, e.i(2).toInt(), lg, skala))
        }
        val zeilen = ArrayList<List<String>>()
        val gesamt = meta.i(3)
        var zuViele = false
        rg@ for (rgE in meta.l(4)) {
            val rg = rgE as Map<Int, Any?>
            val chunks = rg.l(1).map { (it as Map<Int, Any?>).m(3) ?: throw ParquetFehler("format", "spaltenmeta") }
            if (chunks.size != spalten.size) throw ParquetFehler("verschachtelt")
            val n = rg.i(3).toInt()
            val spaltenWerte = ArrayList<List<Any?>>(spalten.size)
            for ((ci, cm) in chunks.withIndex()) spaltenWerte += readColumn(b, spalten[ci], cm, n)
            for (r in 0 until n) {
                if (zeilen.size >= maxZeilen) { zuViele = true; break@rg }
                zeilen.add(List(spalten.size) { ci -> text(spalten[ci], spaltenWerte[ci].getOrNull(r)) })
            }
        }
        return Ergebnis(spalten.map { it.name }, zeilen, gesamt, zuViele)
    }

    internal fun readColumn(b: ByteArray, c: Spalte, cm: Map<Int, Any?>, zeilen: Int, start: Int = -1): List<Any?> {
        val codec = cm.i(4).toInt()
        val sollWerte = cm.i(5).toInt()
        var pos = if (start >= 0) start else (if (cm.i(11) > 0) cm.i(11) else cm.i(9)).toInt()
        var woerterbuch: List<Any?>? = null
        val aus = ArrayList<Any?>(sollWerte)
        val maxDef = if (c.optional) 1 else 0
        while (aus.size < sollWerte) {
            val t = Thrift(b, pos)
            val h = t.struct()
            val kopfEnde = t.p
            val typ = h.i(1).toInt()
            val unkomp = h.i(2).toInt()
            val komp = h.i(3).toInt()
            val roh = b.copyOfRange(kopfEnde, kopfEnde + komp)
            pos = kopfEnde + komp
            when (typ) {
                2 -> {
                    val d = h.m(7) ?: throw ParquetFehler("format", "woerterbuch")
                    val inhalt = unwrapData(codec, roh, unkomp)
                    woerterbuch = plain(c.typ, c.laenge, inhalt, 0, inhalt.size, d.i(1).toInt())
                }
                0 -> {
                    val d = h.m(5) ?: throw ParquetFehler("format", "seite")
                    val nv = d.i(1).toInt()
                    val inhalt = unwrapData(codec, roh, unkomp)
                    var p = 0
                    val def: IntArray? = if (maxDef > 0) {
                        val l = le32(inhalt, 0)
                        p = 4 + l
                        rleHybrid(Bytes(inhalt, 4, 4 + l), bitsFor(maxDef), nv)
                    } else null
                    val vorhanden = def?.count { it == maxDef } ?: nv
                    val w = valuesOf(d.i(2).toInt(), c, inhalt, p, inhalt.size, vorhanden, woerterbuch)
                    assembleValues(aus, def, maxDef, w, nv)
                }
                3 -> {
                    val d = h.m(8) ?: throw ParquetFehler("format", "seite2")
                    val nv = d.i(1).toInt()
                    val defLen = d.i(5).toInt()
                    val repLen = d.i(6).toInt()
                    val komprimiert = (d[7] as? Boolean) ?: true
                    val def: IntArray? = if (maxDef > 0) rleHybrid(Bytes(roh, repLen, repLen + defLen), bitsFor(maxDef), nv) else null
                    val rest = roh.copyOfRange(repLen + defLen, roh.size)
                    val inhalt = if (komprimiert && codec != 0) unwrapData(codec, rest, unkomp - repLen - defLen) else rest
                    val vorhanden = def?.count { it == maxDef } ?: nv
                    val w = valuesOf(d.i(4).toInt(), c, inhalt, 0, inhalt.size, vorhanden, woerterbuch)
                    assembleValues(aus, def, maxDef, w, nv)
                }
                else -> { /* Index page: skip */ }
            }
        }
        return aus
    }

    private fun assembleValues(aus: ArrayList<Any?>, def: IntArray?, maxDef: Int, w: List<Any?>, nv: Int) {
        if (def == null) { aus.addAll(w); return }
        var k = 0
        for (i in 0 until nv) aus.add(if (def[i] == maxDef) w.getOrNull(k++) else null)
    }

    // ------------------------------------------------------------ Text

    private fun twoDigits(x: Int) = if (x < 10) "0$x" else x.toString()

    private fun formatMillis(ms: Long): String {
        val tage = Math.floorDiv(ms, 86_400_000L)
        val rest = Math.floorMod(ms, 86_400_000L)
        val (j, m, d) = KursDatei.dateFromDays(tage)
        val s = rest / 1000
        val frac = (rest % 1000).toInt()
        return "%04d-%s-%sT%s:%s:%s%sZ".format(j, twoDigits(m), twoDigits(d), twoDigits((s / 3600).toInt()), twoDigits(((s / 60) % 60).toInt()), twoDigits((s % 60).toInt()),
            if (frac == 0) "" else "." + frac.toString().padStart(3, '0'))
    }

    private fun formatDecimal(unskaliert: Long, skala: Int): String {
        if (skala <= 0) return unskaliert.toString()
        val neg = unskaliert < 0
        val s = Math.abs(unskaliert).toString().padStart(skala + 1, '0')
        return (if (neg) "-" else "") + s.substring(0, s.length - skala) + "." + s.substring(s.length - skala)
    }

    private fun text(c: Spalte, v: Any?): String = when (v) {
        null -> ""
        is Boolean -> v.toString()
        is Int -> when (c.logik) { "DATE" -> ImportKern.dayText(v.toLong()); "DECIMAL" -> formatDecimal(v.toLong(), c.skala); else -> v.toString() }
        is Long -> when (c.logik) {
            "TS_MS" -> formatMillis(v); "TS_US" -> formatMillis(Math.floorDiv(v, 1000L)); "TS_NS" -> formatMillis(Math.floorDiv(v, 1_000_000L))
            "DECIMAL" -> formatDecimal(v, c.skala)
            else -> if (c.typ == 3) formatMillis(v) else v.toString()
        }
        is Double -> v.toString()
        is ByteArray -> if (c.logik == "DECIMAL" && v.size <= 8) {
            var x = 0L
            for (by in v) x = (x shl 8) or (by.toLong() and 0xFF)
            if (v.isNotEmpty() && v[0] < 0) x = x or (-1L shl (8 * v.size))
            formatDecimal(x, c.skala)
        } else v.decodeToString()
        else -> v.toString()
    }
}
