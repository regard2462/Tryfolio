package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

// Seiten fuer den Export einer Aktie (Kurzuebersicht als Bild oder PDF, Bericht als PDF). Gezeichnet wird einmal mit
// einfachen Befehlen (Rechteck, Linie, Text, Pfad, Kreis) in Punkten (A4 hoch: 595 x 842, Ursprung oben links). Daraus
// entstehen das PDF (ExportPdf, ohne Bibliothek, reine Kotlin-Rechnung fuer alle Plattformen) und das Bild (je Plattform
// in plattform/Seitenausgabe.kt aus denselben Befehlen). Farben sind RGB als 0xRRGGBB.

sealed interface SeitenBefehl {
    fun verschoben(dx: Float, dy: Float): SeitenBefehl
}

class SeitenRechteck(
    val x: Float, val y: Float, val b: Float, val h: Float, val fuell: Int?, val rand: Int? = null, val randBreite: Float = 0.6f, val radius: Float = 0f,
) : SeitenBefehl {
    override fun verschoben(dx: Float, dy: Float) = SeitenRechteck(x + dx, y + dy, b, h, fuell, rand, randBreite, radius)
}

class SeitenLinie(
    val x1: Float, val y1: Float, val x2: Float, val y2: Float, val farbe: Int, val breite: Float = 0.6f, val gestrichelt: Boolean = false,
) : SeitenBefehl {
    override fun verschoben(dx: Float, dy: Float) = SeitenLinie(x1 + dx, y1 + dy, x2 + dx, y2 + dy, farbe, breite, gestrichelt)
}

enum class SeitenAusrichtung { LINKS, MITTE, RECHTS }

// y ist die Grundlinie; x der linke Rand, die Mitte oder der rechte Rand je nach Ausrichtung. Der Text ist schon bereinigt
// (ExportSchrift.bereinigen).
class SeitenText(
    val x: Float, val y: Float, val text: String, val groesse: Float, val fett: Boolean, val farbe: Int, val aus: SeitenAusrichtung = SeitenAusrichtung.LINKS,
) : SeitenBefehl {
    override fun verschoben(dx: Float, dy: Float) = SeitenText(x + dx, y + dy, text, groesse, fett, farbe, aus)
}

// punkte: x und y abwechselnd
class SeitenPfad(
    val punkte: List<Float>, val geschlossen: Boolean, val fuell: Int?, val rand: Int? = null, val randBreite: Float = 0.8f, val gestrichelt: Boolean = false,
) : SeitenBefehl {
    override fun verschoben(dx: Float, dy: Float) = SeitenPfad(punkte.mapIndexed { i, v -> if (i % 2 == 0) v + dx else v + dy }, geschlossen, fuell, rand, randBreite, gestrichelt)
}

class SeitenKreis(val cx: Float, val cy: Float, val r: Float, val fuell: Int?, val rand: Int? = null, val randBreite: Float = 0.6f) : SeitenBefehl {
    override fun verschoben(dx: Float, dy: Float) = SeitenKreis(cx + dx, cy + dy, r, fuell, rand, randBreite)
}

class ExportSeite(val breite: Float, val hoehe: Float, val befehle: List<SeitenBefehl>)

// ------------------------------------------------------------ Schrift

