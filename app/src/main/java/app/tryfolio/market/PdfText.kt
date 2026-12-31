package app.tryfolio.market

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.Inflater
import app.tryfolio.engine.findAllSparingly

// Small PDF text reader for the transaction reports of the US House of Representatives. The reports
// are all produced with the same tool: objects without object streams, contents packed with Flate, fonts with
// ToUnicode table, encrypted by the standard method with an empty user password (RC4, only the permissions
// are restricted). The text is read in the order of the content streams; each text line or
// text position starts a new line. Table cells thus come as whole lines, justified text (descriptions)
// as short snippets. Pure JVM logic without libraries, the same on Android and desktop.
// Scanned paper filings contain no text; then the list is empty. Since 5.91 also object streams (Word,
// Docusign) and an output by position on the page for forms (MarFormular).
object PdfText {

    private val PAD = "28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private class Obj(val dict: String, val roh: ByteArray?)

    // Text lines of all pages; empty if the file is not readable or contains no text.
    fun linesFor(pdf: ByteArray): List<String> = runCatching { readFrom(pdf, false) }.getOrDefault(emptyList())

    // Like zeilen, but only the first seitenMax pages (SEC orders: title and summary are at the front).
    fun linesOfFirstPages(pdf: ByteArray, seitenMax: Int): List<String> = runCatching { readFrom(pdf, false, seitenMax) }.getOrDefault(emptyList())

    // Text lines by position on the page (since 5.91, for forms whose content stream draws the fields in arbitrary
    // order): pieces at the same height form a line, from left to right; a wide gap
    // (e.g. between label and value of a table) becomes a tab.
    fun linesByPosition(pdf: ByteArray): List<String> = runCatching { readFrom(pdf, true) }.getOrDefault(emptyList())

    private fun readFrom(pdf: ByteArray, lage: Boolean, seitenMax: Int = Int.MAX_VALUE): List<String> {
        val s = String(pdf, Charsets.ISO_8859_1)
        val direkt = jsonObjects(pdf, s)
        val schluessel = keyOf(s, direkt)
        val objekte = direkt + objectStreams(direkt, schluessel).filterKeys { it !in direkt }
        val aus = StringBuilder()
        val stuecke = if (lage) Lage() else null
        for (seite in fetchPages(objekte).take(seitenMax)) {
            // A content stream or (since 5.9, ASX forms) a list whose parts are read one after another
            val inhalte = Regex("/Contents\\s+(\\d+)\\s+\\d+\\s+R").find(seite.dict)?.groupValues?.get(1)?.toInt()?.let { listOf(it) }
                ?: Regex("/Contents\\s*\\[([^\\]]*)]").find(seite.dict)?.groupValues?.get(1)
                    ?.let { l -> Regex("(\\d+)\\s+\\d+\\s+R").findAll(l).map { it.groupValues[1].toInt() }.toList() }
                ?: continue
            val ressourcen = parseResources(seite.dict, objekte, schluessel)
            val teile = inhalte.mapNotNull { streamOf(objekte, schluessel, it) }
            if (teile.isEmpty()) continue
            val strom = teile.reduce { a, b -> a + "\n".toByteArray() + b }
            stuecke?.startNewPage()
            runOnce(strom, ressourcen, objekte, schluessel, aus, 0, stuecke)
            if (stuecke != null) stuecke.linesFor(aus) else aus.append('\n')
        }
        // By position a leading tab remains (line starts in the right column)
        if (lage) return aus.split('\n').map { it.replace('\u0000', ' ').trim(' ').trimEnd() }.filter { it.isNotBlank() }
        return aus.split('\n').map { it.replace('\u0000', ' ').trim() }.filter { it.isNotEmpty() }
    }

    // Position of the text pieces of a page: text, line and graphics matrix as in the content stream (a b c d e f).
    // Widths are estimated (half an em per character), they serve only for order and gaps.
    private class Stueck(val x: Double, val bis: Double, val y: Double, val h: Double, val text: String)

    private class Lage {
        val liste = ArrayList<Stueck>()
        var ctm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        val stapel = ArrayList<DoubleArray>()
        var tm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        var tlm = tm
        var groesse = 10.0
        var fuehrung = 0.0
        var zeichenAbstand = 0.0
        var wortAbstand = 0.0

