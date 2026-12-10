package java.io

import java.nio.charset.Charset

/*
 * Ersatz fuer Reader, InputStreamReader und BufferedReader (nur Lesen). InputStreamReader liest den Strom beim
 * ersten Zugriff ganz und dekodiert ihn wie new String(bytes, charset); readLine trennt wie in Java an \n, \r und \r\n.
 */

abstract class Reader : Closeable {
    abstract fun read(cbuf: CharArray, off: Int, len: Int): Int

    open fun read(): Int {
        val c = CharArray(1)
        return if (read(c, 0, 1) == -1) -1 else c[0].code
    }

    open fun read(cbuf: CharArray): Int = read(cbuf, 0, cbuf.size)

    open fun ready(): Boolean = false

    open fun markSupported(): Boolean = false
    open fun mark(readAheadLimit: Int) { throw IOException("mark() not supported") }
    open fun reset() { throw IOException("reset() not supported") }

    override fun close() {}
}

open class InputStreamReader(private val strom: InputStream, private val charset: Charset) : Reader() {
    constructor(strom: InputStream) : this(strom, Charset.forName("UTF-8"))
    constructor(strom: InputStream, charsetName: String) : this(strom, Charset.forName(charsetName))

    private var text: String? = null
    private var stelle = 0
    private var zu = false

    private fun laden(): String {
        if (zu) throw IOException("Stream closed")
        return text ?: app.tryfolio.ios.jvm.dekodieren(strom.readAllBytes(), charset).also { text = it }
    }

    override fun read(cbuf: CharArray, off: Int, len: Int): Int {
        if (off < 0 || len < 0 || off > cbuf.size - len) throw IndexOutOfBoundsException()
        val t = laden()
        if (len == 0) return 0
        if (stelle >= t.length) return -1
        val n = minOf(len, t.length - stelle)
        for (i in 0 until n) cbuf[off + i] = t[stelle + i]
        stelle += n
        return n
    }

    override fun ready(): Boolean = !zu && (text == null || stelle < text!!.length)

    override fun close() {
        if (!zu) { zu = true; strom.close() }
    }
}

open class BufferedReader(private val quelle: Reader, @Suppress("UNUSED_PARAMETER") sz: Int = 8192) : Reader() {
    private val puffer = CharArray(8192)
    private var anzahl = 0
    private var pos = 0
    private var ende = false
    private var ueberspringeLF = false
    private var zu = false

    // Stelle der Marke im Puffer, -1 ohne Marke. Beim Nachfuellen bleiben die Zeichen ab der Marke vorn im Puffer erhalten.
    private var markPos = -1

    private fun fuellen(): Boolean {
        if (ende) return false
        var behalten = if (markPos in 0 until anzahl) anzahl - markPos else 0
        if (behalten >= puffer.size) behalten = 0
        if (behalten > 0) { puffer.copyInto(puffer, 0, markPos, anzahl); markPos = 0 } else markPos = -1
        val n = quelle.read(puffer, behalten, puffer.size - behalten)
        if (n <= 0) { ende = true; anzahl = behalten; pos = behalten; return false }
        anzahl = behalten + n
        pos = behalten
        return true
    }

    override fun markSupported(): Boolean = true

    override fun mark(readAheadLimit: Int) {
        offen()
        // Steht der Zeiger am Pufferende, erst nachfuellen: sonst ginge die Marke beim naechsten Lesen verloren
        if (pos >= anzahl) fuellen()
        markPos = pos
    }

    override fun reset() {
        offen()
        if (markPos < 0) throw IOException("Mark invalid")
        pos = markPos
    }

    private fun offen() { if (zu) throw IOException("Stream closed") }

    override fun read(): Int {
        offen()
        while (true) {
            if (pos >= anzahl && !fuellen()) return -1
            if (ueberspringeLF) {
                ueberspringeLF = false
                if (puffer[pos] == '\n') { pos++; continue }
            }
            return puffer[pos++].code
        }
    }

    override fun read(cbuf: CharArray, off: Int, len: Int): Int {
        offen()
        if (off < 0 || len < 0 || off > cbuf.size - len) throw IndexOutOfBoundsException()
        if (len == 0) return 0
        var n = 0
        while (n < len) {
            if (pos >= anzahl) { if (n > 0 || !fuellen()) break }
            if (ueberspringeLF) {
                ueberspringeLF = false
                if (puffer[pos] == '\n') { pos++; continue }
            }
            cbuf[off + n++] = puffer[pos++]
        }
        return if (n == 0) -1 else n
    }

    /** Naechste Zeile ohne Zeilenende, am Ende des Stroms null. */
    fun readLine(): String? {
        offen()
        var sb: StringBuilder? = null
        while (true) {
            if (pos >= anzahl && !fuellen()) return sb?.takeIf { it.isNotEmpty() }?.toString()
            if (ueberspringeLF) {
                ueberspringeLF = false
                if (puffer[pos] == '\n') { pos++; continue }
            }
            var i = pos
            while (i < anzahl && puffer[i] != '\n' && puffer[i] != '\r') i++
            if (i < anzahl) {
                val zeile = (sb ?: StringBuilder()).appendRange(puffer, pos, i).toString()
                if (puffer[i] == '\r') ueberspringeLF = true
                pos = i + 1
                return zeile
            }
            (sb ?: StringBuilder().also { sb = it }).appendRange(puffer, pos, i)
            pos = i
        }
    }

    /** Wie kotlin.io.lineSequence: Zeilen bis zum Ende, danach ist der Leser verbraucht. */
    fun lineSequence(): Sequence<String> = generateSequence { readLine() }.constrainOnce()

    override fun ready(): Boolean = !zu && (pos < anzahl || quelle.ready())

    override fun close() {
        if (!zu) { zu = true; quelle.close() }
    }
}
