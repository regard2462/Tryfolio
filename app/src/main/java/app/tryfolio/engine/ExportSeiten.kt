package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

// Pages for the export of a stock (short overview as image or PDF, report as PDF). Drawing happens once with
// simple commands (rectangle, line, text, path, circle) in points (A4 portrait: 595 x 842, origin top left). From these
// come the PDF (ExportPdf, without library, pure Kotlin calculation for all platforms) and the image (per platform
// in plattform/Seitenausgabe.kt from the same commands). Colors are RGB as 0xRRGGBB.

sealed interface SeitenBefehl {
    fun shiftedBy(dx: Float, dy: Float): SeitenBefehl
}

class SeitenRechteck(
    val x: Float, val y: Float, val b: Float, val h: Float, val fuell: Int?, val rand: Int? = null, val randBreite: Float = 0.6f, val radius: Float = 0f,
) : SeitenBefehl {
    override fun shiftedBy(dx: Float, dy: Float) = SeitenRechteck(x + dx, y + dy, b, h, fuell, rand, randBreite, radius)
}

class SeitenLinie(
    val x1: Float, val y1: Float, val x2: Float, val y2: Float, val farbe: Int, val breite: Float = 0.6f, val gestrichelt: Boolean = false,
) : SeitenBefehl {
    override fun shiftedBy(dx: Float, dy: Float) = SeitenLinie(x1 + dx, y1 + dy, x2 + dx, y2 + dy, farbe, breite, gestrichelt)
}

enum class SeitenAusrichtung { LINKS, MITTE, RECHTS }

// y is the baseline; x the left edge, the center or the right edge depending on alignment. The text is already cleaned
// (ExportSchrift.bereinigen).
class SeitenText(
    val x: Float, val y: Float, val text: String, val groesse: Float, val fett: Boolean, val farbe: Int, val aus: SeitenAusrichtung = SeitenAusrichtung.LINKS,
) : SeitenBefehl {
    override fun shiftedBy(dx: Float, dy: Float) = SeitenText(x + dx, y + dy, text, groesse, fett, farbe, aus)
}

// punkte: x and y alternating
class SeitenPfad(
    val punkte: List<Float>, val geschlossen: Boolean, val fuell: Int?, val rand: Int? = null, val randBreite: Float = 0.8f, val gestrichelt: Boolean = false,
) : SeitenBefehl {
    override fun shiftedBy(dx: Float, dy: Float) = SeitenPfad(punkte.mapIndexed { i, v -> if (i % 2 == 0) v + dx else v + dy }, geschlossen, fuell, rand, randBreite, gestrichelt)
}

class SeitenKreis(val cx: Float, val cy: Float, val r: Float, val fuell: Int?, val rand: Int? = null, val randBreite: Float = 0.6f) : SeitenBefehl {
    override fun shiftedBy(dx: Float, dy: Float) = SeitenKreis(cx + dx, cy + dy, r, fuell, rand, randBreite)
}

class ExportSeite(val breite: Float, val hoehe: Float, val befehle: List<SeitenBefehl>)

// ------------------------------------------------------------ Font

// Helvetica (standard font of every PDF viewer) with its character widths in 1/1000 of the font size. The same widths
// determine wrapping, alignment and the scaling of the screen font so that PDF and image look the same.
object ExportSchrift {
    private val REGULAER = intArrayOf(
        278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
        1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
        333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
        556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584,
    )
    private val FETT = intArrayOf(
        278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
        556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
        975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
        667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
        333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
        611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584,
    )

    private const val MIT_AKZENT = "ÀÁÂÃÄÅàáâãäåÈÉÊËèéêëÌÍÎÏìíîïÒÓÔÕÖØòóôõöøÙÚÛÜùúûüÇçÑñÝýÿ"
    private const val OHNE_AKZENT = "AAAAAAaaaaaaEEEEeeeeIIIIiiiiOOOOOOooooooUUUUuuuuCcNnYyy"


