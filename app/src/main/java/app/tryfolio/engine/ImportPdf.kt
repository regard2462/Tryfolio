package app.tryfolio.engine

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

// Text from PDF files for the import of transcripts. Unlike BrokerPdfImport (simple statements with
// plain-text fonts), this reader also reads fonts with character mapping (ToUnicode), as browsers and word processors
// write them when printing, and object streams (PDF 1.5). Without a library, only Flate (java.util.zip.Inflater). Encrypted PDFs
// and image PDFs (scans) yield no text, the result is then empty.
object ImportPdf {
    private const val MAX_SEITEN_TEXT = 2_000_000

    private class Objekt(val nr: Int, val dict: String, val strom: ByteArray?)

    // Text per page in the file's reading order, lines with \n; empty without readable text
    fun text(pdf: ByteArray): String {
        if (pdf.size < 8) return ""
        val roh = String(pdf, Charsets.ISO_8859_1)
        val objekte = HashMap<Int, Objekt>()
        parsePdfObjects(pdf, roh, objekte)
        // Unpack object streams
        for (o in objekte.values.toList()) {
            if (o.strom != null && Regex("/Type\\s*/ObjStm").containsMatchIn(o.dict)) runCatching { objstm(o, objekte) }
        }
        val schriften = HashMap<Int, Map<Int, String>?>()
        fun cmapOfFont(nr: Int): Map<Int, String>? = schriften.getOrPut(nr) {
            val f = objekte[nr] ?: return@getOrPut null
            val tu = Regex("/ToUnicode\\s+(\\d+)\\s+\\d+\\s+R").find(f.dict)?.groupValues?.get(1)?.toIntOrNull() ?: return@getOrPut null
            objekte[tu]?.strom?.let { cmap(String(it, Charsets.ISO_8859_1)) }
        }
        val seiten = objekte.values.filter { Regex("/Type\\s*/Page\\b").containsMatchIn(it.dict) }.sortedBy { it.nr }
        val teile = ArrayList<String>()
        val benutzt = HashSet<Int>()
        for (s in seiten) {
            val schriftNamen = pageFonts(s, objekte)
            for (cn in contentObjectNumbers(s, objekte)) {
                val o = objekte[cn] ?: continue
                val st = o.strom ?: continue
                benutzt.add(cn)
                val t = contentOf(String(st, Charsets.ISO_8859_1), { name -> schriftNamen[name]?.let { cmapOfFont(it) } })
                if (t.isNotBlank()) teile += t
            }
        }
        // Content streams without page reference (broken page trees): read without font mapping
        if (teile.isEmpty()) for (o in objekte.values.sortedBy { it.nr }) {
            val st = o.strom ?: continue
            if (o.nr in benutzt) continue
            val s = String(st, Charsets.ISO_8859_1)
            if (!s.contains("BT") || !s.contains("ET")) continue
            val t = contentOf(s) { null }
            if (t.isNotBlank()) teile += t
        }
        val aus = teile.joinToString("\n").take(MAX_SEITEN_TEXT)
        return if (isReadable(aus)) aus.trim() else ""
    }

    // Share of readable characters: glyphs without a mapping produce control characters and byte sequences
    internal fun isReadable(s: String): Boolean {
        if (s.isBlank()) return false
        val probe = s.take(4000)
        val gut = probe.count { it.isLetterOrDigit() || it == ' ' || it == '\n' || it in ".,;:!?%$()'\"-/&@" }
        return gut * 10 >= probe.length * 8
    }

    // ------------------------------------------------------------ Objects

    private val OBJ = Regex("(?<![0-9])(\\d{1,8})\\s+(\\d{1,5})\\s+obj\\b")

    private fun parsePdfObjects(pdf: ByteArray, roh: String, aus: HashMap<Int, Objekt>) {
        for (m in OBJ.findAllSparingly(roh)) {
            val nr = m.groupValues[1].toInt()
            val start = m.range.last + 1
            val ende = roh.indexOf("endobj", start).let { if (it < 0) roh.length else it }
            val st = roh.indexOf("stream", start)
            if (st in 0 until ende) {
                val dict = roh.substring(start, st)
                var b = st + 6
                if (b < pdf.size && pdf[b] == '\r'.code.toByte()) b++
                if (b < pdf.size && pdf[b] == '\n'.code.toByte()) b++
                val laenge = Regex("/Length\\s+(\\d+)(?!\\s+\\d+\\s+R)").find(dict)?.groupValues?.get(1)?.toIntOrNull()
                var e = if (laenge != null && b + laenge <= pdf.size && roh.startsWith("endstream", (b + laenge).let { var k = it; while (k < roh.length && roh[k] in "\r\n ") k++; k })) b + laenge
                    else roh.indexOf("endstream", b).let { if (it < 0) ende else it }
                while (laenge == null && e > b && (pdf[e - 1] == '\n'.code.toByte() || pdf[e - 1] == '\r'.code.toByte())) e--
                val rohStrom = pdf.copyOfRange(b, e.coerceAtLeast(b))
                val strom = if (dict.contains("/FlateDecode")) inflate(rohStrom) else rohStrom
                aus[nr] = Objekt(nr, dict, strom)
            } else {
                aus[nr] = Objekt(nr, roh.substring(start, ende), null)
            }
        }
    }

