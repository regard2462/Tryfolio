package app.tryfolio.engine

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.roundToInt

// Labelling and colours of the heatmap tiles; same rules in the app and in the widget.
object HeatmapBeschriftung {
    // From this change (percent) on a tile is fully coloured, per heatmap time range (as in
    // Branchentrends.ZEITRAEUME): 3 % on a day, 30 % over a year.
    val VOLL_PROZENT: List<Double> = listOf(3.0, 6.0, 10.0, 15.0, 20.0, 30.0)

    // What is shown in a tile.
    enum class Stufe { NICHTS, KUERZEL, KUERZEL_PROZENT, NAME_PROZENT }

    // Dimensions of a set text in pixels.
    data class Text(val breite: Float, val hoehe: Float)

    // kuerzelGross stands above the percentage, kuerzelKlein alone in small tiles; prozent: the versions of the
    // percentage, preferred first (two, then one decimal place); name: the full name wrapped to at most
    // three lines (null if it does not fit completely that way), nameWort: width of its widest word. The reference widths
    // are those of a usual symbol with four letters (BEZUG_KUERZEL) in large and small font and of the
    // usual percentage in the font of the percentage line; a tile with shorter text nevertheless
    // needs as much space as they do, so that tiles of equal size are labelled the same way.
    data class Masse(
        val kuerzelGross: Text,
        val kuerzelKlein: Text,
        val prozent: List<Text>,
        val name: Text? = null,
        val nameWort: Float = 0f,
        val bezugGross: Float = 0f,
        val bezugKlein: Float = 0f,
        val bezugProzent: Float = 0f,
    )

    // A symbol of usual length; the percentage of usual length is the preferred version with sign (Fmt.signedPct
    // with two places), both measured as the reference for labelling.
    const val BEZUG_KUERZEL = "AMZN"

    // prozent = index into Masse.prozent, -1 without a percentage.
    data class Wahl(val stufe: Stufe, val prozent: Int = -1)

    // Symbol without exchange suffix: SAP.DE becomes SAP, BTC-EUR becomes BTC.
    fun tickerOf(symbol: String): String = symbol.substringBefore('.').substringBefore('-').ifBlank { symbol }

    // Exchange symbols consisting only of digits (Korea 000660.KS, Japan 7203.T, Hong Kong 0700.HK, Taiwan 2330.TW,
    // China 600519.SS) say nothing; there the name is shown.
    // This includes the new Japanese symbols of three digits and one letter (285A.T).
    fun isDigitsOnly(symbol: String): Boolean = tickerOf(symbol).let { k ->
        k.isNotEmpty() && (k.all { c -> c in '0'..'9' } || (k.length == 4 && k.take(3).all { c -> c in '0'..'9' } && k[3] in 'A'..'Z'))
    }

    // Label of a security: the symbol without exchange suffix (with ohneEndung = false the symbol as it is), for
    // a purely numeric symbol the name (unchanged, never shortened). Null if a numeric symbol has no name: then
    // the spot stays without a label.
    // Raw identifiers (EURUSD=X, BOND:US:2:20261118:4875) are not a symbol: there the name is shown.
    fun isRawIdentifier(symbol: String): Boolean = symbol.contains('=') || symbol.contains(':')

    fun displayLabel(symbol: String, name: String?, ohneEndung: Boolean = true): String? =
        if (isDigitsOnly(symbol) || isRawIdentifier(symbol)) name?.trim()?.takeIf { it.isNotEmpty() && !isRawIdentifier(it) } else if (ohneEndung) tickerOf(symbol) else symbol

    // Labels of a security in order of choice: the symbol; for a purely numeric symbol the name and, if it
    // consists of several words, its first word (Samsung, Toyota), provided it has at least three characters. Empty if
    // a numeric symbol has no name.
    // The first word is only used if the rest of the name is a legal form or generic word (Toyota Motor, Samsung
    // Electronics) and no other security with the same first word is in the list (ambiguous): "Tokyo" for Tokyo Electron or
    // "Mitsubishi" for one of many companies would be wrong. Otherwise the whole name stays, otherwise nothing.
    private val ALLERWELT = setOf(
        "corp", "corporation", "co", "company", "ltd", "limited", "inc", "holdings", "holding", "group", "motor", "motors", "industries",
        "electric", "electronics", "plc", "sa", "ag", "nv", "kk", "international", "&",
    )

