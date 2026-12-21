package app.tryfolio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import app.tryfolio.engine.Netz
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sqrt

// SVG export of the network. netSvg replicates drawNet step by step (edges, boxes, labels) and writes
// the shapes in the same order. The text comes line by line from the TextLayoutResult at the same place as on the
// screen. The shapes are plain data (SvgNetz), writeSvg turns them into the text and can be tested without Compose measurement.

internal class SvgStrich(val an: Float, val aus: Float)

internal sealed interface SvgForm

internal class SvgLinie(
    val x1: Float, val y1: Float, val x2: Float, val y2: Float, val farbe: Color, val breite: Float,
    val strich: SvgStrich? = null, val klasse: String? = null,
) : SvgForm

internal class SvgRechteck(
    val x: Float, val y: Float, val b: Float, val h: Float, val rundung: Float, val fuellung: Color?,
    val rand: Color? = null, val randBreite: Float = 0f, val randStrich: SvgStrich? = null, val klasse: String? = null,
) : SvgForm

internal class SvgKreis(val cx: Float, val cy: Float, val r: Float, val farbe: Color, val klasse: String? = null) : SvgForm

internal class SvgDreieck(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x3: Float, val y3: Float, val farbe: Color, val klasse: String? = null) : SvgForm

internal class SvgZeile(val text: String, val x: Float, val basis: Float)

// mitte: x is the middle of the line (letters in the circle), otherwise the start
internal class SvgText(
    val zeilen: List<SvgZeile>, val groesse: Float, val gewicht: Int, val farbe: Color, val mitte: Boolean = false, val klasse: String? = null,
) : SvgForm

// Image in the circle around (cx, cy); daten is the data: address of a PNG
internal class SvgBild(val cx: Float, val cy: Float, val r: Float, val daten: String, val deckkraft: Float = 1f) : SvgForm

internal class SvgNetz(
    val links: Float, val oben: Float, val rechts: Float, val unten: Float, val dichte: Float, val hintergrund: Color, val formen: List<SvgForm>,
)

// Already computed logos of the nodes (data: address of a PNG, per node ID). Filled by NetLogos as soon as a logo is loaded;
// a node without an entry gets the letter field in the SVG. No network fetch.
internal class NetzLogoSpeicher {
    private val karte = ConcurrentHashMap<String, String>()
    private val geerbt = ConcurrentHashMap.newKeySet<String>()
    fun hasEntry(id: String): Boolean = karte.containsKey(id)
    fun setTo(id: String, daten: String, vomMutterLogo: Boolean = false) {
        karte[id] = daten
        if (vomMutterLogo) geerbt.add(id) else geerbt.remove(id)
    }
    fun inheritedKeys(): Set<String> = HashSet(geerbt)
    fun allOf(): Map<String, String> = HashMap(karte)
}

// File name: tryfolio-netz-<Startname>-<Datum>.svg, the name in lowercase and only with letters, digits and hyphens
internal fun netSvgFileName(start: String, datum: String): String = svgFileName("tryfolio-netz", start, datum, "netz")

// File name: <Praefix>-<Name>-<Datum>.svg, the name in lowercase and only with letters, digits and hyphens; without a name, leer applies
internal fun svgFileName(praefix: String, start: String, datum: String, leer: String): String {
    val sb = StringBuilder()
    for (c in start.lowercase()) {
        when (c) {
            'ä' -> sb.append("ae")
            'ö' -> sb.append("oe")
            'ü' -> sb.append("ue")
            'ß' -> sb.append("ss")
            in 'a'..'z', in '0'..'9' -> sb.append(c)
            else -> sb.append('-')
        }
    }
    val name = sb.toString().replace(Regex("-+"), "-").trim('-').ifEmpty { leer }
    return "$praefix-$name-$datum.svg"
}

// ---- Network to shapes ----

internal fun textBlock(r: TextLayoutResult, ox: Float, oy: Float, farbe: Color, klasse: String?): SvgText? {
    val s = r.layoutInput.text.text
    val zeilen = ArrayList<SvgZeile>()
    for (i in 0 until r.lineCount) {
        val t = s.substring(r.getLineStart(i), r.getLineEnd(i)).trimEnd('\n', '\r', ' ')
        if (t.isNotEmpty()) zeilen += SvgZeile(t, ox + r.getLineLeft(i), oy + r.getLineBaseline(i))
    }
    if (zeilen.isEmpty()) return null
    val stil = r.layoutInput.style
    val groesse = if (stil.fontSize.isSp) with(r.layoutInput.density) { stil.fontSize.toPx() } else 14f * r.layoutInput.density.density
    return SvgText(zeilen, groesse, stil.fontWeight?.weight ?: 400, farbe, klasse = klasse)
}

