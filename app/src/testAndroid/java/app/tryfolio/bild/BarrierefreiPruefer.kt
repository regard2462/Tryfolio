package app.tryfolio.bild

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Own checkers over the semantics tree and the drawn pixels (Roborazzi/Robolectric, without an emulator). They replace the
 * Compose check enableAccessibilityChecks(): its implementation is in the artifact ui-test-junit4-accessibility together with the
 * Accessibility Test Framework, both are missing from the current setup (new dependency with checksums in gradle/verification-metadata.xml).
 *
 * Every finding is one line "Schluessel | Einzelheiten" (key | details). The key contains the rule ID of the design rules, location,
 * language, appearance (light/dark) and font scale and stays the same across runs; the details contain "Schwere=hoch|mittel|niedrig".
 */
internal object BarrierefreiPruefer {

    // Minimum size per WCAG 2.2 (2.5.8, level AA) and the app's target per Android (Material, 48 dp)
    const val WCAG_ZIEL_DP = 24f
    const val APP_ZIEL_DP = 48f

    class Eingabe(
        val wurzel: SemanticsNode,
        // All nodes of the unmerged tree (text with layout)
        val ungemergt: SemanticsNode,
        val dichte: Float,
        val pixel: IntArray,
        val bildBreite: Int,
        val bildHoehe: Int,
    )

    fun allOf(n: SemanticsNode): Sequence<SemanticsNode> = sequenceOf(n) + n.children.asSequence().flatMap { allOf(it) }

    private fun captionFor(n: SemanticsNode): String {
        val t = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        val d = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        return (t.ifBlank { d }).trim()
    }

    private fun name(n: SemanticsNode, dichte: Float, wurzel: SemanticsNode): String {
        val b = captionFor(n).replace(' ', ' ').replace('\n', ' ')
        if (b.isNotEmpty()) return b.take(60)
        val r = n.boundsInWindow
        val w = wurzel.boundsInWindow
        return "unbenannt@" + ((r.left - w.left) / dichte).roundToInt() + "," + ((r.top - w.top) / dichte).roundToInt()
    }

    private fun isClickableNode(n: SemanticsNode) =
        n.config.contains(SemanticsActions.OnClick) || n.config.contains(SemanticsActions.OnLongClick)

    private fun isDisabledNode(n: SemanticsNode) = n.config.contains(SemanticsProperties.Disabled)

    // A text in a disabled control (the node itself or an ancestor is disabled) does not count (WCAG 1.4.3)
    private fun hasDisabledAncestor(n: SemanticsNode): Boolean {
        var k: SemanticsNode? = n
        while (k != null) {
            if (isDisabledNode(k)) return true
            k = k.parent
        }
        return false
    }

    // Visible in the image: placed, with an area and inside the root (not pages of a pager outside the image, leftovers without size)
    private fun isShown(n: SemanticsNode, e: Eingabe): Boolean {
        if (!n.layoutInfo.isPlaced) return false
        val r = n.boundsInWindow
        if (r.width <= 0f || r.height <= 0f) return false
        return r.overlaps(e.wurzel.boundsInWindow)
    }

    // ---------------------------------------------------------------- Target size (WCAG 2.5.8, Android 48 dp)

    // The touch area is measured (touchBoundsInRoot): Compose itself enlarges small targets to 48 dp
    // when minimumInteractiveComponentSize applies.
    fun touchTargetSizes(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        for (n in allOf(e.wurzel)) {
            if (!isClickableNode(n) || isDisabledNode(n) || !isShown(n, e)) continue
            val r: Rect = n.touchBoundsInRoot
            // Cut off at the window or scroll edge: the measured area is smaller than the full area of the element
            // (position of the corners without clipping, scaling included). Then the target is not too small, only partly visible.
            val k = n.layoutInfo.coordinates
            val a0 = k.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
            val a1 = k.localToRoot(androidx.compose.ui.geometry.Offset(k.size.width.toFloat(), k.size.height.toFloat()))
            if (r.width < kotlin.math.abs(a1.x - a0.x) - 1f || r.height < kotlin.math.abs(a1.y - a0.y) - 1f) continue
            val b = r.width / e.dichte
            val h = r.height / e.dichte
            val minimum = min(b, h)
            if (minimum >= APP_ZIEL_DP - 0.5f) continue
            val schwere = if (minimum < WCAG_ZIEL_DP) "hoch" else if (minimum < 40f) "mittel" else "niedrig"
            val regel = if (minimum < WCAG_ZIEL_DP) "W-2.5.8" else "A-03"
            befunde += "$wo $regel $kennung: ${name(n, e.dichte, e.wurzel)} | Schwere=$schwere, Ziel ${b.roundToInt()} x ${h.roundToInt()} dp"
        }
        return befunde.distinct()
    }