// Helvetica (Standardschrift jedes PDF-Betrachters) mit ihren Zeichenbreiten in 1/1000 der Schriftgroesse. Dieselben Breiten
// bestimmen den Umbruch, die Ausrichtung und die Skalierung der Bildschrift, damit PDF und Bild gleich aussehen.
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


    // Umschrift fuer Zeichen ausserhalb von Latin-1: Kyrillisch und Griechisch, lateinische Buchstaben mit Zeichen (Polnisch,
    // Tuerkisch, Tschechisch, Ungarisch, Rumaenisch). Die App bringt keine eigene Schrift mit, die das PDF einbetten koennte;
    // Zeichen ohne Umschrift (zum Beispiel Chinesisch, Japanisch, Koreanisch, Arabisch) entfallen.
    private val KYRILLISCH: Map<Char, String> = tabelleLesen("\u0410A|\u0411B|\u0412V|\u0413G|\u0414D|\u0415E|\u0401E|\u0416Zh|\u0417Z|\u0418I|\u0419Y|\u041AK|\u041BL|\u041CM|\u041DN|\u041EO|\u041FP|\u0420R|\u0421S|\u0422T|\u0423U|\u0424F|\u0425Kh|\u0426Ts|\u0427Ch|\u0428Sh|\u0429Shch|\u042A'|\u042BY|\u042C'|\u042DE|\u042EYu|\u042FYa|\u0406I|\u0407Yi|\u0404Ye|\u0490G|\u0408J|\u0409Lj|\u040ANj|\u040BC|\u0402Dj|\u040FDz|\u040EU")
    private val GRIECHISCH: Map<Char, String> = tabelleLesen("\u0391A|\u0392V|\u0393G|\u0394D|\u0395E|\u0396Z|\u0397I|\u0398Th|\u0399I|\u039AK|\u039BL|\u039CM|\u039DN|\u039EX|\u039FO|\u03A0P|\u03A1R|\u03A3S|\u03A4T|\u03A5Y|\u03A6F|\u03A7Ch|\u03A8Ps|\u03A9O|\u0386A|\u0388E|\u0389I|\u038AI|\u038CO|\u038EY|\u038FO|\u03AAI|\u03ABY")
    private val LATEIN_ERWEITERT: Map<Char, String> = run {
        val t = "\u0100A\u0101a\u0102A\u0103a\u0104A\u0105a\u0106C\u0107c\u0108C\u0109c\u010AC\u010Bc\u010CC\u010Dc\u010ED\u010Fd\u0110D\u0111d\u0112E\u0113e\u0114E\u0115e\u0116E\u0117e\u0118E\u0119e\u011AE\u011Be\u011CG\u011Dg\u011EG\u011Fg\u0120G\u0121g\u0122G\u0123g\u0124H\u0125h\u0126H\u0127h\u0128I\u0129i\u012AI\u012Bi\u012CI\u012Di\u012EI\u012Fi\u0130I\u0131i\u0134J\u0135j\u0136K\u0137k\u0139L\u013Al\u013BL\u013Cl\u013DL\u013El\u013FL\u0140l\u0141L\u0142l\u0143N\u0144n\u0145N\u0146n\u0147N\u0148n\u014AN\u014Bn\u014CO\u014Do\u014EO\u014Fo\u0150O\u0151o\u0154R\u0155r\u0156R\u0157r\u0158R\u0159r\u015AS\u015Bs\u015CS\u015Ds\u015ES\u015Fs\u0160S\u0161s\u0162T\u0163t\u0164T\u0165t\u0166T\u0167t\u0168U\u0169u\u016AU\u016Bu\u016CU\u016Du\u016EU\u016Fu\u0170U\u0171u\u0172U\u0173u\u0174W\u0175w\u0176Y\u0177y\u0178Y\u0179Z\u017Az\u017BZ\u017Cz\u017DZ\u017Ez\u0218S\u0219s\u021AT\u021Bt"
        val m = HashMap<Char, String>()
        var i = 0
        while (i + 1 < t.length) { m[t[i]] = t[i + 1].toString(); i += 2 }
        m['\u0152'] = "OE"
        m['\u0153'] = "oe"
        m
    }

    private fun tabelleLesen(t: String): Map<Char, String> {
        val m = HashMap<Char, String>()
        for (e in t.split('|')) if (e.length >= 2) m[e[0]] = e.substring(1)
        return m
    }

    private fun umschrift(c: Char): String {
        LATEIN_ERWEITERT[c]?.let { return it }
        val gross = c.uppercaseChar()
        val z = KYRILLISCH[gross] ?: GRIECHISCH[gross] ?: (if (c == '\u03C2') "S" else null) ?: return ""
        return if (c.isLowerCase()) z.lowercase() else z
    }

    // Zeichen, die WinAnsi nicht kennt, durch lesbare Ersatzzeichen ersetzen; Steuerzeichen werden Leerzeichen
    fun bereinigen(t: String): String {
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
                code > 255 -> sb.append(umschrift(c))
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun einzel(c: Char, fett: Boolean): Int {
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

    // Breite des bereinigten Textes in Punkten
    fun breite(t: String, groesse: Float, fett: Boolean = false): Float {
        var s = 0
        for (c in t) s += einzel(c, fett)
        return s * groesse / 1000f
    }

    // [0.84] Einheiten, die bei ihrer Zahl bleiben ("1,2 Mrd. USD" bricht nicht zwischen Zahl und Einheit)
    private val EINHEITEN = setOf("USD", "EUR", "CHF", "GBP", "JPY", "Mrd.", "Mio.", "Bio.", "Tsd.", "Mrd", "Mio", "bn", "tn", "mn")

    // Bricht an Leerzeichen um; ein einzelnes Wort bleibt ganz, auch wenn es breiter ist als maxB (Namen werden nie getrennt)
    fun umbrechen(t: String, groesse: Float, fett: Boolean, maxB: Float): List<String> {
        // Prozent- und Euro-Zeichen bleiben bei ihrer Zahl ("(Ausschüttung 30 %)" bricht nicht vor dem "%)")
        val worte = ArrayList<String>()
        // Eine Luecke aus mehreren Leerzeichen (Trenner zwischen Angaben) bleibt als Luecke stehen und haengt am Wort davor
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
            // [0.84] Passt eine Klammer nicht in die Zeile, aber ganz in eine eigene, beginnt sie die neue Zeile (Wunsch 29.11.)
            if (z.isNotEmpty() && w.startsWith("(")) {
                val gruppe = klammerGruppe(worte, i)
                if (gruppe != null && breite("$z $gruppe", groesse, fett) > maxB && breite(gruppe, groesse, fett) <= maxB) { zeilen += z.trimEnd(); z = "" }
            }
            val probe = if (z.isEmpty()) w else "$z $w"
            if (z.isEmpty() || breite(probe, groesse, fett) <= maxB) z = probe
            else { zeilen += z.trimEnd(); z = w }
        }
        if (z.isNotEmpty()) zeilen += z.trimEnd()
        return zeilen
    }

    // Die Worte ab start bis zur schliessenden Klammer (mit einem Satzzeichen dahinter), null ohne schliessende Klammer
    fun klammerGruppe(worte: List<String>, start: Int): String? {
        var tiefe = 0
        for (j in start until worte.size) {
            for (c in worte[j]) { if (c == '(') tiefe++ else if (c == ')') tiefe-- }
            if (tiefe <= 0) return worte.subList(start, j + 1).joinToString(" ")
        }
        return null
    }
}