        fun startNewPage() { liste.clear(); stapel.clear(); ctm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0); tm = ctm; tlm = ctm }

        fun moveTextPosition(tx: Double, ty: Double) { tlm = multiplyBy(doubleArrayOf(1.0, 0.0, 0.0, 1.0, tx, ty), tlm); tm = tlm }

        // Show text and advance the text matrix by the estimated width; abzug in thousandths of an em (TJ).
        fun showIt(text: String, abzug: Double = 0.0) {
            val trm = multiplyBy(tm, ctm)
            val breite = text.length * (groesse * 0.5 + zeichenAbstand) + text.count { it == ' ' } * wortAbstand - abzug / 1000 * groesse
            tm = multiplyBy(doubleArrayOf(1.0, 0.0, 0.0, 1.0, breite, 0.0), tm)
            val nach = multiplyBy(tm, ctm)
            if (text.isNotBlank()) liste += Stueck(trm[4], nach[4], trm[5], groesse * Math.hypot(trm[2], trm[3]).coerceAtLeast(0.01), text)
        }

        // Lines of the page: same height (distance under three quarters of the font height, so that vertically
        // centered table values also end up with their label) from top to bottom, each line from left to right.
        // Gaps over two font heights become a tab, smaller ones a space; a line that only starts in the
        // right half of the page begins with a tab.
        fun linesFor(aus: StringBuilder) {
            if (liste.isEmpty()) return
            val sortiert = liste.sortedByDescending { it.y }
            val links = liste.minOf { it.x }
            val breite = (liste.maxOf { it.bis } - links).coerceAtLeast(1.0)
            val gruppen = ArrayList<MutableList<Stueck>>()
            for (s in sortiert) {
                val g = gruppen.lastOrNull()
                if (g != null && kotlin.math.abs(g[0].y - s.y) < maxOf(1.0, minOf(g[0].h, s.h) * 0.75)) g += s else gruppen += mutableListOf(s)
            }
            for (g in gruppen) {
                if (g.minOf { it.x } - links > breite * 0.25) aus.append('\t')
                var ende = Double.NaN
                for (s in g.sortedBy { it.x }) {
                    if (!ende.isNaN()) {
                        val luecke = s.x - ende
                        if (luecke > 2 * s.h) aus.append('\t') else if (luecke > s.h * 0.15 && !aus.endsWith(" ") && !s.text.startsWith(" ")) aus.append(' ')
                    }
                    aus.append(s.text.replace('\n', ' '))
                    ende = maxOf(if (ende.isNaN()) s.bis else ende, s.bis)
                }
                aus.append('\n')
            }
            liste.clear()
        }

