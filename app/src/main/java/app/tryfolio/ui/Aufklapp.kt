package app.tryfolio.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import app.tryfolio.engine.Erklaertext
import app.tryfolio.i18n.S
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

// Colour of the surface on which a text stands (card, dialog); unset, the page background applies.
val LocalFlaeche = staticCompositionLocalOf { Color.Unspecified }

@Composable
fun areaOf(): Color = LocalFlaeche.current.takeOrElse { MaterialTheme.colorScheme.background }

// Collapsed, shows the first sentence or the first line; the last line runs out into a fade with arrow (0.68).
// A tap expands and collapses again. Only really much text is expandable (0.77): running text with at most
// GANZ_BIS_ZEILEN lines is shown in full right away, without fade and tap area. Lists (nachZeile) are shown in full if
// they need at most one line more than the visible beginning (UEBERHANG_MAX).
// The lines are measured before drawing, so that nothing jumps from shortened to full. Lists (nachZeile) show
// only their first line when collapsed.
@Composable
fun ExpandableText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    nachZeile: Boolean = false,
    flaeche: Color = areaOf(),
) = BoundExpandableText(remember(text) { KlammerUmbruch.rowsForDisplay(text) }, modifier, style, color, nachZeile, flaeche)

@Composable
private fun BoundExpandableText(
    text: String,
    modifier: Modifier,
    style: TextStyle,
    color: Color,
    nachZeile: Boolean,
    flaeche: Color,
) {
    // Note block (first line, below it bullet points): collapsed only the first line, never the first sentence with bullet points
    val (kurz, rest) = remember(text, nachZeile) { if (nachZeile || isNoteBlock(text)) splitFirstLine(text) else firstSentence(text) }
    var offen by rememberSaveable(text) { mutableStateOf(false) }
    if (rest.isEmpty()) {
        BulletText(text, modifier, style, color)
        return
    }
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val einzug = remember(style, dichte) { with(dichte) { TextBreiten.breadthOf(messer, STICHPUNKT, style, dichte).toSp() } }
    val mitPunkten = Erklaertext.isMarkedUp(text)
    val luecke = explainerGap(style)
    val kopf = MaterialTheme.colorScheme.onSurfaceVariant
    val ganz = remember(text, einzug, luecke, kopf) { if (mitPunkten) bulletPoints(text, einzug, luecke, kopf) else AnnotatedString(text) }
    // Spacing between paragraphs does not count as text lines
    val luecken = remember(text) { if (mitPunkten) Erklaertext.countThem(text).luecken else 0 }
    BoxWithConstraints(modifier) {
        val breite = constraints.maxWidth
        val begrenzt = constraints.hasBoundedWidth
        val anfang = collapsedText(kurz)
        // Lines of the visible beginning and lines that the whole text needs more
        val mass = remember(text, anfang, breite, begrenzt, style, einzug) {
            // [Scrolling] Line counts remembered per text, width and font: when the text comes back into view while scrolling, it is not wrapped again
            val schluessel = MassSchluessel(text, anfang, breite, begrenzt, style, einzug, luecke, dichte)
            val bekannt = synchronized(MASS_SPEICHER) { MASS_SPEICHER[schluessel] }
            if (bekannt != null) bekannt else {
                val vorgabe = if (begrenzt) Constraints(maxWidth = breite) else Constraints()
                val a = if (mitPunkten) bulletPoints(anfang, einzug, luecke, kopf) else AnnotatedString(anfang)
                val zk = messer.measure(a, style, constraints = vorgabe).lineCount.coerceAtLeast(1)
                val zg = messer.measure(ganz, style, constraints = vorgabe, maxLines = maxOf(zk + UEBERHANG_MAX, GANZ_BIS_ZEILEN) + luecken + 1).lineCount
                Triple(zk, zg - zk, zg).also { synchronized(MASS_SPEICHER) { if (MASS_SPEICHER.size >= 600) MASS_SPEICHER.clear(); MASS_SPEICHER[schluessel] = it } }
            }
        }
        if (mass.second <= UEBERHANG_MAX || (!nachZeile && mass.third - luecken <= GANZ_BIS_ZEILEN)) {
            BulletText(text, Modifier, style, color)
        } else {
            Column(Modifier.clickable(role = Role.Button, onClickLabel = if (offen) S.less else S.more) { offen = !offen }) {
                if (offen) BulletText(text, style = style, color = color)
                else FadedText(ganz, zeilen = mass.first, style = style, color = color, flaeche = flaeche)
            }
        }
    }
}

