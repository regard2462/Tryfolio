package app.tryfolio.engine

import kotlin.math.ceil
import kotlin.math.max

// Choice of the logo source by pixel size (0.86). Some sources only deliver a 16-pixel icon for a stock, which looks jagged when scaled
// up to 48 dp. An image counts as good if its long edge has at least 60 percent of the displayed
// pixels (dp times density, so scaled up at most 1.7 times), as a stopgap from 35 percent (up to 2.9 times). Below that
// comes the next source, in the end the best stopgap or the letter tile. Purely computational, without network and UI.
object LogoAufloesung {
    enum class Eignung { GUT, NOTFALL, ZU_KLEIN }

    // Logos are decoded at most this large (Coil: size 256), a loaded image cannot have more pixels.
    const val DECODE_KANTE = 256

    const val GUT_ANTEIL = 0.6
    const val NOTFALL_ANTEIL = 0.35

    // Reference size for preloading the lists (36 dp at about 2.75x density), the display checks with the real size.
    const val LISTE_PIXEL = 96

    // Displayed pixels of the tile: dp times density, never more than is decoded.
    fun requiredPixels(dp: Int, dichte: Float): Int = ceil(dp * dichte.toDouble()).toInt().coerceIn(1, DECODE_KANTE)

    fun edgeOf(breite: Int, hoehe: Int): Int = max(breite, hoehe)

    // Aspect ratio from which a wordmark becomes too small in the tile (index logos: flag or globe instead of it)
    const val ZU_BREIT = 3f

    fun isTooWide(breite: Int, hoehe: Int): Boolean = hoehe > 0 && breite >= hoehe * ZU_BREIT

    fun logoSuitability(kante: Int, noetig: Int): Eignung = when {
        kante >= noetig * GUT_ANTEIL -> Eignung.GUT
        kante >= noetig * NOTFALL_ANTEIL -> Eignung.NOTFALL
        else -> Eignung.ZU_KLEIN
    }

    class Kandidat(val url: String, val kante: Int)

    // Largest edge wins, on a tie the source named earlier.
    fun bestOnes(kandidaten: List<Kandidat>): Kandidat? {
        var best: Kandidat? = null
        for (k in kandidaten) if (best == null || k.kante > best.kante) best = k
        return best
    }

    // First source in order that is good enough; otherwise the largest that is at least usable as a stopgap; otherwise null
    // (then the letter tile stays). Sources without a known size (null) count as good so that nothing gets lost.
    fun selectionOf(kandidaten: List<Pair<String, Int?>>, noetig: Int): String? {
        val bekannt = mutableListOf<Kandidat>()
        for ((url, kante) in kandidaten) {
            if (kante == null || logoSuitability(kante, noetig) == Eignung.GUT) return url
            bekannt += Kandidat(url, kante)
        }
        return bestOnes(bekannt)?.takeIf { logoSuitability(it.kante, noetig) != Eignung.ZU_KLEIN }?.url
    }

    // Farthest distance of the content from the centre, as a fraction of the image width (0.5 = middle of the edge, 0.71 = corner).
    // px is an n by n preview (ARGB). With grund (surface colour) content is what stands out from it, without grund
    // everything visible. Null without content or with a completely filled image (photo) that should not be shrunk.
    fun contentRadius(px: IntArray, n: Int, grund: Int?): Float? {
        if (n < 8 || px.size < n * n) return null
        val c = (n - 1) / 2.0
        var weit = 0.0
        var anzahl = 0
        for (y in 0 until n) for (x in 0 until n) {
            val p = px[y * n + x]
            if (((p ushr 24) and 0xFF) < 64) continue
            if (grund != null) {
                val dr = kotlin.math.abs(((p shr 16) and 0xFF) - ((grund shr 16) and 0xFF))
                val dg = kotlin.math.abs(((p shr 8) and 0xFF) - ((grund shr 8) and 0xFF))
                val db = kotlin.math.abs((p and 0xFF) - (grund and 0xFF))
                if (maxOf(dr, dg, db) <= 48) continue
            }
            anzahl++
            val r = kotlin.math.hypot(kotlin.math.abs(x - c) + 0.5, kotlin.math.abs(y - c) + 0.5)
            if (r > weit) weit = r
        }
        if (anzahl == 0) return null
        if (grund == null && anzahl > n * n * 0.9) return null
        return (weit / n).toFloat()
    }

    // Is the content (everything that stands out from the ground) achromatic, i.e. black, white and grey? Then it can be
    // inverted on an almost black ground in the dark theme (light surface, dark mark).
    fun isContentGrayscale(px: IntArray, n: Int, grund: Int): Boolean {
        if (n < 8 || px.size < n * n) return false
        var anzahl = 0
        var bunt = 0L
        for (p in px) {
            if (((p ushr 24) and 0xFF) < 64) continue
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            if (maxOf(kotlin.math.abs(r - ((grund shr 16) and 0xFF)), kotlin.math.abs(g - ((grund shr 8) and 0xFF)), kotlin.math.abs(b - (grund and 0xFF))) <= 48) continue
            anzahl++
            bunt += maxOf(r, g, b) - minOf(r, g, b)
        }
        return anzahl > 0 && bunt / anzahl < 40
    }

    // Almost black surface: in the dark theme not distinguishable from the page
    fun isNearlyBlack(grund: Int): Boolean {
        val r = (grund shr 16) and 0xFF; val g = (grund shr 8) and 0xFF; val b = grund and 0xFF
        return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0 < 0.08
    }

    // Share of the image edge that is cut off all around for logos with an opaque ground (compression fringe at the edge)
    const val SAUM = 0.03f

