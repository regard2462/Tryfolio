package java.net

import java.io.UnsupportedEncodingException
import java.nio.charset.Charset

/* Substitute for java.net.URLEncoder, URLDecoder and URI. */

/** Bytes of a text like String.getBytes: UTF-8 (lone surrogates as '?'), ISO-8859-1/US-ASCII ('?' outside). */
internal fun encodeWithCharset(s: String, charset: Charset): ByteArray = when (charset.name()) {
    "ISO-8859-1", "windows-1252" -> ByteArray(s.length) { i -> s[i].code.let { if (it < 256) it.toByte() else '?'.code.toByte() } }
    "US-ASCII" -> ByteArray(s.length) { i -> s[i].code.let { if (it < 128) it.toByte() else '?'.code.toByte() } }
    "UTF-16BE", "UTF-16" -> {
        val vorsatz = if (charset.name() == "UTF-16") 2 else 0
        ByteArray(vorsatz + s.length * 2) { i ->
            if (i < vorsatz) (if (i == 0) 0xFE else 0xFF).toByte()
            else { val k = i - vorsatz; (s[k / 2].code shr (if (k % 2 == 0) 8 else 0)).toByte() }
        }
    }
    "UTF-16LE" -> ByteArray(s.length * 2) { i -> (s[i / 2].code shr (if (i % 2 == 0) 0 else 8)).toByte() }
    else -> repairUtf8(s)
}

private fun repairUtf8(s: String): ByteArray {
    val out = ArrayList<Byte>(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i].code
        when {
            c < 0x80 -> out += c.toByte()
            c < 0x800 -> { out += (0xC0 or (c shr 6)).toByte(); out += (0x80 or (c and 0x3F)).toByte() }
            c in 0xD800..0xDBFF && i + 1 < s.length && s[i + 1].code in 0xDC00..0xDFFF -> {
                val cp = 0x10000 + ((c - 0xD800) shl 10) + (s[i + 1].code - 0xDC00)
                out += (0xF0 or (cp shr 18)).toByte()
                out += (0x80 or ((cp shr 12) and 0x3F)).toByte()
                out += (0x80 or ((cp shr 6) and 0x3F)).toByte()
                out += (0x80 or (cp and 0x3F)).toByte()
                i++
            }
            c in 0xD800..0xDFFF -> out += '?'.code.toByte()
            else -> {
                out += (0xE0 or (c shr 12)).toByte()
                out += (0x80 or ((c shr 6) and 0x3F)).toByte()
                out += (0x80 or (c and 0x3F)).toByte()
            }
        }
        i++
    }
    return out.toByteArray()
}

/** Bytes as text: UTF-8 (invalid sequences as U+FFFD), ISO-8859-1, US-ASCII, UTF-16. */
internal fun decodeWithCharset(b: ByteArray, charset: Charset): String = when (charset.name()) {
    "ISO-8859-1", "windows-1252" -> buildString(b.size) { for (x in b) append((x.toInt() and 0xFF).toChar()) }
    "US-ASCII" -> buildString(b.size) { for (x in b) append(if (x >= 0) x.toInt().toChar() else '�') }
    "UTF-16BE", "UTF-16LE", "UTF-16" -> {
        var start = 0
        var gross = charset.name() != "UTF-16LE"
        if (charset.name() == "UTF-16" && b.size >= 2) {
            if (b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) start = 2
            else if (b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) { start = 2; gross = false }
        }
        buildString {
            var i = start
            while (i + 1 < b.size) {
                val x = b[i].toInt() and 0xFF
                val y = b[i + 1].toInt() and 0xFF
                append((if (gross) (x shl 8) or y else (y shl 8) or x).toChar())
                i += 2
            }
        }
    }
    else -> b.decodeToString()
}

private fun charsetNamed(enc: String): Charset =
    try { Charset.forName(enc) } catch (e: IllegalArgumentException) { throw UnsupportedEncodingException(enc) }