// [Scrolling] Measured line counts of ExpandableText, so that a newly created entry does not measure again.
private data class MassSchluessel(
    val text: String, val anfang: String, val breite: Int, val begrenzt: Boolean, val stil: TextStyle, val einzug: TextUnit, val luecke: TextUnit,
    val dichte: androidx.compose.ui.unit.Density,
)

private val MASS_SPEICHER = HashMap<MassSchluessel, Triple<Int, Int, Int>>()

// This many hidden lines a text may have and still appear in full; from one more there is a fade and expanding.
const val UEBERHANG_MAX = 1

// Up to this many lines a running text is shown in full; only above that is it shortened and expandable (0.77, 0.79: 10).
const val GANZ_BIS_ZEILEN = 10

// Shows the whole text, but only as many lines as the visible beginning needs at the same width; the last
// line runs into the fade.
@Composable
private fun FadedText(ganz: AnnotatedString, zeilen: Int, style: TextStyle, color: Color, flaeche: Color) {
    val dichte = LocalDensity.current
    var letzteHoehe by remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxWidth()) {
        Text(
            ganz, style = style, color = color, maxLines = zeilen, overflow = TextOverflow.Clip,
            onTextLayout = { l ->
                letzteHoehe = l.getLineBottom(l.lineCount - 1) - l.getLineTop(l.lineCount - 1)
            },
        )
        FadeOverlay(
            flaeche, Modifier.align(Alignment.BottomEnd), klein = true,
            hoehe = if (letzteHoehe > 0f) with(dichte) { letzteHoehe.toDp() } else 18.dp,
        )
    }
}

