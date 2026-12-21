package app.tryfolio.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import app.tryfolio.ui.umbruch.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import app.tryfolio.market.Symbols

// Text at full font size, wraps if it does not fit on one line. Readable text never gets smaller.
@Composable
fun FullText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
) = Text(text, modifier = modifier, style = style, color = color, textAlign = textAlign)

// Font shrinks at most to half until the line fits. Only for numbers in graphics and the large
// total on the home page, never for body text. Only the fitting size is drawn so that nothing jumps.
@Composable
fun ShrinkingText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
) {
    var skala by remember(text, style) { mutableFloatStateOf(1f) }
    var fertig by remember(text, style) { mutableStateOf(false) }
    val basis = if (style.fontSize.isSpecified) style.fontSize else 14.sp
    Text(
        text,
        modifier = modifier.drawWithContent { if (fertig) drawContent() },
        style = style.copy(fontSize = basis * skala, letterSpacing = if (style.letterSpacing.isSpecified) style.letterSpacing * skala else style.letterSpacing),
        color = color,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { r ->
            if (r.hasVisualOverflow && skala > 0.5f) skala = (skala - 0.05f).coerceAtLeast(0.5f) else fertig = true
        },
    )
}

private val FONDS = Regex("\\b(UCITS|ETF|ETC|ETN)\\b|\\((Acc|Dist|Inc)\\)", RegexOption.IGNORE_CASE)
private val FONDS_ZUSATZ = Regex(
    "\\b(UCITS|ETF|ETC|ETN|Accumulating|Accumulation|Distributing|Distribution|thesaurierend|ausschüttend|Acc|Dist|1C|1D|Shares)\\b\\.?|\\((Acc|Dist|Inc|[A-Z]{3}\\s*(Acc|Dist|Hedged)?)\\)|" +
        "\\b(USD|EUR|GBP|CHF|JPY)\\b(?=\\s*(\\(|Acc|Dist|Hedged|$))|\\bHedged\\b",
    RegexOption.IGNORE_CASE,
)

// „Sprott Junior Copper Miners UCITS ETF“ becomes „Sprott Junior Copper Miners“. Company names stay as they are.
fun shortFundName(name: String): String {
    if (!FONDS.containsMatchIn(name)) return name
    val kurz = name.replace(FONDS_ZUSATZ, " ").replace(Regex("\\s*[-–]\\s*$"), "").replace(Regex("\\s+"), " ").trim().trimEnd('-', '–', ',').trim()
    return kurz.ifBlank { name }
}

private val RECHTSFORM = Regex(
    "[,\\s]+(Inc\\.?|Incorporated|Corp\\.?|Corporation|Co\\.?|Company|Ltd\\.?|Limited|plc|PLC|AG|SE|N\\.?V\\.?|S\\.?A\\.?|A/S|ASA|AB|Oyj|S\\.?p\\.?A\\.?|KGaA|GmbH|& Co\\.?|Holdings?|Group|Class [A-C]|Cl\\.? [A-C]|Reg\\.?|Registered Shares|Vz\\.?|St\\.?)\\s*$",
    RegexOption.IGNORE_CASE,
)

// Versions of a name, longest first: the whole name, without fund trimmings, without the legal form at the end, without "The".
// Every version is a complete name; no word of the name is dropped and no word is cut off.
fun nameAbbreviations(name: String): List<String> {
    // [scrolling] Pure function of the name, but with several regexes per call: memoized so that a row that is
    // recreated while scrolling does not calculate from scratch every time
    synchronized(KUERZUNGS_SPEICHER) { KUERZUNGS_SPEICHER[name] }?.let { return it }
    val neu = computeNameAbbreviations(name)
    // Full: start over (simple storage without ranking, also runs in the iOS version)
    synchronized(KUERZUNGS_SPEICHER) { if (KUERZUNGS_SPEICHER.size >= 3000) KUERZUNGS_SPEICHER.clear(); KUERZUNGS_SPEICHER[name] = neu }
    return neu
}

private val KUERZUNGS_SPEICHER = HashMap<String, List<String>>()

// [scrolling] Width of a single-line text in pixels, memoized per text, font and density. A row that comes back into view during fast
// scrolling does not measure its text again (measuring otherwise runs on every recomposition of the row).
internal object TextBreiten {
    private data class Schluessel(val text: String, val stil: TextStyle, val dichte: Density)
    private val speicher = HashMap<Schluessel, Int>()

    fun breadthOf(messer: TextMeasurer, text: String, stil: TextStyle, dichte: Density): Int {
        val k = Schluessel(text, stil, dichte)
        synchronized(speicher) { speicher[k] }?.let { return it }
        val b = messer.measure(text, stil, maxLines = 1, softWrap = false).size.width
        synchronized(speicher) { if (speicher.size >= 4000) speicher.clear(); speicher[k] = b }
        return b
    }
}

private fun computeNameAbbreviations(name: String): List<String> {
    val aus = LinkedHashSet<String>()
    var n = name.trim()
    aus += n
    n = shortFundName(n); aus += n
    while (true) {
        val ohne = n.replace(RECHTSFORM, "").trim().trimEnd(',', '-', '–', '&').trim()
        if (ohne.isEmpty() || ohne == n) break
        n = ohne; aus += n
    }
    if (n.startsWith("The ", ignoreCase = true) && n.length > 4) { n = n.substring(4); aus += n }
    return aus.filter { it.isNotBlank() }
}

// Without ellipsis, without smaller font and without cut-off names: the longest version of the name that fits
// on one line is shown (whole name, without fund trimmings, without legal form). If none fits, the shortest version
// wraps and is shown in full. zusatz always remains.
@Composable
fun NameText(
    name: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    zusatz: String = "",
) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(modifier) {
        val breite = constraints.maxWidth
        val text = remember(name, zusatz, breite, style) {
            // A date in the name ("04. Dez.") never wraps between day and month
            val ganz = app.tryfolio.engine.RoemischeZiffern.fixRomanNumerals(app.tryfolio.engine.Runde14z.joinedDate(name))
            val k = nameAbbreviations(ganz)
            if (breite == Constraints.Infinity) ganz + zusatz
            else (k.firstOrNull { TextBreiten.breadthOf(messer, it + zusatz, style, dichte) <= breite } ?: k.lastOrNull() ?: ganz) + zusatz
        }
        Text(text, style = style, color = color)
    }
}

// The first version that fits on one line at full font size. If none fits, the last one wraps.
@Composable
fun FittingText(
    kandidaten: List<String>,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
) {
    val messer = rememberTextMeasurer()
    val dichte = LocalDensity.current
    BoxWithConstraints(modifier) {
        val breite = constraints.maxWidth
        val text = remember(kandidaten, breite, style) {
            if (breite == Constraints.Infinity) kandidaten.firstOrNull().orEmpty()
            else kandidaten.firstOrNull { TextBreiten.breadthOf(messer, it, style, dichte) <= breite } ?: kandidaten.lastOrNull().orEmpty()
        }
        FullText(text, style = style, color = color)
    }
}

// Large amount while typing (savings plan, order, transfer, alarm): single line at full size, number and
// unit are held together by the non-breaking space (5.94).
@Composable
fun AmountText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
) {
    Text(text, modifier = modifier, style = style, color = color, textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
}

// Catalogue name as on the security's page, otherwise the shortened name from the exchange.
fun abbreviatedName(symbol: String, name: String): String = Symbols.find(symbol)?.name ?: shortFundName(name.ifBlank { symbol })