object URLEncoder {
    private const val HEX = "0123456789ABCDEF"

    private fun isUnreservedChar(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '.' || c == '-' || c == '*' || c == '_'

    @Deprecated("Wie in Java: besser mit Zeichensatz", ReplaceWith("encode(s, \"UTF-8\")"))
    fun encode(s: String): String = encode(s, Charset.forName("UTF-8"))

    /** Like Java: letters, digits and . - * _ stay, space becomes +, everything else %XX of the bytes. */
    fun encode(s: String, enc: String): String = encode(s, charsetNamed(enc))

    fun encode(s: String, charset: Charset): String {
        var geaendert = false
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                isUnreservedChar(c) -> { sb.append(c); i++ }
                c == ' ' -> { sb.append('+'); geaendert = true; i++ }
                else -> {
                    val start = i
                    while (i < s.length && !isUnreservedChar(s[i]) && s[i] != ' ') i++
                    for (b in encodeWithCharset(s.substring(start, i), charset)) {
                        val v = b.toInt() and 0xFF
                        sb.append('%').append(HEX[v shr 4]).append(HEX[v and 0xF])
                    }
                    geaendert = true
                }
            }
        }
        return if (geaendert) sb.toString() else s
    }
}

object URLDecoder {
    @Deprecated("Wie in Java: besser mit Zeichensatz", ReplaceWith("decode(s, \"UTF-8\")"))
    fun decode(s: String): String = decode(s, Charset.forName("UTF-8"))

    /** Like Java: + becomes space, %XX sequences are read as bytes in the character set. */
    fun decode(s: String, enc: String): String {
        if (enc.isEmpty()) throw UnsupportedEncodingException("URLDecoder: empty string enc parameter")
        return decode(s, charsetNamed(enc))
    }

    fun decode(s: String, charset: Charset): String {
        var geaendert = false
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when (c) {
                '+' -> { sb.append(' '); i++; geaendert = true }
                '%' -> {
                    val bytes = ArrayList<Byte>()
                    while (i < s.length && s[i] == '%') {
                        if (i + 2 >= s.length) throw IllegalArgumentException("URLDecoder: Incomplete trailing escape (%) pattern")
                        val h = s[i + 1].digitToIntOrNull(16)
                        val l = s[i + 2].digitToIntOrNull(16)
                        if (h == null || l == null) throw IllegalArgumentException("URLDecoder: Illegal hex characters in escape (%) pattern - Error at index 0 in: \"${s.substring(i + 1, minOf(i + 3, s.length))}\"")
                        bytes += ((h shl 4) or l).toByte()
                        i += 3
                    }
                    sb.append(decodeWithCharset(bytes.toByteArray(), charset))
                    geaendert = true
                }
                else -> { sb.append(c); i++ }
            }
        }
        return if (geaendert) sb.toString() else s
    }
}

open class URISyntaxException(val input: String, val reason: String, val index: Int = -1) :
    Exception(if (index > -1) "$reason at index $index: $input" else "$reason: $input")

/**
 * Substitute for java.net.URI: parsing per RFC 2396 as in the JDK (with its errors on disallowed characters).
 * Deviation: [host] and [path] are never null but "" where Java returns null (no host, opaque URI);
 * this way the app code `URI(link).host.removePrefix(...)` fits into runCatching as on the JVM.
 */
class URI(str: String) : Comparable<URI> {

    private val eingabe = str

    var scheme: String? = null
        private set
    var rawSchemeSpecificPart: String = ""
        private set
    var rawAuthority: String? = null
        private set
    var rawUserInfo: String? = null
        private set
    private var hostRoh: String? = null
    var port: Int = -1
        private set
    private var pfadRoh: String? = null
    var rawQuery: String? = null
        private set
    var rawFragment: String? = null
        private set

