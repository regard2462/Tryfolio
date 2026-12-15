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
 * Eigene Pruefer ueber den Semantikbaum und die gezeichneten Pixel (Roborazzi/Robolectric, ohne Emulator). Sie ersetzen die
 * Compose-Pruefung enableAccessibilityChecks(): Deren Umsetzung steckt im Artefakt ui-test-junit4-accessibility samt Accessibility
 * Test Framework, beides fehlt im Bestand (neue Abhaengigkeit mit Pruefsummen in gradle/verification-metadata.xml).
 *
 * Jeder Befund ist eine Zeile "Schluessel | Einzelheiten". Der Schluessel enthaelt Regel-ID der Designregeln, Stelle, Sprache,
 * Darstellung (hell/dunkel) und Schriftgroesse und bleibt ueber Laeufe gleich; die Einzelheiten enthalten "Schwere=hoch|mittel|niedrig".
 */
internal object BarrierefreiPruefer {

    // Mindestgroesse nach WCAG 2.2 (2.5.8, Stufe AA) und Ziel der App nach Android (Material, 48 dp)
    const val WCAG_ZIEL_DP = 24f
    const val APP_ZIEL_DP = 48f

    class Eingabe(
        val wurzel: SemanticsNode,
        // Alle Knoten des ungemergten Baums (Text mit Layout)
        val ungemergt: SemanticsNode,
        val dichte: Float,
        val pixel: IntArray,
        val bildBreite: Int,
        val bildHoehe: Int,
    )

    fun alle(n: SemanticsNode): Sequence<SemanticsNode> = sequenceOf(n) + n.children.asSequence().flatMap { alle(it) }

    private fun beschriftung(n: SemanticsNode): String {
        val t = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
        val d = n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        return (t.ifBlank { d }).trim()
    }

    private fun name(n: SemanticsNode, dichte: Float, wurzel: SemanticsNode): String {
        val b = beschriftung(n).replace(' ', ' ').replace('\n', ' ')
        if (b.isNotEmpty()) return b.take(60)
        val r = n.boundsInWindow
        val w = wurzel.boundsInWindow
        return "unbenannt@" + ((r.left - w.left) / dichte).roundToInt() + "," + ((r.top - w.top) / dichte).roundToInt()
    }

    private fun anklickbar(n: SemanticsNode) =
        n.config.contains(SemanticsActions.OnClick) || n.config.contains(SemanticsActions.OnLongClick)

    private fun deaktiviert(n: SemanticsNode) = n.config.contains(SemanticsProperties.Disabled)

    // Ein Text in einem deaktivierten Bedienelement (der Knoten selbst oder ein Vorfahre ist deaktiviert) zaehlt nicht (WCAG 1.4.3)
    private fun ueberDeaktiviert(n: SemanticsNode): Boolean {
        var k: SemanticsNode? = n
        while (k != null) {
            if (deaktiviert(k)) return true
            k = k.parent
        }
        return false
    }

    // Im Bild zu sehen: platziert, mit Flaeche und innerhalb der Wurzel (Seiten eines Pagers ausserhalb des Bildes, Reste ohne Mass nicht)
    private fun sichtbar(n: SemanticsNode, e: Eingabe): Boolean {
        if (!n.layoutInfo.isPlaced) return false
        val r = n.boundsInWindow
        if (r.width <= 0f || r.height <= 0f) return false
        return r.overlaps(e.wurzel.boundsInWindow)
    }

    // ---------------------------------------------------------------- Zielgroesse (WCAG 2.5.8, Android 48 dp)