    private fun inflate(b: ByteArray): ByteArray? {
        for (nowrap in listOf(false, true)) {
            val inf = Inflater(nowrap)
            try {
                inf.setInput(b)
                val out = ByteArrayOutputStream(b.size * 3)
                val buf = ByteArray(16384)
                var n = 0
                while (!inf.finished() && n++ < 200_000) {
                    val k = inf.inflate(buf)
                    if (k > 0) out.write(buf, 0, k) else if (inf.needsInput() || inf.needsDictionary()) break
                }
                if (out.size() > 0) return out.toByteArray()
            } catch (_: Exception) {
            } finally {
                inf.end()
            }
        }
        return null
    }

    // Object stream: "nr offset nr offset ..." followed by the objects
    private fun objstm(o: Objekt, aus: HashMap<Int, Objekt>) {
        val s = String(o.strom ?: return, Charsets.ISO_8859_1)
        val n = Regex("/N\\s+(\\d+)").find(o.dict)?.groupValues?.get(1)?.toInt() ?: return
        val first = Regex("/First\\s+(\\d+)").find(o.dict)?.groupValues?.get(1)?.toInt() ?: return
        val zahlen = Regex("\\d+").findAll(s.substring(0, first.coerceAtMost(s.length))).map { it.value.toInt() }.toList()
        for (i in 0 until n) {
            val nr = zahlen.getOrNull(2 * i) ?: break
            val off = zahlen.getOrNull(2 * i + 1) ?: break
            val von = first + off
            val bis = if (i + 1 < n) first + (zahlen.getOrNull(2 * i + 3) ?: s.length) else s.length
            if (von in 0..s.length && bis <= s.length && von <= bis && nr !in aus) aus[nr] = Objekt(nr, s.substring(von, bis), null)
        }
    }

    // ------------------------------------------------------------ Pages

    private fun contentObjectNumbers(seite: Objekt, o: Map<Int, Objekt>): List<Int> {
        val m = Regex("/Contents\\s*(\\[[^\\]]*\\]|\\d+\\s+\\d+\\s+R)").find(seite.dict)?.groupValues?.get(1) ?: return emptyList()
        return Regex("(\\d+)\\s+\\d+\\s+R").findAll(m).map { it.groupValues[1].toInt() }.flatMap { nr ->
            // Reference to an array of references
            val x = o[nr]
            if (x != null && x.strom == null && x.dict.trim().startsWith("[")) Regex("(\\d+)\\s+\\d+\\s+R").findAll(x.dict).map { it.groupValues[1].toInt() }.toList() else listOf(nr)
        }.toList()
    }

    // Name of the font on the page (F4) to the object number; Resources from the page or its parents
    private fun pageFonts(seite: Objekt, o: Map<Int, Objekt>): Map<String, Int> {
        var d: Objekt? = seite
        var res: String? = null
        var tiefe = 0
        while (d != null && res == null && tiefe++ < 8) {
            res = Regex("/Resources\\s*(<<.*>>|\\d+\\s+\\d+\\s+R)", RegexOption.DOT_MATCHES_ALL).find(d.dict)?.groupValues?.get(1)
            if (res == null) d = Regex("/Parent\\s+(\\d+)\\s+\\d+\\s+R").find(d.dict)?.groupValues?.get(1)?.toIntOrNull()?.let { o[it] }
        }
        res ?: return emptyMap()
        val resText = Regex("^(\\d+)\\s+\\d+\\s+R$").find(res.trim())?.let { o[it.groupValues[1].toInt()]?.dict } ?: res
        val fontTeil = Regex("/Font\\s*(<<.*?>>|\\d+\\s+\\d+\\s+R)", RegexOption.DOT_MATCHES_ALL).find(resText)?.groupValues?.get(1) ?: return emptyMap()
        val fontText = Regex("^(\\d+)\\s+\\d+\\s+R$").find(fontTeil.trim())?.let { o[it.groupValues[1].toInt()]?.dict } ?: fontTeil
        return Regex("/([A-Za-z0-9_.+-]+)\\s+(\\d+)\\s+\\d+\\s+R").findAll(fontText).associate { it.groupValues[1] to it.groupValues[2].toInt() }
    }