    // ---------------------------------------------------------------- Labelling (WCAG 1.1.1, 4.1.2)

    fun placeLabels(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        for (n in allOf(e.wurzel)) {
            val rolleBild = n.config.getOrNull(SemanticsProperties.Role)?.toString() == "Image"
            if (!(isClickableNode(n) || rolleBild)) continue
            if (captionFor(n).isNotEmpty() || !isShown(n, e)) continue
            befunde += "$wo W-4.1.2 $kennung: ${name(n, e.dichte, e.wurzel)} | Schwere=hoch, " +
                (if (isClickableNode(n)) "Bedienelement" else "Bild") + " ohne Text und ohne Beschreibung"
        }
        return befunde.distinct()
    }

    // ---------------------------------------------------------------- Clipping, break in the middle of a word, orphans

    private class TextKnoten(val text: String, val r: TextLayoutResult, val knoten: SemanticsNode)

    private fun textsOf(e: Eingabe): List<TextKnoten> = allOf(e.ungemergt).mapNotNull { n ->
        if (!n.config.contains(SemanticsActions.GetTextLayoutResult) || !isShown(n, e)) return@mapNotNull null
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: return@mapNotNull null
        val ergebnisse = ArrayList<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(ergebnisse)
        ergebnisse.firstOrNull()?.let { TextKnoten(text.replace(' ', ' '), it, n) }
    }.toList()

    // Value: contains a digit, otherwise consists only of numeric characters, currency and percent signs and a short unit (at most 5 letters)
    private val zahlZeichen = Regex("""[\d\s.,'’%+\-−–€$£/:()]""")