internal fun arrowShape(zuX: Float, zuY: Float, vonX: Float, vonY: Float, farbe: Color, groesse: Float): SvgDreieck {
    val dx = zuX - vonX; val dy = zuY - vonY
    val l = maxOf(sqrt(dx * dx + dy * dy), 1f)
    val ux = dx / l; val uy = dy / l
    val bx = zuX - ux * groesse; val by = zuY - uy * groesse
    val halb = groesse * 0.45f
    return SvgDreieck(zuX, zuY, bx - uy * halb, by + ux * halb, bx + uy * halb, by - ux * halb, farbe, "pfeil")
}

// logos: data: address of a PNG per node ID. logoFarbig: colour of the letter fields as in InstrumentAvatar.
internal fun netSvgShapes(
    z: ZNetz, f: ZFarben, dichte: Float, mitBeschriftung: Boolean, logos: Map<String, String>, logoFarbig: Boolean, geerbt: Set<String> = emptySet(),
): SvgNetz {
    val formen = ArrayList<SvgForm>()
    val strich = 1.6f * dichte
    for (k in z.kanten) {
        val farbe = NetzAnzeige.colorFor(k.kante.art)
        val alpha = when { k.grau -> 0.35f; k.dimm -> 0.22f; else -> 1f }
        val absicht = k.kante.status == Netz.Status.ABSICHT
        val c = (if (k.grau) f.grau else if (absicht) Color(0xFFE5883A) else farbe).copy(alpha = alpha)
        if (k.hervor) formen += SvgLinie(k.x1, k.y1, k.x2, k.y2, Color(0xFFF5C33B).copy(alpha = 0.38f), strich * 7f, klasse = "kreislauf")
        formen += SvgLinie(
            k.x1, k.y1, k.x2, k.y2, c, if (k.hervor) strich * 2.2f else strich,
            if (absicht) SvgStrich(10f * dichte, 7f * dichte) else null, "kante",
        )
        if (k.kante.art.gerichtet) formen += arrowShape(k.x2, k.y2, k.x1, k.y1, c, 11f * dichte)
    }
    for (n in z.knoten) {
        val person = n.typ == Netz.Typ.PERSON
        val tx = n.x - n.b / 2f; val ty = n.y - n.h / 2f
        val rad = if (person || n.text.lineCount <= 1) n.h / 2f else minOf(16f * dichte, n.h / 2f)
        formen += SvgRechteck(tx - 1f * dichte, ty + 1.5f * dichte, n.b + 2f * dichte, n.h + 3f * dichte, rad + dichte, Color.Black.copy(alpha = 0.06f))
        formen += SvgRechteck(tx, ty + 1.5f * dichte, n.b, n.h, rad, Color.Black.copy(alpha = 0.10f))
        val gestrichelt = !n.start && (n.typ == Netz.Typ.SAMMEL || n.typ == Netz.Typ.STAAT)
        formen += SvgRechteck(
            tx, ty, n.b, n.h, rad, if (n.start) f.start else f.knoten,
            rand = if (n.start) null else f.rand.copy(alpha = 0.7f), randBreite = 1.2f * dichte,
            randStrich = if (gestrichelt) SvgStrich(5f * dichte, 4f * dichte) else null, klasse = "kasten",
        )
        if (n.logoD > 0f) {
            val cx = tx + n.logoX + n.logoD / 2f
            formen += SvgKreis(cx, n.y, n.logoD / 2f + 2f * dichte, f.knoten)
            val bild = logos[n.id]
            if (bild != null) formen += SvgBild(cx, n.y, n.logoD / 2f, bild, if (n.id in geerbt) NETZ_ERBE_ALPHA else 1f)
            else {
                // Letter field like InstrumentAvatar: circle with the initial letter
                val kennung = n.symbol ?: n.id
                val grund = if (logoFarbig) colorFor(kennung) else f.text
                val schrift = if (logoFarbig) contentColorOn(grund) else f.flaeche
                formen += SvgKreis(cx, n.y, n.logoD / 2f, grund, "logo")
                val g = n.logoD * 0.36f
                formen += SvgText(listOf(SvgZeile(initials(kennung, n.name), cx, n.y + g * 0.35f)), g, 700, schrift, mitte = true, klasse = "logo")
            }
        }
        textBlock(n.text, tx + n.textX, n.y - n.text.size.height / 2f, if (n.start) f.aufStart else f.text, "name")?.let { formen += it }
        if (n.mehr) {
            val cx = n.x + n.b / 2f - rad * 0.29f; val cy = n.y - n.h / 2f + rad * 0.29f
            val rr = 8f * dichte
            formen += SvgKreis(cx, cy, rr + 1.8f * dichte, f.ring, "plus")
            formen += SvgKreis(cx, cy, rr, f.start, "plus")
            formen += SvgLinie(cx - rr * 0.5f, cy, cx + rr * 0.5f, cy, f.aufStart, 1.8f * dichte, klasse = "plus")
            formen += SvgLinie(cx, cy - rr * 0.5f, cx, cy + rr * 0.5f, f.aufStart, 1.8f * dichte, klasse = "plus")
        }
    }
    if (mitBeschriftung) {
        for (k in z.kanten) {
            val lr = k.label ?: continue
            val gr = k.gut
            val alpha = when { k.grau -> 0.55f; k.dimm -> 0.35f; else -> 1f }
            val tx = k.mx - k.lb / 2f; val ty = k.my - k.lh / 2f
            formen += SvgRechteck(
                tx, ty, k.lb, k.lh, 6f * dichte, f.flaeche.copy(alpha = 0.92f * alpha),
                rand = NetzAnzeige.colorFor(k.kante.art).copy(alpha = 0.7f * alpha), randBreite = 1f * dichte, klasse = "marke",
            )
            val pad = 5f * dichte
            textBlock(lr, tx + pad, k.my - lr.size.height / 2f, f.text.copy(alpha = alpha), "beschriftung")?.let { formen += it }
            if (gr != null) {
                val gf = when (k.kante.guete) { Netz.Guete.A -> f.gutA; Netz.Guete.B -> f.gutB; Netz.Guete.C -> f.gutC }
                textBlock(gr, tx + pad + lr.size.width + 6f * dichte, k.my - gr.size.height / 2f, gf.copy(alpha = alpha), "guete")?.let { formen += it }
            }
        }
    }
    return SvgNetz(z.links, z.oben, z.rechts, z.unten, dichte, f.ring, formen)
}