// Horizontal gradient into the surface colour with a small arrow downwards; large form for descriptions, small
// for short note texts.
@Composable
fun FadeOverlay(flaeche: Color, modifier: Modifier = Modifier, klein: Boolean = true, hoehe: Dp = if (klein) 18.dp else 24.dp) {
    Row(
        modifier.background(Brush.horizontalGradient(listOf(flaeche.copy(alpha = 0f), flaeche, flaeche)))
            .padding(start = if (klein) 28.dp else 36.dp).heightIn(min = hoehe),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChevronDown(width = if (klein) 8.dp else 11.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Text with a line limit: if it is shortened, the last line runs out into the fade (0.68), without ellipsis.
// The behaviour on tapping stays with the caller. Size and baseline are those of the text, so that the
// layout stays as with a simple text (weight, fixed width, alignment). From a limit of two lines, a text
// that is only one line over the limit is also shown in full (UEBERHANG_MAX); it is measured in the layout, before drawing.
@Composable
fun FadeOutText(
    text: String,
    maxLines: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = Color.Unspecified,
    flaeche: Color = areaOf(),
    textAlign: TextAlign = TextAlign.Unspecified,
    fontWeight: FontWeight? = null,
) {
    if (maxLines < 2) {
        var gekuerzt by remember(text, maxLines) { mutableStateOf(false) }
        Layout(
            content = {
                Text(
                    text, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Clip, textAlign = textAlign,
                    fontWeight = fontWeight, onTextLayout = { gekuerzt = it.hasVisualOverflow },
                )
                if (gekuerzt) FadeOverlay(flaeche)
            },
            modifier = modifier,
            measurePolicy = AuslaufMass,
        )
        return
    }
    val messer = rememberTextMeasurer()
    val mass = remember(messer, text, maxLines, style, textAlign, fontWeight) {
        // Callers without a limit pass Int.MAX_VALUE; the calculation "limit plus overhang" must not overflow
        AuslaufMessMass(messer, text, maxLines.coerceAtMost(100_000), style.copy(textAlign = textAlign, fontWeight = fontWeight ?: style.fontWeight))
    }
    Layout(
        content = {
            Text(text, style = style, color = color, maxLines = Int.MAX_VALUE, overflow = TextOverflow.Clip, textAlign = textAlign, fontWeight = fontWeight)
            FadeOverlay(flaeche)
        },
        modifier = modifier,
        measurePolicy = mass,
    )
}

// Measure of FadeOutText from two lines: the TextMeasurer determines the lines. If the text has at most UEBERHANG_MAX
// lines more than allowed, it is shown in full; otherwise it is limited to the allowed lines and the fade sits at the bottom
// right on it.
private class AuslaufMessMass(
    private val messer: androidx.compose.ui.text.TextMeasurer,
    private val text: String,
    private val maxLines: Int,
    private val stil: TextStyle,
) : MeasurePolicy {
    private class Plan(val hoehe: Int, val ersteBasis: Int, val letzteBasis: Int, val blende: Boolean)

    private fun planOf(d: androidx.compose.ui.unit.Density, richtung: androidx.compose.ui.unit.LayoutDirection, maxBreite: Int): Plan {
        val vorgabe = if (maxBreite == Constraints.Infinity) Constraints() else Constraints(maxWidth = maxBreite)
        val r = messer.measure(
            text, stil, overflow = TextOverflow.Clip, maxLines = maxLines + UEBERHANG_MAX + 1,
            constraints = vorgabe, layoutDirection = richtung, density = d,
        )
        val ganz = r.lineCount <= maxLines + UEBERHANG_MAX
        val z = if (ganz) r.lineCount else maxLines
        return Plan(
            kotlin.math.ceil(r.getLineBottom(z - 1)).toInt(), kotlin.math.ceil(r.getLineBaseline(0)).toInt(),
            kotlin.math.ceil(r.getLineBaseline(z - 1)).toInt(), !ganz,
        )
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val p = planOf(this, layoutDirection, constraints.maxWidth)
        val hoehe = p.hoehe.coerceAtMost(constraints.maxHeight)
        val t = measurables[0].measure(Constraints(constraints.minWidth, constraints.maxWidth, 0, hoehe))
        val b = if (p.blende) measurables.getOrNull(1)?.measure(Constraints(maxWidth = t.width, maxHeight = t.height)) else null
        return layout(
            t.width, t.height.coerceAtLeast(constraints.minHeight).coerceAtMost(constraints.maxHeight),
            alignmentLines = mapOf(FirstBaseline to p.ersteBasis, LastBaseline to p.letzteBasis),
        ) {
            t.placeRelative(0, 0)
            b?.placeRelative(t.width - b.width, t.height - b.height)
        }
    }
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = measurables[0].minIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = measurables[0].maxIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = planOf(this, layoutDirection, width).hoehe
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = planOf(this, layoutDirection, width).hoehe
}

// Measure of FadeOutText up to one line: size and baselines of the text, the fade sits at the bottom right on it. The intrinsics
// come from the text, so that rows with IntrinsicSize can keep computing.
private object AuslaufMass : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val t = measurables[0].measure(constraints)
        val b = measurables.getOrNull(1)?.measure(Constraints(maxWidth = t.width, maxHeight = t.height))
        return layout(t.width, t.height, alignmentLines = mapOf(FirstBaseline to t[FirstBaseline], LastBaseline to t[LastBaseline])) {
            t.placeRelative(0, 0)
            b?.placeRelative(t.width - b.width, t.height - b.height)
        }
    }
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = measurables[0].minIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = measurables[0].maxIntrinsicWidth(height)
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = measurables[0].minIntrinsicHeight(width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = measurables[0].maxIntrinsicHeight(width)
}

// Whole text whose end is shortened (e.g. an excerpt or teaser): the last line runs out into the fade.
@Composable
fun WithFade(gekuerzt: Boolean, modifier: Modifier = Modifier, flaeche: Color = areaOf(), klein: Boolean = true, inhalt: @Composable () -> Unit) {
    Box(modifier) {
        inhalt()
        if (gekuerzt) FadeOverlay(flaeche, Modifier.align(Alignment.BottomEnd), klein = klein)
    }
}

// From this many characters in the hidden part expanding is worthwhile; below that the text appears in full (about two lines).
const val MEHR_AB = 160

// Visible beginning of a collapsed text, without a character at the end; the fade shows that it continues.
fun collapsedText(kurz: String): String = kurz.trimEnd()

// Arrow for expanding (5.97): collapsed it points to the right and turns downwards on expanding.
@Composable
fun ExpandArrow(offen: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant, hoehe: Dp = PfeilGroesse.ZEILE) {
    val dreh by animateFloatAsState(if (offen) 90f else 0f)
    Box(modifier.size(16.dp), contentAlignment = Alignment.Center) {
        ChevronRight(height = hoehe, color = color, modifier = Modifier.rotate(dreh))
    }
}

// Arrow below a shortened list (5.97): one tap shows the further entries, another collapses them again.
@Composable
fun ListArrow(offen: Boolean, modifier: Modifier = Modifier, label: String? = null, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (offen) S.less else S.more, onClick = onClick)
            .semantics { contentDescription = if (offen) S.less else S.more }.heightIn(min = 48.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // With a label the arrow does not stand alone, but after a word
        // [3011] Collapsed without its own label, the word "Mehr" stands before the arrow
        val beschriftung = label ?: if (!offen) S.more else null
        if (beschriftung != null) {
            Text(beschriftung, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(6.dp))
        }
        ExpandArrow(offen)
    }
}

// Note block: an introductory line, directly below it bullet points with „• “.
fun isNoteBlock(text: String): Boolean {
    val z = text.split('\n')
    return z.size >= 2 && !z[0].startsWith(STICHPUNKT) && z[1].startsWith(STICHPUNKT)
}

// First line and rest, e.g. for enumerations with „•“. Single-line texts and short rests stay whole.
fun splitFirstLine(text: String): Pair<String, String> {
    val schnitt = text.indexOf('\n')
    if (schnitt < 0) return text to ""
    if (text.length - schnitt - 1 < MEHR_AB) return text to ""
    return text.substring(0, schnitt) to text.substring(schnitt + 1)
}

private val SATZENDE = Regex("(?<=[a-zäöüß0-9%)“”\"]{2})[.!?](?=\\s+[A-ZÄÖÜ„\"(0-9])")

// Single-letter abbreviations like „z. B.“ do not split. Texts that are too short stay whole.
fun firstSentence(text: String): Pair<String, String> {
    // A very short first sentence takes the next one along.
    val m = SATZENDE.findAll(text).firstOrNull { it.range.first + 1 >= 40 } ?: return text to ""
    val schnitt = m.range.first + 1
    if (text.length - schnitt < MEHR_AB) return text to ""
    return text.substring(0, schnitt) to text.substring(schnitt).trim()
}

// Characters at the start of a bullet point line.
const val STICHPUNKT = "• "

// Explanation text with light markup (Erklaertext): paragraphs with spacing, bullet points with hanging indent, so that
// a continuation line stands under the text and not under the bullet, highlighted terms, subheadings and
// level scales. Text without markup stays as it is.
@Composable
fun BulletText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodySmall,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    BoundBulletText(remember(text) { KlammerUmbruch.rowsForDisplay(text) }, modifier, style, color)
}