        companion object {
            fun multiplyBy(m: DoubleArray, n: DoubleArray) = doubleArrayOf(
                m[0] * n[0] + m[1] * n[2], m[0] * n[1] + m[1] * n[3],
                m[2] * n[0] + m[3] * n[2], m[2] * n[1] + m[3] * n[3],
                m[4] * n[0] + m[5] * n[2] + n[4], m[4] * n[1] + m[5] * n[3] + n[5],
            )
        }
    }

    // Pages in the order of the page tree (/Pages, /Kids). The object numbers do not always follow it; if a
    // page break splits a table row, the first half must come before the second.
    private fun fetchPages(o: Map<Int, Obj>): List<Obj> {
        val aus = ArrayList<Obj>()
        val gesehen = HashSet<Int>()
        fun nodeOf(n: Int, tiefe: Int) {
            if (tiefe > 20 || !gesehen.add(n)) return
            val d = o[n]?.dict ?: return
            if (Regex("/Type\\s*/Pages\\b").containsMatchIn(d)) {
                val kids = Regex("/Kids\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL).find(d)?.groupValues?.get(1).orEmpty()
                Regex("(\\d+)\\s+\\d+\\s+R").findAllSparingly(kids).forEach { nodeOf(it.groupValues[1].toInt(), tiefe + 1) }
            } else if (Regex("/Type\\s*/Page\\b").containsMatchIn(d)) {
                aus += o.getValue(n)
            }
        }
        val katalog = o.values.firstOrNull { Regex("/Type\\s*/Catalog\\b").containsMatchIn(it.dict) }
        Regex("/Pages\\s+(\\d+)\\s+\\d+\\s+R").find(katalog?.dict ?: "")?.groupValues?.get(1)?.toIntOrNull()?.let { nodeOf(it, 0) }
        if (aus.isNotEmpty()) return aus
        return o.entries.filter { Regex("/Type\\s*/Page\\b").containsMatchIn(it.value.dict) }.sortedBy { it.key }.map { it.value }
    }

    // Objects

    private fun jsonObjects(pdf: ByteArray, s: String): Map<Int, Obj> {
        val rx = Regex("(\\d+)\\s+(\\d+)\\s+obj\\b")
        val roh = LinkedHashMap<Int, Triple<String, Int, String?>>()   // Number -> (dictionary, data start, length as text)
        var pos = 0
        val objTreffer = rx.findAllSparingly(s).iterator()
        while (true) {
            // One matcher for the whole text; hits within an already read object (stream content) do not count
            var m: MatchResult? = null
            while (objTreffer.hasNext()) {
                val k = objTreffer.next()
                if (k.range.first >= pos) { m = k; break }
            }
            if (m == null) break
            val n = m.groupValues[1].toInt()
            val start = m.range.last + 1
            val ende = s.indexOf("endobj", start).takeIf { it >= 0 } ?: s.length
            val stream = Regex("\\bstream(\\r\\n|\\n|\\r)").find(s.substring(start, ende))
            if (stream == null) {
                roh[n] = Triple(s.substring(start, ende), -1, null)
                pos = ende + 6
                continue
            }
            val dict = s.substring(start, start + stream.range.first)
            val daten = start + stream.range.last + 1
            val laenge = Regex("/Length\\s+(\\d+)(\\s+\\d+\\s+R)?").find(dict)
            roh[n] = Triple(dict, daten, laenge?.value)
            // Search for the end behind the data so that an „endobj“ in the stream does not count
            val l = laenge?.takeIf { it.groupValues[2].isEmpty() }?.groupValues?.get(1)?.toIntOrNull()
            pos = if (l != null) (s.indexOf("endobj", daten + l).takeIf { it >= 0 } ?: s.length) + 6 else ende + 6
        }
        val aus = HashMap<Int, Obj>()
        for ((n, t) in roh) {
            val (dict, daten, laengeText) = t
            if (daten < 0) { aus[n] = Obj(dict, null); continue }
            val lm = Regex("/Length\\s+(\\d+)(\\s+(\\d+)\\s+\\d+\\s+R)?").find(laengeText ?: "")
            val laenge = when {
                lm == null -> s.indexOf("endstream", daten).let { if (it < 0) 0 else it - daten }
                lm.groupValues[2].isNotEmpty() -> roh[lm.groupValues[1].toInt()]?.first?.trim()?.toIntOrNull()
                    ?: s.indexOf("endstream", daten).let { if (it < 0) 0 else it - daten }
                else -> lm.groupValues[1].toInt()
            }
            aus[n] = Obj(dict, pdf.copyOfRange(daten, minOf(pdf.size, daten + laenge)))
        }
        return aus
    }

    // Objects in object streams (/Type /ObjStm, since 5.91 for filings from Word and Docusign): header of pairs
    // „Nummer Abstand“ (number offset), then the objects from /First. Objects in them are never streams themselves.
    private fun objectStreams(o: Map<Int, Obj>, k: ByteArray?): Map<Int, Obj> {
        val aus = HashMap<Int, Obj>()
        for ((n, obj) in o) {
            if (obj.roh == null || !Regex("/Type\\s*/ObjStm\\b").containsMatchIn(obj.dict)) continue
            val first = Regex("/First\\s+(\\d+)").find(obj.dict)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val t = streamOf(o, k, n)?.let { String(it, Charsets.ISO_8859_1) } ?: continue
            if (first > t.length) continue
            val paare = Regex("(\\d+)\\s+(\\d+)").findAll(t.substring(0, first)).map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.toList()
            for ((i, p) in paare.withIndex()) {
                val von = first + p.second
                val bis = paare.getOrNull(i + 1)?.let { first + it.second } ?: t.length
                if (von in 0..bis && bis <= t.length) aus[p.first] = Obj(t.substring(von, bis), null)
            }
        }
        return aus
    }

    // Encryption (standard, RC4, revision 2 and 3)

    private fun hex(h: String): ByteArray = h.chunked(2).filter { it.length == 2 }.map { it.toInt(16).toByte() }.toByteArray()

    // Value of a string entry (hex in angle brackets or literal in round parentheses).
    private fun readXlsString(dict: String, name: String): ByteArray? {
        Regex("/$name\\s*<([0-9A-Fa-f\\s]+)>").find(dict)?.let { return hex(it.groupValues[1].filter { c -> !c.isWhitespace() }) }
        val i = Regex("/$name\\s*\\(").find(dict)?.range?.last ?: return null
        return parseLiteralString(dict, i + 1).first
    }

    private fun keyOf(s: String, o: Map<Int, Obj>): ByteArray? {
        val enc = Regex("/Encrypt\\s+(\\d+)\\s+\\d+\\s+R").find(s)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val d = o[enc]?.dict ?: return null
        if (!d.contains("/Standard")) return null
        val v = Regex("/V\\s+(\\d+)").find(d)?.groupValues?.get(1)?.toInt() ?: 0
        val r = Regex("/R\\s+(\\d+)").find(d)?.groupValues?.get(1)?.toInt() ?: 2
        // AES-256 (V 5, R 5 and 6; since 5.9 for the forms of the ASX): 32-byte key for all objects
        if (v == 5) return aes256Key(d, r)
        if (v == 4) return null
        val p = Regex("/P\\s+(-?\\d+)").find(d)?.groupValues?.get(1)?.toLong() ?: return null
        val laenge = if (r >= 3) (Regex("/Length\\s+(\\d+)").find(d)?.groupValues?.get(1)?.toInt() ?: 40) / 8 else 5
        val oWert = readXlsString(d, "O") ?: return null
        val id = Regex("/ID\\s*\\[\\s*<([0-9A-Fa-f]+)>").find(s)?.groupValues?.get(1)?.let { hex(it) } ?: ByteArray(0)
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(PAD)
        md5.update(oWert.copyOf(32))
        md5.update(byteArrayOf(p.toByte(), (p shr 8).toByte(), (p shr 16).toByte(), (p shr 24).toByte()))
        md5.update(id)
        var h = md5.digest()
        if (r >= 3) repeat(50) { h = MessageDigest.getInstance("MD5").digest(h.copyOf(laenge)) }
        return h.copyOf(laenge)
    }

    private fun objectKey(k: ByteArray, n: Int): ByteArray {
        val md5 = MessageDigest.getInstance("MD5")
        md5.update(k)
        md5.update(byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), 0, 0))
        return md5.digest().copyOf(minOf(k.size + 5, 16))
    }

    private fun rc4(key: ByteArray, data: ByteArray): ByteArray {
        val st = IntArray(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + st[i] + (key[i % key.size].toInt() and 0xFF)) and 0xFF
            val t = st[i]; st[i] = st[j]; st[j] = t
        }
        var i = 0
        j = 0
        val out = ByteArray(data.size)
        for (x in data.indices) {
            i = (i + 1) and 0xFF
            j = (j + st[i]) and 0xFF
            val t = st[i]; st[i] = st[j]; st[j] = t
            out[x] = (data[x].toInt() xor st[(st[i] + st[j]) and 0xFF]).toByte()
        }
        return out
    }

    // File key for AES-256 with empty user password: from the key salt in /U comes the
    // intermediate key with which /UE is decrypted (R 5 a SHA-256, R 6 the iterated algorithm 2.B).
    private fun aes256Key(d: String, r: Int): ByteArray? = runCatching {
        val u = readXlsString(d, "U") ?: return null
        val ue = readXlsString(d, "UE") ?: return null
        if (u.size < 48 || ue.size < 32) return null
        val salz = u.copyOfRange(40, 48)
        val zwischen = if (r >= 6) hash2b(salz) else MessageDigest.getInstance("SHA-256").digest(salz)
        val c = javax.crypto.Cipher.getInstance("AES/CBC/NoPadding")
        c.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(zwischen, "AES"), javax.crypto.spec.IvParameterSpec(ByteArray(16)))
        c.doFinal(ue.copyOf(32))
    }.getOrNull()

    // Algorithm 2.B (ISO 32000-2) for an empty password without user data.
    private fun hash2b(salz: ByteArray): ByteArray {
        var k = MessageDigest.getInstance("SHA-256").digest(salz)
        var i = 0
        while (true) {
            val k1 = ByteArrayOutputStream().apply { repeat(64) { write(k) } }.toByteArray()
            val c = javax.crypto.Cipher.getInstance("AES/CBC/NoPadding")
            c.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(k.copyOf(16), "AES"), javax.crypto.spec.IvParameterSpec(k.copyOfRange(16, 32)))
            val e = c.doFinal(k1)
            val summe = (0 until 16).sumOf { e[it].toInt() and 0xFF } % 3
            k = MessageDigest.getInstance(when (summe) { 0 -> "SHA-256"; 1 -> "SHA-384"; else -> "SHA-512" }).digest(e)
            i++
            if (i >= 64 && (e.last().toInt() and 0xFF) <= i - 32) break
        }
        return k.copyOf(32)
    }

    private fun aes(key: ByteArray, daten: ByteArray): ByteArray? = runCatching {
        if (daten.size < 32) return null
        val c = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        c.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.IvParameterSpec(daten.copyOf(16)))
        c.doFinal(daten, 16, daten.size - 16)
    }.getOrNull()

    private fun streamOf(o: Map<Int, Obj>, k: ByteArray?, n: Int): ByteArray? {
        val obj = o[n] ?: return null
        var daten = obj.roh ?: return null
        // 32 bytes: AES-256 without a per-object key; otherwise RC4 with a per-object key
        if (k != null) daten = if (k.size == 32) aes(k, daten) ?: return null else rc4(objectKey(k, n), daten)
        // Filters in the given order (since 0.84 also ASCII85 and ASCIIHex, e.g. from ReportLab)
        val filter = Regex("/Filter\\s*(\\[[^\\]]*]|/\\w+)").find(obj.dict)?.groupValues?.get(1)
            ?.let { f -> Regex("/(\\w+)").findAllSparingly(f).map { it.groupValues[1] }.toList() }
            ?: if (obj.dict.contains("/FlateDecode")) listOf("FlateDecode") else emptyList()
        for (f in filter) {
            daten = when (f) {
                "FlateDecode", "Fl" -> inflate(daten) ?: return null
                "ASCII85Decode", "A85" -> ascii85(daten) ?: return null
                "ASCIIHexDecode", "AHx" -> hex(String(daten, Charsets.ISO_8859_1).substringBefore('>').filter { !it.isWhitespace() })
                else -> daten
            }
        }
        return daten
    }

    // ASCII85 up to the end marker „~>“; „z“ stands for four zero bytes.
    internal fun ascii85(d: ByteArray): ByteArray? = runCatching {
        val t = String(d, Charsets.ISO_8859_1).let { s -> s.indexOf("~>").let { if (it >= 0) s.substring(0, it) else s } }
            .removePrefix("<~").filter { !it.isWhitespace() }
        val out = ByteArrayOutputStream(t.length)
        val gruppe = IntArray(5)
        var n = 0
        for (c in t) {
            if (c == 'z' && n == 0) { repeat(4) { out.write(0) }; continue }
            require(c in '!'..'u')
            gruppe[n++] = c - '!'
            if (n == 5) {
                var v = 0L
                for (x in gruppe) v = v * 85 + x
                for (s in 3 downTo 0) out.write(((v shr (8 * s)) and 0xFF).toInt())
                n = 0
            }
        }
        if (n > 0) {
            for (i in n until 5) gruppe[i] = 84
            var v = 0L
            for (x in gruppe) v = v * 85 + x
            for (s in 3 downTo 4 - (n - 1)) out.write(((v shr (8 * s)) and 0xFF).toInt())
        }
        out.toByteArray()
    }.getOrNull()

    private fun inflate(d: ByteArray): ByteArray? = runCatching {
        val inf = Inflater()
        inf.setInput(d)
        val out = ByteArrayOutputStream(d.size * 4)
        val buf = ByteArray(8192)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
            out.write(buf, 0, n)
            // At most 32 MB per stream, against compression bombs in PDFs from news links
            if (out.size() > 32_000_000) { inf.end(); return@runCatching null }
        }
        inf.end()
        out.toByteArray()
    }.getOrNull()

    // Fonts and resources

    private class Schrift(val zweiByte: Boolean, val tabelle: Map<Int, String>?)

    private class Ressourcen(val schriften: Map<String, Schrift>, val formen: Map<String, Int>)

    // Dictionary behind /Name: directly in << >> or as a reference „n 0 R“.
    private fun subDictionary(dict: String, name: String, o: Map<Int, Obj>): String? {
        val m = Regex("/$name\\s*(<<|\\d+\\s+\\d+\\s+R)").find(dict) ?: return null
        if (m.groupValues[1] != "<<") {
            val n = m.groupValues[1].substringBefore(' ').trim().toIntOrNull() ?: return null
            return o[n]?.dict
        }
        // Count matching closing brackets
        var tiefe = 0
        var i = m.range.last - 1
        while (i < dict.length - 1) {
            if (dict.startsWith("<<", i)) { tiefe++; i += 2; continue }
            if (dict.startsWith(">>", i)) { tiefe--; i += 2; if (tiefe == 0) return dict.substring(m.range.last + 1, i - 2); continue }
            i++
        }
        return dict.substring(m.range.last + 1)
    }

    private fun parseResources(dict: String, o: Map<Int, Obj>, k: ByteArray?): Ressourcen {
        val res = subDictionary(dict, "Resources", o) ?: ""
        val schriften = HashMap<String, Schrift>()
        subDictionary(res, "Font", o)?.let { f ->
            for (m in Regex("/([^\\s/<>\\[\\]()]+)\\s+(\\d+)\\s+\\d+\\s+R").findAllSparingly(f)) {
                val fd = o[m.groupValues[2].toInt()]?.dict ?: continue
                val tu = Regex("/ToUnicode\\s+(\\d+)\\s+\\d+\\s+R").find(fd)?.groupValues?.get(1)?.toInt()
                schriften[m.groupValues[1]] = Schrift(fd.contains("/Type0"), tu?.let { n -> streamOf(o, k, n)?.let { cmap(String(it, Charsets.ISO_8859_1)) } })
            }
        }
        val formen = HashMap<String, Int>()
        subDictionary(res, "XObject", o)?.let { x ->
            for (m in Regex("/([^\\s/<>\\[\\]()]+)\\s+(\\d+)\\s+\\d+\\s+R").findAllSparingly(x)) formen[m.groupValues[1]] = m.groupValues[2].toInt()
        }
        return Ressourcen(schriften, formen)
    }

    private fun cmap(t: String): Map<Int, String> {
        val m = HashMap<Int, String>()
        for (blk in Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL).findAllSparingly(t)) {
            for (e in Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(blk.groupValues[1])) {
                m[e.groupValues[1].toInt(16)] = utf16(e.groupValues[2])
            }
        }
        for (blk in Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL).findAllSparingly(t)) {
            for (e in Regex("<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").findAll(blk.groupValues[1])) {
                val a = e.groupValues[1].toInt(16)
                val z = e.groupValues[2].toInt(16)
                val u = e.groupValues[3].toInt(16)
                if (z - a in 0..4096) for (c in a..z) m[c] = String(Character.toChars(u + c - a))
            }
        }
        return m
    }

    private fun utf16(h: String): String {
        val b = hex(h)
        return runCatching { String(b, Charsets.UTF_16BE) }.getOrDefault("")
    }

    // Content streams

    private fun runOnce(inhalt: ByteArray, res: Ressourcen, o: Map<Int, Obj>, k: ByteArray?, aus: StringBuilder, tiefe: Int, lage: Lage? = null) {
        if (tiefe > 4) return
        val t = String(inhalt, Charsets.ISO_8859_1)
        val operanden = ArrayList<Any>()
        var schrift: Schrift? = null
        var i = 0
        while (i < t.length) {
            val c = t[i]
            when {
                c.isWhitespace() -> i++
                c == '%' -> { while (i < t.length && t[i] != '\n' && t[i] != '\r') i++ }
                c == '(' -> { val (b, e) = parseLiteralString(t, i + 1); operanden += b; i = e }
                c == '<' && t.startsWith("<<", i) -> { val e = t.indexOf(">>", i); i = if (e < 0) t.length else e + 2 }
                c == '<' -> { val e = t.indexOf('>', i); operanden += hex(t.substring(i + 1, if (e < 0) t.length else e).filter { !it.isWhitespace() }); i = if (e < 0) t.length else e + 1 }
                c == '[' -> { operanden += Feld(); i++ }
                c == ']' -> {
                    val start = operanden.indexOfLast { it is Feld }
                    if (start >= 0) {
                        val teile = operanden.subList(start + 1, operanden.size).toList()
                        repeat(operanden.size - start) { operanden.removeAt(operanden.size - 1) }
                        operanden += teile
                            .let { l -> Liste(l) }
                    }
                    i++
                }
                c == '/' -> { var e = i + 1; while (e < t.length && !t[e].isWhitespace() && t[e] !in "/[]()<>{}%") e++; operanden += Name(t.substring(i + 1, e)); i = e }
                c.isDigit() || c == '-' || c == '+' || c == '.' -> {
                    var e = i + 1; while (e < t.length && (t[e].isDigit() || t[e] == '.')) e++
                    operanden += t.substring(i, e).toDoubleOrNull() ?: 0.0; i = e
                }
                else -> {
                    var e = i; while (e < t.length && !t[e].isWhitespace() && t[e] !in "/[]()<>{}%") e++
                    if (e == i) e = i + 1
                    val op = t.substring(i, e)
                    i = e
                    if (lage != null) {
                        if (op == "BI") { val e2 = t.indexOf("EI", i); i = if (e2 < 0) t.length else e2 + 2 }
                        runPositionedOp(op, operanden, schrift, res, o, k, aus, tiefe, lage)
                        if (op == "Tf") (operanden.getOrNull(operanden.size - 2) as? Name)?.let { schrift = res.schriften[it.n] }
                        operanden.clear()
                        continue
                    }
                    when (op) {
                        "Tf" -> (operanden.getOrNull(operanden.size - 2) as? Name)?.let { schrift = res.schriften[it.n] }
                        "Tj", "'", "\"" -> (operanden.lastOrNull() as? ByteArray)?.let { aus.append(text(it, schrift)) }
                        "TJ" -> (operanden.lastOrNull() as? Liste)?.let { l ->
                            for (x in l.teile) when (x) {
                                is ByteArray -> aus.append(text(x, schrift))
                                is Double -> if (x < -250) aus.append(' ')
                            }
                        }
                        "Td", "TD", "Tm", "T*", "ET", "BT" -> aus.append('\n')
                        "Do" -> (operanden.lastOrNull() as? Name)?.let { nm ->
                            val n = res.formen[nm.n] ?: return@let
                            val d = o[n]?.dict ?: return@let
                            if (!d.contains("/Form")) return@let
                            val inner = streamOf(o, k, n) ?: return@let
                            runOnce(inner, parseResources(d, o, k).let { r -> if (r.schriften.isEmpty()) Ressourcen(res.schriften, r.formen) else r }, o, k, aus, tiefe + 1)
                            aus.append('\n')
                        }
                        "BI" -> { val e2 = t.indexOf("EI", i); i = if (e2 < 0) t.length else e2 + 2 }
                    }
                    operanden.clear()
                }
            }
        }
    }

    // One operator in position mode: track graphics and text matrix, collect the shown text with its position.
    private fun runPositionedOp(op: String, ops: List<Any>, schrift: Schrift?, res: Ressourcen, o: Map<Int, Obj>, k: ByteArray?, aus: StringBuilder, tiefe: Int, l: Lage) {
        fun numberFrom(i: Int) = ops.getOrNull(i) as? Double ?: 0.0
        fun numbersIn(n: Int) = if (ops.size >= n) DoubleArray(n) { numberFrom(ops.size - n + it) } else null
        when (op) {
            "q" -> l.stapel += l.ctm
            "Q" -> if (l.stapel.isNotEmpty()) l.ctm = l.stapel.removeAt(l.stapel.lastIndex)
            "cm" -> numbersIn(6)?.let { l.ctm = Lage.multiplyBy(it, l.ctm) }
            "BT" -> { l.tm = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0); l.tlm = l.tm }
            "Tf" -> l.groesse = (ops.lastOrNull() as? Double)?.takeIf { it != 0.0 }?.let { kotlin.math.abs(it) } ?: l.groesse
            "TL" -> l.fuehrung = numberFrom(ops.size - 1)
            "Tc" -> l.zeichenAbstand = numberFrom(ops.size - 1)
            "Tw" -> l.wortAbstand = numberFrom(ops.size - 1)
            "Td" -> numbersIn(2)?.let { l.moveTextPosition(it[0], it[1]) }
            "TD" -> numbersIn(2)?.let { l.fuehrung = -it[1]; l.moveTextPosition(it[0], it[1]) }
            "Tm" -> numbersIn(6)?.let { l.tlm = it; l.tm = it }
            "T*" -> l.moveTextPosition(0.0, -l.fuehrung)
            "Tj" -> (ops.lastOrNull() as? ByteArray)?.let { l.showIt(text(it, schrift)) }
            "'", "\"" -> { l.moveTextPosition(0.0, -l.fuehrung); (ops.lastOrNull() as? ByteArray)?.let { l.showIt(text(it, schrift)) } }
            "TJ" -> (ops.lastOrNull() as? Liste)?.let { liste ->
                // An array becomes one piece; large gaps within it („-3000“) separate words as in stream reading
                val sb = StringBuilder()
                var abzug = 0.0
                for (x in liste.teile) when (x) {
                    is ByteArray -> sb.append(text(x, schrift))
                    is Double -> { abzug += x; if (x < -250) sb.append(' ') }
                }
                l.showIt(sb.toString(), abzug)
            }
            "Do" -> (ops.lastOrNull() as? Name)?.let { nm ->
                val n = res.formen[nm.n] ?: return@let
                val d = o[n]?.dict ?: return@let
                if (!d.contains("/Form")) return@let
                val inner = streamOf(o, k, n) ?: return@let
                val vorher = l.ctm
                Regex("/Matrix\\s*\\[([^\\]]*)]").find(d)?.groupValues?.get(1)?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toDoubleOrNull() }
                    ?.takeIf { it.size == 6 }?.let { l.ctm = Lage.multiplyBy(it.toDoubleArray(), l.ctm) }
                val tm = l.tm; val tlm = l.tlm
                runOnce(inner, parseResources(d, o, k).let { r -> if (r.schriften.isEmpty()) Ressourcen(res.schriften, r.formen) else r }, o, k, aus, tiefe + 1, l)
                l.ctm = vorher; l.tm = tm; l.tlm = tlm
            }
        }
    }

    private class Feld
    private class Liste(val teile: List<Any>)
    private class Name(val n: String)

    // Literal string from start (after the opening parenthesis): bytes and position after the end.
    private fun parseLiteralString(t: String, start: Int): Pair<ByteArray, Int> {
        val out = ByteArrayOutputStream()
        var tiefe = 1
        var i = start
        while (i < t.length) {
            val c = t[i]
            when {
                c == '\\' && i + 1 < t.length -> {
                    val n = t[i + 1]
                    when (n) {
                        'n' -> out.write(10); 'r' -> out.write(13); 't' -> out.write(9); 'b' -> out.write(8); 'f' -> out.write(12)
                        '(', ')', '\\' -> out.write(n.code)
                        '\r', '\n' -> {}
                        in '0'..'7' -> {
                            var e = i + 1; var v = 0
                            while (e < t.length && e < i + 4 && t[e] in '0'..'7') { v = v * 8 + (t[e] - '0'); e++ }
                            out.write(v and 0xFF); i = e - 2
                        }
                        else -> out.write(n.code)
                    }
                    i += 2
                    continue
                }
                c == '(' -> { tiefe++; out.write(c.code) }
                c == ')' -> { tiefe--; if (tiefe == 0) return out.toByteArray() to i + 1; out.write(c.code) }
                else -> out.write(c.code and 0xFF)
            }
            i++
        }
        return out.toByteArray() to t.length
    }

    private fun text(b: ByteArray, f: Schrift?): String {
        val tab = f?.tabelle
        if (f?.zweiByte == true) {
            val sb = StringBuilder()
            var i = 0
            while (i + 1 < b.size) {
                val c = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
                sb.append(tab?.get(c) ?: "")
                i += 2
            }
            return sb.toString()
        }
        return buildString { for (x in b) { val c = x.toInt() and 0xFF; append(tab?.get(c) ?: c.toChar().toString()) } }
    }
}