    val host: String get() = hostRoh ?: ""
    val rawPath: String get() = pfadRoh ?: ""
    val path: String get() = pfadRoh?.let { decrypt(it) } ?: ""
    val schemeSpecificPart: String get() = decrypt(rawSchemeSpecificPart)
    val authority: String? get() = rawAuthority?.let { decrypt(it) }
    val userInfo: String? get() = rawUserInfo?.let { decrypt(it) }
    val query: String? get() = rawQuery?.let { decrypt(it) }
    val fragment: String? get() = rawFragment?.let { decrypt(it) }

    val isAbsolute: Boolean get() = scheme != null
    val isOpaque: Boolean get() = pfadRoh == null

    init {
        Leser(str).readFrom()
    }

    override fun toString(): String = eingabe
    fun toASCIIString(): String = eingabe

    /** Resolve a relative reference against this address (RFC 3986, section 5.2). */
    fun resolve(str: String): URI = resolve(URI(str))

    fun resolve(ref: URI): URI {
        if (ref.scheme != null || isOpaque) return ref
        val autoritaet: String?
        val pfad: String
        val anfrage: String?
        if (ref.rawAuthority != null) {
            autoritaet = ref.rawAuthority
            pfad = removeDotSegments(ref.rawPath)
            anfrage = ref.rawQuery
        } else {
            autoritaet = rawAuthority
            if (ref.rawPath.isEmpty()) {
                pfad = rawPath
                anfrage = ref.rawQuery ?: rawQuery
            } else {
                pfad = if (ref.rawPath.startsWith("/")) removeDotSegments(ref.rawPath) else {
                    val basis = when {
                        rawAuthority != null && rawPath.isEmpty() -> "/"
                        else -> rawPath.substring(0, rawPath.lastIndexOf('/') + 1)
                    }
                    removeDotSegments(basis + ref.rawPath)
                }
                anfrage = ref.rawQuery
            }
        }
        val sb = StringBuilder()
        scheme?.let { sb.append(it).append(':') }
        autoritaet?.let { sb.append("//").append(it) }
        sb.append(pfad)
        anfrage?.let { sb.append('?').append(it) }
        ref.rawFragment?.let { sb.append('#').append(it) }
        return URI(sb.toString())
    }

    private fun removeDotSegments(pfad: String): String {
        val teile = ArrayList<String>()
        val stuecke = pfad.split('/')
        for ((i, t) in stuecke.withIndex()) {
            val letztes = i == stuecke.size - 1
            when (t) {
                "." -> if (letztes) teile.add("")
                ".." -> { if (teile.size > 1) teile.removeAt(teile.size - 1); if (letztes) teile.add("") }
                else -> teile.add(t)
            }
        }
        val aus = teile.joinToString("/")
        return if (pfad.startsWith("/") && !aus.startsWith("/")) "/$aus" else aus
    }

    override fun equals(other: Any?): Boolean = other is URI && other.eingabe == eingabe
    override fun hashCode(): Int = eingabe.hashCode()
    override fun compareTo(other: URI): Int = eingabe.compareTo(other.eingabe)