    // Transliteration for characters outside Latin-1: Cyrillic and Greek, Latin letters with marks (Polish,
    // Turkish, Czech, Hungarian, Romanian). The app ships no font of its own that the PDF could embed;
    // characters without transliteration (for example Chinese, Japanese, Korean, Arabic) are dropped.
    private val KYRILLISCH: Map<Char, String> = parsePeerTable("\u0410A|\u0411B|\u0412V|\u0413G|\u0414D|\u0415E|\u0401E|\u0416Zh|\u0417Z|\u0418I|\u0419Y|\u041AK|\u041BL|\u041CM|\u041DN|\u041EO|\u041FP|\u0420R|\u0421S|\u0422T|\u0423U|\u0424F|\u0425Kh|\u0426Ts|\u0427Ch|\u0428Sh|\u0429Shch|\u042A'|\u042BY|\u042C'|\u042DE|\u042EYu|\u042FYa|\u0406I|\u0407Yi|\u0404Ye|\u0490G|\u0408J|\u0409Lj|\u040ANj|\u040BC|\u0402Dj|\u040FDz|\u040EU")
    private val GRIECHISCH: Map<Char, String> = parsePeerTable("\u0391A|\u0392V|\u0393G|\u0394D|\u0395E|\u0396Z|\u0397I|\u0398Th|\u0399I|\u039AK|\u039BL|\u039CM|\u039DN|\u039EX|\u039FO|\u03A0P|\u03A1R|\u03A3S|\u03A4T|\u03A5Y|\u03A6F|\u03A7Ch|\u03A8Ps|\u03A9O|\u0386A|\u0388E|\u0389I|\u038AI|\u038CO|\u038EY|\u038FO|\u03AAI|\u03ABY")
    private val LATEIN_ERWEITERT: Map<Char, String> = run {
        val t = "\u0100A\u0101a\u0102A\u0103a\u0104A\u0105a\u0106C\u0107c\u0108C\u0109c\u010AC\u010Bc\u010CC\u010Dc\u010ED\u010Fd\u0110D\u0111d\u0112E\u0113e\u0114E\u0115e\u0116E\u0117e\u0118E\u0119e\u011AE\u011Be\u011CG\u011Dg\u011EG\u011Fg\u0120G\u0121g\u0122G\u0123g\u0124H\u0125h\u0126H\u0127h\u0128I\u0129i\u012AI\u012Bi\u012CI\u012Di\u012EI\u012Fi\u0130I\u0131i\u0134J\u0135j\u0136K\u0137k\u0139L\u013Al\u013BL\u013Cl\u013DL\u013El\u013FL\u0140l\u0141L\u0142l\u0143N\u0144n\u0145N\u0146n\u0147N\u0148n\u014AN\u014Bn\u014CO\u014Do\u014EO\u014Fo\u0150O\u0151o\u0154R\u0155r\u0156R\u0157r\u0158R\u0159r\u015AS\u015Bs\u015CS\u015Ds\u015ES\u015Fs\u0160S\u0161s\u0162T\u0163t\u0164T\u0165t\u0166T\u0167t\u0168U\u0169u\u016AU\u016Bu\u016CU\u016Du\u016EU\u016Fu\u0170U\u0171u\u0172U\u0173u\u0174W\u0175w\u0176Y\u0177y\u0178Y\u0179Z\u017Az\u017BZ\u017Cz\u017DZ\u017Ez\u0218S\u0219s\u021AT\u021Bt"
        val m = HashMap<Char, String>()
        var i = 0
        while (i + 1 < t.length) { m[t[i]] = t[i + 1].toString(); i += 2 }
        m['\u0152'] = "OE"
        m['\u0153'] = "oe"
        m
    }

    private fun parsePeerTable(t: String): Map<Char, String> {
        val m = HashMap<Char, String>()
        for (e in t.split('|')) if (e.length >= 2) m[e[0]] = e.substring(1)
        return m
    }