    // Gemessen wird die Beruehrungsflaeche (touchBoundsInRoot): Compose vergroessert kleine Ziele selbst auf 48 dp,
    // wenn minimumInteractiveComponentSize gilt.
    fun zielGroessen(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        for (n in alle(e.wurzel)) {
            if (!anklickbar(n) || deaktiviert(n) || !sichtbar(n, e)) continue
            val r: Rect = n.touchBoundsInRoot
            // Am Fenster- oder Scrollrand angeschnitten: die gemessene Flaeche ist kleiner als die volle Flaeche des Elements
            // (Lage der Ecken ohne Beschnitt, Skalierung eingerechnet). Dann ist das Ziel nicht zu klein, nur teilweise sichtbar.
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

    // ---------------------------------------------------------------- Beschriftung (WCAG 1.1.1, 4.1.2)

    fun beschriftungen(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        for (n in alle(e.wurzel)) {
            val rolleBild = n.config.getOrNull(SemanticsProperties.Role)?.toString() == "Image"
            if (!(anklickbar(n) || rolleBild)) continue
            if (beschriftung(n).isNotEmpty() || !sichtbar(n, e)) continue
            befunde += "$wo W-4.1.2 $kennung: ${name(n, e.dichte, e.wurzel)} | Schwere=hoch, " +
                (if (anklickbar(n)) "Bedienelement" else "Bild") + " ohne Text und ohne Beschreibung"
        }
        return befunde.distinct()
    }

    // ---------------------------------------------------------------- Abschneiden, Umbruch mitten im Wort, Waisen

    private class TextKnoten(val text: String, val r: TextLayoutResult, val knoten: SemanticsNode)

    private fun texte(e: Eingabe): List<TextKnoten> = alle(e.ungemergt).mapNotNull { n ->
        if (!n.config.contains(SemanticsActions.GetTextLayoutResult) || !sichtbar(n, e)) return@mapNotNull null
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: return@mapNotNull null
        val ergebnisse = ArrayList<TextLayoutResult>()
        n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(ergebnisse)
        ergebnisse.firstOrNull()?.let { TextKnoten(text.replace(' ', ' '), it, n) }
    }.toList()

    // Wert: enthaelt eine Ziffer, besteht sonst nur aus Zahlzeichen, Waehrungs- und Prozentzeichen und einer kurzen Einheit (hoechstens 5 Buchstaben)
    private val zahlZeichen = Regex("""[\d\s.,'’%+\-−–€$£/:()]""")

    fun istWert(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > 24 || t.none { it.isDigit() }) return false
        return zahlZeichen.replace(t, "").length <= 5
    }

    // Regeln: kein Abschneiden (Ellipsis, Clip), kein Wort mitten getrennt, keine Zeile nur aus einem Zeichen (Euro-Zeichen, "Q3")
    fun textDarstellung(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        for (t in texte(e)) {
            val r = t.r
            if (t.text.isBlank()) continue
            val n = t.knoten
            val schluesselText = t.text.replace('\n', ' ').take(60)
            val groesse = n.size
            val zeilenHoehe = r.getLineBottom(0) - r.getLineTop(0)
            val zeilen = Math.round(groesse.height / zeilenHoehe).coerceAtLeast(1)
            // Ellipsis: Compose meldet jede Zeile, die mit Auslassung gekuerzt wurde
            val gekuerzt = (0 until r.lineCount).any { r.isLineEllipsized(it) }
            // Clip: die Zeile ist breiter als ihr Feld oder der Text ist hoeher als sein Feld
            val ueberlaufBreite = zeilen == 1 && (r.getLineRight(0) - r.getLineLeft(0)) > groesse.width + 1f
            if (gekuerzt || r.didOverflowHeight || ueberlaufBreite) {
                befunde += "$wo D-03 $kennung: $schluesselText | Schwere=hoch, ellipsiert=$gekuerzt, Hoehe ueberlaeuft=${r.didOverflowHeight}, Breite ueberlaeuft=$ueberlaufBreite, Feld ${groesse.width} x ${groesse.height} px"
            }
            // Wert (Zahl, Prozent, Betrag, Datum) in mehr als einer Zeile
            if (zeilen > 1 && istWert(t.text)) {
                befunde += "$wo D-01 $kennung: $schluesselText | Schwere=hoch, Wert in $zeilen Zeilen"
            }
            // Wort mitten getrennt: Umbruch zwischen zwei Buchstaben ohne Leerzeichen oder Bindestrich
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
            // Waise: letzte Zeile besteht nur aus einem oder zwei Zeichen (ein Zeichen allein in der Zeile)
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

    // ---------------------------------------------------------------- Kontrast aus Pixeln (WCAG 1.4.3 und 1.4.11)

    private fun lin(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }

    fun leuchtdichte(argb: Int): Double =
        0.2126 * lin((argb shr 16) and 0xFF) + 0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)

    fun kontrast(a: Int, b: Int): Double {
        val la = leuchtdichte(a)
        val lb = leuchtdichte(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    class Farben(val hintergrund: Int, val vordergrund: Int, val anteil: Double)

    // Hintergrund: haeufigste Farbe im Rechteck. Vordergrund: das Pixel mit dem groessten Unterschied in der Leuchtdichte
    // (volle Deckung der Schrift; Randpixel der Glaettung liegen dazwischen). null: Hintergrund unklar (Verlauf, Bild).
    fun farben(e: Eingabe, r: Rect, ox: Int, oy: Int): Farben? {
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
        val lbg = leuchtdichte(bg.key)
        // Schriftfarbe: haeufigste Farbe unter den Pixeln mit grossem Unterschied zum Hintergrund (Randpixel liegen dazwischen)
        val abstand = haeufig.keys.associateWith { Math.abs(leuchtdichte(it) - lbg) }
        val groesster = abstand.values.maxOrNull() ?: 0.0
        val fg = haeufig.entries.filter { (abstand[it.key] ?: 0.0) >= 0.6 * groesster }.maxByOrNull { it.value }?.key ?: bg.key
        return Farben(bg.key, fg, anteil)
    }

    private fun grosseSchrift(r: TextLayoutResult): Boolean {
        val stil = r.layoutInput.style
        val sp = if (stil.fontSize.isSp) stil.fontSize.value else 14f
        val fett = (stil.fontWeight?.weight ?: 400) >= 700
        return sp >= 18f || (fett && sp >= 14f)
    }

    fun textKontrast(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        val ox = e.wurzel.boundsInWindow.left.toInt()
        val oy = e.wurzel.boundsInWindow.top.toInt()
        for (t in texte(e)) {
            if (t.text.isBlank() || ueberDeaktiviert(t.knoten)) continue
            val f = farben(e, t.knoten.boundsInWindow, ox, oy) ?: continue
            // Bei Verlauf oder Bild hinter der Schrift ist der Hintergrund nicht eindeutig
            if (f.anteil < 0.40) continue
            val verhaeltnis = kontrast(f.hintergrund, f.vordergrund)
            // Kein erkennbarer Text im Feld (verdeckt oder ausserhalb des sichtbaren Bereichs): kein Kontrastbefund
            if (verhaeltnis < 1.15) continue
            val grenze = if (grosseSchrift(t.r)) 3.0 else 4.5
            if (verhaeltnis < grenze) {
                val schwere = if (verhaeltnis < 3.0) "hoch" else "mittel"
                befunde += "$wo W-1.4.3 $kennung: ${t.text.replace('\n', ' ').take(60)} | Schwere=$schwere, Kontrast ${"%.2f".format(java.util.Locale.ROOT, verhaeltnis)}:1 (verlangt ${grenze}:1), Vordergrund #${"%06X".format(t.let { f.vordergrund and 0xFFFFFF })} auf #${"%06X".format(f.hintergrund and 0xFFFFFF)}"
            }
        }
        return befunde.distinct()
    }

    // Symbole und Bedienelemente ohne Text: 3:1 gegen den Hintergrund (1.4.11)
    fun symbolKontrast(e: Eingabe, wo: String, kennung: String): List<String> {
        val befunde = ArrayList<String>()
        val ox = e.wurzel.boundsInWindow.left.toInt()
        val oy = e.wurzel.boundsInWindow.top.toInt()
        for (n in alle(e.wurzel)) {
            if (!anklickbar(n) || deaktiviert(n) || !sichtbar(n, e)) continue
            if (n.config.getOrNull(SemanticsProperties.Text)?.isNotEmpty() == true) continue
            val f = farben(e, n.boundsInWindow, ox, oy) ?: continue
            if (f.anteil < 0.40) continue
            val v = kontrast(f.hintergrund, f.vordergrund)
            if (v < 3.0) {
                befunde += "$wo W-1.4.11 $kennung: ${name(n, e.dichte, e.wurzel)} | Schwere=hoch, Kontrast ${"%.2f".format(java.util.Locale.ROOT, v)}:1 (verlangt 3:1)"
            }
        }
        return befunde.distinct()
    }
}