@Composable
private fun BoundBulletText(
    text: String,
    modifier: Modifier,
    style: TextStyle,
    color: Color,
) {
    if (!Erklaertext.isMarkedUp(text)) {
        Text(text, modifier = modifier, style = style, color = color)
        return
    }
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    val einzug = remember(style, dichte) { with(dichte) { TextBreiten.breadthOf(messer, STICHPUNKT, style, dichte).toSp() } }
    val luecke = explainerGap(style)
    val kopf = MaterialTheme.colorScheme.onSurfaceVariant
    val teile = remember(text) { explainerParts(Erklaertext.splitApart(text)) }
    if (teile.size == 1 && teile[0].skala == null) {
        Text(remember(text, einzug, luecke, kopf) { bulletPoints(teile[0].bloecke, einzug, luecke, kopf) }, modifier = modifier, style = style, color = color)
        return
    }
    Column(modifier) {
        for (teil in teile) {
            if (teil.skala != null) ExplainerScale(teil.skala)
            else Text(remember(teil, einzug, luecke, kopf) { bulletPoints(teil.bloecke, einzug, luecke, kopf) }, style = style, color = color)
        }
    }
}

// Spacing between two paragraphs: half a line.
fun explainerGap(style: TextStyle): TextUnit = when {
    style.lineHeight.isSp -> style.lineHeight * 0.5f
    style.fontSize.isSp -> style.fontSize * 0.7f
    else -> TextUnit.Unspecified
}

