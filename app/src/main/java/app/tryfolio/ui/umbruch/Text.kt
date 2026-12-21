package app.tryfolio.ui.umbruch

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposableTarget
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import app.tryfolio.engine.KlammerUmbruch
import java.util.LinkedHashMap
import androidx.compose.material3.Text as M3Text

// Text with a break before parentheses (0.85): if a parenthesized group runs over two lines and fits entirely on one line,
// the line breaks before the opening parenthesis. Otherwise this Text matches that of Material 3 (same parameters).
// Only takes effect with softWrap, more than one line and a "(" in the text.

@Composable
@ComposableTarget("androidx.compose.ui.UiComposable")
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    autoSize: TextAutoSize? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    if (!softWrap || maxLines <= 1 || text.indexOf('(') < 0) {
        M3Text(
            text, modifier, color, autoSize, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign,
            lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style,
        )
        return
    }
    val dichte = LocalDensity.current
    val schluessel = remember(text, style, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, lineHeight, maxLines, minLines, dichte) {
        KlammerSchluessel(listOf(text, style, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, lineHeight, maxLines, minLines, dichte.density, dichte.fontScale))
    }
    val ganz = remember(text) { AnnotatedString(text) }
    BracketWrapCore(ganz, schluessel, onTextLayout) { t, bei ->
        M3Text(
            t.text, modifier, color, autoSize, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign,
            lineHeight, overflow, softWrap, maxLines, minLines, bei, style,
        )
    }
}

@Composable
@ComposableTarget("androidx.compose.ui.UiComposable")
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    autoSize: TextAutoSize? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    if (!softWrap || maxLines <= 1 || text.text.indexOf('(') < 0) {
        M3Text(
            text, modifier, color, autoSize, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign,
            lineHeight, overflow, softWrap, maxLines, minLines, inlineContent, onTextLayout, style,
        )
        return
    }
    val dichte = LocalDensity.current
    val schluessel = remember(text, style, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, lineHeight, maxLines, minLines, dichte, inlineContent.keys) {
        KlammerSchluessel(listOf(text, style, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, lineHeight, maxLines, minLines, dichte.density, dichte.fontScale, inlineContent.keys.toSet()))
    }
    BracketWrapCore(text, schluessel, onTextLayout) { t, bei ->
        M3Text(
            t, modifier, color, autoSize, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign,
            lineHeight, overflow, softWrap, maxLines, minLines, inlineContent, bei, style,
        )
    }
}

@Composable
@ComposableTarget("androidx.compose.ui.UiComposable")
private fun BracketWrapCore(
    text: AnnotatedString,
    schluessel: KlammerSchluessel,
    aufrufer: ((TextLayoutResult) -> Unit)?,
    anzeige: @Composable (AnnotatedString, (TextLayoutResult) -> Unit) -> Unit,
) {
    val z = remember(schluessel) { KlammerZustand(schluessel) }
    val stellen = z.stellen
    val gezeigt = remember(text, stellen) { withLineBreaks(text, stellen) }
    anzeige(gezeigt) { r ->
        z.checkIt(r, text.text)
        aufrufer?.invoke(r)
    }
}

// Same length, only spaces become line breaks: the ranges of all annotations stay valid. Carried over are
// spans, paragraph styles, string annotations (which include the ID of the inline content from appendInlineContent) and links.
internal fun withLineBreaks(text: AnnotatedString, stellen: List<Int>): AnnotatedString {
    if (stellen.isEmpty()) return text
    val neu = KlammerUmbruch.replaceWithBreaks(text.text, stellen)
    return buildAnnotatedString {
        append(neu)
        text.spanStyles.forEach { addStyle(it.item, it.start, it.end) }
        text.paragraphStyles.forEach { addStyle(it.item, it.start, it.end) }
        text.getStringAnnotations(0, text.length).forEach { addStringAnnotation(it.tag, it.item, it.start, it.end) }
        text.getLinkAnnotations(0, text.length).forEach { r ->
            when (val a = r.item) {
                is LinkAnnotation.Url -> addLink(a, r.start, r.end)
                is LinkAnnotation.Clickable -> addLink(a, r.start, r.end)
            }
        }
    }
}

private data class KlammerSchluessel(val teile: List<Any?>)