    // ------------------------------------------------------------ Character mapping

    // Code to string from bfchar and bfrange; keys do not contain the byte width (the width follows the code space range)
    internal fun cmap(s: String): Map<Int, String> {
        val m = HashMap<Int, String>()
        // Width of the codes in bytes from the code space (<0000> <FFFF>: two bytes), under the key -1
        Regex("""begincodespacerange\s*<([0-9A-Fa-f]+)>""").find(s)?.let { m[-1] = (it.groupValues[1].length / 2).toString() }
        fun hex(x: String) = x.toInt(16)
        fun text(h: String): String {
            val sb = StringBuilder()
            var i = 0
            while (i + 4 <= h.length) { sb.append(h.substring(i, i + 4).toInt(16).toChar()); i += 4 }
            if (h.length % 4 == 2 && h.length < 4) sb.append(h.toInt(16).toChar())
            return sb.toString()
        }
        for (blk in Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL).findAllSparingly(s)) {
            for (p in Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]*)>").findAll(blk.groupValues[1])) m[hex(p.groupValues[1])] = text(p.groupValues[2].padStart(if (p.groupValues[2].length <= 2) 2 else 4, '0'))
        }
        for (blk in Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL).findAllSparingly(s)) {
            for (p in Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*(<[0-9A-Fa-f]*>|\\[[^\\]]*\\])").findAll(blk.groupValues[1])) {
                val von = hex(p.groupValues[1]); val bis = hex(p.groupValues[2])
                if (bis < von || bis - von > 65535) continue
                val z = p.groupValues[3]
                if (z.startsWith("[")) {
                    Regex("<([0-9A-Fa-f]*)>").findAll(z).forEachIndexed { i, x -> if (von + i <= bis) m[von + i] = text(x.groupValues[1].padStart(4, '0')) }
                } else {
                    val h = z.trim('<', '>')
                    val start = hex(h.take(4).padStart(4, '0'))
                    for (c in von..bis) m[c] = (start + (c - von)).toChar().toString()
                }
            }
        }
        return m
    }

    // ------------------------------------------------------------ Content stream

    private val WIN = "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008DŽ\u008F\u0090‘’“”•–—˜™š›œ\u009DžŸ"

    private fun simpleStatement(b: Int): Char = if (b in 0x80..0x9F) WIN[b - 0x80] else b.toChar()

    // Decode the string of a text operand: with a mapping 2 bytes per code (or 1 byte if the codes are small)
    private fun decrypt(bytes: List<Int>, cm: Map<Int, String>?): String {
        if (cm == null || cm.isEmpty()) return bytes.joinToString("") { simpleStatement(it).toString() }
        val zwei = (cm[-1]?.toIntOrNull() ?: if (cm.keys.any { it > 255 }) 2 else 1) == 2
        val sb = StringBuilder()
        if (zwei && bytes.size % 2 == 0) {
            var i = 0
            while (i + 1 < bytes.size) { val c = (bytes[i] shl 8) or bytes[i + 1]; sb.append(cm[c] ?: ""); i += 2 }
        } else bytes.forEach { sb.append(cm[it] ?: simpleStatement(it).toString()) }
        return sb.toString()
    }

    // Reads operands and operators; line break on advance in y, spaces for gaps in TJ arrays
    internal fun contentOf(s: String, schrift: (String) -> Map<Int, String>?): String {
        val aus = StringBuilder()
        var cm: Map<Int, String>? = null
        var i = 0
        val n = s.length
        val stapel = ArrayList<Any>()
        var zeile = StringBuilder()
        fun flushLine() { if (zeile.isNotBlank()) { aus.append(zeile.toString().trim()).append('\n') }; zeile = StringBuilder() }
        fun addSpace() { if (zeile.isNotEmpty() && zeile.last() != ' ') zeile.append(' ') }
        var letztesY = Double.NaN
        var groesse = 10.0
        while (i < n) {
            val c = s[i]
            when {
                c == '(' -> {
                    val b = ArrayList<Int>()
                    var tiefe = 1
                    i++
                    while (i < n && tiefe > 0) {
                        val d = s[i]
                        when {
                            d == '\\' && i + 1 < n -> {
                                i++
                                when (val e = s[i]) {
                                    'n' -> b.add(10); 'r' -> b.add(13); 't' -> b.add(9); 'b' -> b.add(8); 'f' -> b.add(12)
                                    in '0'..'7' -> {
                                        var v = e - '0'
                                        var k = 1
                                        while (k < 3 && i + 1 < n && s[i + 1] in '0'..'7') { i++; v = v * 8 + (s[i] - '0'); k++ }
                                        b.add(v and 0xFF)
                                    }
                                    '\n' -> {}
                                    '\r' -> { if (i + 1 < n && s[i + 1] == '\n') i++ }
                                    else -> b.add(e.code and 0xFF)
                                }
                            }
                            d == '(' -> { tiefe++; b.add('('.code) }
                            d == ')' -> { tiefe--; if (tiefe > 0) b.add(')'.code) }
                            else -> b.add(d.code and 0xFF)
                        }
                        i++
                    }
                    stapel.add(b)
                }
                c == '<' && i + 1 < n && s[i + 1] == '<' -> i += 2
                c == '<' && i + 1 < n -> {
                    val e = s.indexOf('>', i)
                    if (e < 0) { i = n } else {
                        val h = s.substring(i + 1, e).filter { !it.isWhitespace() }
                        val b = ArrayList<Int>()
                        var k = 0
                        while (k < h.length) { b.add(h.substring(k, minOf(k + 2, h.length)).padEnd(2, '0').toIntOrNull(16) ?: 0); k += 2 }
                        stapel.add(b)
                        i = e + 1
                    }
                }
                c == '[' -> { stapel.add("["); i++ }
                c == ']' -> {
                    // Array: strings and displacements into one text
                    val sb = StringBuilder()
                    var k = stapel.lastIndexOf("[")
                    if (k >= 0) {
                        for (x in stapel.subList(k + 1, stapel.size)) when (x) {
                            is List<*> -> @Suppress("UNCHECKED_CAST") sb.append(decrypt(x as List<Int>, cm))
                            is Double -> if (x < -200.0 && sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                        }
                        while (stapel.size > k) stapel.removeAt(stapel.size - 1)
                        stapel.add(StringBuilder(sb))
                    }
                    i++
                }
                c == '%' -> { while (i < n && s[i] != '\n' && s[i] != '\r') i++ }
                c == '/' -> {
                    val st = i + 1
                    i++
                    while (i < n && !s[i].isWhitespace() && s[i] !in "/[]<>()%") i++
                    stapel.add("/" + s.substring(st, i))
                }
                c.isDigit() || c == '-' || c == '+' || c == '.' -> {
                    val st = i
                    i++
                    while (i < n && (s[i].isDigit() || s[i] == '.' || s[i] == '-')) i++
                    stapel.add(s.substring(st, i).toDoubleOrNull() ?: 0.0)
                }
                c.isLetter() || c == '\'' || c == '"' || c == '*' -> {
                    val st = i
                    i++
                    while (i < n && (s[i].isLetterOrDigit() || s[i] == '*')) i++
                    val op = s.substring(st, i)
                    fun operandNumber(k: Int) = stapel.getOrNull(stapel.size - k) as? Double
                    fun operandText(k: Int): String? = when (val x = stapel.getOrNull(stapel.size - k)) {
                        is List<*> -> @Suppress("UNCHECKED_CAST") decrypt(x as List<Int>, cm)
                        is StringBuilder -> x.toString()
                        else -> null
                    }
                    when (op) {
                        "BT" -> { }
                        "ET" -> flushLine()
                        "Tf" -> { (stapel.getOrNull(stapel.size - 2) as? String)?.removePrefix("/")?.let { cm = schrift(it) }; operandNumber(1)?.let { if (it > 0) groesse = it } }
                        "Tj", "TJ" -> operandText(1)?.let { zeile.append(it) }
                        "'", "\"" -> { flushLine(); operandText(1)?.let { zeile.append(it) } }
                        "T*" -> flushLine()
                        "Td", "TD" -> { val ty = operandNumber(1); if (ty != null && ty != 0.0) flushLine() else if ((operandNumber(2) ?: 0.0) > 3.0 * groesse) addSpace() }
                        "Tm" -> {
                            val y = operandNumber(1)
                            if (y != null) { if (!letztesY.isNaN() && Math.abs(y - letztesY) > 1.0) flushLine() else if (!letztesY.isNaN()) addSpace(); letztesY = y }
                        }
                    }
                    stapel.clear()
                }
                else -> i++
            }
        }
        flushLine()
        return aus.toString().lines().map { it.trim().replace(Regex("[ \\t]{2,}"), " ") }.filter { it.isNotEmpty() }.joinToString("\n")
    }
}