    fun candidatesFor(symbol: String, name: String?, mehrdeutig: Set<String> = emptySet()): List<String> {
        val b = displayLabel(symbol, name) ?: return emptyList()
        if (!isDigitsOnly(symbol)) return listOf(b)
        val woerter = b.split(' ').filter { it.isNotBlank() }
        val erstes = woerter.first()
        val rest = woerter.drop(1).all { it.lowercase().trim('.', ',') in ALLERWELT }
        return if (woerter.size > 1 && erstes.length >= 3 && rest && erstes.lowercase() !in mehrdeutig) listOf(b, erstes) else listOf(b)
    }

    // First words that occur in several securities of the list
    fun ambiguousFirstWords(namen: List<String?>): Set<String> =
        namen.mapNotNull { it?.trim()?.substringBefore(' ')?.lowercase()?.takeIf { w -> w.isNotEmpty() } }.groupingBy { it }.eachCount().filter { it.value > 1 }.keys

    // What fits into a tile of breite x hoehe; innen is the margin per axis combined. The full name is only shown
    // on a zoomed map, otherwise symbol with percent, then the small symbol alone, otherwise nothing. No text is
    // shortened or set smaller. Whether it is labelled depends solely on the size of the tile: symbol and percent
    // need at least the width of the usual symbol and of the usual percentage (Masse.bezug...).
    fun pickFrom(breite: Float, hoehe: Float, innen: Float, m: Masse, gezoomt: Boolean): Wahl {
        val pb = breite - innen
        val ph = hoehe - innen
        if (pb <= 0f || ph <= 0f) return Wahl(Stufe.NICHTS)
        val name = m.name
        val prozente = m.prozent.map { it.copy(breite = maxOf(it.breite, m.bezugProzent)) }
        if (gezoomt && name != null && name.breite <= pb && m.nameWort <= pb) {
            val i = prozente.indexOfFirst { it.breite <= pb && name.hoehe + it.hoehe <= ph }
            if (i >= 0) return Wahl(Stufe.NAME_PROZENT, i)
        }
        if (maxOf(m.kuerzelGross.breite, m.bezugGross) <= pb) {
            val i = prozente.indexOfFirst { it.breite <= pb && m.kuerzelGross.hoehe + it.hoehe <= ph }
            if (i >= 0) return Wahl(Stufe.KUERZEL_PROZENT, i)
        }
        if (maxOf(m.kuerzelKlein.breite, m.bezugKlein) <= pb && m.kuerzelKlein.hoehe <= ph) return Wahl(Stufe.KUERZEL)
        return Wahl(Stufe.NICHTS)
    }

    // [0.78] Lines of a company tile (company heatmap in the country sheet): the name or symbol at the top, below it
    // the change, below that the P/E.
    enum class Titel { NICHTS, NAME, KUERZEL }

    data class Zeilen(val titel: Titel, val prozent: Boolean = false, val kgv: Boolean = false)

    // What fits into a tile of breite x hoehe (innen: margin per axis combined). name: the full name, wrapped and
    // set completely (null if it does not fit completely in this width), kuerzel: the exchange symbol (null without one).
    // Order when space is short: name, otherwise symbol, otherwise nothing; then the change, then the P/E. A line is shown
    // completely or omitted, nothing is shortened or set smaller. Without a title the tile stays empty.
    // bezugKuerzel and bezugProzent: minimum widths so that tiles of equal size are labelled the same way.
    fun companyTileLines(
        breite: Float, hoehe: Float, innen: Float, name: Text?, kuerzel: Text?, prozent: Text?, kgv: Text?,
        bezugKuerzel: Float = 0f, bezugProzent: Float = 0f,
    ): Zeilen {
        val pb = breite - innen
        val ph = hoehe - innen
        if (pb <= 0f || ph <= 0f) return Zeilen(Titel.NICHTS)
        val titel: Titel
        val kopf: Text
        if (name != null && name.breite <= pb && name.hoehe <= ph) { titel = Titel.NAME; kopf = name }
        else if (kuerzel != null && maxOf(kuerzel.breite, bezugKuerzel) <= pb && kuerzel.hoehe <= ph) { titel = Titel.KUERZEL; kopf = kuerzel }
        else return Zeilen(Titel.NICHTS)
        var belegt = kopf.hoehe
        val mitProzent = prozent != null && maxOf(prozent.breite, bezugProzent) <= pb && belegt + prozent.hoehe <= ph
        if (mitProzent && prozent != null) belegt += prozent.hoehe
        // The P/E stands below the change; if the change is missing (no price today), directly below the title
        val mitKgv = kgv != null && (mitProzent || prozent == null) && extraLineFits(breite, hoehe, innen, belegt, kgv)
        return Zeilen(titel, mitProzent, mitKgv)
    }