// Remembered decisions per text, font and width, so that nothing flickers or jumps while scrolling.
private object KlammerMerker {
    private val speicher = object : LinkedHashMap<Pair<KlammerSchluessel, Int>, List<Int>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<KlammerSchluessel, Int>, List<Int>>?) = size > 800
    }
    private val letzte = object : LinkedHashMap<KlammerSchluessel, Pair<Int, List<Int>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<KlammerSchluessel, Pair<Int, List<Int>>>?) = size > 800
    }

    fun fetchOrGet(k: KlammerSchluessel, breite: Int): List<Int>? = synchronized(this) { speicher[k to breite] }
    fun lastOne(k: KlammerSchluessel): Pair<Int, List<Int>>? = synchronized(this) { letzte[k] }
    fun setTo(k: KlammerSchluessel, breite: Int, stellen: List<Int>) = synchronized(this) {
        speicher[k to breite] = stellen
        letzte[k] = breite to stellen
    }
}

private class KlammerZustand(val schluessel: KlammerSchluessel) {
    var stellen by mutableStateOf<List<Int>>(emptyList())
    private var breite = -1
    private var ausstehend = -1
    private var versagt = emptySet<Int>()
    private var fertig = false
    private var durchlaeufe = 0
    private var wechsel = 0
    private var gesperrt = false

    init {
        // When reappearing (scrolling), start right away with the last valid decision
        KlammerMerker.lastOne(schluessel)?.let { stellen = it.second; breite = it.first }
    }

    private fun setValueOf(neu: List<Int>) {
        if (neu == stellen) return
        // Safeguard against going back and forth, in case a parent element measures with changing widths
        if (++wechsel > 12) { gesperrt = true; stellen = emptyList() } else stellen = neu
    }

    private fun finishUp(w: Int) {
        KlammerMerker.setTo(schluessel, w, stellen)
        fertig = true
    }

    fun checkIt(r: TextLayoutResult, original: String) {
        if (gesperrt) return
        if (r.layoutInput.layoutDirection != LayoutDirection.Ltr) return
        val w = r.layoutInput.constraints.maxWidth
        if (w <= 0 || w >= Constraints.Infinity) return
        val erwartet = KlammerUmbruch.replaceWithBreaks(original, stellen)
        // Layout of the previous text: wait
        if (r.layoutInput.text.text != erwartet) return
        val bekannt = KlammerMerker.fetchOrGet(schluessel, w)
        if (bekannt != null) {
            breite = w; fertig = true; ausstehend = -1
            setValueOf(bekannt)
            return
        }
        if (breite != w) {
            breite = w; versagt = emptySet(); fertig = false; ausstehend = -1; durchlaeufe = 0
            if (stellen.isNotEmpty()) { setValueOf(emptyList()); return }
        }
        if (fertig) return
        val zeilen = (0 until r.lineCount).map { KlammerUmbruch.Zeile(r.getLineStart(it), r.getLineEnd(it)) }
        if (ausstehend >= 0) {
            val s = ausstehend
            ausstehend = -1
            val g = KlammerUmbruch.groupsOf(original).firstOrNull { it.first == s + 1 }
            val ok = g != null && KlammerUmbruch.fitsOneLine(zeilen, g) && !r.hasVisualOverflow
            if (!ok) {
                versagt = versagt + (s + 1)
                setValueOf(stellen - s)
                return
            }
        } else if (r.hasVisualOverflow) {
            // Truncated text stays as it is
            if (stellen.isNotEmpty()) { setValueOf(emptyList()); return }
            finishUp(w)
            return
        }
        if (durchlaeufe >= 6) { finishUp(w); return }
        val mass = object : KlammerUmbruch.Mass {
            override fun links(i: Int) = r.getBoundingBox(i).left
            override fun rightEdge(i: Int) = r.getBoundingBox(i).right
        }
        val s = KlammerUmbruch.nextBreakPoint(erwartet, zeilen, mass, w.toFloat(), freeWidth(r, erwartet, zeilen), versagt)
        if (s < 0) { finishUp(w); return }
        durchlaeufe++
        ausstehend = s
        setValueOf(stellen + s)
    }

    // Width of a space in the middle of a line; 0 without one
    private fun freeWidth(r: TextLayoutResult, text: String, zeilen: List<KlammerUmbruch.Zeile>): Float {
        for (k in zeilen.indices) {
            val z = zeilen[k]
            for (i in z.start until minOf(z.ende - 1, text.length)) {
                if (text[i] == ' ') {
                    val b = r.getBoundingBox(i)
                    if (b.right - b.left > 0f) return b.right - b.left
                }
            }
        }
        return 0f
    }
}