// The whole network with labels as SVG text, independent of zoom
internal fun netSvg(
    z: ZNetz, f: ZFarben, dichte: Float, mitBeschriftung: Boolean, logos: Map<String, String>, logoFarbig: Boolean, rahmen: SvgRahmen? = null, geerbt: Set<String> = emptySet(),
): String = netSvgShapes(z, f, dichte, mitBeschriftung, logos, logoFarbig, geerbt).let { writeSvg(if (rahmen == null) it else svgWithFrame(it, rahmen)) }

// ---- Shapes to text ----

private fun numberFrom(v: Float, stellen: Int = 2): String {
    if (v.isNaN() || v.isInfinite()) return "0"
    var faktor = 1L
    repeat(stellen) { faktor *= 10 }
    val r = (v * faktor).roundToLong()
    val neg = r < 0
    val a = abs(r)
    val ganz = a / faktor
    var rest = (a % faktor).toString().padStart(stellen, '0').trimEnd('0')
    val s = if (rest.isEmpty()) ganz.toString() else "$ganz.$rest"
    return if (neg && (ganz != 0L || rest.isNotEmpty())) "-$s" else s
}

private fun xml(s: String): String {
    val sb = StringBuilder(s.length + 8)
    for (c in s) {
        when {
            c == '&' -> sb.append("&amp;")
            c == '<' -> sb.append("&lt;")
            c == '>' -> sb.append("&gt;")
            c == '"' -> sb.append("&quot;")
            c == '\'' -> sb.append("&apos;")
            c.code < 0x20 && c != '\t' && c != '\n' && c != '\r' -> {}
            c.code == 0xFFFE || c.code == 0xFFFF -> {}
            else -> sb.append(c)
        }
    }
    return sb.toString()
}

private fun hex(c: Color): String = "#" + (c.toArgb() and 0xFFFFFF).toString(16).padStart(6, '0')

private fun pressOpacity(c: Color): Float = ((c.toArgb() ushr 24) and 0xFF) / 255f

// fill="#rrggbb" fill-opacity="a" (or stroke)
private fun colorAttr(name: String, c: Color?): String {
    if (c == null) return " $name=\"none\""
    val a = pressOpacity(c)
    return " $name=\"${hex(c)}\"" + if (a < 0.999f) " $name-opacity=\"${numberFrom(a, 3)}\"" else ""
}