// A piece of explanation text: either text blocks or a scale.
class ErklaerTeil(val bloecke: List<Erklaertext.Block>, val skala: Erklaertext.Skala?)

// Splits the blocks at the scales; spacings directly before and after a scale are omitted, the scale brings its own.
fun explainerParts(bloecke: List<Erklaertext.Block>): List<ErklaerTeil> {
    val aus = ArrayList<ErklaerTeil>()
    var lauf = ArrayList<Erklaertext.Block>()
    fun closeIt() {
        while (lauf.isNotEmpty() && lauf.last() is Erklaertext.Luecke) lauf.removeAt(lauf.size - 1)
        while (lauf.isNotEmpty() && lauf.first() is Erklaertext.Luecke) lauf.removeAt(0)
        if (lauf.isNotEmpty()) aus.add(ErklaerTeil(lauf, null))
        lauf = ArrayList()
    }
    for (b in bloecke) {
        if (b is Erklaertext.Skala) { closeIt(); aus.add(ErklaerTeil(emptyList(), b)) } else lauf.add(b)
    }
    closeIt()
    return aus
}

// One paragraph per block: bullet points with indent from the second line and highlighted term, subheadings
// muted, empty lines as half-height spacing. A scale appears here only as a line of its levels (for measuring).
fun bulletPoints(text: String, einzug: TextUnit, luecke: TextUnit = TextUnit.Unspecified, kopf: Color = Color.Unspecified): AnnotatedString =
    bulletPoints(Erklaertext.splitApart(text), einzug, luecke, kopf)

fun bulletPoints(bloecke: List<Erklaertext.Block>, einzug: TextUnit, luecke: TextUnit = TextUnit.Unspecified, kopf: Color = Color.Unspecified): AnnotatedString = buildAnnotatedString {
    val punkt = ParagraphStyle(textIndent = TextIndent(firstLine = 0.sp, restLine = einzug))
    val normal = ParagraphStyle()
    for (b in bloecke) when (b) {
        is Erklaertext.Punkt -> withStyle(punkt) {
            append(STICHPUNKT)
            if (b.begriff != null) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(b.begriff); append(":") }
                append(" ")
            }
            append(b.text)
        }
        is Erklaertext.Kopf -> withStyle(normal) { withStyle(SpanStyle(color = kopf, fontWeight = FontWeight.Medium)) { append(b.text) } }
        is Erklaertext.Absatz -> withStyle(normal) { append(b.text) }
        is Erklaertext.Skala -> withStyle(normal) { append(b.stufen.joinToString("  ")) }
        Erklaertext.Luecke ->
            if (luecke.isSp) withStyle(ParagraphStyle(lineHeight = luecke)) { withStyle(SpanStyle(fontSize = luecke * 0.6f)) { append(" ") } }
            else withStyle(normal) { append(" ") }
    }
}