    private inner class Leser(val s: String) {
        val n = s.length

        fun fehler(grund: String, i: Int): Nothing = throw URISyntaxException(s, grund, i)
        fun expectedOnes(was: String, i: Int): Nothing = fehler("Expected $was", i)

        /** First character in [stop] from [von] before [bis]; otherwise bis. */
        fun suche(von: Int, bis: Int, stop: String): Int {
            var i = von
            while (i < bis) { if (s[i] in stop) return i; i++ }
            return bis
        }

        /** Length of a valid character at [i] in the class [klasse] (with %XX and non-ASCII if [maskiert]), otherwise 0. */
        fun signsOf(i: Int, klasse: String, maskiert: Boolean): Int {
            val c = s[i]
            if (c.code < 128) {
                if (c in klasse || (c in 'a'..'z') && klasse.contains('a') || (c in 'A'..'Z') && klasse.contains('A') || (c in '0'..'9') && klasse.contains('0')) return 1
                if (maskiert && c == '%') {
                    if (i + 2 < n && s[i + 1].digitToIntOrNull(16) != null && s[i + 2].digitToIntOrNull(16) != null) return 3
                    return 0
                }
                return 0
            }
            if (maskiert && !c.isWhitespace() && !c.isISOControl() && c != ' ' && c.category != CharCategory.SPACE_SEPARATOR &&
                c.category != CharCategory.LINE_SEPARATOR && c.category != CharCategory.PARAGRAPH_SEPARATOR) return 1
            return 0
        }

        fun runOnce(von: Int, bis: Int, klasse: String, maskiert: Boolean): Int {
            var i = von
            while (i < bis) {
                val l = signsOf(i, klasse, maskiert)
                if (l == 0) break
                i += l
            }
            return i
        }

        fun checkIt(von: Int, bis: Int, klasse: String, maskiert: Boolean, was: String) {
            val i = runOnce(von, bis, klasse, maskiert)
            if (i < bis) {
                if (s[i] == '%') fehler("Malformed escape pair", i)
                fehler("Illegal character in $was", i)
            }
        }

        fun readFrom() {
            if (n == 0) { pfadRoh = ""; rawSchemeSpecificPart = ""; return }
            val p0 = suche(0, n, "/?#:")
            var p = 0
            if (p0 < n && s[p0] == ':') {
                if (p0 == 0) expectedOnes("scheme name", 0)
                if (s[0] !in 'a'..'z' && s[0] !in 'A'..'Z') fehler("Illegal character in scheme name", 0)
                checkIt(1, p0, SCHEMA, false, "scheme name")
                scheme = s.substring(0, p0)
                p = p0 + 1
                if (p < n && s[p] == '/') {
                    p = parseHierarchicalPart(p)
                } else {
                    val q = suche(p, n, "#")
                    if (q == p) expectedOnes("scheme-specific part", p)
                    checkIt(p, q, URIC, true, "opaque part")
                    rawSchemeSpecificPart = s.substring(p, q)
                    p = q
                }
            } else {
                p = parseHierarchicalPart(0)
            }
            if (p < n && s[p] == '#') {
                checkIt(p + 1, n, URIC, true, "fragment")
                rawFragment = s.substring(p + 1)
                p = n
            }
            if (p < n) fehler("end of URI", p)
        }

        fun parseHierarchicalPart(start: Int): Int {
            var p = start
            if (p + 1 < n && s[p] == '/' && s[p + 1] == '/') {
                p += 2
                val q = suche(p, n, "/?#")
                if (q > p) p = parseAuthority(p, q)
                else if (q >= n) expectedOnes("authority", p)
            }
            val q = suche(p, n, "?#")
            checkIt(p, q, PFAD, true, "path")
            pfadRoh = s.substring(p, q)
            p = q
            if (p < n && s[p] == '?') {
                p++
                val r = suche(p, n, "#")
                checkIt(p, r, URIC, true, "query")
                rawQuery = s.substring(p, r)
                p = r
            }
            rawSchemeSpecificPart = s.substring(if (scheme != null) scheme!!.length + 1 else 0, p)
            return p
        }

        fun parseAuthority(von: Int, bis: Int): Int {
            val serverZeichen = runOnce(von, bis, SERVER, true) == bis
            val registerZeichen = runOnce(von, bis, REG_NAME, true) == bis
            if (registerZeichen && !serverZeichen) {
                rawAuthority = s.substring(von, bis)
                return bis
            }
            var q = von
            var fehlerServer: URISyntaxException? = null
            if (serverZeichen) {
                try {
                    q = server(von, bis)
                    if (q < bis) expectedOnes("end of authority", q)
                    rawAuthority = s.substring(von, bis)
                } catch (e: URISyntaxException) {
                    rawUserInfo = null; hostRoh = null; port = -1
                    fehlerServer = e
                    q = von
                }
            }
            if (q < bis) {
                if (registerZeichen) rawAuthority = s.substring(von, bis)
                else if (fehlerServer != null) throw fehlerServer
                else fehler("Illegal character in authority", q)
            }
            return bis
        }

        fun server(von: Int, bis: Int): Int {
            var p = von
            val at = suche(p, bis, "/?#@")
            if (at < bis && s[at] == '@') {
                checkIt(p, at, USERINFO, true, "user info")
                rawUserInfo = s.substring(p, at)
                p = at + 1
            }
            if (p < bis && s[p] == '[') {
                val zu = suche(p, bis, "]")
                if (zu >= bis) fehler("Expected closing bracket for IPv6 address", p)
                val innen = s.substring(p + 1, zu)
                if (innen.isEmpty() || !innen.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' }) fehler("Malformed IPv6 address", p)
                hostRoh = s.substring(p, zu + 1)
                p = zu + 1
            } else {
                p = calculatorFor(p, bis)
            }
            if (p < bis && s[p] == ':') {
                p++
                val q = runOnce(p, bis, "0", false)
                if (q > p) {
                    port = s.substring(p, q).toIntOrNull() ?: fehler("Malformed port number", p)
                    p = q
                }
            }
            if (p < bis) expectedOnes("port number", p)
            return p
        }

        fun isAsciiAlphanumeric(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

        fun calculatorFor(von: Int, bis: Int): Int {
            var p = von
            var letzteMarke = -1
            while (p < bis) {
                if (!isAsciiAlphanumeric(s[p])) break
                letzteMarke = p
                var q = p
                while (q < bis && (isAsciiAlphanumeric(s[q]) || s[q] == '-')) q++
                if (s[q - 1] == '-') fehler("Illegal character in hostname", q - 1)
                p = q
                if (p < bis && s[p] == '.') p++ else break
            }
            if (p < bis && s[p] != ':') fehler("Illegal character in hostname", p)
            if (letzteMarke < 0) expectedOnes("hostname", von)
            if (letzteMarke > von && s[letzteMarke] !in 'a'..'z' && s[letzteMarke] !in 'A'..'Z') {
                // IPv4 address?
                val kandidat = s.substring(von, p)
                val teile = kandidat.split('.')
                if (teile.size == 4 && teile.all { t -> t.isNotEmpty() && t.all { it.isDigit() } && t.toInt() <= 255 }) {
                    hostRoh = kandidat
                    return p
                }
                fehler("Illegal character in hostname", letzteMarke)
            }
            hostRoh = s.substring(von, p)
            return p
        }
    }

    companion object {
        private const val ZEICHEN = "-_.!~*'()"
        private const val RESERVIERT = ";/?:@&=+$,[]"
        private const val URIC = "aA0$ZEICHEN$RESERVIERT"
        private const val PFAD = "aA0$ZEICHEN:@&=+$,;/"
        private const val USERINFO = "aA0$ZEICHEN;:&=+$,"
        private const val REG_NAME = "aA0$ZEICHEN$,;:@&=+"
        private const val SERVER = "aA0$ZEICHEN;:&=+$,.:@[]"
        private const val SCHEMA = "aA0+-."

        fun create(str: String): URI = try { URI(str) } catch (e: URISyntaxException) { throw IllegalArgumentException(e.message, e) }

        /** Read %XX sequences as UTF-8 (like URI.getPath etc.). */
        internal fun decrypt(s: String): String {
            if (!s.contains('%')) return s
            val sb = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                if (s[i] != '%') { sb.append(s[i++]); continue }
                val bytes = ArrayList<Byte>()
                while (i + 2 < s.length && s[i] == '%') {
                    val h = s[i + 1].digitToIntOrNull(16)
                    val l = s[i + 2].digitToIntOrNull(16)
                    if (h == null || l == null) break
                    bytes += ((h shl 4) or l).toByte()
                    i += 3
                }
                if (bytes.isEmpty()) { sb.append(s[i++]); continue }
                sb.append(bytes.toByteArray().decodeToString())
            }
            return sb.toString()
        }
    }
}