    // Measured edge colour of a logo with an opaque ground: mean per channel of the edge rings just behind the fringe
    // (cells 2 and n-3 of an n by n preview, without corners). Null if the edge is not predominantly opaque.
    fun edgeColor(px: IntArray, n: Int): Int? {
        if (n < 8 || px.size < n * n) return null
        val r = ArrayList<Int>(); val g = ArrayList<Int>(); val b = ArrayList<Int>()
        var alle = 0
        fun takeNext(x: Int, y: Int) {
            alle++
            val p = px[y * n + x]
            if (((p ushr 24) and 0xFF) < 200) return
            r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
        }
        for (k in 2..n - 3) { takeNext(k, 2); takeNext(k, n - 3); takeNext(2, k); takeNext(n - 3, k) }
        if (r.size < alle * 0.75) return null
        fun medianOfList(l: ArrayList<Int>): Int { l.sort(); return l[l.size / 2] }
        return (0xFF shl 24) or (medianOfList(r) shl 16) or (medianOfList(g) shl 8) or medianOfList(b)
    }

    // Width of the edge fringe that may be cut off without cropping content: just below the smallest distance of the
    // content (standing out from the ground) to the image edge, at most SAUM. Without content the full fringe.
    fun paddingFor(px: IntArray, n: Int, grund: Int): Float {
        if (n < 8 || px.size < n * n) return 0f
        var l = n; var o = n; var r = -1; var u = -1
        for (y in 0 until n) for (x in 0 until n) {
            val p = px[y * n + x]
            if (((p ushr 24) and 0xFF) < 64) continue
            val d = maxOf(kotlin.math.abs(((p shr 16) and 0xFF) - ((grund shr 16) and 0xFF)), kotlin.math.abs(((p shr 8) and 0xFF) - ((grund shr 8) and 0xFF)), kotlin.math.abs((p and 0xFF) - (grund and 0xFF)))
            if (d <= 48) continue
            if (x < l) l = x
            if (x > r) r = x
            if (y < o) o = y
            if (y > u) u = y
        }
        if (r < 0) return SAUM
        val rand = minOf(l, o, n - 1 - r, n - 1 - u).toFloat() / n
        return (rand * 0.8f).coerceIn(0f, SAUM)
    }

    // Share of the clearly visible pixels (opacity above 50 percent) of an ARGB field
    fun visibleShare(px: IntArray): Float {
        if (px.isEmpty()) return 0f
        var n = 0
        for (p in px) if (((p ushr 24) and 0xFF) > 128) n++
        return n.toFloat() / px.size
    }

    // Minimum share of visible pixels below which a mask counts as missing (0.86): a logo must never end up invisible
    const val MASKE_MIN = 0.015f

    // Scale so that the content with margin lies within the circle: at most 88 percent of the diameter (radius 0.44).
    // basis is the share of the tile the image takes up (1 with its own surface, otherwise the mark share).
    // Never above hoechstens (slight enlargement with its own surface), never below 0.7.
    fun scaleRatio(radius: Float?, basis: Float, hoechstens: Float): Float {
        if (radius == null || radius <= 0f) return hoechstens
        return (INHALT_RADIUS / (radius * basis)).coerceIn(0.7f, hoechstens)
    }

    const val INHALT_RADIUS = 0.44f

    // Key for the memory cache: address plus decoding size. An entry with a different
    // size (such as a small preview fetch) is thus never reused for the large display.
    fun keyOf(url: String, kante: Int = DECODE_KANTE): String = "$url@$kante"
}

// Image size from the first bytes (PNG, JPEG, GIF, WebP) without decoding the image. Null for an unknown format.
object BildMasse {
    fun readFrom(b: ByteArray): Pair<Int, Int>? = runCatching { readImageSizeUnchecked(b) }.getOrNull()?.takeIf { it.first > 0 && it.second > 0 }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun be32(b: ByteArray, i: Int) = (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)
    private fun be16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
    private fun le16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
    private fun le24(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8) or (u8(b, i + 2) shl 16)
    private fun text(b: ByteArray, i: Int, s: String) = s.indices.all { b[i + it].toInt() == s[it].code }

    private fun readImageSizeUnchecked(b: ByteArray): Pair<Int, Int>? {
        if (b.size < 24) return null
        // PNG: signature, then IHDR with width and height
        if (u8(b, 0) == 0x89 && text(b, 1, "PNG") && text(b, 12, "IHDR")) return be32(b, 16) to be32(b, 20)
        // GIF
        if (text(b, 0, "GIF8")) return le16(b, 6) to le16(b, 8)
        // WebP
        if (text(b, 0, "RIFF") && text(b, 8, "WEBP")) {
            return when {
                text(b, 12, "VP8X") -> (le24(b, 24) + 1) to (le24(b, 27) + 1)
                text(b, 12, "VP8L") -> {
                    val v = u8(b, 21) or (u8(b, 22) shl 8) or (u8(b, 23) shl 16) or (u8(b, 24) shl 24)
                    ((v and 0x3FFF) + 1) to (((v shr 14) and 0x3FFF) + 1)
                }
                text(b, 12, "VP8 ") -> (le16(b, 26) and 0x3FFF) to (le16(b, 28) and 0x3FFF)
                else -> null
            }
        }
        // JPEG: sequence of markers up to a start-of-frame
        if (u8(b, 0) == 0xFF && u8(b, 1) == 0xD8) {
            var i = 2
            while (i + 9 < b.size) {
                if (u8(b, i) != 0xFF) { i++; continue }
                val m = u8(b, i + 1)
                if (m == 0xFF) { i++; continue }
                if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) return be16(b, i + 7) to be16(b, i + 5)
                i += 2 + be16(b, i + 2)
            }
        }
        return null
    }
}