// ------------------------------------------------------------ Zahlen und Datum

object ExportFormat {
    private val MONATE_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    fun zahl(v: Double, nk: Int, de: Boolean): String {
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

    // Das Plus steht nur, wenn der gerundete Text nicht null ist (sonst "+0,0" neben "0,0" fuer ein kleines Minus)
    fun mitVorzeichen(v: Double, nk: Int, de: Boolean): String {
        val t = zahl(v, nk, de)
        return (if (v > 0 && t.any { it in '1'..'9' }) "+" else "") + t
    }

    fun prozent(v: Double, nk: Int, de: Boolean, vorzeichen: Boolean = false): String =
        (if (vorzeichen) mitVorzeichen(v, nk, de) else zahl(v, nk, de)) + (if (de) " %" else "%")

    // Prozent mit einer Nachkommastelle, ganze Werte ohne (eine Rundung fuer Marge und Schwellen)
    fun prozentKlug(v: Double, de: Boolean, vorzeichen: Boolean = false): String = prozent(v, if (abs(v - kotlin.math.round(v)) < 0.05) 0 else 1, de, vorzeichen)

    fun anteilKlug(v: Double, de: Boolean, vorzeichen: Boolean = false): String = prozentKlug(v * 100.0, de, vorzeichen)

    // Anteil (0,12) als Prozent
    fun anteil(v: Double, nk: Int, de: Boolean, vorzeichen: Boolean = false): String = prozent(v * 100.0, nk, de, vorzeichen)

    fun kompakt(v: Double, de: Boolean): String {
        val a = abs(v)
        return when {
            a >= 1e12 -> zahl(v / 1e12, 2, de) + if (de) " Bio." else " T"
            a >= 1e9 -> zahl(v / 1e9, 2, de) + if (de) " Mrd." else " B"
            a >= 1e6 -> zahl(v / 1e6, 2, de) + if (de) " Mio." else " M"
            a >= 1e4 -> zahl(v / 1e3, 1, de) + if (de) " Tsd." else " K"
            else -> zahl(v, 0, de)
        }
    }

    // Kurs mit so vielen Nachkommastellen, wie der Betrag es braucht
    fun preis(v: Double, de: Boolean): String = zahl(v, if (abs(v) >= 1000.0) 0 else if (abs(v) >= 1.0) 2 else 4, de)

    // Tag seit 1970 als Jahr, Monat, Tag
    private fun ziviltag(tage: Long): Triple<Int, Int, Int> {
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

    fun datum(ms: Long, de: Boolean, zone: java.time.ZoneId = java.time.ZoneOffset.UTC): String =
        tag(java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toEpochDay(), de)

    fun tag(tage: Long, de: Boolean): String {
        val (y, m, d) = ziviltag(tage)
        return if (de) "${d.toString().padStart(2, '0')}.${m.toString().padStart(2, '0')}.$y" else "$d ${MONATE_EN[m - 1]} $y"
    }

    // JJJJ-MM-TT in die Anzeige; unlesbares bleibt stehen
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

// Schreibt die Seiten als PDF 1.4: Standardschrift Helvetica (WinAnsi), Vektorbefehle, keine Kompression. Jedes Zeichen der
// Ausgabe liegt im Bereich 0 bis 255, so entspricht die Zeichenzahl der Bytezahl und die Querverweise stimmen.
object ExportPdf {

    private fun dez(v: Double, nk: Int): String {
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

    private fun n(v: Float): String = dez(v.toDouble(), 2)

    private fun farbe(c: Int): String =
        dez(((c shr 16) and 255) / 255.0, 3) + " " + dez(((c shr 8) and 255) / 255.0, 3) + " " + dez((c and 255) / 255.0, 3)

    // WinAnsi-Byte eines bereinigten Zeichens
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

    private fun inhalt(s: ExportSeite): String {
        val h = s.hoehe
        val sb = StringBuilder()
        fun py(y: Float) = h - y
        // Farben und Strich stehen vor dem Pfad, danach nur noch der Malbefehl
        fun stil(fuell: Int?, rand: Int?, breite: Float, gestrichelt: Boolean = false) {
            if (fuell != null) sb.append(farbe(fuell)).append(" rg\n")
            if (rand != null) {
                sb.append(farbe(rand)).append(" RG\n").append(n(breite)).append(" w\n")
                sb.append(if (gestrichelt) "[3 2] 0 d\n" else "[] 0 d\n")
            }
        }
        fun malen(fuell: Int?, rand: Int?) {
            sb.append(if (fuell != null && rand != null) "B\n" else if (fuell != null) "f\n" else if (rand != null) "S\n" else "n\n")
        }
        for (b in s.befehle) {
            when (b) {
                is SeitenRechteck -> {
                    val x = b.x; val w = b.b; val yb = py(b.y + b.h); val r = b.radius.coerceAtMost(minOf(b.b, b.h) / 2f)
                    stil(b.fuell, b.rand, b.randBreite)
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
                    malen(b.fuell, b.rand)
                }
                is SeitenLinie -> {
                    sb.append(farbe(b.farbe)).append(" RG\n").append(n(b.breite)).append(" w\n")
                    sb.append(if (b.gestrichelt) "[3 2] 0 d\n" else "[] 0 d\n")
                    sb.append(n(b.x1)).append(' ').append(n(py(b.y1))).append(" m\n").append(n(b.x2)).append(' ').append(n(py(b.y2))).append(" l\nS\n")
                }
                is SeitenText -> {
                    if (b.text.isEmpty()) continue
                    val breite = ExportSchrift.breite(b.text, b.groesse, b.fett)
                    val x = when (b.aus) { SeitenAusrichtung.LINKS -> b.x; SeitenAusrichtung.MITTE -> b.x - breite / 2f; SeitenAusrichtung.RECHTS -> b.x - breite }
                    sb.append(farbe(b.farbe)).append(" rg\nBT\n/").append(if (b.fett) "F2 " else "F1 ").append(n(b.groesse)).append(" Tf\n")
                    sb.append(n(x)).append(' ').append(n(py(b.y))).append(" Td\n").append(text(b.text)).append(" Tj\nET\n")
                }
                is SeitenPfad -> {
                    if (b.punkte.size < 4) continue
                    stil(b.fuell, b.rand, b.randBreite, b.gestrichelt)
                    var i = 0
                    while (i + 1 < b.punkte.size) {
                        sb.append(n(b.punkte[i])).append(' ').append(n(py(b.punkte[i + 1]))).append(if (i == 0) " m\n" else " l\n")
                        i += 2
                    }
                    if (b.geschlossen) sb.append("h\n")
                    malen(b.fuell, b.rand)
                }
                is SeitenKreis -> {
                    val r = b.r; val k = K * r; val cx = b.cx; val cy = py(b.cy)
                    stil(b.fuell, b.rand, b.randBreite)
                    sb.append(n(cx + r)).append(' ').append(n(cy)).append(" m\n")
                    sb.append(n(cx + r)).append(' ').append(n(cy + k)).append(' ').append(n(cx + k)).append(' ').append(n(cy + r)).append(' ').append(n(cx)).append(' ').append(n(cy + r)).append(" c\n")
                    sb.append(n(cx - k)).append(' ').append(n(cy + r)).append(' ').append(n(cx - r)).append(' ').append(n(cy + k)).append(' ').append(n(cx - r)).append(' ').append(n(cy)).append(" c\n")
                    sb.append(n(cx - r)).append(' ').append(n(cy - k)).append(' ').append(n(cx - k)).append(' ').append(n(cy - r)).append(' ').append(n(cx)).append(' ').append(n(cy - r)).append(" c\n")
                    sb.append(n(cx + k)).append(' ').append(n(cy - r)).append(' ').append(n(cx + r)).append(' ').append(n(cy - k)).append(' ').append(n(cx + r)).append(' ').append(n(cy)).append(" c\nh\n")
                    malen(b.fuell, b.rand)
                }
            }
        }
        return sb.toString()
    }

    fun schreiben(seiten: List<ExportSeite>, titel: String): ByteArray {
        val aus = StringBuilder()
        val versatz = ArrayList<Int>()
        fun objekt(koerper: String) {
            versatz += aus.length
            aus.append(versatz.size).append(" 0 obj\n").append(koerper).append("\nendobj\n")
        }
        aus.append("%PDF-1.4\n%âãÏÓ\n")
        val erste = 6
        val kinder = seiten.indices.joinToString(" ") { "${erste + 2 * it} 0 R" }
        objekt("<< /Type /Catalog /Pages 2 0 R >>")
        objekt("<< /Type /Pages /Kids [$kinder] /Count ${seiten.size} >>")
        objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        objekt("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>")
        objekt("<< /Title ${text(ExportSchrift.bereinigen(titel))} /Producer (Tryfolio) >>")
        for ((i, s) in seiten.withIndex()) {
            val c = erste + 2 * i + 1
            objekt(
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(s.breite)} ${n(s.hoehe)}] " +
                    "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $c 0 R >>",
            )
            val strom = inhalt(s)
            objekt("<< /Length ${strom.length} >>\nstream\n$strom\nendstream")
        }
        val xref = aus.length
        aus.append("xref\n0 ").append(versatz.size + 1).append("\n0000000000 65535 f \n")
        for (o in versatz) aus.append(o.toString().padStart(10, '0')).append(" 00000 n \n")
        aus.append("trailer\n<< /Size ").append(versatz.size + 1).append(" /Root 1 0 R /Info 5 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n")
        val bytes = ByteArray(aus.length)
        for (i in 0 until aus.length) bytes[i] = aus[i].code.toByte()
        return bytes
    }

    // Seitenzahl eines erzeugten PDF (fuer Tests und Pruefungen)
    fun seitenZahl(pdf: ByteArray): Int {
        val t = StringBuilder()
        for (b in pdf) t.append((b.toInt() and 255).toChar())
        return Regex("/Type /Page /Parent").findAllSparsam(t).count()
    }

    internal fun maxZeichenCode(s: ExportSeite): Int {
        var m = 0
        for (b in s.befehle) if (b is SeitenText) for (c in b.text) m = max(m, winAnsi(c).code)
        return m
    }
}