    fun isValueText(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 24 || t.none { it.isDigit() }) return false
        return zahlZeichen.replace(t, "").length <= 5
    }

    // Rules: no clipping (Ellipsis, Clip), no word broken in the middle, no line of only one character (euro sign, "Q3")
    fun textRendering(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        for (t in textsOf(e)) {
            val r = t.r
            if (t.text.isBlank()) continue
            val n = t.knoten
            val schluesselText = t.text.replace('\n', ' ').take(60)
            val groesse = n.size
            val zeilenHoehe = r.getLineBottom(0) - r.getLineTop(0)
            val zeilen = Math.round(groesse.height / zeilenHoehe).coerceAtLeast(1)
            // Ellipsis: Compose reports every line that was shortened with an ellipsis
            val gekuerzt = (0 until r.lineCount).any { r.isLineEllipsized(it) }
            // Clip: the line is wider than its box or the text is taller than its box
            val ueberlaufBreite = zeilen == 1 && (r.getLineRight(0) - r.getLineLeft(0)) > groesse.width + 1f
            if (gekuerzt || r.didOverflowHeight || ueberlaufBreite) {
                befunde += "$wo D-03 $kennung: $schluesselText | Schwere=hoch, ellipsiert=$gekuerzt, Hoehe ueberlaeuft=${r.didOverflowHeight}, Breite ueberlaeuft=$ueberlaufBreite, Feld ${groesse.width} x ${groesse.height} px"
            }
            // Value (number, percent, amount, date) in more than one line
            if (zeilen > 1 && isValueText(t.text)) {
                befunde += "$wo D-01 $kennung: $schluesselText | Schwere=hoch, Wert in $zeilen Zeilen"
            }
            // Word broken in the middle: break between two letters without space or hyphen
            for (i in 0 until r.lineCount - 1) {
                val ende = r.getLineEnd(i, visibleEnd = false)
                if (ende <= 0 || ende >= t.text.length) continue
                val davor = t.text[ende - 1]
                val danach = t.text[ende]
                if (davor.isLetterOrDigit() && danach.isLetterOrDigit()) {
                    befunde += "$wo D-05 $kennung: $schluesselText | Schwere=hoch, Umbruch mitten im Wort in Zeile ${i + 1}: ...${t.text.substring(max(0, ende - 6), ende).replace('\n', ' ')} / ${t.text.substring(ende, min(t.text.length, ende + 6)).replace('\n', ' ')}..."
                    break
                }
            }
            // Orphan: last line consists of only one or two characters (one character alone in the line)
            if (r.lineCount > 1) {
                val l = r.lineCount - 1
                val letzte = t.text.substring(r.getLineStart(l).coerceAtMost(t.text.length), r.getLineEnd(l).coerceAtMost(t.text.length)).trim()
                if (letzte.length in 1..2) {
                    befunde += "$wo D-06 $kennung: $schluesselText | Schwere=mittel, letzte Zeile nur \"$letzte\""
                }
            }
        }
        return befunde.distinct()
    }

    // ---------------------------------------------------------------- Contrast from pixels (WCAG 1.4.3 and 1.4.11)

    private fun linearizeChannel(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }

    fun relativeLuminance(argb: Int): Double =
        0.2126 * linearizeChannel((argb shr 16) and 0xFF) + 0.7152 * linearizeChannel((argb shr 8) and 0xFF) + 0.0722 * linearizeChannel(argb and 0xFF)

    fun contrastRatio(a: Int, b: Int): Double {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    class Farben(val hintergrund: Int, val vordergrund: Int, val anteil: Double)

    // Background: most frequent colour in the rectangle. Foreground: the pixel with the largest difference in luminance
    // (full coverage of the glyphs; anti-aliasing edge pixels lie in between). null: background unclear (gradient, image).
    fun sampleColors(e: Eingabe, r: Rect, ox: Int, oy: Int): Farben? {
        val x0 = (r.left.toInt() - ox).coerceIn(0, e.bildBreite)
        val y0 = (r.top.toInt() - oy).coerceIn(0, e.bildHoehe)
        val x1 = (r.right.toInt() - ox).coerceIn(0, e.bildBreite)
        val y1 = (r.bottom.toInt() - oy).coerceIn(0, e.bildHoehe)
        if (x1 - x0 < 2 || y1 - y0 < 2) return null
        val haeufig = HashMap<Int, Int>()
        var gesamt = 0
        for (y in y0 until y1) for (x in x0 until x1) {
            val p = e.pixel[y * e.bildBreite + x] or (0xFF shl 24)
            haeufig.merge(p, 1, Int::plus)
            gesamt++
        }
        val bg = haeufig.maxByOrNull { it.value } ?: return null
        val anteil = bg.value.toDouble() / gesamt
        val lbg = relativeLuminance(bg.key)
        // Text colour: most frequent colour among the pixels with a large difference from the background (edge pixels lie in between)
        val abstand = haeufig.keys.associateWith { Math.abs(relativeLuminance(it) - lbg) }
        val groesster = abstand.values.maxOrNull() ?: 0.0
        val fg = haeufig.entries.filter { (abstand[it.key] ?: 0.0) >= 0.6 * groesster }.maxByOrNull { it.value }?.key ?: bg.key
        return Farben(bg.key, fg, anteil)
    }

    private fun isLargeText(r: TextLayoutResult): Boolean {
        val stil = r.layoutInput.style
        val sp = if (stil.fontSize.isSp) stil.fontSize.value else 14f
        val fett = (stil.fontWeight?.weight ?: 400) >= 700
        return sp >= 18f || (fett && sp >= 14f)
    }

    fun textContrast(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        val ox = e.wurzel.boundsInWindow.left.toInt()
        val oy = e.wurzel.boundsInWindow.top.toInt()
        for (t in textsOf(e)) {
            if (t.text.isBlank() || hasDisabledAncestor(t.knoten)) continue
            val f = sampleColors(e, t.knoten.boundsInWindow, ox, oy) ?: continue
            // With a gradient or image behind the text the background is not unambiguous
            if (f.anteil < 0.40) continue
            val verhaeltnis = contrastRatio(f.hintergrund, f.vordergrund)
            // No recognisable text in the box (covered or outside the visible area): no contrast finding
            if (verhaeltnis < 1.15) continue
            val grenze = if (isLargeText(t.r)) 3.0 else 4.5
            if (verhaeltnis < grenze) {
                val schwere = if (verhaeltnis < 3.0) "hoch" else "mittel"
                befunde += "$wo W-1.4.3 $kennung: ${t.text.replace('\n', ' ').take(60)} | Schwere=$schwere, Kontrast ${"%.2f".format(java.util.Locale.ROOT, verhaeltnis)}:1 (verlangt ${grenze}:1), Vordergrund #${"%06X".format(t.let { f.vordergrund and 0xFFFFFF })} auf #${"%06X".format(f.hintergrund and 0xFFFFFF)}"
            }
        }
        return befunde.distinct()
    }

    // Icons and controls without text: 3:1 against the background (1.4.11)
    fun iconContrast(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        val ox = e.wurzel.boundsInWindow.left.toInt()
        val oy = e.wurzel.boundsInWindow.top.toInt()
        for (n in allOf(e.wurzel)) {
            if (!isClickableNode(n) || isDisabledNode(n) || !isShown(n, e)) continue
            if (n.config.getOrNull(SemanticsProperties.Text)?.isNotEmpty() == true) continue
            val f = sampleColors(e, n.boundsInWindow, ox, oy) ?: continue
            if (f.anteil < 0.40) continue
            val v = contrastRatio(f.hintergrund, f.vordergrund)
            if (v < 3.0) {
                befunde += "$wo W-1.4.11 $kennung: ${name(n, e.dichte, e.wurzel)} | Schwere=hoch, Kontrast ${"%.2f".format(java.util.Locale.ROOT, v)}:1 (verlangt 3:1)"
            }
        }
        return befunde.distinct()
    }
}