private fun classAttr(k: String?): String = if (k == null) "" else " class=\"$k\""

private fun strokeAttr(s: SvgStrich?): String = if (s == null) "" else " stroke-dasharray=\"${numberFrom(s.an)} ${numberFrom(s.aus)}\""

internal fun writeSvg(n: SvgNetz): String {
    val rand = 24f * n.dichte
    val x = n.links - rand; val y = n.oben - rand
    val b = n.rechts - n.links + 2 * rand; val h = n.unten - n.oben + 2 * rand
    val sb = StringBuilder(16 * 1024)
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
    sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\"")
    sb.append(" width=\"${numberFrom(b / n.dichte)}\" height=\"${numberFrom(h / n.dichte)}\" viewBox=\"${numberFrom(x)} ${numberFrom(y)} ${numberFrom(b)} ${numberFrom(h)}\"")
    sb.append(" font-family=\"Roboto, 'Helvetica Neue', Arial, sans-serif\">\n")
    sb.append("<rect x=\"${numberFrom(x)}\" y=\"${numberFrom(y)}\" width=\"${numberFrom(b)}\" height=\"${numberFrom(h)}\"${colorAttr("fill", n.hintergrund.copy(alpha = 1f))}/>\n")
    var bildNr = 0
    for (f in n.formen) {
        when (f) {
            is SvgLinie -> sb.append(
                "<line x1=\"${numberFrom(f.x1)}\" y1=\"${numberFrom(f.y1)}\" x2=\"${numberFrom(f.x2)}\" y2=\"${numberFrom(f.y2)}\"${colorAttr("stroke", f.farbe)} stroke-width=\"${numberFrom(f.breite)}\"${strokeAttr(f.strich)}${classAttr(f.klasse)}/>\n",
            )
            is SvgRechteck -> {
                sb.append("<rect x=\"${numberFrom(f.x)}\" y=\"${numberFrom(f.y)}\" width=\"${numberFrom(f.b)}\" height=\"${numberFrom(f.h)}\" rx=\"${numberFrom(f.rundung)}\"")
                sb.append(colorAttr("fill", f.fuellung))
                if (f.rand != null) sb.append(colorAttr("stroke", f.rand)).append(" stroke-width=\"${numberFrom(f.randBreite)}\"").append(strokeAttr(f.randStrich))
                sb.append(classAttr(f.klasse)).append("/>\n")
            }
            is SvgKreis -> sb.append("<circle cx=\"${numberFrom(f.cx)}\" cy=\"${numberFrom(f.cy)}\" r=\"${numberFrom(f.r)}\"${colorAttr("fill", f.farbe)}${classAttr(f.klasse)}/>\n")
            is SvgDreieck -> sb.append(
                "<polygon points=\"${numberFrom(f.x1)},${numberFrom(f.y1)} ${numberFrom(f.x2)},${numberFrom(f.y2)} ${numberFrom(f.x3)},${numberFrom(f.y3)}\"${colorAttr("fill", f.farbe)}${classAttr(f.klasse)}/>\n",
            )
            is SvgText -> {
                sb.append("<text font-size=\"${numberFrom(f.groesse)}\" font-weight=\"${f.gewicht}\"${colorAttr("fill", f.farbe)}")
                if (f.mitte) sb.append(" text-anchor=\"middle\"")
                sb.append(" xml:space=\"preserve\"").append(classAttr(f.klasse)).append(">")
                for (z in f.zeilen) sb.append("<tspan x=\"${numberFrom(z.x)}\" y=\"${numberFrom(z.basis)}\">${xml(z.text)}</tspan>")
                sb.append("</text>\n")
            }
            is SvgBild -> {
                val id = "logo${bildNr++}"
                sb.append("<clipPath id=\"$id\"><circle cx=\"${numberFrom(f.cx)}\" cy=\"${numberFrom(f.cy)}\" r=\"${numberFrom(f.r)}\"/></clipPath>\n")
                sb.append(
                    "<image x=\"${numberFrom(f.cx - f.r)}\" y=\"${numberFrom(f.cy - f.r)}\" width=\"${numberFrom(2 * f.r)}\" height=\"${numberFrom(2 * f.r)}\" " +
                        "preserveAspectRatio=\"xMidYMid meet\" clip-path=\"url(#$id)\" class=\"logo\"${if (f.deckkraft < 0.999f) " opacity=\"${numberFrom(f.deckkraft, 2)}\"" else ""} xlink:href=\"${xml(f.daten)}\"/>\n",
                )
            }
        }
    }
    sb.append("</svg>\n")
    return sb.toString()
}