    private fun transliterate(c: Char): String {
        LATEIN_ERWEITERT[c]?.let { return it }
        val gross = c.uppercaseChar()
        val z = KYRILLISCH[gross] ?: GRIECHISCH[gross] ?: (if (c == '\u03C2') "S" else null) ?: return ""
        return if (c.isLowerCase()) z.lowercase() else z
    }

    // replace characters that WinAnsi does not know with readable substitutes; control characters become spaces
    fun tidyUp(t: String): String {
        val sb = StringBuilder(t.length)
        for (c in t) {
            val code = c.code
            when {
                c == '\n' || c == '\t' || c == '\r' -> sb.append(' ')
                c == ' ' || c == ' ' || c == ' ' -> sb.append(' ')
                c == '−' || c == '‑' || c == '‐' -> sb.append('-')
                c == '≥' -> sb.append(">=")
                c == '≤' -> sb.append("<=")
                c == '→' -> sb.append("->")
                c == '≈' -> sb.append('~')
                c == '–' || c == '—' || c == '‘' || c == '’' || c == '„' || c == '“' || c == '”' || c == '•' || c == '…' || c == '€' -> sb.append(c)
                code < 32 -> sb.append(' ')
                code in 127..159 -> sb.append('?')
                code > 255 -> sb.append(transliterate(c))
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun singleSymbol(c: Char, fett: Boolean): Int {
        val tab = if (fett) FETT else REGULAER
        val code = c.code
        if (code in 32..126) return tab[code - 32]
        val i = MIT_AKZENT.indexOf(c)
        if (i >= 0) return tab[OHNE_AKZENT[i].code - 32]
        return when (c) {
            'ß' -> 611
            '€' -> 556
            '–' -> 556
            '—' -> 1000
            '×' -> 584
            '·' -> 278
            '°' -> 400
            '•' -> 350
            '…' -> 1000
            '‘', '’' -> 222
            '„', '“', '”' -> 333
            'Æ' -> 1000
            'æ' -> 889
            else -> 556
        }
    }

    // width of the cleaned text in points
    fun breadthOf(t: String, groesse: Float, fett: Boolean = false): Float {
        var s = 0
        for (c in t) s += singleSymbol(c, fett)
        return s * groesse / 1000f
    }

    // [0.84] units that stay with their number ("1,2 Mrd. USD" does not break between number and unit)
    private val EINHEITEN = setOf("USD", "EUR", "CHF", "GBP", "JPY", "Mrd.", "Mio.", "Bio.", "Tsd.", "Mrd", "Mio", "bn", "tn", "mn")

    // wraps at spaces; a single word stays whole even if it is wider than maxB (names are never split)
    fun wrapText(t: String, groesse: Float, fett: Boolean, maxB: Float): List<String> {
        // percent and euro signs stay with their number ("(Ausschüttung 30 %)" does not break before the "%)")
        val worte = ArrayList<String>()
        // a gap of several spaces (separator between statements) stays as a gap and sticks to the word before it
        val roh = t.split(' ')
        var luecke = 0
        val teile = ArrayList<String>()
        for (w in roh) {
            if (w.isEmpty()) { luecke++; continue }
            if (luecke > 0 && teile.isNotEmpty()) teile[teile.lastIndex] = teile.last() + " ".repeat(luecke)
            luecke = 0
            teile += w
        }
        for (w in teile) {
            val davor = worte.lastOrNull()
            val einheit = w in EINHEITEN && (davor?.last()?.isDigit() == true || davor?.substringAfterLast(' ') in EINHEITEN)
            if (davor != null && ((w.startsWith("%") || w.startsWith("€")) && davor.last().isDigit() || einheit)) worte[worte.lastIndex] = "$davor $w" else worte += w
        }
        if (worte.isEmpty()) return emptyList()
        val zeilen = ArrayList<String>()
        var z = ""
        for ((i, w) in worte.withIndex()) {
            // [0.84] if a parenthesis does not fit on the line but fits entirely on its own, it starts the new line (request 29.11.)
            if (z.isNotEmpty() && w.startsWith("(")) {
                val gruppe = parenthesisGroup(worte, i)
                if (gruppe != null && breadthOf("$z $gruppe", groesse, fett) > maxB && breadthOf(gruppe, groesse, fett) <= maxB) { zeilen += z.trimEnd(); z = "" }
            }
            val probe = if (z.isEmpty()) w else "$z $w"
            if (z.isEmpty() || breadthOf(probe, groesse, fett) <= maxB) z = probe
            else { zeilen += z.trimEnd(); z = w }
        }
        if (z.isNotEmpty()) zeilen += z.trimEnd()
        return zeilen
    }

    // the words from start to the closing parenthesis (with a punctuation mark after it), null without closing parenthesis
    fun parenthesisGroup(worte: List<String>, start: Int): String? {
        var tiefe = 0
        for (j in start until worte.size) {
            for (c in worte[j]) { if (c == '(') tiefe++ else if (c == ')') tiefe-- }
            if (tiefe <= 0) return worte.subList(start, j + 1).joinToString(" ")
        }
        return null
    }
}

// ------------------------------------------------------------ Numbers and date

object ExportFormat {
    private val MONATE_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun numberFrom(v: Double, nk: Int, de: Boolean): String {
        if (v.isNaN() || v.isInfinite()) return "–"
        var f = 1L
        repeat(nk) { f *= 10L }
        val r = (abs(v) * f).roundToLong()
        val ganz = (r / f).toString()
        val rest = r % f
        val sb = StringBuilder()
        for (i in ganz.indices) {
            if (i > 0 && (ganz.length - i) % 3 == 0) sb.append(if (de) '.' else ',')
            sb.append(ganz[i])
        }
        if (nk > 0) sb.append(if (de) ',' else '.').append(rest.toString().padStart(nk, '0'))
        return (if (r != 0L && v < 0) "-" else "") + sb
    }

    // the plus is shown only if the rounded text is not zero (otherwise "+0,0" next to "0,0" for a small minus)
    fun signedText(v: Double, nk: Int, de: Boolean): String {
        val t = numberFrom(v, nk, de)
        return (if (v > 0 && t.any { it in '1'..'9' }) "+" else "") + t
    }

    fun percentOf(v: Double, nk: Int, de: Boolean, vorzeichen: Boolean = false): String =
        (if (vorzeichen) signedText(v, nk, de) else numberFrom(v, nk, de)) + (if (de) " %" else "%")

    // percent with one decimal place, whole values without (one rounding for margin and thresholds)
    fun smartPercent(v: Double, de: Boolean, vorzeichen: Boolean = false): String = percentOf(v, if (abs(v - kotlin.math.round(v)) < 0.05) 0 else 1, de, vorzeichen)

    fun smartShare(v: Double, de: Boolean, vorzeichen: Boolean = false): String = smartPercent(v * 100.0, de, vorzeichen)

    // fraction (0.12) as percent
    fun shareOf(v: Double, nk: Int, de: Boolean, vorzeichen: Boolean = false): String = percentOf(v * 100.0, nk, de, vorzeichen)

    fun compacted(v: Double, de: Boolean): String {
        val a = abs(v)
        return when {
            a >= 1e12 -> numberFrom(v / 1e12, 2, de) + if (de) " Bio." else " T"
            a >= 1e9 -> numberFrom(v / 1e9, 2, de) + if (de) " Mrd." else " B"
            a >= 1e6 -> numberFrom(v / 1e6, 2, de) + if (de) " Mio." else " M"
            a >= 1e4 -> numberFrom(v / 1e3, 1, de) + if (de) " Tsd." else " K"
            else -> numberFrom(v, 0, de)
        }
    }

    // price with as many decimal places as the amount needs
    fun priceFor(v: Double, de: Boolean): String = numberFrom(v, if (abs(v) >= 1000.0) 0 else if (abs(v) >= 1.0) 2 else 4, de)

    // day since 1970 as year, month, day
    private fun civilDate(tage: Long): Triple<Int, Int, Int> {
        val z = tage + 719468L
        val era = z.floorDiv(146097L)
        val doe = z - era * 146097L
        val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = (doy - (153L * mp + 2L) / 5L + 1L).toInt()
        val m = (if (mp < 10L) mp + 3L else mp - 9L).toInt()
        val y = (yoe + era * 400L + if (m <= 2) 1L else 0L).toInt()
        return Triple(y, m, d)
    }

    fun dateOf(ms: Long, de: Boolean, zone: java.time.ZoneId = java.time.ZoneOffset.UTC): String =
        dayOf(java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay(), de)

    fun dayOf(tage: Long, de: Boolean): String {
        val (y, m, d) = civilDate(tage)
        return if (de) "${d.toString().padStart(2, '0')}.${m.toString().padStart(2, '0')}.$y" else "$d ${MONATE_EN[m - 1]} $y"
    }

    // YYYY-MM-DD into the display; unreadable input stays as it is
    fun iso(t: String, de: Boolean): String {
        if (t.length < 10 || t[4] != '-' || t[7] != '-') return t
        val y = t.substring(0, 4).toIntOrNull() ?: return t
        val m = t.substring(5, 7).toIntOrNull() ?: return t
        val d = t.substring(8, 10).toIntOrNull() ?: return t
        if (m !in 1..12) return t
        return if (de) "${d.toString().padStart(2, '0')}.${m.toString().padStart(2, '0')}.$y" else "$d ${MONATE_EN[m - 1]} $y"
    }
}

// ------------------------------------------------------------ PDF

// Writes the pages as PDF 1.4: standard font Helvetica (WinAnsi), vector commands, no compression. Every character of the
// output is in the range 0 to 255, so the character count equals the byte count and the cross-references are correct.
object ExportPdf {

    private fun fixedDecimals(v: Double, nk: Int): String {
        var f = 1L
        repeat(nk) { f *= 10L }
        val r = (v * f).roundToLong()
        val a = abs(r)
        val sb = StringBuilder()
        if (r < 0) sb.append('-')
        sb.append(a / f)
        if (nk > 0 && a % f != 0L) sb.append('.').append((a % f).toString().padStart(nk, '0').trimEnd('0'))
        return sb.toString()
    }

    private fun n(v: Float): String = fixedDecimals(v.toDouble(), 2)

    private fun colorFor(c: Int): String =
        fixedDecimals(((c shr 16) and 255) / 255.0, 3) + " " + fixedDecimals(((c shr 8) and 255) / 255.0, 3) + " " + fixedDecimals((c and 255) / 255.0, 3)

    // WinAnsi byte of a cleaned character
    internal fun winAnsi(c: Char): Char = when (c) {
        '€' -> '\u0080'
        '„' -> '\u0084'
        '…' -> '\u0085'
        '‘' -> '\u0091'
        '’' -> '\u0092'
        '“' -> '\u0093'
        '”' -> '\u0094'
        '•' -> '\u0095'
        '–' -> '\u0096'
        '—' -> '\u0097'
        else -> if (c.code in 0..255) c else '?'
    }

    private fun text(t: String): String {
        val sb = StringBuilder("(")
        for (c in t) {
            val w = winAnsi(c)
            if (w == '(' || w == ')' || w == '\\') sb.append('\\')
            sb.append(w)
        }
        return sb.append(')').toString()
    }

    private const val K = 0.5523f

    private fun contentOf(s: ExportSeite): String {
        val h = s.hoehe
        val sb = StringBuilder()
        fun py(y: Float) = h - y
        // colors and stroke come before the path, after that only the paint command
        fun widgetStyle(fuell: Int?, rand: Int?, breite: Float, gestrichelt: Boolean = false) {
            if (fuell != null) sb.append(colorFor(fuell)).append(" rg\n")
            if (rand != null) {
                sb.append(colorFor(rand)).append(" RG\n").append(n(breite)).append(" w\n")
                sb.append(if (gestrichelt) "[3 2] 0 d\n" else "[] 0 d\n")
            }
        }
        fun paintShape(fuell: Int?, rand: Int?) {
            sb.append(if (fuell != null && rand != null) "B\n" else if (fuell != null) "f\n" else if (rand != null) "S\n" else "n\n")
        }
        for (b in s.befehle) {
            when (b) {
                is SeitenRechteck -> {
                    val x = b.x; val w = b.b; val yb = py(b.y + b.h); val r = b.radius.coerceAtMost(minOf(b.b, b.h) / 2f)
                    widgetStyle(b.fuell, b.rand, b.randBreite)
                    if (r <= 0.01f) sb.append(n(x)).append(' ').append(n(yb)).append(' ').append(n(w)).append(' ').append(n(b.h)).append(" re\n")
                    else {
                        val k = K * r
                        val oben = yb + b.h
                        sb.append(n(x + r)).append(' ').append(n(yb)).append(" m\n")
                        sb.append(n(x + w - r)).append(' ').append(n(yb)).append(" l\n")
                        sb.append(n(x + w - r + k)).append(' ').append(n(yb)).append(' ').append(n(x + w)).append(' ').append(n(yb + r - k)).append(' ').append(n(x + w)).append(' ').append(n(yb + r)).append(" c\n")
                        sb.append(n(x + w)).append(' ').append(n(oben - r)).append(" l\n")
                        sb.append(n(x + w)).append(' ').append(n(oben - r + k)).append(' ').append(n(x + w - r + k)).append(' ').append(n(oben)).append(' ').append(n(x + w - r)).append(' ').append(n(oben)).append(" c\n")
                        sb.append(n(x + r)).append(' ').append(n(oben)).append(" l\n")
                        sb.append(n(x + r - k)).append(' ').append(n(oben)).append(' ').append(n(x)).append(' ').append(n(oben - r + k)).append(' ').append(n(x)).append(' ').append(n(oben - r)).append(" c\n")
                        sb.append(n(x)).append(' ').append(n(yb + r)).append(" l\n")
                        sb.append(n(x)).append(' ').append(n(yb + r - k)).append(' ').append(n(x + r - k)).append(' ').append(n(yb)).append(' ').append(n(x + r)).append(' ').append(n(yb)).append(" c\nh\n")
                    }
                    paintShape(b.fuell, b.rand)
                }
                is SeitenLinie -> {
                    sb.append(colorFor(b.farbe)).append(" RG\n").append(n(b.breite)).append(" w\n")
                    sb.append(if (b.gestrichelt) "[3 2] 0 d\n" else "[] 0 d\n")
                    sb.append(n(b.x1)).append(' ').append(n(py(b.y1))).append(" m\n").append(n(b.x2)).append(' ').append(n(py(b.y2))).append(" l\nS\n")
                }
                is SeitenText -> {
                    if (b.text.isEmpty()) continue
                    val breite = ExportSchrift.breadthOf(b.text, b.groesse, b.fett)
                    val x = when (b.aus) { SeitenAusrichtung.LINKS -> b.x; SeitenAusrichtung.MITTE -> b.x - breite / 2f; SeitenAusrichtung.RECHTS -> b.x - breite }
                    sb.append(colorFor(b.farbe)).append(" rg\nBT\n/").append(if (b.fett) "F2 " else "F1 ").append(n(b.groesse)).append(" Tf\n")
                    sb.append(n(x)).append(' ').append(n(py(b.y))).append(" Td\n").append(text(b.text)).append(" Tj\nET\n")
                }
                is SeitenPfad -> {
                    if (b.punkte.size < 4) continue
                    widgetStyle(b.fuell, b.rand, b.randBreite, b.gestrichelt)
                    var i = 0
                    while (i + 1 < b.punkte.size) {
                        sb.append(n(b.punkte[i])).append(' ').append(n(py(b.punkte[i + 1]))).append(if (i == 0) " m\n" else " l\n")
                        i += 2
                    }
                    if (b.geschlossen) sb.append("h\n")
                    paintShape(b.fuell, b.rand)
                }
                is SeitenKreis -> {
                    val r = b.r; val k = K * r; val cx = b.cx; val cy = py(b.cy)
                    widgetStyle(b.fuell, b.rand, b.randBreite)
                    sb.append(n(cx + r)).append(' ').append(n(cy)).append(" m\n")
                    sb.append(n(cx + r)).append(' ').append(n(cy + k)).append(' ').append(n(cx + k)).append(' ').append(n(cy + r)).append(' ').append(n(cx)).append(' ').append(n(cy + r)).append(" c\n")
                    sb.append(n(cx - k)).append(' ').append(n(cy + r)).append(' ').append(n(cx - r)).append(' ').append(n(cy + k)).append(' ').append(n(cx - r)).append(' ').append(n(cy)).append(" c\n")
                    sb.append(n(cx - r)).append(' ').append(n(cy - k)).append(' ').append(n(cx - k)).append(' ').append(n(cy - r)).append(' ').append(n(cx)).append(' ').append(n(cy - r)).append(" c\n")
                    sb.append(n(cx + k)).append(' ').append(n(cy - r)).append(' ').append(n(cx + r)).append(' ').append(n(cy - k)).append(' ').append(n(cx + r)).append(' ').append(n(cy)).append(" c\nh\n")
                    paintShape(b.fuell, b.rand)
                }
            }
        }
        return sb.toString()
    }

    fun writeOut(seiten: List<ExportSeite>, titel: String): ByteArray {
        val aus = StringBuilder()
        val versatz = ArrayList<Int>()
        fun asObject(koerper: String) {
            versatz += aus.length
            aus.append(versatz.size).append(" 0 obj\n").append(koerper).append("\nendobj\n")
        }
        aus.append("%PDF-1.4\n%âãÏÓ\n")
        val erste = 6
        val kinder = seiten.indices.joinToString(" ") { "${erste + 2 * it} 0 R" }
        asObject("<< /Type /Catalog /Pages 2 0 R >>")
        asObject("<< /Type /Pages /Kids [$kinder] /Count ${seiten.size} >>")
        asObject("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        asObject("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        asObject("<< /Title ${text(ExportSchrift.tidyUp(titel))} /Producer (Tryfolio) >>")
        for ((i, s) in seiten.withIndex()) {
            val c = erste + 2 * i + 1
            asObject(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(s.breite)} ${n(s.hoehe)}] " +
                    "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $c 0 R >>",
            )
            val strom = contentOf(s)
            asObject("<< /Length ${strom.length} >>\nstream\n$strom\nendstream")
        }
        val xref = aus.length
        aus.append("xref\n0 ").append(versatz.size + 1).append("\n0000000000 65535 f \n")
        for (o in versatz) aus.append(o.toString().padStart(10, '0')).append(" 00000 n \n")
        aus.append("trailer\n<< /Size ").append(versatz.size + 1).append(" /Root 1 0 R /Info 5 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n")
        val bytes = ByteArray(aus.length)
        for (i in 0 until aus.length) bytes[i] = aus[i].code.toByte()
        return bytes
    }

    // page count of a generated PDF (for tests and checks)
    fun countPdfPages(pdf: ByteArray): Int {
        val t = StringBuilder()
        for (b in pdf) t.append((b.toInt() and 255).toChar())
        return Regex("/Type /Page /Parent").findAllSparingly(t).count()
    }

    internal fun maxCharCode(s: ExportSeite): Int {
        var m = 0
        for (b in s.befehle) if (b is SeitenText) for (c in b.text) m = max(m, winAnsi(c).code)
        return m
    }
}