    // Another line (the P/E) below the already set labelling, which occupies belegt of the height: only completely or not at all.
    fun extraLineFits(breite: Float, hoehe: Float, innen: Float, belegt: Float, zeile: Text): Boolean =
        belegt > 0f && zeile.breite <= breite - innen && belegt + zeile.hoehe <= hoehe - innen

    // P/E that a tile states: only a known, positive value (no line for a loss or if not stated).
    fun validPe(kgv: Double?): Double? = kgv?.takeIf { it.isFinite() && it > 0.0 && it < 10_000.0 }

    // Symbol of a company tile: the exchange symbol without suffix, otherwise the identifier of the home exchange; null for a purely
    // numeric symbol (says nothing) or without both.
    fun companyTicker(symbol: String, kennung: String = ""): String? = when {
        symbol.isNotBlank() && !isDigitsOnly(symbol.substringAfter(':')) -> tickerOf(symbol.substringAfter(':'))
        symbol.isBlank() && kennung.isNotBlank() && !kennung.contains(':') && !isDigitsOnly(kennung) -> kennung
        else -> null
    }

    // How strongly a tile is coloured: 0 neutral (without a price or below 0.05 %), otherwise 0.3 to 1, positive for
    // risen, negative for fallen; fully from voll percent on.
    fun shareOf(aenderung: Double?, voll: Double): Float {
        if (aenderung == null || !aenderung.isFinite() || abs(aenderung) < 0.05) return 0f
        val v = if (voll <= 0.0) 3.0 else voll
        val staerke = (abs(aenderung) / v).coerceIn(0.0, 1.0)
        val a = (0.3 + 0.7 * staerke).toFloat()
        return if (aenderung > 0) a else -a
    }

    // Channel 0..255 as linear value 0..1.
    private fun linearChannel(c: Int): Double {
        val x = c / 255.0
        return if (x <= 0.04045) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
    }

    // Linear value back to channel 0..255.
    private fun autocovariance(c: Double): Int {
        val x = c.coerceIn(0.0, 1.0)
        val g = if (x <= 0.0031308) 12.92 * x else 1.055 * x.pow(1.0 / 2.4) - 0.055
        return (g.coerceIn(0.0, 1.0) * 255.0).roundToInt()
    }

    // ARGB to Oklab (L, A, B).
    private fun toOklab(argb: Int): DoubleArray {
        val r = linearChannel((argb shr 16) and 255)
        val g = linearChannel((argb shr 8) and 255)
        val b = linearChannel(argb and 255)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    // Mix two colours (ARGB) like lerp in Compose: in the Oklab colour space, alpha linear. t is clamped to 0..1.
    fun blendColors(von: Int, nach: Int, t: Float): Int {
        if (t <= 0f) return von
        if (t >= 1f) return nach
        val a = toOklab(von)
        val b = toOklab(nach)
        val u = t.toDouble()
        val gl = a[0] + (b[0] - a[0]) * u
        val ga = a[1] + (b[1] - a[1]) * u
        val gb = a[2] + (b[2] - a[2]) * u
        val l = (gl + 0.3963377774 * ga + 0.2158037573 * gb).pow(3)
        val m = (gl - 0.1055613458 * ga - 0.0638541728 * gb).pow(3)
        val s = (gl - 0.0894841775 * ga - 1.2914855480 * gb).pow(3)
        val r = 4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s
        val g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s
        val bl = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
        val a0 = (von ushr 24) and 255
        val a1 = (nach ushr 24) and 255
        val alpha = (a0 + (a1 - a0) * u).roundToInt().coerceIn(0, 255)
        return (alpha shl 24) or (autocovariance(r) shl 16) or (autocovariance(g) shl 8) or autocovariance(bl)
    }

    // Colour of a tile (ARGB): neutral around zero, then increasingly up or down.
    fun colorFor(aenderung: Double?, voll: Double, hoch: Int, runter: Int, neutral: Int): Int {
        val a = shareOf(aenderung, voll)
        if (a == 0f) return neutral
        return blendColors(neutral, if (a > 0) hoch else runter, abs(a))
    }

    // Relative luminance 0 to 1 (like luminance in Compose), for light or dark text on the tile.
    fun brightness(argb: Int): Double {
        val r = linearChannel((argb shr 16) and 255)
        val g = linearChannel((argb shr 8) and 255)
        val b = linearChannel(argb and 255)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    // Dark text on light tiles, like contentColorOn in the app.
    fun usesDarkText(argb: Int): Boolean = brightness(argb) > 0.18
}