// ---- Logo as PNG (without platform classes) ----

private class Bytes(kapazitaet: Int) {
    var a = ByteArray(maxOf(kapazitaet, 16))
    var n = 0
    fun add(b: Int) { if (n == a.size) a = a.copyOf(a.size * 2); a[n++] = b.toByte() }
    fun add4(v: Int) { add(v ushr 24); add(v ushr 16); add(v ushr 8); add(v) }
    fun add(b: ByteArray, von: Int = 0, bis: Int = b.size) { for (i in von until bis) add(b[i].toInt()) }
}

private val CRC_TABELLE: IntArray by lazy {
    IntArray(256) { i ->
        var c = i
        repeat(8) { c = if ((c and 1) != 0) (c ushr 1) xor -0x12477ce0 else c ushr 1 }
        c
    }
}

private fun crc32(teile: List<ByteArray>): Int {
    var c = -1
    for (t in teile) for (b in t) c = CRC_TABELLE[(c xor b.toInt()) and 0xFF] xor (c ushr 8)
    return c.inv()
}

private fun writePngChunk(aus: Bytes, art: String, daten: ByteArray) {
    aus.add4(daten.size)
    val k = art.encodeToByteArray()
    aus.add(k)
    aus.add(daten)
    aus.add4(crc32(listOf(k, daten)))
}

// PNG with uncompressed deflate blocks; without translucent pixels as RGB, otherwise as RGBA
internal fun pngBytes(breite: Int, hoehe: Int, px: IntArray): ByteArray {
    val alpha = px.any { (it ushr 24) != 0xFF }
    val kanaele = if (alpha) 4 else 3
    val roh = ByteArray((breite * kanaele + 1) * hoehe)
    var o = 0
    for (y in 0 until hoehe) {
        roh[o++] = 0
        for (x in 0 until breite) {
            val p = px[y * breite + x]
            roh[o++] = (p ushr 16).toByte(); roh[o++] = (p ushr 8).toByte(); roh[o++] = p.toByte()
            if (alpha) roh[o++] = (p ushr 24).toByte()
        }
    }
    val z = Bytes(roh.size + roh.size / 65535 * 5 + 64)
    z.add(0x78); z.add(0x01)
    var pos = 0
    do {
        val len = minOf(65535, roh.size - pos)
        val letzter = pos + len >= roh.size
        z.add(if (letzter) 1 else 0)
        z.add(len); z.add(len ushr 8)
        z.add(len.inv()); z.add(len.inv() ushr 8)
        z.add(roh, pos, pos + len)
        pos += len
    } while (!letzter)
    var s1 = 1; var s2 = 0
    for (b in roh) { s1 = (s1 + (b.toInt() and 0xFF)) % 65521; s2 = (s2 + s1) % 65521 }
    z.add4((s2 shl 16) or s1)
    val kopf = Bytes(13)
    kopf.add4(breite); kopf.add4(hoehe); kopf.add(8); kopf.add(if (alpha) 6 else 2); kopf.add(0); kopf.add(0); kopf.add(0)
    val aus = Bytes(z.n + 80)
    aus.add(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
    writePngChunk(aus, "IHDR", kopf.a.copyOf(kopf.n))
    writePngChunk(aus, "IDAT", z.a.copyOf(z.n))
    writePngChunk(aus, "IEND", ByteArray(0))
    return aus.a.copyOf(aus.n)
}

private const val BASE64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

internal fun base64(b: ByteArray): String {
    val sb = StringBuilder((b.size + 2) / 3 * 4)
    var i = 0
    while (i < b.size) {
        val b0 = b[i].toInt() and 0xFF
        val b1 = if (i + 1 < b.size) b[i + 1].toInt() and 0xFF else 0
        val b2 = if (i + 2 < b.size) b[i + 2].toInt() and 0xFF else 0
        sb.append(BASE64[b0 ushr 2]).append(BASE64[((b0 and 3) shl 4) or (b1 ushr 4)])
        sb.append(if (i + 1 < b.size) BASE64[((b1 and 15) shl 2) or (b2 ushr 6)] else '=')
        sb.append(if (i + 2 < b.size) BASE64[b2 and 63] else '=')
        i += 3
    }
    return sb.toString()
}

// Logo as the data: address of a PNG
internal fun logoDataUrl(feld: LogoFeld): String = "data:image/png;base64," + base64(pngBytes(feld.breite, feld.hoehe, feld.px))
